package com.pdfreader.app.prayer

import java.time.LocalDate

/**
 * The time of the Duha prayer: from [PrayerStore.duhaStart] minutes after sunrise until [PrayerStore.duhaEnd] minutes before Dhuhr.
 */
object Duha {
    private const val MINUTE = 60_000L

    class Window(val start: Long, val end: Long, val startClock: String, val endClock: String)

    /** [running]: Duha is on now, so [target] is its end; otherwise [target] is its start. */
    class State(val window: Window, val running: Boolean, val target: Long) {
        /** 0..1 of the way through the running window. */
        fun passed(now: Long): Float = if (!running) 0f else ((now - window.start).toDouble() / (window.end - window.start).coerceAtLeast(1L)).toFloat().coerceIn(0f, 1f)
    }

    fun window(st: PrayerStore, day: DayTimes): Window {
        val from = day.minute(Prayer.SUNRISE) + st.duhaStart
        val to = day.minute(Prayer.DHUHR) - st.duhaEnd
        return Window(day.millis(Prayer.SUNRISE) + st.duhaStart * MINUTE, day.millis(Prayer.DHUHR) - st.duhaEnd * MINUTE,
            PrayerCalc.clock(from), PrayerCalc.clock(to))
    }

    /** The running window, else the next one (today's or tomorrow's). */
    fun next(st: PrayerStore, now: Long = System.currentTimeMillis()): State {
        val s = st.setup()
        val date = LocalDate.now(s.zone)
        var w = window(st, PrayerCalc.day(date, s))
        if (now >= w.end) w = window(st, PrayerCalc.day(date.plusDays(1), s))
        val running = now >= w.start && now < w.end
        return State(w, running, if (running) w.end else w.start)
    }

    /** What the prayer widgets show: only between today's sunrise and the end of Duha. */
    fun inWidgets(st: PrayerStore, now: Long): State? {
        val s = st.setup()
        val day = PrayerCalc.day(LocalDate.now(s.zone), s)
        val state = next(st, now)
        return if (now >= day.millis(Prayer.SUNRISE) && now < window(st, day).end) state else null
    }
}
