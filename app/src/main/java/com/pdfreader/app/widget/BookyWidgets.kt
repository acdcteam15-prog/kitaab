package com.pdfreader.app.widget

import com.pdfreader.app.ui.base.L

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.data.local.AppDatabase
import com.pdfreader.app.data.model.prettyTitle
import com.pdfreader.app.prayer.Prayer
import com.pdfreader.app.prayer.PrayerCalc
import com.pdfreader.app.prayer.PrayerScheduler
import com.pdfreader.app.prayer.PrayerStore
import com.pdfreader.app.prayer.PrayerWidget
import com.pdfreader.app.prayer.Ramadan
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.tafsir.TafsirActivity
import com.pdfreader.app.ui.home.HomeActivity
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate

/** Shared helpers for the small home-screen widgets below. */
internal object WidgetKit {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Held while one widget is drawn: the size of the texts ([WidgetText.zoom]) belongs to that widget. */
    val lock = Mutex()

    private val jobs = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()

    /** Work for the widgets, away from the main thread. */
    fun run(block: suspend () -> Unit) {
        val j = scope.launch {
            try { block() }
            catch (e: java.util.concurrent.CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.e("BookyWidget", "widget work failed", e) }
        }
        jobs += j
        j.invokeOnCompletion { jobs -= j }
    }

    /** Runs [then] when everything asked for until now is on the home screen (or after 8 seconds: a receiver may not wait longer). */
    fun whenDrawn(then: () -> Unit) {
        val now = jobs.toList()
        scope.launch { try { withTimeoutOrNull(8_000) { now.joinAll() } } finally { then() } }
    }

    /** Every widget of the app, in the order of the list in Settings. */
    val faces: List<WidgetFace> get() = listOf(
        PrayerWidget, NextPrayerWidget, PrayerListWidget, HijriWidget, SunnahWidget, SunnahMiniWidget, FridayWidget,
        com.pdfreader.app.quran.QuranMarkWidget, AyahWidget, QuranPlayerWidget, SurahWidget, QuranBarWidget, SavedAyatWidget, AzkarWidget, TasbihWidget, DailyWidget, ReadingWidget, ShelfWidget, StreakWidget
    )

    /**
     * Loads a saved cover for a widget at the largest size that is still safe for the widget memory limit.
     * The old code decoded at a quarter of the size and then the launcher stretched it, which looked blurry.
     */
    fun thumb(ctx: Context, bookId: String): android.graphics.Bitmap? {
        val f = File(File(ctx.getExternalFilesDir(null), "thumbs"), "$bookId.png")
        return if (f.exists()) cover(f, 420) else null
    }

    private fun cover(file: File, maxWidth: Int): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        if (bmp.width <= maxWidth) return bmp
        val h = (bmp.height.toFloat() * maxWidth / bmp.width).toInt().coerceAtLeast(1)
        return android.graphics.Bitmap.createScaledBitmap(bmp, maxWidth, h, true).also { if (it !== bmp) bmp.recycle() }
    }

    fun ids(ctx: Context, cls: Class<*>): IntArray =
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, cls))

    fun open(ctx: Context, code: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(ctx, code, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** A tap that does something without opening the app. */
    fun tap(ctx: Context, code: Int, receiver: Class<*>, action: String): PendingIntent =
        PendingIntent.getBroadcast(ctx, code, Intent(ctx, receiver).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Everything that changes with the time or the day (called at every prayer event, at midnight and when the app starts). */
    fun refreshTimed(ctx: Context) { for (f in faces) f.refresh(ctx) }

    /** Android 15 and later: the list of widgets shows every widget with the theme and the data of this phone. */
    fun publishPreviews(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT < 35) return
        val app = ctx.applicationContext
        run { for (f in faces) f.publishPreview(app) }
    }

    /** Redraws the widgets that follow reading. */
    fun refreshReadingWidgets(ctx: Context) { StreakWidget.refresh(ctx); ShelfWidget.refresh(ctx) }
}

/** Shown or gone. Always say it both ways: a launcher may put a new picture on the views of the old one. */
internal fun RemoteViews.show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)

/** A live countdown to [at]. */
internal fun RemoteViews.countTo(id: Int, at: Long, now: Long) {
    setChronometerCountDown(id, true)
    setChronometer(id, SystemClock.elapsedRealtime() + (at - now), null, true)
}

