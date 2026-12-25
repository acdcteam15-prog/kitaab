package com.pdfreader.app.quran

import org.junit.Assert.assertEquals
import org.junit.Test

class WeekAndFridayTest {
    private val friday = 20_447L          // the days are only counted in sevens from here

    @Test fun rowOfFridays() {
        val f = friday
        assertEquals(0, KahfProgress.streakOf(emptySet(), f))
        assertEquals(1, KahfProgress.streakOf(setOf(f), f))
        assertEquals(3, KahfProgress.streakOf(setOf(f, f - 7, f - 14), f))
        assertEquals("not marked yet this week: the row goes on", 2, KahfProgress.streakOf(setOf(f - 7, f - 14), f))
        assertEquals("a missed Friday ends it", 1, KahfProgress.streakOf(setOf(f, f - 14, f - 21), f))
        assertEquals(0, KahfProgress.streakOf(setOf(f - 14), f))
    }

    @Test fun fridayOfTheWeek() {
        val fri = java.time.LocalDate.of(2026, 12, 25)
        assertEquals(fri, KahfProgress.friday(fri))
        assertEquals(fri, KahfProgress.friday(fri.minusDays(1)))
        assertEquals(fri.plusDays(7), KahfProgress.friday(fri.plusDays(1)))
        assertEquals(true, KahfProgress.counting(fri, java.time.LocalTime.of(0, 5)))
        assertEquals(false, KahfProgress.counting(fri.minusDays(1), java.time.LocalTime.of(17, 59)))
        assertEquals(true, KahfProgress.counting(fri.minusDays(1), java.time.LocalTime.of(18, 0)))
        assertEquals(false, KahfProgress.counting(fri.plusDays(1), java.time.LocalTime.NOON))
    }

    @Test fun weekOfReading() {
        val st = QuranState()
        st.readSecs["100"] = 30; st.readSecs["98"] = 600; st.readSecs["93"] = 9_999
        st.wird["98"] = 40
        val w = QuranStats.week(st, 100)
        assertEquals(7, w.size)
        assertEquals((94L..100L).toList(), w.map { it.day })
        assertEquals(listOf(0, 0, 0, 0, 10, 0, 1), w.map { it.minutes })
        assertEquals(40, w[4].ayat)
    }
}
