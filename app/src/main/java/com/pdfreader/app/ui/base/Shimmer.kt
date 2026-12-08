package com.pdfreader.app.ui.base

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator

/** A soft light band that sweeps across a placeholder block while content loads. */
class ShimmerDrawable(private val base: Int, private val radius: Float) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var phase = 0f
    private val light = (0x55FFFFFF).toInt()
    private val clear = 0x00FFFFFF
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1300; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidateSelf() }
    }

    fun start() { if (!anim.isStarted) anim.start() }
    fun stop() { anim.cancel() }

    override fun draw(c: Canvas) {
        rect.set(bounds)
        paint.shader = null
        paint.color = base
        c.drawRoundRect(rect, radius, radius, paint)
        val w = rect.width()
        if (w <= 0f) return
        val x = rect.left - w * 0.6f + phase * w * 2.2f
        paint.shader = LinearGradient(x, 0f, x + w * 0.6f, 0f, intArrayOf(clear, light, clear), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, radius, radius, paint)
        paint.shader = null
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

object Shimmer {
    /** Every plain View inside [root] becomes a shimmering block. */
    fun start(root: ViewGroup, base: Int) {
        val r = 14 * root.resources.displayMetrics.density
        fun walk(v: View) {
            if (v is ViewGroup) { for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
            else { val d = ShimmerDrawable(base, r); v.background = d; d.start() }
        }
        walk(root)
    }

    fun stop(root: ViewGroup) {
        fun walk(v: View) {
            if (v is ViewGroup) { for (i in 0 until v.childCount) walk(v.getChildAt(i)) }
            else (v.background as? ShimmerDrawable)?.stop()
        }
        walk(root)
    }
}
