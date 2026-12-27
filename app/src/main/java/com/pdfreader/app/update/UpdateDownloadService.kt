package com.pdfreader.app.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.pdfreader.app.R

/**
 * Keeps the update download alive in the background with a notification that shows the progress and a Pause button.
 *
 * The notification stays while ANY task still needs it: tasks register with [begin] and unregister with [end], and the
 * service only leaves the foreground when the last task has ended (so a finished download cannot hide the notification
 * of a patch that is still being built).
 */
class UpdateDownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) {
            UpdateEngine.pause(this, user = true)
        }
        // Must be called within seconds of startForegroundService, whatever happens next.
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, build(this, UpdateEngine.ui()),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
        service = this
        if (!hasTasks()) stopForegroundAndSelf()
        return START_NOT_STICKY
    }

    /** Android 15 stops a data-sync service after a few hours: pause (it continues the next time the app opens). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        UpdateEngine.pause(this, user = false)
        stopForegroundAndSelf()
    }

    override fun onDestroy() {
        if (service === this) service = null
        super.onDestroy()
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val CHANNEL = "booky_update_download"
        private const val NOTIFICATION_ID = 4202
        private const val ACTION_PAUSE = "com.pdfreader.app.update.PAUSE"

        private val tasks = HashSet<String>()
        @Volatile private var service: UpdateDownloadService? = null

        private fun hasTasks(): Boolean = synchronized(tasks) { tasks.isNotEmpty() }

        /** A task that needs the notification starts. Starts the service if it is not running. */
        fun begin(context: Context, tag: String) {
            val app = context.applicationContext
            synchronized(tasks) { tasks.add(tag) }
            try {
                app.startForegroundService(Intent(app, UpdateDownloadService::class.java))
            } catch (e: Exception) {
                // Not allowed from the background (Android 12+): the download still runs, without the notification.
            }
        }

        /** A task ends. The notification goes only when no other task still needs it. */
        fun end(context: Context, tag: String) {
            val empty = synchronized(tasks) { tasks.remove(tag); tasks.isEmpty() }
            if (empty) service?.stopForegroundAndSelf()
        }

        /** Updates the progress in the notification. */
        fun show(state: UpdateUiState) {
            val s = service ?: return
            if (!hasTasks()) return
            s.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, build(s, state))
        }

        private fun build(context: Context, state: UpdateUiState): Notification {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, context.getString(R.string.upd_dl_channel), NotificationManager.IMPORTANCE_LOW)
                )
            }
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, UpdateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val pause = PendingIntent.getService(
                context, 1,
                Intent(context, UpdateDownloadService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val text = when (state.phase) {
                Phase.APPLYING -> context.getString(R.string.upd_dl_building)
                Phase.WAITING -> context.getString(if (state.waiting == "mobile") R.string.upd_dl_wait_wifi else R.string.upd_dl_wait_net)
                else -> context.getString(R.string.upd_dl_percent, state.percent)
            }
            val b = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_update).setColor(com.pdfreader.app.ui.base.Themes.notifyColor(context)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(context))
                .setContentTitle(com.pdfreader.app.ui.base.L.n(context.getString(R.string.upd_dl_title)))
                .setContentText(com.pdfreader.app.ui.base.L.n(text))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, context.getString(R.string.upd_pause), pause)
            when (state.phase) {
                Phase.DOWNLOADING -> b.setProgress(100, state.percent, state.total <= 0)
                Phase.APPLYING, Phase.WAITING -> b.setProgress(0, 0, true)
                else -> {}
            }
            return b.build()
        }
    }
}
