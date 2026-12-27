package com.pdfreader.app.prayer

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import java.time.LocalDate

/**
 * Silent countdowns that stay readable on the lock screen. The system draws and ticks them itself (a chronometer), so they run
 * without the app; the app only posts / replaces them at each prayer time ([PrayerScheduler] calls [update] and [iqama]).
 *
 *  - [update]: an always-there countdown to the next prayer (off by default).
 *  - [iqama]: from the call to prayer until the iqama, a big live countdown with a bar that fills; it removes itself at the iqama,
 *    and [iqamaCame] says so with a soft vibration.
 */
object PrayerCountdown {
    /** Default importance on purpose: a LOW channel is a "silent" one that many phones hide from the lock screen. It has no sound, vibration or pop-up. */
    const val CHANNEL = "prayer_countdown2"
    private const val OLD_CHANNEL = "prayer_countdown"
    const val ID = 7190
    const val IQAMA_ID = 7191
    const val IQAMA_NOW_ID = 7192
    private const val MINUTE = 60_000L
    private const val SOON = 3 * MINUTE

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
        val name = st.name(p, java.time.Instant.ofEpochMilli(at).atZone(st.setup().zone).toLocalDate())
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setColor(com.pdfreader.app.ui.base.Themes.notifyColor(app)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(app))
            .setContentTitle(L.t("Next: $name", "القادمة: $name")).setContentText(text)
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

    /** The wait between an adhan and its iqama. */
    class Iqama(val prayer: Prayer, val adhanAt: Long, val iqamaAt: Long, val friday: Boolean = false) {
        /** "Iqama of Asr", or on Friday "Friday khutbah". */
        val title: String get() = if (friday) L.t("Friday khutbah", "خطبة الجمعة") else L.t("Iqama of ${prayer.label}", "إقامة ${prayer.label}")
        /** What we wait for, in one word. */
        val word: String get() = if (friday) L.t("Khutbah", "الخطبة") else L.t("Iqama", "الإقامة")
        val name: String get() = if (friday) L.t("Jumu'ah", "الجمعة") else prayer.label
        fun left(now: Long) = (iqamaAt - now).coerceAtLeast(0L)
        /** 0 at the adhan, 1 at the iqama. */
        fun passed(now: Long) = ((now - adhanAt).toFloat() / (iqamaAt - adhanAt).coerceAtLeast(1L)).coerceIn(0f, 1f)
        /** The last three minutes: time to stand in the row. */
        fun soon(now: Long) = left(now) <= SOON
    }

    private fun wait(st: PrayerStore, day: DayTimes, p: Prayer): Iqama? {
        val gap = st.wait(day, p)
        if (gap <= 0) return null
        val at = day.millis(p)
        return Iqama(p, at, at + gap * MINUTE, p == Prayer.DHUHR && st.isFriday(day.date))
    }

    /** The iqama we are waiting for right now, or null. Yesterday is looked at too (an Isha iqama that falls after midnight). */
    fun iqamaNow(st: PrayerStore, now: Long = System.currentTimeMillis()): Iqama? {
        val s = st.setup()
        val today = LocalDate.now(s.zone)
        for (k in 0L..1L) {
            val day = PrayerCalc.day(today.minusDays(k), s)
            for (p in Prayer.values()) {
                val q = wait(st, day, p) ?: continue
                if (now >= q.adhanAt && now < q.iqamaAt) return q
            }
        }
        return null
    }

    /** For the widgets, Home and the prayer page: the running wait, or null when the iqama countdown is turned off. */
    fun waiting(st: PrayerStore, now: Long): Iqama? = if (st.iqamaCountdown) iqamaNow(st, now) else null

    /** "17:22" (or "1:05:09"), in the digits of the app language. */
    fun digits(leftMs: Long): String {
        val t = (leftMs + 999L) / 1000L
        return PrayerUi.ar(if (t >= 3600) "%d:%02d:%02d".format(java.util.Locale.US, t / 3600, t % 3600 / 60, t % 60) else "%02d:%02d".format(java.util.Locale.US, t / 60, t % 60))
    }

