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
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.prayer.PrayerWidget
import com.pdfreader.app.prayer.Ramadan
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.tafsir.TafsirActivity
import com.pdfreader.app.ui.home.HomeActivity
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/** Shared helpers for the small home-screen widgets below. */
internal object WidgetKit {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Loads a saved cover for a widget at the largest size that is still safe for the widget memory limit.
     * The old code decoded at a quarter of the size and then the launcher stretched it, which looked blurry.
     */
    fun cover(file: File, maxWidth: Int): android.graphics.Bitmap? {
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

    /** Redraws every widget that follows the prayer times (called whenever the prayer alarm is re-armed). */
    fun refreshPrayerWidgets(ctx: Context) {
        NextPrayerWidget.refresh(ctx); PrayerListWidget.refresh(ctx); AyahWidget.refresh(ctx); AzkarWidget.refresh(ctx); SunnahWidget.refresh(ctx); FridayWidget.refresh(ctx)
    }

    /** Redraws the widgets that follow reading. */
    fun refreshReadingWidgets(ctx: Context) { StreakWidget.refresh(ctx); ShelfWidget.refresh(ctx) }
}

/** Small: the next prayer with a countdown. In Ramadan it shows the next end of the fast (imsak or iftar) instead. */
class NextPrayerWidget : com.pdfreader.app.widget.BookyWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context.applicationContext, manager, ids)
        PrayerScheduler.schedule(context.applicationContext)
    }

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = WidgetKit.ids(app, NextPrayerWidget::class.java)
            if (ids.isNotEmpty()) render(app, AppWidgetManager.getInstance(app), ids)
        }

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val st = PrayerStore(ctx)
            val s = st.setup()
            val now = System.currentTimeMillis()
            val date = LocalDate.now(s.zone)
            val v = RemoteViews(ctx.packageName, R.layout.widget_next_prayer)
            val at: Long
            val iq = com.pdfreader.app.prayer.PrayerCountdown.waiting(st, now)
            if (iq != null) {
                at = iq.iqamaAt
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnTag, L.t("${iq.word} in", "${iq.word} بعد"))
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnName, iq.name)
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnTime, java.time.Instant.ofEpochMilli(at).atZone(s.zone).let { com.pdfreader.app.ui.base.L.n(PrayerCalc.clock(it.hour * 60 + it.minute)) })
            } else if (com.pdfreader.app.prayer.Duha.inWidgets(st, now) != null) {
                val d = com.pdfreader.app.prayer.Duha.inWidgets(st, now)!!
                at = d.target
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnTag, if (d.running) L.t("Ends in", "ينتهي بعد") else L.t("Starts in", "يبدأ بعد"))
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnName, L.t("Duha", "الضحى"))
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnTime, d.window.startClock + " – " + d.window.endClock)
            } else if (st.ramadanActive(date)) {
                val ph = Ramadan.phase(s, st.imsakMinutes, now)
                at = ph.target
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnTag, L.t("Ramadan", "رمضان"))
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnName, if (ph.fasting) L.t("Iftar", "الإفطار") else L.t("Imsak", "الإمساك"))
                val mins = ((at - date.atStartOfDay(s.zone).toInstant().toEpochMilli()) / 60_000L).toInt()
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnTime, com.pdfreader.app.ui.base.L.n(PrayerCalc.clock(mins)))
            } else {
                val (p, t) = PrayerWidget.next(ctx, now)
                at = t
                val today = PrayerCalc.day(date, s)
                val shown = if (today.millis(Prayer.ISHA) <= now) PrayerCalc.day(date.plusDays(1), s) else today
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnTag, L.t("Next prayer", "الصلاة القادمة"))
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnName, st.name(p, shown.date))
                com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wnTime, com.pdfreader.app.ui.base.L.n(shown.clock(p)))
            }
            v.setChronometerCountDown(R.id.wnChrono, true)
            v.setChronometer(R.id.wnChrono, SystemClock.elapsedRealtime() + (at - now), null, true)
            v.setOnClickPendingIntent(R.id.wnRoot, PrayerScheduler.open(ctx))
            WidgetTheme.finish(ctx, manager, ids, v, WidgetTheme.look(ctx),
                primary = intArrayOf(R.id.wnTime, R.id.wnChrono), secondary = intArrayOf(R.id.wnTag), accent = intArrayOf(R.id.wnName))
        }
    }
}

