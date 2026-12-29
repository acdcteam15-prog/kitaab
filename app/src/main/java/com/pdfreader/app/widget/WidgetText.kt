package com.pdfreader.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L

/**
 * The texts of the home-screen widgets. A launcher cannot load the app's font, so every text is drawn here in Cairo as a white
 * picture and coloured with [ink]. Numbers in widgets are always written 0-9. (Only the live countdowns stay real views:
 * Android has to tick them itself.)
 */
internal object WidgetText {

    /** How much larger or smaller than usual the texts of the widget being drawn are (see WidgetBox). Set only while WidgetKit.lock is held. */
    @Volatile var zoom = 1f

    private class Style(val sp: Float, val bold: Boolean)

    private val styles: Map<Int, Style> by lazy {
        val m = HashMap<Int, Style>()
        fun put(sp: Float, bold: Boolean, vararg ids: Int) { for (i in ids) m[i] = Style(sp, bold) }
        // Rawatib, both widgets
        put(12.5f, true, R.id.wsuTitle); put(11f, false, R.id.wsuCount); put(12f, true, R.id.wsuStreak)
        put(10.5f, false, R.id.wsu1, R.id.wsu2, R.id.wsu3, R.id.wsu4, R.id.wsu5)
        put(14f, true, R.id.wsu1m, R.id.wsu2m, R.id.wsu3m, R.id.wsu4m, R.id.wsu5m)
        put(17f, true, R.id.wsuReward); put(11f, false, R.id.wsuSource); put(12f, true, R.id.wsuEdit)
        put(11f, false, R.id.wsm1, R.id.wsm2, R.id.wsm3, R.id.wsm4, R.id.wsm5)
        put(16f, true, R.id.wsm1m, R.id.wsm2m, R.id.wsm3m, R.id.wsm4m, R.id.wsm5m)
        put(18f, true, R.id.wsmReward); put(12f, false, R.id.wsmStreak); put(12f, true, R.id.wsmEdit)
        // prayer widgets
        put(17f, true, R.id.wpName); put(12.5f, false, R.id.wp1, R.id.wp2, R.id.wp3, R.id.wp4, R.id.wp5)
        put(16f, true, R.id.wp1t, R.id.wp2t, R.id.wp3t, R.id.wp4t, R.id.wp5t)
        put(13f, true, R.id.wnTag); put(24f, true, R.id.wnName); put(16f, false, R.id.wnTime)
        put(14f, true, R.id.wlHead)
        put(17f, false, R.id.wl0Name, R.id.wl1Name, R.id.wl2Name, R.id.wl3Name, R.id.wl4Name)
        put(17f, false, R.id.wl0Time, R.id.wl1Time, R.id.wl2Time, R.id.wl3Time, R.id.wl4Time)
        // streak, azkar, ayah, shelf, reading, khatma
        put(40f, true, R.id.wsStreak); put(11.5f, false, R.id.wsLabel); put(12.5f, false, R.id.wsToday)
        put(13f, true, R.id.waTitle); put(22f, true, R.id.waPercent); put(11.5f, false, R.id.waDetail)
        put(14f, true, R.id.wyLabel); put(13f, false, R.id.wyRef)
        put(12f, false, R.id.wt1, R.id.wt2, R.id.wt3, R.id.wt4, R.id.wt5)
        put(13f, true, R.id.wLabel); put(17f, true, R.id.wTitle); put(14f, false, R.id.wPage); put(14f, true, R.id.wToday)
        put(15f, true, R.id.wqTitle); put(13f, true, R.id.wqLabel)
        // Friday
        put(16f, true, R.id.wfTitle); put(12f, false, R.id.wfWhen); put(13f, false, R.id.wfPages)
        put(12f, false, R.id.wfLine); put(13f, true, R.id.wfDone)
        put(14f, false, R.id.wbEmpty)
        // tasbih, Hijri date, text of the day, player
        put(15f, true, R.id.wtName); put(44f, true, R.id.wtCount); put(11.5f, false, R.id.wtTotal); put(12f, true, R.id.wtReset)
        put(12.5f, false, R.id.whGreg); put(62f, true, R.id.whDay); put(16f, true, R.id.whMonth); put(12f, true, R.id.whNext); put(12f, false, R.id.whFast)
        put(13f, true, R.id.wdLabel); put(12f, true, R.id.wdMode); put(12f, true, R.id.wdMore); put(12f, false, R.id.wdRef)
        put(15f, true, R.id.wmTitle); put(12f, false, R.id.wmSub)
        // surah shortcut, Quran bar, favourite ayahs
        put(20f, true, R.id.wuName); put(12f, false, R.id.wuSub)
        put(12f, true, R.id.wkt1, R.id.wkt2, R.id.wkt3, R.id.wkt4)
        put(14f, true, R.id.wvTitle); put(12.5f, true, R.id.wvn1, R.id.wvn2, R.id.wvn3, R.id.wvn4, R.id.wvn5); put(13.5f, false, R.id.wvEmpty)
        m
    }

