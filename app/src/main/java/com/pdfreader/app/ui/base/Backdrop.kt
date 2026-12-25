package com.pdfreader.app.ui.base

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import com.pdfreader.app.utils.ReaderPrefs
import kotlin.math.cos
import kotlin.math.sin

/** A faint pattern behind the pages (Appearance > Style). It is drawn from the theme's accent, so it fits every theme. */
object Backdrop {
    const val NONE = "none"; const val STARS = "stars"; const val LATTICE = "lattice"; const val DOTS = "dots"
    val all = listOf(NONE, STARS, LATTICE, DOTS)

    fun name(key: String): String = when (key) {
        STARS -> L.t("Stars", "نجوم"); LATTICE -> L.t("Lattice", "شبك"); DOTS -> L.t("Dots", "نقاط"); else -> L.t("Plain", "سادة")
    }

    fun on(ctx: Context): Boolean = ReaderPrefs(ctx).pattern != NONE

    /** [base] (a plain colour or the page gradient) with the chosen pattern over it. */
    fun over(ctx: Context, base: Drawable, bg: Int, accent: Int): Drawable {
        val key = ReaderPrefs(ctx).pattern
        if (key == NONE || key !in all) return base
        return LayerDrawable(arrayOf(base, tile(ctx, key, bg, accent)))
    }

    private fun tile(ctx: Context, key: String, bg: Int, accent: Int): Drawable {
        val d = ctx.resources.displayMetrics.density
        val size = (when (key) { DOTS -> 22f; STARS -> 84f; else -> 64f } * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), key, size.toFloat(), d, bg, accent)
        return BitmapDrawable(ctx.resources, bmp).apply { setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }

    /** One tile of [s] x [s] pixels; the edges meet the next tile. Also used, smaller, by the theme previews. */
    fun draw(c: Canvas, key: String, s: Float, density: Float, bg: Int, accent: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (accent and 0x00FFFFFF) or ((if (ThemeColors.isLight(bg)) 0x24 else 0x1E) shl 24)
            style = Paint.Style.STROKE; strokeWidth = 1.1f * density
        }
        when (key) {
            DOTS -> { p.style = Paint.Style.FILL; c.drawCircle(s / 2, s / 2, 1.3f * density, p) }
            STARS -> { star(c, s / 2, s / 2, s * 0.24f, p); for (x in 0..1) for (y in 0..1) star(c, x * s, y * s, s * 0.13f, p) }
            LATTICE -> {
                star(c, s / 2, s / 2, s * 0.30f, p)
                val r = s * 0.30f          // from the star's four points to the middle of each side, and across the corners
                c.drawLine(s / 2, 0f, s / 2, s / 2 - r, p); c.drawLine(s / 2, s / 2 + r, s / 2, s, p)
                c.drawLine(0f, s / 2, s / 2 - r, s / 2, p); c.drawLine(s / 2 + r, s / 2, s, s / 2, p)
                val k = r * 0.7071f
                c.drawLine(0f, 0f, s / 2 - k, s / 2 - k, p); c.drawLine(s, 0f, s / 2 + k, s / 2 - k, p)
                c.drawLine(0f, s, s / 2 - k, s / 2 + k, p); c.drawLine(s, s, s / 2 + k, s / 2 + k, p)
            }
        }
    }

    /** The eight-pointed star: two squares, one turned by 45 degrees. */
    private fun star(c: Canvas, cx: Float, cy: Float, r: Float, p: Paint) {
        for (turn in intArrayOf(0, 45)) {
            val path = Path()
            for (i in 0..3) {
                val a = Math.toRadians((turn + i * 90).toDouble())
                val x = cx + r * cos(a).toFloat(); val y = cy + r * sin(a).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            c.drawPath(path, p)
        }
    }
}
