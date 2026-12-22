package com.pdfreader.app.ui.base

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.utils.ReaderPrefs
import java.util.Collections
import java.util.WeakHashMap

/**
 * App-wide font and line spacing. The app's own font is Cairo (res/font/booky_ui); the others are the phone's
 * built-in font families, so nothing has to be downloaded. (PDF pages are pictures of text — their own letters cannot be restyled; this
 * changes every label, title, note and sheet of the app.)
 */
object TextStyle {

    class Font(val key: String, val label: String, val family: String?)
    class Spacing(val value: Float, val label: String)

    const val CAIRO = "CAIRO"

    val fonts = listOf(
        Font(CAIRO, "Cairo (modern)", null),
        Font("DEFAULT", "Phone font", null),
        Font("SERIF", "Serif (book style)", "serif"),
        Font("MEDIUM", "Clean sans", "sans-serif-medium"),
        Font("CONDENSED", "Compact", "sans-serif-condensed"),
        Font("MONO", "Monospace", "monospace"),
        Font("CASUAL", "Casual", "casual")
    )

    val spacings = listOf(
        Spacing(1.0f, "Normal"),
        Spacing(1.15f, "Comfortable"),
        Spacing(1.3f, "Relaxed"),
        Spacing(1.5f, "Airy")
    )

    fun fontLabel(key: String) = fonts.firstOrNull { it.key == key }?.label ?: "Default"
    fun spacingLabel(v: Float) = spacings.minByOrNull { kotlin.math.abs(it.value - v) }?.label ?: "Normal"

    /** Changes when the user picks another style — screens compare it to know when to redraw. */
    fun currentKey(ctx: Context): String {
        val p = ReaderPrefs(ctx)
        return p.fontFamily + "|" + p.lineSpacing
    }

    private val hooked: MutableSet<RecyclerView> = Collections.newSetFromMap(WeakHashMap())

    /** Applies the chosen style to [root] and everything below it (also list rows as they appear). */
    fun apply(root: View?, ctx: Context) {
        if (root == null) return
        val p = ReaderPrefs(ctx)
        val family = fonts.firstOrNull { it.key == p.fontFamily }?.family
        cairo = p.fontFamily == CAIRO
        val spacing = p.lineSpacing
        if (family == null && spacing == 1f && !cairo) return
        walk(root, family, spacing)
    }

    /** Tag for TextViews that keep their own font (the Quran text): the app-wide style never touches them. */
    const val KEEP_FONT = "kitaab_keep_font"

    private var cairo = false

    /** The typeface of titles and labels that are drawn or set in code. */
    fun face(ctx: Context, bold: Boolean): Typeface {
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        if (ReaderPrefs(ctx).fontFamily != CAIRO) return Typeface.defaultFromStyle(style)
        val base = runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, com.pdfreader.app.R.font.booky_ui) }.getOrNull()
        return Typeface.create(base ?: Typeface.DEFAULT, style)
    }

    private val medium by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    /** Only the phone's own font is replaced: a Quran, azkar or chosen font is left as it is. */
    private fun toCairo(v: TextView) {
        val t = v.typeface
        if (t == null || t == medium || t == Typeface.create(medium, t.style) || t == Typeface.defaultFromStyle(t.style))
            v.typeface = face(v.context, t != null && (t.isBold || t == medium))
    }

    private fun walk(v: View, family: String?, spacing: Float) {
        if (v is TextView && v.tag != KEEP_FONT) {
            if (family != null) v.typeface = Typeface.create(family, v.typeface?.style ?: Typeface.NORMAL) else if (cairo) toCairo(v)
            if (spacing != 1f && v !is EditText && v.maxLines > 1) v.setLineSpacing(0f, spacing)
        }
        if (v is RecyclerView && hooked.add(v)) {
            v.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) = walk(view, family, spacing)
                override fun onChildViewDetachedFromWindow(view: View) {}
            })
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), family, spacing)
    }
}
