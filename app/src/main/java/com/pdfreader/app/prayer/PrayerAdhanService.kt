package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.pdfreader.app.R

/**
 * Plays the adhan at prayer time with the screen off: a foreground service with a Stop button. The sound is the chosen adhan file
 * (a separate one for Fajr if set), a built-in adhan or a copied file; Adhan 1 when nothing was chosen. It plays on the alarm volume.
 */
class PrayerAdhanService : Service() {
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private var focus: AudioFocusRequest? = null
    /** The alarm volume the phone had before the adhan lifted or set it; -1 = it was left alone. */
    private var savedAlarmVolume = -1

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val p = Prayer.values().getOrElse(intent?.getIntExtra(PrayerScheduler.EXTRA_PRAYER, 0) ?: 0) { Prayer.FAJR }
        PrayerScheduler.ensureChannels(this)
        // with an iqama countdown the player shows that card (with a stop button), so there is never a second notification
        val q = intent?.getLongExtra(EXTRA_ADHAN_AT, 0L)?.takeIf { it > 0L }?.let { PrayerCountdown.iqamaFor(this, p, it) }
        iqamaAt = q?.iqamaAt ?: 0L
        val id = if (q != null) PrayerCountdown.IQAMA_ID else 7300
        val n: Notification = if (q != null) PrayerCountdown.withAdhan(this, q) else NotificationCompat.Builder(this, PrayerScheduler.CH_ADHAN)
            .setSmallIcon(R.drawable.ic_stat_prayer).setColor(com.pdfreader.app.ui.base.Themes.notifyColor(this)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(this))
            .setContentTitle(PrayerScheduler.timeTitle(this, p))
            .setContentText(PrayerUi.ar(PrayerStore(this).today().clock(p)))
            .setCategory(NotificationCompat.CATEGORY_ALARM).setOngoing(true)
            .setContentIntent(PrayerScheduler.open(this))
            .addAction(0, L.t("Stop adhan", "إيقاف الأذان"), stopIntent(this))
            .apply { if (p.isPrayer) addAction(0, L.t("Azkar after prayer", "أذكار بعد الصلاة"), PrayerScheduler.azkarAfterPrayer(this@PrayerAdhanService)) }
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(id, n)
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
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            setAlarmVolume(st.adhanVolume)
            takeFocus(attrs)
            mp.setAudioAttributes(attrs)
            // a copied file that was deleted falls back to the built-in adhan, never to silence
            if (!PrayerAdhans.load(this, mp, chosen)) PrayerAdhans.load(this, mp, PrayerAdhans.RAW + PrayerAdhans.DEFAULT)
            mp.setOnCompletionListener { stopSelf() }
            mp.setOnErrorListener { _, _, _ -> stopSelf(); true }
            mp.prepare(); mp.start()
            player = mp
        } catch (e: Exception) { mp.release(); stopSelf() }
    }

    /**
     * The adhan plays on the alarm volume, so it is heard with the phone on silent. [percent] 0 keeps the phone's own alarm volume,
     * except that a volume of zero (nothing would be heard) is lifted to half; any other value sets that share of the maximum.
     * The old volume is put back when the adhan ends.
     */
    private fun setAlarmVolume(percent: Int) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val target = when {
                percent > 0 -> Math.round(max * percent / 100f).coerceIn(1, max)
                cur == 0 -> Math.round(max / 2f).coerceIn(1, max)
                else -> cur
            }
            if (target != cur) { if (savedAlarmVolume < 0) savedAlarmVolume = cur; am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0) }
        }
    }

    /** Other apps' music and videos pause while the adhan plays and continue after it. */
    private fun takeFocus(attrs: AudioAttributes) {
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).setAcceptsDelayedFocusGain(false).build()
            am.requestAudioFocus(r); focus = r
        }
    }

    private fun release() {
        runCatching { focus?.let { (getSystemService(Context.AUDIO_SERVICE) as AudioManager).abandonAudioFocusRequest(it) } }; focus = null
        runCatching { if (savedAlarmVolume >= 0) (getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0) }; savedAlarmVolume = -1
        runCatching { player?.stop() }; runCatching { player?.release() }; player = null
        runCatching { if (wake?.isHeld == true) wake?.release() }; wake = null
    }

    override fun onDestroy() {
        release()
        if (iqamaAt > 0L) {
            // the adhan is over: the same card stays and counts on, now without the stop button
            iqamaAt = 0L
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            PrayerCountdown.refreshIqama(this)
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.pdfreader.app.prayer.STOP"
        const val EXTRA_ADHAN_AT = "adhan_at"

        /** The iqama whose countdown card is the notification of the running adhan; 0 when no adhan plays or it has its own notification. */
        @Volatile var iqamaAt = 0L
            private set

        fun stopIntent(ctx: Context): PendingIntent = PendingIntent.getService(ctx, 7102, Intent(ctx, PrayerAdhanService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
