package com.pdfreader.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import com.pdfreader.app.quran.QuranFonts

/** What a home-screen widget cannot do with plain views: the Quran font, and covers with round corners. Both are drawn as pictures. */
internal object WidgetPictures {

    /** The size of one widget in dp as it is on the screen now (launchers give the upright size as smallest width and largest height). */
    fun size(ctx: Context, manager: AppWidgetManager, id: Int, usualW: Int, usualH: Int): Pair<Int, Int> {
        val o = manager.getAppWidgetOptions(id)
        fun v(key: String) = o.getInt(key, 0)
        val upright = ctx.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        val w = if (upright) v(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) else v(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        val h = if (upright) v(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) else v(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        // a launcher that says nothing: the size the widget was made for
        return (if (w > 0) w else usualW) to (if (h > 0) h else usualH)
    }

    /**
     * An ayah in the Quran font chosen in the app, with its number inside the ring at the end. The letters are as large as the
     * [wDp] × [hDp] room allows, over as many lines as fit; an ayah that is too long even for small letters ends with "…".
     */
    fun ayah(ctx: Context, text: String, number: Int, wDp: Int, hDp: Int, ink: Int, accent: Int, maxSp: Float = 27f): Bitmap {
        val d = ctx.resources.displayMetrics.density
        // no picture larger than a widget may carry
        val k = minOf(d, 1000f / wDp.coerceAtLeast(1), 600f / hDp.coerceAtLeast(1))
        val w = (wDp * k).toInt().coerceAtLeast(60); val h = (hDp * k).toInt().coerceAtLeast(24)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = QuranFonts.load(ctx); color = ink }

        fun sentence(words: String): CharSequence {
            val sb = SpannableStringBuilder(words)
            val at = sb.length
            sb.append('\u00A0').append(QuranFonts.endMark(ctx, number))
            sb.setSpan(ForegroundColorSpan(accent), at, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return QuranFonts.marks(ctx, sb)
        }
        fun layout(s: CharSequence, sp: Float): StaticLayout {
            paint.textSize = sp * k
            return StaticLayout.Builder.obtain(s, 0, s.length, paint, w).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(TextDirectionHeuristics.RTL).setIncludePad(false).setLineSpacing(0f, 0.92f).build()
        }

        val fixed = QuranFonts.fix(ctx, text)
        var sp = maxSp
        var l = layout(sentence(fixed), sp)
        while (l.height > h && sp > 15f) { sp -= 1f; l = layout(sentence(fixed), sp) }
        if (l.height > h) {
            var words = fixed.split(' ')
            while (l.height > h && words.size > 2) { words = words.dropLast(1); l = layout(words.joinToString(" ") + "…", sp) }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(0f, ((h - l.height) / 2f).coerceAtLeast(0f))
        l.draw(c)
        return bmp
    }

    /**
     * A text in the app's font (verses between ﴿ ﴾ in the Quran font), as large as the [wDp] x [hDp] room allows and in the middle of it.
     * A text that is too long even for small letters ends with "…".
     */
    fun text(ctx: Context, text: CharSequence, wDp: Int, hDp: Int, ink: Int, maxSp: Float, minSp: Float = 12f): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val k = minOf(d, 1000f / wDp.coerceAtLeast(1), 700f / hDp.coerceAtLeast(1))
        val w = (wDp * k).toInt().coerceAtLeast(60); val h = (hDp * k).toInt().coerceAtLeast(24)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = WidgetText.face(ctx, true); color = ink }
        val styled = com.pdfreader.app.quran.QuranSpans.style(ctx, text)
        fun layout(sp: Float, lines: Int): StaticLayout {
            paint.textSize = sp * k
            return StaticLayout.Builder.obtain(styled, 0, styled.length, paint, w).setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL).setIncludePad(false).setLineSpacing(0f, 0.95f)
                .setMaxLines(lines).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        }
        var sp = maxSp
        var l = layout(sp, 99)
        while (l.height > h && sp > minSp) { sp -= 0.5f; l = layout(sp, 99) }
        if (l.height > h) {
            var fit = 1
            while (fit < l.lineCount && l.getLineBottom(fit) <= h) fit++
            l = layout(sp, fit)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.translate(0f, ((h - l.height) / 2f).coerceAtLeast(0f))
        l.draw(c)
        return bmp
    }

    /** The cover of a book, or a quiet page with its first letter while there is no picture. The bitmap has the screen's density. */
    fun book(ctx: Context, cover: Bitmap?, title: String, wDp: Int, hDp: Int, look: WidgetLook): Bitmap {
        val d = ctx.resources.displayMetrics.density.coerceAtMost(3f)
        val w = (wDp * d).toInt().coerceAtLeast(1); val h = (hDp * d).toInt().coerceAtLeast(1)
        val r = 9 * d
        if (cover != null) return cover(cover, w, h, r).also { it.density = (d * 160).toInt() }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.soft })
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = WidgetText.face(ctx, true); textSize = h * 0.36f; color = look.accent; textAlign = Paint.Align.CENTER }
        val letter = title.firstOrNull { it.isLetter() }?.toString() ?: ""
        c.drawText(letter, w / 2f, h / 2f - (p.ascent() + p.descent()) / 2, p)
        out.density = (d * 160).toInt()
        return out
    }

    /** A cover cut to exactly [w] × [h] pixels (the top of the page is kept) with round corners. */
    fun cover(src: Bitmap, w: Int, h: Int, radius: Float): Bitmap {
        val out = Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val k = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply { setScale(k, k); postTranslate((w - src.width * k) / 2f, (h - src.height * k) * 0.2f) })
        Canvas(out).drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), radius, radius, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
        return out
    }
}
