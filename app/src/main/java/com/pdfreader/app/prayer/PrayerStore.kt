package com.pdfreader.app.prayer

import android.content.Context
import java.time.LocalDate

/** What happens at a prayer time. */
object PrayerMode { const val OFF = 0; const val BEEP = 1; const val ADHAN = 2 }

/**
 * Everything the user chose for prayer times, in one small preferences file (app-private, never the C drive).
 * Default place: Abu Dhabi with the UAE method.
 */
class PrayerStore(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("prayer", Context.MODE_PRIVATE)

    var lat: Double
        get() = sp.getFloat("lat", 24.4539f).toDouble()
        set(v) = sp.edit().putFloat("lat", v.toFloat()).apply()
    var lng: Double
        get() = sp.getFloat("lng", 54.3773f).toDouble()
        set(v) = sp.edit().putFloat("lng", v.toFloat()).apply()
    var tzId: String
        get() = sp.getString("tz", "Asia/Dubai") ?: "Asia/Dubai"
        set(v) = sp.edit().putString("tz", v).apply()
    var placeName: String
        get() = sp.getString("place", "أبوظبي") ?: "أبوظبي"
        set(v) = sp.edit().putString("place", v).apply()
    /** The place follows the phone's location (checked when the app opens). */
    var autoLocate: Boolean
        get() = sp.getBoolean("auto", false)
        set(v) = sp.edit().putBoolean("auto", v).apply()

    var methodId: String
        get() = sp.getString("method", "uae") ?: "uae"
        set(v) = sp.edit().putString("method", v).apply()
    var hanafi: Boolean
        get() = sp.getBoolean("hanafi", false)
        set(v) = sp.edit().putBoolean("hanafi", v).apply()
    var hijriShift: Int
        get() = sp.getInt("hijri_shift", 0)
        set(v) = sp.edit().putInt("hijri_shift", v.coerceIn(-2, 2)).apply()

    /** Minutes added to each time ([Prayer] order). */
    fun adjust(): IntArray = IntArray(6) { sp.getInt("adj$it", 0) }
    fun setAdjust(i: Int, v: Int) = sp.edit().putInt("adj$i", v.coerceIn(-60, 60)).apply()
    fun setAllAdjust(a: IntArray) { val e = sp.edit(); for (i in 0 until 6) e.putInt("adj$i", a[i].coerceIn(-60, 60)); e.apply() }

    /** Alert per time: [PrayerMode]. Sunrise is off by default. */
    fun mode(p: Prayer): Int = sp.getInt("mode${p.ordinal}", if (p == Prayer.SUNRISE) PrayerMode.OFF else PrayerMode.ADHAN)
    fun setMode(p: Prayer, m: Int) = sp.edit().putInt("mode${p.ordinal}", m).apply()

    /** Reminder this many minutes before each prayer that has an alert; 0 = none. */
    var preMinutes: Int
        get() = sp.getInt("pre", 0)
        set(v) = sp.edit().putInt("pre", v).apply()
    /** Silence the phone for this many minutes after the prayer time (needs Do Not Disturb access); 0 = never. */
    var silentMinutes: Int
        get() = sp.getInt("silent", 0)
        set(v) = sp.edit().putInt("silent", v).apply()

    /** Adhan files copied into the app's own folder; null = the built-in chime. */
    var adhanFile: String?
        get() = sp.getString("adhan", null)
        set(v) = sp.edit().putString("adhan", v).apply()
    var fajrAdhanFile: String?
        get() = sp.getString("adhan_fajr", null)
        set(v) = sp.edit().putString("adhan_fajr", v).apply()

    // bookkeeping of the alarm machinery
    var lastHandled: Long
        get() = sp.getLong("last_handled", 0L)
        set(v) = sp.edit().putLong("last_handled", v).apply()
    var savedFilter: Int
        get() = sp.getInt("saved_filter", -1)
        set(v) = sp.edit().putInt("saved_filter", v).apply()

    fun setup() = PrayerSetup(lat, lng, tzId, methodId, hanafi, adjust(), hijriShift)

    fun today(): DayTimes = PrayerCalc.day(LocalDate.now(setup().zone), setup())

    fun place(c: PrayerCity) { lat = c.lat; lng = c.lng; tzId = c.tz; placeName = c.ar }
}
