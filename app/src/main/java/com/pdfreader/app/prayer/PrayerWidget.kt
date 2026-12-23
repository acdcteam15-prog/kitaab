package com.pdfreader.app.prayer

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.widget.RemoteViews
import com.pdfreader.app.R
import java.time.LocalDate

/** Home-screen widget: the next prayer with a live countdown, and the day's five times. Redrawn at every prayer time. */
class PrayerWidget : com.pdfreader.app.widget.BookyWidget() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context.applicationContext, manager, ids)
        PrayerScheduler.schedule(context.applicationContext)
    }

    companion object {
        fun refresh(context: Context) {
            val app = context.applicationContext
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, PrayerWidget::class.java))
            if (ids.isNotEmpty()) render(app, manager, ids)
            com.pdfreader.app.widget.WidgetKit.refreshPrayerWidgets(app)
        }

        /** The next time after now: today's, or tomorrow's Fajr once Isha has passed. Returns the prayer and its moment. */
        fun next(ctx: Context, now: Long = System.currentTimeMillis()): Pair<Prayer, Long> {
            val s = PrayerStore(ctx).setup()
            val today = PrayerCalc.day(LocalDate.now(s.zone), s)
            for (p in Prayer.values()) if (today.millis(p) > now) return p to today.millis(p)
            val tomorrow = PrayerCalc.day(LocalDate.now(s.zone).plusDays(1), s)
            return Prayer.FAJR to tomorrow.millis(Prayer.FAJR)
        }

        private fun render(ctx: Context, manager: AppWidgetManager, ids: IntArray) {
            val st = PrayerStore(ctx)
            val s = st.setup()
            val date = LocalDate.now(s.zone)
            val today = PrayerCalc.day(date, s)
            val now = System.currentTimeMillis()
            val (p, at) = next(ctx, now)
            val shown = if (PrayerCountdown.waiting(st, now) == null && at > today.millis(Prayer.ISHA) && today.millis(Prayer.ISHA) <= now) PrayerCalc.day(date.plusDays(1), s) else today
            val look = com.pdfreader.app.widget.WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_prayer)
            // between an adhan and its iqama (or the Friday khutbah) the countdown is to the iqama, and the running prayer is the filled one
            val iq = PrayerCountdown.waiting(st, now)
            val duha = if (iq == null) Duha.inWidgets(st, now) else null
            val name = st.name(p, java.time.Instant.ofEpochMilli(at).atZone(s.zone).toLocalDate())
            val title = iq?.title ?: if (duha == null) name else if (duha.running) com.pdfreader.app.ui.base.L.t("Duha ends", "نهاية الضحى") else com.pdfreader.app.ui.base.L.t("Duha in", "الضحى بعد")
            com.pdfreader.app.widget.WidgetText.set(ctx, v, R.id.wpName, title, 110)
            v.setChronometerCountDown(R.id.wpChrono, true)
            v.setChronometer(R.id.wpChrono, SystemClock.elapsedRealtime() + ((iq?.iqamaAt ?: duha?.target ?: at) - now), null, true)
            val cells = intArrayOf(R.id.wpc1, R.id.wpc2, R.id.wpc3, R.id.wpc4, R.id.wpc5)
            val names = intArrayOf(R.id.wp1, R.id.wp2, R.id.wp3, R.id.wp4, R.id.wp5)
            val times = intArrayOf(R.id.wp1t, R.id.wp2t, R.id.wp3t, R.id.wp4t, R.id.wp5t)
            val order = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
            // text on the filled pill: dark on a light accent, white on a dark one
            val onAccent = if (androidx.core.graphics.ColorUtils.calculateLuminance(look.accent) > 0.5) 0xFF1B1B1F.toInt() else 0xFFFFFFFF.toInt()
            val rest = ArrayList<Int>(); val restTimes = ArrayList<Int>()
            for ((i, q) in order.withIndex()) {
                com.pdfreader.app.widget.WidgetText.set(ctx, v, names[i], st.name(q, shown.date))
                com.pdfreader.app.widget.WidgetText.set(ctx, v, times[i], com.pdfreader.app.ui.base.L.n(shown.clock(q)))
                val isNext = q == (iq?.prayer ?: p)
                if (isNext && android.os.Build.VERSION.SDK_INT >= 31) {
                    // the next prayer is a filled pill in the theme's accent
                    v.setInt(cells[i], "setBackgroundResource", R.drawable.bg_widget_cell)
                    v.setColorStateList(cells[i], "setBackgroundTintList", android.content.res.ColorStateList.valueOf(look.accent))
                    com.pdfreader.app.widget.WidgetText.ink(v, names[i], onAccent); com.pdfreader.app.widget.WidgetText.ink(v, times[i], onAccent)
                } else if (isNext) {
                    v.setInt(cells[i], "setBackgroundResource", R.drawable.bg_widget_chip)
                    com.pdfreader.app.widget.WidgetText.ink(v, names[i], look.accent); com.pdfreader.app.widget.WidgetText.ink(v, times[i], look.accent)
                } else {
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        v.setInt(cells[i], "setBackgroundResource", R.drawable.bg_widget_cell)
                        v.setColorStateList(cells[i], "setBackgroundTintList", android.content.res.ColorStateList.valueOf(look.divider))
                    } else v.setInt(cells[i], "setBackgroundResource", 0)
                    rest.add(names[i]); restTimes.add(times[i])
                }
            }
            v.setOnClickPendingIntent(R.id.wpRoot, PrayerScheduler.open(ctx))
            com.pdfreader.app.widget.WidgetTheme.finish(ctx, manager, ids, v, look, primary = restTimes.toIntArray() + intArrayOf(R.id.wpChrono),
                secondary = rest.toIntArray(), accent = intArrayOf(R.id.wpName), dividers = intArrayOf(R.id.wpDiv))
        }
    }
}
