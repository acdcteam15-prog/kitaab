package com.pdfreader.app.prayer

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * The big countdown circle of the prayer page: a soft track, an arc that fills while we wait (with a dot at its end), and in the middle
 * what we wait for, the digits and the clock time. The same view serves the next prayer and, after the adhan, the iqama.
 */
internal class PrayerRing(ctx: Context, private val ink: Int, private val soft: Int, accent: Int) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.density * resources.configuration.fontScale.coerceAtMost(1.15f)   // the circle does not grow, so the text may not grow much either
    private val stroke = 12 * d
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; color = (soft and 0x00FFFFFF) or 0x26000000 }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND; color = accent }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" }
    private val heavy: Typeface = com.pdfreader.app.ui.base.TextStyle.face(ctx, true)
    private val plain: Typeface = com.pdfreader.app.ui.base.TextStyle.face(ctx, false)
    private val oval = RectF()
    private var shown = 0f
    private var target = -1f
    private var label = ""; private var name = ""; private var digits = ""; private var foot = ""
    private var move: ValueAnimator? = null
    private var tint: ValueAnimator? = null
    private var tintTo = accent

    /** [color]: the accent, or a warm red in the last minutes before the iqama. */
    fun set(label: String, name: String, digits: String, foot: String, fraction: Float, color: Int) {
        this.label = label; this.digits = digits; this.foot = foot
        if (name != this.name || contentDescription == null) contentDescription = "$label $name، $foot"
        this.name = name
        val f = fraction.coerceIn(0f, 1f)
        if (target < 0f || kotlin.math.abs(f - target) > 0.02f) {          // first show, or a new wait: sweep there
            move?.cancel()
            move = ValueAnimator.ofFloat(shown, f).apply {
                duration = 700; interpolator = DecelerateInterpolator()
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }; start()
            }
        } else if (move?.isRunning != true) shown = f
        target = f
        if (color != tintTo) {
            tint?.cancel(); tintTo = color
            tint = ValueAnimator.ofObject(ArgbEvaluator(), arc.color, color).apply { duration = 500; addUpdateListener { arc.color = it.animatedValue as Int; invalidate() }; start() }
        }
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        val side = minOf(MeasureSpec.getSize(w), (248 * d).toInt())
        setMeasuredDimension(side, side)
    }

    override fun onDraw(c: Canvas) {
        val pad = stroke / 2 + 2 * d
        oval.set(pad, pad, width - pad, height - pad)
        c.drawOval(oval, track)
        val cx = width / 2f; val cy = height / 2f; val r = oval.width() / 2f
        // fills to the left first, like the text direction
        val sweep = -360f * shown
        if (shown > 0.002f) {
            c.drawArc(oval, -90f, sweep, false, arc)
            val a = Math.toRadians((-90f + sweep).toDouble())
            c.drawCircle(cx + r * Math.cos(a).toFloat(), cy + r * Math.sin(a).toFloat(), 3.2f * d, dot)
        }
        val room = (r - stroke) * 1.72f
        line(c, label, cx, cy - 52 * d, 13f, soft, false, room * 0.8f)
        line(c, name, cx, cy - 24 * d, 22f, arc.color, true, room * 0.9f)
        line(c, digits, cx, cy + 24 * d, 44f, ink, true, room)
        line(c, foot, cx, cy + 54 * d, 14f, soft, false, room * 0.8f)
    }

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, room: Float) {
        if (s.isEmpty()) return
        text.color = color; text.typeface = if (bold) heavy else plain
        text.textSize = size * sp
        val w = text.measureText(s)
        if (w > room) text.textSize *= room / w      // never wider than the circle
        c.drawText(s, x, y, text)
    }

    override fun onDetachedFromWindow() { move?.cancel(); tint?.cancel(); super.onDetachedFromWindow() }
}