/** Small: the next prayer with a countdown. In Ramadan it shows the next end of the fast (imsak or iftar) instead. */
class NextPrayerWidget : BookyWidget() {
    override val face: WidgetFace get() = NextPrayerWidget
    override val armsAlarm get() = true

    internal companion object : WidgetFace(NextPrayerWidget::class.java, 150, 150) {
        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val st = PrayerStore(ctx)
            val s = st.setup()
            val now = System.currentTimeMillis()
            val date = LocalDate.now(s.zone)
            val v = RemoteViews(ctx.packageName, R.layout.widget_next_prayer)
            val iq = com.pdfreader.app.prayer.PrayerCountdown.waiting(st, now)
            val duha = if (iq == null) com.pdfreader.app.prayer.Duha.inWidgets(st, now) else null
            fun clock(at: Long) = java.time.Instant.ofEpochMilli(at).atZone(s.zone).let { PrayerCalc.clock(it.hour * 60 + it.minute) }
            val at: Long; val tag: String; val name: String; val time: String
            var sun: Prayer? = null         // where the sun of the picture stands
            if (iq != null) {
                at = iq.iqamaAt; tag = L.t("${iq.word} in", "${iq.word} بعد"); name = iq.name; time = clock(at)
            } else if (duha != null) {
                at = duha.target; tag = if (duha.running) L.t("Ends in", "ينتهي بعد") else L.t("Starts in", "يبدأ بعد")
                name = L.t("Duha", "الضحى"); time = duha.window.startClock + " – " + duha.window.endClock
            } else if (st.ramadanActive(date)) {
                val ph = Ramadan.phase(s, st.imsakMinutes, now)
                sun = if (ph.fasting) Prayer.MAGHRIB else Prayer.ISHA
                at = ph.target; tag = L.t("Ramadan", "رمضان"); name = if (ph.fasting) L.t("Iftar", "الإفطار") else L.t("Imsak", "الإمساك"); time = clock(at)
            } else {
                val (p, t) = PrayerWidget.next(ctx, now)
                // sunrise ends the time of Fajr; it is not a prayer
                sun = p
                at = t; tag = if (p == Prayer.SUNRISE) L.t("Fajr ends in", "ينتهي وقت الفجر بعد") else L.t("Next prayer", "الصلاة القادمة")
                name = st.name(p, java.time.Instant.ofEpochMilli(t).atZone(s.zone).toLocalDate()); time = clock(at)
            }
            WidgetText.set(ctx, v, R.id.wnTag, tag, box.w - 20)
            WidgetText.set(ctx, v, R.id.wnName, name, box.w - 20)
            WidgetText.set(ctx, v, R.id.wnTime, time, box.w - 20)
            // little height: the name and the countdown stay
            v.show(R.id.wnTag, box.h >= 110); v.show(R.id.wnTime, box.h >= 84)
            v.countTo(R.id.wnChrono, at, now)
            v.setOnClickPendingIntent(R.id.wnRoot, PrayerScheduler.open(ctx))
            val way = when (sun ?: iq?.prayer) {
                Prayer.FAJR, Prayer.ISHA -> 2f
                Prayer.SUNRISE -> 0.1f; Prayer.DHUHR -> 0.5f; Prayer.ASR -> 0.72f; Prayer.MAGHRIB -> 0.9f
                else -> if (duha != null) 0.28f else 0.9f
            }
            return WidgetTheme.finish(ctx, box, v, WidgetTheme.look(ctx),
                primary = intArrayOf(R.id.wnTime, R.id.wnChrono), secondary = intArrayOf(R.id.wnTag), accent = intArrayOf(R.id.wnName), scene = WidgetScene.SKY, at = way)
        }
    }
}

/** Tall: the five times, the next one highlighted with the time left. */
class PrayerListWidget : BookyWidget() {
    override val face: WidgetFace get() = PrayerListWidget
    override val armsAlarm get() = true

