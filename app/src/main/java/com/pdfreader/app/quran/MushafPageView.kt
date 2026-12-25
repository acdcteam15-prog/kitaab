package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View

/** What the page view needs to know from the reader (text, theme, marks, what is being recited). */
internal interface MushafSource {
    val layout: MushafLayout
    val theme: QTheme
    fun words(g: Int): List<String>
    fun ayahNumber(g: Int): Int
    fun isSajda(g: Int): Boolean
    fun sajdaWords(g: Int): IntRange?      // the words of ayah g to draw the sajda line above, or null
    fun surahName(n: Int): String
    fun surahOrigin(n: Int): String        // "مكية" / "مدنية", on the right of the surah banner
    fun surahAyat(n: Int): String          // "آياتها ٢٨٦", on its left
    fun marks(g: Int): Int                 // bit 1 = bookmark, bit 2 = note, bits 4-12 = mark colour index (value shr 2)
    val playingG: Int
    val flashG: Int
    fun hlWords(g: Int): BooleanArray?     // search highlight per word, or null
    fun headerLeft(page: Int): String      // e.g. "الجزء ٣"
    fun headerRight(page: Int): String     // e.g. "البقرة"
    val typeface: android.graphics.Typeface?   // the reading's own font, or null for the default Amiri Quran
    val basmala: String                    // the basmala row as written in this reading
    val topBand: Int                       // px of camera cutout the header line uses in full screen (0 when the bars are shown)
    val notch: RectF?                      // the camera cutout at the top edge in full screen, else null
}

/**
 * One whole mushaf page drawn on one screen: the printed 15 lines, each justified to the same width, surah banners,
 * the basmala, end-of-ayah rings. Tap an ayah for its actions, tap the margin to hide/show the bars.
 * The text size is fitted so the page always fits; [sizeScale] narrows the column, [spaceScale] tightens the lines.
 */
internal class MushafPageView(ctx: Context, private val src: MushafSource) : View(ctx) {

    var onAyahTap: (Int) -> Unit = {}
    var onHeaderTap: (Int) -> Unit = {}
    var onBlankTap: () -> Unit = {}
    var onWordLongPress: (g: Int, word: Int) -> Unit = { _, _ -> }   // hold a word: its meaning
    var sizeScale = 1f
    var spaceScale = 1f

    private class Cell(val text: String, val g: Int, val kind: Int, val word: Int) { var x = 0f; var w = 0f }
    private class Line(val kind: Int, val top: Float, val surah: Int, val cells: List<Cell>, val scale: Float)

