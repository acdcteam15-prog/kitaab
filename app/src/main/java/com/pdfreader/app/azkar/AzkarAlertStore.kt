package com.pdfreader.app.azkar

import android.content.Context
import com.pdfreader.app.R
import com.pdfreader.app.prayer.DayTimes
import com.pdfreader.app.prayer.Prayer
import com.pdfreader.app.prayer.PrayerEvent
import com.pdfreader.app.prayer.PrayerStore
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.ui.base.L
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** One azkar reminder: [section] is what opens when the notification is tapped. */
internal class AzkarAlert(
    val id: String, val ar: String, val en: String, val section: String, val icon: Int,
    val defPrayer: Prayer?, val defMinute: Int, val defDays: Int, val notifId: Int
) {
    val title: String get() = L.t(en, ar)
}

/**
 * Everything the person chose for each azkar reminder, like the prayer alerts: on or off, when (minutes after a prayer or a
 * fixed time), which days, quiet or with a tone, and a "remind me later" button. Morning, evening and sleep start from the
 * old settings (so nothing is lost); Friday is new.
 */
internal class AzkarAlertStore(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("azkar_alerts", Context.MODE_PRIVATE)
    private val ps = PrayerStore(ctx)

    fun on(a: AzkarAlert): Boolean = sp.getBoolean("on_${a.id}", when (a.id) { "morning" -> ps.azkarMorning; "evening" -> ps.azkarEvening; "sleep" -> ps.azkarSleep; else -> false })
    fun setOn(a: AzkarAlert, v: Boolean) { sp.edit().putBoolean("on_${a.id}", v).apply() }

    /** The prayer the time follows, or null for a fixed time of day. */
    fun prayer(a: AzkarAlert): Prayer? {
        val v = sp.getInt("pr_${a.id}", -2)
        return if (v == -2) a.defPrayer else if (v < 0) null else Prayer.values()[v]
    }
    /** Minutes after [prayer], or minutes after midnight for a fixed time. */
    fun minute(a: AzkarAlert): Int = sp.getInt("min_${a.id}", if (a.id == "sleep") ps.azkarSleepMinute else a.defMinute)
    fun setTime(a: AzkarAlert, prayer: Prayer?, minute: Int) { sp.edit().putInt("pr_${a.id}", prayer?.ordinal ?: -1).putInt("min_${a.id}", minute).apply() }

    /** Days of the week as bits: Monday = 1 … Sunday = 64. */
    fun days(a: AzkarAlert): Int = sp.getInt("days_${a.id}", a.defDays)
    fun setDays(a: AzkarAlert, v: Int) { sp.edit().putInt("days_${a.id}", if (v and 127 == 0) 127 else v and 127).apply() }

    /** Quiet = a notification without sound or vibration. */
    fun quiet(a: AzkarAlert): Boolean = sp.getBoolean("quiet_${a.id}", false)
    fun setQuiet(a: AzkarAlert, v: Boolean) { sp.edit().putBoolean("quiet_${a.id}", v).apply() }
    /** Tone key (see PrayerTones); empty = the reminder tone of the prayer settings. */
    fun tone(a: AzkarAlert): String = com.pdfreader.app.prayer.PrayerTones.normalize(sp.getString("tone_${a.id}", "") ?: "")
    fun setTone(a: AzkarAlert, v: String) { sp.edit().putString("tone_${a.id}", v).apply() }
    fun snooze(a: AzkarAlert): Boolean = sp.getBoolean("snooze_${a.id}", true)
    fun setSnooze(a: AzkarAlert, v: Boolean) { sp.edit().putBoolean("snooze_${a.id}", v).apply() }

    fun anyOn(): Boolean = ALERTS.any { on(it) }

    /** Adds the reminders of [date] to the scheduler's list. */
    fun addEvents(date: LocalDate, day: DayTimes, zone: ZoneId, out: MutableList<PrayerEvent>) {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        for (a in ALERTS) {
            if (!on(a) || days(a) and (1 shl (date.dayOfWeek.value - 1)) == 0) continue
            val p = prayer(a)
            val at = if (p != null) day.millis(p) + minute(a) * MIN else start + minute(a) * MIN
            out += PrayerEvent(PrayerEvent.AZKAR_ALERT, p ?: Prayer.ISHA, at, a.id)
        }
    }

    // ── Texts for the settings sheets
    fun timeText(a: AzkarAlert): String {
        val p = prayer(a); val m = minute(a)
        if (p == null) return L.t("at ", "الساعة ") + PrayerUi.ar("%02d:%02d".format(m / 60, m % 60))
        val n = PrayerUi.ar(m.toString())
        return if (m == 0) L.t("at ${p.label}", "عند ${p.label}") else L.t("$m min after ${p.label}", "بعد ${p.label} بـ $n دقيقة")
    }

    fun daysText(a: AzkarAlert): String {
        val d = days(a)
        return when {
            d == 127 -> L.t("every day", "كل يوم")
            d == 1 shl 4 -> L.t("Fridays", "أيام الجمعة")
            d == 31 -> L.t("Monday to Friday", "من الاثنين إلى الجمعة")
            else -> (1..7).filter { d and (1 shl (it - 1)) != 0 }.joinToString("، ") { dayName(it, false) }
        }
    }

    fun summary(a: AzkarAlert): String =
        if (!on(a)) L.t("Off", "متوقف")
        else listOf(timeText(a), daysText(a), if (quiet(a)) L.t("quiet", "هادئ") else "").filter { it.isNotEmpty() }.joinToString(" · ")

    companion object {
        private const val MIN = 60_000L
        private const val ALL = 127
        private const val FRIDAY = 1 shl 4

        val ALERTS: List<AzkarAlert> = listOf(
            AzkarAlert("morning", "أذكار الصباح", "Morning azkar", "morning", R.drawable.ic_q_sun, Prayer.FAJR, 40, ALL, 7212),
            AzkarAlert("evening", "أذكار المساء", "Evening azkar", "evening", R.drawable.ic_q_sun, Prayer.ASR, 30, ALL, 7213),
            AzkarAlert("sleep", "أذكار النوم", "Azkar before sleep", "sleep", R.drawable.ic_q_clock, null, 22 * 60, ALL, 7214),
            AzkarAlert("friday", "يوم الجمعة (سورة الكهف وسنن الجمعة)", "Friday (Al-Kahf and the Friday sunnahs)", "s_jumuah", R.drawable.ic_q_mosque, null, 8 * 60, FRIDAY, 7215)
        )

        fun byId(id: String): AzkarAlert? = ALERTS.firstOrNull { it.id == id }

        /** [n] 1 = Monday … 7 = Sunday, in the app language. */
        fun dayName(n: Int, full: Boolean = true): String {
            val loc = if (L.isAr()) java.util.Locale("ar") else java.util.Locale.getDefault()
            return DayOfWeek.of(n).getDisplayName(if (full) java.time.format.TextStyle.FULL else java.time.format.TextStyle.SHORT, loc)
        }
    }
}
