package com.pdfreader.app.widget

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.pdfreader.app.R
import com.pdfreader.app.quran.QuranAudio
import com.pdfreader.app.quran.QuranChoices
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranPlaybackService
import com.pdfreader.app.quran.QuranReaderActivity
import com.pdfreader.app.quran.QuranStore
import com.pdfreader.app.ui.base.L

/** Wide: the recitation from the home screen: play from where you stopped, pause, one ayah back or forward. */
class QuranPlayerWidget : BookyWidget() {
    override val face: WidgetFace get() = QuranPlayerWidget

    internal companion object : WidgetFace(QuranPlayerWidget::class.java, 330, 74) {
        /** Kept by [QuranPlaybackService]; false after the app was closed, because the sound stops with it. */
        @Volatile private var playing = false
        @Volatile private var g = -1

        /** The player started, stopped or moved to another ayah. */
        fun now(ctx: Context, playing: Boolean, g: Int) {
            if (playing == this.playing && g == this.g) return
            this.playing = playing; this.g = g
            refresh(ctx)
            QuranBarWidget.playing(ctx, playing); SurahWidget.playing(ctx, playing, g)
        }

        override suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews {
            val look = WidgetTheme.look(ctx)
            val v = RemoteViews(ctx.packageName, R.layout.widget_player)
            val at = (if (g >= 0) g else QuranStore.get(ctx).state.lastG).coerceIn(0, QuranIndex.TOTAL - 1)
            val idx = QuranData.index(ctx)
            val narrow = box.w < 230
            WidgetText.set(ctx, v, R.id.wmTitle, "${idx.surahOf(at).name} · ${L.t("ayah", "آية")} ${idx.ayahOf(at)}", box.w - 178)
            WidgetText.set(ctx, v, R.id.wmSub, QuranChoices.reciterName(ctx), box.w - 178)
            v.show(R.id.wmWords, !narrow); v.show(R.id.wmSub, box.h >= 58)
            v.setImageViewResource(R.id.wmPlay, if (playing) R.drawable.ic_q_pause else R.drawable.ic_q_play)
            v.setContentDescription(R.id.wmPlay, if (playing) L.t("Pause", "إيقاف مؤقت") else L.t("Play", "تشغيل"))
            v.setContentDescription(R.id.wmPrev, L.t("Previous ayah", "الآية السابقة"))
            v.setContentDescription(R.id.wmNext, L.t("Next ayah", "الآية التالية"))
            WidgetText.ink(v, R.id.wmPlay, WidgetTheme.pill(v, R.id.wmPlayBox, true, look) ?: look.accent)
            val open = WidgetKit.open(ctx, 17, Intent(ctx, QuranReaderActivity::class.java).putExtra(QuranReaderActivity.EXTRA_G, at))
            // a reading whose timings are not on the phone yet: the mushaf opens, and gets them there
            val ready = playing || QuranChoices.audioReciter(ctx) != null
            fun button(id: Int, code: Int, action: String) =
                v.setOnClickPendingIntent(id, if (ready) WidgetKit.tap(ctx, code, QuranPlayerReceiver::class.java, action) else open)
            button(R.id.wmPlayBox, 7540, QuranPlayerReceiver.TOGGLE)
            button(R.id.wmPrevBox, 7541, QuranPlayerReceiver.PREV)
            button(R.id.wmNextBox, 7542, QuranPlayerReceiver.NEXT)
            v.setOnClickPendingIntent(R.id.wmRoot, open)
            return WidgetTheme.finish(ctx, box, v, look, primary = intArrayOf(R.id.wmTitle, R.id.wmPrev, R.id.wmNext), secondary = intArrayOf(R.id.wmSub))
        }
    }
}

/** The buttons of [QuranPlayerWidget]: they talk to the same player as the mushaf, and start it when it is not running. */
class QuranPlayerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val action = intent.action ?: return
        val surah = if (action == SURAH) intent.data?.lastPathSegment?.toIntOrNull() ?: return else 0
        val app = ctx.applicationContext
        val pending = goAsync()
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, QuranPlaybackService::class.java))).buildAsync()
        // the connection stays for a few seconds, until the player has started and holds itself
        Handler(Looper.getMainLooper()).postDelayed({ MediaController.releaseFuture(future); pending.finish() }, 5_000)
        future.addListener({
            val c = runCatching { future.get() }.getOrNull() ?: return@addListener
            runCatching { if (surah > 0) recite(app, c, surah) else act(app, c, action) }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun act(app: Context, c: MediaController, action: String) {
        val step = when (action) { NEXT -> 1; PREV -> -1; else -> 0 }
        when {
            c.mediaItemCount == 0 -> start(app, c, step)
            step != 0 -> QuranAudio.skip(c, step)
            c.isPlaying -> c.pause()
            else -> { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
        }
    }

    /** One surah from its beginning. When it is the one that was paused, it goes on where it stopped. */
    private fun recite(app: Context, c: MediaController, surah: Int) {
        val s = QuranData.index(app).surahs[(surah - 1).coerceIn(0, 113)]
        val now = QuranAudio.globalOf(c.currentMediaItem?.mediaId)
        if (c.mediaItemCount > 0 && now in s.start..s.end && c.playbackState != Player.STATE_ENDED) {
            if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
            return
        }
        play(app, c, s.start, s.end)
    }

    /** Nothing was playing: from the ayah where the person stopped, to the end of the Quran. */
    private fun start(app: Context, c: MediaController, step: Int) {
        play(app, c, (QuranStore.get(app).state.lastG + step).coerceIn(0, QuranIndex.TOTAL - 1), QuranIndex.TOTAL - 1)
    }

    private fun play(app: Context, c: MediaController, from: Int, to: Int) {
        val reciter = QuranChoices.audioReciter(app) ?: return
        val sleep = app.getSharedPreferences("quran_ui", Context.MODE_PRIVATE).getInt("sleepMin", 0)
        c.sendCustomCommand(SessionCommand(QuranPlaybackService.ACTION_PLAY, Bundle.EMPTY),
            QuranPlaybackService.args(QuranAudio.Plan(from, to, 1, 1, reciter)).apply { putInt("sleepMin", sleep) })
    }

    companion object {
        const val TOGGLE = "com.pdfreader.app.widget.PLAYER_TOGGLE"
        const val PREV = "com.pdfreader.app.widget.PLAYER_PREV"
        const val NEXT = "com.pdfreader.app.widget.PLAYER_NEXT"
        private const val SURAH = "com.pdfreader.app.widget.PLAYER_SURAH"

        /** The button of a surah shortcut: plays [surah], or pauses it. */
        fun surah(ctx: Context, surah: Int, on: Boolean): PendingIntent = PendingIntent.getBroadcast(ctx, 7543,
            Intent(ctx, QuranPlayerReceiver::class.java).setAction(if (on) TOGGLE else SURAH).setData(Uri.parse("booky://surah/$surah")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}
