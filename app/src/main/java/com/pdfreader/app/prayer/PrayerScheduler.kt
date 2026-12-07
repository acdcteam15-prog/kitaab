package com.pdfreader.app.prayer

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pdfreader.app.R
import java.time.LocalDate

/** One moment the alarm machinery must act on. */
class PrayerEvent(val kind: Int, val prayer: Prayer, val at: Long) {
    companion object { const val TIME = 0; const val PRE = 1; const val SILENT_START = 2; const val SILENT_END = 3 }
}

/**
 * Arms ONE exact alarm for the next event; when it fires [PrayerReceiver] handles everything that is due, then arms the next.
 * Re-armed after a restart, an app update, a clock or time-zone change, and every few hours, so it never goes quiet.
 */
object PrayerScheduler {
    const val CH_ADHAN = "prayer_adhan"
    const val CH_BEEP = "prayer_beep_v1"
    const val CH_PRE = "prayer_pre"
    const val EXTRA_KIND = "kind"
    const val EXTRA_PRAYER = "prayer"
    const val ACTION_FIRE = "com.pdfreader.app.prayer.FIRE"
    private const val MINUTE = 60_000L

    /** Events between [from] and two days ahead, soonest first. */
    fun events(ctx: Context, from: Long): List<PrayerEvent> {
        val st = PrayerStore(ctx)
        val s = st.setup()
        val out = ArrayList<PrayerEvent>()
        val silentOk = st.silentMinutes > 0 && hasPolicyAccess(ctx)
        val first = LocalDate.now(s.zone).minusDays(1)
        for (k in 0..3) {
            val day = PrayerCalc.day(first.plusDays(k.toLong()), s)
            for (p in Prayer.values()) {
                val t = day.millis(p)
                out += PrayerEvent(PrayerEvent.TIME, p, t)                       // always: the widget and the screen follow it
                val mode = st.mode(p)
                if (mode != PrayerMode.OFF && p.isPrayer) {
                    if (st.preMinutes > 0) out += PrayerEvent(PrayerEvent.PRE, p, t - st.preMinutes * MINUTE)
                    if (silentOk) {
                        out += PrayerEvent(PrayerEvent.SILENT_START, p, t + MINUTE)
                        out += PrayerEvent(PrayerEvent.SILENT_END, p, t + MINUTE + st.silentMinutes * MINUTE)
                    }
                }
            }
        }
        return out.filter { it.at >= from }.sortedBy { it.at }
    }

    fun hasPolicyAccess(ctx: Context): Boolean =
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()

    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 7100, Intent(ctx, PrayerReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Arm the alarm for the next event after what was already handled. Safe to call any time, as often as needed. */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        ensureChannels(app)
        val st = PrayerStore(app)
        val next = events(app, maxOf(st.lastHandled + 1, System.currentTimeMillis() - 2 * MINUTE)).firstOrNull() ?: return
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(app)
        try {
            if (canExact(app)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, pi)
        }
        PrayerWidget.refresh(app)
    }

    fun cancel(ctx: Context) {
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(ctx))
    }

    fun chimeUri(ctx: Context): Uri = Uri.parse("android.resource://${ctx.packageName}/${R.raw.prayer_chime}")

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val alarmAttrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        nm.createNotificationChannel(NotificationChannel(CH_ADHAN, "الأذان", NotificationManager.IMPORTANCE_LOW).apply {
            description = "إشعار أثناء تشغيل الأذان مع زر إيقاف"; setSound(null, null)
        })
        nm.createNotificationChannel(NotificationChannel(CH_BEEP, "تنبيه وقت الصلاة", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "نغمة قصيرة عند دخول وقت الصلاة"; setSound(chimeUri(ctx), alarmAttrs); enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 200, 300)
        })
        nm.createNotificationChannel(NotificationChannel(CH_PRE, "التذكير قبل الصلاة", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "تذكير قبل دخول الوقت"
        })
    }

    fun open(ctx: Context): PendingIntent =
        PendingIntent.getActivity(ctx, 7101, Intent(ctx, PrayerActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun canNotify(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    /** Do what an event asks. */
    fun fire(ctx: Context, e: PrayerEvent) {
        val st = PrayerStore(ctx)
        when (e.kind) {
            PrayerEvent.TIME -> {
                if (!e.prayer.isPrayer && st.mode(e.prayer) == PrayerMode.OFF) return
                when (st.mode(e.prayer)) {
                    PrayerMode.ADHAN -> startAdhan(ctx, e.prayer)
                    PrayerMode.BEEP -> notify(ctx, e.prayer, CH_BEEP, "حان الآن وقت ${e.prayer.ar}", PrayerStore(ctx).today().clock(e.prayer))
                }
            }
            PrayerEvent.PRE -> {
                notify(ctx, e.prayer, CH_PRE, "بعد ${st.preMinutes} دقيقة: ${e.prayer.ar}", PrayerStore(ctx).today().clock(e.prayer))
            }
            PrayerEvent.SILENT_START -> silence(ctx, true)
            PrayerEvent.SILENT_END -> silence(ctx, false)
        }
    }

    private fun notify(ctx: Context, p: Prayer, channel: String, title: String, text: String) {
        if (!canNotify(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(title).setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setContentIntent(open(ctx)).build()
        try { NotificationManagerCompat.from(ctx).notify(7200 + p.ordinal, n) } catch (_: SecurityException) {}
    }

    fun startAdhan(ctx: Context, p: Prayer) {
        val i = Intent(ctx, PrayerAdhanService::class.java).putExtra(EXTRA_PRAYER, p.ordinal)
        try { ContextCompat.startForegroundService(ctx, i) } catch (e: Exception) {
            // The system refused a background start: fall back to the notification with the chime
            notify(ctx, p, CH_BEEP, "حان الآن وقت ${p.ar}", PrayerStore(ctx).today().clock(p))
        }
    }

    private fun silence(ctx: Context, on: Boolean) {
        if (!hasPolicyAccess(ctx)) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val st = PrayerStore(ctx)
        if (on) {
            if (st.savedFilter < 0) st.savedFilter = nm.currentInterruptionFilter
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        } else if (st.savedFilter >= 0) {
            nm.setInterruptionFilter(st.savedFilter.coerceAtLeast(NotificationManager.INTERRUPTION_FILTER_ALL))
            st.savedFilter = -1
        }
    }
}

/** Fires when the alarm goes off, and after a restart, update, clock or zone change. */
class PrayerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val pending = goAsync()
        try {
            if (intent.action == PrayerScheduler.ACTION_FIRE) {
                val st = PrayerStore(app)
                val now = System.currentTimeMillis()
                // everything that is due now (a minute of grace for an alarm that came a little early), once
                val due = PrayerScheduler.events(app, st.lastHandled + 1).filter { it.at <= now + 60_000L }
                for (e in due) {
                    // a prayer that passed while the phone was off is not announced late (more than 5 minutes), the silent-mode end always is
                    if (now - e.at <= 5 * 60_000L || e.kind == PrayerEvent.SILENT_END) PrayerScheduler.fire(app, e)
                }
                if (due.isNotEmpty()) st.lastHandled = due.last().at
            }
            PrayerScheduler.schedule(app)
        } finally { pending.finish() }
    }
}
