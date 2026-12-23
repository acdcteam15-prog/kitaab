package com.pdfreader.app.quran

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * How much of Surat Al-Kahf was read for this Friday. Ayat shown in the mushaf count from Thursday 18:00 (Friday night begins
 * at sunset) to the end of Friday. It starts again every week.
 */
object KahfProgress {
    /** Al-Kahf 1..110 as 0-based ayah indexes. */
    const val FIRST = 2140
    const val COUNT = 110

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("kahf", Context.MODE_PRIVATE)

    fun friday(today: LocalDate = LocalDate.now()): LocalDate = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))

    fun counting(today: LocalDate = LocalDate.now(), time: LocalTime = LocalTime.now()): Boolean =
        today.dayOfWeek == DayOfWeek.FRIDAY || (today.dayOfWeek == DayOfWeek.THURSDAY && time.hour >= 18)

    private fun read(ctx: Context): Set<Int> {
        val p = prefs(ctx)
        if (p.getLong("week", 0L) != friday().toEpochDay()) return emptySet()
        return p.getStringSet("read", emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()
    }

    private fun save(ctx: Context, set: Set<Int>) {
        prefs(ctx).edit().putLong("week", friday().toEpochDay()).putStringSet("read", set.map { it.toString() }.toSet()).apply()
    }

    fun ayatRead(ctx: Context): Int = read(ctx).size
    fun done(ctx: Context): Boolean = read(ctx).size >= COUNT

    /** The first ayah not yet read (0-based index in the whole Quran). */
    fun resumeAt(ctx: Context): Int {
        val r = read(ctx)
        return FIRST + ((0 until COUNT).firstOrNull { it !in r } ?: 0)
    }

    /** The mushaf showed the ayat [from]..[to]. Returns true when something new was counted. */
    fun shown(ctx: Context, from: Int, to: Int): Boolean {
        if (!counting()) return false
        val a = maxOf(from, FIRST); val b = minOf(to, FIRST + COUNT - 1)
        if (a > b) return false
        val old = read(ctx)
        val now = old + (a..b).map { it - FIRST }
        if (now.size == old.size) return false
        save(ctx, now)
        return true
    }

    /** The tick on the widget: all of it (read elsewhere), or clear it again. */
    fun toggle(ctx: Context) = save(ctx, if (done(ctx)) emptySet() else (0 until COUNT).toSet())
}
