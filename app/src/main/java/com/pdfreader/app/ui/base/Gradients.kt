package com.pdfreader.app.ui.base

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.GradientDrawable.Orientation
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
 * Gradients made from the chosen theme's own colours. Every theme has its own recipe (its main colour, a second colour,
 * and the direction), so no two themes look alike: the page behind everything, cards and tiles, filled accent items
 * (buttons, pills, rings) and the coloured header band. The strength is clear on purpose (the old wash was 7-15% of a
 * warm accent that every theme shares, so all themes looked the same). Settings > Theme > Gradient switches them off.
 */
object Gradients {
    fun on(ctx: Context): Boolean {
        val enabled = ReaderPrefs(ctx).gradients
        if (enabled) pal(ctx)            // keep the recipe of the theme on screen ready for the helpers below
        return enabled
    }

    private enum class Hue { BRAND, PRIMARY, PRIMARY_LIGHT, ACCENT }

    /** One look per theme: direction of the page and of the cards, the two colours it is built from, how strong. */
    private class Recipe(val page: Orientation, val card: Orientation, val c1: Hue, val c2: Hue, val power: Float)

    private val recipes = mapOf(
        "booky" to Recipe(Orientation.TOP_BOTTOM, Orientation.TL_BR, Hue.BRAND, Hue.ACCENT, 1.00f),
        "classic" to Recipe(Orientation.TL_BR, Orientation.TR_BL, Hue.BRAND, Hue.ACCENT, 1.00f),
        "paper" to Recipe(Orientation.TR_BL, Orientation.TL_BR, Hue.ACCENT, Hue.PRIMARY_LIGHT, 0.95f),
        "sky" to Recipe(Orientation.TOP_BOTTOM, Orientation.TR_BL, Hue.BRAND, Hue.PRIMARY_LIGHT, 1.10f),
        "mint" to Recipe(Orientation.BL_TR, Orientation.TL_BR, Hue.BRAND, Hue.ACCENT, 1.05f),
        "ocean" to Recipe(Orientation.TL_BR, Orientation.BL_TR, Hue.BRAND, Hue.PRIMARY_LIGHT, 1.15f),
        "forest" to Recipe(Orientation.TR_BL, Orientation.TL_BR, Hue.BRAND, Hue.ACCENT, 1.05f),
        "rose" to Recipe(Orientation.BR_TL, Orientation.TR_BL, Hue.BRAND, Hue.ACCENT, 1.05f),
        "graphite" to Recipe(Orientation.TOP_BOTTOM, Orientation.BL_TR, Hue.PRIMARY_LIGHT, Hue.BRAND, 1.00f),
        "black" to Recipe(Orientation.BOTTOM_TOP, Orientation.TL_BR, Hue.BRAND, Hue.PRIMARY_LIGHT, 1.00f),
        "emerald" to Recipe(Orientation.TR_BL, Orientation.TL_BR, Hue.BRAND, Hue.ACCENT, 1.05f),
        "midnight" to Recipe(Orientation.TOP_BOTTOM, Orientation.BL_TR, Hue.BRAND, Hue.PRIMARY_LIGHT, 1.05f),
        "lavender" to Recipe(Orientation.BR_TL, Orientation.TL_BR, Hue.BRAND, Hue.ACCENT, 1.05f),
        "sunset" to Recipe(Orientation.TOP_BOTTOM, Orientation.TR_BL, Hue.ACCENT, Hue.BRAND, 1.10f),
        "coffee" to Recipe(Orientation.TL_BR, Orientation.BL_TR, Hue.BRAND, Hue.ACCENT, 0.95f),
        "olive" to Recipe(Orientation.BL_TR, Orientation.TL_BR, Hue.BRAND, Hue.ACCENT, 1.00f),
        "cherry" to Recipe(Orientation.TR_BL, Orientation.TR_BL, Hue.BRAND, Hue.ACCENT, 1.00f),
        "arctic" to Recipe(Orientation.TOP_BOTTOM, Orientation.TL_BR, Hue.BRAND, Hue.ACCENT, 1.00f),
        "turquoise" to Recipe(Orientation.TL_BR, Orientation.TR_BL, Hue.BRAND, Hue.PRIMARY_LIGHT, 1.10f),
        "coral" to Recipe(Orientation.BL_TR, Orientation.BL_TR, Hue.BRAND, Hue.ACCENT, 1.00f)
    )

    private class Pal(
        val key: String, val dark: Boolean, val r: Recipe,
        val bg: Int, val surface: Int, val card: Int, val variant: Int,
        val c1: Int, val c2: Int, val primary: Int, val primaryLight: Int, val accent: Int
    )

    private var cur: Pal? = null

    private fun pal(ctx: Context): Pal {
        val theme = Themes.currentKey(ctx)
        val key = theme + "|" + com.pdfreader.app.utils.PreferenceManager(ctx).accentColor
        val bg = ThemeColors.get(ctx, R.attr.kBackground)
        cur?.let { if (it.key == key && it.bg == bg) return it }
        fun c(a: Int) = ThemeColors.get(ctx, a)
        fun hue(h: Hue) = when (h) {
            Hue.BRAND -> c(R.attr.kBrand); Hue.PRIMARY -> c(R.attr.kPrimary)
            Hue.PRIMARY_LIGHT -> c(R.attr.kPrimaryLight); Hue.ACCENT -> c(R.attr.kAccent)
        }
        val r = recipes[theme] ?: recipes.getValue("booky")
        val p = Pal(key, !ThemeColors.isLight(bg), r, bg, c(R.attr.kSurface), c(R.attr.kCardBg), c(R.attr.kSurfaceVariant),
            hue(r.c1), hue(r.c2), c(R.attr.kPrimary), c(R.attr.kPrimaryLight), c(R.attr.kAccentDark))
        cur = p
        return p
    }

