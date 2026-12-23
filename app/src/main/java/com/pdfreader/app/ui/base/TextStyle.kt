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
 * The app's one font and its line spacing. The font is Cairo (res/font/booky_ui, and booky_ui_ar with Arabic digits); only the
 * ayat keep their Quran fonts. (PDF pages are pictures of text, their letters cannot be restyled.)
 */
object TextStyle {

    class Spacing(val value: Float, val label: String)

    val spacings = listOf(
        Spacing(1.0f, "Normal"),
        Spacing(1.15f, "Comfortable"),
        Spacing(1.3f, "Relaxed"),
        Spacing(1.5f, "Airy")
    )

    fun spacingLabel(v: Float) = spacings.minByOrNull { kotlin.math.abs(it.value - v) }?.label ?: "Normal"

    /** Changes when the user picks another style — screens compare it to know when to redraw. */
    fun currentKey(ctx: Context): String = L.isAr().toString() + "|" + ReaderPrefs(ctx).lineSpacing

    /** The one font of the app: Cairo, in Arabic with the digits drawn as ٠-٩. */
    fun fontRes(): Int = if (L.isAr()) com.pdfreader.app.R.font.booky_ui_ar else com.pdfreader.app.R.font.booky_ui

    private val hooked: MutableSet<RecyclerView> = Collections.newSetFromMap(WeakHashMap())

    /** Applies the chosen style to [root] and everything below it (also list rows as they appear). */
    fun apply(root: View?, ctx: Context) {
        if (root == null) return
        walk(root, ReaderPrefs(ctx).lineSpacing)
    }

    /** Tag for TextViews that keep their own font (the Quran text): the app-wide style never touches them. */
    const val KEEP_FONT = "kitaab_keep_font"

    /** The typeface of titles and labels that are drawn or set in code. */
    fun face(ctx: Context, bold: Boolean): Typeface {
        val style = if (bold) Typeface.BOLD else Typeface.NORMAL
        val base = runCatching { androidx.core.content.res.ResourcesCompat.getFont(ctx, fontRes()) }.getOrNull()
        return Typeface.create(base ?: Typeface.DEFAULT, style)
    }

    private val medium by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    /** Only the phone's own font is replaced: a Quran, azkar or chosen font is left as it is. */
    private fun toCairo(v: TextView) {
        val t = v.typeface
        if (t == null || t == medium || t == Typeface.create(medium, t.style) || t == Typeface.defaultFromStyle(t.style))
            v.typeface = face(v.context, t != null && (t.isBold || t == medium))
    }

    private fun walk(v: View, spacing: Float) {
        if (v is TextView && v.tag != KEEP_FONT) {
            toCairo(v)
            if (spacing != 1f && v !is EditText && v.maxLines > 1) v.setLineSpacing(0f, spacing)
        }
        if (v is RecyclerView && hooked.add(v)) {
            v.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) = walk(view, spacing)
                override fun onChildViewDetachedFromWindow(view: View) {}
            })
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), spacing)
    }
}
