package com.pdfreader.app.tafsir

/**
 * Leaves only the author's own words in a commentary.
 *
 * The database holds texts typed from printed critical editions. The people who edited and typed them put their own notes inside the
 * text, between two signs: ¬note¥ ("في (ن): كذا", "أخرجه أحمد بسنده…", "سقط من م"). Those notes are up to a fifth of Ibn Kathir and
 * al-Tabari. The text also carries HTML line breaks, the brackets the editors put around words taken from another manuscript (the words
 * are the author's, so they stay), folio numbers, and the line "لم يفسرها الشيخ رحمه الله". Checked over every row of the six sources.
 * About twenty notes are broken in the source (one sign is missing, or a note runs over two ayat); they are handled one by one.
 */
internal object TafsirText {
    private const val NOTE = "¬[^¬¥]*¥"
    private const val H = "[\\u064b-\\u0652]*"      // any vowel marks

    private val BR = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val TAG = Regex("</?[a-zA-Z][^<>\\n]{0,60}>")
    private val PAREN_NOTE = Regex("\\(([^()\\n\\d]{1,80})\\)(\\s*$NOTE)")
    private val PAIR = Regex(NOTE)
    private val LINES = Regex("_{5,}[ \\n]*(?:\\(?[*\\d]\\)?[^\\n]*)?")
    private val NOT_EXPLAINED = Regex("(?:\\{[\\d \\-–،]+\\}\\s*)?ل${H}م$H ي${H}ف${H}س${H}ر$H[^\\n]{0,40}الشيخ رحمه[^\\n]*")
    private val ENDS_WITH_AYAH = Regex("\\}\\s*\\.?$")
    private val FOLIO = Regex("\\d{1,3}\\s*\\\\\\s*[أاب]")
    private val JOIN = Regex("(\\s)[=+](?=\\S)")
    private val CITE = Regex("\\[(?=[^\\[\\]\\n]{1,45}:\\s*\\d[^\\[\\]\\n]{0,40}\\])([^\\[\\]\\n]*)\\]")       // [البقرة: 23]
    private val CITE_SURA = Regex("(\\}\\s*)\\[([^\\[\\]\\n]{2,22})\\]")                                       // {…} [مريم]
    private val BRACKETS = Regex("[\\[\\]]")
    private val STAR_HEAD = Regex("(?m)^ *\\(?\\*\\)? *(?=القول)")
    private val STAR_LINE = Regex("(?m)^[ *]+$")
    private val STAR_AYAH = Regex("\\{\\s*\\*\\s*")
    private val LEFT = Regex("[<>¬¥]")
    private val SPACES = Regex("[ \\t]+")
    private val SPACE_BEFORE = Regex(" +([،؛:.!؟?»)\\]\\}])(?!\\.)")
    private val COMMA_DOT = Regex("([،؛:])\\.(?!\\.)")
    private val TWO_DOTS = Regex("(^|[^.])\\.\\.(?!\\.)")
    private val LINE_EDGES = Regex(" *\\n *")
    private val EMPTY_LINES = Regex("\\n{2,}")

    // the broken notes
    private val EMPTY_MARK = Regex("\\(¬\\)|¬(?= )")
    private val NOTE_IN_PARENS = Regex("\\(¬[^()]*\\)")
    private val K_19_56 = Regex("¬أخرجه الثوري بسنده[^\\n]*?(?=، وقال العوفي)")
    private val K_21_87 = Regex("¬قول ابن عباس أخرجه الطبري بسند فيه ابن حميد[^\\n]*?اب(?=وقال سالم)")
    private val K_39_36 = Regex("¬أخرجه الترمذي من طريق أبي هاني[^¬¥]*?ووافقه الذهبي")
    private val TO_LINE_END = Regex("¬[^\\n]*")
    private val CLOSE_NO = Regex("¥(\\s*\\(\\d\\)\\.?)?")
    private val AFTER_CLOSE = Regex("^[\\s.:،؛)\\}(\\d]*")

    /** [raw] as it is in the database, for the source [key]. */
    fun clean(raw: String, key: String): String {
        var t = raw.replace("\r", "").replace(BR, "\n").replace(TAG, "").replace("&nbsp;", " ").replace('\u00a0', ' ')
        // in al-Tabari the round brackets also mark another reading, so there they stay
        if (key != "tabary") t = t.replace(PAREN_NOTE, "$1$2")
        t = t.replace(PAIR, "")
        if ('¬' in t || '¥' in t) t = broken(t, key)
        t = t.replace(LINES, "")
        if (key == "saadi") {
            val u = t.replace(NOT_EXPLAINED, "").trim()
            if (u != t.trim() && ENDS_WITH_AYAH.containsMatchIn(u)) return ""   // only the ayah is left
            t = u
        }
        if (key == "baghawy") t = t.replace(FOLIO, " ").replace(JOIN, "$1")
        t = t.replace(CITE, "\u0002$1\u0003").replace(CITE_SURA, "$1\u0002$2\u0003").replace(BRACKETS, "").replace('\u0002', '[').replace('\u0003', ']')
        t = t.replace(STAR_HEAD, "").replace(STAR_LINE, "").replace(STAR_AYAH, "{").replace(LEFT, "")
        return t.replace(SPACES, " ").replace(SPACE_BEFORE, "$1").replace(COMMA_DOT, "$1").replace(TWO_DOTS, "$1.")
            .replace(LINE_EDGES, "\n").replace(EMPTY_LINES, "\n").trim()
    }

