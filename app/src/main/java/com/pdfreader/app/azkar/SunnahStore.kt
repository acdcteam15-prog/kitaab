package com.pdfreader.app.azkar

import android.content.Context
import com.pdfreader.app.prayer.DayTimes
import com.pdfreader.app.prayer.Prayer
import com.pdfreader.app.prayer.PrayerCalc
import com.pdfreader.app.prayer.PrayerEvent
import com.pdfreader.app.prayer.PrayerStore
import com.pdfreader.app.ui.base.L
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * One group of Rawatib rak'ahs. The reminder comes [offset] minutes after the adhan of [prayer]; for a group prayed after the
 * prayer ([after]) it is counted from the iqama (on Friday the khutbah), so it never comes while the prayer is still going on.
 */
internal class RawatibUnit(val id: String, val ar: String, val en: String, val rakaat: Int, val prayer: Prayer, val offset: Int, val after: Boolean = false) {
    val label: String get() = L.t(en, ar)
}

/** When a chapter reminder comes: [minute] after [prayer], or (no prayer) at that minute of the day. */
internal class SunnahTrigger(val prayer: Prayer?, val minute: Int)

/** The sunnah of the day that a notification shows. */
internal class SunnahPick(val section: String, val index: Int, val title: String, val snippet: String)

/**
 * Everything the Sunnah page keeps: which Rawatib were prayed each day, and the reminder settings.
 * Small app-private preferences file, like the azkar counts.
 */
