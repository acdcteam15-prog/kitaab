package com.pdfreader.app.tafsir

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.voice.ArabicTextCleaner
import com.pdfreader.app.voice.VoiceReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reads a tafsir aloud with the phone's own voice, ayah after ayah, whether or not its page is open. [TafsirListenService] keeps it
 * alive with the screen locked and shows the controls; the page only shows what is said here. Everything runs on the main thread.
 */
@SuppressLint("StaticFieldLeak")      // only the application context is kept
internal object TafsirListen {

    interface Listener {
        /** Playing or paused, another ayah or book, another speed, or stopped. */
        fun onChange()
        /** The place in the text of the sentence being read, or null. */
        fun onSentence(place: IntRange?)
        fun onProblem(needsInstall: Boolean)
    }

    /** The open tafsir page, if any. */
    var listener: Listener? = null

    /** Something is being read or is paused. */
    var active = false; private set
    var playing = false; private set
    var g = 0; private set
    var key = ""; private set
    var place: IntRange? = null; private set
    var rate = 1f; private set
    /** "الكهف ١٠", for the notification and the bar. */
    var label = ""; private set

    private var app: Context? = null
    private var reader: VoiceReader? = null
    private var lang = ""
    private var places: List<IntRange> = emptyList()
    private var loading = false
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private val endOfPause = Runnable { if (active && !playing) stop() }

    fun language(key: String) = when (key) { "mukhtasar_en" -> "en"; "mukhtasar_bn" -> "bn"; else -> "ar" }

    fun savedRate(ctx: Context) = ctx.getSharedPreferences("tafsir", Context.MODE_PRIVATE).getFloat("voice_rate", 1f)

    /** Reads the commentary of ayah [g] in the book [key], then goes on by itself. */
    fun start(ctx: Context, g: Int, key: String) {
        val c = ctx.applicationContext
        app = c; rate = savedRate(c)
        this.g = g; this.key = key
        active = true; playing = true; place = null
        listener?.onSentence(null)
        if (!focus()) playing = false
        load()
        TafsirListenService.start(c)
    }

    /** Fetches the text of [g] and reads it. An ayah without a text ends the reading. */
    private fun load() {
        val c = app ?: return
        loading = true
        reader?.pause()
        changed()
        job?.cancel()
        val at = g; val src = TafsirSources.byKey(key)
        job = scope.launch {
            val (name, text) = withContext(Dispatchers.IO) { QuranData.index(c).label(at) to TafsirText.marks(TafsirDb.text(c, src, at)).first }
            loading = false
            label = name
            if (text.isBlank()) { stop(); return@launch }
            speak(c, text)
        }
    }

    private fun speak(c: Context, text: String) {
        val pieces = ArrayList<String>(); val where = ArrayList<IntRange>(); var from = 0
        for (p in ArabicTextCleaner.sentences(text)) {
            val i = text.indexOf(p, from); if (i < 0) continue
            from = i + p.length
            val say = spoken(p)
            if (say.any { it.isLetter() }) { pieces += say; where += i until from }
        }
        if (pieces.isEmpty()) { move(1); return }
        places = where
        val want = language(key)
        if (reader == null || lang != want) {
            reader?.shutdown(); lang = want
            reader = VoiceReader(c, voice, want)
        }
        val wanted = playing           // paused while the text was loading: stays paused
        reader?.setRate(rate)
        reader?.speakPage(0, pieces)
        if (!wanted) reader?.pause()
        changed()
    }

    fun toggle() { if (playing) pause() else resume() }

    fun pause() {
        resumeOnGain = false
        hold()
    }

    private fun hold() {
        if (!active || !playing) return
        playing = false
        if (!loading) reader?.pause()
        changed()
    }

    fun resume() {
        if (!active || playing || !focus()) return
        playing = true
        if (!loading) reader?.resume()
        changed()
    }

    fun nextSentence() { if (!loading) reader?.nextSentence() }
    fun previousSentence() { if (!loading) reader?.previousSentence() }

