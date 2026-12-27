package com.pdfreader.app.worker

import com.pdfreader.app.ui.base.L

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pdfreader.app.R
import com.pdfreader.app.ui.home.HomeActivity
import com.pdfreader.app.utils.PreferenceManager

/**
 * Daily gentle reminder at the chosen time — only if today's goal isn't met yet.
 * Tapping it continues the last book. The time comes from the exact alarm of the prayer times (see PrayerScheduler), because a
 * WorkManager job was started again by the very app start it caused, and so never ran while the app was closed.
 * The class stays only for a job that an older version left behind.
 */
class GoalReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = Result.success()

    companion object {
        private const val CHANNEL = "reading_goal"
        private const val NOTIF_ID = 4101
        private const val WORK = "goal_reminder"

        /** The chosen time has come: a reminder when today's goal is not reached yet. */
        fun remind(ctx: Context) {
            val prefs = PreferenceManager(ctx)
            val left = prefs.dailyPageGoal - prefs.pagesToday
            if (prefs.goalReminderEnabled && left > 0) notify(ctx, left, prefs.streakNow)
        }

        private fun notify(ctx: Context, pagesLeft: Int, streak: Int) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            ensureChannel(ctx)
            val open = PendingIntent.getActivity(ctx, 1,
                Intent(ctx, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_OPEN_LAST, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val text = if (streak >= 2) L.t("$pagesLeft pages to go — keep your $streak-day streak 🔥", "بقي ${L.pagesAr(pagesLeft)} — حافظ على تتابعك: ${L.daysAr(streak)} 🔥")
                       else L.t("$pagesLeft pages to reach today's goal", "بقي ${L.pagesAr(pagesLeft)} لبلوغ هدف اليوم")
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_bookmark_filled).setColor(com.pdfreader.app.ui.base.Themes.notifyColor(ctx)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(ctx))
                .setContentTitle(L.t("📖 Time to read", "📖 حان وقت القراءة"))
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            NotificationManagerCompat.from(ctx).notify(NOTIF_ID, n)
        }

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null)
                nm.createNotificationChannel(NotificationChannel(CHANNEL, L.t("Reading goal", "هدف القراءة"), NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = L.t("Daily reminder when today's reading goal isn't reached", "تذكير يومي عندما لا يتحقق هدف القراءة") })
        }

        /** Call after the time or the switch changed, and at every app start. */
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(WORK)          // the way of 1.64 and older
            runCatching { com.pdfreader.app.prayer.PrayerScheduler.schedule(ctx) }
        }
    }
}
