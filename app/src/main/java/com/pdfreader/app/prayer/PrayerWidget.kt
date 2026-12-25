package com.pdfreader.app.prayer

import android.content.Context
import android.widget.RemoteViews
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.widget.BookyWidget
import com.pdfreader.app.widget.WidgetBox
import com.pdfreader.app.widget.WidgetFace
import com.pdfreader.app.widget.WidgetText
import com.pdfreader.app.widget.WidgetTheme
import com.pdfreader.app.widget.countTo
import com.pdfreader.app.widget.show
import java.time.LocalDate

/** Home-screen widget: the next prayer with a live countdown, and the day's five times. Redrawn at every prayer time. */
class PrayerWidget : BookyWidget() {
    override val face: WidgetFace get() = PrayerWidget
    override val armsAlarm get() = true

    internal companion object : WidgetFace(PrayerWidget::class.java, 330, 84) {
        val FIVE = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)

        private val cells = intArrayOf(R.id.wpc1, R.id.wpc2, R.id.wpc3, R.id.wpc4, R.id.wpc5)
        private val names = intArrayOf(R.id.wp1, R.id.wp2, R.id.wp3, R.id.wp4, R.id.wp5)
        private val times = intArrayOf(R.id.wp1t, R.id.wp2t, R.id.wp3t, R.id.wp4t, R.id.wp5t)

        /** The next time after now: today's, or tomorrow's Fajr once Isha has passed. Returns the prayer and its moment. */
        fun next(ctx: Context, now: Long = System.currentTimeMillis()): Pair<Prayer, Long> {
            val s = PrayerStore(ctx).setup()
            val today = PrayerCalc.day(LocalDate.now(s.zone), s)
            for (p in Prayer.values()) if (today.millis(p) > now) return p to today.millis(p)
            val tomorrow = PrayerCalc.day(LocalDate.now(s.zone).plusDays(1), s)
            return Prayer.FAJR to tomorrow.millis(Prayer.FAJR)
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val st = PrayerStore(ctx)
            val s = st.setup()
            val date = LocalDate.now(s.zone)
            val today = PrayerCalc.day(date, s)
            val now = System.currentTimeMillis()
            val (p, at) = next(ctx, now)
            // between an adhan and its iqama (or the Friday khutbah) the countdown is to the iqama, and the running prayer is the filled one
            val iq = PrayerCountdown.waiting(st, now)
            val shown = if (iq == null && today.millis(Prayer.ISHA) <= now) PrayerCalc.day(date.plusDays(1), s) else today
            val look = WidgetTheme.look(ctx)
            // two rows high: the countdown stands over the five times, which are then much larger
            val tall = box.h >= 128
            val v = RemoteViews(ctx.packageName, if (tall) R.layout.widget_prayer_tall else R.layout.widget_prayer)
            val size = if (tall) minOf(box.w / 300f, box.h / 140f).coerceIn(0.8f, 1.6f) else box.zoom
            val duha = if (iq == null) Duha.inWidgets(st, now) else null
            val name = st.name(p, java.time.Instant.ofEpochMilli(at).atZone(s.zone).toLocalDate())
            val title = iq?.title ?: if (duha == null) (if (p == Prayer.SUNRISE) L.t("Sunrise", "الشروق") else name)
                else if (duha.running) L.t("Duha ends", "نهاية الضحى") else L.t("Duha in", "الضحى بعد")
            WidgetText.set(ctx, v, R.id.wpName, title, if (tall) box.w / 2 else 130, size = if (tall) size * 1.2f else size)
            v.countTo(R.id.wpChrono, iq?.iqamaAt ?: duha?.target ?: at, now)
            // until sunrise it is still the time of Fajr, so its pill stays filled
            val marked = iq?.prayer ?: if (p == Prayer.SUNRISE) Prayer.FAJR else p
            val pad = ((if (tall) 2 else if (box.h < 74) 3 else 7) * ctx.resources.displayMetrics.density).toInt()
            for ((i, q) in FIVE.withIndex()) {
                WidgetText.set(ctx, v, names[i], st.name(q, shown.date), size = size)
                WidgetText.set(ctx, v, times[i], shown.clock(q), size = size)
                v.show(names[i], tall || box.h >= 52)
                val ink = WidgetTheme.pill(v, cells[i], q == marked, look)
                v.setViewPadding(cells[i], 2, pad, 2, pad)
                WidgetText.ink(v, names[i], ink ?: look.secondary)
                WidgetText.ink(v, times[i], ink ?: look.primary)
            }
            v.setOnClickPendingIntent(R.id.wpRoot, PrayerScheduler.open(ctx))
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wpChrono), accent = intArrayOf(R.id.wpName), dividers = intArrayOf(R.id.wpDiv))
        }
    }
}