/** Tall: the five times, the next one highlighted with the time left. */
class PrayerListWidget : com.pdfreader.app.widget.BookyWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context.applicationContext, manager, ids)
        PrayerScheduler.schedule(context.applicationContext)
    }

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = WidgetKit.ids(app, PrayerListWidget::class.java)
            if (ids.isNotEmpty()) render(app, AppWidgetManager.getInstance(app), ids)
        }

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val st = PrayerStore(ctx)
            val s = st.setup()
            val now = System.currentTimeMillis()
            val date = LocalDate.now(s.zone)
            val today = PrayerCalc.day(date, s)
            val iq = com.pdfreader.app.prayer.PrayerCountdown.waiting(st, now)   // the wait for an iqama: that prayer is the marked row
            val shownDay = if (iq == null && today.millis(Prayer.ISHA) <= now) PrayerCalc.day(date.plusDays(1), s) else today
            val order = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
            val next = if (iq != null) iq.prayer else if (today.millis(Prayer.ISHA) <= now) Prayer.FAJR else order.firstOrNull { today.millis(it) > now } ?: Prayer.FAJR
            val ramadan = st.ramadanActive(date)
            val rows = intArrayOf(R.id.wl0Row, R.id.wl1Row, R.id.wl2Row, R.id.wl3Row, R.id.wl4Row)
            val names = intArrayOf(R.id.wl0Name, R.id.wl1Name, R.id.wl2Name, R.id.wl3Name, R.id.wl4Name)
            val times = intArrayOf(R.id.wl0Time, R.id.wl1Time, R.id.wl2Time, R.id.wl3Time, R.id.wl4Time)
            val chronos = intArrayOf(R.id.wl0Chrono, R.id.wl1Chrono, R.id.wl2Chrono, R.id.wl3Chrono, R.id.wl4Chrono)
            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_prayer_list)
            val duha = com.pdfreader.app.prayer.Duha.inWidgets(st, now)
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wlHead, if (duha == null) st.placeLabel
                else L.t("Duha ${duha.window.startClock} – ${duha.window.endClock}", "الضحى ${duha.window.startClock} – ${duha.window.endClock}"), 300)
            for ((i, p) in order.withIndex()) {
                val isNext = p == next
                com.pdfreader.app.widget.WidgetText.set(ctx, v, names[i], if (ramadan && p == Prayer.MAGHRIB) L.t("Maghrib · Iftar", "المغرب · الإفطار") else st.name(p, shownDay.date) + if (iq?.prayer == p) " · " + iq.word else "")
                com.pdfreader.app.widget.WidgetText.set(ctx, v, times[i], com.pdfreader.app.ui.base.L.n(shownDay.clock(p)))
                com.pdfreader.app.widget.WidgetText.ink(v, names[i], if (isNext) look.accent else look.secondary)
                com.pdfreader.app.widget.WidgetText.ink(v, times[i], if (isNext) look.accent else look.secondary)
                v.setInt(rows[i], "setBackgroundColor", if (isNext) look.soft else 0)
                if (isNext) {
                    val at = if (iq != null) iq.iqamaAt else if (today.millis(p) > now) today.millis(p) else PrayerCalc.day(date.plusDays(1), s).millis(p)
                    v.setViewVisibility(chronos[i], View.VISIBLE)
                    v.setChronometerCountDown(chronos[i], true)
                    v.setChronometer(chronos[i], SystemClock.elapsedRealtime() + (at - now), null, true)
                } else v.setViewVisibility(chronos[i], View.GONE)
            }
            v.setOnClickPendingIntent(R.id.wlRoot, PrayerScheduler.open(ctx))
            WidgetTheme.finish(ctx, manager, ids, v, look, secondary = intArrayOf(R.id.wlHead), accent = chronos)
        }
    }
}

