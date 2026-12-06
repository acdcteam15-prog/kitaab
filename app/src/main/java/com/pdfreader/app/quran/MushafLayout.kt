package com.pdfreader.app.quran

/**
 * The line-by-line layout of the printed Madani mushaf (assets/quran/pages.txt): 604 pages, 15 lines each
 * (pages 1-2 have 8). Only the placement of words on lines comes from here; the text itself is always the
 * app's own Uthmani text. Pure Kotlin, unit-tested against the real asset.
 *
 * Row syntax (rows of a page are separated by '|'):  H<surah> banner · B basmala · T<item>,<item>,…
 * item:  g.a.b = words a..b (0-based) of ayah g · g.e = its end-of-ayah ring · Q = rub' al-hizb sign.
 */
class MushafLayout(pageLines: List<String>) {

    class Item(val kind: Int, val g: Int, val from: Int, val to: Int) {
        companion object { const val WORDS = 0; const val END = 1; const val QUARTER = 2 }
    }

    sealed class Row {
        class Header(val surah: Int) : Row()
        object Basmala : Row()
        class Text(val items: List<Item>) : Row()
    }

    val pages: List<List<Row>>
    private val firstPage = IntArray(QuranIndex.TOTAL) { -1 }
    private val lastPage = IntArray(QuranIndex.TOTAL) { -1 }
    /** First ayah that begins on each page (0-based page index). */
    val startAyah = IntArray(PAGES)
    /** Last ayah that has words on each page. */
    val lastAyah = IntArray(PAGES)

    init {
        require(pageLines.size >= PAGES) { "pages.txt is damaged" }
        val all = ArrayList<List<Row>>(PAGES)
        for (p in 0 until PAGES) {
            val rows = ArrayList<Row>(15)
            var lo = Int.MAX_VALUE; var hi = -1
            for (r in pageLines[p].split('|')) {
                if (r.isEmpty()) continue
                when (r[0]) {
                    'H' -> rows += Row.Header(r.substring(1).toInt())
                    'B' -> rows += Row.Basmala
                    'T' -> {
                        val items = ArrayList<Item>()
                        for (t in r.substring(1).split(',')) {
                            if (t.isEmpty()) continue
                            if (t == "Q") { items += Item(Item.QUARTER, -1, 0, 0); continue }
                            val f = t.split('.')
                            val g = f[0].toInt()
                            if (g !in 0 until QuranIndex.TOTAL) throw IllegalArgumentException("pages.txt: bad ayah $g")
                            if (f[1] == "e") items += Item(Item.END, g, 0, 0)
                            else items += Item(Item.WORDS, g, f[1].toInt(), f[2].toInt())
                            if (firstPage[g] < 0) firstPage[g] = p
                            lastPage[g] = p
                            if (g < lo) lo = g
                            if (g > hi) hi = g
                        }
                        rows += Row.Text(items)
                    }
                }
            }
            all += rows
            lastAyah[p] = hi
            startAyah[p] = lo
        }
        pages = all
        for (g in 0 until QuranIndex.TOTAL) require(firstPage[g] >= 0) { "pages.txt: ayah $g is missing" }
        // The first ayah that *begins* on a page (a page can open with the end of an ayah from the page before).
        val begins = IntArray(PAGES) { -1 }
        for (g in 0 until QuranIndex.TOTAL) { val p = firstPage[g]; if (begins[p] < 0) begins[p] = g }
        for (p in 0 until PAGES) if (begins[p] >= 0) startAyah[p] = begins[p]
    }

    /** 0-based page on which ayah [g] begins. */
    fun pageOfAyah(g: Int): Int = firstPage[g.coerceIn(0, QuranIndex.TOTAL - 1)]

    /** Last page (0-based) holding words of ayah [g]. */
    fun lastPageOfAyah(g: Int): Int = lastPage[g.coerceIn(0, QuranIndex.TOTAL - 1)]

    companion object { const val PAGES = 604 }
}

/** The arithmetic that turns a line's words into a justified printed line. Pure, so it is unit-tested. */
object MushafJustify {

    /** [gap] between words, [offset] from the right edge to the first word, [scale] to shrink the line if it cannot fit. */
    class Plan(val gap: Float, val offset: Float, val scale: Float)

    /**
     * [widths] of the words at the current text size, [lineWidth] of the column. Lines that fit with a reasonable
     * gap are stretched to the full width (like print); a short last line of a surah keeps its natural gap and is centred;
     * a line that cannot fit even with the smallest gap is scaled down.
     */
    fun plan(widths: FloatArray, lineWidth: Float, minGap: Float, naturalGap: Float, maxGap: Float): Plan {
        val n = widths.size
        if (n == 0) return Plan(naturalGap, 0f, 1f)
        val total = widths.sum()
        if (n == 1) return Plan(naturalGap, ((lineWidth - total) / 2f).coerceAtLeast(0f), if (total > lineWidth) lineWidth / total else 1f)
        val needMin = total + (n - 1) * minGap
        if (needMin > lineWidth) return Plan(minGap, 0f, lineWidth / needMin)
        val gap = (lineWidth - total) / (n - 1)
        if (gap <= maxGap) return Plan(gap, 0f, 1f)
        val natural = total + (n - 1) * naturalGap
        return Plan(naturalGap, (lineWidth - natural) / 2f, 1f)
    }

    /**
     * Text size for a page. [sums] and [counts] are the word-width sums and word counts of its lines measured at [refSize];
     * [minGapEm] is the smallest gap. The widest line is clamped to [lowEm]..[highEm] (in em) so the size stays almost the same
     * from page to page; a line wider than that is scaled down by [plan]. Result never exceeds [maxSize].
     */
    fun fitSize(sums: FloatArray, counts: IntArray, refSize: Float, lineWidth: Float, minGapEm: Float, maxSize: Float,
                lowEm: Float = 16f, highEm: Float = 19.5f): Float {
        var widest = 0f
        for (i in sums.indices) widest = maxOf(widest, sums[i] + (counts[i] - 1).coerceAtLeast(0) * minGapEm * refSize)
        if (widest <= 0f) return maxSize
        widest = widest.coerceIn(lowEm * refSize, highEm * refSize)
        return (refSize * lineWidth / widest).coerceAtMost(maxSize)
    }
}