    fun latin(s: CharSequence): String = buildString {
        for (c in s) append(when (c) { in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰'); '٪' -> '%'; else -> c })
    }

    fun face(ctx: Context, bold: Boolean): Typeface {
        val base = runCatching { ResourcesCompat.getFont(ctx, R.font.booky_ui) }.getOrNull() ?: Typeface.DEFAULT
        return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    /** Puts [text] into the image view [id]. [maxWidthDp] and [lines] cut a long text with "…". [size]: times the usual size. */
    fun set(ctx: Context, v: RemoteViews, id: Int, text: CharSequence, maxWidthDp: Int = 480, lines: Int = 1, size: Float = zoom) {
        val s = latin(text)
        v.setContentDescription(id, s)
        val style = styles[id] ?: Style(13f, false)
        val dm = ctx.resources.displayMetrics
        val scale = ctx.resources.configuration.fontScale.coerceIn(0.85f, 1.2f)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = face(ctx, style.bold); textSize = style.sp * dm.density * scale * size; color = -1
        }
        val max = (maxWidthDp * dm.density).toInt().coerceIn(1, 1400)
        val width = (kotlin.math.ceil(Layout.getDesiredWidth(s, paint)).toInt() + 2).coerceIn(1, max)
        val layout = StaticLayout.Builder.obtain(s, 0, s.length, paint, width)
            .setAlignment(if (lines > 1) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(if (L.isAr()) TextDirectionHeuristics.FIRSTSTRONG_RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setIncludePad(false).setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setEllipsizedWidth(width).build()
        val bmp = Bitmap.createBitmap(width, layout.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bmp.density = dm.densityDpi
        layout.draw(Canvas(bmp))
        v.setImageViewBitmap(id, bmp)
    }

    /** The height in dp of one line of [id], to work out the room that is left for a picture. */
    fun height(ctx: Context, id: Int, size: Float = zoom): Int {
        val style = styles[id] ?: return 0
        val fm = Paint().apply { typeface = face(ctx, style.bold); textSize = 100f }.fontMetrics
        return kotlin.math.ceil((fm.descent - fm.ascent) / 100f * style.sp * size * ctx.resources.configuration.fontScale.coerceIn(0.85f, 1.2f)).toInt()
    }

    /** A large number without the empty room above and below the digits, so it can be as big as its place. */
    fun number(ctx: Context, v: RemoteViews, id: Int, text: String) {
        val s = latin(text)
        val style = styles[id] ?: Style(40f, true)
        val dm = ctx.resources.displayMetrics
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = face(ctx, style.bold); textSize = style.sp * dm.density * zoom; color = -1 }
        val b = android.graphics.Rect()
        paint.getTextBounds(s, 0, s.length, b)
        val pad = (2 * dm.density).toInt()
        val bmp = Bitmap.createBitmap((b.width() + 2 * pad).coerceAtLeast(1), (b.height() + 2 * pad).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bmp.density = dm.densityDpi
        Canvas(bmp).drawText(s, pad - b.left.toFloat(), pad - b.top.toFloat(), paint)
        v.setContentDescription(id, s)
        v.setImageViewBitmap(id, bmp)
    }

    /** The colour of a text drawn by [set]. */
    fun ink(v: RemoteViews, id: Int, color: Int) = v.setInt(id, "setColorFilter", color)
}
