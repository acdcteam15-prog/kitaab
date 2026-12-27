package com.pdfreader.app.ui.base

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

/**
 * The language of the whole app: follow the phone (default), Arabic, or English.
 * Layout, menu and string resources follow the app language by themselves (values-ar); texts written in code use [t].
 */
object L {
    const val SYSTEM = "system"; const val AR = "ar"; const val EN = "en"
    private const val FILE = "booky_language"
    @Volatile private var key = SYSTEM

    /** Reads the saved choice and applies it. Call first thing in Application.onCreate. */
    fun init(ctx: Context) {
        key = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("lang", SYSTEM) ?: SYSTEM
        apply()
    }

    fun choice(): String = key

    /** Saves a new choice; the open screens restart in the new language. */
    fun set(ctx: Context, newKey: String) {
        key = newKey
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("lang", newKey).apply()
        apply()
    }

    private fun apply() {
        val tags = when (key) { AR -> "ar"; EN -> "en"; else -> "" }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tags))
    }

    fun isAr(): Boolean = when (key) { AR -> true; EN -> false; else -> Locale.getDefault().language == "ar" }

    /** The English or the Arabic text, by the app language. In Arabic every number in it is written in Arabic digits. */
    fun t(en: String, ar: String): String = if (isAr()) digits(ar) else en

    /** For a text that is not made with [t] (a clock, a book title, a string resource): Arabic digits when the app is in Arabic. */
    fun n(s: CharSequence): String = if (isAr()) digits(s.toString()) else s.toString()

    /** "1 دقيقة", "دقيقتين", "5 دقائق", "15 دقيقة": the Arabic word for minutes after [n]. The number is in the text. */
    fun minutesAr(n: Int): String = when {
        n == 2 -> "دقيقتين"
        n % 100 in 3..10 -> "$n دقائق"
        else -> "$n دقيقة"
    }

    /** Arabic counting: one, two, 3 to 10 with the plural, 11 to 99 with [many], a round hundred with the singular. [of]: after من، في، بعد. */
    private fun count(n: Int, single: String, one: String, two: String, few: String, many: String, of: Boolean): String = when {
        n == 1 -> one
        n == 2 -> if (of) two.dropLast(2) + "ين" else two
        n % 100 in 3..10 -> "$n $few"
        n % 100 in 11..99 -> "$n $many"
        else -> "$n $single"
    }

    fun pagesAr(n: Int, of: Boolean = false) = count(n, "صفحة", "صفحة واحدة", "صفحتان", "صفحات", "صفحة", of)
    fun ayatAr(n: Int, of: Boolean = false) = count(n, "آية", "آية واحدة", "آيتان", "آيات", "آية", of)
    fun daysAr(n: Int, of: Boolean = false) = count(n, "يوم", "يوم واحد", "يومان", "أيام", "يومًا", of)
    fun cardsAr(n: Int, of: Boolean = false) = count(n, "بطاقة", "بطاقة واحدة", "بطاقتان", "بطاقات", "بطاقة", of)
    fun booksAr(n: Int, of: Boolean = false) = count(n, "كتاب", "كتاب واحد", "كتابان", "كتب", "كتابًا", of)
    fun khatmasAr(n: Int, of: Boolean = false) = count(n, "ختمة", "ختمة واحدة", "ختمتان", "ختمات", "ختمة", of)
    fun timesAr(n: Int, of: Boolean = false) = count(n, "مرة", "مرة واحدة", "مرتان", "مرات", "مرة", of)
    /** "3 أيام متتالية", "12 يومًا متتاليًا". */
    fun rowAr(n: Int): String = when { n == 2 -> "يومان متتاليان"; n % 100 in 3..10 -> "$n أيام متتالية"; else -> "$n يومًا متتاليًا" }

    // the digits inside a format specifier (%02d, %.1f, %1$s) must stay as they are, or String.format breaks
    private val PART = Regex("%[-+ #,(0-9.$]*[a-zA-Z%]|[0-9]+")

    private fun digits(s: String): String {
        if (s.none { it in '0'..'9' }) return s
        return PART.replace(s) { m -> if (m.value[0] == '%') m.value else m.value.map { '٠' + (it - '0') }.joinToString("") }
    }
}