    private fun mix(a: Int, b: Int, t: Float) = ColorUtils.blendARGB(a, b, t.coerceIn(0f, 1f))

    /** The page: the theme's background at one corner, drifting to its own colours at the other. */
    fun pageColors(bg: Int, accent: Int): IntArray {
        val p = cur
        val c1 = p?.c1 ?: accent
        val c2 = p?.c2 ?: accent
        val dark = !ThemeColors.isLight(bg)
        val k = p?.r?.power ?: 1f
        val s = if (dark) floatArrayOf(0.10f, 0.26f, 0.48f) else floatArrayOf(0.07f, 0.22f, 0.42f)
        return intArrayOf(mix(bg, c1, s[0] * k), mix(bg, c1, s[1] * k), mix(bg, mix(c1, c2, 0.45f), s[2] * k))
    }

    fun page(bg: Int, accent: Int): GradientDrawable =
        GradientDrawable(cur?.r?.page ?: Orientation.TOP_BOTTOM, pageColors(bg, accent))

    /** A card or tile: the surface with its theme's colour washing in from one corner and a little of the second at the other. */
    fun surface(surface: Int, accent: Int, radiusPx: Float): GradientDrawable {
        val p = cur
        val dark = !ThemeColors.isLight(surface)
        val k = p?.r?.power ?: 1f
        val c1 = p?.c1 ?: accent
        val c2 = p?.c2 ?: accent
        val a = (if (dark) 0.30f else 0.22f) * k
        val b = (if (dark) 0.16f else 0.11f) * k
        return GradientDrawable(p?.r?.card ?: Orientation.TL_BR, intArrayOf(mix(surface, c1, a), surface, mix(surface, c2, b)))
            .apply { cornerRadius = radiusPx }
    }

    /** A filled accent item: lighter on one side, deeper and shifted toward the theme's second colour on the other. */
    fun accent(accent: Int, radiusPx: Float): GradientDrawable {
        val light = ThemeColors.isLight(accent)
        val c2 = cur?.c2 ?: accent
        val end = mix(mix(accent, c2, 0.20f), 0xFF000000.toInt(), if (light) 0.22f else 0.14f)
        return GradientDrawable(Orientation.TL_BR, intArrayOf(mix(accent, 0xFFFFFFFF.toInt(), if (light) 0.18f else 0.30f), end))
            .apply { cornerRadius = radiusPx }
    }

    /** The coloured header band (kPrimary): the theme's dark colour sweeping into its lighter one. */
    private fun band(primary: Int, light: Int) = GradientDrawable(Orientation.LEFT_RIGHT, intArrayOf(primary, mix(primary, light, 0.9f)))

    /**
     * A flat fill that code-built screens ask for (th.surface, th.bg, the card or tile colour): the same gradient as the
     * cards, or null for any other colour (selection colours, tints) which stay as they are.
     */
    fun fillFor(ctx: Context, color: Int, radiusPx: Float): GradientDrawable? {
        if (!on(ctx) || android.graphics.Color.alpha(color) < 255) return null
        val p = cur ?: return null
        return when (color) {
            p.surface, p.card, p.variant -> surface(color, p.accent, radiusPx)
            p.bg -> surface(color, p.accent, radiusPx)
            else -> null
        }
    }

    /** Called by every screen after it is built: swaps flat colours for gradients (nothing when gradients are off). */
    fun apply(act: Activity) {
        val gradients = on(act)
        if (!gradients && !Backdrop.on(act)) return
        val p = pal(act)
        val content = act.findViewById<ViewGroup>(android.R.id.content) ?: return
        act.window.setBackgroundDrawable(Backdrop.over(act, if (gradients) page(p.bg, p.accent) else ColorDrawable(p.bg), p.bg, p.accent))
        if (gradients) walk(content, p) else clear(content, p.bg)
    }

    /** Pattern without gradient: only the plain page colour is taken away, so that the pattern shows through. */
    private fun clear(v: View, bg: Int) {
        val d = v.background
        if (d is ColorDrawable && d.color == bg && d.alpha == 255) v.background = null
        if (v is ViewGroup && v !is RecyclerView && v !is MaterialCardView) for (i in 0 until v.childCount) clear(v.getChildAt(i), bg)
    }

    private fun walk(v: View, p: Pal) {
        val d = v.background
        if (v is AppBarLayout || v is Toolbar) {
            if (d is ColorDrawable && d.color == p.primary) v.background = band(p.primary, p.primaryLight)
            else if (d is ColorDrawable && d.color == p.bg && d.alpha == 255) v.background = null
        } else if (d is ColorDrawable && d.color == p.bg && d.alpha == 255) {
            v.background = null            // let the page gradient show
        }
        if (v is RecyclerView) {
            // Rows are made while scrolling: give each one its gradient as it appears
            if (v.getTag(R.id.tag_gradient_rows) == null) {
                v.setTag(R.id.tag_gradient_rows, true)
                v.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                    override fun onChildViewAttachedToWindow(view: View) { walk(view, p) }
                    override fun onChildViewDetachedFromWindow(view: View) {}
                })
            }
            for (i in 0 until v.childCount) walk(v.getChildAt(i), p)
            return
        }
        if (v is MaterialCardView) cardGradient(v, p)
        if (v is MaterialButton) buttonGradient(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), p)
    }

    private fun cardGradient(card: MaterialCardView, p: Pal) {
        val fill = card.cardBackgroundColor.defaultColor
        if (card.childCount != 1 || card.getChildAt(0) !is ViewGroup || android.graphics.Color.alpha(fill) < 255) return
        val inner = card.getChildAt(0)
        if (inner.background != null) return
        inner.background = surface(fill, p.accent, card.radius)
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
