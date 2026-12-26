package com.pdfreader.app

import com.pdfreader.app.ui.base.ThemeRotation
import com.pdfreader.app.ui.base.ThemeRotation.Occasion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ThemeRotationTest {
    private val pool = (1..20).map { "t$it" }

    @Test fun everyThemeOncePerRound() {
        for (round in -3L..50L) assertEquals(pool.toSet(), (0 until 20).map { ThemeRotation.pick(round * 20 + it, pool) }.toSet())
    }

    @Test fun neverTwoDaysInARow() {
        for (size in 2..20) for (day in 0L..2000L) assertNotEquals(ThemeRotation.pick(day, pool.take(size)), ThemeRotation.pick(day + 1, pool.take(size)))
    }

    @Test fun sameDaySameTheme() = assertEquals(ThemeRotation.pick(20814, pool), ThemeRotation.pick(20814, pool))

    @Test fun specialDays() {
        val friday = LocalDate.of(2027, 1, 1)
        assertEquals(Occasion.FRIDAY, ThemeRotation.occasion(friday, 7, 23, false, true))
        assertEquals(Occasion.RAMADAN, ThemeRotation.occasion(friday, 9, 5, true, true))
        assertEquals(Occasion.EID_FITR, ThemeRotation.occasion(friday, 10, 1, false, true))
        assertEquals(Occasion.EID_ADHA, ThemeRotation.occasion(friday, 12, 10, false, true))
        assertEquals(Occasion.NATIONAL, ThemeRotation.occasion(LocalDate.of(2026, 12, 2), 6, 22, false, true))
        assertNull(ThemeRotation.occasion(LocalDate.of(2026, 12, 2), 6, 22, false, false))
        assertNull(ThemeRotation.occasion(LocalDate.of(2026, 12, 26), 7, 17, false, true))
    }
}