    internal companion object : WidgetFace(PrayerListWidget::class.java, 230, 230) {
        private val rows = intArrayOf(R.id.wl0Row, R.id.wl1Row, R.id.wl2Row, R.id.wl3Row, R.id.wl4Row)
        private val names = intArrayOf(R.id.wl0Name, R.id.wl1Name, R.id.wl2Name, R.id.wl3Name, R.id.wl4Name)
        private val times = intArrayOf(R.id.wl0Time, R.id.wl1Time, R.id.wl2Time, R.id.wl3Time, R.id.wl4Time)
        private val chronos = intArrayOf(R.id.wl0Chrono, R.id.wl1Chrono, R.id.wl2Chrono, R.id.wl3Chrono, R.id.wl4Chrono)

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val st = PrayerStore(ctx)
            val s = st.setup()
            val now = System.currentTimeMillis()
            val date = LocalDate.now(s.zone)
            val today = PrayerCalc.day(date, s)
            val iq = com.pdfreader.app.prayer.PrayerCountdown.waiting(st, now)   // the wait for an iqama: that prayer is the marked row
            val shownDay = if (iq == null && today.millis(Prayer.ISHA) <= now) PrayerCalc.day(date.plusDays(1), s) else today
            val order = PrayerWidget.FIVE
            val next = if (iq != null) iq.prayer else if (today.millis(Prayer.ISHA) <= now) Prayer.FAJR else order.firstOrNull { today.millis(it) > now } ?: Prayer.FAJR
            val ramadan = st.ramadanActive(date)
            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_prayer_list)
            val duha = com.pdfreader.app.prayer.Duha.inWidgets(st, now)
            val narrow = box.w < 190
            WidgetText.set(ctx, v, R.id.wlHead, if (duha == null) st.placeLabel
                else L.t("Duha ${duha.window.startClock} – ${duha.window.endClock}", "الضحى ${duha.window.startClock} – ${duha.window.endClock}"), box.w - 36)
            v.show(R.id.wlHead, box.h >= 170)
            // the row is as high as the widget allows; the letters follow it
            val size = minOf(box.zoom, (box.h - 60) / 5f / 34f).coerceAtLeast(0.6f)
            for ((i, p) in order.withIndex()) {
                val isNext = p == next
                WidgetText.set(ctx, v, names[i], if (ramadan && p == Prayer.MAGHRIB && !narrow) L.t("Maghrib · Iftar", "المغرب · الإفطار") else st.name(p, shownDay.date) + if (iq?.prayer == p) " · " + iq.word else "", size = size)
                WidgetText.set(ctx, v, times[i], shownDay.clock(p), size = size)
                WidgetText.ink(v, names[i], if (isNext) look.accent else look.secondary)
                WidgetText.ink(v, times[i], if (isNext) look.accent else look.primary)
                v.setInt(rows[i], "setBackgroundColor", if (isNext) look.soft else 0)
                v.show(chronos[i], isNext)
                v.show(times[i], !(isNext && narrow))        // no room for both: the time left is shown
                if (isNext) {
                    v.setTextViewTextSize(chronos[i], android.util.TypedValue.COMPLEX_UNIT_SP, 16f * size)
                    v.countTo(chronos[i], if (iq != null) iq.iqamaAt else if (today.millis(p) > now) today.millis(p) else PrayerCalc.day(date.plusDays(1), s).millis(p), now)
                }
            }
            v.setOnClickPendingIntent(R.id.wlRoot, PrayerScheduler.open(ctx))
            return WidgetTheme.finish(ctx, box, v, look, secondary = intArrayOf(R.id.wlHead), accent = chronos)
        }
    }
}

/** Small: reading streak and today's page goal. */
class StreakWidget : BookyWidget() {
    override val face: WidgetFace get() = StreakWidget

    internal companion object : WidgetFace(StreakWidget::class.java, 150, 154) {
        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val prefs = PreferenceManager(ctx)
            val goal = prefs.dailyPageGoal.coerceAtLeast(1); val today = prefs.pagesToday; val streak = prefs.streakNow
            val v = RemoteViews(ctx.packageName, R.layout.widget_streak)
            val look = WidgetTheme.look(ctx)
            // the ring is today's goal; the number of days stands inside it
            val words = (if (box.h >= 118) WidgetText.height(ctx, R.id.wsToday) + 6 else 0)
            v.setImageViewBitmap(R.id.wsRing, WidgetPictures.rings(ctx, minOf(box.w, box.h - words) - 24, 7f, look, floatArrayOf(today / goal.toFloat())))
            WidgetText.number(ctx, v, R.id.wsStreak, "$streak")
            WidgetText.set(ctx, v, R.id.wsLabel, when {
                streak == 0 -> L.t("read today to start", "اقرأ اليوم لتبدأ")
                streak == 1 -> L.t("day streak", "يوم متتالٍ")
                streak == 2 -> L.t("days streak", "يومان متتاليان")
                streak <= 10 -> L.t("days streak", "أيام متتالية")
                else -> L.t("days streak", "يومًا متتاليًا")
            }, minOf(box.w, box.h - words) - 60)
            v.show(R.id.wsLabel, box.h >= 112); v.show(R.id.wsFlame, box.h >= 132)
            v.show(R.id.wsToday, box.h >= 118)
            WidgetText.set(ctx, v, R.id.wsToday, if (today >= goal) L.t("✓ Today's goal done", "✓ أنجزت هدف اليوم") else L.t("Today $today of $goal pages", "اليوم $today من ${L.pagesAr(goal, true)}"), box.w - 24)
            v.setOnClickPendingIntent(R.id.wsRoot, WidgetKit.open(ctx, 11, Intent(ctx, HomeActivity::class.java)))
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wsToday, R.id.wsStreak),
                secondary = intArrayOf(R.id.wsLabel), accent = intArrayOf(R.id.wsFlame))
        }
    }
}

