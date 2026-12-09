package com.pdfreader.app.prayer

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.tan

/** The six times of a day, in the order they are stored and shown. */
enum class Prayer(val ar: String, val isPrayer: Boolean) {
    FAJR("الفجر", true), SUNRISE("الشروق", false), DHUHR("الظهر", true), ASR("العصر", true), MAGHRIB("المغرب", true), ISHA("العشاء", true);

    /** The name in the app language. */
    val label: String get() = if (com.pdfreader.app.ui.base.L.isAr()) ar else when (this) {
        FAJR -> "Fajr"; SUNRISE -> "Sunrise"; DHUHR -> "Dhuhr"; ASR -> "Asr"; MAGHRIB -> "Maghrib"; ISHA -> "Isha"
    }
}

/**
 * A calculation method: the sun's angle below the horizon for Fajr and Isha (or Isha a fixed time after Maghrib), and the small
 * per-time minute offsets a country's official table adds. [offsets] follows [Prayer] order.
 */
class PrayerMethod(
    val id: String, val arName: String, val fajr: Double, val isha: Double, val ishaAfterMaghrib: Int, val offsets: IntArray,
    /** How each time is rounded to a minute ([Prayer] order): 0 nearest, 1 down, 2 up. Official tables differ per time. */
    val rounding: IntArray = IntArray(6),
    /** The sun's angle at sunrise (0.833 = standard; an official table may use a different one). */
    val sunriseAngle: Double = 0.833
) {
    val name: String get() = if (com.pdfreader.app.ui.base.L.isAr()) arName else when (id) {
        "uae" -> "UAE (General Authority of Islamic Affairs)"; "mwl" -> "Muslim World League"; "makkah" -> "Umm al-Qura (Makkah)"
        "egypt" -> "Egyptian General Authority of Survey"; "karachi" -> "University of Islamic Sciences, Karachi"; "isna" -> "North America (ISNA)"
        "kuwait" -> "Kuwait"; "qatar" -> "Qatar"; "gulf" -> "Arabian Gulf"; "singapore" -> "Singapore and Malaysia"; "turkey" -> "Turkey (Diyanet)"; else -> arName
    }
}

object PrayerMethods {
    // UAE: the official table (General Authority of Islamic Affairs / Awqaf app), Abu Dhabi. Fitted so the six times of
    // 7, 9, 11 and 13 December 2026 match the table exactly: 05:32 06:50 12:16 15:15 17:37 18:55 / 05:33 06:51 12:17 15:15 17:38 18:56 /
    // 05:34 06:52 12:18 15:16 17:38 18:57 / 05:35 06:54 12:19 15:16 17:39 18:57. Other months can be tuned with the calibration in the settings.
    val uae = PrayerMethod("uae", "الإمارات (الهيئة العامة للشؤون الإسلامية)", 18.2, 18.2, 0, intArrayOf(0, -4, 2, 0, 3, 0),
        rounding = intArrayOf(0, 0, 0, 2, 0, 1), sunriseAngle = 0.75)
    val mwl = PrayerMethod("mwl", "رابطة العالم الإسلامي", 18.0, 17.0, 0, intArrayOf(0, 0, 0, 0, 0, 0))
    val makkah = PrayerMethod("makkah", "أم القرى (مكة المكرمة)", 18.5, 0.0, 90, intArrayOf(0, 0, 0, 0, 0, 0))
    val egypt = PrayerMethod("egypt", "الهيئة المصرية العامة للمساحة", 19.5, 17.5, 0, intArrayOf(0, 0, 0, 0, 0, 0))
    val karachi = PrayerMethod("karachi", "جامعة العلوم الإسلامية، كراتشي", 18.0, 18.0, 0, intArrayOf(0, 0, 0, 0, 0, 0))
    val isna = PrayerMethod("isna", "أمريكا الشمالية (ISNA)", 15.0, 15.0, 0, intArrayOf(0, 0, 0, 0, 0, 0))
    val kuwait = PrayerMethod("kuwait", "الكويت", 18.0, 17.5, 0, intArrayOf(0, 0, 0, 0, 0, 0))
    val qatar = PrayerMethod("qatar", "قطر", 18.0, 0.0, 90, intArrayOf(0, 0, 0, 0, 0, 0))
    val gulf = PrayerMethod("gulf", "الخليج العربي", 19.5, 0.0, 90, intArrayOf(0, 0, 0, 0, 0, 0))
    val singapore = PrayerMethod("singapore", "سنغافورة وماليزيا", 20.0, 18.0, 0, intArrayOf(0, 0, 0, 0, 0, 0))
    val turkey = PrayerMethod("turkey", "تركيا (ديانت)", 18.0, 17.0, 0, intArrayOf(0, -7, 5, 4, 7, 0))
    val all = listOf(uae, mwl, makkah, egypt, karachi, isna, kuwait, qatar, gulf, singapore, turkey)
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: uae
}

