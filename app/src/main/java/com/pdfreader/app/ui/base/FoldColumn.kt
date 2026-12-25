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
 * A finger that starts on the header moves it as well, so a tall header never blocks the way to the list.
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

    fun reset() { settle?.cancel(); foldTo(0) }

    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private var settle: android.animation.ValueAnimator? = null
    private var speed: android.view.VelocityTracker? = null
    private var downX = 0f
    private var lastY = 0f
    private var dragging = false

    // the header moves under the finger, so everything is measured on the screen (raw), not in the view
    private fun track(e: android.view.MotionEvent) {
        val r = android.view.MotionEvent.obtain(e); r.setLocation(e.rawX, e.rawY)
        speed?.addMovement(r); r.recycle()
    }

    override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                settle?.cancel()
                downX = e.rawX; lastY = e.rawY; dragging = false
                speed?.recycle(); speed = android.view.VelocityTracker.obtain(); track(e)
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                track(e)
                val dy = e.rawY - lastY
                if (!dragging && kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(e.rawX - downX)) {
                    dragging = true; lastY = e.rawY
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
        }
        return dragging
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> return true        // an empty spot of the header can be dragged too
            android.view.MotionEvent.ACTION_MOVE -> {
                if (!dragging) { if (!onInterceptTouchEvent(e)) return true } else track(e)
                foldTo(folded + (lastY - e.rawY).toInt()); lastY = e.rawY
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                val v = speed?.let { it.computeCurrentVelocity(1000); it.yVelocity } ?: 0f
                speed?.recycle(); speed = null
                if (dragging && kotlin.math.abs(v) > 600 * resources.displayMetrics.density) {
                    settle = android.animation.ValueAnimator.ofInt(folded, if (v < 0) full else 0).apply {
                        duration = 220; interpolator = android.view.animation.DecelerateInterpolator()
                        addUpdateListener { foldTo(it.animatedValue as Int) }
                        start()
                    }
                }
                dragging = false
            }
        }
        return true
    }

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
