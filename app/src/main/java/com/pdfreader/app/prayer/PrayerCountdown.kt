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
    const val IQAMA_ID = 7191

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
        ensureChannel(app)
        val text = PrayerUi.ar(PrayerCalc.clock(minuteOfDay(at, st)))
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

    private fun ensureChannel(app: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
            NotificationChannel(CHANNEL, L.t("Countdowns", "العدّادات"), NotificationManager.IMPORTANCE_LOW).apply {
                description = L.t("Silent countdowns: to the next prayer, and to the iqama after the adhan", "عدّادات هادئة: للصلاة القادمة وللإقامة بعد الأذان")
                setSound(null, null); enableVibration(false); setShowBadge(false); lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            })
    }

    /**
     * Right after the call to prayer [p] (at [prayerAt]): a silent notification that counts down to the iqama and removes itself
     * when the iqama comes. Nothing is shown at any other time. Off when the person set no iqama gap for that prayer.
     */
    fun iqama(ctx: Context, p: Prayer, prayerAt: Long) {
        val app = ctx.applicationContext
        val st = PrayerStore(app)
        val nm = NotificationManagerCompat.from(app)
        if (!st.iqamaCountdown || !p.isPrayer || !nm.areNotificationsEnabled()) return
        val gap = st.iqama(p)
        if (gap <= 0) return
        val iqamaAt = prayerAt + gap * 60_000L
        val left = iqamaAt - System.currentTimeMillis()
        if (left <= 0) return                                   // the event came very late: the iqama has already passed
        ensureChannel(app)
        val clock = PrayerUi.ar(PrayerCalc.clock(minuteOfDay(iqamaAt, st)))
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(L.t("Iqama of ${p.label} in", "الإقامة لصلاة ${p.label} بعد")).setContentText(L.t("At ", "الساعة ") + clock)
            .setWhen(iqamaAt).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setTimeoutAfter(left).setOnlyAlertOnce(true).setSilent(true).setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS).setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(PrayerScheduler.open(app)).build()
        try { nm.notify(IQAMA_ID, n) } catch (_: SecurityException) {}
    }

    private fun minuteOfDay(at: Long, st: PrayerStore): Int {
        val z = java.time.Instant.ofEpochMilli(at).atZone(st.setup().zone)
        return z.hour * 60 + z.minute
    }
}
