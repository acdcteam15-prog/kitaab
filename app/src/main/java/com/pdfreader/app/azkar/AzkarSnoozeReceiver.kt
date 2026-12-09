package com.pdfreader.app.azkar

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pdfreader.app.prayer.Prayer
import com.pdfreader.app.prayer.PrayerEvent
import com.pdfreader.app.prayer.PrayerScheduler

/** The "Remind me in 10 minutes" button of an azkar notification: hides it and shows it again after 10 minutes. */
class AzkarSnoozeReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val id = i.getStringExtra(EXTRA_ID) ?: return
        val alert = AzkarAlertStore.byId(id) ?: return
        when (i.action) {
            ACTION_SNOOZE -> {
                (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(alert.notifId)
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 10 * 60_000L, pending(ctx, id, ACTION_AGAIN, 7510 + AzkarAlertStore.ALERTS.indexOf(alert)))
            }
            ACTION_AGAIN -> PrayerScheduler.fire(ctx, PrayerEvent(PrayerEvent.AZKAR_ALERT, Prayer.ISHA, System.currentTimeMillis(), id))
        }
    }

    companion object {
        private const val ACTION_SNOOZE = "com.pdfreader.app.azkar.SNOOZE"
        private const val ACTION_AGAIN = "com.pdfreader.app.azkar.AGAIN"
        private const val EXTRA_ID = "id"

        private fun pending(ctx: Context, id: String, action: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(ctx, code, Intent(ctx, AzkarSnoozeReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        internal fun snoozeIntent(ctx: Context, id: String): PendingIntent =
            pending(ctx, id, ACTION_SNOOZE, 7500 + AzkarAlertStore.ALERTS.indexOfFirst { it.id == id }.coerceAtLeast(0))
    }
}
