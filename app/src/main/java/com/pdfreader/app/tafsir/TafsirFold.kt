package com.pdfreader.app.tafsir

/**
 * Makes a text comparable for search: no vowel marks, one form of alef / ya / ta marbuta / hamza seats, digits as 0-9, and every sign or
 * line break as one space. Plain Kotlin, one pass, because a search goes through tens of millions of letters.
 */
internal object TafsirFold {
    /** [text] is the comparable form; its letter i stood at [at] (i) in the original. */
    class Folded(val text: String, val at: IntArray)

    /** The comparable form of a text as shown on the page, with the way back to its letters. */
    fun map(s: String): Folded {
        val out = StringBuilder(s.length); val at = IntArray(s.length); var n = 0
        for (i in s.indices) {
            val c = one(s[i])
            if (c == SKIP || (c == ' ' && (n == 0 || out[n - 1] == ' '))) continue
            out.append(c); at[n++] = i
        }
        return Folded(out.toString(), at.copyOf(n))
    }

    /** The comparable form of a text as the database holds it: the editors' notes (¬…¥) and the HTML tags are passed over. */
    fun raw(s: String): String {
        val out = StringBuilder(s.length); var i = 0; val len = s.length
        while (i < len) {
            val ch = s[i]
            if (ch == '¬') { val e = s.indexOf('¥', i); if (e > 0) { i = e + 1; continue } }
            if (ch == '<') { val e = s.indexOf('>', i); if (e in (i + 1)..(i + 60)) { i = e + 1; if (out.isNotEmpty() && out[out.length - 1] != ' ') out.append(' '); continue } }
            val c = one(ch); i++
            if (c == SKIP || (c == ' ' && (out.isEmpty() || out[out.length - 1] == ' '))) continue
            out.append(c)
        }
        return out.toString()
    }

    fun query(q: String): String = map(q).text.trim()

    private const val SKIP = '\u0000'

    private fun one(c: Char): Char = when (c) {
        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
        'ى', 'ئ' -> 'ي'
        'ؤ' -> 'و'
        'ة' -> 'ه'
        in 'ا'..'غ', in 'ف'..'ي', 'ء' -> c
        in '\u064b'..'\u065f', '\u0670', in '\u06d6'..'\u06ed', 'ـ', '_', '\u200f', '\u200e', '\u200c', '\u200d', '\r' -> SKIP
        in '٠'..'٩' -> '0' + (c - '٠')
        else -> if (c.isLetterOrDigit() || c in '\u0980'..'\u09ff') c.lowercaseChar() else ' '
    }
}
