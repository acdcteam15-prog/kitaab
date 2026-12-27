package com.pdfreader.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Reads pages aloud with the phone's own text-to-speech (Arabic, or another [language]). It speaks one sentence at a time, so pause,
 * previous/next sentence and speed changes take effect at once, and it tells the reader when a page is finished.
 * All callbacks arrive on the main thread.
 */
class VoiceReader(context: Context, private val listener: Listener, private val language: String = "ar") {

    interface Listener {
        fun onPlaying(playing: Boolean)
        /** A new sentence starts. [index] counts from 0. */
        fun onSentence(text: String, index: Int, total: Int)
        /** The last sentence of [page] has been spoken. */
        fun onPageDone(page: Int)
        /** The voice cannot be used; [needsInstall] is true when the Arabic voice data is missing. */
        fun onUnavailable(message: String, needsInstall: Boolean)
    }

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private var waitingToStart = false

    private var token = 0                       // bumps on every restart; late callbacks of old speech are ignored
    private var page = -1
    private var chunks: List<String> = emptyList()
    private var index = 0
    private var errorsInRow = 0

    var playing = false
        private set
    var rate = 1.0f
        private set

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            main.post {
                if (status != TextToSpeech.SUCCESS) {
                    failed = true
                    listener.onUnavailable(com.pdfreader.app.ui.base.L.t("The phone's voice engine did not start.", "لم يبدأ محرك الصوت في الهاتف."), false)
                } else {
                    setUpArabic()
                }
            }
        }
    }

    private fun setUpArabic() {
        val engine = tts ?: return
        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        val result = engine.setLanguage(Locale.forLanguageTag(language))
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            failed = true
            listener.onUnavailable(if (language == "ar") com.pdfreader.app.ui.base.L.t("No Arabic voice is installed on this phone.", "لا يوجد صوت عربي مثبّت على هذا الهاتف.") else com.pdfreader.app.ui.base.L.t("No voice for this language is installed on this phone.", "لا يوجد صوت لهذه اللغة مثبّت على هذا الهاتف."), true)
            return
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { finished(utteranceId, ok = true) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { finished(utteranceId, ok = false) }
            override fun onError(utteranceId: String?, errorCode: Int) { finished(utteranceId, ok = false) }
        })
        ready = true
        if (waitingToStart) { waitingToStart = false; speakCurrent() }
    }

    /** Called by the engine's thread when one sentence ends. */
    private fun finished(utteranceId: String?, ok: Boolean) {
        val id = utteranceId ?: return
        val tokenOfUtterance = id.substringBefore(':').toIntOrNull() ?: return
        main.post {
            if (tokenOfUtterance != token || !playing) return@post
            if (ok) errorsInRow = 0 else errorsInRow++
            if (errorsInRow >= 3) {
                playing = false
                listener.onPlaying(false)
                listener.onUnavailable(com.pdfreader.app.ui.base.L.t("The voice keeps failing. Check the phone's text-to-speech settings.", "يتوقف الصوت مرارًا. راجع إعدادات تحويل النص إلى كلام في الهاتف."), false)
                return@post
            }
            index++
            speakCurrent()
        }
    }

    private fun speakCurrent() {
        if (!playing || failed) return
        val engine = tts ?: return
        if (!ready) { waitingToStart = true; return }
        if (index >= chunks.size) { listener.onPageDone(page); return }
        listener.onSentence(chunks[index], index, chunks.size)
        engine.setSpeechRate(rate)
        engine.speak(chunks[index], TextToSpeech.QUEUE_FLUSH, null, "$token:$index")
    }

    /** Starts reading [pieces] as page [pageIndex] (counts from 0), from the first sentence. */
    fun speakPage(pageIndex: Int, pieces: List<String>) {
        token++
        tts?.stop()
        page = pageIndex
        chunks = pieces
        index = 0
        errorsInRow = 0
        playing = true
        listener.onPlaying(true)
        speakCurrent()
    }

    fun pause() {
        if (!playing) return
        playing = false
        token++
        tts?.stop()
        waitingToStart = false
        listener.onPlaying(false)
    }

    /** Continues from the start of the sentence that was interrupted. */
    fun resume() {
        if (playing || chunks.isEmpty()) return
        token++
        playing = true
        listener.onPlaying(true)
        speakCurrent()
    }

    fun nextSentence() = jumpSentence(index + 1)
    fun previousSentence() = jumpSentence(index - 1)

    private fun jumpSentence(to: Int) {
        if (chunks.isEmpty()) return
        index = to.coerceIn(0, chunks.size)
        token++
        tts?.stop()
        if (playing) speakCurrent()
    }

    fun setRate(newRate: Float) {
        rate = newRate.coerceIn(0.5f, 2.5f)
        if (playing) {                      // apply at once: say the current sentence again at the new speed
            token++
            tts?.stop()
            speakCurrent()
        }
    }

    fun stop() {
        playing = false
        token++
        chunks = emptyList()
        page = -1
        waitingToStart = false
        tts?.stop()
        listener.onPlaying(false)
    }

    fun shutdown() {
        playing = false
        token++
        waitingToStart = false
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