    /** On to the next (or back to the previous) ayah that has a text of its own: ayat explained together share one. */
    fun move(dir: Int) {
        val c = app ?: return
        if (!active) return
        val from = g; val src = TafsirSources.byKey(key)
        loading = true
        reader?.pause()
        job?.cancel()
        job = scope.launch {
            val next = withContext(Dispatchers.IO) {
                fun text(n: Int) = TafsirText.marks(TafsirDb.text(c, src, n)).first
                val now = text(from)
                generateSequence(from + dir) { it + dir }.take(80).takeWhile { it in 0 until QuranIndex.TOTAL }
                    .firstOrNull { n -> text(n).let { it.isNotBlank() && it != now } }
            }
            loading = false
            if (next == null) {
                if (dir > 0) stop() else if (playing) reader?.resume()      // the last ayah ends it; before the first one nothing changes
                return@launch
            }
            g = next; place = null
            listener?.onSentence(null)
            load()
        }
    }

    fun nextRate() {
        val c = app ?: return
        rate = RATES.firstOrNull { it > rate + 0.01f } ?: RATES[0]
        c.getSharedPreferences("tafsir", Context.MODE_PRIVATE).edit().putFloat("voice_rate", rate).apply()
        if (!loading) reader?.setRate(rate)
        changed()
    }

    fun stop() {
        if (!active) return
        active = false; playing = false; loading = false; place = null; resumeOnGain = false
        job?.cancel()
        reader?.shutdown(); reader = null           // the phone's voice engine is let go
        unfocus()
        listener?.onSentence(null)
        changed()
    }

    private fun changed() {
        main.removeCallbacks(endOfPause)
        if (active && !playing) main.postDelayed(endOfPause, 15 * 60_000L)       // forgotten on pause: the notification goes away
        awake(playing)
        TafsirListenService.refresh()
        listener?.onChange()
    }

    private val voice = object : VoiceReader.Listener {
        override fun onPlaying(playing: Boolean) {}          // this object decides; the reader only follows
        override fun onSentence(text: String, index: Int, total: Int) {
            if (!active) return
            awake(playing)
            place = places.getOrNull(index)
            listener?.onSentence(place)
        }
        override fun onPageDone(page: Int) { if (active) move(1) }
        override fun onUnavailable(message: String, needsInstall: Boolean) {
            val l = listener
            stop()
            l?.onProblem(needsInstall)
        }
    }

    /** What is not said: the brackets of a verse, ayah numbers and references such as [البقرة: 23]. */
    private fun spoken(s: String) = s.replace(NOT_SAID, " ").replace('\n', ' ').trim()

    // ── the processor stays awake between two sentences while the screen is off
    private var lock: PowerManager.WakeLock? = null

    private fun awake(on: Boolean) {
        runCatching {
            if (on) {
                val l = lock ?: (app?.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "booky:tafsir")
                    ?.apply { setReferenceCounted(false) }.also { lock = it }
                l?.acquire(5 * 60_000L)                       // renewed with every sentence, so it can never stay behind
            } else lock?.let { if (it.isHeld) it.release() }
        }
    }

    // ── one sound at a time: a recitation ends the reading's turn; a call or the adhan only interrupts it
    private var request: AudioFocusRequest? = null
    private var resumeOnGain = false

    private fun focus(): Boolean {
        val am = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return true
        val r = request ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ change -> focusChanged(change) }, main)
            .build()
        request = r
        return am.requestAudioFocus(r) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun focusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { pause(); unfocus() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                val was = playing || resumeOnGain
                hold(); resumeOnGain = was
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) { resumeOnGain = false; resume() }
        }
    }

    private fun unfocus() {
        val am = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        request?.let { r -> runCatching { am?.abandonAudioFocusRequest(r) } }
        request = null
    }

    private val RATES = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 2f)
    private val NOT_SAID = Regex("[﴿﴾]|\\(\\d{1,3}\\)|\\[[^\\[\\]\\n]{0,45}\\d[^\\[\\]\\n]{0,20}\\]")
}
