package com.pdfreader.app.prayer

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** What the dial shows at one moment. All angles are degrees from true north, clockwise. */
internal class QiblaScene(
    val qibla: Float, val sun: Sky.Place, val moon: Sky.Place, val moonLight: Float,
    val directions: List<String>
) {
    var heading = 0f
    /** 0 = away from the Qibla, 1 = facing it (moves softly between the two). */
    var lock = 0f
    /** Goes from 0 to 1 once, when the Qibla is found: the ring of light. */
    var wave = 0f
    var value = ""
    var word = ""
}

internal class QiblaColors(val ink: Int, val soft: Int, val accent: Int, val onAccent: Int, val surface: Int, val dark: Boolean)

/**
 * The Qibla compass of Booky: a mihrab stands still at the top (the way the phone points) and the Kaaba travels around the ring.
 * In the middle an eight-fold star lies in pieces; the pieces turn and come together as the Kaaba nears the mihrab, and the star is
 * whole only when the phone faces the Qibla. The sun and the moon stand on the ring where they really are.
 * Only drawing, no Android views: [PrayerQiblaActivity] moves it.
 */
internal class QiblaDial(private val col: QiblaColors, private val d: Float, bold: Typeface) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = bold }
    private val petal = Path()
    private val arch = Path()
    private val shape = Path()
    private val box = RectF()
    private var cx = 0f; private var cy = 0f; private var r = 0f
    private var disc: Shader? = null
    private var glow: Shader? = null

    fun size(w: Int, h: Int) {
        cx = w / 2f
        r = (min(w.toFloat(), h - 30 * d) / 2f - 10 * d).coerceAtLeast(40f)
        cy = h / 2f + 13 * d                        // the arch stands a little above the ring
        disc = RadialGradient(cx, cy, r, intArrayOf(mix(col.surface, col.accent, 0.02f), mix(col.surface, col.accent, 0.06f), mix(col.surface, col.accent, if (col.dark) 0.20f else 0.15f)),
            floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        glow = RadialGradient(cx, cy, r * 0.62f, intArrayOf(alpha(col.accent, 0x66), alpha(col.accent, 0x22), alpha(col.accent, 0)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        // one piece of the star, pointing up from the middle: eight of them close without a gap
        val inner = r * 0.27f; val side = r * 0.375f; val tip = r * 0.52f
        val s = Math.toRadians(22.5)
        petal.reset()
        petal.moveTo(0f, -inner); petal.lineTo((side * sin(s)).toFloat(), -(side * cos(s)).toFloat())
        petal.lineTo(0f, -tip); petal.lineTo(-(side * sin(s)).toFloat(), -(side * cos(s)).toFloat()); petal.close()
        // the mihrab: a pointed arch around the place where the Kaaba has to stand
        val w2 = 27 * d; val foot = cy - r + 47 * d; val shoulder = cy - r + 13 * d; val top = cy - r - 23 * d
        arch.reset()
        arch.moveTo(cx - w2, foot); arch.lineTo(cx - w2, shoulder)
        arch.cubicTo(cx - w2, shoulder - 17 * d, cx - 9 * d, top + 11 * d, cx, top)
        arch.cubicTo(cx + 9 * d, top + 11 * d, cx + w2, shoulder - 17 * d, cx + w2, shoulder)
        arch.lineTo(cx + w2, foot)
    }

    fun draw(c: Canvas, s: QiblaScene) {
        val off = turn(s.qibla - s.heading)         // how far the Kaaba is from the mihrab, -180..180
        disc(c); ticks(c, s)
        sky(c, s)
        road(c, off, s.lock)
        star(c, off, s)
        mihrab(c, s.lock)
        kaaba(c, off, s.lock)
        if (s.wave > 0f && s.wave < 1f) {
            stroke(alpha(col.accent, ((1 - s.wave) * 150).toInt()), 3 * d)
            c.drawCircle(cx, cy, r * (0.52f + 0.48f * s.wave), p)
        }
    }

    private fun disc(c: Canvas) {
        p.style = Paint.Style.FILL; p.color = -1; p.shader = disc
        c.drawCircle(cx, cy, r, p)
        p.shader = null
        stroke(alpha(col.accent, 0x55), 1.4f * d); c.drawCircle(cx, cy, r, p)
        stroke(alpha(col.ink, 0x16), 1f * d); c.drawCircle(cx, cy, track(), p)
    }

    private fun ticks(c: Canvas, s: QiblaScene) {
        for (i in 0 until 72) {
            val a = Math.toRadians(i * 5.0 - s.heading)
            val main = i % 18 == 0; val mid = i % 6 == 0
            if (main) continue                      // the letters stand there
            stroke(alpha(col.ink, if (mid) 0x88 else 0x38), (if (mid) 1.8f else 1.1f) * d)
            val r1 = r - 5 * d; val r2 = r1 - (if (mid) 8 else 5) * d
            c.drawLine(x(a, r1), y(a, r1), x(a, r2), y(a, r2), p)
        }
        text.textSize = 14 * d
        for ((i, name) in s.directions.withIndex()) {
            val a = Math.toRadians(i * 90.0 - s.heading)
            text.color = if (i == 0) col.accent else alpha(col.ink, 0xB0)
            c.drawText(name, x(a, r - 11 * d), y(a, r - 11 * d) - (text.ascent() + text.descent()) / 2, text)
        }
    }

    /** The sun and the moon on the ring, only while they are above the horizon. */
    private fun sky(c: Canvas, s: QiblaScene) {
        if (s.moon.up) {
            val a = Math.toRadians(s.moon.azimuth - s.heading); val mx = x(a, track()); val my = y(a, track()); val q = 8.5f * d
            p.style = Paint.Style.FILL; p.color = mix(col.surface, col.ink, 0.20f); c.drawCircle(mx, my, q, p)
            moon(c, mx, my, q, s.moonLight, if (col.dark) 0xFFF3EFDF.toInt() else 0xFF8C93A8.toInt())
            stroke(alpha(col.ink, 0x55), 1f * d); c.drawCircle(mx, my, q, p)
        }
        if (s.sun.up) {
            val a = Math.toRadians(s.sun.azimuth - s.heading); val sx = x(a, track()); val sy = y(a, track())
            p.style = Paint.Style.FILL; p.color = SUN; c.drawCircle(sx, sy, 6.5f * d, p)
            stroke(SUN, 1.8f * d)
            for (i in 0 until 8) {
                val b = Math.PI * i / 4
                c.drawLine(sx + (9 * d * cos(b)).toFloat(), sy + (9 * d * sin(b)).toFloat(), sx + (11.5f * d * cos(b)).toFloat(), sy + (11.5f * d * sin(b)).toFloat(), p)
            }
        }
    }

    /** The lit side of the moon as a filled shape: half a circle and half an ellipse. */
    private fun moon(c: Canvas, mx: Float, my: Float, q: Float, light: Float, color: Int) {
        p.style = Paint.Style.FILL; p.color = color
        val w = q * abs(1 - 2 * light)
        shape.reset()
        box.set(mx - q, my - q, mx + q, my + q); shape.addArc(box, -90f, 180f)
        box.set(mx - w, my - q, mx + w, my + q); shape.arcTo(box, 90f, if (light > 0.5f) 180f else -180f)
        shape.close()
        c.drawPath(shape, p)
    }

    /** The way that is left: dots along the ring from the Kaaba to the mihrab, on the shorter side. */
    private fun road(c: Canvas, off: Float, lock: Float) {
        val span = abs(off) - 14f
        if (span <= 0f) return
        val n = (span / 6f).toInt().coerceAtLeast(1)
        p.style = Paint.Style.FILL
        for (i in 0..n) {
            val k = i.toFloat() / n
            val a = Math.toRadians(((7f + span * k) * if (off < 0) -1 else 1).toDouble())
            p.color = alpha(col.accent, ((0.25f + 0.65f * k) * 255 * (1 - lock)).toInt())
            c.drawCircle(x(a, track()), y(a, track()), (1.3f + 1.3f * k) * d, p)
        }
    }

    private fun star(c: Canvas, off: Float, s: QiblaScene) {
        val apart = if (s.lock > 0.98f) 0f else (0.10f + 0.90f * (abs(off) / 180f)) * (1 - s.lock)
        if (s.lock > 0f) {
            p.style = Paint.Style.FILL; p.color = alpha(-1, (s.lock * 255).toInt()); p.shader = glow
            c.drawCircle(cx, cy, r * 0.62f, p); p.shader = null
        }
        for (i in 0 until 8) {
            c.save()
            c.translate(cx, cy); c.rotate(i * 45f + off * 0.5f * (1 - s.lock))
            c.translate(0f, -r * 0.10f * apart)
            c.rotate((if (i % 2 == 0) 70f else -70f) * apart, 0f, -r * 0.39f)
            p.style = Paint.Style.FILL
            p.color = mix(alpha(col.accent, if (i % 2 == 0) 0x38 else 0x20), alpha(col.accent, if (i % 2 == 0) 0xFF else 0xD0), s.lock)
            c.drawPath(petal, p)
            stroke(mix(alpha(col.accent, 0xAA), col.surface, s.lock), 1.3f * d)
            c.drawPath(petal, p)
            c.restore()
        }
        text.color = mix(col.ink, col.accent, s.lock)
        text.textSize = r * 0.20f; fit(s.value, r * 0.42f)
        c.drawText(s.value, cx, cy + r * (if (s.word.isEmpty()) 0.06f else 0.01f), text)
        if (s.word.isNotEmpty()) {
            text.color = alpha(col.ink, 0xBB); text.textSize = r * 0.082f; fit(s.word, r * 0.40f)
            c.drawText(s.word, cx, cy + r * 0.125f, text)
        }
    }

    private fun fit(t: String, room: Float) { val w = text.measureText(t); if (w > room) text.textSize *= room / w }

    private fun mihrab(c: Canvas, lock: Float) {
        p.style = Paint.Style.FILL; p.color = mix(mix(col.surface, col.accent, 0.10f), mix(col.surface, col.accent, 0.34f), lock)
        c.drawPath(arch, p)
        stroke(mix(alpha(col.ink, 0xAA), col.accent, lock), (2f + lock) * d); c.drawPath(arch, p)
        c.drawLine(cx - 31 * d, cy - r + 47 * d, cx + 31 * d, cy - r + 47 * d, p)
        p.style = Paint.Style.FILL; c.drawCircle(cx, cy - r - 26 * d, 2.4f * d, p)
    }

    private fun kaaba(c: Canvas, off: Float, lock: Float) {
        val a = Math.toRadians(off.toDouble()); val kx = x(a, track()); val ky = y(a, track())
        val h = (12f + 1.5f * lock) * d
        c.save(); c.rotate(off, kx, ky)
        p.style = Paint.Style.FILL
        p.color = alpha(col.accent, 0x40); c.drawCircle(kx, ky, h * 1.55f, p)
        box.set(kx - h, ky - h, kx + h, ky + h)
        p.color = 0xFF1C1B1F.toInt(); c.drawRoundRect(box, 2.5f * d, 2.5f * d, p)
        p.color = GOLD; c.drawRect(kx - h, ky - h * 0.48f, kx + h, ky - h * 0.16f, p)
        c.drawRect(kx + h * 0.18f, ky + h * 0.22f, kx + h * 0.62f, ky + h, p)
        stroke(if (col.dark) alpha(GOLD, 0xCC) else alpha(-1, 0xCC), 1.2f * d); c.drawRoundRect(box, 2.5f * d, 2.5f * d, p)
        c.restore()
    }

    private fun track() = r - 34 * d
    private fun x(a: Double, q: Float) = cx + (q * sin(a)).toFloat()
    private fun y(a: Double, q: Float) = cy - (q * cos(a)).toFloat()
    private fun stroke(color: Int, w: Float) { p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = w }

    companion object {
        private const val SUN = 0xFFF2A51E.toInt()
        private const val GOLD = 0xFFE3B64C.toInt()

        /** An angle as -180..180: to the left is negative, to the right positive. */
        fun turn(a: Float): Float { var x = a % 360f; if (x > 180f) x -= 360f; if (x < -180f) x += 360f; return x }

        fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

        fun mix(a: Int, b: Int, t: Float): Int {
            val k = t.coerceIn(0f, 1f)
            fun ch(s: Int): Int { val x = (a ushr s) and 0xFF; val y = (b ushr s) and 0xFF; return (x + (y - x) * k + 0.5f).toInt().coerceIn(0, 255) shl s }
            return ch(24) or ch(16) or ch(8) or ch(0)
        }
    }
}
