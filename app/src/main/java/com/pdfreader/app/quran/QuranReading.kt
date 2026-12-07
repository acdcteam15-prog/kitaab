package com.pdfreader.app.quran

/** A way of reciting (qira'a / riwaya) the reader can show. Hafs is the app's own text; the others come from assets/quran/readings. */
class ReadingInfo(val id: String, val name: String, val short: String, val qari: String)

object Readings {
    const val HAFS = "hafs"
    val all = listOf(
        ReadingInfo(HAFS, "حفص عن عاصم", "حفص", "asim"),
        ReadingInfo("warsh", "ورش عن نافع", "ورش", "nafi"),
        ReadingInfo("qalun", "قالون عن نافع", "قالون", "nafi"),
        ReadingInfo("duri", "الدوري عن أبي عمرو", "الدوري", "abuamr"),
        ReadingInfo("shubah", "شعبة عن عاصم", "شعبة", "asim")
    )
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: all.first()
    fun isHafs(id: String?) = id == null || id == HAFS || all.none { it.id == id }
}

/**
 * The text, printed pages and numbering of one non-Hafs reading (assets/quran/readings/<id>.*).
 * Entries are the reading's own ayat in mushaf order: Warsh, Qalun and Al-Duri do not count the basmala of Al-Fatiha
 * as an ayah, so it is entry 0 (shown without a ring). Everything the app keeps (the khitma mark, notes, audio) stays in
 * Hafs numbering, and [toHafs] / [fromHafs] convert, so a place survives switching reading. Pure Kotlin, tested on the real assets.
 */
class ReadingData(val info: ReadingInfo, val ayat: List<String>, metaLines: List<String>, pageLines: List<String>) {

    val total: Int
    /** True when entry 0 is the unnumbered basmala of Al-Fatiha. */
    val unnumberedBasmala: Boolean
    val basmala: String
    private val surahFirst = IntArray(114)
    private val surahCount = IntArray(114)
    private val firstOfSurah: IntArray
    private val headerSurah: IntArray
    private val headerJuz: IntArray
    private val toHafsMap: IntArray
    private val fromHafsMap: IntArray
    val layout: MushafLayout

    init {
        var n = 0; var u = false; var bas = ""; var hs = IntArray(0); var hj = IntArray(0); var to = IntArray(0); var from = IntArray(0)
        for (raw in metaLines) {
            val line = raw.trimEnd()
            if (line.isEmpty() || line.startsWith("#")) continue
            val f = line.split('|')
            when (f[0]) {
                "N" -> n = f[1].toInt()
                "U" -> u = f[1] == "1"
                "BAS" -> bas = f[1]
                "S" -> { val i = f[1].toInt() - 1; surahFirst[i] = f[2].toInt(); surahCount[i] = f[3].toInt() }
                "HS" -> hs = ints(f[1]); "HJ" -> hj = ints(f[1]); "TOH" -> to = ints(f[1]); "FROMH" -> from = ints(f[1])
            }
        }
        require(n == ayat.size && to.size == n && from.size == QuranIndex.TOTAL && hs.size == MushafLayout.PAGES && hj.size == MushafLayout.PAGES) {
            "${info.id}: reading data is damaged"
        }
        total = n; unnumberedBasmala = u; basmala = bas
        headerSurah = hs; headerJuz = hj; toHafsMap = to; fromHafsMap = from
        firstOfSurah = IntArray(114) { surahFirst[it] }
        layout = MushafLayout(pageLines, n)
    }

    /** Hafs global ayah that entry [r] belongs to (several entries can share one when the two readings divide ayat differently). */
    fun toHafs(r: Int): Int = toHafsMap[r.coerceIn(0, total - 1)]

    /** Entry that holds Hafs ayah [g] (its first part when the reading splits it). */
    fun fromHafs(g: Int): Int = fromHafsMap[g.coerceIn(0, QuranIndex.TOTAL - 1)]

    /** Last entry that belongs to Hafs ayah [g] or an earlier one (the end of a range played up to Hafs ayah [g]). */
    fun lastEntryOfHafs(g: Int): Int {
        var lo = 0; var hi = total - 1
        while (lo < hi) { val mid = (lo + hi + 1) ushr 1; if (toHafsMap[mid] <= g) lo = mid else hi = mid - 1 }
        return lo
    }

    fun surahOf(r: Int): Int {
        var lo = 0; var hi = 113
        while (lo < hi) { val mid = (lo + hi + 1) ushr 1; if (firstOfSurah[mid] <= r) lo = mid else hi = mid - 1 }
        return lo + 1
    }

    /** Ayah number as printed in this reading (0 for the unnumbered basmala). */
    fun ayahNumber(r: Int): Int {
        val s = surahOf(r)
        return if (s == 1 && unnumberedBasmala) r else r - firstOfSurah[s - 1] + 1
    }

    fun ayahCount(surah: Int) = surahCount[surah - 1]
    fun firstEntry(surah: Int) = firstOfSurah[surah - 1]
    fun pageSurah(page: Int) = headerSurah[page.coerceIn(0, MushafLayout.PAGES - 1)]
    fun pageJuz(page: Int) = headerJuz[page.coerceIn(0, MushafLayout.PAGES - 1)]

    /** "1:6" style reference of entry [r] in this reading's own numbering, for audio files and labels. */
    fun ref(r: Int): Pair<Int, Int> = surahOf(r) to ayahNumber(r)

    companion object {
        private fun ints(s: String) = if (s.isEmpty()) IntArray(0) else s.split(',').map { it.toInt() }.toIntArray()
    }
}
