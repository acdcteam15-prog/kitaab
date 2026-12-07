package com.pdfreader.app.azkar

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The double line frame with small corner ornaments of the azkar guides, drawn in the colours of the chosen theme
 * (so it is white on dark and ink on paper, never a fixed black page).
 */
internal class AzkarFrame(private val color: Int, private val density: Float) : Drawable() {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = this@AzkarFrame.color }
    private fun d(v: Float) = v * density

    override fun draw(c: Canvas) {
        val b = bounds
        val r = RectF(b.left + d(4f), b.top + d(4f), b.right - d(4f), b.bottom - d(4f))
        line.strokeWidth = d(1.4f); line.alpha = 200
        c.drawRect(r, line)
        val i = RectF(r.left + d(7f), r.top + d(7f), r.right - d(7f), r.bottom - d(7f))
        line.strokeWidth = d(0.8f); line.alpha = 140
        c.drawRect(i, line)
        // corners: a small square inside a square, and a curl
        for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
            val cx = if (sx < 0) r.left else r.right
            val cy = if (sy < 0) r.top else r.bottom
            val s = d(15f)
            val x0 = cx - if (sx < 0) 0f else s
            val y0 = cy - if (sy < 0) 0f else s
            line.strokeWidth = d(1.2f); line.alpha = 220
            c.drawRect(x0, y0, x0 + s, y0 + s, line)
            line.strokeWidth = d(0.8f); line.alpha = 170
            c.drawRect(x0 + d(4f), y0 + d(4f), x0 + s - d(4f), y0 + s - d(4f), line)
            val ox = cx + sx * -1 * d(0f) + (if (sx < 0) s + d(10f) else -s - d(10f))
            val oy = cy + (if (sy < 0) d(7f) else -d(7f))
            line.strokeWidth = d(1f); line.alpha = 190
            c.drawCircle(ox, oy, d(4f), line)
            c.drawCircle(ox, oy, d(1.4f), line)
        }
        // top and bottom middle: two small curls
        for (y in floatArrayOf(r.top, r.bottom)) {
            val mx = b.exactCenterX()
            line.strokeWidth = d(1f); line.alpha = 190
            c.drawCircle(mx - d(14f), y, d(3.5f), line)
            c.drawCircle(mx + d(14f), y, d(3.5f), line)
            c.drawLine(mx - d(10f), y, mx + d(10f), y, line)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
