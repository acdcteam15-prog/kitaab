package com.pdfreader.app.quran

import android.content.Context
import com.pdfreader.app.ui.base.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Word-by-word meanings. The first time an ayah is opened its words are fetched once from the Quran Foundation's open API
 * (api.quran.com) and kept in `filesDir/quran_words`, so every ayah works offline afterwards. Only the ayah numbers are sent.
 */
internal object WordMeaning {

    class Word(val meaning: String, val transliteration: String)

    /** The words of ayah [g] (Hafs numbering) in order, without the end-of-ayah sign; null when offline and not cached yet. */
    suspend fun load(ctx: Context, idx: QuranIndex, g: Int): List<Word>? = withContext(Dispatchers.IO) {
        val s = idx.surahOf(g)
        val key = "${s.number}:${idx.ayahOf(g)}"
        val dir = File(ctx.filesDir, "quran_words").apply { mkdirs() }
        val f = File(dir, key.replace(':', '_') + ".json")
        val text = if (f.exists()) runCatching { f.readText() }.getOrNull() else null
            ?: runCatching { fetch(key) }.getOrNull()?.also { runCatching { f.writeText(it) } }
        text?.let { parse(it) }
    }

    private fun fetch(key: String): String {
        val c = URL("https://api.quran.com/api/v4/verses/by_key/$key?words=true&word_fields=text_uthmani&word_translation_language=en")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        try {
            if (c.responseCode != 200) error("http ${c.responseCode}")
            return c.inputStream.bufferedReader(Charsets.UTF_8).readText()
        } finally { c.disconnect() }
    }

    private fun parse(json: String): List<Word>? = runCatching {
        val arr = JSONObject(json).getJSONObject("verse").getJSONArray("words")
        val out = ArrayList<Word>()
        for (i in 0 until arr.length()) {
            val w = arr.getJSONObject(i)
            if (w.optString("char_type_name") != "word") continue
            out += Word(w.optJSONObject("translation")?.optString("text").orEmpty(), w.optJSONObject("transliteration")?.optString("text").orEmpty())
        }
        out.takeIf { it.isNotEmpty() }
    }.getOrNull()

    fun offlineMessage() = L.t("Needs the internet the first time you open this ayah.", "يحتاج إلى الإنترنت أول مرة تفتح فيها هذه الآية.")
}
