package com.pdfreader.app.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.pdfreader.app.data.model.Highlight
import com.pdfreader.app.data.model.ReadingProgress
import com.pdfreader.app.data.model.prettyTitle
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.TextStyle
import java.io.File

/** Draws the pictures that are shared from a book, in the app's own colours. Slow work: call off the main thread. */
internal object ShareCards {

    private const val W = 1080
    private const val PAD = 80f

    private fun paint(ctx: Context, color: Int, size: Float, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; textSize = size; typeface = TextStyle.face(ctx, bold)
    }

    private fun layout(text: String, p: TextPaint, width: Int, lines: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(0f, 1.1f).setIncludePad(false).build()

    /** Draws the text centred at [y] and returns where it ends. */
    private fun Canvas.block(l: StaticLayout, y: Float): Float {
        save(); translate((W - l.width) / 2f, y); l.draw(this); restore()
        return y + l.height
    }

    private fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())

    private fun canvas(th: QTheme, height: Int): Pair<Bitmap, Canvas> {
        val bmp = Bitmap.createBitmap(W, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, W.toFloat(), height.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, height.toFloat(), mix(th.bg, th.accent, 0.10f), mix(th.bg, th.accent, 0.28f), Shader.TileMode.CLAMP)
        })
        return bmp to c
    }

    private fun Canvas.picture(b: Bitmap, box: RectF, radius: Float) {
        save()
        clipPath(Path().apply { addRoundRect(box, radius, radius, Path.Direction.CW) })
        drawBitmap(b, Rect(0, 0, b.width, b.height), box, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        restore()
    }

    // ── A highlighted passage ─────────────────────────────────────────────────

    /** The passage is cut out of the page itself, so it is right for scanned books too. */
    fun quote(ctx: Context, pdf: File, h: Highlight, bookName: String): Bitmap {
        val th = QuranThemes.current(ctx)
        val inner = (W - 2 * PAD - 96).toInt()
        val cut = cutOut(pdf, h, inner, 1500)
        val title = layout(prettyTitle(bookName), paint(ctx, th.ink, 44f, true), (W - 2 * PAD).toInt(), 2)
        val note = h.note.takeIf { it.isNotBlank() }?.let { layout(it, paint(ctx, th.ink, 38f, false), (W - 2 * PAD).toInt(), 6) }
        val page = layout(L.t("Page ${h.page + 1}", "صفحة ${h.page + 1}"), paint(ctx, th.inkSoft, 34f, false), (W - 2 * PAD).toInt(), 1)
        val mark = layout("Booky", paint(ctx, th.accent, 32f, true), (W - 2 * PAD).toInt(), 1)

        val paperH = cut.height + 96f
        val height = (PAD + paperH + (note?.let { 48f + it.height } ?: 0f) + 48f + title.height + 12f + page.height + 40f + mark.height + 60f).toInt()
        val (bmp, c) = canvas(th, height)
        val paper = RectF(PAD, PAD, W - PAD, PAD + paperH)
        c.drawRoundRect(paper, 36f, 36f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        c.save()
        c.clipPath(Path().apply { addRoundRect(paper, 36f, 36f, Path.Direction.CW) })
        c.drawRect(paper.left, paper.top, paper.right, paper.top + 16f, Paint().apply { color = h.color or 0xFF000000.toInt() })
        c.restore()
        c.drawBitmap(cut, (W - cut.width) / 2f, paper.top + 52f, null)
        cut.recycle()
        var y = paper.bottom
        note?.let { y = c.block(it, y + 48f) }
        y = c.block(title, y + 48f)
        y = c.block(page, y + 12f)
        c.block(mark, y + 40f)
        return bmp
    }

    private fun cutOut(pdf: File, h: Highlight, maxW: Int, maxH: Int): Bitmap =
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            val doc = PdfRenderer(fd)
            try {
                val page = doc.openPage(h.page.coerceIn(0, doc.pageCount - 1))
                try {
                    // a little air round the marked lines
                    val l = (minOf(h.left, h.right) - 0.01f).coerceIn(0f, 1f); val r = (maxOf(h.left, h.right) + 0.01f).coerceIn(0f, 1f)
                    val t = (minOf(h.top, h.bottom) - 0.006f).coerceIn(0f, 1f); val b = (maxOf(h.top, h.bottom) + 0.006f).coerceIn(0f, 1f)
                    val pw = (r - l) * page.width; val ph = (b - t) * page.height
                    val s = minOf(maxW / pw, maxH / ph)
                    val out = Bitmap.createBitmap((pw * s).toInt().coerceAtLeast(1), (ph * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    out.eraseColor(Color.WHITE)
                    page.render(out, null, Matrix().apply { setScale(s, s); postTranslate(-l * page.width * s, -t * page.height * s) },
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    out
                } finally { page.close() }
            } finally { doc.close() }
        }

    // ── Reading progress ──────────────────────────────────────────────────────

    fun progress(ctx: Context, bookName: String, cover: File?, p: ReadingProgress): Bitmap {
        val th = QuranThemes.current(ctx)
        val pic = cover?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        val wide = (W - 2 * PAD).toInt()
        val head = layout(if (p.isFinished) L.t("I finished this book", "أنهيت هذا الكتاب") else L.t("I'm reading", "أقرأ الآن"), paint(ctx, th.accent, 46f, true), wide, 1)
        val title = layout(prettyTitle(bookName), paint(ctx, th.ink, 58f, true), wide, 3)
        val percent = if (p.isFinished) 100 else p.percent
        val hours = p.totalReadingTimeMs / 3_600_000f
        val time = if (hours >= 1f) L.t("%.1f hours".format(java.util.Locale.ENGLISH, hours), "%.1f ساعة".format(java.util.Locale.ENGLISH, hours))
            else L.t("${(hours * 60).toInt()} min", "${(hours * 60).toInt()} د")
        val pages = if (p.isFinished) L.t("${p.totalPages} pages", L.pagesAr(p.totalPages))
            else L.t("Page ${p.currentPage + 1} of ${p.totalPages}", "صفحة ${p.currentPage + 1} من ${p.totalPages}")
        val line = layout("$pages  ·  $time", paint(ctx, th.inkSoft, 40f, false), wide, 1)
        val pct = layout(L.t("$percent%", "$percent٪"), paint(ctx, th.ink, 64f, true), wide, 1)
        val mark = layout("Booky", paint(ctx, th.accent, 34f, true), wide, 1)

        val coverH = if (pic != null) 620f else 0f
        val height = (PAD + head.height + 48f + coverH + (if (pic != null) 56f else 0f) + title.height + 44f + pct.height + 24f + 24f + 28f + line.height + 56f + mark.height + 64f).toInt()
        val (bmp, c) = canvas(th, height)
        var y = c.block(head, PAD) + 48f
        if (pic != null) {
            val w = (coverH * pic.width / pic.height).coerceAtMost(wide.toFloat())
            c.picture(pic, RectF((W - w) / 2f, y, (W + w) / 2f, y + coverH), 24f)
            pic.recycle()
            y += coverH + 56f
        }
        y = c.block(title, y) + 44f
        y = c.block(pct, y) + 24f
        val bar = RectF(PAD + 60f, y, W - PAD - 60f, y + 24f)
        c.drawRoundRect(bar, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mix(th.bg, th.ink, 0.18f) })
        val len = (bar.width() * percent / 100f).coerceAtLeast(24f)
        val fill = if (L.isAr()) RectF(bar.right - len, bar.top, bar.right, bar.bottom) else RectF(bar.left, bar.top, bar.left + len, bar.bottom)
        c.drawRoundRect(fill, 12f, 12f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.accent })
        y = c.block(line, bar.bottom + 28f)
        c.block(mark, y + 56f)
        return bmp
    }
}
