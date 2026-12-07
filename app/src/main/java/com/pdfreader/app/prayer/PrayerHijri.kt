package com.pdfreader.app.prayer

import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField

/** Hijri date (Umm al-Qura calendar from the platform), with a day shift the user can set, and Arabic names. */
object PrayerHijri {
    private val monthsAr = listOf("محرم", "صفر", "ربيع الأول", "ربيع الآخر", "جمادى الأولى", "جمادى الآخرة", "رجب", "شعبان", "رمضان", "شوال", "ذو القعدة", "ذو الحجة")
    private val weekdaysAr = listOf("الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")   // java.time: Monday = 1
    private val gregorianAr = listOf("يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر")

    private val monthsEn = listOf("Muharram", "Safar", "Rabi' al-awwal", "Rabi' al-thani", "Jumada al-awwal", "Jumada al-thani", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah")
    private val weekdaysEn = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    private val gregorianEn = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    val months: List<String> get() = if (com.pdfreader.app.ui.base.L.isAr()) monthsAr else monthsEn
    val weekdays: List<String> get() = if (com.pdfreader.app.ui.base.L.isAr()) weekdaysAr else weekdaysEn
    val gregorianMonths: List<String> get() = if (com.pdfreader.app.ui.base.L.isAr()) gregorianAr else gregorianEn

    class Hijri(val year: Int, val month: Int, val day: Int)

    fun of(date: LocalDate, shift: Int = 0): Hijri {
        val h = HijrahDate.from(date.plusDays(shift.toLong()))
        return Hijri(h.get(ChronoField.YEAR), h.get(ChronoField.MONTH_OF_YEAR), h.get(ChronoField.DAY_OF_MONTH))
    }

    private fun ar(n: Int) = if (!com.pdfreader.app.ui.base.L.isAr()) n.toString() else n.toString().map { if (it in '0'..'9') ('٠' + (it - '0')) else it }.joinToString("")

    fun hijriText(date: LocalDate, shift: Int = 0): String {
        val h = of(date, shift)
        return "${ar(h.day)} ${months[h.month - 1]} ${ar(h.year)}" + com.pdfreader.app.ui.base.L.t(" AH", " هـ")
    }

    fun gregorianText(date: LocalDate): String = "${weekdays[date.dayOfWeek.value - 1]} ${ar(date.dayOfMonth)} ${gregorianMonths[date.monthValue - 1]} ${ar(date.year)}"
}
