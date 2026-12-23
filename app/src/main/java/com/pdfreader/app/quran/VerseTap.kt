package com.pdfreader.app.quran

import android.annotation.SuppressLint
import android.content.Context
import android.text.Spanned
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import kotlin.concurrent.thread

/**
 * A tap on a verse written inside a text (between ﴿ ﴾, see [QuranSpans]) opens that ayah in the mushaf.
 * A tap anywhere else, holding to copy, scrolling and swiping work as before.
 */
internal object VerseTap {
    private class Index(val text: String, val starts: IntArray)
    @Volatile private var index: Index? = null

    /** Only the letters that mushaf spelling and ordinary spelling share. */
    private fun bones(s: CharSequence): String {
        val b = StringBuilder(s.length)
        for (c in s) when (c) {
            'ة' -> b.append('ه')
            'ئ' -> {}
            in 'ب'..'غ', in 'ف'..'ه' -> b.append(c)
        }
        return b.toString()
    }

    private fun index(ctx: Context): Index = index ?: synchronized(this) {
        index ?: run {
            val sb = StringBuilder()
            val starts = IntArray(QuranIndex.TOTAL)
            QuranData.ayat(ctx).forEachIndexed { g, a -> if (g < starts.size) { starts[g] = sb.length; sb.append(bones(a)) } }
            Index(sb.toString(), starts).also { index = it }
        }
    }

    /** The ayah (0-based) where the words of [verse] begin, or null. A whole ayah is preferred to a part of a longer one. */
    fun find(ctx: Context, verse: CharSequence): Int? {
        val want = bones(verse)
        if (want.length < 3) return null
        val x = index(ctx)
        var first: Int? = null
        var at = x.text.indexOf(want)
        while (at >= 0) {
            var g = x.starts.binarySearch(at)
            if (g < 0) g = -g - 2
            val end = if (g + 1 < x.starts.size) x.starts[g + 1] else x.text.length
            if (at == x.starts[g] && at + want.length == end) return g
            if (first == null) first = g
            at = x.text.indexOf(want, at + 1)
        }
        return first
    }

    /** The verse under the finger, or null. */
    private fun verseAt(v: TextView, e: MotionEvent): CharSequence? {
        val text = v.text as? Spanned ?: return null
        val layout = v.layout ?: return null
        val x = e.x - v.totalPaddingLeft + v.scrollX
        val y = (e.y - v.totalPaddingTop + v.scrollY).toInt()
        if (y < 0 || y > layout.height) return null
        val line = layout.getLineForVertical(y)
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return null
        val at = layout.getOffsetForHorizontal(line, x)
        val span = text.getSpans(at, at, QuranTypefaceSpan::class.java).firstOrNull() ?: return null
        return text.subSequence(text.getSpanStart(span), text.getSpanEnd(span))
    }

    fun open(ctx: Context, verse: CharSequence) {
        thread {
            val g = find(ctx.applicationContext, verse) ?: return@thread
            android.os.Handler(android.os.Looper.getMainLooper()).post { QuranReaderActivity.open(ctx, g) }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attach(v: TextView) {
        val t = v.text as? Spanned ?: return
        if (t.getSpans(0, t.length, QuranTypefaceSpan::class.java).isEmpty()) return
        val slop = ViewConfiguration.get(v.context).scaledTouchSlop
        var verse: CharSequence? = null
        var downX = 0f; var downY = 0f
        var held = false
        val hold = Runnable {
            held = true
            // hand the long press to whoever copies the card
            var view: View? = v
            while (view != null && !(view.isLongClickable && view.performLongClick())) view = view.parent as? View
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    verse = verseAt(v, e)
                    downX = e.rawX; downY = e.rawY; held = false
                    if (verse != null) v.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
                    verse != null
                }
                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(e.rawX - downX) > slop || kotlin.math.abs(e.rawY - downY) > slop) { v.removeCallbacks(hold); held = true }
                    verse != null
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(hold)
                    val w = verse; verse = null
                    if (w != null && !held) open(v.context, w)
                    w != null
                }
                MotionEvent.ACTION_CANCEL -> { v.removeCallbacks(hold); val had = verse != null; verse = null; had }
                else -> false
            }
        }
    }
}
