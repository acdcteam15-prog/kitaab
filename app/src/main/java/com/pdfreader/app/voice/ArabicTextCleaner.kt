package com.pdfreader.app.voice

/**
 * Turns OCR text of an Arabic book page into text that sounds right when read aloud, and cuts it into
 * sentences for the voice. Pure Kotlin (no Android types) so it is unit-tested on the PC.
 *
 * It only does fixes that are safe on every book. It never "corrects" words: a wrong letter inside a word
 * (for example ث read as ك) cannot be repaired without a dictionary, and a guess could break correct text.
 */
object ArabicTextCleaner {

    private const val ARABIC_INDIC = "٠١٢٣٤٥٦٧٨٩"
    private const val EXT_INDIC = "۰۱۲۳۴۵۶۷۸۹"

    private val bidiAndTatweel = Regex("[‎‏‪-‮⁦-⁩ـ]")

    /** A line that is only digits, dots, dashes or a roman-looking page number: page number or rule line. */
    private val noiseLine = Regex("^[\\s0-9$ARABIC_INDIC$EXT_INDIC.,:;=\\-–—_*•·()\\[\\]IVXLivxl]*$")

    /** Footnote markers in the running text: "(١)", "( 12 )" and the empty "()" left when the digit was lost. */
    private val footnoteMarker = Regex("\\(\\s*[0-9$ARABIC_INDIC$EXT_INDIC]{0,3}\\s*\\)")

    /** A stray digit stuck behind the end of a sentence or quote ("…إلى الله.٤"): a lost closing quote. */
    private val trailingDigit = Regex("([.؟!»])\\s*[0-9$ARABIC_INDIC$EXT_INDIC]{1,2}\\s*$")

    private val dotRun = Regex("\\.(\\s*\\.){1,}")
    private val spaceBeforePunct = Regex("\\s+([.،؛؟!:])")
    private val manySpaces = Regex("\\s{2,}")

    /** Page text → one paragraph of speakable text. Returns "" when nothing speakable is left. */
    fun clean(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val kept = ArrayList<String>()
        for (line in raw.replace(bidiAndTatweel, "").lineSequence()) {
            var l = line.trim()
            if (l.isEmpty()) continue
            if (isNoise(l)) continue
            l = footnoteMarker.replace(l, " ")
            l = trailingDigit.replace(l, "$1")
            l = l.trim()
            if (l.isNotEmpty()) kept += l
        }
        var text = kept.joinToString(" ")
        text = dotRun.replace(text, "…")
        text = spaceBeforePunct.replace(text, "$1")
        text = manySpaces.replace(text, " ")
        return text.trim()
    }

    /** True for lines that carry no words: page numbers, rules, lone digits. */
    fun isNoise(line: String): Boolean {
        val l = line.trim()
        if (l.isEmpty()) return true
        if (l.any { it.isLetter() && it.code > 0x7F }) return false      // has Arabic (or other non-ASCII) letters
        return noiseLine.matches(l) || l.length <= 3
    }

    /**
     * Cuts [text] into pieces for the voice: at sentence ends, and at a space or comma when a piece grows
     * past [maxLen]. Pieces without any letter or digit ("…", ".") are dropped.
     */
    fun sentences(text: String, maxLen: Int = 260): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        fun flush() {
            val s = cur.toString().trim()
            cur.setLength(0)
            if (s.any { it.isLetterOrDigit() }) out += s
        }
        for (ch in text) {
            cur.append(ch)
            val end = ch == '.' || ch == '؟' || ch == '?' || ch == '!' || ch == '؛' || ch == '…'
            when {
                end -> flush()
                cur.length >= maxLen && (ch == ' ' || ch == '،') -> flush()
                cur.length >= maxLen + 80 -> flush()                       // no space at all: hard cut
            }
        }
        flush()
        return out
    }

    /** Convenience: page text straight to voice pieces. */
    fun speakable(raw: String?): List<String> = sentences(clean(raw))
}