internal class SunnahStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("sunnah", Context.MODE_PRIVATE)

    init { prune() }

    // ── Rawatib tracker: twelve rak'ahs, and eight on a Friday (nothing before Jumu'ah, two after it)
    private val prayers by lazy { PrayerStore(app) }

    /** The groups of [day]. On a Friday the four before Dhuhr are not there. */
    fun units(day: LocalDate): List<RawatibUnit> = if (prayers.isFriday(day)) FRIDAY else RAWATIB
    /** How many rak'ahs [day] has: 12, or 8 on a Friday. */
    fun goal(day: LocalDate): Int = units(day).sumOf { it.rakaat }
    fun ticked(day: LocalDate, id: String): Boolean = sp.getBoolean("r_${day}_$id", false)
    /**
     * Ticks or unticks a group. Refused (false) for a day that can no longer be changed, and for ticking a group whose
     * prayer time has not come. Every screen and widget goes through here.
     */
    fun setTicked(day: LocalDate, id: String, on: Boolean): Boolean {
        val u = units(day).firstOrNull { it.id == id } ?: return false
        if (!editable(day) || (on && !open(day, u))) return false
        sp.edit().putBoolean("r_${day}_$id", on).apply()
        return true
    }

    /** Today and the six days before it: the days of the week dots, so a forgotten tick can still be added. */
    fun editable(day: LocalDate): Boolean = LocalDate.now().let { !day.isAfter(it) && !day.isBefore(it.minusDays(BACK_DAYS)) }
    /** When the prayer of [u] comes on [day]; its group can be ticked from then on (a minute early counts: the alarm may be). */
    fun opensAt(day: LocalDate, u: RawatibUnit): Long = PrayerCalc.day(day, prayers.setup()).millis(u.prayer)
    fun open(day: LocalDate, u: RawatibUnit, now: Long = System.currentTimeMillis()): Boolean = editable(day) && now + 60_000L >= opensAt(day, u)
    /** The prayer time of [u] on [day] as text. */
    fun clock(day: LocalDate, u: RawatibUnit): String = com.pdfreader.app.prayer.PrayerUi.ar(PrayerCalc.day(day, prayers.setup()).clock(u.prayer))
    fun rakaat(day: LocalDate): Int = units(day).filter { ticked(day, it.id) }.sumOf { it.rakaat }
    fun full(day: LocalDate): Boolean = rakaat(day) >= goal(day)

    private fun reminderAt(u: RawatibUnit, day: DayTimes): Long =
        day.millis(u.prayer) + ((if (u.after) prayers.wait(day, u.prayer) else 0) + u.offset) * MIN

    /** The group to pray around [now] that is not ticked yet: before the prayer from its adhan to its iqama, after it until the next prayer. */
    fun due(now: Long = System.currentTimeMillis()): RawatibUnit? {
        val date = LocalDate.now()
        val day = prayers.today()
        if (day.date != date) return null
        return units(date).lastOrNull { u ->
            val adhan = day.millis(u.prayer)
            val from = if (u.after) reminderAt(u, day) else adhan
            val to = when {
                !u.after -> adhan + prayers.wait(day, u.prayer).coerceAtLeast(20) * MIN
                u.prayer == Prayer.DHUHR -> day.millis(Prayer.ASR)
                u.prayer == Prayer.MAGHRIB -> day.millis(Prayer.ISHA)
                else -> Long.MAX_VALUE
            }
            now in from until to && !ticked(date, u.id)
        }
    }

    /** Ticks older than two months are dropped (checked once a day). */
    private fun prune() {
        val stamp = LocalDate.now().toString()
        if (sp.getString("pruned", "") == stamp) return
        val keep = LocalDate.now().minusDays(HISTORY_DAYS).toString()
        val e = sp.edit()
        for (k in sp.all.keys) if (k.startsWith("r_") && k.length > 12 && k.substring(2, 12) < keep) e.remove(k)
        e.putString("pruned", stamp).apply()
    }

    /** Days in a row with all the Rawatib of the day (up to today, or yesterday while today is not finished). */
    fun streak(): Int {
        var d = LocalDate.now()
        if (!full(d)) d = d.minusDays(1)
        var n = 0
        while (n < 60 && full(d)) { n++; d = d.minusDays(1) }
        return n
    }

    // ── Order of the chapter tiles on the Sunnah page (the person's own, by drag)
    /** Chapter ids in the order the person arranged them; empty = the book's own order. */
    var chapterOrder: List<String>
        get() = (sp.getString("order_chapters", "") ?: "").split(',').filter { it.isNotEmpty() }
        set(v) { sp.edit().putString("order_chapters", v.joinToString(",")).apply() }

    /** The chapters in the person's order; a chapter not in their list (a new one) goes at the end. The book's own order stays in [chapters]. */
    fun orderedChapters(): List<AzkarSection> {
        val all = chapters()
        val saved = chapterOrder
        if (saved.isEmpty()) return all
        val byId = all.associateBy { it.id }
        return saved.mapNotNull { byId[it] } + all.filter { it.id !in saved }
    }

    // ── Reminder settings
    /** One sunnah a day at a time of the person's choice (default 09:00). */
    var dailyOn: Boolean
        get() = sp.getBoolean("daily_on", false)
        set(v) = sp.edit().putBoolean("daily_on", v).apply()
    var dailyMinute: Int
        get() = sp.getInt("daily_min", 9 * 60)
        set(v) = sp.edit().putInt("daily_min", v.coerceIn(0, 1439)).apply()
    /** A reminder after each Rawatib prayer, only when that group is not ticked yet. */
    var rawatibOn: Boolean
        get() = sp.getBoolean("rawatib_on", false)
        set(v) = sp.edit().putBoolean("rawatib_on", v).apply()

    /** Chapter reminder: 0 off, 1 every day, 2 Monday to Friday, 3 Fridays only. */
    fun chMode(id: String): Int = sp.getInt("ch_$id", 0)
    fun setChMode(id: String, m: Int) { sp.edit().putInt("ch_$id", m).apply() }
    fun chapterRemindersOn(): Int = remindable().count { chMode(it.id) != 0 }
    fun anyReminder(): Boolean = dailyOn || rawatibOn || chapterRemindersOn() > 0

    /** Adds the reminders of [date] to the scheduler's list. */
    fun addEvents(date: LocalDate, day: DayTimes, zone: ZoneId, out: MutableList<PrayerEvent>) {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        if (dailyOn) out += PrayerEvent(PrayerEvent.SUNNAH_DAY, Prayer.DHUHR, start + dailyMinute * MIN)
        if (rawatibOn) for (u in units(date)) out += PrayerEvent(PrayerEvent.RAWATIB, u.prayer, reminderAt(u, day), u.id)
        for (s in remindable()) {
            val mode = chMode(s.id)
            if (mode == 0 || !matches(mode, date)) continue
            val t = TRIGGERS[s.id] ?: continue
            val p = t.prayer
            val at = if (p != null) day.millis(p) + t.minute * MIN else start + t.minute * MIN
            out += PrayerEvent(PrayerEvent.SUNNAH_CH, p ?: Prayer.DHUHR, at, s.id)
        }
    }

    private fun matches(mode: Int, date: LocalDate): Boolean = when (mode) {
        1 -> true
        2 -> date.dayOfWeek != DayOfWeek.SATURDAY && date.dayOfWeek != DayOfWeek.SUNDAY
        3 -> date.dayOfWeek == DayOfWeek.FRIDAY
        else -> false
    }

    // ── Content for the notifications
    /** The sunnah of [day]: the cards of all chapters in turn, one a day, the same for the whole day. */
    fun pick(day: LocalDate): SunnahPick? {
        val all = ArrayList<Pair<String, Int>>()
        for (s in chapters()) {
            if (s.id in NO_REMINDER) continue
            AzkarCards.load(app, s.id).forEachIndexed { i, c -> if ((c.t ?: "").length >= 12 || c.q != null) all += s.id to i }
        }
        if (all.isEmpty()) return null
        val (sec, i) = all[(day.toEpochDay() % all.size).toInt()]
        val c = AzkarCards.load(app, sec)[i]
        return SunnahPick(sec, i, c.title ?: AzkarSections.get(sec)?.title ?: "", clip(AzkarNotes.strip(AzkarCards.mainText(app, c))))
    }

    /** The first lines of the first card of a chapter, for its reminder. */
    fun firstLine(id: String): String {
        val c = AzkarCards.load(app, id).firstOrNull { (it.t ?: "").isNotBlank() || it.q != null } ?: return L.t("Tap to read", "اضغط للقراءة")
        return clip(AzkarNotes.strip(AzkarCards.mainText(app, c)))
    }

    fun chapterIndex(id: String): Int = chapters().indexOfFirst { it.id == id }.coerceAtLeast(0)

    private fun clip(s: String): String = s.replace('\n', ' ').trim().let { if (it.length > 110) it.take(110) + "…" else it }

    companion object {
        private const val MIN = 60_000L
        /** How many days before today can still be filled in. */
        const val BACK_DAYS = 6L
        /** How long the ticks are kept, for the calendar. */
        const val HISTORY_DAYS = 60L

        val RAWATIB = listOf(
            RawatibUnit("fajr2", "ركعتان قبل الفجر", "2 rak'ahs before Fajr", 2, Prayer.FAJR, 5),
            RawatibUnit("dhuhr4", "٤ ركعات قبل الظهر", "4 rak'ahs before Dhuhr", 4, Prayer.DHUHR, 3),
            RawatibUnit("dhuhr2", "ركعتان بعد الظهر", "2 rak'ahs after Dhuhr", 2, Prayer.DHUHR, 12, after = true),
            RawatibUnit("maghrib2", "ركعتان بعد المغرب", "2 rak'ahs after Maghrib", 2, Prayer.MAGHRIB, 12, after = true),
            RawatibUnit("isha2", "ركعتان بعد العشاء", "2 rak'ahs after Isha", 2, Prayer.ISHA, 12, after = true)
        )

        /** Friday: no Rawatib before Jumu'ah, two after it (the same tick as the two after Dhuhr). */
        val FRIDAY = RAWATIB.mapNotNull { u ->
            when (u.id) {
                "dhuhr4" -> null
                "dhuhr2" -> RawatibUnit("dhuhr2", "ركعتان بعد الجمعة", "2 rak'ahs after Jumu'ah", 2, Prayer.DHUHR, 32, after = true)
                else -> u
            }
        }

        /** Chapters that have no reminder of their own (a closing page, reference lists, a prayer for when it is needed). */
        val NO_REMINDER = setOf("s_khatima", "s_ruqya", "s_istikhara")

        private fun p(prayer: Prayer, offset: Int) = SunnahTrigger(prayer, offset)
        private fun at(hour: Int, minute: Int) = SunnahTrigger(null, hour * 60 + minute)

        /** When each chapter's reminder comes (after its time of the day in the book). */
        val TRIGGERS: Map<String, SunnahTrigger> = mapOf(
            "s_wake" to p(Prayer.FAJR, -20), "s_toilet" to p(Prayer.FAJR, -18), "s_siwak" to p(Prayer.FAJR, -14), "s_wudu" to p(Prayer.FAJR, -12),
            "s_clothes" to p(Prayer.FAJR, -8), "s_shoes" to p(Prayer.FAJR, -7), "s_home" to p(Prayer.FAJR, -6), "s_mosque" to p(Prayer.FAJR, -4),
            "s_fajr" to p(Prayer.FAJR, 5), "s_sitting" to p(Prayer.FAJR, 10), "s_morning" to p(Prayer.FAJR, 30),
            "s_niyya" to at(8, 0), "s_time" to at(12, 0),
            "s_adhan" to p(Prayer.DHUHR, -3), "s_iqama" to p(Prayer.DHUHR, 0), "s_sutra" to p(Prayer.DHUHR, 2), "s_sutra2" to p(Prayer.DHUHR, 3),
            "s_salah_f" to p(Prayer.DHUHR, 4), "s_salah_q" to p(Prayer.DHUHR, 5), "s_ruku" to p(Prayer.DHUHR, 6), "s_sujud" to p(Prayer.DHUHR, 7),
            "s_after_salah" to p(Prayer.DHUHR, 28), "s_nawafil" to p(Prayer.DHUHR, 30), "s_people" to p(Prayer.DHUHR, 45),
            "s_food" to p(Prayer.DHUHR, 60), "s_drink" to p(Prayer.DHUHR, 62), "s_home_nawafil" to p(Prayer.DHUHR, 90),
            "s_majlis" to p(Prayer.ASR, 5), "s_dhikr" to p(Prayer.ASR, 15), "s_nima" to p(Prayer.MAGHRIB, -20), "s_khatm" to p(Prayer.MAGHRIB, 15),
            "s_witr" to p(Prayer.ISHA, 60), "s_sleep" to at(22, 15), "s_qiyam" to at(3, 30),
            "s_jumuah" to at(7, 30), "s_jumuah_before" to at(8, 30)
        )

        /** Chapters that only make sense on Friday: their reminder is Fridays or off. */
        val FRIDAY_ONLY = setOf("s_jumuah", "s_jumuah_before")

        fun chapters(): List<AzkarSection> = AzkarSections.ALL.filter { it.sunnah }
        fun remindable(): List<AzkarSection> = chapters().filter { it.id !in NO_REMINDER && TRIGGERS.containsKey(it.id) }

        /** "20 min before Fajr", "at 22:15" … */
        fun triggerText(id: String): String {
            val t = TRIGGERS[id] ?: return ""
            val pr = t.prayer
            if (pr == null) return L.t("at ", "الساعة ") + com.pdfreader.app.prayer.PrayerUi.ar("%02d:%02d".format(t.minute / 60, t.minute % 60))
            val m = kotlin.math.abs(t.minute)
            val n = com.pdfreader.app.prayer.PrayerUi.ar(L.minutesAr(m))
            return when {
                t.minute < 0 -> L.t("$m min before ${pr.label}", "قبل ${pr.label} بـ $n")
                t.minute == 0 -> L.t("at ${pr.label}", "عند ${pr.label}")
                else -> L.t("$m min after ${pr.label}", "بعد ${pr.label} بـ $n")
            }
        }
    }
}
