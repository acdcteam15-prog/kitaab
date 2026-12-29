package com.pdfreader.app.widget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.Gradients
import com.pdfreader.app.ui.base.ThemeColors
import com.pdfreader.app.ui.base.Themes

/** The colours a widget uses right now: the app's chosen colour theme (light or dark) and its gradient. */
internal class WidgetLook(
    val primary: Int, val secondary: Int, val accent: Int, val divider: Int, val soft: Int,
    /** How much of the card is seen: 0 (only the text) to 1. */
    val glass: Float = 1f,
    private val background: (Float) -> Drawable
) {
    fun drawable(radiusPx: Float): Drawable = background(radiusPx)

    /** Text and icons on something filled with [accent]: dark on a light accent, white on a dark one. */
    val onAccent: Int get() = if (ColorUtils.calculateLuminance(accent) > 0.5) 0xFF1B1B1F.toInt() else 0xFFFFFFFF.toInt()
}

/**
 * Makes every widget look like the app: the card gradient of the chosen theme as the background, and text colours
 * taken from the same theme so they are dark on a light theme and light on a dark one (checked for contrast).
 */
internal object WidgetTheme {

    /** A context carrying the app's colour theme and its light / dark choice (Settings > Appearance), not only the phone's. */
    private fun themed(ctx: Context): Context = Themes.themed(ctx, Themes.active(ctx), Themes.isNight(ctx))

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
        // a see-through background: what is behind the text is the wallpaper, so the person says whether it is light or dark
        val glass = WidgetPrefs.opacity(ctx) / 100f
        val ink = WidgetPrefs.ink(ctx)
        if (glass < 0.6f && ink != WidgetPrefs.THEME) {
            val white = ink == WidgetPrefs.WHITE
            primary = if (white) 0xFFFFFFFF.toInt() else 0xFF16161A.toInt()
            secondary = ColorUtils.setAlphaComponent(primary, 0xD9)
            val behind = if (white) 0xFF2A2A2E.toInt() else 0xFFE4E4E8.toInt()
            accent = if (contrast(a1, behind) >= contrast(a2, behind)) a1 else a2
            if (contrast(accent, behind) < 4.0) accent = primary
        }
        return WidgetLook(
            primary = primary, secondary = secondary, accent = accent,
            divider = ColorUtils.setAlphaComponent(primary, 0x33),
            soft = ColorUtils.setAlphaComponent(accent, 0x33),
            glass = glass,
            background = { r -> (Gradients.fillFor(tc, card, r) ?: GradientDrawable().apply { setColor(card); cornerRadius = r }).apply { alpha = (glass * 255).toInt() } }
        )
    }

    /** The widget's rounded background at the widget's own shape (scaled down so it stays light for the launcher). */
    private fun bitmap(ctx: Context, look: WidgetLook, box: WidgetBox, scene: WidgetScene, at: Float): Bitmap {
        val d = ctx.resources.displayMetrics.density
        var pw = box.w * d; var ph = box.h * d
        val k = minOf(1f, 640f / maxOf(pw, ph))
        pw *= k; ph *= k
        val bmp = Bitmap.createBitmap(pw.toInt().coerceAtLeast(64), ph.toInt().coerceAtLeast(64), Bitmap.Config.ARGB_8888)
        val dr = look.drawable(26f * d * k)
        dr.setBounds(0, 0, bmp.width, bmp.height)
        val c = Canvas(bmp)
        dr.draw(c)
        if (WidgetPrefs.art(ctx)) WidgetArt.backdrop(c, bmp.width.toFloat(), bmp.height.toFloat(), 26f * d * k, d * k, look.accent, look.primary, scene, at, look.glass)
        return bmp
    }

    // the live countdowns are real text views; every other text is a picture, coloured with a filter
    private val clocks = setOf(R.id.wpChrono, R.id.wnChrono, R.id.wl0Chrono, R.id.wl1Chrono, R.id.wl2Chrono, R.id.wl3Chrono, R.id.wl4Chrono)

    /**
     * The last step of every widget: colours the texts by role and draws the background.
     * [progress] bars follow the accent on Android 12 and later (older versions keep the colour from the layout).
     * [scene] and [at]: the quiet picture behind the texts, see [WidgetArt.backdrop].
     */
    fun finish(
        ctx: Context, box: WidgetBox, v: RemoteViews, look: WidgetLook,
        primary: IntArray = IntArray(0), secondary: IntArray = IntArray(0), accent: IntArray = IntArray(0),
        dividers: IntArray = IntArray(0), progress: IntArray = IntArray(0), scene: WidgetScene = WidgetScene.STAR, at: Float = 0f
    ): RemoteViews {
        fun tint(i: Int, c: Int) = if (i in clocks) v.setTextColor(i, c) else WidgetText.ink(v, i, c)
        for (i in primary) tint(i, look.primary)
        for (i in secondary) tint(i, look.secondary)
        for (i in accent) tint(i, look.accent)
        for (i in dividers) v.setInt(i, "setBackgroundColor", look.divider)
        if (Build.VERSION.SDK_INT >= 31) for (i in progress) {
            v.setColorStateList(i, "setProgressTintList", ColorStateList.valueOf(look.accent))
            v.setColorStateList(i, "setProgressBackgroundTintList", ColorStateList.valueOf(look.divider))
        }
        v.setImageViewBitmap(R.id.wBg, bitmap(ctx, look, box, scene, at))
        return v
    }

    /** A pill behind [cell]: filled with the accent when [on], quiet otherwise. Returns the colour for what stands on it, or null for the usual ones. */
    fun pill(v: RemoteViews, cell: Int, on: Boolean, look: WidgetLook): Int? {
        if (Build.VERSION.SDK_INT >= 31) {
            v.setInt(cell, "setBackgroundResource", R.drawable.bg_widget_cell)
            v.setColorStateList(cell, "setBackgroundTintList", ColorStateList.valueOf(if (on) look.accent else look.divider))
            return if (on) look.onAccent else null
        }
        v.setInt(cell, "setBackgroundResource", if (on) R.drawable.bg_widget_chip else 0)
        return if (on) look.accent else null
    }

    /** Redraws every widget (after the theme, light / dark, the language or a widget setting changed). */
    fun refreshAll(ctx: Context) {
        for (f in WidgetKit.faces) if (f !== com.pdfreader.app.quran.QuranMarkWidget) f.refresh(ctx)
        com.pdfreader.app.quran.QuranMarkWidget.refreshNow(ctx)
    }
}
