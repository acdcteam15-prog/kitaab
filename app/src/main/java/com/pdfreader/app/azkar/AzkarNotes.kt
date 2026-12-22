package com.pdfreader.app.azkar

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.MetricAffectingSpan

/**
 * Footnote marks of the azkar, duaa and ruqya cards. The typed texts keep the book's "(1)", "(2)"; on the card they are drawn as small
 * raised stars instead: one star for the first note, two for the second, and so on, both in the text and before the note itself.
 * The numbers of the sources ("رقم (2723)", "رقم (27)") are never touched: only a single digit that does not follow "رقم" is a mark.
 */
internal object AzkarNotes {
    private val MARK = Regex("(?<!رقم )\\(([1-9])\\)")

    fun stars(n: Int) = "*".repeat(n)

    /** [s] with its marks as small raised stars in [color]; every other span of [s] (the Quran font of the verses) stays. */
    fun style(s: CharSequence, color: Int): CharSequence {
        val found = MARK.findAll(s).toList()
        if (found.isEmpty()) return s
        val out = SpannableStringBuilder(s)
        for (m in found.asReversed()) {
            val star = stars(m.groupValues[1].toInt())
            out.replace(m.range.first, m.range.last + 1, star)
            val end = m.range.first + star.length
            out.setSpan(RaisedSpan(), m.range.first, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.setSpan(ForegroundColorSpan(color), m.range.first, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }

    /** Plain text with stars, for copying a card together with its notes. */
    fun plain(s: String): String = MARK.replace(s) { stars(it.groupValues[1].toInt()) }

    /** Plain text without any mark, for places that do not show the notes (copy the dua alone, share text, search, reminders). */
    fun strip(s: String): String = MARK.replace(s, "")

    /** Smaller and lifted a little; the lift stays inside the line, so the line spacing does not change. */
    private class RaisedSpan : MetricAffectingSpan() {
        private fun apply(p: TextPaint) { p.baselineShift += (p.ascent() * 0.22f).toInt(); p.textSize = p.textSize * 0.62f }
        override fun updateDrawState(p: TextPaint) = apply(p)
        override fun updateMeasureState(p: TextPaint) = apply(p)
    }
}
