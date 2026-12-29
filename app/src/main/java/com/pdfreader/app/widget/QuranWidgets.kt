package com.pdfreader.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.quran.QuranChoices
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.quran.QuranHomeActivity
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranOrigin
import com.pdfreader.app.quran.QuranReaderActivity
import com.pdfreader.app.quran.QuranStore
import com.pdfreader.app.ui.base.L

/** The surah of each [SurahWidget] on the home screen (1..114; 0 = not chosen yet). */
internal object SurahShortcuts {
    private fun key(id: Int) = "surah_$id"

    fun of(ctx: Context, id: Int): Int = WidgetPrefs.file(ctx).getInt(key(id), 0).coerceIn(0, 114)
    fun set(ctx: Context, id: Int, surah: Int) = WidgetPrefs.file(ctx).edit().putInt(key(id), surah.coerceIn(1, 114)).apply()

    fun forget(ctx: Context, ids: IntArray) {
        val e = WidgetPrefs.file(ctx).edit()
        for (i in ids) e.remove(key(i))
        e.apply()
    }

    /** The phone was restored from a backup and the widgets have new numbers. */
    fun move(ctx: Context, from: IntArray, to: IntArray) {
        val was = from.map { of(ctx, it) }
        forget(ctx, from)
        for (i in to.indices) was.getOrNull(i)?.takeIf { it > 0 }?.let { set(ctx, to[i], it) }
    }

    /** Asks the launcher to put a shortcut to [surah] on the home screen. False when this launcher cannot. */
    fun pin(ctx: Context, surah: Int): Boolean {
        val m = AppWidgetManager.getInstance(ctx)
        if (!m.isRequestPinAppWidgetSupported) return false
        // Android adds the number of the new widget to this intent, so it has to be a mutable one; it names its receiver
        val done = PendingIntent.getBroadcast(ctx, 7550, Intent(ctx, SurahPinReceiver::class.java).setData(Uri.parse("booky://pin/$surah")),
            PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return runCatching { m.requestPinAppWidget(ComponentName(ctx, SurahWidget::class.java), null, done) }.getOrDefault(false)
    }
}

/** The launcher has added the shortcut asked for by [SurahShortcuts.pin]. */
class SurahPinReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val surah = intent.data?.lastPathSegment?.toIntOrNull() ?: return
        if (id == 0 || surah !in 1..114) return
        SurahShortcuts.set(ctx, id, surah)
        SurahWidget.refresh(ctx)
        val pending = goAsync()
        WidgetKit.whenDrawn { pending.finish() }
    }
}

/** One cell and more: a surah the person chose. A tap opens it at its first ayah, the small button plays it. */
class SurahWidget : BookyWidget() {
    override val face: WidgetFace get() = SurahWidget

    override fun onDeleted(context: Context, ids: IntArray) { super.onDeleted(context, ids); SurahShortcuts.forget(context, ids) }

    override fun onRestored(context: Context, oldIds: IntArray, newIds: IntArray) {
        super.onRestored(context, oldIds, newIds)
        SurahShortcuts.move(context, oldIds, newIds)
    }

