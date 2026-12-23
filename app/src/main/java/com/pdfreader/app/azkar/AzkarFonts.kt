package com.pdfreader.app.azkar

import android.content.Context
import android.graphics.Typeface
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.TextStyle

/**
 * The text size of the azkar and duaa cards (reader menu > Text size). The cards use the app's one font; verses written inside a
 * card keep the Quran font chosen in the Quran tab.
 */
internal object AzkarFonts {
    /** Text size steps: the name and the factor applied to every size on the card. */
    class Size(val en: String, val ar: String, val factor: Float) { val name: String get() = L.t(en, ar) }
    val sizes = listOf(
        Size("Small", "صغير", 0.88f),
        Size("Normal", "عادي", 1f),
        Size("Large", "كبير", 1.12f),
        Size("Extra large", "كبير جدًا", 1.25f)
    )

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("azkar2", Context.MODE_PRIVATE)
    @Volatile private var sizeIdx: Int = -1

    fun sizeIndex(ctx: Context): Int {
        if (sizeIdx < 0) sizeIdx = prefs(ctx).getInt("card_size", 1).coerceIn(0, sizes.size - 1)
        return sizeIdx
    }

    fun setSize(ctx: Context, i: Int) { sizeIdx = i.coerceIn(0, sizes.size - 1); prefs(ctx).edit().putInt("card_size", sizeIdx).apply() }

    fun scale(ctx: Context): Float = sizes[sizeIndex(ctx)].factor

    /** [heavy]: the bold weight (titles and big text), else the regular one. */
    fun typeface(ctx: Context, heavy: Boolean = true): Typeface = TextStyle.face(ctx, heavy)
}
