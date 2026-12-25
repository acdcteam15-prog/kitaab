package com.pdfreader.app.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.azkar.AzkarCards
import com.pdfreader.app.azkar.AzkarNotes
import com.pdfreader.app.azkar.AzkarReaderActivity
import com.pdfreader.app.azkar.AzkarSections
import com.pdfreader.app.azkar.SunnahStore
import com.pdfreader.app.ui.base.L
import java.time.LocalDate

/** Wide: the sunnah of the day, or a duaa each day; the button changes between the two. A tap opens the whole card. */
class DailyWidget : BookyWidget() {
    override val face: WidgetFace get() = DailyWidget

    internal companion object : WidgetFace(DailyWidget::class.java, 330, 150) {
        fun duaa(ctx: Context): Boolean = WidgetPrefs.file(ctx).getBoolean("daily_duaa", false)
        fun flip(ctx: Context) { WidgetPrefs.file(ctx).edit().putBoolean("daily_duaa", !duaa(ctx)).apply() }

        /** How many times "Another" was tapped today. */
        private fun more(ctx: Context): Int = WidgetPrefs.file(ctx).getString("daily_more", "").orEmpty().split('|').let { if (it.size == 2 && it[0] == LocalDate.now().toString()) it[1].toIntOrNull() ?: 0 else 0 }
        fun another(ctx: Context) { WidgetPrefs.file(ctx).edit().putString("daily_more", "${LocalDate.now()}|${more(ctx) + 1}").apply() }

        /** A duaa from the Quran or the Sunnah, short enough to be read here: section and card, the same for the whole day. */
        private fun duaaOf(ctx: Context, day: LocalDate): Pair<String, Int>? {
            val all = ArrayList<Pair<String, Int>>()
            for (id in listOf("dua_quran", "dua_sunnah")) AzkarCards.load(ctx, id).forEachIndexed { i, c ->
                if (AzkarNotes.strip(AzkarCards.mainText(ctx, c)).length in 12..220) all += id to i
            }
            // a step that has no common factor with the number of cards, so the days go through all of them in a mixed order
            return if (all.isEmpty()) null else all[Math.floorMod(day.toEpochDay() * 7919L, all.size.toLong()).toInt()]
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_daily)
            val look = WidgetTheme.look(ctx)
            val duaa = duaa(ctx)
            // "Another" borrows the card of a later day; 13 weeks keep the day of the week, and are far enough not to spoil tomorrow
            val day = LocalDate.now().plusWeeks(13L * more(ctx))
            val at = if (duaa) duaaOf(ctx, day) else SunnahStore(ctx).pick(day)?.let { it.section to it.index }
            val card = at?.let { AzkarCards.load(ctx, it.first).getOrNull(it.second) }
            val text = card?.let { AzkarNotes.strip(AzkarCards.mainText(ctx, it)).replace('\n', ' ').trim() } ?: ""
            val section = at?.let { AzkarSections.get(it.first)?.title }.orEmpty()
            WidgetText.set(ctx, v, R.id.wdLabel, if (duaa) L.t("Duaa of the day", "دعاء اليوم") else L.t("Sunnah of the day", "سنة اليوم"))
            WidgetText.set(ctx, v, R.id.wdMode, if (duaa) L.t("Sunnah", "سنة") else L.t("Duaa", "دعاء"))
            WidgetText.set(ctx, v, R.id.wdMore, L.t("Another", "غيرها"))
            WidgetTheme.pill(v, R.id.wdModeBox, false, look); WidgetTheme.pill(v, R.id.wdMoreBox, false, look)
            v.show(R.id.wdMoreBox, box.w >= 260)
            v.setOnClickPendingIntent(R.id.wdMoreBox, WidgetKit.tap(ctx, 7534, DailyReceiver::class.java, DailyReceiver.MORE))
            WidgetText.set(ctx, v, R.id.wdRef, card?.title?.let { AzkarNotes.strip(it) }?.takeIf { !duaa && it.isNotBlank() } ?: section, box.w - 28)
            val head = box.h >= 84; val foot = box.h >= 120
            v.show(R.id.wdHead, head); v.show(R.id.wdRef, foot)
            val room = box.h - 21 - (if (head) WidgetText.height(ctx, R.id.wdLabel) + 2 else 0) - if (foot) WidgetText.height(ctx, R.id.wdRef) else 0
            v.setContentDescription(R.id.wdPic, text)
            v.setImageViewBitmap(R.id.wdPic, WidgetPictures.text(ctx, text, box.w - 28, room.coerceAtLeast(28), look.primary, 20f * box.zoom.coerceIn(1f, 1.5f)))
            v.setOnClickPendingIntent(R.id.wdModeBox, WidgetKit.tap(ctx, 7533, DailyReceiver::class.java, DailyReceiver.FLIP))
            val open = Intent(ctx, AzkarReaderActivity::class.java)
            if (at != null) open.putExtra(AzkarReaderActivity.EXTRA_SECTION, at.first).putExtra(AzkarReaderActivity.EXTRA_POS, at.second)
            v.setOnClickPendingIntent(R.id.wdRoot, WidgetKit.open(ctx, 16, open))
            return WidgetTheme.finish(ctx, box, v, look, secondary = intArrayOf(R.id.wdRef), accent = intArrayOf(R.id.wdLabel, R.id.wdMode, R.id.wdMore))
        }
    }
}

/** The buttons of [DailyWidget]. */
class DailyReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) { FLIP -> DailyWidget.flip(ctx); MORE -> DailyWidget.another(ctx); else -> return }
        DailyWidget.refresh(ctx)
        val pending = goAsync()
        WidgetKit.whenDrawn { pending.finish() }
    }

    companion object {
        const val FLIP = "com.pdfreader.app.widget.DAILY_FLIP"
        const val MORE = "com.pdfreader.app.widget.DAILY_MORE"
    }
}
