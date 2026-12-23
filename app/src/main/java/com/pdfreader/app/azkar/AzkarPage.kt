package com.pdfreader.app.azkar

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.TextViewCompat
import com.pdfreader.app.R
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranUi
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.TextStyle

/** A scroll view that never grows past [maxPx]: the hadith and the footnotes scroll when they are long. */
internal class MaxHeightScroll(ctx: Context, var maxPx: Int) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.AT_MOST))
    }
}

private fun View.holds(v: View): Boolean = generateSequence(v as View?) { it.parent as? View }.any { it === this }

/** What the reader needs to refresh a page when its count changes. */
internal class PageHandle(val root: View, val refresh: (count: Int) -> Unit)

/**
 * One azkar card: the look of the guide pages (frame, title bar, big text, count, hadith box, footnotes) in the colours of
 * the chosen theme. Built in code, like the other Quran screens.
 */
internal object AzkarPage {
    /** The card uses the app's one font; the size comes from the reader menu, see [AzkarFonts]. */
    fun bold(ctx: Context) = AzkarFonts.typeface(ctx, heavy = true)
    fun semi(ctx: Context) = AzkarFonts.typeface(ctx, heavy = false)

    /** [raw]: the text is already in the Quran font (verses of the card, the basmala), so no verse styling is applied again. Sizes follow the text size choice. */
    private fun tv(ctx: Context, s: CharSequence, sp: Float, color: Int, face: Typeface, center: Boolean = false, raw: Boolean = false) = TextView(ctx).apply {
        text = if (raw) s else AzkarNotes.style(com.pdfreader.app.quran.QuranSpans.style(ctx, s), QuranUi.color(ctx, R.attr.kAccent)); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * AzkarFonts.scale(ctx)); setTextColor(color); typeface = face; tag = TextStyle.KEEP_FONT
        textDirection = View.TEXT_DIRECTION_RTL; layoutDirection = View.LAYOUT_DIRECTION_RTL
        gravity = if (center) Gravity.CENTER else Gravity.START
    }

    fun build(
        ctx: Context, th: QTheme, c: ACard, main: String, source: String?, lowerFrac: Float,
        onLongPress: (() -> Unit)? = null,
        onTap: (() -> Unit)?
    ): PageHandle {
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Number) = (v.toFloat() * d).toInt()
        val edge = (th.ink and 0x00FFFFFF) or 0x88000000.toInt()
        val bold = bold(ctx); val semi = semi(ctx)

        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(26), dp(26), dp(26), dp(24))
        }
        c.title?.let {
            col.addView(tv(ctx, it, 16f, th.ink, bold, true).apply {
                background = rounded(th.banner, 8f, ctx, edge, 1f)
                setPadding(dp(12), dp(10), dp(12), dp(10)); setLineSpacing(0f, 1.2f)
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
        c.pre?.let {
            col.addView(tv(ctx, it, 14f, th.ink, bold, true).apply { setLineSpacing(0f, 1.35f) },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        if (c.b == 1) {
            col.addView(tv(ctx, AzkarCards.BASMALA_TEXT, 21f, th.ink, com.pdfreader.app.quran.QuranFonts.load(ctx), true, raw = true),
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }

        // The big text (a card made of parts shows each part on its own line)
        val body = FrameLayout(ctx)
        var refresh: (Int) -> Unit = {}
        val parts = c.parts
        if (parts != null) {
            val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
            val lines = parts.map { p ->
                val t = tv(ctx, "${p.text}  ${QuranIndex.toArabicDigits(p.n)} مرة", 28f, th.ink, bold)
                t.setLineSpacing(0f, 1.3f); box.addView(t, LinearLayout.LayoutParams(-1, 0, 1f).apply { gravity = Gravity.CENTER_VERTICAL }); t
            }
            body.addView(box, FrameLayout.LayoutParams(-1, -1))
            refresh = { cnt ->
                var from = 0
                parts.forEachIndexed { i, p ->
                    val done = cnt >= from + p.n; val active = cnt in from until from + p.n
                    lines[i].alpha = if (done) 0.45f else if (active || cnt == 0) 1f else 0.7f
                    from += p.n
                }
            }
        } else if (c.items != null) {
            // a long list is never squeezed into the page: each line keeps its own height and the list scrolls
            val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
            c.items.forEachIndexed { i, s ->
                box.addView(tv(ctx, "${QuranIndex.toArabicDigits(i + 1)}  $s", 20f, th.ink, bold).apply { setLineSpacing(0f, 1.3f) },
                    LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(8) })
            }
            val sv = ScrollView(ctx).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(box, ViewGroup.LayoutParams(-1, -2)) }
            body.addView(sv, FrameLayout.LayoutParams(-1, -1))
        } else {
            val isQuran = c.q != null
            val big = tv(ctx, if (isQuran) main.removePrefix("﴿").removeSuffix("﴾").trim() else main, 30f, th.ink, if (isQuran) com.pdfreader.app.quran.QuranFonts.load(ctx) else bold, raw = isQuran).apply {
                setLineSpacing(0f, if (isQuran) 1.45f else 1.35f)
            }
            val sc = AzkarFonts.scale(ctx)
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(big, (14 * sc).toInt(), ((if (isQuran) 30 else 36) * sc).toInt(), 1, TypedValue.COMPLEX_UNIT_SP)
            if (isQuran) {
                big.gravity = Gravity.CENTER
                body.addView(com.pdfreader.app.quran.AyahCard.wrap(big, th, -1), FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(2), dp(2), dp(2), dp(6)) })
            } else body.addView(big, FrameLayout.LayoutParams(-1, -1).apply { gravity = Gravity.CENTER_VERTICAL })
        }
        col.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        // a tap on the big text counts, so its verse has its own line that opens the mushaf
        val mainVerse = if (parts != null || c.items != null) null
            else if (c.q != null) main else Regex("﴿[^﴾]+﴾").find(main)?.value
        val openLink = mainVerse?.let { verse ->
            tv(ctx, com.pdfreader.app.ui.base.L.t("Open in the Quran ‹", "افتح في المصحف ‹"), 13f, th.accent, bold, true).apply {
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener { com.pdfreader.app.quran.VerseTap.open(ctx, verse) }
                col.addView(this, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            }
        }

        source?.let { col.addView(tv(ctx, it, 14f, th.inkSoft, semi), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) }) }
        c.t2?.let { col.addView(tv(ctx, it, 16f, th.ink, bold).apply { setLineSpacing(0f, 1.3f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }
        AzkarCards.countLine(c)?.let {
            col.addView(tv(ctx, it, 17f, th.accent, bold).apply { setLineSpacing(0f, 1.2f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        c.tip?.let { col.addView(tv(ctx, it, 12.5f, th.inkSoft, bold).apply { setLineSpacing(0f, 1.3f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }

        // Hadith box(es) and footnotes
        val lower = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        c.h?.forEach { s ->
            lower.addView(tv(ctx, s, 13f, th.ink, semi).apply {
                background = rounded(th.bg, 18f, ctx, edge, 1f); setPadding(dp(14), dp(10), dp(14), dp(10)); setLineSpacing(0f, 1.4f)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        c.f?.takeIf { it.isNotEmpty() }?.let {
            lower.addView(tv(ctx, it.joinToString("\n"), 10.5f, th.inkSoft, semi).apply { setLineSpacing(0f, 1.3f) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        if (lower.childCount > 0) {
            val screenH = ctx.resources.displayMetrics.heightPixels
            val scroll = MaxHeightScroll(ctx, (screenH * lowerFrac).toInt()).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(lower) }
            col.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        }

        val root = FrameLayout(ctx).apply {
            background = AzkarFrame(th.ink, d)
            addView(col, FrameLayout.LayoutParams(-1, -1))
            layoutParams = ViewGroup.LayoutParams(-1, -1)
        }
        if (onTap != null) {
            root.setOnClickListener { onTap() }
            fun spread(v: View) {
                if (v is TextView && v !== openLink) {
                    v.setOnClickListener { onTap() }
                    // hold any text of the card to copy it
                    if (onLongPress != null) v.setOnLongClickListener { onLongPress(); true }
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) spread(v.getChildAt(i))
            }
            if (onLongPress != null) root.setOnLongClickListener { onLongPress(); true }
            spread(col)
        }
        // verses quoted in the notes, the hadith and the footnotes open with a tap
        fun verses(v: View) {
            if (v is TextView && v !== openLink && !body.holds(v)) com.pdfreader.app.quran.VerseTap.attach(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) verses(v.getChildAt(i))
        }
        verses(col)
        return PageHandle(root, refresh)
    }
}
