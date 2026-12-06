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
    val names = arrayOf("ذهبي", "أخضر", "أحمر", "أزرق")
    fun argb(i: Int): Int = colors[i.coerceIn(0, colors.size - 1)]
}

data class QNote(var g: Int = 0, var text: String = "", var at: Long = 0, var deleted: Boolean = false)

data class Khatma(
    var startDay: Long = 0,      // epoch day the plan started
    var days: Int = 30,          // planned length
    var startG: Int = 0,         // first ayah of the plan
    var pos: Int = 0,            // next ayah to read (global index); TOTAL = finished
    var finishedDay: Long = -1
) {
    val finished get() = pos >= QuranIndex.TOTAL

    private fun dayIndex(today: Long) = (today - startDay).coerceAtLeast(0)

    /** Where today's wird should end (exclusive) if you follow the plan. */
    fun targetEnd(today: Long): Int {
        val span = (QuranIndex.TOTAL - startG).toLong()
        val d = (dayIndex(today) + 1).coerceAtMost(days.toLong())
        return (startG + (span * d + days - 1) / days).toInt().coerceAtMost(QuranIndex.TOTAL)
    }

    /** Ayat still to read today to stay on plan (0 = done for today). */
    fun remainingToday(today: Long) = max(0, targetEnd(today) - pos)

    /** Ayat per day needed from now on to finish on time. */
    fun neededPerDay(today: Long): Int {
        val left = QuranIndex.TOTAL - pos
        val daysLeft = (startDay + days - today).coerceAtLeast(1)
        return ((left + daysLeft - 1) / daysLeft).toInt()
    }

    fun percent(): Int = if (QuranIndex.TOTAL == startG) 100 else ((pos - startG) * 100 / (QuranIndex.TOTAL - startG)).coerceIn(0, 100)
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
    var reciterAt: Long = 0
) {
    fun activeBookmarks() = bookmarks.values.filter { !it.deleted }.sortedBy { it.g }
    fun activeNotes() = notes.values.filter { !it.deleted && it.text.isNotBlank() }.sortedBy { it.g }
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
        khatma = Khatma(today, days.coerceIn(1, 3650), fromG, fromG); khatmaAt = now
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
        if (k.finished) { k.finishedDay = today; khatmasDone++; return true }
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
                    // Same plan read on two phones: keep the furthest position.
                    val far = if (ka.pos >= kb.pos) ka else kb
                    r.khatma = far.copy(days = if (a.khatmaAt >= b.khatmaAt) ka.days else kb.days)
                    r.khatmaAt = max(a.khatmaAt, b.khatmaAt)
                }
                a.khatmaAt >= b.khatmaAt -> { r.khatma = ka?.copy(); r.khatmaAt = a.khatmaAt }
                else -> { r.khatma = kb?.copy(); r.khatmaAt = b.khatmaAt }
            }
            r.khatmasDone = max(a.khatmasDone, b.khatmasDone)
            r.wird = HashMap(a.wird)
            for ((k, v) in b.wird) r.wird[k] = max(v, r.wird[k] ?: 0)
            if (a.reciterAt >= b.reciterAt) { r.reciter = a.reciter; r.reciterAt = a.reciterAt } else { r.reciter = b.reciter; r.reciterAt = b.reciterAt }
            return r
        }
    }
}
