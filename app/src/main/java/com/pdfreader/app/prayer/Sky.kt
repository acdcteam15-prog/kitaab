package com.pdfreader.app.prayer

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Where the sun and the moon stand in the sky (pure Kotlin, unit-tested). The Qibla compass draws both, so the person can check
 * the phone's compass with the real sky. The error is under a tenth of a degree for the sun and about half a degree for the moon.
 */
object Sky {
    /** [azimuth]: degrees from north, clockwise. [altitude]: degrees above the horizon (negative = below it). */
    class Place(val azimuth: Double, val altitude: Double) { val up: Boolean get() = altitude > -0.5 }

    private fun rad(x: Double) = Math.toRadians(x)
    private fun deg(x: Double) = Math.toDegrees(x)
    private fun turn(a: Double) = a - 360.0 * floor(a / 360.0)

    /** Days since 1 January 2000, 12:00 UT. */
    private fun days(millis: Long) = millis / 86_400_000.0 - 10957.5

    fun sun(millis: Long, lat: Double, lng: Double): Place {
        val d = days(millis)
        return place(d, sunLongitude(d), 0.0, lat, lng, 0.0)
    }

    private fun sunLongitude(d: Double): Double {
        val g = rad(turn(357.529 + 0.98560028 * d))
        return turn(280.459 + 0.98564736 * d + 1.915 * sin(g) + 0.020 * sin(2 * g))
    }

    fun moon(millis: Long, lat: Double, lng: Double): Place {
        val d = days(millis)
        val m = moonAt(d)
        return place(d, m[0], m[1], lat, lng, m[2])
    }

    /** The lit part of the moon, 0 (new) to 1 (full). */
    fun moonLight(millis: Long): Double {
        val d = days(millis); val m = moonAt(d)
        return (1 - cos(rad(m[0] - sunLongitude(d))) * cos(rad(m[1]))) / 2
    }

    /** Ecliptic longitude, latitude and parallax of the moon, in degrees (the main terms of the lunar theory). */
    private fun moonAt(d: Double): DoubleArray {
        val l = 218.316 + 13.176396 * d
        val m = rad(134.963 + 13.064993 * d)          // the moon's anomaly
        val f = rad(93.272 + 13.229350 * d)           // distance from the node
        val e = rad(297.850 + 12.190749 * d)          // elongation
        val s = rad(357.529 + 0.98560028 * d)         // the sun's anomaly
        val lon = l + 6.289 * sin(m) + 1.274 * sin(2 * e - m) + 0.658 * sin(2 * e) + 0.214 * sin(2 * m) -
            0.186 * sin(s) - 0.114 * sin(2 * f) + 0.059 * sin(2 * e - 2 * m) + 0.057 * sin(2 * e - s - m) + 0.053 * sin(2 * e + m) + 0.046 * sin(2 * e - s) -
            0.041 * sin(s - m) - 0.035 * sin(e) - 0.030 * sin(s + m)
        val lat = 5.128 * sin(f) + 0.281 * sin(m + f) + 0.278 * sin(m - f) + 0.173 * sin(2 * e - f) + 0.055 * sin(2 * e - m + f) + 0.046 * sin(2 * e - m - f)
        val parallax = 0.9508 + 0.0518 * cos(m) + 0.0095 * cos(2 * e - m) + 0.0078 * cos(2 * e)
        return doubleArrayOf(turn(lon), lat, parallax)
    }

    private fun place(d: Double, lonDeg: Double, latDeg: Double, lat: Double, lng: Double, parallax: Double): Place {
        val tilt = rad(23.439 - 0.00000036 * d)
        val lon = rad(lonDeg); val b = rad(latDeg)
        val ra = atan2(sin(lon) * cos(tilt) - tan(b) * sin(tilt), cos(lon))
        val dec = asin(sin(b) * cos(tilt) + cos(b) * sin(tilt) * sin(lon))
        val hour = rad(turn(280.46061837 + 360.98564736629 * d + lng)) - ra
        val p = rad(lat)
        val alt = asin(sin(p) * sin(dec) + cos(p) * cos(dec) * cos(hour))
        val az = atan2(-sin(hour), tan(dec) * cos(p) - sin(p) * cos(hour))
        return Place(turn(deg(az)), deg(alt) - parallax * cos(alt))
    }
}
