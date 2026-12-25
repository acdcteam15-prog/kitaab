package com.pdfreader.app.quran

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Plays the recitation in the background: keeps going with the screen off, shows the media notification and
 * lock-screen controls, pauses for calls and when headphones are pulled out (handled by Media3).
 *
 * The reader sends one custom command, [ACTION_PLAY], with a [QuranAudio.Plan]; the service builds the
 * playlist itself (ayah repeats as repeated items, range repeats counted here), and remembers the ayah being
 * heard as the last position, so progress is saved even when listening with the screen off.
 */
@OptIn(UnstableApi::class)
class QuranPlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private var roundsLeft = 1
    private var errorsInRow = 0
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val sleepStop = Runnable { player.pause(); player.stop(); player.clearMediaItems() }

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(QuranAudio.dataSourceFactory(this)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && roundsLeft > 1) {
                    roundsLeft--
                    player.seekTo(0, 0); player.play()
                }
                if (state == Player.STATE_READY) errorsInRow = 0
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) = tellWidget()

            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                tellWidget()
                val id = item?.mediaId ?: return
                if (!id.startsWith("g:")) return
                val g = QuranAudio.globalOf(id)
                if (g >= 0) QuranStore.get(this@QuranPlaybackService).edit { it.setLast(g, System.currentTimeMillis()) }
            }

            override fun onPlayerError(error: PlaybackException) {
                // A missing file (no internet, not downloaded): try the next ayah, give up after 3 in a row.
                errorsInRow++
                if (errorsInRow < 3 && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem(); player.prepare(); player.play()
                }
            }
        })

        val open = Intent(this, QuranReaderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(this, 7, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player)
            .setId("kitaab_quran")
            .setSessionActivity(pi)
            .setCallback(callback)
            .build()
    }

    /** The player widget on the home screen shows what is heard now. */
    private fun tellWidget() =
        com.pdfreader.app.widget.QuranPlayerWidget.now(this, player.isPlaying, QuranAudio.globalOf(player.currentMediaItem?.mediaId))

    private val callback = object : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(ACTION_PLAY, Bundle.EMPTY)).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(cmds).build()
        }

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
                                     customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
            if (customCommand.customAction != ACTION_PLAY)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            val plan = QuranAudio.Plan(
                from = args.getInt("from"), to = args.getInt("to"),
                ayahRepeat = args.getInt("ayahRepeat", 1), rangeRepeat = args.getInt("rangeRepeat", 1),
                reciter = args.getString("reciter") ?: "")
            val items = QuranAudio.items(this@QuranPlaybackService, plan)
            if (items.isEmpty()) return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE))
            roundsLeft = if (plan.rangeRepeat <= 0) Int.MAX_VALUE else plan.rangeRepeat
            errorsInRow = 0
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.setMediaItems(items, 0, 0L)
            player.prepare(); player.play()
            // Sleep timer: stop listening after N minutes (0 = off)
            handler.removeCallbacks(sleepStop)
            val sleepMin = args.getInt("sleepMin", 0)
            if (sleepMin > 0) handler.postDelayed(sleepStop, sleepMin * 60_000L)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(sleepStop)
        com.pdfreader.app.widget.QuranPlayerWidget.now(this, false, -1)
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "kitaab.quran.PLAY"

        fun args(plan: QuranAudio.Plan) = Bundle().apply {
            putInt("from", plan.from); putInt("to", plan.to)
            putInt("ayahRepeat", plan.ayahRepeat); putInt("rangeRepeat", plan.rangeRepeat)
            putString("reciter", plan.reciter)
        }
    }
}
