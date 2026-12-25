package com.pdfreader.app.utils

import android.content.Context

/** Reading-goal, info-line and text-style settings (same preference file as [PreferenceManager]). */
class ReaderPrefs(context: Context) {

    private val prefs = context.getSharedPreferences("pdfreader_prefs", Context.MODE_PRIVATE)

    /** Minutes of reading wanted per day; 0 = no time goal. */
    var dailyMinuteGoal: Int
        get() = prefs.getInt("daily_minute_goal", 0)
        set(v) = prefs.edit().putInt("daily_minute_goal", v).apply()

    /** Once, with version 1.51.0: the calm look (plain background, Cairo). Both can be changed again afterwards. */
    fun moveToCalmLook() {
        if (prefs.getBoolean("calm_look", false)) return
        prefs.edit().putBoolean("calm_look", true).putBoolean("gradients", false).putString("font_family", "CAIRO").apply()
    }

    /** Milliseconds read today (resets at midnight). */
    val msToday: Long
        get() = if (prefs.getLong("ms_today_day", -1) == java.time.LocalDate.now().toEpochDay())
            prefs.getLong("ms_today", 0L) else 0L

    fun addMsToday(ms: Long) {
        if (ms <= 0) return
        val today = java.time.LocalDate.now().toEpochDay()
        val base = if (prefs.getLong("ms_today_day", -1) == today) prefs.getLong("ms_today", 0L) else 0L
        prefs.edit().putLong("ms_today_day", today).putLong("ms_today", base + ms).apply()
    }

    /** Reader info line: 0 page + %, 1 pages/time left, 2 timer + goal. */
    var readerInfoMode: Int
        get() = prefs.getInt("reader_info_mode", 0)
        set(v) = prefs.edit().putInt("reader_info_mode", v).apply()

    var fontFamily: String
        get() = prefs.getString("font_family", "CAIRO") ?: "CAIRO"
        set(v) = prefs.edit().putString("font_family", v).apply()

    var lineSpacing: Float
        get() = prefs.getFloat("line_spacing", 1f)
        set(v) = prefs.edit().putFloat("line_spacing", v).apply()

    /** Read-aloud speed (1.0 = normal). */
    var voiceRate: Float
        get() = prefs.getFloat("voice_rate", 1f)
        set(v) = prefs.edit().putFloat("voice_rate", v).apply()

    /** Soft gradient colours on backgrounds, cards and accent items. Off = plain flat colours. */
    var gradients: Boolean
        get() = prefs.getBoolean("gradients", false)
        set(v) = prefs.edit().putBoolean("gradients", v).apply()

    /** Corners of the cards: square, soft or round (see Corners). */
    var corners: String
        get() = prefs.getString("corners", "soft") ?: "soft"
        set(v) = prefs.edit().putString("corners", v).apply()

    /** Pattern behind the pages (see Backdrop). */
    var pattern: String
        get() = prefs.getString("page_pattern", "none") ?: "none"
        set(v) = prefs.edit().putString("page_pattern", v).apply()

    /** Library: how many covers side by side (2, 3 or 4). */
    var libraryColumns: Int
        get() = prefs.getInt("library_columns", 3).coerceIn(2, 4)
        set(v) = prefs.edit().putInt("library_columns", v).apply()
}
