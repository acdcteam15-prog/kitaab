package com.pdfreader.app.prayer

import java.time.LocalDate

/**
 * Ramadan mode: the fast's two ends (imsak a few minutes before Fajr, iftar at Maghrib), a live countdown to whichever comes next,
 * and reminders for suhoor and imsak. Automatic from the Hijri date, or switched on or off by hand. Pure logic, no Android.
 */
object Ramadan {
    const val AUTO = 0; const val ON = 1; const val OFF = 2
    private const val MINUTE = 60_000L

    fun active(mode: Int, date: LocalDate, hijriShift: Int): Boolean = when (mode) {
        ON -> true
        OFF -> false
        else -> PrayerHijri.of(date, hijriShift).month == 9
    }

    /** Hijri day of Ramadan (1..30) when [date] falls in it, else null. */
    fun dayOfRamadan(date: LocalDate, hijriShift: Int): Int? =
        PrayerHijri.of(date, hijriShift).let { if (it.month == 9) it.day else null }

    fun imsakMillis(day: DayTimes, imsakMinutes: Int): Long = day.millis(Prayer.FAJR) - imsakMinutes * MINUTE
    fun iftarMillis(day: DayTimes): Long = day.millis(Prayer.MAGHRIB)

    /** Where the day stands. [target] is the next end of the fast, [start] the one before it, [fasting] true between imsak and iftar. */
    class Phase(val fasting: Boolean, val target: Long, val start: Long)

    fun phase(s: PrayerSetup, imsakMinutes: Int, now: Long): Phase {
        val d = LocalDate.now(s.zone)
        val today = PrayerCalc.day(d, s)
        val imsak = imsakMillis(today, imsakMinutes)
        val iftar = iftarMillis(today)
        return when {
            now < imsak -> Phase(false, imsak, iftarMillis(PrayerCalc.day(d.minusDays(1), s)))
            now < iftar -> Phase(true, iftar, imsak)
            else -> Phase(false, imsakMillis(PrayerCalc.day(d.plusDays(1), s), imsakMinutes), iftar)
        }
    }
}