    internal companion object : WidgetFace(SurahWidget::class.java, 180, 74) {
        /** The surah that is being recited now, 0 = none. */
        @Volatile private var heard = 0

        /** Told by [QuranPlayerWidget.now]; redraws only when the button of a shortcut has to change. */
        fun playing(ctx: Context, on: Boolean, g: Int) {
            val now = if (on && g in 0 until QuranIndex.TOTAL) QuranData.index(ctx).surahOf(g).number else 0
            if (now == heard) return
            heard = now
            refresh(ctx)
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            // in the list of widgets (id 0) it shows Al-Kahf
            val surah = if (box.id == 0) 18 else SurahShortcuts.of(ctx, box.id)
            val look = WidgetTheme.look(ctx)
            val tall = box.w < 120 || box.h >= 118
            val v = RemoteViews(ctx.packageName, if (tall) R.layout.widget_surah_tall else R.layout.widget_surah)
            val s = QuranData.index(ctx).surahs.getOrNull(surah - 1)
            val play = s != null && (if (tall) box.h >= 118 else box.w >= 150)
            val sub = if (tall) box.h >= 100 && box.w >= 90 else box.h >= 58
            val size = if (tall) minOf(box.w / 120f, box.h / 130f).coerceIn(0.62f, 1.5f) else minOf(box.w / 180f, box.h / 66f).coerceIn(0.7f, 1.4f)
            val star = if (tall) (box.h - 16 - (if (play) 46 else 0) - 34 * size - (if (sub) 18 * size else 0f)).toInt().coerceIn(0, minOf(76, box.w - 20))
                else minOf(box.h - 12, 48)
            v.show(R.id.wuBadge, star >= 22 && (tall || box.w >= 110))
            v.setImageViewBitmap(R.id.wuBadge, WidgetPictures.badge(ctx, star, surah, look, full = s != null && heard == surah))
            val room = if (tall) box.w - 16 else box.w - 22 - (if (box.w >= 110) star + 8 else 0) - (if (play) 46 else 0)
            WidgetText.set(ctx, v, R.id.wuName, s?.name ?: L.t("Choose", "اختر سورة"), room, size = size)
            WidgetText.set(ctx, v, R.id.wuSub, if (s == null) L.t("Tap here", "اضغط هنا") else L.t("${s.ayahCount} ayat", L.ayatAr(s.ayahCount)) + " · " + QuranOrigin.name(s.meccan), room, size = size)
            v.show(R.id.wuSub, sub)
            v.show(R.id.wuPlayBox, play)
            if (s == null) {
                v.setOnClickPendingIntent(R.id.wuRoot, WidgetKit.open(ctx, 25, SurahPickActivity.intent(ctx, box.id)))
            } else {
                val open = WidgetKit.open(ctx, 26, Intent(ctx, QuranReaderActivity::class.java).setData(Uri.parse("booky://surah/$surah")).putExtra(QuranReaderActivity.EXTRA_G, s.start))
                v.setOnClickPendingIntent(R.id.wuRoot, open)
                val on = heard == surah
                v.setImageViewResource(R.id.wuPlay, if (on) R.drawable.ic_q_pause else R.drawable.ic_q_play)
                v.setContentDescription(R.id.wuPlay, if (on) L.t("Pause", "إيقاف مؤقت") else L.t("Play the surah", "تشغيل السورة"))
                WidgetText.ink(v, R.id.wuPlay, WidgetTheme.pill(v, R.id.wuPlayBox, true, look) ?: look.accent)
                // a reading without audio on this phone: the mushaf opens, and gets it there
                v.setOnClickPendingIntent(R.id.wuPlayBox, if (on || QuranChoices.audioReciter(ctx) != null) QuranPlayerReceiver.surah(ctx, surah, on) else open)
            }
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wuName), secondary = intArrayOf(R.id.wuSub))
        }
    }
}

/** Wide, one row: continue reading, search, the favourite ayahs, and play or pause. */
class QuranBarWidget : BookyWidget() {
    override val face: WidgetFace get() = QuranBarWidget

    internal companion object : WidgetFace(QuranBarWidget::class.java, 330, 74) {
        @Volatile private var playing = false

        fun playing(ctx: Context, on: Boolean) { if (on != playing) { playing = on; refresh(ctx) } }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_quran_bar)
            val cells = intArrayOf(R.id.wkc1, R.id.wkc2, R.id.wkc3, R.id.wkc4)
            val icons = intArrayOf(R.id.wki1, R.id.wki2, R.id.wki3, R.id.wki4)
            val words = intArrayOf(R.id.wkt1, R.id.wkt2, R.id.wkt3, R.id.wkt4)
            val names = listOf(L.t("Continue", "متابعة"), L.t("Search", "بحث"), L.t("Favourites", "المفضلة"), if (playing) L.t("Pause", "إيقاف") else L.t("Listen", "استماع"))
            for (i in cells.indices) {
                // the first one, continue reading, is the filled one
                val on = WidgetTheme.pill(v, cells[i], i == 0, look)
                WidgetText.set(ctx, v, words[i], names[i], (box.w - 16) / 4 - 10)
                WidgetText.ink(v, icons[i], on ?: look.accent)
                WidgetText.ink(v, words[i], on ?: look.primary)
                v.show(words[i], box.h >= 58)
                v.setContentDescription(cells[i], names[i])
            }
            v.setImageViewResource(R.id.wki4, if (playing) R.drawable.ic_q_pause else R.drawable.ic_q_play)
            // without a place in it the mushaf opens where the person stopped, also when that changed since the widget was drawn
            val read = WidgetKit.open(ctx, 27, Intent(ctx, QuranReaderActivity::class.java))
            fun home(code: Int, extra: Intent.() -> Unit) = WidgetKit.open(ctx, code, Intent(ctx, QuranHomeActivity::class.java).setData(Uri.parse("booky://quran/$code")).apply(extra))
            v.setOnClickPendingIntent(R.id.wkc1, read)
            v.setOnClickPendingIntent(R.id.wkc2, home(28) { putExtra(QuranHomeActivity.EXTRA_SEARCH, true) })
            v.setOnClickPendingIntent(R.id.wkc3, home(29) { putExtra(QuranHomeActivity.EXTRA_TAB, QuranHomeActivity.TAB_SAVED) })
            v.setOnClickPendingIntent(R.id.wkc4, if (playing || QuranChoices.audioReciter(ctx) != null) WidgetKit.tap(ctx, 7540, QuranPlayerReceiver::class.java, QuranPlayerReceiver.TOGGLE) else read)
            return WidgetTheme.finish(ctx, box, v, look)
        }
    }
}

