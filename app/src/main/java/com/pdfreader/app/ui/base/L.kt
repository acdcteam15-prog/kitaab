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

    /** The English or the Arabic text, by the app language. */
    fun t(en: String, ar: String): String = if (isAr()) ar else en
}