/** Where, and how to calculate. [adjust] is the user's own minutes per time (on top of the method's), same order as [Prayer]. */
class PrayerSetup(
    val lat: Double, val lng: Double, val tzId: String,
    val methodId: String = "uae", val hanafi: Boolean = false,
    val adjust: IntArray = IntArray(6), val hijriShift: Int = 0
) {
    val zone: ZoneId get() = runCatching { ZoneId.of(tzId) }.getOrDefault(ZoneId.systemDefault())
}

/** The six times of one date as minutes after local midnight, plus the night markers. */
class DayTimes(val date: LocalDate, val minutes: IntArray, val zone: ZoneId) {
    fun minute(p: Prayer) = minutes[p.ordinal]
    fun millis(p: Prayer): Long = date.atStartOfDay(zone).plusMinutes(minutes[p.ordinal].toLong()).toInstant().toEpochMilli()
    fun clock(p: Prayer): String = PrayerCalc.clock(minutes[p.ordinal])
}

object PrayerCalc {
    const val KAABA_LAT = 21.4225
    const val KAABA_LNG = 39.8262

    fun clock(minuteOfDay: Int): String {
        val m = ((minuteOfDay % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    private fun rad(x: Double) = Math.toRadians(x)
    private fun deg(x: Double) = Math.toDegrees(x)
    private fun fix(a: Double, b: Double) = a - b * floor(a / b)

    private fun julian(y: Int, m: Int, d: Int): Double {
        var yy = y; var mm = m
        if (mm <= 2) { yy -= 1; mm += 12 }
        val a = yy / 100; val b = 2 - a + a / 4
        return floor(365.25 * (yy + 4716)) + floor(30.6001 * (mm + 1)) + d + b - 1524.5
    }

    /** Sun declination (degrees) and equation of time (hours) at a Julian day. */
    private fun sun(jd: Double): Pair<Double, Double> {
        val dd = jd - 2451545.0
        val g = fix(357.529 + 0.98560028 * dd, 360.0)
        val q = fix(280.459 + 0.98564736 * dd, 360.0)
        val l = fix(q + 1.915 * sin(rad(g)) + 0.020 * sin(rad(2 * g)), 360.0)
        val e = 23.439 - 0.00000036 * dd
        var ra = deg(atan2(cos(rad(e)) * sin(rad(l)), cos(rad(l)))) / 15.0
        ra = fix(ra, 24.0)
        val dec = deg(asin(sin(rad(e)) * sin(rad(l))))
        var eq = q / 15.0 - ra
        eq -= 24.0 * round(eq / 24.0)
        return dec to eq
    }

    /** Hours from solar noon to the moment the sun is [angle] degrees below the horizon (negative angle = above), NaN if it never is. */
    private fun hourAngle(angle: Double, dec: Double, lat: Double): Double {
        val v = (-sin(rad(angle)) - sin(rad(dec)) * sin(rad(lat))) / (cos(rad(dec)) * cos(rad(lat)))
        return if (v < -1.0 || v > 1.0) Double.NaN else deg(acos(v)) / 15.0
    }

    /** Times of [date] as hours (unrounded, before any offsets), in the zone's local time. */
    private fun rawHours(date: LocalDate, s: PrayerSetup, m: PrayerMethod): DoubleArray {
        val tz = s.zone.rules.getOffset(date.atTime(12, 0).atZone(s.zone).toInstant()).totalSeconds / 3600.0
        val jd = julian(date.year, date.monthValue, date.dayOfMonth) - s.lng / 360.0
        val (decN, eq) = sun(jd + 0.5)
        val noon = 12.0 + tz - s.lng / 15.0 - eq
        fun dec(h: Double) = sun(jd + h / 24.0).first
        val asrDec = dec(15.0)
        val factor = if (s.hanafi) 2.0 else 1.0
        val asrAngle = -deg(atan(1.0 / (factor + tan(rad(abs(s.lat - asrDec))))))
        val fajrT = hourAngle(m.fajr, dec(5.0), s.lat)
        val sunriseT = hourAngle(m.sunriseAngle, dec(6.0), s.lat)
        val asrT = hourAngle(asrAngle, asrDec, s.lat)
        val sunsetT = hourAngle(0.833, dec(18.0), s.lat)
        val ishaT = if (m.ishaAfterMaghrib > 0) Double.NaN else hourAngle(m.isha, dec(19.0), s.lat)
        val r = DoubleArray(6)
        r[Prayer.DHUHR.ordinal] = noon
        r[Prayer.SUNRISE.ordinal] = if (sunriseT.isNaN()) noon - 6.0 else noon - sunriseT
        r[Prayer.MAGHRIB.ordinal] = if (sunsetT.isNaN()) noon + 6.0 else noon + sunsetT
        r[Prayer.ASR.ordinal] = if (asrT.isNaN()) noon + 3.5 else noon + asrT
        val night = 24.0 - (r[Prayer.MAGHRIB.ordinal] - r[Prayer.SUNRISE.ordinal])
        // Far north or south the sun may not reach the angle: take the matching share of the night instead (angle / 60)
        r[Prayer.FAJR.ordinal] = if (fajrT.isNaN()) r[Prayer.SUNRISE.ordinal] - night * m.fajr / 60.0 else noon - fajrT
        r[Prayer.ISHA.ordinal] = when {
            m.ishaAfterMaghrib > 0 -> r[Prayer.MAGHRIB.ordinal] + m.ishaAfterMaghrib / 60.0
            ishaT.isNaN() -> r[Prayer.MAGHRIB.ordinal] + night * m.isha / 60.0
            else -> noon + ishaT
        }
        return r
    }

    /** The day's times, rounded to the nearest minute, with the method's offsets and the user's own minutes added. */
    fun day(date: LocalDate, s: PrayerSetup): DayTimes {
        val m = PrayerMethods.byId(s.methodId)
        val raw = rawHours(date, s, m)
        val out = IntArray(6) { i ->
            val x = raw[i] * 60.0
            val base = when (m.rounding[i]) { 1 -> floor(x).toInt(); 2 -> kotlin.math.ceil(x).toInt(); else -> floor(x + 0.5).toInt() }
            base + m.offsets[i] + (s.adjust.getOrElse(i) { 0 })
        }
        return DayTimes(date, out, s.zone)
    }

    /** Raw minute (no offsets at all) of each time, used to calibrate against a printed table. */
    fun rawMinutes(date: LocalDate, s: PrayerSetup): IntArray {
        val m = PrayerMethods.byId(s.methodId)
        val raw = rawHours(date, s, m)
        return IntArray(6) { floor(raw[it] * 60.0 + 0.5).toInt() }
    }

    /** Offsets (minutes, [Prayer] order) that make this method read [target] on [date]; [target] entries are minutes of day. */
    fun calibrate(date: LocalDate, s: PrayerSetup, target: IntArray): IntArray {
        val raw = rawMinutes(date, s)
        return IntArray(6) { target[it] - raw[it] }
    }

    /** Midnight (between Maghrib and tomorrow's Fajr) and the start of the last third of the night, as minutes after midnight of [today]. */
    fun night(today: DayTimes, tomorrow: DayTimes): Pair<Int, Int> {
        val mag = today.minute(Prayer.MAGHRIB)
        val fajr = tomorrow.minute(Prayer.FAJR) + 1440
        val len = fajr - mag
        return (mag + len / 2) to (mag + len * 2 / 3)
    }

    /** Compass bearing (degrees from north, clockwise) to the Kaaba. */
    fun qibla(lat: Double, lng: Double): Double {
        val p1 = rad(lat); val p2 = rad(KAABA_LAT); val dl = rad(KAABA_LNG - lng)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return fix(deg(atan2(y, x)), 360.0)
    }

    /** Distance to the Kaaba in km (great circle). */
    fun kaabaKm(lat: Double, lng: Double): Double {
        val p1 = rad(lat); val p2 = rad(KAABA_LAT); val dl = rad(KAABA_LNG - lng)
        val c = acos((sin(p1) * sin(p2) + cos(p1) * cos(p2) * cos(dl)).coerceIn(-1.0, 1.0))
        return c * 6371.0
    }
}
