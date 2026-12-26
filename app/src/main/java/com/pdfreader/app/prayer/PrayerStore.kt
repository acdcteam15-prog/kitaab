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
    /** The saved place name (stored in Arabic) shown in the app language. */
    val placeLabel: String get() {
        val n = placeName
        if (com.pdfreader.app.ui.base.L.isAr()) return n
        fun city(a: String) = PrayerCities.all.firstOrNull { it.ar == a }?.en ?: a
        return when {
            n.startsWith("موقعي · ") -> "My location · " + city(n.removePrefix("موقعي · "))
            n.startsWith("إحداثيات (") -> "Coordinates (" + n.removePrefix("إحداثيات (").removeSuffix(")").map { if (it in '٠'..'٩') '0' + (it - '٠') else if (it == '،') ',' else it }.joinToString("") + ")"
            else -> city(n)
        }
    }
    /** The place follows the phone's location (checked when the app opens). */
    var autoLocate: Boolean
        get() = sp.getBoolean("auto", false)
        set(v) = sp.edit().putBoolean("auto", v).apply()

    var methodId: String
        get() = sp.getString("method", "uae") ?: "uae"
        set(v) = sp.edit().putString("method", v).apply()
    /**
     * UAE method only: calculate for the official city point (see [PrayerCities.officialRef]) instead of the exact GPS fix, so the
     * times equal the printed Awqaf / TAMM table. On by default; turn it off to use the exact position.
     */
    var officialRef: Boolean
        get() = sp.getBoolean("official_ref", true)
        set(v) = sp.edit().putBoolean("official_ref", v).apply()
    var hanafi: Boolean
        get() = sp.getBoolean("hanafi", false)
        set(v) = sp.edit().putBoolean("hanafi", v).apply()
    var hijriShift: Int
        get() = sp.getInt("hijri_shift", 0)
        set(v) = sp.edit().putInt("hijri_shift", v.coerceIn(-2, 2)).apply()

    /** Minutes added to each time ([Prayer] order). */
    /** A silent countdown to the next prayer on the lock screen / notification shade. */
    var lockCountdown: Boolean
        get() = sp.getBoolean("lock_countdown", false)
        set(v) = sp.edit().putBoolean("lock_countdown", v).apply()
    /** After the call to prayer, a silent countdown to the iqama that removes itself at the iqama (off by default). Home, the prayer page and the widgets follow it too. */
    var iqamaCountdown: Boolean
        get() = sp.getBoolean("iqama_countdown", false)
        set(v) = sp.edit().putBoolean("iqama_countdown", v).apply()
    /** Look of that countdown: [IQAMA_CARD] our own card with big digits (default), [IQAMA_LIVE] the system's live update. */
    var iqamaStyle: Int
        get() = sp.getInt("iqama_style", IQAMA_CARD)
        set(v) = sp.edit().putInt("iqama_style", v).apply()
    /** At the iqama: a soft vibration and "Iqama now" for five minutes (off by default). */
    var iqamaAlert: Boolean
        get() = sp.getBoolean("iqama_alert", false)
        set(v) = sp.edit().putBoolean("iqama_alert", v).apply()
    /** "moment|channel": the countdown card of that iqama was itself the prayer alert, on that channel (see PrayerCountdown.iqama). */
    var iqamaAlertChannel: String
        get() = sp.getString("iqama_alert_ch", "") ?: ""
        set(v) = sp.edit().putString("iqama_alert_ch", v).apply()
    /** The iqama (its moment) whose countdown the person hid; the next one shows again. */
    var iqamaHidden: Long
        get() = sp.getLong("iqama_hidden", 0L)
        set(v) = sp.edit().putLong("iqama_hidden", v).apply()
    /** Minutes from the call to prayer to the iqama, per time ([Prayer] order). Defaults follow the Awqaf page; the sunrise has none. */
    fun iqama(p: Prayer): Int = sp.getInt("iqama${p.ordinal}", DEFAULT_IQAMA[p.ordinal])
    fun setIqama(p: Prayer, v: Int) = sp.edit().putInt("iqama${p.ordinal}", v.coerceIn(0, 90)).apply()
    fun resetIqama() { val e = sp.edit(); for (i in 0 until 6) e.remove("iqama$i"); e.apply() }
    fun iqamaIsDefault(): Boolean = Prayer.values().all { iqama(it) == DEFAULT_IQAMA[it.ordinal] }

    // ── Friday
    /** Friday mode: Dhuhr is called Jumu'ah, and the wait after its adhan is to the khutbah instead of the Dhuhr iqama (on by default). */
    var fridayMode: Boolean
        get() = sp.getBoolean("friday_mode", true)
        set(v) = sp.edit().putBoolean("friday_mode", v).apply()
    /** The khutbah, minutes after midnight; -1 = automatic: 12:45 in the UAE (all mosques since 2 January 2026), elsewhere the Dhuhr iqama. */
    var jumuahMinute: Int
        get() = sp.getInt("jumuah_min", -1)
        set(v) = sp.edit().putInt("jumuah_min", v.coerceIn(-1, 1439)).apply()
    /** Friday reminder to read Surat Al-Kahf, minutes after midnight; -1 = none. */
    var kahfMinute: Int
        get() = sp.getInt("kahf_min", 9 * 60)
        set(v) = sp.edit().putInt("kahf_min", v.coerceIn(-1, 1439)).apply()

    /** The card on Home about a sunnah fast today or tomorrow. */
    var fastCard: Boolean
        get() = sp.getBoolean("fast_card", true)
        set(v) = sp.edit().putBoolean("fast_card", v).apply()

    /** A second Friday reminder after Asr, only when Al-Kahf is not marked as read yet (off by default). */
    var kahfAgain: Boolean
        get() = sp.getBoolean("kahf_again", false)
        set(v) = sp.edit().putBoolean("kahf_again", v).apply()

    // ── Duha
    /** Duha starts this many minutes after sunrise. */
    var duhaStart: Int
        get() = sp.getInt("duha_start", 15)
        set(v) = sp.edit().putInt("duha_start", v.coerceIn(5, 45)).apply()
    /** Duha ends this many minutes before Dhuhr. */
    var duhaEnd: Int
        get() = sp.getInt("duha_end", 10)
        set(v) = sp.edit().putInt("duha_end", v.coerceIn(5, 45)).apply()
    /** A notification when Duha starts (on by default). */
    var duhaNotify: Boolean
        get() = sp.getBoolean("duha_notify", true)
        set(v) = sp.edit().putBoolean("duha_notify", v).apply()
    /** A second one this many minutes before Duha ends; 0 = none. */
    var duhaBefore: Int
        get() = sp.getInt("duha_before", 0)
        set(v) = sp.edit().putInt("duha_before", v.coerceIn(0, 90)).apply()

    fun isFriday(date: LocalDate) = fridayMode && date.dayOfWeek == java.time.DayOfWeek.FRIDAY

    /** The khutbah time on a Friday, or null when it simply follows the Dhuhr iqama. */
    fun khutbah(): Int? = when {
        jumuahMinute >= 0 -> jumuahMinute
        tzId == "Asia/Dubai" -> UAE_KHUTBAH
        else -> null
    }

    /** Minutes from the adhan of [p] on [day] to the iqama, or on Friday to the khutbah; 0 = none. */
    fun wait(day: DayTimes, p: Prayer): Int {
        if (!p.isPrayer) return 0
        if (p == Prayer.DHUHR && isFriday(day.date)) khutbah()?.let { val g = it - day.minute(p); if (g in 1..180) return g }
        return iqama(p)
    }

    /** The name of [p] on [date]: Jumu'ah instead of Dhuhr on a Friday. */
    fun name(p: Prayer, date: LocalDate): String =
        if (p == Prayer.DHUHR && isFriday(date)) com.pdfreader.app.ui.base.L.t("Jumu'ah", "الجمعة") else p.label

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

    /** Vibrate instead of Do Not Disturb during a prayer. */
    var silentVibrate: Boolean
        get() = sp.getBoolean("silent_vibrate", false)
        set(v) = sp.edit().putBoolean("silent_vibrate", v).apply()
    /** On Jumu'ah the phone stays silent until this many minutes after the khutbah begins. */
    var fridaySilentAfter: Int
        get() = sp.getInt("friday_silent_after", 30)
        set(v) = sp.edit().putInt("friday_silent_after", v.coerceIn(10, 90)).apply()

    // Per prayer (all in one sheet on the settings page). Until one is set for a prayer, the old all-prayers value is used.
    fun pre(p: Prayer): Int = sp.getInt("pre_${p.ordinal}", preMinutes)
    fun setPre(p: Prayer, v: Int) = sp.edit().putInt("pre_${p.ordinal}", v).apply()
    fun silent(p: Prayer): Int = sp.getInt("silent_${p.ordinal}", silentMinutes)
    fun setSilent(p: Prayer, v: Int) = sp.edit().putInt("silent_${p.ordinal}", v).apply()
    /** Minutes after the prayer time before the phone goes silent, so the adhan and the alert are heard first (default 3). */
    fun silentDelay(p: Prayer): Int = sp.getInt("silent_delay_${p.ordinal}", 3)
    fun setSilentDelay(p: Prayer, v: Int) = sp.edit().putInt("silent_delay_${p.ordinal}", v.coerceIn(1, 30)).apply()

    /** The short tone used for "short tone" alerts, and the one for reminders (before a prayer, suhoor, imsak). See [PrayerTones]. */
    var alertTone: String
        get() = PrayerTones.normalize(sp.getString("tone_alert", "n1") ?: "n1")
        set(v) = sp.edit().putString("tone_alert", v).apply()
    var preTone: String
        get() = PrayerTones.normalize(sp.getString("tone_pre", "n2") ?: "n2")
        set(v) = sp.edit().putString("tone_pre", v).apply()

    /**
     * Alerts that sound even when the phone is on silent or vibrate (they play on the alarm volume, like an alarm clock):
     * [LOUD_OFF] follow the phone's silent mode, [LOUD_PRAYER] prayer alerts, reminders before prayer, suhoor and imsak (default),
     * [LOUD_ALL] the azkar and Sunnah reminders as well (a reminder set to "quiet" stays quiet).
     */
    var loudLevel: Int
        get() = sp.getInt("loud_level", LOUD_PRAYER)
        set(v) = sp.edit().putInt("loud_level", v).apply()
    /** Alarm volume used while the adhan plays, in percent; 0 = the phone's own alarm volume (lifted to half only when it is zero). */
    var adhanVolume: Int
        get() = sp.getInt("adhan_vol", 0)
        set(v) = sp.edit().putInt("adhan_vol", v.coerceIn(0, 100)).apply()

    /** Ramadan mode: [Ramadan.AUTO] (from the Hijri date), [Ramadan.ON] or [Ramadan.OFF]. */
    var ramadanMode: Int
        get() = sp.getInt("ramadan_mode", Ramadan.AUTO)
        set(v) = sp.edit().putInt("ramadan_mode", v).apply()
    /** Imsak this many minutes before Fajr; 0 = no imsak alert (the fast then starts at Fajr). */
    var imsakMinutes: Int
        get() = sp.getInt("imsak_min", 10)
        set(v) = sp.edit().putInt("imsak_min", v).apply()
    /** Suhoor reminder this many minutes before imsak; 0 = none. */
    var suhoorMinutes: Int
        get() = sp.getInt("suhoor_min", 30)
        set(v) = sp.edit().putInt("suhoor_min", v).apply()

    /** Azkar reminders: the morning one 40 minutes after Fajr, the evening one 30 minutes after Asr. */
    var azkarMorning: Boolean
        get() = sp.getBoolean("azkar_am", false)
        set(v) = sp.edit().putBoolean("azkar_am", v).apply()
    var azkarEvening: Boolean
        get() = sp.getBoolean("azkar_pm", false)
        set(v) = sp.edit().putBoolean("azkar_pm", v).apply()
    /** Reminder for the azkar before sleep, at a time of the person's choice (minutes after midnight, default 22:00). */
    var azkarSleep: Boolean
        get() = sp.getBoolean("azkar_sleep", false)
        set(v) = sp.edit().putBoolean("azkar_sleep", v).apply()
    var azkarSleepMinute: Int
        get() = sp.getInt("azkar_sleep_min", 22 * 60)
        set(v) = sp.edit().putInt("azkar_sleep_min", v.coerceIn(0, 1439)).apply()

    fun ramadanActive(date: LocalDate): Boolean = Ramadan.active(ramadanMode, date, hijriShift)

    /** Adhan files copied into the app's own folder; null = the chosen tone. */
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
    /** The ringer mode to put back after a silent time on vibrate; -1 = nothing held. */
    var savedRinger: Int
        get() = sp.getInt("saved_ringer", -1)
        set(v) = sp.edit().putInt("saved_ringer", v).apply()
    /** A silent rule left on by an earlier version has been cleared (Android 15 and later). */
    var silentCleaned: Boolean
        get() = sp.getBoolean("silent_cleaned", false)
        set(v) = sp.edit().putBoolean("silent_cleaned", v).apply()

    /** The position the times are calculated for: the official city point for the UAE method (when on), else the saved position. */
    fun calcPoint(): Pair<Double, Double> {
        if (methodId == "uae" && officialRef) PrayerCities.officialRef(lat, lng)?.let { return it.lat to it.lng }
        return lat to lng
    }

    /** Name of the official reference city when the times are calculated for it instead of the saved position, else null. */
    fun officialCity(): PrayerCity? = if (methodId == "uae" && officialRef) PrayerCities.officialRef(lat, lng) else null

    fun setup(): PrayerSetup { val (la, ln) = calcPoint(); return PrayerSetup(la, ln, tzId, methodId, hanafi, adjust(), hijriShift) }

    fun today(): DayTimes = PrayerCalc.day(LocalDate.now(setup().zone), setup())

    fun place(c: PrayerCity) { lat = c.lat; lng = c.lng; tzId = c.tz; placeName = c.ar }

    companion object { val DEFAULT_IQAMA = intArrayOf(25, 0, 20, 20, 8, 20); const val LOUD_OFF = 0; const val LOUD_PRAYER = 1; const val LOUD_ALL = 2; const val UAE_KHUTBAH = 12 * 60 + 45; const val IQAMA_CARD = 0; const val IQAMA_LIVE = 1 }
}
