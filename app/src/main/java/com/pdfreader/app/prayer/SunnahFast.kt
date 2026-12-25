package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L
import java.time.DayOfWeek
import java.time.LocalDate

/** The days whose fast is sunnah. Pure logic. None in Ramadan, and none on the days when fasting is not allowed (the two Eids and 11 to 13 Dhu al-Hijjah). */
object SunnahFast {
    enum class Kind { ARAFAH, ASHURA, TASUA, WHITE, MONDAY, THURSDAY }

    fun of(date: LocalDate, hijriShift: Int): Kind? {
        val h = PrayerHijri.of(date, hijriShift)
        return when {
            h.month == 9 || (h.month == 10 && h.day == 1) || (h.month == 12 && h.day in 10..13) -> null
            h.month == 12 && h.day == 9 -> Kind.ARAFAH
            h.month == 1 && h.day == 10 -> Kind.ASHURA
            h.month == 1 && h.day == 9 -> Kind.TASUA
            h.day in 13..15 -> Kind.WHITE
            date.dayOfWeek == DayOfWeek.MONDAY -> Kind.MONDAY
            date.dayOfWeek == DayOfWeek.THURSDAY -> Kind.THURSDAY
            else -> null
        }
    }

    fun title(k: Kind): String = when (k) {
        Kind.ARAFAH -> L.t("Fast of the day of Arafah", "صيام يوم عرفة")
        Kind.ASHURA -> L.t("Fast of Ashura", "صيام عاشوراء")
        Kind.TASUA -> L.t("Fast of Tasu'a", "صيام تاسوعاء")
        Kind.WHITE -> L.t("Fast of the white days", "صيام الأيام البيض")
        Kind.MONDAY -> L.t("Monday fast", "صيام الاثنين")
        Kind.THURSDAY -> L.t("Thursday fast", "صيام الخميس")
    }
}
