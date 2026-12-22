package com.pdfreader.app.tafsir

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.ScrollView
import kotlin.math.abs

/**
 * A page that scrolls up and down and can also be slid to the side. The page follows the finger; let go far or fast enough and it leaves,
 * [onSlide] puts the new content in, and that comes in from the other side. Up-and-down reading and selecting text work as before,
 * because the page is taken over only by a clearly sideways movement.
 */
@SuppressLint("ViewConstructor")
internal class SwipeScrollView(ctx: Context) : ScrollView(ctx) {
    /** The finger went to the right (+1) or to the left (-1). Return false when there is nothing on that side. */
    var canSlide: (Int) -> Boolean = { false }
    var onSlide: (Int) -> Unit = {}

    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop * 1.5f
    private val fast = ViewConfiguration.get(ctx).scaledMinimumFlingVelocity * 8f
    private var x0 = 0f; private var y0 = 0f
    private var sliding = false
    private var busy = false
    private var speed: VelocityTracker? = null

    private val page: View? get() = getChildAt(0)

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; startY = scrollY; sliding = false; track(e, true) }
            MotionEvent.ACTION_MOVE -> {
                track(e, false)
                val dx = e.rawX - x0; val dy = e.rawY - y0
                if (!busy && e.pointerCount == 1 && abs(dx) > slop && abs(dx) > 2f * abs(dy)) { sliding = true; parent?.requestDisallowInterceptTouchEvent(true); return true }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endTrack()
        }
        return super.onInterceptTouchEvent(e)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!sliding) {
            // a finger that came down on an empty place: no child took it, so the sideways check is made here
            if (e.actionMasked == MotionEvent.ACTION_MOVE && !busy) {
                track(e, false)
                val dx = e.rawX - x0; val dy = e.rawY - y0
                if (scrollY == startY && abs(dx) > slop && abs(dx) > 2f * abs(dy)) sliding = true
            }
            if (!sliding) return super.onTouchEvent(e)
        }
        track(e, false)
        val dx = e.rawX - x0; val dir = if (dx > 0) 1 else -1
        val open = canSlide(dir)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> page?.let { it.translationX = if (open) dx else dx * 0.2f; it.alpha = 1f - (abs(it.translationX) / width.coerceAtLeast(1)) * 0.6f }
            MotionEvent.ACTION_UP -> {
                speed?.computeCurrentVelocity(1000)
                val v = speed?.xVelocity ?: 0f
                val go = open && (abs(dx) > width * 0.28f || (abs(v) > fast && (v > 0) == (dx > 0)))
                sliding = false; endTrack()
                if (go) leave(dir) else back()
            }
            MotionEvent.ACTION_CANCEL -> { sliding = false; endTrack(); back() }
        }
        return true
    }

    private var startY = 0

    private fun leave(dir: Int) {
        val p = page ?: return
        busy = true
        p.animate().translationX(dir * width.toFloat()).alpha(0f).setDuration(130).withEndAction {
            onSlide(dir)
            p.translationX = -dir * width * 0.35f
            p.animate().translationX(0f).alpha(1f).setDuration(220).setInterpolator(DecelerateInterpolator()).withEndAction { busy = false }.start()
        }.start()
    }

    private fun back() { page?.animate()?.translationX(0f)?.alpha(1f)?.setDuration(160)?.start() }

    private fun track(e: MotionEvent, fresh: Boolean) {
        if (fresh) endTrack()
        val t = speed ?: VelocityTracker.obtain().also { speed = it }
        t.addMovement(e)
    }

    private fun endTrack() { speed?.recycle(); speed = null }

    override fun onDetachedFromWindow() { endTrack(); super.onDetachedFromWindow() }
}
