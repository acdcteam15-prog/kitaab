package com.pdfreader.app.prayer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import java.time.LocalDate

/**
 * A quiet, always-there notification that counts down to the next prayer and is readable on the lock screen.
 * The system draws the countdown itself (a chronometer), so it ticks without the app running; the app only
 * replaces it at each prayer time ([PrayerScheduler] calls [update] at every time event and whenever it re-arms).
 */
object PrayerCountdown {
    const val CHANNEL = "prayer_countdown"
    const val ID = 7190

    /** The next time after [now] (today's or tomorrow's) as the prayer and its moment. */
    fun next(st: PrayerStore, now: Long = System.currentTimeMillis()): Pair<Prayer, Long>? {
        val s = st.setup()
        val today = LocalDate.now(s.zone)
        for (k in 0..2) {
            val day = PrayerCalc.day(today.plusDays(k.toLong()), s)
            for (p in Prayer.values()) { val t = day.millis(p); if (t > now) return p to t }
        }
        return null
    }

    fun update(ctx: Context) {
        val app = ctx.applicationContext
        val st = PrayerStore(app)
        val nm = NotificationManagerCompat.from(app)
        if (!st.lockCountdown) { nm.cancel(ID); return }
        if (!nm.areNotificationsEnabled()) return
        val (p, at) = next(st) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                NotificationChannel(CHANNEL, L.t("Next prayer countdown", "العد التنازلي للصلاة القادمة"), NotificationManager.IMPORTANCE_LOW).apply {
                    description = L.t("A silent countdown to the next prayer, shown on the lock screen", "عدّاد هادئ للصلاة القادمة يظهر على شاشة القفل")
                    setSound(null, null); enableVibration(false); setShowBadge(false); lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                })
        }
        val clock = PrayerUi.ar(PrayerCalc.clock(minuteOfDay(at, st)))
        val gap = st.iqama(p)
        val text = if (gap > 0 && p.isPrayer) clock + "  ·  " + L.t("Iqama ", "الإقامة ") + PrayerUi.ar(PrayerCalc.clock(minuteOfDay(at, st) + gap)) else clock
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(L.t("Next: ${p.label}", "القادمة: ${p.label}")).setContentText(text)
            .setWhen(at).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS).setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(PrayerScheduler.open(app)).build()
        try { nm.notify(ID, n) } catch (_: SecurityException) {}
    }

    private fun minuteOfDay(at: Long, st: PrayerStore): Int {
        val z = java.time.Instant.ofEpochMilli(at).atZone(st.setup().zone)
        return z.hour * 60 + z.minute
    }
}
