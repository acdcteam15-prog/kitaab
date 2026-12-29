package com.pdfreader.app.azkar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.AyahCard
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranFonts
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranSpans
import com.pdfreader.app.quran.QuranUi
import com.pdfreader.app.quran.VerseTap
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.TextStyle

/**
 * The quiet reading page of an azkar card: only the words, in the middle and large. The hadith, the source and the notes wait behind
 * one line at the foot. (The page like the printed guide, with everything on it, is [AzkarPage]; it is also the shared picture.)
 */
internal object AzkarSimple {

    /** Letters without the diacritics decide the size, so a short dhikr is large and a long one still fits. */
    private fun size(text: String): Float {
        val n = text.count { it.isLetterOrDigit() }
        return when { n <= 40 -> 32f; n <= 90 -> 28f; n <= 170 -> 25f; n <= 300 -> 22.5f; else -> 20.5f }
    }

    /** [open]: the hadith and the notes are shown from the start; [onOpen] is told when the person opens or closes them. */
    fun build(ctx: Context, th: QTheme, c: ACard, main: String, source: String?, open: Boolean, onOpen: (Boolean) -> Unit,
              onLongPress: () -> Unit, onTap: () -> Unit): PageHandle {
        fun dp(v: Int) = PrayerUi.dp(ctx, v)
        val bold = AzkarFonts.typeface(ctx, true); val semi = AzkarFonts.typeface(ctx, false)
        val accentMark = QuranUi.color(ctx, R.attr.kAccent)

        fun tv(s: CharSequence, sp: Float, color: Int, face: Typeface, center: Boolean, raw: Boolean = false) = TextView(ctx).apply {
            text = if (raw) s else AzkarNotes.style(QuranSpans.style(ctx, s), accentMark)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * AzkarFonts.scale(ctx)); setTextColor(color); typeface = face; tag = TextStyle.KEEP_FONT
            textDirection = View.TEXT_DIRECTION_RTL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = if (center) Gravity.CENTER else Gravity.START
            setLineSpacing(0f, 1.4f)
        }
        fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
        }
        // these count with a tap; the notes and the links do not
        val words = ArrayList<View>()
        fun add(v: View, top: Int) { col.addView(v, lp(top)); words += v }

        c.title?.let { add(tv(it, 14f, th.accent, bold, true), 0) }
        c.pre?.let { add(tv(it, 14f, th.inkSoft, semi, true), 6) }
        if (c.b == 1) add(tv(AzkarCards.BASMALA_TEXT, 21f, th.ink, QuranFonts.load(ctx), true, raw = true), 6)

        var refresh: (Int) -> Unit = {}
        val parts = c.parts
        if (parts != null) {
            val lines = parts.map { p ->
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER_VERTICAL
                    background = rounded(th.surface, 18f, ctx, (th.inkSoft and 0x00FFFFFF) or 0x33000000, 1f); setPadding(dp(16), dp(14), dp(16), dp(14))
                    addView(tv(p.text, 23f, th.ink, bold, false), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(tv("×" + L.n("${p.n}"), 16f, th.accent, bold, true).apply { setPadding(dp(10), 0, 0, 0) })
                }.also { add(it, 12) }
            }
            refresh = { cnt ->
                var from = 0
                parts.forEachIndexed { i, p -> lines[i].alpha = if (cnt >= from + p.n) 0.4f else if (cnt >= from || cnt == 0) 1f else 0.7f; from += p.n }
            }
        } else if (c.items != null) {
            c.items.forEachIndexed { i, s -> add(tv("${QuranIndex.toArabicDigits(i + 1)}.  $s", 20f, th.ink, bold, false), 10) }
        } else if (c.q != null) {
            val verse = tv(main.removePrefix("﴿").removeSuffix("﴾").trim(), size(main), th.ink, QuranFonts.load(ctx), true, raw = true)
            col.addView(AyahCard.wrap(verse, th, -2), lp(8)); words += verse
        } else add(tv(main, size(main), th.ink, bold, true), 8)

        val verse = if (parts != null || c.items != null) null else if (c.q != null) main else Regex("﴿[^﴾]+﴾").find(main)?.value
        if (source != null || verse != null) {
            val line = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER }
            source?.let { line.addView(tv(it, 13f, th.inkSoft, semi, true)) }
            verse?.let { v ->
                line.addView(tv(L.t("Open in the Quran ‹", "افتح في المصحف ‹"), 13f, th.accent, bold, true).apply {
                    setPadding(dp(12), dp(8), dp(12), dp(8)); setOnClickListener { VerseTap.open(ctx, v) }
                })
            }
            col.addView(line, lp(6))
        }
        c.t2?.let { add(tv(it, 17f, th.ink, bold, true), 10) }
        // "3 times" is on the button; only a count in words needs a line
        c.nt?.let { add(tv(it, 15f, th.accent, bold, true), 8) }
        c.tip?.let { add(tv(it, 13f, th.inkSoft, semi, true), 8) }

        val notes = c.h.orEmpty().size + c.f.orEmpty().size
        val foot = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(dp(22), 0, dp(22), dp(10)) }
        if (notes > 0) {
            val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
            c.h?.forEach { s ->
                body.addView(tv(s, 14f, th.ink, semi, false).apply { background = rounded(th.surface, 18f, ctx); setPadding(dp(14), dp(10), dp(14), dp(10)); VerseTap.attach(this) }, lp(8))
            }
            c.f?.takeIf { it.isNotEmpty() }?.let { body.addView(tv(it.joinToString("\n"), 11.5f, th.inkSoft, semi, false).apply { VerseTap.attach(this) }, lp(8)) }
            val name = if (c.h.isNullOrEmpty()) L.t("Source", "المصدر") else L.t("Hadith and source", "الحديث والمصدر")
            var on = open
            val head = tv("", 13f, th.accent, bold, true).apply { setPadding(dp(16), dp(10), dp(16), dp(10)) }
            fun paint() { head.text = name + if (on) "  ▴" else "  ▾"; body.visibility = if (on) View.VISIBLE else View.GONE }
            paint()
            foot.addView(head, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            foot.addView(body, LinearLayout.LayoutParams(-1, -2))
            head.setOnClickListener {
                on = !on; paint(); onOpen(on)
                // the notes open below the line: bring them into view
                if (on) head.post { (foot.parent?.parent as? ScrollView)?.smoothScrollTo(0, foot.top - dp(60)) }
            }
        }

        val page = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        page.addView(col, LinearLayout.LayoutParams(-1, 0, 1f).apply { height = -2 })
        page.addView(foot, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(ctx).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(page, ViewGroup.LayoutParams(-1, -2)) }
        for (v in words + listOf<View>(col, page)) { v.setOnClickListener { onTap() }; v.setOnLongClickListener { onLongPress(); true } }
        val root = FrameLayout(ctx).apply { addView(scroll, FrameLayout.LayoutParams(-1, -1)) }
        return PageHandle(root, refresh)
    }
}

