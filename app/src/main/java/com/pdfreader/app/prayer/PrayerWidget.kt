package com.pdfreader.app.prayer

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.widget.RemoteViews
import com.pdfreader.app.R
import java.time.LocalDate

/** Home-screen widget: the next prayer with a live countdown, and the day's five times. Redrawn at every prayer time. */
class PrayerWidget : AppWidgetProvider() {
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
            val shown = if (at > today.millis(Prayer.ISHA) && today.millis(Prayer.ISHA) <= now) PrayerCalc.day(date.plusDays(1), s) else today
            val look = com.pdfreader.app.widget.WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_prayer)
            v.setTextViewText(R.id.wpName, p.label)
            v.setChronometerCountDown(R.id.wpChrono, true)
            v.setChronometer(R.id.wpChrono, SystemClock.elapsedRealtime() + (at - now), null, true)
            val cols = intArrayOf(R.id.wp1, R.id.wp2, R.id.wp3, R.id.wp4, R.id.wp5)
            val order = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
            for ((i, q) in order.withIndex()) {
                v.setTextViewText(cols[i], q.label + "\n" + shown.clock(q))
                v.setTextColor(cols[i], if (q == p) look.accent else look.secondary)
                // the next prayer sits in a soft pill of the theme's accent (Android 12 and later; older versions keep the gold pill)
                if (q == p && android.os.Build.VERSION.SDK_INT >= 31) {
                    v.setInt(cols[i], "setBackgroundResource", R.drawable.bg_widget_chip_tint)
                    v.setColorStateList(cols[i], "setBackgroundTintList", android.content.res.ColorStateList.valueOf(look.soft))
                } else v.setInt(cols[i], "setBackgroundResource", if (q == p) R.drawable.bg_widget_chip else 0)
            }
            v.setOnClickPendingIntent(R.id.wpRoot, PrayerScheduler.open(ctx))
            com.pdfreader.app.widget.WidgetTheme.finish(ctx, manager, ids, v, look, primary = intArrayOf(R.id.wpChrono),
                accent = intArrayOf(R.id.wpName), dividers = intArrayOf(R.id.wpDiv))
        }
    }
}
