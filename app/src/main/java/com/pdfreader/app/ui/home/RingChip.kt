package com.pdfreader.app.ui.home

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView

/** The round background of an icon on Home, with a ring that fills as today's part is done. */
class RingChip private constructor(private val fillColor: Int, private val trackColor: Int, private val ringColor: Int, private val d: Float) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val oval = RectF()
    private var shown = 0f
    private var target = 0f
    private var move: ValueAnimator? = null

    private fun to(f: Float) {
        if (f == target) return
        target = f
        move?.cancel()
        move = ValueAnimator.ofFloat(shown, f).apply {
            duration = 700; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidateSelf() }
            start()
        }
    }

    override fun draw(c: Canvas) {
        val w = 3 * d
        val b = bounds
        paint.style = Paint.Style.FILL; paint.color = fillColor
        c.drawCircle(b.exactCenterX(), b.exactCenterY(), b.width() / 2f - w - 1.5f * d, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = w
        oval.set(b); oval.inset(w / 2, w / 2)
        paint.color = trackColor; c.drawOval(oval, paint)
        if (shown > 0.005f) { paint.color = ringColor; c.drawArc(oval, -90f, 360f * shown, false, paint) }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        /** Puts the ring behind [v] (once) and moves it to [fraction]. */
        fun set(v: ImageView, fraction: Float, fill: Int, track: Int, ring: Int) {
            val chip = v.background as? RingChip ?: RingChip(fill, track, ring, v.resources.displayMetrics.density).also { v.background = it }
            chip.to(fraction.coerceIn(0f, 1f))
        }
    }
}
