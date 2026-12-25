package com.pdfreader.app.widget

import com.pdfreader.app.prayer.PrayerHijri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WidgetTest {
    /** Every day of six years: what comes next is really Ramadan or an Eid, and never further away than it can be. */
    @Test fun hijriNext() {
        var d = LocalDate.of(2025, 1, 1)
        while (d.year < 2031) {
            for (shift in -1..1) {
                val n = HijriNext.of(d, shift)!!
                val h = PrayerHijri.of(d.plusDays(n.days.toLong()), shift)
                assertTrue("$d", listOf(9 to 1, 10 to 1, 12 to 10).contains(h.month to h.day))
                assertTrue("$d ${n.days}", n.days <= 270)
            }
            d = d.plusDays(1)
        }
        assertEquals(45, HijriNext.of(LocalDate.of(2026, 12, 25), 0)!!.days)
        assertEquals(44, HijriNext.of(LocalDate.of(2026, 12, 25), 1)!!.days)
    }

    /** The letters follow the smaller side of the widget, within limits. */
    @Test fun zoom() {
        assertEquals(1f, WidgetBox(1, 150, 150, 150, 150).zoom, 0.001f)
        assertEquals(1f, WidgetBox(1, 400, 150, 150, 150).zoom, 0.001f)
        assertEquals(0.74f, WidgetBox(1, 60, 60, 150, 150).zoom, 0.001f)
        assertEquals(1.7f, WidgetBox(1, 900, 900, 150, 150).zoom, 0.001f)
    }

    /** Monday and Thursday, the white days, and never on a day when fasting is not allowed. */
    @Test fun sunnahFast() {
        val f = com.pdfreader.app.prayer.SunnahFast
        assertEquals(com.pdfreader.app.prayer.SunnahFast.Kind.MONDAY, f.of(LocalDate.of(2026, 12, 28), 0))
        assertEquals(null, f.of(LocalDate.of(2026, 12, 25), 0))
        var d = LocalDate.of(2026, 1, 1)
        while (d.year < 2030) {
            val h = PrayerHijri.of(d, 0); val k = f.of(d, 0)
            if (h.month == 9 || (h.month == 10 && h.day == 1) || (h.month == 12 && h.day in 10..13)) assertEquals("$d", null, k)
            else if (h.day in 13..15) assertEquals("$d", com.pdfreader.app.prayer.SunnahFast.Kind.WHITE, k)
            d = d.plusDays(1)
        }
    }

    /** 7 days of 100 ayat, 1000 left: ten more days. */
    @Test fun khatmaForecast() {
        val st = com.pdfreader.app.quran.QuranState()
        val today = 20000L
        st.khatma = com.pdfreader.app.quran.Khatma(startDay = today - 30, pos = com.pdfreader.app.quran.QuranIndex.TOTAL - 1000)
        assertEquals(null, com.pdfreader.app.quran.QuranStats.finishDay(st, today))
        for (d in today - 6..today) st.wird[d.toString()] = 100
        assertEquals(today + 10, com.pdfreader.app.quran.QuranStats.finishDay(st, today))
    }
}
