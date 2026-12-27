package com.pdfreader.app.tafsir

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L

/**
 * Keeps [TafsirListen] going with the screen locked or another app open: a media notification, the controls of the lock screen,
 * headset buttons, and a pause when the headphones are pulled out.
 */
class TafsirListenService : Service() {

    private lateinit var session: MediaSession
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { TafsirListen.pause() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, L.t("Listening to the tafsir", "الاستماع إلى التفسير"), NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this, "booky_tafsir").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { TafsirListen.resume() }
                override fun onPause() { TafsirListen.pause() }
                override fun onStop() { TafsirListen.stop() }
                override fun onSkipToNext() { TafsirListen.move(1) }
                override fun onSkipToPrevious() { TafsirListen.move(-1) }
            })
            setSessionActivity(openPage())
        }
        ContextCompat.registerReceiver(this, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        live = this
        describe()
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, build(), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        }
        when (intent?.action) {
            ACTION_TOGGLE -> TafsirListen.toggle()
            ACTION_NEXT -> TafsirListen.move(1)
            ACTION_PREV -> TafsirListen.move(-1)
            ACTION_STOP -> TafsirListen.stop()
        }
        if (!TafsirListen.active) end()
        return START_NOT_STICKY
    }

    /** The app was swiped away: reading goes on, but a paused one ends. */
    override fun onTaskRemoved(rootIntent: Intent?) { if (!TafsirListen.playing) TafsirListen.stop() }

    override fun onDestroy() {
        if (live === this) live = null
        runCatching { unregisterReceiver(unplugged) }
        session.release()
        super.onDestroy()
    }

    private fun end() { if (live === this) live = null; ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }

    private fun update() {
        if (!TafsirListen.active) { session.isActive = false; end(); return }
        describe()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, build())
    }

    /** What the lock screen and the headset see. */
    private fun describe() {
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title())
            .putString(MediaMetadata.METADATA_KEY_ARTIST, book()).build())
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(if (TafsirListen.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, TafsirListen.rate).build())
        session.isActive = true
    }

    private fun title() = TafsirListen.label.ifEmpty { L.t("Tafsir", "التفسير") }
    private fun book() = if (TafsirListen.key.isEmpty()) "" else TafsirSources.byKey(TafsirListen.key).title

    private fun openPage(): PendingIntent = PendingIntent.getActivity(this, 7301, TafsirActivity.listening(this), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun build(): Notification {
        fun action(icon: Int, name: String, act: String, code: Int) = Notification.Action.Builder(Icon.createWithResource(this, icon), name,
            PendingIntent.getService(this, code, Intent(this, TafsirListenService::class.java).setAction(act), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        val on = TafsirListen.playing
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_q_volume).setColor(com.pdfreader.app.ui.base.Themes.notifyColor(this)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(this))
            .setContentTitle(title()).setContentText(book())
            .setContentIntent(openPage())
            .setVisibility(Notification.VISIBILITY_PUBLIC).setCategory(Notification.CATEGORY_TRANSPORT)
            .setOngoing(on).setOnlyAlertOnce(true).setShowWhen(false)
            .addAction(action(R.drawable.ic_q_prev, L.t("Previous ayah", "الآية السابقة"), ACTION_PREV, 1))
            .addAction(action(if (on) R.drawable.ic_q_pause else R.drawable.ic_q_play, if (on) L.t("Pause", "إيقاف مؤقت") else L.t("Continue", "متابعة"), ACTION_TOGGLE, 2))
            .addAction(action(R.drawable.ic_q_next, L.t("Next ayah", "الآية التالية"), ACTION_NEXT, 3))
            .addAction(action(R.drawable.ic_q_stop, L.t("Stop", "إيقاف"), ACTION_STOP, 4))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    companion object {
        private const val CHANNEL = "booky_tafsir_listen"
        private const val NOTIFICATION_ID = 7302
        private const val ACTION_TOGGLE = "com.pdfreader.app.tafsir.TOGGLE"
        private const val ACTION_NEXT = "com.pdfreader.app.tafsir.NEXT"
        private const val ACTION_PREV = "com.pdfreader.app.tafsir.PREV"
        private const val ACTION_STOP = "com.pdfreader.app.tafsir.STOP"

        private var live: TafsirListenService? = null

        internal fun start(ctx: Context) {
            if (live != null) { refresh(); return }
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, TafsirListenService::class.java)) }
        }

        internal fun refresh() { live?.update() }
    }
}