/** Small: how far today's morning, evening and sleep azkar are; tap opens the azkar. */
class AzkarWidget : BookyWidget() {
    override val face: WidgetFace get() = AzkarWidget

    internal companion object : WidgetFace(AzkarWidget::class.java, 150, 170) {
        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val st = com.pdfreader.app.azkar.AzkarStore(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_azkar)
            var done = 0; var total = 0
            val lines = ArrayList<String>(); val parts = ArrayList<Float>()
            val look = WidgetTheme.look(ctx)
            for (s in com.pdfreader.app.azkar.AzkarSections.DAILY) {
                val c = com.pdfreader.app.azkar.AzkarCards.load(ctx, s.id)
                val d = st.done(s.id, c)
                done += d; total += c.size
                parts += if (c.isEmpty()) 0f else d.toFloat() / c.size
                lines += (if (d >= c.size && c.isNotEmpty()) "✓ " else "") + s.title
            }
            val pct = if (total == 0) 0 else done * 100 / total
            // three rings, from the outside: morning, evening, sleep
            val rows = if (box.h >= 180) 2 else 1
            val words = (if (box.h >= 104) WidgetText.height(ctx, R.id.waTitle) else 0) + (if (box.h >= 128) WidgetText.height(ctx, R.id.waDetail) * rows + 4 else 0)
            v.setImageViewBitmap(R.id.waRing, WidgetPictures.rings(ctx, minOf(box.w, box.h - words) - 24, 6f, look, parts.toFloatArray()))
            WidgetText.set(ctx, v, R.id.waTitle, L.t("Today's azkar", "أذكار اليوم"), box.w - 24)
            WidgetText.set(ctx, v, R.id.waPercent, if (total > 0 && done >= total) "✓" else "$pct%")
            WidgetText.set(ctx, v, R.id.waDetail, lines.joinToString(" · "), box.w - 24, rows)
            v.show(R.id.waDetail, box.h >= 128)
            v.show(R.id.waTitle, box.h >= 104)
            v.setOnClickPendingIntent(R.id.waRoot, WidgetKit.open(ctx, 12, Intent(ctx, com.pdfreader.app.azkar.AzkarActivity::class.java)))
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.waPercent),
                secondary = intArrayOf(R.id.waDetail), accent = intArrayOf(R.id.waTitle))
        }
    }
}

/** Wide: one ayah a day (chosen from the shorter ayahs so it fits); tap opens its tafsir. */
class AyahWidget : BookyWidget() {
    override val face: WidgetFace get() = AyahWidget

