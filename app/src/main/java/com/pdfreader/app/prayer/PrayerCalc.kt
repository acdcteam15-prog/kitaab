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
    val sunriseAngle: Double = 0.833,
    /** True: the sharper NOAA sun position and per-event declination times are used (see [PrayerCalc.rawHoursPrecise]). */
    val precise: Boolean = false,
    /** The sun's angle at sunset (precise methods only; an official table may use more than 0.833). */
    val sunsetAngle: Double = 0.833,
    /** Fractions of a minute added before rounding ([Prayer] order), precise methods only: how the printed table rounds. */
    val shift: DoubleArray = DoubleArray(6)
) {
    val name: String get() = if (com.pdfreader.app.ui.base.L.isAr()) arName else when (id) {
        "uae" -> "UAE (General Authority of Islamic Affairs)"; "mwl" -> "Muslim World League"; "makkah" -> "Umm al-Qura (Makkah)"
        "egypt" -> "Egyptian General Authority of Survey"; "karachi" -> "University of Islamic Sciences, Karachi"; "isna" -> "North America (ISNA)"
        "kuwait" -> "Kuwait"; "qatar" -> "Qatar"; "gulf" -> "Arabian Gulf"; "singapore" -> "Singapore and Malaysia"; "turkey" -> "Turkey (Diyanet)"; else -> arName
    }
}

object PrayerMethods {
    // UAE: the official table (General Authority of Islamic Affairs / Awqaf app), Abu Dhabi area (Musaffah). The sun position is the NOAA
    // algorithm; the angles, the sunrise/sunset angle of 1.6 and the rounding shifts were fitted to 480 days of the printed table
    // (Jan 2026 - Apr 2027): 95% of the 2,900 times match to the minute and the rest are one minute off. Dates the app carries the
    // printed table for are shown exactly (UaeOfficialTable); this formula covers every other date and city.
    val uae = PrayerMethod("uae", "الإمارات (الهيئة العامة للشؤون الإسلامية)", 18.1, 18.2, 0, intArrayOf(0, 0, 0, 0, 0, 0),
        rounding = intArrayOf(1, 1, 1, 1, 1, 1), sunriseAngle = 1.6, precise = true, sunsetAngle = 1.6,
        shift = doubleArrayOf(0.15, 0.75, 3.08, 1.23, 0.04, 0.2))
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

    /** Sun declination (degrees) and equation of time (hours) by the NOAA algorithm, at an absolute Julian day (UT). */
    private fun sunNoaa(jd: Double): Pair<Double, Double> {
        val t = (jd - 2451545.0) / 36525.0
        val l0 = fix(280.46646 + t * (36000.76983 + t * 0.0003032), 360.0)
        val mm = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val e = 0.016708634 - t * (0.000042037 + 0.0000001267 * t)
        val c = sin(rad(mm)) * (1.914602 - t * (0.004817 + 0.000014 * t)) + sin(rad(2 * mm)) * (0.019993 - 0.000101 * t) + sin(rad(3 * mm)) * 0.000289
        val om = 125.04 - 1934.136 * t
        val app = l0 + c - 0.00569 - 0.00478 * sin(rad(om))
        val eps0 = 23.0 + (26.0 + (21.448 - t * (46.815 + t * (0.00059 - t * 0.001813))) / 60.0) / 60.0
        val eps = eps0 + 0.00256 * cos(rad(om))
        val dec = deg(asin(sin(rad(eps)) * sin(rad(app))))
        val y = tan(rad(eps / 2)).let { it * it }
        val eq = 4 * deg(y * sin(2 * rad(l0)) - 2 * e * sin(rad(mm)) + 4 * e * y * sin(rad(mm)) * cos(2 * rad(l0)) - 0.5 * y * y * sin(4 * rad(l0)) - 1.25 * e * e * sin(2 * rad(mm)))
        return dec to eq / 60.0
    }

    /** Hours from solar noon to the moment the sun is [angle] degrees below the horizon (negative angle = above), NaN if it never is. */
    private fun hourAngle(angle: Double, dec: Double, lat: Double): Double {
        val v = (-sin(rad(angle)) - sin(rad(dec)) * sin(rad(lat))) / (cos(rad(dec)) * cos(rad(lat)))
        return if (v < -1.0 || v > 1.0) Double.NaN else deg(acos(v)) / 15.0
    }

