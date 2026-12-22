package com.pdfreader.app.quran

import android.content.Context

/**
 * The bundled, offline Quran (assets/quran):
 *  - quran.txt    Tanzil Uthmani text 1.1 (verified; the text is never changed, only read)
 *  - search.txt   the same ayat in plain spelling without diacritics, for search
 *  - muyassar.txt التفسير الميسر, one line per ayah
 *  - intro.txt    the name and aims of every surah (المختصر في التفسير)
 *  - meta.txt     surahs, juz, rub' al-hizb, Madani pages, sajdas
 *  - pages.txt    the 15-line layout of the printed Madani mushaf (words on each line), see MushafLayout
 * Loaded once per process, on first use, off the main thread by callers.
 */
object QuranData {

    @Volatile private var _index: QuranIndex? = null
    @Volatile private var _ayat: List<String>? = null
    /** The marked text and whether it was built with the «لا» signs. */
    @Volatile private var _marked: Pair<Boolean, List<String>>? = null
    @Volatile private var _search: List<String>? = null
    @Volatile private var _tafsir: List<String>? = null
    @Volatile private var _intro: List<String>? = null
    @Volatile private var _mushaf: MushafLayout? = null

    private fun lines(ctx: Context, name: String): List<String> =
        ctx.assets.open("quran/$name").bufferedReader(Charsets.UTF_8).useLines { seq ->
            seq.filter { it.isNotBlank() && !it.startsWith("#") }.toList()
        }

    fun index(ctx: Context): QuranIndex = _index ?: synchronized(this) {
        _index ?: QuranIndex(ctx.assets.open("quran/meta.txt").bufferedReader(Charsets.UTF_8).readLines()).also { _index = it }
    }

    fun mushaf(ctx: Context): MushafLayout = _mushaf ?: synchronized(this) {
        _mushaf ?: MushafLayout(ctx.assets.open("quran/pages.txt").bufferedReader(Charsets.UTF_8).readLines()).also { _mushaf = it }
    }

    private val readings = HashMap<String, ReadingData>()
    private val readingFonts = HashMap<String, android.graphics.Typeface?>()

    /** A non-Hafs reading (text, printed pages, numbering), loaded once. Call off the main thread the first time. */
    fun reading(ctx: Context, id: String): ReadingData = synchronized(readings) {
        readings.getOrPut(id) {
            fun lines(name: String) = ctx.assets.open("quran/readings/$name").bufferedReader(Charsets.UTF_8).readLines()
            ReadingData(Readings.byId(id), lines("$id.txt").filter { it.isNotEmpty() }, lines("$id.meta"), lines("$id.pg").filter { it.isNotEmpty() })
        }
    }

    /** The KFGQPC font that draws a reading's text (null if it cannot be loaded; the default font is used then). */
    fun readingFont(ctx: Context, id: String): android.graphics.Typeface? = synchronized(readingFonts) {
        readingFonts.getOrPut(id) { runCatching { android.graphics.Typeface.createFromAsset(ctx.assets, "quran/readings/fonts/$id.ttf") }.getOrNull() }
    }

    /** The plain text of quran.txt, exactly as the Tanzil file has it. */
    private fun plain(ctx: Context): List<String> = _ayat ?: synchronized(this) {
        _ayat ?: lines(ctx, "quran.txt").also { check(it.size == QuranIndex.TOTAL) { "quran.txt is damaged" }; _ayat = it }
    }

    /** The ayat as the reader shows them: with the stop marks at the end of their words when the person has them on (see [QuranWaqf]). */
    fun ayat(ctx: Context): List<String> {
        val base = plain(ctx)
        if (!QuranWaqf.enabled(ctx)) return base
        val la = QuranWaqf.la(ctx)
        _marked?.let { if (it.first == la) return it.second }
        return synchronized(this) {
            _marked?.takeIf { it.first == la }?.second
                ?: runCatching { QuranWaqf.build(ctx, base, la) }.getOrDefault(base).also { _marked = la to it }
        }
    }

    fun ayah(ctx: Context, g: Int): String = ayat(ctx)[g]

    fun tafsir(ctx: Context, g: Int): String = (_tafsir ?: synchronized(this) {
        _tafsir ?: lines(ctx, "muyassar.txt").also { _tafsir = it }
    }).getOrElse(g) { "" }

    fun intro(ctx: Context, surah: Int): String = (_intro ?: synchronized(this) {
        _intro ?: lines(ctx, "intro.txt").also { _intro = it }
    }).getOrElse(surah - 1) { "" }.replace("\\n", "\n")

    fun searchLine(ctx: Context, g: Int): String =
        (_search ?: synchronized(this) { _search ?: lines(ctx, "search.txt").also { _search = it } }).getOrElse(g) { "" }

    fun search(ctx: Context, query: String, wholeWord: Boolean): List<Int> {
        val s = _search ?: synchronized(this) { _search ?: lines(ctx, "search.txt").also { _search = it } }
        return ArabicText.search(s, query, wholeWord)
    }

    /** True when the surah opens with the basmala shown as a header (all but Al-Fatiha, where it is ayah 1, and At-Tawbah). */
    fun hasBasmalaHeader(surah: Int) = surah != 1 && surah != 9

    const val BASMALA = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"
}
