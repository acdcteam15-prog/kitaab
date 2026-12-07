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
            val v = RemoteViews(ctx.packageName, R.layout.widget_prayer)
            v.setTextViewText(R.id.wpPlace, st.placeName + " · " + PrayerHijri.hijriText(date, st.hijriShift))
            v.setTextViewText(R.id.wpName, p.ar)
            v.setTextViewText(R.id.wpTime, shown.clock(p))
            v.setChronometerCountDown(R.id.wpChrono, true)
            v.setChronometer(R.id.wpChrono, SystemClock.elapsedRealtime() + (at - now), null, true)
            val cols = intArrayOf(R.id.wp1, R.id.wp2, R.id.wp3, R.id.wp4, R.id.wp5)
            val order = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
            for ((i, q) in order.withIndex()) {
                v.setTextViewText(cols[i], q.ar + "\n" + shown.clock(q))
                v.setTextColor(cols[i], if (q == p) 0xFFD8B24A.toInt() else 0xCCFFFFFF.toInt())
            }
            v.setOnClickPendingIntent(R.id.wpRoot, PrayerScheduler.open(ctx))
            manager.updateAppWidget(ids, v)
        }
    }
}