/** The one big button of the azkar page: what is left stands inside a ring that fills with every tap. */
internal class CountButton(ctx: Context, private val th: QTheme) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = TextStyle.face(ctx, true) }
    private val box = RectF()
    private var left = 1; private var need = 1
    private var shown = 0f
    private var goal = -1f
    private var move: android.animation.ValueAnimator? = null

    init { isClickable = true; isFocusable = true }

    /** [glide]: the ring moves to the new count; without it (another card) it jumps there. */
    fun set(count: Int, need: Int, glide: Boolean) {
        this.need = need.coerceAtLeast(1); left = (this.need - count).coerceAtLeast(0)
        contentDescription = if (left == 0) L.t("Done", "تمّ") else L.t("$left left of $need, tap to count", "باقي $left من $need، اضغط للعدّ")
        val to = 1f - left / this.need.toFloat()
        if (glide && to == goal) return            // asked again for what it already shows
        goal = to
        move?.cancel()
        if (!glide) { shown = to; invalidate(); return }
        move = android.animation.ValueAnimator.ofFloat(shown, to).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
        animate().cancel(); scaleX = 0.94f; scaleY = 0.94f
        animate().scaleX(1f).scaleY(1f).setDuration(180).start()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = minOf(width, height) / 2f - 5 * d
        val done = left == 0
        fill.color = if (done) th.accent else (th.accent and 0x00FFFFFF) or 0x1F000000
        c.drawCircle(cx, cy, r - 5 * d, fill)
        line.strokeWidth = 5 * d
        line.color = (th.inkSoft and 0x00FFFFFF) or 0x33000000; c.drawCircle(cx, cy, r, line)
        box.set(cx - r, cy - r, cx + r, cy + r)
        if (shown > 0f) { line.color = th.accent; c.drawArc(box, -90f, 360f * shown, false, line) }
        if (done || need == 1) {
            // a tick: filled when done, only its outline while the card waits for its one reading
            line.color = if (done) th.onAccent else th.accent; line.strokeWidth = 4 * d
            c.drawLine(cx - 11 * d, cy + 1 * d, cx - 3 * d, cy + 9 * d, line); c.drawLine(cx - 3 * d, cy + 9 * d, cx + 12 * d, cy - 8 * d, line)
        } else {
            label.color = th.accent; label.textSize = 27 * d
            c.drawText(L.n("$left"), cx, cy - (label.ascent() + label.descent()) / 2, label)
        }
    }
}

/** How far today's section is, as one thin line over the page: a piece for every card, filled when the card is done. */
internal class CardsLine(ctx: Context, private val th: QTheme) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var done = BooleanArray(0); private var at = 0

    fun set(done: BooleanArray, at: Int) { this.done = done; this.at = at; invalidate() }

    override fun onDraw(c: Canvas) {
        val n = done.size
        if (n == 0) return
        val gap = if (n > 40) 1f * d else 2.5f * d
        val w = (width - gap * (n - 1)) / n
        val soft = (th.inkSoft and 0x00FFFFFF) or 0x44000000
        for (i in 0 until n) {
            val x = width - (i + 1) * w - i * gap               // the first card is on the right
            val h = if (i == at) height.toFloat() else 3f * d
            p.color = if (done[i]) th.accent else if (i == at) th.ink else soft
            box.set(x, (height - h) / 2, x + w, (height + h) / 2)
            c.drawRoundRect(box, h / 2, h / 2, p)
        }
    }
}
