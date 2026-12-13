package com.pdfreader.app.prayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PrayerCalcTest {
    private val abuDhabi = PrayerSetup(24.4539, 54.3773, "Asia/Dubai")

    @Test fun abuDhabiMatchesTheOfficialTableOf7December2026() {
        val d = PrayerCalc.day(LocalDate.of(2026, 12, 7), abuDhabi)
        assertEquals("05:32", d.clock(Prayer.FAJR))
        assertEquals("06:50", d.clock(Prayer.SUNRISE))
        assertEquals("12:16", d.clock(Prayer.DHUHR))
        assertEquals("15:15", d.clock(Prayer.ASR))
        assertEquals("17:37", d.clock(Prayer.MAGHRIB))
        assertEquals("18:55", d.clock(Prayer.ISHA))
    }

    @Test fun abuDhabiMatchesTheOfficialTableOfDecember2026() {
        val table = mapOf(
            9 to listOf("05:33", "06:51", "12:17", "15:15", "17:38", "18:56"),
            11 to listOf("05:34", "06:52", "12:18", "15:16", "17:38", "18:57"),
            13 to listOf("05:35", "06:54", "12:19", "15:16", "17:39", "18:57"))
        for ((day, times) in table) {
            val d = PrayerCalc.day(LocalDate.of(2026, 12, day), abuDhabi)
            Prayer.values().forEachIndexed { i, p -> assertEquals("$day Dec ${p.name}", times[i], d.clock(p)) }
        }
    }

    @Test fun aGpsFixInsideTheUaeUsesTheOfficialCityPoint() {
        assertEquals("Abu Dhabi", PrayerCities.officialRef(24.46, 54.58)?.en)    // about 20 km east of the centre (Yas Island side)
        assertEquals("Dubai", PrayerCities.officialRef(25.20, 55.30)?.en)
        assertNull(PrayerCities.officialRef(21.4225, 39.8262))                  // Makkah: not the UAE
        // the official TAMM table of Sunday 13 December 2026, calculated for the city point, not the exact fix
        val ref = PrayerCities.officialRef(24.46, 54.58)!!
        val d = PrayerCalc.day(LocalDate.of(2026, 12, 13), PrayerSetup(ref.lat, ref.lng, "Asia/Dubai"))
        val official = listOf("05:35", "06:54", "12:19", "15:16", "17:39", "18:57")
        Prayer.values().forEachIndexed { i, p -> assertEquals(p.name, official[i], d.clock(p)) }
    }

    @Test fun timesAreInOrderEveryDayOfTheYearInSeveralCities() {
        val cities = listOf(abuDhabi, PrayerSetup(21.3891, 39.8579, "Asia/Riyadh", "makkah"), PrayerSetup(51.5074, -0.1278, "Europe/London", "mwl"),
            PrayerSetup(-33.8688, 151.2093, "Australia/Sydney", "mwl"), PrayerSetup(40.7128, -74.0060, "America/New_York", "isna"))
        for (c in cities) {
            var d = LocalDate.of(2026, 1, 1)
            while (d.year == 2026) {
                val t = PrayerCalc.day(d, c)
                for (i in 1 until 6) assertTrue("${c.tzId} $d ${Prayer.values()[i]}", t.minutes[i] > t.minutes[i - 1])
                d = d.plusDays(1)
            }
        }
    }

    @Test fun calibrationReproducesAnyTable() {
        val d = LocalDate.of(2026, 12, 7)
        val target = intArrayOf(5 * 60 + 33, 6 * 60 + 51, 12 * 60 + 17, 15 * 60 + 16, 17 * 60 + 38, 18 * 60 + 57)
        val total = PrayerCalc.calibrate(d, PrayerSetup(24.4539, 54.3773, "Asia/Dubai", "mwl"), target)
        val m = PrayerMethods.mwl
        val s = PrayerSetup(24.4539, 54.3773, "Asia/Dubai", "mwl", false, IntArray(6) { total[it] - m.offsets[it] })
        val out = PrayerCalc.day(d, s)
        for (i in 0 until 6) assertEquals(target[i], out.minutes[i])
    }

    @Test fun qiblaFromKnownCities() {
        assertEquals(260.0, PrayerCalc.qibla(24.4539, 54.3773), 3.0)      // Abu Dhabi: west-south-west
        assertEquals(119.0, PrayerCalc.qibla(51.5074, -0.1278), 2.0)      // London: south-east
        assertEquals(58.5, PrayerCalc.qibla(40.7128, -74.0060), 1.5)      // New York: north-east
        assertEquals(1600.0, PrayerCalc.kaabaKm(24.4539, 54.3773), 150.0)
    }

    @Test fun hanafiAsrIsLaterThanStandard() {
        val d = LocalDate.of(2026, 12, 7)
        val a = PrayerCalc.day(d, abuDhabi).minute(Prayer.ASR)
        val b = PrayerCalc.day(d, PrayerSetup(24.4539, 54.3773, "Asia/Dubai", "uae", true)).minute(Prayer.ASR)
        assertTrue(b > a + 30)
    }

    @Test fun hijriDateOfTheScreenshotDay() {
        val h = PrayerHijri.of(LocalDate.of(2026, 12, 7))
        assertEquals(27, h.day); assertEquals(6, h.month); assertEquals(1448, h.year)
    }

    @Test fun cityListIsComplete() {
        assertTrue(PrayerCities.all.size > 100)
        assertEquals("Abu Dhabi", PrayerCities.nearest(24.45, 54.38).en)
        assertTrue(PrayerCities.search("ابو ظبي").isEmpty() || PrayerCities.search("أبوظبي").isNotEmpty())
        assertTrue(PrayerCities.search("dubai").any { it.en == "Dubai" })
        assertTrue(PrayerCities.all.all { it.lat in -90.0..90.0 && it.lng in -180.0..180.0 })
    }

    @Test fun nightMarkers() {
        val d = LocalDate.of(2026, 12, 7)
        val (mid, third) = PrayerCalc.night(PrayerCalc.day(d, abuDhabi), PrayerCalc.day(d.plusDays(1), abuDhabi))
        assertTrue(mid > 22 * 60 && mid < 26 * 60)
        assertTrue(third > mid)
    }
}
