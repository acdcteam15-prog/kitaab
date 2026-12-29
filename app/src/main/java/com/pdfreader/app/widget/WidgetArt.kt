package com.pdfreader.app.widget

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The quiet picture behind a widget. */
internal enum class WidgetScene { STAR, SKY }

/**
 * Everything the widgets draw by hand: the light and the star behind them, rings, the moon of the day and small marks.
 * Only drawing on a canvas, no launcher and no views, so all widgets share one look.
 */
internal object WidgetArt {

    fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    /**
     * Over the theme's card: light from the top corner, a large eight-fold star that runs out of the widget (or the way of the sun
     * over the horizon), and a fine edge. [u] = pixels per dp of this canvas, [radius] in pixels, [strength] 0..1.
     * [at]: for [WidgetScene.SKY], where the sun stands on its way, 0 (rising) to 1 (setting); above 1 it is night.
     */
    fun backdrop(c: Canvas, w: Float, h: Float, radius: Float, u: Float, accent: Int, ink: Int, scene: WidgetScene, at: Float, strength: Float) {
        if (strength <= 0.02f) return
        fun a(v: Int) = (v * strength).toInt()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        val clip = Path().apply { addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW) }
        c.save(); c.clipPath(clip)
        val reach = maxOf(w, h) * 0.75f
        p.shader = RadialGradient(w, 0f, reach, intArrayOf(alpha(accent, a(0x46)), alpha(accent, a(0x14)), alpha(accent, 0)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        if (scene == WidgetScene.SKY) sky(c, w, h, u, accent, at, strength) else {
            val r = min(h * 0.78f, w * 0.42f).coerceAtLeast(34 * u)
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.1f * u
            for ((i, k) in floatArrayOf(1f, 0.74f, 0.48f).withIndex()) {
                p.color = alpha(accent, a(0x26 - i * 5))
                c.drawPath(star(r * 0.12f, h - r * 0.10f, r * k), p)
            }
        }
        c.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f * u; p.color = alpha(ink, a(0x1C))
        val e = 0.5f * u
        c.drawRoundRect(RectF(e, e, w - e, h - e), radius - e, radius - e, p)
    }

    private fun sky(c: Canvas, w: Float, h: Float, u: Float, accent: Int, at: Float, strength: Float) {
        fun a(v: Int) = (v * strength).toInt()
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        val night = at > 1f
        val cx = w / 2; val base = h + h * 0.05f; val rx = w * 0.44f; val ry = h * 0.90f
        // the way over the sky, from the right (sunrise) to the left
        p.style = Paint.Style.FILL; p.color = alpha(accent, a(0x3C))
        for (i in 1 until 24) { val t = Math.PI * i / 24; c.drawCircle(cx + (rx * cos(t)).toFloat(), base - (ry * sin(t)).toFloat(), 0.9f * u, p) }
        val t = Math.PI * (if (night) 0.36 else at.toDouble().coerceIn(0.10, 0.90))
        val x = cx + (rx * cos(t)).toFloat(); val y = base - (ry * sin(t)).toFloat()
        val r = 7f * u
        p.shader = RadialGradient(x, y, r * 3.2f, intArrayOf(alpha(accent, a(0x66)), alpha(accent, 0)), null, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 3.2f, p); p.shader = null
        if (night) moon(c, x, y, r, 0.18f, alpha(accent, a(0xE0)), alpha(accent, a(0x22)))
        else { p.color = alpha(accent, a(0xC0)); c.drawCircle(x, y, r * 0.8f, p) }
    }

    /** The eight-pointed star of the mushaf margins. */
    fun star(cx: Float, cy: Float, r: Float): Path = Path().apply {
        for (i in 0 until 16) {
            val q = if (i % 2 == 0) r else r * 0.80f
            val a = Math.PI * i / 8 - Math.PI / 2
            val x = cx + (q * cos(a)).toFloat(); val y = cy + (q * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    /**
     * Rings, the first one outside. [parts]: how full each is, 0..1. A full ring is drawn a little stronger.
     * The picture is [s] x [s] pixels.
     */
    fun rings(c: Canvas, s: Float, thick: Float, gap: Float, accent: Int, back: Int, parts: FloatArray) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = thick; strokeCap = Paint.Cap.ROUND }
        for ((i, f) in parts.withIndex()) {
            val q = thick / 2 + 1 + i * (thick + gap)
            if (s / 2 - q < thick) return
            val box = RectF(q, q, s - q, s - q)
            p.color = back; c.drawArc(box, 0f, 360f, false, p)
            val k = f.coerceIn(0f, 1f)
            if (k <= 0f) continue
            p.color = if (k >= 1f) accent else alpha(accent, 0xD8 - i * 0x18)
            c.drawArc(box, -90f, 360f * k, false, p)
        }
    }

    /** The moon as it looks: [light] is the lit part 0..1, [growing] in the first half of the month (lit on the right). */
    fun moon(c: Canvas, x: Float, y: Float, r: Float, light: Float, lit: Int, dark: Int, growing: Boolean = true) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = dark; c.drawCircle(x, y, r, p)
        val w = r * abs(1 - 2 * light)
        val path = Path()
        path.addArc(RectF(x - r, y - r, x + r, y + r), if (growing) -90f else 90f, 180f)
        path.arcTo(RectF(x - w, y - r, x + w, y + r), if (growing) 90f else -90f, if (light > 0.5f) 180f else -180f)
        path.close()
        p.color = lit; c.drawPath(path, p)
    }

    /** The lit part of the moon on day [day] of a Hijri month, near enough for a small picture. */
    fun lightOf(day: Int): Float = ((1 - cos(2 * Math.PI * (day.coerceIn(1, 30) - 0.3) / 29.53)) / 2).toFloat()
}
