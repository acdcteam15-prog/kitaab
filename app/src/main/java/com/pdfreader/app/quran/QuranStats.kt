package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

/** Numbers for the khitma history and the motivation messages. Pure Kotlin, unit-tested. */
object QuranStats {

    class Summary(
        val count: Int,                 // khitmas finished
        val averageDays: Int,           // 0 when there is no record yet
        val fastestDays: Int, val longestDays: Int,
        val averageReadSecs: Long,      // per khitma, over the ones with recorded time
        val ayatPerDay: Int,            // average speed over all recorded khitmas
        val pagesPerDay: Double,
        val minutesPerDay: Int          // reading time per day of a khitma
    )

    fun summary(st: QuranState): Summary {
        val list = st.khitmas
        val n = maxOf(st.khatmasDone, list.size)
        if (list.isEmpty()) return Summary(n, 0, 0, 0, 0, 0, 0.0, 0)
        val days = list.sumOf { it.days.toLong() }.coerceAtLeast(1)
        val ayat = list.sumOf { it.ayat.toLong() }
        val timed = list.filter { it.readSecs > 0 }
        val timedDays = timed.sumOf { it.days.toLong() }.coerceAtLeast(1)
        return Summary(
            count = n,
            averageDays = Math.round(days.toDouble() / list.size).toInt(),
            fastestDays = list.minOf { it.days }, longestDays = list.maxOf { it.days },
            averageReadSecs = if (timed.isEmpty()) 0 else timed.sumOf { it.readSecs } / timed.size,
            ayatPerDay = (ayat / days).toInt(),
            pagesPerDay = ayat.toDouble() / QuranIndex.TOTAL * 604.0 / days,
            minutesPerDay = if (timed.isEmpty()) 0 else (timed.sumOf { it.readSecs } / 60 / timedDays).toInt()
        )
    }

    /** Days in a row (ending today, or yesterday if you have not read yet today) with at least a minute of reading. */
    fun streak(st: QuranState, today: Long): Int {
        fun read(d: Long) = (st.readSecs[d.toString()] ?: 0L) >= 60 || (st.wird[d.toString()] ?: 0) > 0
        var d = if (read(today)) today else today - 1
        var n = 0
        while (read(d)) { n++; d-- }
        return n
    }

    /** One day of the week chart: minutes with the mushaf open or playing, and ayat added to the khatma. */
    class Day(val day: Long, val minutes: Int, val ayat: Int)

    /** The last seven days, today last. A few seconds of reading still show as one minute. */
    fun week(st: QuranState, today: Long): List<Day> = (6 downTo 0).map { back ->
        val d = today - back
        Day(d, (((st.readSecs[d.toString()] ?: 0L) + 59) / 60).toInt(), st.wird[d.toString()] ?: 0)
    }

    /**
     * The day the khatma ends at the speed of the last seven days (or since it began, when that is less), or null when nothing was read
     * in them or the end is more than a year away.
     */
    fun finishDay(st: QuranState, today: Long): Long? {
        val k = st.khatma ?: return null
        if (k.finished) return null
        val from = maxOf(today - 6, k.startDay)
        if (from > today) return null
        val ayat = (from..today).sumOf { (st.wird[it.toString()] ?: 0).toLong() }
        if (ayat <= 0) return null
        val span = today - from + 1
        val need = ((QuranIndex.TOTAL - k.pos) * span + ayat - 1) / ayat
        return if (need > 366) null else today + need
    }

    /** "At this pace you finish on Friday 12 March", or null. */
    fun forecast(st: QuranState, today: Long): String? = finishDay(st, today)?.let { d ->
        val date = java.time.LocalDate.ofEpochDay(d)
        val h = com.pdfreader.app.prayer.PrayerHijri
        val name = "${h.weekdays[date.dayOfWeek.value - 1]} ${date.dayOfMonth} ${h.gregorianMonths[date.monthValue - 1]}"
        L.t("At this week's pace you finish on $name", "بوتيرة هذا الأسبوع تختم $name")
    }

    /** Milestone reached by a khitma at [percent] (0, 25, 50, 75 or 100). */
    fun milestone(percent: Int): Int = when { percent >= 100 -> 100; percent >= 75 -> 75; percent >= 50 -> 50; percent >= 25 -> 25; else -> 0 }

    /** One short, encouraging line for the running khitma. */
    fun motivation(st: QuranState, today: Long): String {
        val k = st.khatma
        val ar = QuranIndex::toArabicDigits
        val streak = streak(st, today)
        if (k == null || k.finished || k.pos <= k.startG) {
            return if (st.khatmasDone > 0) L.t("Start a new khatma — you have completed ${st.khatmasDone} by God's grace", "ابدأ ختمة جديدة — أنجزت ${ar(st.khatmasDone)} ختمة بفضل الله") else L.t("Tap an ayah, then “Khatma progress” to start tracking your khatma", "اضغط على آية ثم «تقدم الختمة» لتبدأ تتبع ختمتك")
        }
        val p = k.percent()
        val parts = ArrayList<String>()
        parts += when (milestone(p)) {
            75 -> L.t("Almost there! You passed 75% of the khatma", "اقتربت! تجاوزت ٧٥٪ من الختمة")
            50 -> L.t("Half of the khatma is done, keep going", "أنجزت نصف الختمة، واصل")
            25 -> L.t("A quarter of the khatma is behind you, keep it up", "ربع الختمة خلفك، ثابر")
            else -> L.t("A good start: $p%", "بداية موفقة: ${ar(p)}٪")
        }
        if (k.days > 0) {
            val behind = k.remainingToday(today, st.readToday(today))
            parts += if (behind == 0) L.t("You are on plan today", "أنت على الخطة اليوم") else L.t("$behind ayat left for today's wird", "بقي ${ar(behind)} آية لورد اليوم")
        }
        if (streak >= 2) parts += L.t("$streak days in a row", "${ar(streak)} أيام متتالية")
        return parts.joinToString(" · ")
    }

    /** "٣ س ١٢ د" / "٤٥ د" */
    fun duration(secs: Long): String {
        val m = secs / 60
        val ar = QuranIndex::toArabicDigits
        return if (!L.isAr()) (if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min") else if (m >= 60) "${ar((m / 60).toInt())} س ${ar((m % 60).toInt())} د" else "${ar(m.toInt())} د"
    }
}
