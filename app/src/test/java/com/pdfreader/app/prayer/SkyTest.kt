package com.pdfreader.app.prayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sun and the moon over Abu Dhabi, against the figures of an astronomy library (PyEphem, geometric, without refraction). */
class SkyTest {
    private fun check(at: Long, sunAz: Double, sunAlt: Double, moonAz: Double, moonAlt: Double, light: Double) {
        val s = Sky.sun(at, 24.45, 54.38); val m = Sky.moon(at, 24.45, 54.38)
        assertEquals(sunAz, s.azimuth, 0.1); assertEquals(sunAlt, s.altitude, 0.1)
        assertEquals(moonAz, m.azimuth, 0.6); assertEquals(moonAlt, m.altitude, 0.6)
        assertEquals(light, Sky.moonLight(at), 0.02)
    }

    @Test fun places() {
        check(1798434000000L, 130.025, 21.286, 270.383, 20.400, 0.769)
        check(1800000000000L, 169.729, 43.757, 81.015, 6.911, 0.446)
        check(1780000000000L, 2.216, -43.958, 218.035, 36.008, 0.942)
        check(1790000500000L, 271.133, -1.174, 145.274, 32.983, 0.750)
    }

    @Test fun belowTheHorizon() {
        assertTrue(Sky.sun(1800000000000L, 24.45, 54.38).up)
        assertTrue(!Sky.sun(1780000000000L, 24.45, 54.38).up)
    }
}
