package com.pdfreader.app.prayer

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import java.time.Instant
import java.time.LocalDate

/**
 * Silencing the phone during a prayer, and only then. [window] says when; [reconcile] gives the phone back whenever no window
 * is running, so a late or lost alarm cannot leave it silent for hours (into Duha, after a missed Fajr end).
 */
object Silence {
    private const val MINUTE = 60_000L
    private const val CHANNEL = "silent_now"
    private const val NOTIFICATION = 7240
    private const val END_CODE = 7106
    const val ACTION_END = "com.pdfreader.app.prayer.SILENCE_END"
    const val ACTION_SOUND_ON = "com.pdfreader.app.prayer.SOUND_ON"

    class Window(val start: Long, val end: Long) {
        /** A little grace on both sides: an alarm may come up to a minute early. */
        fun covers(now: Long): Boolean = now >= start - 90_000L && now + 30_000L < end
    }

    /**
     * The silent time of a prayer called at [adhan]: it begins [delay] minutes later and lasts [minutes]; 0 minutes = never.
     * For Jumu'ah ([fridayAfter] >= 0) it lasts until [fridayAfter] minutes after the khutbah begins, [wait] minutes after the adhan.
     */
    fun window(adhan: Long, delay: Int, minutes: Int, wait: Int = 0, fridayAfter: Int = -1): Window? {
        if (minutes <= 0) return null
        val from = adhan + delay * MINUTE
        val end = if (fridayAfter >= 0) maxOf(adhan + (wait + fridayAfter) * MINUTE, from + 5 * MINUTE) else from + minutes * MINUTE
        return Window(from, end)
    }

    fun window(st: PrayerStore, date: LocalDate, day: DayTimes, p: Prayer): Window? {
        if (!p.isPrayer || st.mode(p) == PrayerMode.OFF) return null
        val friday = p == Prayer.DHUHR && st.isFriday(date)
        return window(day.millis(p), st.silentDelay(p), st.silent(p), st.wait(day, p), if (friday) st.fridaySilentAfter else -1)
    }

    /** The window running now. Yesterday is looked at too: an Isha one can cross midnight. */
    fun running(st: PrayerStore, now: Long): Window? {
        val s = st.setup()
        val today = LocalDate.now(s.zone)
        return listOf(today.minusDays(1), today).flatMap { date ->
            val day = PrayerCalc.day(date, s)
            Prayer.values().mapNotNull { window(st, date, day, it) }
        }.filter { it.covers(now) }.maxByOrNull { it.end }
    }

    /** Vibrate needs no permission; Do Not Disturb needs its access. */
    fun allowed(ctx: Context, st: PrayerStore): Boolean = st.silentVibrate || PrayerScheduler.hasPolicyAccess(ctx)

    fun begin(ctx: Context) {
        val app = ctx.applicationContext
        val st = PrayerStore(app)
        if (!allowed(app, st)) return
        val w = running(st, System.currentTimeMillis()) ?: return
        if (st.silentVibrate) {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            // already on vibrate or silent: the phone is quiet, there is nothing to change or to put back
            if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
            if (runCatching { am.ringerMode = AudioManager.RINGER_MODE_VIBRATE }.isFailure) return
            st.savedRinger = AudioManager.RINGER_MODE_NORMAL
        } else {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (st.savedFilter < 0) st.savedFilter = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        }
        armEnd(app, w.end)
        show(app, st, w.end)
    }

    /** Gives back the sound when no silent window is running. Safe to call any time. */
    fun reconcile(ctx: Context) {
        val app = ctx.applicationContext
        val st = PrayerStore(app)
        val held = st.savedFilter >= 0 || st.savedRinger >= 0
        val stale = Build.VERSION.SDK_INT >= 35 && !st.silentCleaned
        if (!held && !stale) return
        val w = running(st, System.currentTimeMillis())
        if (w != null) { if (held) armEnd(app, w.end); return }
        release(app)
    }

    /** Puts the phone back now. A change the person made meanwhile is left as it is. */
    fun release(ctx: Context) {
        val app = ctx.applicationContext
        val st = PrayerStore(app)
        if (PrayerScheduler.hasPolicyAccess(app)) {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 35) {
                // Android 15: an app only has its own silent rule, and ALL switches that rule off. Restoring any other saved
                // value would switch it on again and keep the phone silent. This also clears a rule left by earlier versions.
                if (st.savedFilter >= 0 || !st.silentCleaned) runCatching { nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL) }
                st.silentCleaned = true
            } else if (st.savedFilter >= 0 && nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS) {
                nm.setInterruptionFilter(st.savedFilter.coerceAtLeast(NotificationManager.INTERRUPTION_FILTER_ALL))
            }
            st.savedFilter = -1
        }
        if (st.savedRinger >= 0) {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.ringerMode == AudioManager.RINGER_MODE_VIBRATE) runCatching { am.ringerMode = st.savedRinger }
            st.savedRinger = -1
        }
        (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(endIntent(app))
        NotificationManagerCompat.from(app).cancel(NOTIFICATION)
    }

    private fun endIntent(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, END_CODE, Intent(ctx, SilenceReceiver::class.java).setAction(ACTION_END),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** An alarm-clock alarm: the system never delays it, even while the phone sleeps. */
    private fun armEnd(ctx: Context, at: Long) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = endIntent(ctx)
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, PrayerScheduler.open(ctx)), pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun show(ctx: Context, st: PrayerStore, end: Long) {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(
                NotificationChannel(CHANNEL, L.t("Silent during prayer", "الصمت أثناء الصلاة"), NotificationManager.IMPORTANCE_LOW))
        val t = Instant.ofEpochMilli(end).atZone(st.setup().zone)
        val clock = PrayerCalc.clock(t.hour * 60 + t.minute)
        val soundOn = PendingIntent.getBroadcast(ctx, END_CODE + 1, Intent(ctx, SilenceReceiver::class.java).setAction(ACTION_SOUND_ON),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_prayer).setColor(com.pdfreader.app.ui.base.Themes.notifyColor(ctx)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(ctx))
            .setContentTitle(if (st.silentVibrate) L.t("On vibrate for prayer", "الهاتف على الاهتزاز للصلاة") else L.t("Silent for prayer", "الهاتف صامت للصلاة"))
            .setContentText(L.t("Until $clock", "حتى ${PrayerUi.ar(clock)}"))
            .setContentIntent(PrayerScheduler.open(ctx))
            .addAction(0, L.t("Sound on", "إعادة الصوت"), soundOn)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setTimeoutAfter((end - System.currentTimeMillis()).coerceAtLeast(MINUTE) + MINUTE)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(NOTIFICATION, n) } catch (_: SecurityException) {}
    }
}

/** The end of the silent time, and the "Sound on" button. */
class SilenceReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Silence.ACTION_SOUND_ON -> Silence.release(ctx)
            Silence.ACTION_END -> Silence.reconcile(ctx)
        }
    }
}
