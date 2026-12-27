package com.pdfreader.app.tafsir

import com.pdfreader.app.ui.base.L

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
import com.pdfreader.app.update.CancelToken
import com.pdfreader.app.update.HttpUpdateNet
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Downloads the tafsir database once, in the background, with a notification (progress and a Pause button).
 * It continues where it stopped (the bytes received stay in quran.db.part, also after the app is closed), checks the
 * SHA-256 of the whole file, and only then makes it usable. The file lives in the app's private storage.
 */
class TafsirDownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_PAUSE) pause()
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(this, state.percent, state.phase),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        if (intent?.action != ACTION_PAUSE) startWork(applicationContext)
        if (!running) { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
        service = this
        return START_NOT_STICKY
    }

    /** Android 15 stops a data-sync service after some hours: pause, the part is kept. */
    override fun onTimeout(startId: Int, fgsType: Int) { pause(); ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }

    override fun onDestroy() { if (service === this) service = null; super.onDestroy() }

    enum class Phase { IDLE, DOWNLOADING, VERIFYING, DONE, FAILED, PAUSED }
    class State(val phase: Phase, val done: Long, val total: Long, val message: String?) {
        val percent get() = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
    }

    companion object {
        private const val CHANNEL = "booky_tafsir_download"
        private const val NOTIFICATION_ID = 4203
        private const val ACTION_PAUSE = "com.pdfreader.app.tafsir.PAUSE"

        @Volatile private var service: TafsirDownloadService? = null
        @Volatile private var running = false
        @Volatile private var cancel: CancelToken? = null
        @Volatile var state = State(Phase.IDLE, 0, 0, null); private set
        @Volatile var listener: ((State) -> Unit)? = null

        private fun set(s: State) {
            state = s; listener?.invoke(s)
            val svc = service ?: return
            svc.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, build(svc, s.percent, s.phase))
        }

        fun start(ctx: Context) {
            val app = ctx.applicationContext
            if (running || TafsirDb.ready(app)) return
            try { app.startForegroundService(Intent(app, TafsirDownloadService::class.java)) }
            catch (e: Exception) { startWork(app) }   // not allowed in the background: it still runs, without the notification
        }

        fun pause() { cancel?.cancel() }

        private fun startWork(app: Context) {
            synchronized(this) { if (running) return; running = true }
            val token = CancelToken().also { cancel = it }
            val part = TafsirDb.part(app); val target = TafsirDb.file(app)
            thread(name = "tafsir-download") {
                try {
                    set(State(Phase.DOWNLOADING, part.length(), TafsirSources.DB_BYTES_APPROX, null))
                    HttpUpdateNet({ "" }).download(TafsirSources.DB_URL, target, token) { done ->
                        set(State(Phase.DOWNLOADING, done, maxOf(TafsirSources.DB_BYTES_APPROX, done), null))
                    }
                    set(State(Phase.VERIFYING, target.length(), target.length(), null))
                    if (sha256(target) != TafsirSources.DB_SHA256) {
                        target.delete()
                        set(State(Phase.FAILED, 0, 0, L.t("The downloaded file does not match the original. Download it again.", "الملف المنزَّل غير مطابق للأصل، أعد التنزيل.")))
                    } else {
                        TafsirDb.markVerified(app)
                        set(State(Phase.DONE, target.length(), target.length(), null))
                    }
                } catch (e: com.pdfreader.app.update.UpdateCancelled) {
                    set(State(Phase.PAUSED, part.length(), TafsirSources.DB_BYTES_APPROX, null))
                } catch (e: com.pdfreader.app.update.HttpStatusException) {
                    set(State(Phase.FAILED, part.length(), TafsirSources.DB_BYTES_APPROX, L.t("The server refused the request (code ${e.code}). Try again later.", "رفض الخادم الطلب (الرمز ${e.code}). جرّب لاحقًا.")))
                } catch (e: com.pdfreader.app.update.UpdateException) {
                    set(State(Phase.FAILED, part.length(), TafsirSources.DB_BYTES_APPROX, L.t("Download failed. Try again later.", "تعذّر التنزيل، جرّب لاحقًا.")))
                } catch (e: IOException) {
                    set(State(Phase.FAILED, part.length(), TafsirSources.DB_BYTES_APPROX, L.t("The connection was lost. Tap “Resume” to continue where it stopped.", "انقطع الاتصال. اضغط «متابعة» ليكمل من حيث توقف.")))
                } catch (e: Exception) {
                    set(State(Phase.FAILED, part.length(), TafsirSources.DB_BYTES_APPROX, L.t("Download failed: ${e.message ?: ""}", "تعذّر التنزيل: ${e.message ?: ""}")))
                } finally {
                    running = false
                    service?.let { ServiceCompat.stopForeground(it, ServiceCompat.STOP_FOREGROUND_REMOVE); it.stopSelf() }
                }
            }
        }

        private fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { i -> val b = ByteArray(256 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        private fun build(ctx: Context, percent: Int, phase: Phase): Notification {
            if (Build.VERSION.SDK_INT >= 26) ctx.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, L.t("Downloading tafsir", "تنزيل التفاسير"), NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, TafsirActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val pause = PendingIntent.getService(ctx, 1, Intent(ctx, TafsirDownloadService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val b = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_update).setColor(com.pdfreader.app.ui.base.Themes.notifyColor(ctx)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(ctx))
                .setContentTitle(L.t("Downloading tafsir", "تنزيل التفاسير"))
                .setContentText(if (phase == Phase.VERIFYING) L.t("Verifying the file…", "جارٍ التحقق من الملف…") else L.t("$percent%", "$percent٪"))
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).setPriority(NotificationCompat.PRIORITY_LOW)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .addAction(0, L.t("Pause", "إيقاف مؤقت"), pause)
            if (phase == Phase.VERIFYING) b.setProgress(0, 0, true) else b.setProgress(100, percent, false)
            return b.build()
        }
    }
}