    internal companion object : WidgetFace(AyahWidget::class.java, 330, 90) {
        /** Today's ayah, the same for the whole day. */
        fun todayG(ctx: Context): Int {
            val ayat = QuranData.ayat(ctx)
            val pool = ayat.indices.filter { ayat[it].length in 18..58 }
            val day = LocalDate.now().toEpochDay()
            if (pool.isEmpty()) return 0
            return pool[((day * 7919L) % pool.size).toInt()]
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val g = todayG(ctx)
            val idx = QuranData.index(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_ayah)
            val ayah = QuranData.ayah(ctx, g)
            val look = WidgetTheme.look(ctx)
            WidgetText.set(ctx, v, R.id.wyRef, L.t("Surah ${idx.surahOf(g).name}", "سورة ${idx.surahOf(g).name}"), box.w / 2 - 20)       // the number is in the ring at the end of the ayah
            WidgetText.set(ctx, v, R.id.wyLabel, L.t("Ayah of the day", "آية اليوم"), box.w / 2 - 20)
            v.setContentDescription(R.id.wyPic, "$ayah ${idx.label(g)}")
            val head = box.h >= 62
            v.show(R.id.wyHead, head)
            val room = box.h - 16 - if (head) WidgetText.height(ctx, R.id.wyLabel) else 0
            v.setImageViewBitmap(R.id.wyPic, WidgetPictures.ayah(ctx, ayah, idx.ayahOf(g), box.w - 32, room.coerceAtLeast(24), look.primary, look.accent, 27f * box.zoom.coerceIn(1f, 1.7f)))
            v.setOnClickPendingIntent(R.id.wyRoot, WidgetKit.open(ctx, 12, Intent(ctx, TafsirActivity::class.java).putExtra(TafsirActivity.EXTRA_G, g)))
            return WidgetTheme.finish(ctx, box, v, look, secondary = intArrayOf(R.id.wyRef), accent = intArrayOf(R.id.wyLabel))
        }
    }
}

/** Wide: the books read most recently, three of them and up to five on a wide widget; a tap opens the book. */
class ShelfWidget : BookyWidget() {
    override val face: WidgetFace get() = ShelfWidget

    internal companion object : WidgetFace(ShelfWidget::class.java, 330, 150) {
        private val cells = intArrayOf(R.id.wbc1, R.id.wbc2, R.id.wbc3, R.id.wbc4, R.id.wbc5)
        private val imgs = intArrayOf(R.id.wb1, R.id.wb2, R.id.wb3, R.id.wb4, R.id.wb5)
        private val titles = intArrayOf(R.id.wt1, R.id.wt2, R.id.wt3, R.id.wt4, R.id.wt5)
        private val bars = intArrayOf(R.id.wp1b, R.id.wp2b, R.id.wp3b, R.id.wp4b, R.id.wp5b)

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val look = WidgetTheme.look(ctx)
            val owner = PreferenceManager(ctx).currentUser
            val recent = if (owner.isEmpty()) emptyList()
                else AppDatabase.getInstance(ctx).progressDao().getAllProgressOnce(owner).sortedByDescending { it.lastReadTimestamp }.take(5)
            val v = RemoteViews(ctx.packageName, R.layout.widget_shelf)
            val columns = when { box.w < 200 -> 2; box.w < 380 -> 3; box.w < 470 -> 4; else -> 5 }
            val col = (box.w - 20) / columns - 8
            val words = box.h >= 104
            val size = box.zoom.coerceAtMost(1.25f)
            val ch = (box.h - 20 - 9 - if (words) WidgetText.height(ctx, R.id.wt1, size) + 2 else 0).coerceAtLeast(36)
            val cw = minOf(col, (ch * 0.72f).toInt())
            for (i in cells.indices) {
                val b = recent.getOrNull(i)
                // an empty place keeps its room, so one book does not stand in the middle
                v.setViewVisibility(cells[i], if (i >= columns) View.GONE else if (b == null) View.INVISIBLE else View.VISIBLE)
                if (b == null || i >= columns) { v.setImageViewResource(imgs[i], 0); continue }
                val title = prettyTitle(b.bookName.ifEmpty { L.t("Book", "كتاب") })
                WidgetText.set(ctx, v, titles[i], title, col, size = size)
                v.show(titles[i], words)
                v.setProgressBar(bars[i], 100, b.percent.coerceIn(0, 100), false)
                v.setImageViewBitmap(imgs[i], WidgetPictures.book(ctx, WidgetKit.thumb(ctx, b.bookId), title, cw, ch, look))
                v.setContentDescription(imgs[i], title)
                v.setOnClickPendingIntent(cells[i], WidgetKit.open(ctx, 20 + i, Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_OPEN_BOOK_ID, b.bookId)))
            }
            v.show(R.id.wbRow, recent.isNotEmpty()); v.show(R.id.wbEmpty, recent.isEmpty())
            WidgetText.set(ctx, v, R.id.wbEmpty, L.t("The books you read will be here", "ستظهر هنا الكتب التي تقرؤها"), box.w - 24, 2)
            v.setOnClickPendingIntent(R.id.wbRoot, WidgetKit.open(ctx, 19, Intent(ctx, HomeActivity::class.java)))
            return WidgetTheme.finish(ctx, box, v, look, primary = titles, secondary = intArrayOf(R.id.wbEmpty), progress = bars)
        }
    }
}
