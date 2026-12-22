package com.pdfreader.app.quran

import android.content.Context
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.TextPaint
import android.text.style.MetricAffectingSpan
import android.text.style.RelativeSizeSpan

/** Draws a run of text with the Quran font chosen in the Quran tab. */
internal class QuranTypefaceSpan(private val face: Typeface) : MetricAffectingSpan() {
    override fun updateDrawState(p: TextPaint) { p.typeface = face }
    override fun updateMeasureState(p: TextPaint) { p.typeface = face }
}

/**
 * Every verse written inside a normal text (azkar notes, hadith boxes, footnotes) sits between the ornate brackets
 * ﴿ ﴾ and holds the exact mushaf words. This gives those runs the same font and the same display fixes as the Quran tab.
 */
internal object QuranSpans {
    const val OPEN = '﴿'
    const val CLOSE = '﴾'

    fun style(ctx: Context, s: CharSequence, boost: Float = 1.14f): CharSequence {
        val str = s.toString()
        if (str.indexOf(OPEN) < 0) return s
        val fixed = QuranFonts.fix(ctx, str)
        val out = SpannableString(fixed)
        val face = QuranFonts.load(ctx)
        var i = fixed.indexOf(OPEN)
        while (i >= 0) {
            val j = fixed.indexOf(CLOSE, i)
            if (j < 0) break
            out.setSpan(QuranTypefaceSpan(face), i, j + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (boost != 1f) out.setSpan(RelativeSizeSpan(boost), i, j + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            i = fixed.indexOf(OPEN, j)
        }
        return QuranFonts.marks(ctx, out)
    }
}
