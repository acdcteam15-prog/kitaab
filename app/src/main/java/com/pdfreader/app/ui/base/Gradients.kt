package com.pdfreader.app.ui.base

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.AppBarLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.pdfreader.app.R
import com.pdfreader.app.utils.ReaderPrefs

/**
 * Soft gradients made from the chosen theme's own colours: the page behind everything, cards and tiles, and the filled
 * accent items (buttons, pills, rings, progress bars). Settings > Theme > Gradient can switch them off again (flat colours).
 */
object Gradients {
    fun on(ctx: Context): Boolean = ReaderPrefs(ctx).gradients

    private fun mix(a: Int, b: Int, t: Float) = ColorUtils.blendARGB(a, b, t)

    /** The page: the theme's background at the top, drifting towards a touch of the accent at the bottom. */
    fun pageColors(bg: Int, accent: Int): IntArray {
        val dark = !ThemeColors.isLight(bg)
        return intArrayOf(bg, mix(bg, accent, if (dark) 0.10f else 0.07f), mix(bg, accent, if (dark) 0.22f else 0.15f))
    }

    fun page(bg: Int, accent: Int): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, pageColors(bg, accent))

    /** A card or tile: the surface colour with a light wash of the accent in one corner. */
    fun surface(surface: Int, accent: Int, radiusPx: Float): GradientDrawable {
        val dark = !ThemeColors.isLight(surface)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(mix(surface, accent, if (dark) 0.20f else 0.13f), surface)).apply { cornerRadius = radiusPx }
    }

    /** A filled accent item: a little lighter on one side, a little deeper on the other. */
    fun accent(accent: Int, radiusPx: Float): GradientDrawable {
        val light = ThemeColors.isLight(accent)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(mix(accent, 0xFFFFFFFF.toInt(), if (light) 0.10f else 0.22f), mix(accent, 0xFF000000.toInt(), if (light) 0.18f else 0.12f)))
            .apply { cornerRadius = radiusPx }
    }

    /** Called by every screen after it is built: swaps flat colours for gradients (nothing when gradients are off). */
    fun apply(act: Activity) {
        if (!on(act)) return
        val bg = ThemeColors.get(act, R.attr.kBackground)
        val accent = ThemeColors.get(act, R.attr.kAccentDark)
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        act.window.setBackgroundDrawable(page(bg, accent))
        walk(content, act, bg, accent)
    }

    private fun walk(v: View, act: Activity, bg: Int, accent: Int) {
        if (v is RecyclerView || v is AppBarLayout || v is Toolbar) return        // list rows and bars keep flat colours
        val d = v.background
        if (d is ColorDrawable && d.color == bg && d.alpha == 255) v.background = null   // let the page gradient show
        if (v is MaterialCardView) cardGradient(v, accent)
        if (v is MaterialButton) buttonGradient(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), act, bg, accent)
    }

    private fun cardGradient(card: MaterialCardView, accent: Int) {
        val fill = card.cardBackgroundColor.defaultColor
        if (card.childCount != 1 || card.getChildAt(0) !is ViewGroup || android.graphics.Color.alpha(fill) < 255) return
        val inner = card.getChildAt(0)
        if (inner.background != null) return
        inner.background = surface(fill, accent, card.radius)
    }

    /** Filled buttons only (no outline, no text-only style). */
    private fun buttonGradient(b: MaterialButton) {
        val tint = b.backgroundTintList?.defaultColor ?: return
        if (android.graphics.Color.alpha(tint) < 255 || b.strokeWidth > 0) return
        val r = if (b.cornerRadius > 0) b.cornerRadius.toFloat() else 24f * b.resources.displayMetrics.density
        val fill = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), accent(tint, r), null)
        b.background = InsetDrawable(fill, 0, b.insetTop, 0, b.insetBottom)
    }
}