    /** The iqama countdown that will be shown for the call to prayer [p] at [prayerAt], or null (turned off, no iqama set, too late). */
    fun iqamaFor(ctx: Context, p: Prayer, prayerAt: Long): Iqama? {
        val st = PrayerStore(ctx)
        if (!st.iqamaCountdown || !NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return null
        val s = st.setup()
        val date = java.time.Instant.ofEpochMilli(prayerAt).atZone(s.zone).toLocalDate()
        return wait(st, PrayerCalc.day(date, s), p)?.takeIf { it.iqamaAt > System.currentTimeMillis() && st.iqamaHidden != it.iqamaAt }
    }

    /**
     * Right after a call to prayer: the countdown to the iqama takes the place of the "time for prayer" notification, so there is only one.
     * [alertChannel]: the card itself makes the prayer sound, on that channel; null when the sound comes from elsewhere or there is none.
     */
    fun iqama(ctx: Context, q: Iqama, alertChannel: String?) {
        val app = ctx.applicationContext
        // the "in 10 minutes" reminder has done its work
        NotificationManagerCompat.from(app).cancel(PrayerScheduler.alertId(q.prayer))
        PrayerStore(app).iqamaAlertChannel = if (alertChannel != null) "${q.iqamaAt}|$alertChannel" else ""
        post(app, q, first = true)
    }

    /** The same card as the notification of the adhan player, with a stop button: still one notification while the adhan is heard. */
    fun withAdhan(app: Context, q: Iqama): Notification {
        ensureChannel(app)
        NotificationManagerCompat.from(app).cancel(PrayerScheduler.alertId(q.prayer))
        PrayerStore(app).iqamaAlertChannel = ""
        val now = System.currentTimeMillis()
        armTick(app, q, now)
        return build(app, q, now, CHANNEL, silent = true, adhan = true)
    }

    /** Draws the countdown again if we are between an adhan and its iqama (each minute, after a restart, after a settings change). */
    fun refreshIqama(ctx: Context) {
        val app = ctx.applicationContext
        val st = PrayerStore(app)
        val q = if (st.iqamaCountdown) iqamaNow(st) else null
        if (q == null) { NotificationManagerCompat.from(app).cancel(IQAMA_ID); return }
        post(app, q)
    }

    /**
     * Two looks, chosen in the prayer settings ([PrayerStore.iqamaStyle]):
     *  - card: our own layout with big digits, a bar that fills, and the two times. The digits are a Chronometer, ticked by the system.
     *  - live: the system's own look; on Android 16+ a "live update" that also sits in the status bar.
     * The digits need no work from the app. Only the bar does: [armTick] redraws it once a minute, and only while the phone is awake.
     */
    private fun post(app: Context, q: Iqama, first: Boolean = false) {
        val st = PrayerStore(app)
        val nm = NotificationManagerCompat.from(app)
        if (!st.iqamaCountdown || !nm.areNotificationsEnabled() || st.iqamaHidden == q.iqamaAt) return
        val now = System.currentTimeMillis()
        if (q.iqamaAt <= now) return                            // the event came very late: the iqama has already passed
        ensureChannel(app)
        // A card that made the prayer sound stays on that channel while it is up (moving it away would cut the sound short).
        // If it is gone, after a restart for example, it comes back on the silent one.
        val own = st.iqamaAlertChannel.split("|", limit = 2).takeIf { it.size == 2 && it[0] == q.iqamaAt.toString() }?.get(1)
        val alert = own?.takeIf { first || showing(app) }
        val n = build(app, q, now, alert ?: CHANNEL, silent = alert == null, adhan = PrayerAdhanService.iqamaAt == q.iqamaAt)
        try { nm.notify(IQAMA_ID, n) } catch (_: SecurityException) {}
        armTick(app, q, now)
    }

    private fun showing(app: Context) = runCatching {
        (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).activeNotifications.any { it.id == IQAMA_ID }
    }.getOrDefault(false)

    private fun build(app: Context, q: Iqama, now: Long, channel: String, silent: Boolean, adhan: Boolean): Notification {
        val st = PrayerStore(app)
        val left = (q.iqamaAt - now).coerceAtLeast(1L)
        fun clock(at: Long) = PrayerUi.ar(PrayerCalc.clock(minuteOfDay(at, st)))
        val title = q.title
        val soon = q.soon(now)
        val sub = if (soon) (if (q.friday) L.t("Listen to the khutbah", "أنصت للخطبة") else L.t("Get ready for the prayer", "استعد للصلاة")) else L.t("At ", "الساعة ") + clock(q.iqamaAt)
        val done = (q.passed(now) * 1000).toInt()
        val b = NotificationCompat.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(title).setContentText(sub)
            .setTimeoutAfter(left).setOngoing(true).setOnlyAlertOnce(true).setLocalOnly(true)
            .setCategory(if (silent) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_ALARM)
            .setPriority(if (silent) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(if (soon) ContextCompat.getColor(app, R.color.iqama_soon) else com.pdfreader.app.ui.base.Themes.notifyColor(app)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(app))
            .setContentIntent(PrayerScheduler.open(app))
            .setDeleteIntent(action(app, IqamaReceiver.HIDE, 7111, q.iqamaAt))
        if (silent) b.setSilent(true)
        if (adhan) b.addAction(0, L.t("Stop adhan", "إيقاف الأذان"), PrayerAdhanService.stopIntent(app))
        b.addAction(0, L.t("Adhan azkar", "أذكار الأذان"), PrayerScheduler.sectionIntent(app, "s_adhan", 7106))
        if (!adhan) b.addAction(0, L.t("Hide", "إخفاء"), action(app, IqamaReceiver.HIDE, 7112, q.iqamaAt))
        if (st.iqamaStyle == PrayerStore.IQAMA_LIVE) {
            b.setWhen(q.iqamaAt).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true).setProgress(1000, done, false)
            if (Build.VERSION.SDK_INT >= 36) b.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        } else {
            val base = SystemClock.elapsedRealtime() + left
            val ink = if (soon) ContextCompat.getColor(app, R.color.iqama_soon) else com.pdfreader.app.ui.base.Themes.notifyColor(app)
            fun view(layout: Int) = RemoteViews(app.packageName, layout).apply {
                setTextViewText(R.id.nqTitle, title)
                setTextViewText(R.id.nqSub, sub)
                setChronometerCountDown(R.id.nqTime, true)
                setChronometer(R.id.nqTime, base, null, true)
                setTextColor(R.id.nqTime, ink)
                setProgressBar(R.id.nqBar, 1000, done, false)
            }
            val big = view(R.layout.notif_iqama_big).apply {
                if (!soon) setTextViewText(R.id.nqSub, if (q.friday) L.t("left until the khutbah", "حتى الخطبة") else L.t("left until the iqama", "حتى الإقامة"))   // the time itself stands under the bar
                setTextViewText(R.id.nqFrom, L.t("Adhan ", "الأذان ") + clock(q.adhanAt))
                setTextViewText(R.id.nqTo, q.word + " " + clock(q.iqamaAt))
            }
            b.setShowWhen(false).setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(view(R.layout.notif_iqama)).setCustomBigContentView(big)
        }
        return b.build()
    }

    /**
     * The next minute mark of the wait. RTC without wake-up: while the screen is off nothing runs, and a missed mark is delivered as soon as
     * the phone wakes, so the bar is right when someone looks at it.
     */
    private fun armTick(app: Context, q: Iqama, now: Long) {
        val next = q.adhanAt + ((now - q.adhanAt).coerceAtLeast(0L) / MINUTE + 1) * MINUTE
        if (next >= q.iqamaAt) return
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = action(app, IqamaReceiver.TICK, 7113, q.iqamaAt)
        try { if (PrayerScheduler.canExact(app)) am.setExact(AlarmManager.RTC, next, pi) else am.set(AlarmManager.RTC, next, pi) } catch (_: SecurityException) {}
    }

    private fun action(app: Context, what: String, code: Int, iqamaAt: Long): PendingIntent =
        PendingIntent.getBroadcast(app, code, Intent(app, IqamaReceiver::class.java).setAction(what).putExtra(IqamaReceiver.EXTRA_AT, iqamaAt),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** The iqama has come: the countdown makes room for "Iqama now" for five minutes, with a soft vibration ([PrayerStore.iqamaAlert]). */
    fun iqamaCame(ctx: Context, p: Prayer, at: Long) {
        val app = ctx.applicationContext
        val st = PrayerStore(app)
        val nm = NotificationManagerCompat.from(app)
        nm.cancel(IQAMA_ID)
        if (!st.iqamaAlert) return
        vibrate(app)
        if (!nm.areNotificationsEnabled()) return
        ensureChannel(app)
        val friday = p == Prayer.DHUHR && st.isFriday(java.time.Instant.ofEpochMilli(at).atZone(st.setup().zone).toLocalDate())
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(if (friday) L.t("Friday khutbah now", "خطبة الجمعة الآن") else L.t("Iqama now: ${p.label}", "الإقامة الآن: ${p.label}"))
            .setContentText(if (friday) L.t("Put the phone away and listen to the khutbah", "دع الهاتف جانبًا وأنصت للخطبة") else L.t("Put the phone away, may Allah accept your prayer", "دع الهاتف جانبًا، تقبّل الله صلاتك"))
            .setTimeoutAfter(5 * MINUTE).setAutoCancel(true).setSilent(true).setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setColor(com.pdfreader.app.ui.base.Themes.notifyColor(app)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(app))
            .setContentIntent(PrayerScheduler.open(app))
            .addAction(0, L.t("Azkar after prayer", "أذكار بعد الصلاة"), PrayerScheduler.sectionIntent(app, "s_after_salah", 7107))
            .build()
        try { nm.notify(IQAMA_NOW_ID, n) } catch (_: SecurityException) {}
    }

    /** Two soft pulses, as an alarm: a phone on silent or Do Not Disturb in the mosque still lets it through. */
    @Suppress("DEPRECATION")
    private fun vibrate(app: Context) {
        try {
            val v = if (Build.VERSION.SDK_INT >= 31) (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
                else app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (!v.hasVibrator()) return
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 180, 220, 260), intArrayOf(0, 90, 0, 120), -1), attrs)
        } catch (_: Exception) {}
    }

    private fun minuteOfDay(at: Long, st: PrayerStore): Int {
        val z = java.time.Instant.ofEpochMilli(at).atZone(st.setup().zone)
        return z.hour * 60 + z.minute
    }
}

/** The small jobs of the iqama countdown: the minute tick of its bar, and "hide" (the button, or swiping it away). */
class IqamaReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            TICK -> PrayerCountdown.refreshIqama(ctx)
            HIDE -> {
                val st = PrayerStore(ctx)
                st.iqamaHidden = intent.getLongExtra(EXTRA_AT, 0L)   // hidden for this prayer only
                NotificationManagerCompat.from(ctx).cancel(PrayerCountdown.IQAMA_ID)
            }
        }
    }

    companion object {
        const val TICK = "com.pdfreader.app.prayer.IQAMA_TICK"
        const val HIDE = "com.pdfreader.app.prayer.IQAMA_HIDE"
        const val EXTRA_AT = "at"
    }
}
