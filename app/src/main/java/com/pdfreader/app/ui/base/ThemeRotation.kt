package com.pdfreader.app.ui.base

import java.time.DayOfWeek
import java.time.LocalDate

/** Which look a day has. Pure logic, no Android, so it is unit-tested. */
object ThemeRotation {

    /** A day with a fixed look. [pattern] null = the person's own background pattern. */
    enum class Occasion(val theme: String, val accent: String, val pattern: String?, val en: String, val ar: String) {
        EID_FITR("coral", "gold", "stars", "Eid al-Fitr", "عيد الفطر"),
        EID_ADHA("turquoise", "gold", "stars", "Eid al-Adha", "عيد الأضحى"),
        NATIONAL("forest", "red", null, "National Day", "اليوم الوطني"),
        RAMADAN("midnight", "gold", "stars", "Ramadan", "رمضان"),
        FRIDAY("emerald", "gold", null, "Friday", "الجمعة")
    }

    /** The special day of [date], or null. Eid comes before National Day, then Ramadan, then Friday. */
    fun occasion(date: LocalDate, hijriMonth: Int, hijriDay: Int, ramadan: Boolean, inUae: Boolean): Occasion? = when {
        hijriMonth == 10 && hijriDay in 1..3 -> Occasion.EID_FITR
        hijriMonth == 12 && hijriDay in 10..13 -> Occasion.EID_ADHA
        inUae && date.monthValue == 12 && date.dayOfMonth in 2..3 -> Occasion.NATIONAL
        ramadan -> Occasion.RAMADAN
        date.dayOfWeek == DayOfWeek.FRIDAY -> Occasion.FRIDAY
        else -> null
    }

    /**
     * The theme of day number [day] out of [pool]: every theme has one day before any comes again, the order is new in every
     * round, and the same theme never comes two days in a row. The same day always gives the same answer, on every phone.
     */
    fun pick(day: Long, pool: List<String>): String {
        if (pool.size < 3) return pool[Math.floorMod(day, pool.size.toLong()).toInt()]
        val size = pool.size.toLong()
        val round = Math.floorDiv(day, size)
        val order = order(round, pool)
        // only the first two places are ever swapped, so the last place of a round is always that of its own shuffle
        if (order[0] == order(round - 1, pool).last()) java.util.Collections.swap(order, 0, 1)
        return order[Math.floorMod(day, size).toInt()]
    }

    private fun order(round: Long, pool: List<String>): MutableList<String> =
        pool.toMutableList().also { java.util.Collections.shuffle(it, java.util.Random(round * -7046029254386353131L)) }
}
