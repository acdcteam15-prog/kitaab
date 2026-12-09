package com.pdfreader.app.azkar

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.pdfreader.app.R
import com.pdfreader.app.quran.QuranFonts
import com.pdfreader.app.ui.base.L

/**
 * The font and the text size of the azkar and duaa cards (reader menu > Text font / Text size). They change the typed texts
 * (azkar, hadith, titles, footnotes); verses written inside a card keep the Quran font chosen in the Quran tab.
 */
internal object AzkarFonts {
    class Opt(val id: String, val en: String, val ar: String, val descEn: String, val descAr: String) {
        val name: String get() = L.t(en, ar)
        val desc: String get() = L.t(descEn, descAr)
    }

    val all = listOf(
        Opt("cairo", "Cairo", "كايرو", "Clean and modern (default)", "حديث وواضح (الافتراضي)"),
        Opt("scheherazade", "Scheherazade", "شهرزاد", "Traditional Naskh", "نسخ تقليدي"),
        Opt("amiri", "Amiri", "الأميري", "Classic book style", "نمط الكتب الكلاسيكي"),
        Opt("hafs", "Uthmanic Hafs", "الخط العثماني", "Madinah Mushaf style", "على نمط مصحف المدينة"),
        Opt("indopak", "Indopak", "الخط الهندي", "Traditional Indo-Pak style", "الخط الهندي الباكستاني التقليدي"),
        Opt("system", "Phone font", "خط الهاتف", "The font of your phone", "خط هاتفك")
    )

    /** Text size steps: the name and the factor applied to every size on the card. */
    class Size(val en: String, val ar: String, val factor: Float) { val name: String get() = L.t(en, ar) }
    val sizes = listOf(
        Size("Small", "صغير", 0.88f),
        Size("Normal", "عادي", 1f),
        Size("Large", "كبير", 1.12f),
        Size("Extra large", "كبير جدًا", 1.25f)
    )

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("azkar2", Context.MODE_PRIVATE)
    @Volatile private var fontId: String? = null
    @Volatile private var sizeIdx: Int = -1
    private val cache = HashMap<String, Typeface>()

    fun current(ctx: Context): Opt {
        val id = fontId ?: (prefs(ctx).getString("card_font", "cairo") ?: "cairo").also { fontId = it }
        return all.firstOrNull { it.id == id } ?: all[0]
    }

    fun set(ctx: Context, id: String) { fontId = id; prefs(ctx).edit().putString("card_font", id).apply() }

    fun sizeIndex(ctx: Context): Int {
        if (sizeIdx < 0) sizeIdx = prefs(ctx).getInt("card_size", 1).coerceIn(0, sizes.size - 1)
        return sizeIdx
    }

    fun setSize(ctx: Context, i: Int) { sizeIdx = i.coerceIn(0, sizes.size - 1); prefs(ctx).edit().putInt("card_size", sizeIdx).apply() }

    fun scale(ctx: Context): Float = sizes[sizeIndex(ctx)].factor

    /** The typeface of an option. [heavy]: the bold weight of Cairo (titles and big text) or its semi-bold (small text); other fonts have one weight. */
    fun typeface(ctx: Context, o: Opt = current(ctx), heavy: Boolean = true): Typeface = synchronized(cache) {
        cache.getOrPut(o.id + if (heavy) "b" else "s") {
            when (o.id) {
                "cairo" -> ResourcesCompat.getFont(ctx, if (heavy) R.font.cairo_bold else R.font.cairo_semibold) ?: Typeface.DEFAULT_BOLD
                "system" -> if (heavy) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                else -> QuranFonts.all.firstOrNull { it.id == o.id }?.let { QuranFonts.load(ctx, it) } ?: Typeface.SERIF
            }
        }
    }
}
