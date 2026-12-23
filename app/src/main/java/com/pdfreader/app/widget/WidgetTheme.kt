package com.pdfreader.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.ContextThemeWrapper
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.Gradients
import com.pdfreader.app.ui.base.ThemeColors
import com.pdfreader.app.ui.base.Themes
import com.pdfreader.app.utils.PreferenceManager

/** The colours a widget uses right now: the app's chosen colour theme (light or dark) and its gradient. */
internal class WidgetLook(
    val primary: Int, val secondary: Int, val accent: Int, val divider: Int, val soft: Int,
    private val background: (Float) -> Drawable
) {
    fun drawable(radiusPx: Float): Drawable = background(radiusPx)
}

/**
 * Makes every widget look like the app: the card gradient of the chosen theme as the background, and text colours
 * taken from the same theme so they are dark on a light theme and light on a dark one (checked for contrast).
 */
internal object WidgetTheme {

    /** A context carrying the app's colour theme and its light / dark choice (Settings > Appearance), not only the phone's. */
    private fun themed(ctx: Context): Context {
        val prefs = PreferenceManager(ctx)
        val night = when (prefs.appearance) {
            "dark" -> true
            "light" -> false
            else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        val cfg = Configuration(ctx.resources.configuration)
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        val tc = ContextThemeWrapper(ctx.createConfigurationContext(cfg), R.style.Theme_PDFReader)
        val overlay = Themes.entry(prefs.colorTheme).overlay
        if (overlay != 0) tc.theme.applyStyle(overlay, true)
        return tc
    }

    private fun contrast(fg: Int, bg: Int) = ColorUtils.calculateContrast(ColorUtils.setAlphaComponent(fg, 255), bg)

    fun look(ctx: Context): WidgetLook {
        val tc = themed(ctx)
        val card = ThemeColors.get(tc, R.attr.kCardBg)
        val readable = if (ThemeColors.isLight(card)) 0xFF1B1B1F.toInt() else 0xFFF4F4F6.toInt()
        var primary = ThemeColors.get(tc, R.attr.kTextPrimary)
        if (contrast(primary, card) < 4.5) primary = readable
        var secondary = ThemeColors.get(tc, R.attr.kTextSecondary)
        if (contrast(secondary, card) < 3.0) secondary = ColorUtils.setAlphaComponent(primary, 0xCC)
        val a1 = ThemeColors.get(tc, R.attr.kAccent)
        val a2 = ThemeColors.get(tc, R.attr.kAccentDark)
        var accent = if (contrast(a1, card) >= contrast(a2, card)) a1 else a2
        if (contrast(accent, card) < 3.0) accent = primary
        return WidgetLook(
            primary = primary, secondary = secondary, accent = accent,
            divider = ColorUtils.setAlphaComponent(primary, 0x33),
            soft = ColorUtils.setAlphaComponent(accent, 0x33),
            background = { r -> Gradients.fillFor(tc, card, r) ?: GradientDrawable().apply { setColor(card); cornerRadius = r } }
        )
    }

    /** The widget's rounded background at the widget's own shape (scaled down so it stays light for the launcher). */
    private fun bitmap(ctx: Context, look: WidgetLook, manager: AppWidgetManager, id: Int): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val (w, h) = WidgetPictures.size(ctx, manager, id)
        var pw = w * d; var ph = h * d
        val k = minOf(1f, 420f / maxOf(pw, ph))
        pw *= k; ph *= k
        val bmp = Bitmap.createBitmap(pw.toInt().coerceAtLeast(64), ph.toInt().coerceAtLeast(64), Bitmap.Config.ARGB_8888)
        val dr = look.drawable(26f * d * k)
        dr.setBounds(0, 0, bmp.width, bmp.height)
        dr.draw(Canvas(bmp))
        return bmp
    }

    /**
     * Colours the texts by role, draws the background for each widget on the screen and sends the update.
     * [each] adds what depends on the size of one widget (pictures); every widget gets its own copy, so pictures never pile up.
     * [progress] bars follow the accent on Android 12 and later (older versions keep the colour from the layout).
     */
    fun finish(
        ctx: Context, manager: AppWidgetManager, ids: IntArray, v: RemoteViews, look: WidgetLook,
        primary: IntArray = IntArray(0), secondary: IntArray = IntArray(0), accent: IntArray = IntArray(0),
        dividers: IntArray = IntArray(0), progress: IntArray = IntArray(0),
        each: ((RemoteViews, Int) -> Unit)? = null
    ) {
        // the live countdowns are real text views; every other text is a picture, coloured with a filter
        val clocks = intArrayOf(R.id.wpChrono, R.id.wnChrono, R.id.wl0Chrono, R.id.wl1Chrono, R.id.wl2Chrono, R.id.wl3Chrono, R.id.wl4Chrono)
        fun tint(i: Int, c: Int) = if (i in clocks) v.setTextColor(i, c) else WidgetText.ink(v, i, c)
        for (i in primary) tint(i, look.primary)
        for (i in secondary) tint(i, look.secondary)
        for (i in accent) tint(i, look.accent)
        for (i in dividers) v.setInt(i, "setBackgroundColor", look.divider)
        if (Build.VERSION.SDK_INT >= 31) for (i in progress) {
            v.setColorStateList(i, "setProgressTintList", ColorStateList.valueOf(look.accent))
            v.setColorStateList(i, "setProgressBackgroundTintList", ColorStateList.valueOf(look.divider))
        }
        for (id in ids) {
            val one = if (Build.VERSION.SDK_INT >= 28 && ids.size > 1) RemoteViews(v) else v
            one.setImageViewBitmap(R.id.wBg, bitmap(ctx, look, manager, id))
            each?.invoke(one, id)
            manager.updateAppWidget(id, one)
        }
    }

    /** Redraws every widget (after the theme, light / dark or gradient changed). */
    fun refreshAll(ctx: Context) {
        val app = ctx.applicationContext
        runCatching { com.pdfreader.app.prayer.PrayerWidget.refresh(app) }   // also redraws the other prayer widgets
        runCatching { com.pdfreader.app.widget.ReadingWidget.refresh(app) }   // and the streak and shelf widgets
        runCatching { com.pdfreader.app.quran.QuranMarkWidget.refreshNow(app) }
        runCatching { com.pdfreader.app.widget.FridayWidget.refresh(app) }
    }
}
