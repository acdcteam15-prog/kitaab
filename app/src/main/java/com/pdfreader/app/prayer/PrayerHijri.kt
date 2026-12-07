package com.pdfreader.app.prayer

import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField

/** Hijri date (Umm al-Qura calendar from the platform), with a day shift the user can set, and Arabic names. */
object PrayerHijri {
    val months = listOf("محرم", "صفر", "ربيع الأول", "ربيع الآخر", "جمادى الأولى", "جمادى الآخرة", "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة")
    val weekdays = listOf("الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")   // java.time: Monday = 1
    val gregorianMonths = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")

    class Hijri(val year: Int, val month: Int, val day: Int)

    fun of(date: LocalDate, shift: Int = 0): Hijri {
        val h = HijrahDate.from(date.plusDays(shift.toLong()))
        return Hijri(h.get(ChronoField.YEAR), h.get(ChronoField.MONTH_OF_YEAR), h.get(ChronoField.DAY_OF_MONTH))
    }

    private fun ar(n: Int) = n.toString().map { if (it in '0'..'9') ('٠' + (it - '0')) else it }.joinToString("")

    fun hijriText(date: LocalDate, shift: Int = 0): String {
        val h = of(date, shift)
        return "${ar(h.day)} ${months[h.month - 1]} ${ar(h.year)} هـ"
    }

    fun gregorianText(date: LocalDate): String = "${weekdays[date.dayOfWeek.value - 1]} ${ar(date.dayOfMonth)} ${gregorianMonths[date.monthValue - 1]} ${ar(date.year)}"
}