    private val d = ctx.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = src.typeface ?: QuranFonts.load(ctx) }
    /** The ayah signs, when the chosen font cannot put the number in the ring (see QuranFonts.markFace). */
    private val markFace = if (src.typeface == null) QuranFonts.markFace(ctx) else null
    private val textFace = paint.typeface
    private fun cellWidth(c: Cell): Float {
        if (c.kind != 1 || markFace == null) return paint.measureText(c.text)
        paint.typeface = markFace
        return paint.measureText(c.text).also { paint.typeface = textFace }
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val side = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = com.pdfreader.app.ui.base.TextStyle.face(ctx, true) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val ribbon = android.graphics.Path()
    private val sajdaLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    private var page = -1
    private var lines: List<Line> = emptyList()
    private var textSize = 0f
    private var rowH = 0f
    private var colLeft = 0f
    private var colW = 0f
    private var hl = HashMap<Int, BooleanArray?>()

    // A single tap is acted on only after [DOUBLE_TAP_MS]; a second tap in that time is a double tap, which the reader
    // handles for the whole screen (full screen on / off), so the first tap must not open the ayah actions.
    private var downX = 0f; private var downY = 0f; private var downT = 0L; private var moved = false
    private var pending: Runnable? = null
    private var pendX = 0f; private var pendY = 0f
    private var longPress: Runnable? = null
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop

    fun setPage(p: Int) {
        page = p
        contentDescription = L.t("Page ${p + 1}", "صفحة ${QuranIndex.toArabicDigits(p + 1)}")
        rebuild(); invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); rebuild() }

    /** Re-measure after the text size / spacing / search highlight changed. */
    fun relayout() { rebuild(); invalidate() }

    private fun cellsOf(row: MushafLayout.Row.Text): List<Cell> {
        val out = ArrayList<Cell>(14)
        for (it in row.items) when (it.kind) {
            MushafLayout.Item.QUARTER -> out += Cell("۞", -1, 2, 0)
            MushafLayout.Item.END -> {
                out += Cell(QuranFonts.endMark(context, src.ayahNumber(it.g)), it.g, 1, 0)
                if (src.isSajda(it.g)) out += Cell("۩", it.g, 3, 0)
            }
            else -> {
                val ws = src.words(it.g)
                for (i in it.from..it.to) out += Cell(ws.getOrElse(i) { "" }, it.g, 0, i)
            }
        }
        return out
    }

    private fun rebuild() {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f || page < 0) { lines = emptyList(); return }
        hl.clear()
        val rows = src.layout.pages[page]
        val n = rows.size
        val band = src.topBand
        val headH = if (band > 0) band + 6 * d else 26 * d
        val footH = if (band > 0) 28 * d else 12 * d   // full screen: the page number sits at the bottom, never under the camera
        val availH = h - headH - footH
        rowH = if (n >= 15) availH / 15f * spaceScale else availH * spaceScale / (n + 3)
        val top0 = headH + (availH - rowH * n) / 2f
        colW = (w - 20 * d) * sizeScale
        colLeft = (w - colW) / 2f

        val ref = 100f
        paint.textSize = ref
        val all = rows.map { if (it is MushafLayout.Row.Text) cellsOf(it) else null }
        val sums = ArrayList<Float>(); val counts = ArrayList<Int>()
        for (c in all) if (c != null) { sums += c.sumOf { cellWidth(it).toDouble() }.toFloat(); counts += c.size }
        textSize = MushafJustify.fitSize(sums.toFloatArray(), counts.toIntArray(), ref, colW, 0.10f, minOf(rowH * 0.74f, 34 * d))
        paint.textSize = textSize

        val out = ArrayList<Line>(n)
        for ((i, r) in rows.withIndex()) {
            val top = top0 + i * rowH
            when (r) {
                is MushafLayout.Row.Header -> out += Line(1, top, r.surah, emptyList(), 1f)
                is MushafLayout.Row.Basmala -> out += Line(2, top, 0, emptyList(), 1f)
                is MushafLayout.Row.Text -> {
                    val cells = all[i]!!
                    for (c in cells) c.w = cellWidth(c)
                    val plan = MushafJustify.plan(FloatArray(cells.size) { cells[it].w }, colW, 0.10f * textSize, 0.32f * textSize, 1.0f * textSize)
                    var x = colLeft + colW - plan.offset
                    for (c in cells) {
                        c.w *= plan.scale
                        x -= c.w; c.x = x
                        x -= plan.gap
                    }
                    out += Line(0, top, 0, cells, plan.scale)
                }
            }
        }
        lines = out
    }

    private fun hlOf(g: Int): BooleanArray? = hl.getOrPut(g) { src.hlWords(g) }

    override fun onDraw(c: Canvas) {
        if (lines.isEmpty()) return
        val th = src.theme
        // header and footer, like the printed page
        small.textSize = 11.5f * d
        small.color = th.inkSoft
        // One line: surah name on the right with the page number right beside it (never in the middle, where a camera
        // cut-out can hide it, and never at the foot), Juz on the left. In full screen the line sits in the camera band.
        val band = src.topBand
        val baseY = if (band > 0) band / 2f + small.textSize * 0.35f else 18 * d
        small.textAlign = Paint.Align.RIGHT
        val surahName = src.headerRight(page)
        c.drawText(surahName, width - 14 * d, baseY, small)
        val pn = QuranIndex.toArabicDigits(page + 1)
        val nameW = small.measureText(surahName)
        small.color = th.ink
        small.isFakeBoldText = true
        c.drawText(pn, width - 14 * d - nameW - 10 * d, baseY, small)
        small.isFakeBoldText = false
        small.color = th.inkSoft
        small.textAlign = Paint.Align.LEFT
        c.drawText(src.headerLeft(page), 14 * d, baseY, small)

        val playing = src.playingG; val flash = src.flashG
        for (ln in lines) {
            val cy = ln.top + rowH / 2f
            when (ln.kind) {
                1 -> drawBanner(c, ln, th)
                2 -> {
                    paint.color = th.ink
                    paint.textSize = textSize
                    var wd = paint.measureText(src.basmala)
                    if (wd > colW) { paint.textSize = textSize * colW / wd; wd = colW }
                    c.drawText(src.basmala, colLeft + (colW - wd) / 2f, cy + paint.textSize * 0.25f, paint)
                    paint.textSize = textSize
                }
                else -> {
                    val size = textSize * ln.scale
                    paint.textSize = size
                    val base = cy + size * 0.25f
                    // highlight behind the ayah being recited / just jumped to
                    var i = 0
                    while (i < ln.cells.size) {
                        val g = ln.cells[i].g
                        var j = i
                        while (j + 1 < ln.cells.size && ln.cells[j + 1].g == g) j++
                        val mk = if (g >= 0) src.marks(g) else 0
                        if (mk and 1 != 0) {
                            fill.color = (QuranMarks.argb(mk shr 2) and 0x00FFFFFF) or 0x30000000
                            rect.set(ln.cells[j].x - size * 0.12f, ln.top + rowH * 0.06f, ln.cells[i].x + ln.cells[i].w + size * 0.12f, ln.top + rowH * 0.94f)
                            c.drawRoundRect(rect, size * 0.3f, size * 0.3f, fill)
                        }
                        if (g >= 0 && (g == playing || g == flash)) {
                            fill.color = (th.accent and 0x00FFFFFF) or (if (g == playing) 0x38000000 else 0x24000000)
                            rect.set(ln.cells[j].x - size * 0.12f, ln.top + rowH * 0.08f, ln.cells[i].x + ln.cells[i].w + size * 0.12f, ln.top + rowH * 0.92f)
                            c.drawRoundRect(rect, size * 0.3f, size * 0.3f, fill)
                        }
                        i = j + 1
                    }
                    // sajda: a line above the word(s) where the prostration is made, as in the printed mushaf
                    var sl = Float.MAX_VALUE; var sr = -Float.MAX_VALUE
                    for (cell in ln.cells) {
                        if (cell.kind == 0 && cell.g >= 0 && src.sajdaWords(cell.g)?.contains(cell.word) == true) {
                            if (cell.x < sl) sl = cell.x
                            if (cell.x + cell.w > sr) sr = cell.x + cell.w
                        }
                    }
                    if (sr > sl) {
                        sajdaLine.color = th.accent
                        sajdaLine.strokeWidth = maxOf(1.6f * d, size * 0.055f)
                        val ly = ln.top + rowH * 0.11f
                        c.drawLine(sl - size * 0.04f, ly, sr + size * 0.04f, ly, sajdaLine)
                    }
                    for (cell in ln.cells) {
                        if (cell.kind == 0) {
                            val marked = hlOf(cell.g)?.getOrNull(cell.word) == true
                            if (marked) {
                                fill.color = (th.accent and 0x00FFFFFF) or 0x66000000
                                rect.set(cell.x - size * 0.05f, ln.top + rowH * 0.14f, cell.x + cell.w + size * 0.05f, ln.top + rowH * 0.86f)
                                c.drawRoundRect(rect, size * 0.2f, size * 0.2f, fill)
                            }
                            paint.color = th.ink
                        } else paint.color = th.accent
                        val m = if (cell.kind == 1) src.marks(cell.g) else 0
                        if (m and 1 != 0) paint.color = QuranMarks.argb(m shr 2)
                        if (cell.kind == 1 && markFace != null) paint.typeface = markFace
                        c.drawText(cell.text, cell.x, base, paint)
                        paint.typeface = textFace
                        if (m != 0) {
                            val mx = cell.x + cell.w / 2f
                            if (m and 1 != 0) {
                                // a bookmark ribbon above the ring, in the mark's colour
                                fill.color = QuranMarks.argb(m shr 2)
                                val rw = size * 0.46f; val rh = rowH * 0.34f; val top = ln.top + rowH * 0.02f
                                ribbon.reset()
                                ribbon.moveTo(mx - rw / 2f, top); ribbon.lineTo(mx + rw / 2f, top)
                                ribbon.lineTo(mx + rw / 2f, top + rh); ribbon.lineTo(mx, top + rh * 0.72f)
                                ribbon.lineTo(mx - rw / 2f, top + rh); ribbon.close()
                                c.drawPath(ribbon, fill)
                            }
                            if (m and 2 != 0) {
                                fill.color = th.accent
                                c.drawCircle(mx, ln.top + rowH * 0.90f, size * 0.10f, fill)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun drawBanner(c: Canvas, ln: Line, th: QTheme) {
        rect.set(colLeft, ln.top + rowH * 0.08f, colLeft + colW, ln.top + rowH * 0.92f)
        val rad = rowH * 0.2f
        fill.color = th.banner
        c.drawRoundRect(rect, rad, rad, fill)
        stroke.color = (th.accent and 0x00FFFFFF) or 0xAA000000.toInt()
        stroke.strokeWidth = 1.5f * d
        c.drawRoundRect(rect, rad, rad, stroke)
        rect.inset(3 * d, 3 * d)
        stroke.strokeWidth = 0.8f * d
        c.drawRoundRect(rect, rad * 0.8f, rad * 0.8f, stroke)
        val label = "سورة " + src.surahName(ln.surah)
        paint.color = th.accent
        paint.textSize = minOf(textSize * 1.15f, rowH * 0.5f)
        val wd = paint.measureText(label)
        c.drawText(label, colLeft + (colW - wd) / 2f, ln.top + rowH / 2f + paint.textSize * 0.25f, paint)
        paint.textSize = textSize
        // both sides of the name: where the surah was revealed and how many ayat it has (left out where there is no room)
        side.color = th.inkSoft
        side.textSize = minOf(12f * d, rowH * 0.32f)
        val origin = src.surahOrigin(ln.surah); val ayat = src.surahAyat(ln.surah)
        val room = (colW - wd) / 2f - 20 * d
        if (maxOf(side.measureText(origin), side.measureText(ayat)) > room) return
        val y = ln.top + rowH / 2f + side.textSize * 0.35f
        side.textAlign = Paint.Align.RIGHT
        c.drawText(origin, colLeft + colW - 12 * d, y, side)
        side.textAlign = Paint.Align.LEFT
        c.drawText(ayat, colLeft + 12 * d, y, side)
    }

    private fun handleTap(x: Float, y: Float) {
        for (ln in lines) {
            if (y < ln.top || y >= ln.top + rowH) continue
            if (ln.kind == 1) { onHeaderTap(ln.surah); return }
            if (ln.kind == 0) {
                var best: Cell? = null; var bestD = Float.MAX_VALUE
                for (cell in ln.cells) {
                    val dx = if (x < cell.x) cell.x - x else if (x > cell.x + cell.w) x - cell.x - cell.w else 0f
                    if (dx < bestD) { bestD = dx; best = cell }
                }
                val b = best
                if (b != null && bestD <= 14 * d && b.g >= 0) { onAyahTap(b.g); return }
            }
            break
        }
        onBlankTap()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; downT = e.eventTime; moved = false
                cancelWordHold()
                val r = Runnable {
                    longPress = null
                    if (!moved) wordAt(downX, downY)?.let { w -> moved = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onWordLongPress(w.g, w.word) }
                }
                longPress = r
                postDelayed(r, android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > slop) { moved = true; cancelWordHold() }
            MotionEvent.ACTION_POINTER_DOWN -> { moved = true; cancelWordHold() }
            MotionEvent.ACTION_CANCEL -> cancelWordHold()
            MotionEvent.ACTION_UP -> { cancelWordHold(); if (!moved && e.eventTime - downT < 300) {
                val prev = pending
                if (prev != null) {
                    removeCallbacks(prev); pending = null
                    // two taps far apart are two single taps, not a double tap
                    if (Math.hypot((e.x - pendX).toDouble(), (e.y - pendY).toDouble()) > 100 * d) { handleTap(pendX, pendY); schedule(e.x, e.y) }
                } else schedule(e.x, e.y)
            } }
        }
        return true
    }

    private fun cancelWordHold() { longPress?.let { removeCallbacks(it) }; longPress = null }

    /** The text word (not a ring or sign) under a point, or null. */
    private fun wordAt(x: Float, y: Float): Cell? {
        for (ln in lines) {
            if (ln.kind != 0 || y < ln.top || y >= ln.top + rowH) continue
            return ln.cells.firstOrNull { it.kind == 0 && it.g >= 0 && x >= it.x - 6 * d && x <= it.x + it.w + 6 * d }
        }
        return null
    }

    private fun schedule(x: Float, y: Float) {
        pendX = x; pendY = y
        val r = Runnable { pending = null; handleTap(x, y) }
        pending = r
        postDelayed(r, DOUBLE_TAP_MS)
    }

    override fun onDetachedFromWindow() { pending?.let { removeCallbacks(it) }; pending = null; cancelWordHold(); super.onDetachedFromWindow() }

    companion object { const val DOUBLE_TAP_MS = 380L }

    override fun performClick(): Boolean = super.performClick()
}