    /** One sign of a pair is missing: the note ends with its line, or began in the ayah before. */
    private fun broken(s: String, key: String): String {
        var t = s.replace(EMPTY_MARK, "").replace(NOTE_IN_PARENS, "")
        t = t.replace(K_19_56, "").replace(K_21_87, ". ").replace(K_39_36, "").replace(TO_LINE_END, "")
        val i = t.lastIndexOf('¥')
        if (i < 0) return t
        return if (key == "tabary") t.replace(CLOSE_NO, "") else t.substring(i + 1).replace(AFTER_CLOSE, "")
    }

    // ── the ayah a commentary opens with: it is already on the card above, so it is not shown again
    private val OPENING = Regex(
        "^[\\s*.:،؛\\-()\\d]*(?:\\{[\\d٠-٩ \\-–،]+\\}\\s*)?" +
            "(?:(?:(?:القول في تأويل|يقول|قال)\\s*)?(?:وقوله|قوله|الله)?(?:\\s*(?:عز ذكره|تعالى|جل ثناؤه|عز وجل))*\\s*:?\\s*)?" +
            "[{﴿]([^{}﴿﴾]{2,})[}﴾]"
    )
    private val AFTER_AYAH = Regex("^(?:\\s|[.:،؛*]|\\([\\d٠-٩]+\\))+")

    /** The letters that mushaf spelling and ordinary spelling share: no vowels, and none of ا و ي ء which the two write differently. */
    private fun bones(s: String): String {
        val b = StringBuilder(s.length)
        for (c in s) when (c) {
            'ا', 'أ', 'إ', 'آ', 'ٱ', 'و', 'ؤ', 'ي', 'ى', 'ئ', 'ء', 'ـ' -> {}
            'ة' -> b.append('ه')
            in 'ب'..'غ', in 'ف'..'ه' -> b.append(c)
        }
        return b.toString()
    }

    private fun near(a: String, b: String): Boolean {
        val limit = maxOf(1, b.length / 8)
        if (a.isEmpty() || kotlin.math.abs(a.length - b.length) > limit) return false
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length] <= limit
    }

    /** True when [want] stands somewhere inside [hay], with a few letters of difference allowed. */
    private fun within(hay: String, want: String): Boolean {
        if (want.length > hay.length + want.length / 8) return false
        val limit = want.length / 8
        var prev = IntArray(want.length + 1) { it }
        var cur = IntArray(want.length + 1)
        for (c in hay) {
            cur[0] = 0       // a match may begin at any letter of the quotation
            for (j in 1..want.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (c == want[j - 1]) 0 else 1)
            if (cur[want.length] <= limit) return true
            val t = prev; prev = cur; cur = t
        }
        return false
    }

    /**
     * [text] without the quotations it starts with that only repeat what the card above already shows: the whole ayah (once or more),
     * or a group of ayat that has this ayah in it. A quotation of a part of the ayah is the author's commentary and stays.
     * [number] is the ayah's number in its surah, as groups are written "… (31) … (32)".
     */
    fun withoutOpeningAyah(text: String, ayah: String, number: Int): String {
        val want = bones(ayah)
        if (want.isEmpty()) return text
        val numbered = Regex("\\(\\s*(?:$number|${com.pdfreader.app.quran.QuranIndex.toArabicDigits(number)})\\s*\\)")
        var t = text
        while (true) {
            val m = OPENING.find(t) ?: break
            val quote = m.groupValues[1]
            val q = bones(quote)
            val whole = near(q, want)
            // a very short ayah can be found by chance inside a longer one, so it has to open the quotation or carry its number
            val group = !whole && q.length > want.length && (numbered.containsMatchIn(quote) ||
                if (want.length >= 10) within(q, want) else q.startsWith(want) && quote.contains('('))
            if (!whole && !group) break
            t = t.substring(m.range.last + 1).replace(AFTER_AYAH, "")
        }
        return t
    }

    /** A run of the shown text that is drawn in its own way. */
    class Mark(val start: Int, val end: Int, val ayah: Boolean)

    private val RUN = Regex("\\{([^{}]{2,})\\}|_([^_\\n]{1,200})_")

    /** The text to show, and where its verses ({…} becomes ﴿…﴾) and stressed words (_…_ of al-Mukhtasar) are. */
    fun marks(t: String): Pair<String, List<Mark>> {
        val sb = StringBuilder(t.length); val out = ArrayList<Mark>(); var from = 0
        for (m in RUN.findAll(t)) {
            sb.append(t, from, m.range.first); from = m.range.last + 1
            val a = sb.length
            if (m.groupValues[1].isNotEmpty()) { sb.append('﴿').append(m.groupValues[1].trim()).append('﴾'); out.add(Mark(a, sb.length, true)) }
            else { sb.append(m.groupValues[2]); out.add(Mark(a, sb.length, false)) }
        }
        sb.append(t, from, t.length)
        return sb.toString() to out
    }
}
