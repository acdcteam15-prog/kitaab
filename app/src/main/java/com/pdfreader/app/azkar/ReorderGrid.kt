package com.pdfreader.app.azkar

import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ScrollView

/**
 * Tiles two to a row (like [AzkarUi.grid]) that the person can rearrange: hold a tile, drag it to a new place and let go.
 * The other tiles slide out of the way, the page scrolls when the finger nears its top or bottom edge, and [onOrder] is called
 * with the tiles' tags (their ids) in the new order when the finger is lifted. A short tap still opens the tile.
 */
internal class ReorderGrid(ctx: Context, private val onOrder: (List<String>) -> Unit) : ViewGroup(ctx) {
    private val d = resources.displayMetrics.density
    private val gap = (12 * d).toInt()
    private val order = ArrayList<View>()
    private var rowH = IntArray(0)

    private var drag: View? = null
    private var grabX = 0f
    private var grabY = 0f
    private var rawX = 0f
    private var rawY = 0f
    private val at = IntArray(2)
    private val sv = IntArray(2)
    private var scrollStep = 0
    private val handler = Handler(Looper.getMainLooper())
    private val scroller = object : Runnable {
        override fun run() {
            val s = scrollParent()
            if (drag == null || scrollStep == 0 || s == null) return
            s.scrollBy(0, scrollStep)
            updateDrag()
            handler.postDelayed(this, 16)
        }
    }

    /** Puts the tiles in; each one's tag is the id reported by [onOrder]. */
    fun setTiles(tiles: List<View>) {
        removeAllViews(); order.clear()
        for (t in tiles) {
            addView(t); order.add(t)
            t.setOnLongClickListener { startDrag(it); true }
        }
    }

    private fun rtl() = layoutDirection == LAYOUT_DIRECTION_RTL
    private fun alone(i: Int) = i == order.size - 1 && order.size % 2 == 1

    /** Where slot [i] is, for a grid [w] pixels wide. */
    private fun slot(i: Int, w: Int): Rect {
        val row = i / 2; val k = i % 2
        var y = 0
        for (j in 0 until row) y += rowH.getOrElse(j) { 0 } + gap
        val cw = (w - gap) / 2
        val x = if (alone(i)) 0 else if (rtl()) w - cw * (k + 1) - gap * k else (cw + gap) * k
        return Rect(x, y, x + (if (alone(i)) w else cw), y + rowH.getOrElse(row) { 0 })
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val cw = (w - gap) / 2
        val rows = (order.size + 1) / 2
        rowH = IntArray(rows)
        for (i in order.indices) {
            val width = if (alone(i)) w else cw
            order[i].measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            rowH[i / 2] = maxOf(rowH[i / 2], order[i].measuredHeight)
        }
        // both tiles of a row are as tall as the taller one
        for (i in order.indices) {
            val width = if (alone(i)) w else cw
            order[i].measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowH[i / 2], MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w, rowH.sum() + gap * (rows - 1).coerceAtLeast(0))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in order.indices) { val s = slot(i, w); order[i].layout(s.left, s.top, s.right, s.bottom) }
    }

    // ── dragging
    private fun scrollParent(): ScrollView? {
        var p = parent
        while (p != null) { if (p is ScrollView) return p; p = p.parent }
        return null
    }

    private fun startDrag(v: View) {
        drag = v
        // the tile's own touch handling (press animation, tap) is cancelled; the grid takes over the finger
        val c = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        v.dispatchTouchEvent(c); c.recycle()
        parent?.requestDisallowInterceptTouchEvent(true)
        getLocationOnScreen(at)
        grabX = rawX - at[0] - v.left; grabY = rawY - at[1] - v.top
        v.translationZ = 12 * d
        v.animate().scaleX(1.05f).scaleY(1.05f).alpha(0.93f).setDuration(120).start()
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        rawX = ev.rawX; rawY = ev.rawY
        if (drag == null) return super.dispatchTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> { updateDrag(); autoScroll() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endDrag()
        }
        return true
    }

    /** The dragged tile follows the finger. */
    private fun place() {
        val v = drag ?: return
        getLocationOnScreen(at)
        v.translationX = rawX - at[0] - grabX - v.left
        v.translationY = rawY - at[1] - grabY - v.top
    }

    /** Follows the finger, and moves the tile into the slot nearest to it (the others slide aside). */
    private fun updateDrag() {
        val v = drag ?: return
        place()
        val cx = rawX - at[0]; val cy = rawY - at[1]
        var best = order.indexOf(v); var bestD = Float.MAX_VALUE
        for (i in order.indices) {
            val s = slot(i, width)
            val dx = cx - s.exactCenterX(); val dy = cy - s.exactCenterY()
            val dist = dx * dx + dy * dy
            if (dist < bestD) { bestD = dist; best = i }
        }
        val cur = order.indexOf(v)
        if (best != cur) move(v, cur, best)
    }

    private fun move(v: View, from: Int, to: Int) {
        val olds = HashMap<View, Pair<Int, Int>>()
        for (t in order) olds[t] = t.left to t.top
        order.removeAt(from); order.add(to, v)
        requestLayout()
        viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                viewTreeObserver.removeOnPreDrawListener(this)
                for (t in order) {
                    if (t === drag) continue
                    val o = olds[t] ?: continue
                    val dx = o.first - t.left; val dy = o.second - t.top
                    if (dx != 0 || dy != 0) {
                        t.translationX = dx.toFloat(); t.translationY = dy.toFloat()
                        t.animate().translationX(0f).translationY(0f).setDuration(180).start()
                    }
                }
                place()
                return true
            }
        })
    }

    private fun autoScroll() {
        val s = scrollParent() ?: return
        s.getLocationOnScreen(sv)
        val edge = 90 * d
        scrollStep = when {
            rawY < sv[1] + edge -> -(10 * d).toInt()
            rawY > sv[1] + s.height - edge -> (10 * d).toInt()
            else -> 0
        }
        handler.removeCallbacks(scroller)
        if (scrollStep != 0) handler.post(scroller)
    }

    private fun endDrag() {
        val v = drag ?: return
        drag = null; scrollStep = 0
        handler.removeCallbacks(scroller)
        v.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).alpha(1f).translationZ(0f).setDuration(180).start()
        parent?.requestDisallowInterceptTouchEvent(false)
        onOrder(order.map { (it.tag as? String) ?: "" }.filter { it.isNotEmpty() })
    }

    override fun onDetachedFromWindow() { handler.removeCallbacks(scroller); super.onDetachedFromWindow() }
}
