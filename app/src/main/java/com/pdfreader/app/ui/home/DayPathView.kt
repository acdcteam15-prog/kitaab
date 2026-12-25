package com.pdfreader.app.ui.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.TextStyle
import com.pdfreader.app.ui.base.ThemeColors

/**
 * The day on the prayer card of Home: the five prayers on the path of the sun, with their times under them. The sun (after Maghrib
 * the moon) stands where the day is now, the path behind it is filled, and the next prayer is marked. In Arabic it runs right to left.
 */
class DayPathView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private val d = resources.displayMetrics.density
    private val sp = d * resources.configuration.fontScale.coerceIn(0.9f, 1.2f)
    private val ink = ThemeColors.get(ctx, R.attr.kOnPrimary)
    private val soft = ThemeColors.get(ctx, R.attr.kOnPrimarySoft)
    private val faint = ThemeColors.get(ctx, R.attr.kOnPrimaryFaint)
    private val accent = ThemeColors.get(ctx, R.attr.kAccent)

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val heavy = TextStyle.face(ctx, true)
    private val plain = TextStyle.face(ctx, false)
    private val path = Path()
    private val disc = Path()
    private val bite = Path()

    private var names: List<String> = emptyList()
    private var clocks: List<String> = emptyList()
    private var marked = -1
    private var at = -0.4f
    private var night = true

    /**
     * [times]: the moments of the five prayers. [marked]: the next prayer, or the one whose iqama is awaited (-1 = none).
     * [night]: draw the moon instead of the sun.
     */
    fun set(names: List<String>, clocks: List<String>, times: LongArray, marked: Int, night: Boolean, now: Long) {
        this.names = names; this.clocks = clocks; this.marked = marked; this.night = night
        at = place(times, now)
        contentDescription = names.indices.joinToString("، ") { "${names[it]} ${clocks[it]}" }
        invalidate()
    }

    /** Where [now] is on the path: 0 at Fajr … 4 at Isha, and between two prayers the share of the time that has passed. */
    private fun place(t: LongArray, now: Long): Float {
        if (t.isEmpty() || now < t[0]) return -0.4f
        for (i in 0 until t.size - 1) if (now < t[i + 1]) return i + (now - t[i]).toFloat() / (t[i + 1] - t[i]).coerceAtLeast(1L)
        return t.size - 1 + 0.4f
    }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(MeasureSpec.getSize(w), (HILL * d + 46 * sp).toInt())

    private fun x(p: Float): Float {
        val cell = width / 5f
        val v = cell / 2 + p * cell
        return if (L.isAr()) width - v else v
    }

    private fun y(p: Float): Float {
        val k = (p - 2f) / 2.5f
        return 12 * d + (HILL - 18) * d * k * k
    }

    private fun trace(to: Float) {
        path.reset(); path.moveTo(x(-0.5f), y(-0.5f))
        var p = -0.5f
        while (p < to) { p = minOf(p + 0.1f, to); path.lineTo(x(p), y(p)) }
    }

    override fun onDraw(c: Canvas) {
        if (names.size < 5 || width == 0) return
        line.color = faint; trace(4.5f); c.drawPath(path, line)
        line.color = accent; trace(at); c.drawPath(path, line)
        for (i in 0..4) {
            fill.color = if (i <= at) accent else soft
            c.drawCircle(x(i.toFloat()), y(i.toFloat()), (if (i == marked) 4.5f else 3.2f) * d, fill)
        }
        // the sun or the moon, with a soft glow
        val sx = x(at); val sy = y(at)
        fill.color = (accent and 0x00FFFFFF) or 0x33000000; c.drawCircle(sx, sy, 12 * d, fill)
        fill.color = accent
        disc.reset(); disc.addCircle(sx, sy, 7 * d, Path.Direction.CW)
        if (night) { bite.reset(); bite.addCircle(sx - 3.6f * d, sy - 2.4f * d, 6 * d, Path.Direction.CW); disc.op(bite, Path.Op.DIFFERENCE) }
        c.drawPath(disc, fill)

        val cell = width / 5f
        val top = HILL * d
        for (i in 0..4) {
            val on = i == marked
            val cx = x(i.toFloat())
            if (on) { fill.color = faint; c.drawRoundRect(cx - cell / 2 + 2 * d, top, cx + cell / 2 - 2 * d, top + 44 * sp, 13 * d, 13 * d, fill) }
            word(c, names[i], cx, top + 17 * sp, 12f, if (on) ink else soft, on, cell - 8 * d)
            word(c, clocks[i], cx, top + 36 * sp, 14f, ink, true, cell - 8 * d)
        }
    }

    private fun word(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean, room: Float) {
        text.color = color; text.typeface = if (bold) heavy else plain; text.textSize = size * sp
        val w = text.measureText(s)
        if (w > room) text.textSize *= room / w
        c.drawText(s, x, y, text)
    }

    private companion object { const val HILL = 50f }
}