/** Small: reading streak and today's page goal. */
class StreakWidget : com.pdfreader.app.widget.BookyWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context.applicationContext, manager, ids)

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = WidgetKit.ids(app, StreakWidget::class.java)
            if (ids.isNotEmpty()) render(app, AppWidgetManager.getInstance(app), ids)
        }

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val prefs = PreferenceManager(ctx)
            val goal = prefs.dailyPageGoal.coerceAtLeast(1); val today = prefs.pagesToday; val streak = prefs.readingStreakDays
            val v = RemoteViews(ctx.packageName, R.layout.widget_streak)
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wsStreak, "🔥 " + PrayerUi.ar(streak.toString()))
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wsLabel, if (streak == 1) L.t("day streak", "يوم متتالٍ") else L.t("days streak", "أيام متتالية"))
            v.setProgressBar(R.id.wsBar, 100, (today * 100 / goal).coerceIn(0, 100), false)
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wsToday, if (today >= goal) L.t("✓ Today's goal done", "✓ أنجزت هدف اليوم") else L.t("Today $today of $goal pages", "اليوم ${PrayerUi.ar(today.toString())} من ${PrayerUi.ar(goal.toString())} صفحة"))
            v.setOnClickPendingIntent(R.id.wsRoot, WidgetKit.open(ctx, 11, Intent(ctx, HomeActivity::class.java)))
            WidgetTheme.finish(ctx, manager, ids, v, WidgetTheme.look(ctx), primary = intArrayOf(R.id.wsToday),
                secondary = intArrayOf(R.id.wsLabel), accent = intArrayOf(R.id.wsStreak), progress = intArrayOf(R.id.wsBar))
        }
    }
}

/** Small: how far today's morning, evening and sleep azkar are; tap opens the azkar. */
class AzkarWidget : com.pdfreader.app.widget.BookyWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context.applicationContext, manager, ids)

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = WidgetKit.ids(app, AzkarWidget::class.java)
            if (ids.isNotEmpty()) render(app, AppWidgetManager.getInstance(app), ids)
        }

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val st = com.pdfreader.app.azkar.AzkarStore(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_azkar)
            var done = 0; var total = 0
            val lines = ArrayList<String>()
            for (s in com.pdfreader.app.azkar.AzkarSections.DAILY) {
                val c = com.pdfreader.app.azkar.AzkarCards.load(ctx, s.id)
                val d = st.done(s.id, c)
                done += d; total += c.size
                lines += (if (d >= c.size && c.isNotEmpty()) "✓ " else "") + s.title
            }
            val pct = if (total == 0) 0 else done * 100 / total
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.waTitle, L.t("Today's azkar", "أذكار اليوم"))
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.waPercent, PrayerUi.ar("$pct%"))
            v.setProgressBar(R.id.waBar, 100, pct, false)
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.waDetail, lines.joinToString(" · "), 250, 2)
            v.setOnClickPendingIntent(R.id.waRoot, WidgetKit.open(ctx, 12, Intent(ctx, com.pdfreader.app.azkar.AzkarActivity::class.java)))
            WidgetTheme.finish(ctx, manager, ids, v, WidgetTheme.look(ctx), primary = intArrayOf(R.id.waDetail),
                secondary = intArrayOf(R.id.waTitle), accent = intArrayOf(R.id.waPercent), progress = intArrayOf(R.id.waBar))
        }
    }
}

/** Wide: one ayah a day (chosen from the shorter ayahs so it fits); tap opens its tafsir. */
class AyahWidget : com.pdfreader.app.widget.BookyWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        WidgetKit.scope.launch { try { render(app, manager, ids) } finally { pending.finish() } }
    }

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = WidgetKit.ids(app, AyahWidget::class.java)
            if (ids.isNotEmpty()) WidgetKit.scope.launch { render(app, AppWidgetManager.getInstance(app), ids) }
        }

        /** Today's ayah, the same for the whole day. */
        fun todayG(ctx: Context): Int {
            val ayat = QuranData.ayat(ctx)
            val pool = ayat.indices.filter { ayat[it].length in 18..58 }
            val day = LocalDate.now().toEpochDay()
            if (pool.isEmpty()) return 0
            return pool[((day * 7919L) % pool.size).toInt()]
        }

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val g = todayG(ctx)
            val idx = QuranData.index(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_ayah)
            val ayah = QuranData.ayah(ctx, g)
            val look = WidgetTheme.look(ctx)
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wyRef, L.t("Surah ${idx.surahOf(g).name}", "سورة ${idx.surahOf(g).name}"))       // the number is in the ring at the end of the ayah
            v.setContentDescription(R.id.wyPic, "$ayah ${idx.label(g)}")
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wyLabel, com.pdfreader.app.ui.base.L.t("Ayah of the day", "آية اليوم"))
            v.setOnClickPendingIntent(R.id.wyRoot, WidgetKit.open(ctx, 12, Intent(ctx, TafsirActivity::class.java).putExtra(TafsirActivity.EXTRA_G, g)))
            WidgetTheme.finish(ctx, manager, ids, v, look, secondary = intArrayOf(R.id.wyRef), accent = intArrayOf(R.id.wyLabel)) { one, id ->
                val (w, h) = WidgetPictures.size(ctx, manager, id)
                one.setImageViewBitmap(R.id.wyPic, WidgetPictures.ayah(ctx, ayah, idx.ayahOf(g), w - 32, (h - 40).coerceAtLeast(26), look.primary, look.accent))
            }
        }
    }
}

