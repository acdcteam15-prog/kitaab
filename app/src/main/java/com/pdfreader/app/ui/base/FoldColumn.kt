package com.pdfreader.app.ui.base

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.NestedScrollingParent3
import androidx.core.view.NestedScrollingParentHelper
import androidx.core.view.ViewCompat

/**
 * A header that slides away with the finger while the list under it is scrolled up, and comes back when the list is pulled
 * down from its top. It moves one pixel for each pixel of the finger, so nothing is switched on or off and nothing jumps.
 */
class FoldHeader(context: Context, private val content: View) : FrameLayout(context) {
    var folded = 0
        private set
    var full = 0
        private set

    init { addView(content) }

    fun foldTo(px: Int) {
        val v = px.coerceIn(0, full)
        if (v == folded) return
        folded = v
        requestLayout()
    }

    fun reset() = foldTo(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        full = 0
        if (content.visibility != View.GONE) {
            measureChildWithMargins(content, widthMeasureSpec, 0, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0)
            val m = content.layoutParams as MarginLayoutParams
            full = content.measuredHeight + m.topMargin + m.bottomMargin
        }
        folded = folded.coerceIn(0, full)
        setMeasuredDimension(width, full - folded)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (content.visibility == View.GONE) return
        val m = content.layoutParams as MarginLayoutParams
        content.layout(m.leftMargin, m.topMargin - folded, m.leftMargin + content.measuredWidth, m.topMargin - folded + content.measuredHeight)
    }
}

/** The column that holds a [FoldHeader] and, further down, the list that scrolls it. */
class FoldColumn(context: Context, private val header: FoldHeader) : LinearLayout(context), NestedScrollingParent3 {
    private val helper = NestedScrollingParentHelper(this)

    init {
        orientation = VERTICAL
        addView(header, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun onStartNestedScroll(child: View, target: View, axes: Int, type: Int) = axes and ViewCompat.SCROLL_AXIS_VERTICAL != 0
    override fun onNestedScrollAccepted(child: View, target: View, axes: Int, type: Int) = helper.onNestedScrollAccepted(child, target, axes, type)
    override fun onStopNestedScroll(target: View, type: Int) = helper.onStopNestedScroll(target, type)
    override fun getNestedScrollAxes() = helper.nestedScrollAxes

    override fun onNestedPreScroll(target: View, dx: Int, dy: Int, consumed: IntArray, type: Int) {
        // finger going up: the header leaves first, but only when there is more list to see
        if (dy > 0 && header.folded < header.full && (header.folded > 0 || target.canScrollVertically(1))) {
            val take = minOf(dy, header.full - header.folded)
            header.foldTo(header.folded + take)
            consumed[1] = take
        }
    }

    override fun onNestedScroll(target: View, dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int, type: Int, consumed: IntArray) {
        // finger going down with the list already at its top: the header comes back
        if (dyUnconsumed < 0 && header.folded > 0) {
            val take = maxOf(dyUnconsumed, -header.folded)
            header.foldTo(header.folded + take)
            consumed[1] += take
        }
    }

    override fun onNestedScroll(target: View, dxConsumed: Int, dyConsumed: Int, dxUnconsumed: Int, dyUnconsumed: Int, type: Int) =
        onNestedScroll(target, dxConsumed, dyConsumed, dxUnconsumed, dyUnconsumed, type, IntArray(2))
}
