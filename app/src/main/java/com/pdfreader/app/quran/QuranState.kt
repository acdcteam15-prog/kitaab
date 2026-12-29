package com.pdfreader.app.quran

import kotlin.math.max

/**
 * Everything the Quran section remembers: last position, bookmarks, notes, the khatma plan and daily wird.
 * Plain Kotlin (stored as JSON by [QuranStore], synced by [QuranSync]); every item carries a time so two
 * devices can be merged without losing anything ([merge]). Deleted items are kept as "deleted" markers so a
 * delete on one phone is not undone by the other.
 *
 * All fields have defaults: Gson then uses the no-argument constructor and never leaves a field null.
 */
data class QBookmark(var g: Int = 0, var label: String = "", var at: Long = 0, var deleted: Boolean = false,
                     var color: Int = 0)   // 0 gold, 1 green, 2 red, 3 blue (see [QuranMarks])

/** The colours a mark can have. */
object QuranMarks {
    val colors = intArrayOf(0xFFE0A81C.toInt(), 0xFF2FA36B.toInt(), 0xFFD9534F.toInt(), 0xFF3B82C4.toInt())
    val names: Array<String> get() = if (com.pdfreader.app.ui.base.L.isAr()) arrayOf("ذهبي", "أخضر", "أحمر", "أزرق") else arrayOf("Gold", "Green", "Red", "Blue")
    fun argb(i: Int): Int = colors[i.coerceIn(0, colors.size - 1)]
}

data class QNote(var g: Int = 0, var text: String = "", var at: Long = 0, var deleted: Boolean = false)

/** One finished khitma, kept for the history table. */
data class QKhitma(
    var startDay: Long = 0, var endDay: Long = 0,
    var days: Int = 1,           // days it took (start and end day both count)
    var plannedDays: Int = 0,    // 0 = no target
    var readSecs: Long = 0,      // time with the reader open while reading or listening
    var ayat: Int = QuranIndex.TOTAL,
    var finishedAt: Long = 0
)

data class Khatma(
    var startDay: Long = 0,      // epoch day the plan started
    var days: Int = 30,          // planned length; 0 = no target, only the progress mark
    var startG: Int = 0,         // first ayah of the plan
    var pos: Int = 0,            // next ayah to read (global index); TOTAL = finished
    var finishedDay: Long = -1,
    var readSecs: Long = 0       // time spent on this khitma so far
) {
    val finished get() = pos >= QuranIndex.TOTAL

    private fun dayIndex(today: Long) = (today - startDay).coerceAtLeast(0)

    /** Where today's wird should end (exclusive) if you follow the plan. */
    fun targetEnd(today: Long): Int {
        if (days <= 0) return pos
        val span = (QuranIndex.TOTAL - startG).toLong()
        val d = (dayIndex(today) + 1).coerceAtMost(days.toLong())
        return (startG + (span * d + days - 1) / days).toInt().coerceAtMost(QuranIndex.TOTAL)
    }

    /**
     * Today's wird: what was left when today began, spread over the days left (today included). It is fixed for the whole day, so
     * reading lowers what remains but never the target. [readToday] = ayat counted as read today. (Before 1.42.0 the wird was
     * "where the plan says you should be today", so anyone ahead of the plan saw "today's wird is done" with nothing read.)
     */
    fun wirdToday(today: Long, readToday: Int): Int {
        if (days <= 0) return 0
        val atDawn = (pos - readToday).coerceIn(startG, QuranIndex.TOTAL)
        val daysLeft = (startDay + days - today).coerceAtLeast(1)
        return ((QuranIndex.TOTAL - atDawn + daysLeft - 1) / daysLeft).toInt()
    }

    /** Ayat still to read today (0 = today's wird is really done, i.e. [readToday] reached it). */
    fun remainingToday(today: Long, readToday: Int) = max(0, wirdToday(today, readToday) - readToday)

    /** Ayat per day needed from now on to finish on time. */
    fun neededPerDay(today: Long): Int {
        if (days <= 0) return 0
        val left = QuranIndex.TOTAL - pos
        val daysLeft = (startDay + days - today).coerceAtLeast(1)
        return ((left + daysLeft - 1) / daysLeft).toInt()
    }

    /**
     * Progress in PRINTED PAGES, not ayat: ayat differ hugely in length (one ayah of Al-Baqarah fills a page, a hundred short ones
     * fill another), so counting ayat showed ~51% at page 379 of 604. Now the mark at page 379 reads 62-63%, as the page number says.
     * 100 only when the khitma is finished.
     */
    fun percent(): Int {
        if (finished) return 100
        val a = QuranIndex.pageFraction(startG)
        val total = QuranIndex.pageFraction(QuranIndex.TOTAL) - a
        if (total <= 0.0) return 100
        return Math.round((QuranIndex.pageFraction(pos) - a) * 100.0 / total).toInt().coerceIn(0, 99)
    }

    /** Printed pages still to read (0 when finished). */
    fun pagesLeft(): Int = if (finished) 0 else Math.ceil(QuranIndex.pageFraction(QuranIndex.TOTAL) - QuranIndex.pageFraction(pos)).toInt().coerceAtLeast(0)
}