/** Two rows and more: the favourite ayahs, the newest first, as many as the height allows. */
class SavedAyatWidget : BookyWidget() {
    override val face: WidgetFace get() = SavedAyatWidget

    internal companion object : WidgetFace(SavedAyatWidget::class.java, 330, 160) {
        private val rows = intArrayOf(R.id.wvr1, R.id.wvr2, R.id.wvr3, R.id.wvr4, R.id.wvr5)
        private val names = intArrayOf(R.id.wvn1, R.id.wvn2, R.id.wvn3, R.id.wvn4, R.id.wvn5)
        private val pics = intArrayOf(R.id.wva1, R.id.wva2, R.id.wva3, R.id.wva4, R.id.wva5)
        @Volatile private var lastKey = ""

        private fun saved(ctx: Context) = QuranStore.get(ctx).state.favourites().take(rows.size).map { it.g }

        /** Call after every change of the Quran state: it redraws only when the favourites themselves changed. */
        fun changed(ctx: Context) {
            val app = ctx.applicationContext
            WidgetKit.run { if (WidgetKit.ids(app, cls).isNotEmpty() && saved(app).joinToString() != lastKey) drawAll(app) }
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_saved)
            val idx = QuranData.index(ctx)
            val list = saved(ctx)
            val head = WidgetText.height(ctx, R.id.wvTitle)
            val free = box.h - 20 - head
            val n = (free / 36).coerceIn(1, rows.size)
            val rowH = (free / n) - 4
            WidgetText.set(ctx, v, R.id.wvTitle, L.t("Favourite ayahs", "آياتي المفضلة"), box.w - 60)
            for (i in rows.indices) {
                val g = list.getOrNull(i)?.coerceIn(0, QuranIndex.TOTAL - 1)
                v.setViewVisibility(rows[i], if (i >= n || list.isEmpty()) android.view.View.GONE else if (g == null) android.view.View.INVISIBLE else android.view.View.VISIBLE)
                if (g == null || i >= n) continue
                val name = "${idx.surahOf(g).name} ${idx.ayahOf(g)}"
                WidgetText.set(ctx, v, names[i], name, box.w / 3)
                WidgetText.ink(v, names[i], WidgetTheme.pill(v, rows[i], false, look) ?: look.accent)
                val text = QuranData.ayah(ctx, g)
                v.setImageViewBitmap(pics[i], WidgetPictures.line(ctx, text, (box.w * 0.60f).toInt() - 40, rowH, look.primary, (rowH * 0.52f).coerceIn(14f, 24f)))
                v.setContentDescription(pics[i], text)
                v.setOnClickPendingIntent(rows[i], WidgetKit.open(ctx, 30 + i, Intent(ctx, QuranReaderActivity::class.java).putExtra(QuranReaderActivity.EXTRA_G, g)))
            }
            v.show(R.id.wvEmpty, list.isEmpty())
            WidgetText.set(ctx, v, R.id.wvEmpty, L.t("Tap an ayah in the mushaf, then Favourite, and it will be here", "اضغط على آية في المصحف ثم «المفضلة» لتظهر هنا"), box.w - 40, 2)
            v.setOnClickPendingIntent(R.id.wvRoot, WidgetKit.open(ctx, 35, Intent(ctx, QuranHomeActivity::class.java).setData(Uri.parse("booky://quran/29")).putExtra(QuranHomeActivity.EXTRA_TAB, QuranHomeActivity.TAB_SAVED)))
            if (box.id != 0) lastKey = list.joinToString()
            return WidgetTheme.finish(ctx, box, v, look, secondary = intArrayOf(R.id.wvEmpty), accent = intArrayOf(R.id.wvTitle, R.id.wvStar))
        }
    }
}
