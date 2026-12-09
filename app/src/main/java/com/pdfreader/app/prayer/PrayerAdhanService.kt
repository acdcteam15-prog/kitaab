package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.pdfreader.app.R

/**
 * Plays the adhan at prayer time with the screen off: a foreground service with a Stop button. The sound is the chosen adhan file
 * (a separate one for Fajr if set), a built-in adhan or a copied file; Adhan 1 when nothing was chosen. It plays on the alarm volume.
 */
class PrayerAdhanService : Service() {
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val p = Prayer.values().getOrElse(intent?.getIntExtra(PrayerScheduler.EXTRA_PRAYER, 0) ?: 0) { Prayer.FAJR }
        PrayerScheduler.ensureChannels(this)
        val stop = PendingIntent.getService(this, 7102, Intent(this, PrayerAdhanService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, PrayerScheduler.CH_ADHAN)
            .setSmallIcon(R.drawable.ic_stat_prayer)
            .setContentTitle(PrayerScheduler.timeTitle(this, p))
            .setContentText(PrayerStore(this).today().clock(p))
            .setCategory(NotificationCompat.CATEGORY_ALARM).setOngoing(true)
            .setContentIntent(PrayerScheduler.open(this))
            .addAction(0, L.t("Stop adhan", "إيقاف الأذان"), stop)
            .apply { if (p.isPrayer) addAction(0, L.t("Azkar after prayer", "أذكار بعد الصلاة"), PrayerScheduler.azkarAfterPrayer(this@PrayerAdhanService)) }
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7300, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(7300, n)
        play(p)
        return START_NOT_STICKY
    }

    private fun play(p: Prayer) {
        release()
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "booky:adhan").apply { acquire(10 * 60_000L) }
        val st = PrayerStore(this)
        val chosen = (if (p == Prayer.FAJR) st.fajrAdhanFile else null) ?: st.adhanFile ?: (PrayerAdhans.RAW + PrayerAdhans.DEFAULT)
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            // a copied file that was deleted falls back to the built-in adhan, never to silence
            if (!PrayerAdhans.load(this, mp, chosen)) PrayerAdhans.load(this, mp, PrayerAdhans.RAW + PrayerAdhans.DEFAULT)
            mp.setOnCompletionListener { stopSelf() }
            mp.setOnErrorListener { _, _, _ -> stopSelf(); true }
            mp.prepare(); mp.start()
            player = mp
        } catch (e: Exception) { mp.release(); stopSelf() }
    }

    private fun release() {
        runCatching { player?.stop() }; runCatching { player?.release() }; player = null
        runCatching { if (wake?.isHeld == true) wake?.release() }; wake = null
    }

    override fun onDestroy() { release(); super.onDestroy() }

    companion object { const val ACTION_STOP = "com.pdfreader.app.prayer.STOP" }
}