data class QuranState(
    var lastG: Int = 0,
    var lastAt: Long = 0,
    var bookmarks: MutableMap<String, QBookmark> = HashMap(),
    var notes: MutableMap<String, QNote> = HashMap(),
    var khatma: Khatma? = null,
    var khatmaAt: Long = 0,                 // time the plan was last changed (started, moved, removed)
    var khatmasDone: Int = 0,
    var wird: MutableMap<String, Int> = HashMap(),   // epoch day -> ayat read that day
    var reciter: String = "",
    var reciterAt: Long = 0,
    var khitmas: MutableList<QKhitma> = ArrayList(),   // finished khitmas (history table)
    var readSecs: MutableMap<String, Long> = HashMap() // epoch day -> seconds spent reading / listening
) {
    fun activeBookmarks() = bookmarks.values.filter { !it.deleted }.sortedBy { it.g }
    fun activeNotes() = notes.values.filter { !it.deleted && it.text.isNotBlank() }.sortedBy { it.g }
    /** The favourite ayahs, the newest first. */
    fun favourites() = bookmarks.values.filter { !it.deleted }.sortedByDescending { it.at }
    fun isBookmarked(g: Int) = bookmarks[g.toString()]?.deleted == false
    fun noteOf(g: Int): String? = notes[g.toString()]?.takeIf { !it.deleted && it.text.isNotBlank() }?.text

    fun setLast(g: Int, now: Long) { lastG = g; lastAt = now }

    fun toggleBookmark(g: Int, now: Long, label: String = "", color: Int = 0): Boolean {
        val b = bookmarks[g.toString()]
        val on = b == null || b.deleted
        bookmarks[g.toString()] = QBookmark(g, if (on) label else (b?.label ?: ""), now, !on, if (on) color else (b?.color ?: 0))
        return on
    }

    /** Adds the mark or changes its colour (a re-coloured mark counts as the newest one). */
    fun setBookmark(g: Int, now: Long, color: Int) {
        val b = bookmarks[g.toString()]
        bookmarks[g.toString()] = QBookmark(g, b?.label ?: "", now, false, color.coerceIn(0, QuranMarks.colors.size - 1))
    }

    fun colorOf(g: Int): Int = bookmarks[g.toString()]?.takeIf { !it.deleted }?.color?.coerceIn(0, QuranMarks.colors.size - 1) ?: 0

    /** The mark you touched last: "continue from my mark". */
    fun latestBookmark(): QBookmark? = bookmarks.values.filter { !it.deleted }.maxByOrNull { it.at }

    fun setNote(g: Int, text: String, now: Long) {
        notes[g.toString()] = QNote(g, text.trim(), now, text.isBlank())
    }

    fun startKhatma(today: Long, days: Int, fromG: Int, now: Long) {
        khatma = Khatma(today, if (days <= 0) 0 else days.coerceIn(1, 3650), fromG, fromG); khatmaAt = now
    }

    /** The single khitma-progress mark: the last ayah you have read in this khitma, or -1 when there is none. */
    fun progressG(): Int = khatma?.takeIf { !it.finished && it.pos > it.startG }?.let { it.pos - 1 } ?: -1

    /**
     * Puts the one progress mark ON ayah [g] (it and everything before it counts as read), replacing the old mark, forward or back.
     * Returns true when this finished the khitma (the mark reached the last ayah): it is then added to the history.
     */
    fun setProgress(g: Int, today: Long, now: Long): Boolean {
        val k = khatma ?: return false
        if (k.finished) return false
        val to = (g + 1).coerceIn(k.startG, QuranIndex.TOTAL)
        if (to > k.pos) wird[today.toString()] = (wird[today.toString()] ?: 0) + (to - k.pos)
        k.pos = to; khatmaAt = now
        if (k.finished) { finishKhatma(k, today, now); return true }
        return false
    }

    /** Removes the progress mark (the khitma stays, back at its start). */
    fun clearProgress(now: Long) { khatma?.let { if (!it.finished) { it.pos = it.startG; khatmaAt = now } } }

    private fun finishKhatma(k: Khatma, today: Long, now: Long) {
        k.finishedDay = today; khatmasDone++
        khitmas.add(QKhitma(k.startDay, today, (today - k.startDay + 1).toInt().coerceAtLeast(1), k.days, k.readSecs,
            QuranIndex.TOTAL - k.startG, now))
    }

    /** Adds [secs] of reading / listening to today and to the running khitma. */
    fun addReadTime(today: Long, secs: Long, now: Long) {
        if (secs <= 0) return
        readSecs[today.toString()] = (readSecs[today.toString()] ?: 0) + secs
        khatma?.let { if (!it.finished) it.readSecs += secs }   // not khatmaAt: time must never override a progress mark set on another phone
    }

    fun stopKhatma(now: Long) { khatma = null; khatmaAt = now }

    /**
     * Moves the khatma forward to [newPos] (exclusive end of what was read) and counts the ayat in today's wird.
     * Returns true when this finished the khatma.
     */
    fun advanceKhatma(newPos: Int, today: Long, now: Long): Boolean {
        val k = khatma ?: return false
        if (k.finished || newPos <= k.pos) return false
        val to = newPos.coerceAtMost(QuranIndex.TOTAL)
        wird[today.toString()] = (wird[today.toString()] ?: 0) + (to - k.pos)
        k.pos = to; khatmaAt = now
        if (k.finished) { finishKhatma(k, today, now); return true }
        return false
    }

    fun readToday(today: Long) = wird[today.toString()] ?: 0

    companion object {
        /** Combines two copies (this phone, the cloud). Nothing is lost; for the same item the newest wins. */
        fun merge(a: QuranState, b: QuranState): QuranState {
            val r = QuranState()
            if (a.lastAt >= b.lastAt) { r.lastG = a.lastG; r.lastAt = a.lastAt } else { r.lastG = b.lastG; r.lastAt = b.lastAt }
            r.bookmarks = HashMap(a.bookmarks)
            for ((k, v) in b.bookmarks) { val o = r.bookmarks[k]; if (o == null || v.at > o.at) r.bookmarks[k] = v }
            r.notes = HashMap(a.notes)
            for ((k, v) in b.notes) { val o = r.notes[k]; if (o == null || v.at > o.at) r.notes[k] = v }
            val ka = a.khatma; val kb = b.khatma
            when {
                ka != null && kb != null && ka.startDay == kb.startDay && ka.startG == kb.startG -> {
                    // Same khitma on two phones: the progress mark you set last wins (it can be moved back); time is never lost.
                    val newer = if (a.khatmaAt >= b.khatmaAt) ka else kb
                    r.khatma = newer.copy(readSecs = max(ka.readSecs, kb.readSecs))
                    r.khatmaAt = max(a.khatmaAt, b.khatmaAt)
                }
                a.khatmaAt >= b.khatmaAt -> { r.khatma = ka?.copy(); r.khatmaAt = a.khatmaAt }
                else -> { r.khatma = kb?.copy(); r.khatmaAt = b.khatmaAt }
            }
            r.khatmasDone = max(a.khatmasDone, b.khatmasDone)
            val seen = HashMap<String, QKhitma>()
            for (x in a.khitmas + b.khitmas) { val key = "${x.startDay}/${x.endDay}"; val o = seen[key]; if (o == null || x.readSecs > o.readSecs) seen[key] = x.copy() }
            r.khitmas = ArrayList(seen.values.sortedBy { it.endDay })
            r.readSecs = HashMap(a.readSecs)
            for ((k, v) in b.readSecs) r.readSecs[k] = max(v, r.readSecs[k] ?: 0L)
            r.wird = HashMap(a.wird)
            for ((k, v) in b.wird) r.wird[k] = max(v, r.wird[k] ?: 0)
            if (a.reciterAt >= b.reciterAt) { r.reciter = a.reciter; r.reciterAt = a.reciterAt } else { r.reciter = b.reciter; r.reciterAt = b.reciterAt }
            return r
        }
    }
}
