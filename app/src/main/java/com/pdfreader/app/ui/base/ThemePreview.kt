package com.pdfreader.app.ui.base

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.pdfreader.app.R

/** A small drawing of the app in one theme: header, prayer card, two tiles and the bottom bar. */
internal class ThemePreview(ctx: Context, themed: Context, private val corner: Float, private val pattern: String) : View(ctx) {
    private val d = resources.displayMetrics.density
    private fun c(attr: Int) = ThemeColors.get(themedCtx, attr)
    private val themedCtx = themed
    private val bg = c(R.attr.kBackground); private val header = c(R.attr.kPrimary); private val onHeader = c(R.attr.kOnPrimary)
    private val card = c(R.attr.kCardBg); private val surface = c(R.attr.kSurface); private val soft = c(R.attr.kSurfaceVariant)
    private val ink = c(R.attr.kTextPrimary); private val ink2 = c(R.attr.kTextSecondary)
    private val brand = c(R.attr.kBrand); private val accent = c(R.attr.kAccent); private val deep = c(R.attr.kAccentDark)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val shape = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        shape.reset(); shape.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 12 * d, 12 * d, Path.Direction.CW)
    }

    private fun Canvas.bar(l: Float, t: Float, r: Float, b: Float, color: Int, radius: Float) {
        p.color = color; box.set(l * width, t * height, r * width, b * height); drawRoundRect(box, radius * d, radius * d, p)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipPath(shape)
        if (L.isAr()) canvas.scale(-1f, 1f, width / 2f, 0f)
        canvas.drawColor(bg)
        if (pattern != Backdrop.NONE) {
            val s = 26 * d
            var y = 0f
            while (y < height) { var x = 0f; while (x < width) { canvas.save(); canvas.translate(x, y); Backdrop.draw(canvas, pattern, s, d * 0.6f, bg, deep); canvas.restore(); x += s }; y += s }
        }
        val r = 5f * corner
        canvas.bar(0f, 0f, 1f, 0.17f, header, 0f)
        canvas.bar(0.09f, 0.065f, 0.50f, 0.105f, onHeader, 2f)
        canvas.bar(0.08f, 0.22f, 0.92f, 0.46f, card, r)
        canvas.bar(0.15f, 0.28f, 0.52f, 0.315f, ink, 2f)
        canvas.bar(0.15f, 0.36f, 0.42f, 0.39f, ink2, 2f)
        p.color = accent; canvas.drawCircle(0.78f * width, 0.34f * height, 0.075f * width, p)
        canvas.bar(0.08f, 0.51f, 0.48f, 0.72f, card, r); canvas.bar(0.52f, 0.51f, 0.92f, 0.72f, soft, r)
        canvas.bar(0.14f, 0.56f, 0.24f, 0.61f, brand, 2f); canvas.bar(0.58f, 0.56f, 0.68f, 0.61f, deep, 2f)
        canvas.bar(0.14f, 0.65f, 0.38f, 0.675f, ink2, 2f); canvas.bar(0.58f, 0.65f, 0.82f, 0.675f, ink2, 2f)
        canvas.bar(0.08f, 0.80f, 0.92f, 0.93f, surface, 8f)
        for (i in 0..3) { p.color = if (i == 0) deep else (ink2 and 0x00FFFFFF) or 0x66000000; canvas.drawCircle((0.20f + i * 0.20f) * width, 0.865f * height, 0.028f * width, p) }
        canvas.restore()
    }
}