    /** The precise variant of [rawHours]: NOAA sun, the declination taken at each event's own hour, sunrise and sunset angle from the method. */
    private fun rawHoursPrecise(date: LocalDate, s: PrayerSetup, m: PrayerMethod): DoubleArray {
        val tz = s.zone.rules.getOffset(date.atTime(12, 0).atZone(s.zone).toInstant()).totalSeconds / 3600.0
        val jd0 = julian(date.year, date.monthValue, date.dayOfMonth)
        fun sunAt(h: Double) = sunNoaa(jd0 + (h - tz) / 24.0)
        val noon = 12.0 + tz - s.lng / 15.0 - sunAt(12.0).second
        fun dec(h: Double) = sunAt(h).first
        val asrDec = dec(15.0)
        val factor = if (s.hanafi) 2.0 else 1.0
        val asrAngle = -deg(atan(1.0 / (factor + tan(rad(abs(s.lat - asrDec))))))
        val fajrT = hourAngle(m.fajr, dec(5.6), s.lat)
        val sunriseT = hourAngle(m.sunriseAngle, dec(6.9), s.lat)
        val asrT = hourAngle(asrAngle, asrDec, s.lat)
        val sunsetT = hourAngle(m.sunsetAngle, dec(17.6), s.lat)
        val ishaT = if (m.ishaAfterMaghrib > 0) Double.NaN else hourAngle(m.isha, dec(18.9), s.lat)
        val r = DoubleArray(6)
        r[Prayer.DHUHR.ordinal] = noon
        r[Prayer.SUNRISE.ordinal] = if (sunriseT.isNaN()) noon - 6.0 else noon - sunriseT
        r[Prayer.MAGHRIB.ordinal] = if (sunsetT.isNaN()) noon + 6.0 else noon + sunsetT
        r[Prayer.ASR.ordinal] = if (asrT.isNaN()) noon + 3.5 else noon + asrT
        val night = 24.0 - (r[Prayer.MAGHRIB.ordinal] - r[Prayer.SUNRISE.ordinal])
        r[Prayer.FAJR.ordinal] = if (fajrT.isNaN()) r[Prayer.SUNRISE.ordinal] - night * m.fajr / 60.0 else noon - fajrT
        r[Prayer.ISHA.ordinal] = when {
            m.ishaAfterMaghrib > 0 -> r[Prayer.MAGHRIB.ordinal] + m.ishaAfterMaghrib / 60.0
            ishaT.isNaN() -> r[Prayer.MAGHRIB.ordinal] + night * m.isha / 60.0
            else -> noon + ishaT
        }
        return r
    }

    /** Times of [date] as hours (unrounded, before any offsets), in the zone's local time. */
    private fun rawHours(date: LocalDate, s: PrayerSetup, m: PrayerMethod): DoubleArray {
        if (m.precise) return rawHoursPrecise(date, s, m)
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

    /** One time as whole minutes: the method's own rounding (and fraction shift), before offsets and the user's minutes. */
    private fun base(raw: Double, m: PrayerMethod, i: Int): Int {
        val x = raw * 60.0 + m.shift[i]
        return when (m.rounding[i]) { 1 -> floor(x).toInt(); 2 -> kotlin.math.ceil(x).toInt(); else -> floor(x + 0.5).toInt() }
    }

    /**
     * The point to calculate for. The UAE table is printed for the Abu Dhabi area, so inside it (and for the UAE method) every fix
     * reads the same minutes as the table's own point.
     */
    private fun place(s: PrayerSetup, m: PrayerMethod): PrayerSetup =
        if (m.id == "uae" && UaeOfficialTable.covers(s.lat, s.lng)) PrayerSetup(UaeOfficialTable.REF_LAT, UaeOfficialTable.REF_LNG, s.tzId, s.methodId, s.hanafi, s.adjust, s.hijriShift) else s

    /** The day's times, rounded to a minute, with the method's offsets and the user's own minutes added. Printed UAE table dates are exact. */
    fun day(date: LocalDate, s: PrayerSetup): DayTimes {
        val m = PrayerMethods.byId(s.methodId)
        val official = if (m.id == "uae" && !s.hanafi && UaeOfficialTable.covers(s.lat, s.lng)) UaeOfficialTable.minutes(date) else null
        val p = place(s, m)
        val raw = if (official == null) rawHours(date, p, m) else null
        val out = IntArray(6) { i ->
            (official?.get(i) ?: (base(raw!![i], m, i) + m.offsets[i])) + (s.adjust.getOrElse(i) { 0 })
        }
        return DayTimes(date, out, s.zone)
    }

    /** True when [date] at [s] is read straight from the printed official table (not calculated). */
    fun isOfficial(date: LocalDate, s: PrayerSetup): Boolean =
        s.methodId == "uae" && !s.hanafi && UaeOfficialTable.covers(s.lat, s.lng) && UaeOfficialTable.minutes(date) != null

    /** Raw minute (no offsets at all) of each time, used to calibrate against a printed table. */
    fun rawMinutes(date: LocalDate, s: PrayerSetup): IntArray {
        val m = PrayerMethods.byId(s.methodId)
        if (isOfficial(date, s)) return UaeOfficialTable.minutes(date)!!
        val raw = rawHours(date, place(s, m), m)
        return IntArray(6) { base(raw[it], m, it) }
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
