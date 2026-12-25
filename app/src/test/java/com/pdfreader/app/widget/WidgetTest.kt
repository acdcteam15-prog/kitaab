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
}
