package com.pdfreader.app.prayer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import java.time.LocalDate

/**
 * Silent countdowns that stay readable on the lock screen. The system draws and ticks them itself (a chronometer), so they run
 * without the app; the app only posts / replaces them at each prayer time ([PrayerScheduler] calls [update] and [iqama]).
 *
 *  - [update]: an always-there countdown to the next prayer (off by default).
 *  - [iqama]: from the call to prayer until the iqama, a big live countdown that removes itself at the iqama.
 */
object PrayerCountdown {
    /** Default importance on purpose: a LOW channel is a "silent" one that many phones hide from the lock screen. It has no sound, vibration or pop-up. */
    const val CHANNEL = "prayer_countdown2"
    private const val OLD_CHANNEL = "prayer_countdown"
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
            .setCategory(NotificationCompat.CATEGORY_STATUS).setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(PrayerScheduler.open(app)).build()
        try { nm.notify(ID, n) } catch (_: SecurityException) {}
    }

    private fun ensureChannel(app: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val m = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { m.deleteNotificationChannel(OLD_CHANNEL) }   // the old LOW channel: the lock screen could hide it
        m.createNotificationChannel(
            NotificationChannel(CHANNEL, L.t("Countdowns", "العدّادات"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = L.t("Silent countdowns: to the next prayer, and to the iqama after the adhan", "عدّادات هادئة: للصلاة القادمة وللإقامة بعد الأذان")
                setSound(null, null); enableVibration(false); setShowBadge(false); lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            })
    }

    /**
     * Right after the call to prayer [p] (at [prayerAt]): a live countdown to the iqama that removes itself when the iqama comes.
     * Nothing is shown at any other time. Off when the person set no iqama gap for that prayer.
     *
     * Android 16+: a "live update" (promoted ongoing notification): the countdown also sits in the status bar and on the lock screen.
     * Older Android: a notification with a big system-ticked chronometer of its own (custom layout), so the digits tick on the lock screen too.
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
        val title = L.t("Iqama of ${p.label} in", "الإقامة لصلاة ${p.label} بعد")
        val sub = L.t("At ", "الساعة ") + clock
        val b = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(title).setContentText(sub)
            .setWhen(iqamaAt).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            .setTimeoutAfter(left).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS).setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(PrayerScheduler.open(app))
        if (Build.VERSION.SDK_INT >= 36) {
            // a promoted notification may not have a custom layout: the system's own chronometer is the live countdown
            b.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        } else {
            val rv = RemoteViews(app.packageName, R.layout.notif_iqama)
            rv.setTextViewText(R.id.nqTitle, title)
            rv.setTextViewText(R.id.nqSub, sub)
            rv.setChronometerCountDown(R.id.nqTime, true)
            rv.setChronometer(R.id.nqTime, SystemClock.elapsedRealtime() + left, null, true)
            b.setStyle(NotificationCompat.DecoratedCustomViewStyle()).setCustomContentView(rv).setCustomBigContentView(rv)
        }
        try { nm.notify(IQAMA_ID, b.build()) } catch (_: SecurityException) {}
    }

    private fun minuteOfDay(at: Long, st: PrayerStore): Int {
        val z = java.time.Instant.ofEpochMilli(at).atZone(st.setup().zone)
        return z.hour * 60 + z.minute
    }
}