/** Wide: the three books read most recently; a tap opens the book. */
class ShelfWidget : com.pdfreader.app.widget.BookyWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        val pending = goAsync()
        WidgetKit.scope.launch { try { render(app, manager, ids) } finally { pending.finish() } }
    }

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val ids = WidgetKit.ids(app, ShelfWidget::class.java)
            if (ids.isNotEmpty()) WidgetKit.scope.launch { render(app, AppWidgetManager.getInstance(app), ids) }
        }

        private suspend fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val prefs = PreferenceManager(ctx)
            val owner = prefs.currentUser
            val recent = if (owner.isEmpty()) emptyList()
                else AppDatabase.getInstance(ctx).progressDao().getAllProgressOnce(owner).sortedByDescending { it.lastReadTimestamp }.take(3)
            val imgs = intArrayOf(R.id.wb1, R.id.wb2, R.id.wb3)
            val titles = intArrayOf(R.id.wt1, R.id.wt2, R.id.wt3)
            val bars = intArrayOf(R.id.wp1b, R.id.wp2b, R.id.wp3b)
            val covers = arrayOfNulls<android.graphics.Bitmap>(3)
            val v = RemoteViews(ctx.packageName, R.layout.widget_shelf)
            for (i in 0..2) {
                val b = recent.getOrNull(i)
                if (b == null) { v.setViewVisibility(imgs[i], View.INVISIBLE); com.pdfreader.app.widget.WidgetText.set(ctx, v, titles[i], ""); v.setViewVisibility(bars[i], View.INVISIBLE); continue }
                v.setViewVisibility(imgs[i], View.VISIBLE)
                com.pdfreader.app.widget.WidgetText.set(ctx, v, titles[i], L.n(prettyTitle(b.bookName.ifEmpty { L.t("Book", "كتاب") })), 100)
                v.setViewVisibility(bars[i], View.VISIBLE)
                v.setProgressBar(bars[i], 100, b.percent.coerceIn(0, 100), false)
                val thumb = File(File(ctx.getExternalFilesDir(null), "thumbs"), "${b.bookId}.png")
                if (thumb.exists()) covers[i] = WidgetKit.cover(thumb, 300)
                val intent = Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_OPEN_BOOK_ID, b.bookId)
                v.setOnClickPendingIntent(imgs[i], WidgetKit.open(ctx, 20 + i, intent))
            }
            v.setOnClickPendingIntent(R.id.wbRoot, WidgetKit.open(ctx, 19, Intent(ctx, HomeActivity::class.java)))
            WidgetTheme.finish(ctx, manager, ids, v, WidgetTheme.look(ctx), primary = titles, progress = bars) { one, id ->
                // three covers of exactly one size, whatever the shape of each page
                val (w, h) = WidgetPictures.size(ctx, manager, id)
                val d = ctx.resources.displayMetrics.density.coerceAtMost(2.6f)
                val ch = (h - 24 - 30).coerceAtLeast(40)
                val cw = minOf((w - 24 - 24) / 3, (ch * 0.74f).toInt())
                for (i in 0..2) covers[i]?.let { one.setImageViewBitmap(imgs[i], WidgetPictures.cover(it, (cw * d).toInt(), (ch * d).toInt(), 10 * d)) }
            }
        }
    }
}
