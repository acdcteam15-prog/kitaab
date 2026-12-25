package com.pdfreader.app.quran

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Surat Al-Kahf of each Friday: read or not. It is marked with a button only (Home, the Friday notification, the Friday
 * widget), because it is often read from a printed mushaf; the pages opened in the app are not counted. The button is there
 * from Thursday 18:00 (Friday night begins at sunset) to the end of Friday, and every week starts again by itself.
 */
object KahfProgress {
    /** Al-Kahf 1 as a 0-based ayah index of the whole Quran. */
    const val FIRST = 2140

    /** The Friday reminder in the notification shade (see PrayerScheduler). */
    const val NOTIFICATION = 7216

    private const val COUNT = 110          // ayat, for the old way of counting
    private const val KEEP = 104           // Fridays remembered: two years

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("kahf", Context.MODE_PRIVATE)

    fun friday(today: LocalDate = LocalDate.now()): LocalDate = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))

    fun counting(today: LocalDate = LocalDate.now(), time: LocalTime = LocalTime.now()): Boolean =
        today.dayOfWeek == DayOfWeek.FRIDAY || (today.dayOfWeek == DayOfWeek.THURSDAY && time.hour >= 18)

    /** Until 1.57 the ayat of one week were counted ("week", "read"): a finished week becomes a marked Friday, the rest goes. */
    fun tidy(ctx: Context) {
        val p = prefs(ctx)
        if (!p.contains("week") && !p.contains("read")) return
        val old = p.getLong("week", 0L)
        val done = p.getStringSet("read", emptySet()).orEmpty().size >= COUNT
        val e = p.edit().remove("week").remove("read")
        if (done && old > 0) e.putStringSet("fridays", p.getStringSet("fridays", emptySet()).orEmpty() + old.toString())
        e.apply()
    }

    private fun fridays(ctx: Context): Set<Long> {
        tidy(ctx)
        return prefs(ctx).getStringSet("fridays", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun done(ctx: Context): Boolean = friday().toEpochDay() in fridays(ctx)

    /** Fridays in a row on which it was read. This Friday counts once it is marked; until then the row is not broken. */
    fun streak(ctx: Context): Int = streakOf(fridays(ctx), friday().toEpochDay())

    fun streakOf(fridays: Set<Long>, thisFriday: Long): Int {
        var day = if (thisFriday in fridays) thisFriday else thisFriday - 7
        var n = 0
        while (day in fridays) { n++; day -= 7 }
        return n
    }

    /** The button: this Friday is read, or not read after all. The reminder and the widget follow. */
    fun mark(ctx: Context, read: Boolean) {
        val day = friday().toEpochDay()
        val now = (if (read) fridays(ctx) + day else fridays(ctx) - day).sorted().takeLast(KEEP)
        prefs(ctx).edit().putStringSet("fridays", now.map { it.toString() }.toSet()).apply()
        if (read) androidx.core.app.NotificationManagerCompat.from(ctx).cancel(NOTIFICATION)
        com.pdfreader.app.widget.FridayWidget.refresh(ctx)
    }

    /** "5 Fridays in a row", or empty when there is no row to speak of. */
    fun streakText(ctx: Context): String {
        val n = streak(ctx)
        return if (n < 2) "" else com.pdfreader.app.ui.base.L.t("$n Fridays in a row", when {
            n == 2 -> "جمعتان متتاليتان"
            n <= 10 -> "$n جمع متتالية"
            else -> "$n جمعة متتالية"
        })
    }
}
