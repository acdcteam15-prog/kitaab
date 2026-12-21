package com.pdfreader.app.quran

/**
 * Structure of the mushaf (surahs, juz, rub' al-hizb, Madani pages, sajdas) and Arabic search helpers.
 * Pure Kotlin (no Android), so it is unit-tested against the real assets/quran/meta.txt.
 *
 * Every ayah has a "global index" g = 0..6235 in mushaf order; all progress, bookmarks and playback use it.
 */
class QuranIndex(metaLines: List<String>) {

    class Surah(val number: Int, val name: String, val meccan: Boolean, val ayahCount: Int, val start: Int) {
        val end get() = start + ayahCount - 1
    }

    val surahs: List<Surah>
    val juzStarts: IntArray        // 30
    val quarterStarts: IntArray    // 240 (rub' al-hizb)
    val pageStarts: IntArray       // 604
    private val sajdas: Set<Int>

    init {
        val list = ArrayList<Surah>(114)
        var start = 0
        var j = IntArray(0); var q = IntArray(0); var p = IntArray(0); var d = IntArray(0)
        for (raw in metaLines) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val f = line.split('|')
            when (f[0]) {
                "S" -> { val n = f[4].toInt(); list += Surah(f[1].toInt(), f[2], f[3] == "M", n, start); start += n }
                "J" -> j = ints(f[1]); "Q" -> q = ints(f[1]); "P" -> p = ints(f[1]); "D" -> d = ints(f[1])
            }
        }
        require(list.size == 114 && start == TOTAL) { "meta.txt is damaged" }
        surahs = list; juzStarts = j; quarterStarts = q; pageStarts = p; sajdas = d.toSet()
        pageTable = p   // lets Khatma.percent() count progress in mushaf pages
    }

    fun global(surah: Int, ayah: Int): Int {
        val s = surahs[(surah - 1).coerceIn(0, 113)]
        return s.start + (ayah - 1).coerceIn(0, s.ayahCount - 1)
    }

    fun surahOf(g: Int): Surah = surahs[floorIndex(starts, g.coerceIn(0, TOTAL - 1))]
    fun ayahOf(g: Int): Int = g - surahOf(g).start + 1
    fun juzOf(g: Int): Int = floorIndex(juzStarts, g) + 1               // 1..30
    fun quarterOf(g: Int): Int = floorIndex(quarterStarts, g) + 1       // 1..240 ; hizb = (q-1)/4+1
    fun pageOf(g: Int): Int = floorIndex(pageStarts, g) + 1             // 1..604
    fun isSajda(g: Int) = g in sajdas

    /** "البقرة ٢٥٥" style label. */
    fun label(g: Int): String = "${surahOf(g).name} ${toArabicDigits(ayahOf(g))}"

    /**
     * Understands "2:255", "2 255", "٢:٢٥٥", "البقرة 255", "البقره:٢٥٥", "يس" (surah alone) and "page 50"/"صفحة 50".
     * Returns a global index or null.
     */
    fun parseReference(input: String): Int? {
        val t = ArabicText.normalize(toLatinDigits(input)).replace('：', ':').trim()
        if (t.isEmpty()) return null
        Regex("""^(?:page|صفحه|ص)\s*(\d{1,3})$""").find(t)?.let {
            val pg = it.groupValues[1].toInt(); if (pg in 1..604) return pageStarts[pg - 1]
        }
        Regex("""^(\d{1,3})\s*[:\s.\-]\s*(\d{1,3})$""").find(t)?.let {
            val s = it.groupValues[1].toInt(); val a = it.groupValues[2].toInt()
            if (s in 1..114 && a in 1..surahs[s - 1].ayahCount) return global(s, a)
        }
        Regex("""^(\d{1,3})$""").find(t)?.let { val s = it.groupValues[1].toInt(); if (s in 1..114) return surahs[s - 1].start }
        val m = Regex("""^(.+?)\s*[:\s]?\s*(\d{1,3})?$""").find(t) ?: return null
        val name = m.groupValues[1].removePrefix("سوره ").trim()
        val surah = surahs.firstOrNull { norm(it.name) == name }
            ?: surahs.firstOrNull { norm(it.name).removePrefix("ال") == name.removePrefix("ال") } ?: return null
        val a = m.groupValues[2].toIntOrNull() ?: return surah.start
        return if (a in 1..surah.ayahCount) surah.start + a - 1 else null
    }

    private val starts = IntArray(114) { surahs[it].start }
    private fun norm(s: String) = ArabicText.normalize(s)

    companion object {
        const val TOTAL = 6236

        /** First ayah of every printed page (set when the index is loaded); empty until then. */
        @Volatile var pageTable: IntArray = IntArray(0)

        /** Where ayah [g] starts, in pages from the start of the mushaf (0.0 .. 604.0); 604.0 for [TOTAL]. Needs [pageTable]. */
        fun pageFraction(g: Int): Double {
            val t = pageTable
            if (t.isEmpty()) return g * 604.0 / TOTAL
            if (g >= TOTAL) return t.size.toDouble()
            val i = floorIndex(t, g.coerceAtLeast(0))
            val next = if (i + 1 < t.size) t[i + 1] else TOTAL
            return i + (g - t[i]).toDouble() / (next - t[i]).coerceAtLeast(1)
        }

        fun toArabicDigits(n: Int): String = n.toString().map { if (it in '0'..'9') '٠' + (it - '0') else it }.joinToString("")
        fun toLatinDigits(s: String): String = buildString(s.length) {
            for (c in s) append(when (c) { in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰'); else -> c })
        }

        /** Largest i with arr[i] <= v (arr sorted ascending, arr[0] = 0). */
        fun floorIndex(arr: IntArray, v: Int): Int {
            var lo = 0; var hi = arr.size - 1
            while (lo < hi) { val mid = (lo + hi + 1) ushr 1; if (arr[mid] <= v) lo = mid else hi = mid - 1 }
            return lo
        }

        private fun ints(s: String) = s.split(',').map { it.trim().toInt() }.toIntArray()
    }
}

/** Arabic text helpers shared by search and the build script (keep normalize identical to tools/quran/build.py). */
object ArabicText {
    private val map = mapOf('أ' to 'ا', 'إ' to 'ا', 'آ' to 'ا', 'ٱ' to 'ا', 'ى' to 'ي', 'ؤ' to 'و', 'ئ' to 'ي', 'ة' to 'ه')

    fun normalize(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val o = c.code
            if (o in 0x610..0x61A || o in 0x64B..0x65F || o == 0x670 || o in 0x6D6..0x6ED || o == 0x640) continue
            sb.append(map[c] ?: c)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun tokenMatches(token: String, w: String, whole: Boolean) =
        if (whole) token == w || token == "و$w" || token == "ف$w" || token == "ب$w" || token == "ل$w" else token.contains(w)

    /**
     * Ranges of [uthmani] (the diacritized ayah) to colour for [query]. [simple] is the plain-spelling line of
     * the same ayah (search.txt): when it has the same words as [uthmani] the words are matched there (so
     * "الصلاة" also lights "ٱلصَّلَوٰةَ"); otherwise the diacritic-free letters of the Uthmani words are used.
     */
    fun highlight(uthmani: String, simple: String, query: String, wholeWord: Boolean = false): List<IntRange> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val toks = ArrayList<IntRange>()
        var i = 0
        while (i < uthmani.length) {
            if (uthmani[i] == ' ') { i++; continue }
            var j = i; while (j < uthmani.length && uthmani[j] != ' ') j++
            if (normalize(uthmani.substring(i, j)).isNotEmpty()) toks += i until j   // skips stand-alone pause marks
            i = j
        }
        val st = simple.split(' ')
        val texts = if (st.size == toks.size) st else toks.map { normalize(uthmani.substring(it.first, it.last + 1)) }
        val out = ArrayList<IntRange>()
        for ((k, t) in texts.withIndex()) if (words.any { tokenMatches(t, it, wholeWord) }) out += toks[k]
        return out
    }

    /**
     * Finds ayat (global indexes) whose normalized text contains every word of [query].
     * [lines] is assets/quran/search.txt (already normalized). Whole-word match when [wholeWord].
     */
    fun search(lines: List<String>, query: String, wholeWord: Boolean = false, limit: Int = 500): List<Int> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val out = ArrayList<Int>()
        for ((i, line) in lines.withIndex()) {
            val ok = if (wholeWord) {
                val tokens = line.split(' ')
                words.all { w -> tokens.any { t -> tokenMatches(t, w, true) } }
            } else words.all { line.contains(it) }
            if (ok) { out += i; if (out.size >= limit) break }
        }
        return out
    }
}
