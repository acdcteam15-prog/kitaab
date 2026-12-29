package com.pdfreader.app.azkar

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.pdfreader.app.quran.ArabicText
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.ui.base.L
import java.io.File
import java.time.LocalDate

/** One azkar section: a set of cards typed from the guides (assets/azkar/<id>.json), or a big PDF guide downloaded once. */
internal class AzkarSection(
    val id: String,
    val ar: String,
    val en: String,
    val icon: Int,
    /** Daily sections count towards the progress ring on the hub and the home page. */
    val daily: Boolean = false,
    /** For a PDF guide: the file name attached to the "guides" release, and its approximate size in MB. */
    val guideFile: String? = null,
    val guideMb: Int = 0,
    /** A chapter of the Sunnah book (shown under "Daily Sunnah", not in the daily progress). */
    val sunnah: Boolean = false,
    /** Shown on the Duaa page (Dua from the Sunnah, Dua from the Quran, Ruqya) instead of the Azkar page. */
    val duaa: Boolean = false
) {
    val title: String get() = L.t(en, ar)
    val isGuide: Boolean get() = guideFile != null
}

/** A part of a card that is counted on its own (for example 33 + 33 + 34 for the tasbih after sleeping). */
internal class APart(@SerializedName("t") val text: String = "", @SerializedName("n") val n: Int = 1)

/** One card, exactly as the page of the guide: title bar, text, count, hadith box, footnotes. */
internal class ACard(
    val title: String? = null,
    val pre: String? = null,
    /** Quran verses taken from the app's mushaf: [surah, first ayah, last ayah]. */
    val q: List<Int>? = null,
    /** 1 = show the basmala above the verses. */
    val b: Int = 0,
    val t: String? = null,
    val t2: String? = null,
    val parts: List<APart>? = null,
    val items: List<String>? = null,
    val n: Int = 1,
    /** The count line when it is not simply "n times" (e.g. "100 times or 10 times"). */
    val nt: String? = null,
    val tip: String? = null,
    val h: List<String>? = null,
    val f: List<String>? = null
) {
    /** How many taps finish this card. */
    val need: Int get() = parts?.sumOf { it.n } ?: n.coerceAtLeast(1)
}

internal object AzkarSections {
    val ALL: List<AzkarSection> = listOf(
        AzkarSection("morning", "أذكار الصباح", "Morning azkar", com.pdfreader.app.R.drawable.ic_s_sunrise, daily = true),
        AzkarSection("evening", "أذكار المساء", "Evening azkar", com.pdfreader.app.R.drawable.ic_s_sunset, daily = true),
        AzkarSection("sleep", "أذكار النوم", "Azkar before sleep", com.pdfreader.app.R.drawable.ic_s_sleepz, daily = true),
        AzkarSection("night", "أذكار الليل والاستيقاظ", "Night and waking azkar", com.pdfreader.app.R.drawable.ic_s_moon_star),
        AzkarSection("travel", "دعاء السفر", "Travel supplications", com.pdfreader.app.R.drawable.ic_s_travel),
        AzkarSection("istikhara", "دعاء الاستخارة", "Istikhara prayer", com.pdfreader.app.R.drawable.ic_s_scales),
        AzkarSection("newborn", "التهنئة بالمولود", "Congratulating on a newborn", com.pdfreader.app.R.drawable.ic_s_rattle),
        AzkarSection("dua_quran", "الدعاء من القرآن", "Dua from the Quran", com.pdfreader.app.R.drawable.ic_s_quran_dua, duaa = true),
        AzkarSection("ruqya", "الرقية الشرعية", "Ruqya", com.pdfreader.app.R.drawable.ic_s_shield_plus, duaa = true),
        AzkarSection("dua_sunnah", "الدعاء من السنة", "Dua from the Sunnah", com.pdfreader.app.R.drawable.ic_s_doc, duaa = true),
        AzkarSection("s_wake", "سنن الاستيقاظ من النوم", "Sunnahs on waking up", com.pdfreader.app.R.drawable.ic_s_alarm, sunnah = true),
        AzkarSection("s_fajr", "سنن الفجر", "Fajr sunnahs", com.pdfreader.app.R.drawable.ic_s_dawn, sunnah = true),
        AzkarSection("s_morning", "سنن تقال بعد الصباح", "Sunnahs said in the morning", com.pdfreader.app.R.drawable.ic_q_sun, sunnah = true),
        AzkarSection("s_qiyam", "سنن قيام الليل", "Night prayer sunnahs", com.pdfreader.app.R.drawable.ic_s_moon_star, sunnah = true),
        AzkarSection("s_witr", "الوتر وله سنن", "Witr and its sunnahs", com.pdfreader.app.R.drawable.ic_s_candle, sunnah = true),
        AzkarSection("s_sleep", "سنن قبل النوم", "Sunnahs before sleep", com.pdfreader.app.R.drawable.ic_s_bed, sunnah = true),
        AzkarSection("s_toilet", "الدخول والخروج من الحمام", "Entering and leaving the toilet", com.pdfreader.app.R.drawable.ic_s_door2, sunnah = true),
        AzkarSection("s_wudu", "سنن الوضوء", "Sunnahs of wudu", com.pdfreader.app.R.drawable.ic_s_drop, sunnah = true),
        AzkarSection("s_siwak", "السواك", "The siwak", com.pdfreader.app.R.drawable.ic_s_siwak, sunnah = true),
        AzkarSection("s_shoes", "السنة في لبس النعال", "Wearing shoes", com.pdfreader.app.R.drawable.ic_s_shoe, sunnah = true),
        AzkarSection("s_clothes", "سنن اللباس", "Sunnahs of clothing", com.pdfreader.app.R.drawable.ic_s_shirt, sunnah = true),
        AzkarSection("s_home", "الدخول والخروج من البيت", "Entering and leaving home", com.pdfreader.app.R.drawable.ic_s_house, sunnah = true),
        AzkarSection("s_mosque", "سنن الذهاب إلى المسجد", "Going to the mosque", com.pdfreader.app.R.drawable.ic_s_steps, sunnah = true),
        AzkarSection("s_adhan", "سنن الأذان", "Sunnahs of the adhan", com.pdfreader.app.R.drawable.ic_s_minaret, sunnah = true),
        AzkarSection("s_iqama", "سنن الإقامة", "Sunnahs of the iqama", com.pdfreader.app.R.drawable.ic_s_rows, sunnah = true),
        AzkarSection("s_sutra", "الصلاة إلى سترة", "Praying toward a sutra", com.pdfreader.app.R.drawable.ic_s_pole, sunnah = true),
        AzkarSection("s_sutra2", "مسائل حول السترة", "Questions about the sutra", com.pdfreader.app.R.drawable.ic_s_bubble_q, sunnah = true),
        AzkarSection("s_nawafil", "النوافل في اليوم والليلة", "Voluntary prayers of the day", com.pdfreader.app.R.drawable.ic_s_halfcircle, sunnah = true),
        AzkarSection("s_sitting", "الجلوس بعد الصلاة", "Sitting after the prayer", com.pdfreader.app.R.drawable.ic_s_chair, sunnah = true),
        AzkarSection("s_salah_q", "سنن الصلاة القولية", "Spoken sunnahs of the prayer", com.pdfreader.app.R.drawable.ic_s_bubble, sunnah = true),
        AzkarSection("s_salah_f", "سنن الصلاة الفعلية", "Physical sunnahs of the prayer", com.pdfreader.app.R.drawable.ic_s_stand, sunnah = true),
        AzkarSection("s_ruku", "السنن التي تفعل في الركوع", "Sunnahs in ruku", com.pdfreader.app.R.drawable.ic_s_bow, sunnah = true),
        AzkarSection("s_sujud", "السنن التي تفعل في السجود", "Sunnahs in sujud", com.pdfreader.app.R.drawable.ic_s_prostrate, sunnah = true),
        AzkarSection("s_after_salah", "سنن بعد الصلاة", "Sunnahs after the prayer", com.pdfreader.app.R.drawable.ic_s_counter, sunnah = true),
        AzkarSection("s_people", "سنن عند لقاء الناس", "Sunnahs when meeting people", com.pdfreader.app.R.drawable.ic_s_people, sunnah = true),
        AzkarSection("s_food", "سنن الطعام", "Sunnahs of eating", com.pdfreader.app.R.drawable.ic_s_fork, sunnah = true),
        AzkarSection("s_drink", "سنن عند الشرب", "Sunnahs of drinking", com.pdfreader.app.R.drawable.ic_s_glass, sunnah = true),
        AzkarSection("s_home_nawafil", "أداء النوافل في البيت", "Voluntary prayers at home", com.pdfreader.app.R.drawable.ic_s_house_star, sunnah = true),
        AzkarSection("s_majlis", "السنة عند القيام من المجلس", "On leaving a gathering", com.pdfreader.app.R.drawable.ic_s_exit, sunnah = true),
        AzkarSection("s_niyya", "استحضار النية الصالحة", "The good intention", com.pdfreader.app.R.drawable.ic_s_heart, sunnah = true),
        AzkarSection("s_time", "اغتنام الوقت في أكثر من عبادة", "One time, many acts of worship", com.pdfreader.app.R.drawable.ic_s_hourglass, sunnah = true),
        AzkarSection("s_dhikr", "ذكر الله في كل أحيانه", "Remembering Allah at all times", com.pdfreader.app.R.drawable.ic_s_infinity, sunnah = true),
        AzkarSection("s_nima", "التفكر في نعم الله", "Reflecting on Allah's blessings", com.pdfreader.app.R.drawable.ic_s_bulb, sunnah = true),
        AzkarSection("s_khatm", "ختم القرآن في كل شهر", "Finishing the Quran each month", com.pdfreader.app.R.drawable.ic_s_book_check, sunnah = true),
        AzkarSection("s_ruqya", "الرقية الشرعية", "Ruqya from the Quran and Sunnah", com.pdfreader.app.R.drawable.ic_s_shield_check, sunnah = true),
        AzkarSection("s_jumuah_before", "سنن قبل صلاة الجمعة", "Sunnahs before Friday prayer", com.pdfreader.app.R.drawable.ic_q_bell, sunnah = true),
        AzkarSection("s_jumuah", "آداب وسنن يوم الجمعة", "Etiquette and sunnahs of Friday", com.pdfreader.app.R.drawable.ic_s_mimbar, sunnah = true),
        AzkarSection("s_istikhara", "صلاة الاستخارة", "The istikhara prayer", com.pdfreader.app.R.drawable.ic_s_fork_road, sunnah = true),
        AzkarSection("s_khatima", "الخاتمة", "Conclusion", com.pdfreader.app.R.drawable.ic_s_flag, sunnah = true),
        AzkarSection("sunnah1000", "ألف سنة في اليوم والليلة", "1000 Sunnah a day (book)", com.pdfreader.app.R.drawable.ic_q_book, guideFile = "azkar-guide-sunnah.pdf", guideMb = 14),
        AzkarSection("salah", "كيفية الصلاة", "How to pray (guide)", com.pdfreader.app.R.drawable.ic_s_rug, guideFile = "azkar-guide-salah.pdf", guideMb = 13),
        AzkarSection("hajj", "دليل الحج", "Hajj guide", com.pdfreader.app.R.drawable.ic_s_kaaba, guideFile = "azkar-guide-hajj.pdf", guideMb = 36),
        AzkarSection("umrah", "دليل العمرة", "Umrah guide", com.pdfreader.app.R.drawable.ic_s_tawaf, guideFile = "azkar-guide-umrah.pdf", guideMb = 3)
    )
    val DAILY: List<AzkarSection> get() = ALL.filter { it.daily }
    fun get(id: String): AzkarSection? = ALL.firstOrNull { it.id == id }
}

internal object AzkarCards {
    private val cache = HashMap<String, List<ACard>>()
    private const val BASMALA = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"
    const val BASMALA_TEXT = BASMALA

    @Synchronized fun load(ctx: Context, id: String): List<ACard> = cache.getOrPut(id) {
        runCatching {
            ctx.assets.open("azkar/$id.json").bufferedReader(Charsets.UTF_8).use { Gson().fromJson(it, Array<ACard>::class.java).toList() }
        }.getOrDefault(emptyList())
    }

    /** The big text of a card: the mushaf verses with their end marks, or the typed text. */
    fun mainText(ctx: Context, c: ACard): String {
        val q = c.q
        if (q != null && q.size >= 3) {
            val idx = QuranData.index(ctx)
            // Optional 4th/5th numbers: first word of the first ayah, and how many words of the last ayah to keep (0 = all).
            val from = if (q.size > 3) q[3].coerceAtLeast(1) else 1
            val keep = if (q.size > 4) q[4].coerceAtLeast(0) else 0
            val sb = StringBuilder("﴿")
            for (a in q[1]..q[2]) {
                var words = com.pdfreader.app.quran.QuranFonts.fix(ctx, QuranData.ayah(ctx, idx.global(q[0], a))).trim().split(' ').filter { it.isNotEmpty() }
                if (a == q[1] && from > 1) words = words.drop(from - 1)
                var whole = true
                if (a == q[2] && keep in 1 until words.size) { words = words.take(keep); whole = false }
                sb.append(words.joinToString(" "))
                if (whole) sb.append(' ').append(com.pdfreader.app.quran.QuranFonts.endMark(ctx, a))
                if (a < q[2]) sb.append(' ')
            }
            return sb.append("﴾").toString()
        }
        return c.t ?: ""
    }

    /** The verses of a card as plain text for copying: the raw Uthmani words, inside ﴿ ﴾, with ۝ and the number after each full ayah. */
    private fun quranCopy(ctx: Context, c: ACard): String {
        val q = c.q ?: return ""
        val idx = QuranData.index(ctx)
        val from = if (q.size > 3) q[3].coerceAtLeast(1) else 1
        val keep = if (q.size > 4) q[4].coerceAtLeast(0) else 0
        val sb = StringBuilder("﴿")
        for (a in q[1]..q[2]) {
            var words = QuranData.ayah(ctx, idx.global(q[0], a)).trim().split(' ').filter { it.isNotEmpty() }
            if (a == q[1] && from > 1) words = words.drop(from - 1)
            var whole = true
            if (a == q[2] && keep in 1 until words.size) { words = words.take(keep); whole = false }
            sb.append(words.joinToString(" "))
            if (whole && a < q[2]) sb.append(" \u06DD").append(QuranIndex.toArabicDigits(a))
            if (a < q[2]) sb.append(' ')
        }
        return sb.append("﴾").toString()
    }

    /**
     * The text of a card for the clipboard. [full] adds the title, the hadith boxes and the footnotes; otherwise only the dua or dhikr
     * itself (with the surah reference for verses).
     */
    fun copyText(ctx: Context, c: ACard, full: Boolean): String {
        val sb = StringBuilder()
        fun block(s: String?) { if (!s.isNullOrBlank()) { if (sb.isNotEmpty()) sb.append("\n\n"); sb.append(s.trim()) } }
        if (full) { block(c.title); block(c.pre) }
        if (c.q != null && c.q.size >= 3) { block(quranCopy(ctx, c)); block(sourceLine(ctx, c)) }
        else if (c.parts != null) block(c.parts.joinToString("\n") { "${it.text} (${QuranIndex.toArabicDigits(it.n)})" })
        else if (c.items != null) block(c.items.mapIndexed { i, s -> "${QuranIndex.toArabicDigits(i + 1)}. $s" }.joinToString("\n"))
        else block(c.t)
        block(c.t2)
        if (full) {
            countLine(c)?.let { block(it) }
            c.h?.forEach { block(it) }
            c.f?.takeIf { it.isNotEmpty() }?.let { block(it.joinToString("\n")) }
        }
        // with its notes the card keeps the marks (as stars); the dua alone needs none
        return if (full) AzkarNotes.plain(sb.toString()) else AzkarNotes.strip(sb.toString())
    }

    /** "[الإخلاص: ١ – ٤]" under the verses. */
    fun sourceLine(ctx: Context, c: ACard): String? {
        val q = c.q ?: return null
        if (q.size < 3) return null
        val name = QuranData.index(ctx).let { it.surahOf(it.global(q[0], q[1])).name }
        val a = QuranIndex.toArabicDigits(q[1]); val z = QuranIndex.toArabicDigits(q[2])
        return if (q[1] == q[2]) "[$name: $a]" else "[$name: $a – $z]"
    }

    /** "٣ مرّات" like the guide, or the custom count line. */
    fun countLine(c: ACard): String? {
        c.nt?.let { return it }
        if (c.parts != null || c.need <= 1) return null
        val d = QuranIndex.toArabicDigits(c.need)
        return if (c.need in 3..10) "$d مَرَّاتٍ" else "$d مَرَّةً"
    }
}

/** Counts of today, favourites, where the person stopped and the little settings of the reader. */
internal class AzkarStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("azkar2", Context.MODE_PRIVATE)
    private fun today() = LocalDate.now().toString()

    init { migrate(); prune() }

    /** Version 2 put Ayat al-Kursi first in the morning and evening lists: move saved favourites and positions one card on. */
    private fun migrate() {
        if (sp.getInt("data_v", 1) >= 2) return
        val e = sp.edit()
        val moved = favs().map { k ->
            val sec = k.substringBefore(':'); val i = k.substringAfter(':').toIntOrNull()
            if ((sec == "morning" || sec == "evening") && i != null) "$sec:${i + 1}" else k
        }.toSet()
        e.putStringSet("favs", moved)
        for (sec in listOf("morning", "evening")) {
            e.putInt("pos_$sec", sp.getInt("pos_$sec", 0) + 1)
            for (k in sp.all.keys) if (k.startsWith("c_") && k.contains("_${sec}_")) e.remove(k)
        }
        e.putInt("data_v", 2).apply()
    }

    /** Counts older than two months are dropped, so the file does not grow for ever (checked once a day). */
    private fun prune() {
        val stamp = today()
        if (sp.getString("pruned", "") == stamp) return
        val keep = LocalDate.now().minusDays(60).toString()
        val e = sp.edit()
        for (k in sp.all.keys) if (k.startsWith("c_") && k.length > 12 && k.substring(2, 12) < keep) e.remove(k)
        e.putString("pruned", stamp).apply()
    }

    /** A day counts when the morning or the evening azkar were finished that day. */
    fun dayDone(day: LocalDate): Boolean {
        val d = day.toString()
        for (id in listOf("morning", "evening")) {
            val cards = AzkarCards.load(app, id)
            if (cards.isNotEmpty() && cards.indices.all { sp.getInt("c_${d}_${id}_$it", 0) >= cards[it].need }) return true
        }
        return false
    }

    /** Days in a row (up to today, or up to yesterday while today is not finished yet). */
    fun streak(): Int {
        var d = LocalDate.now()
        if (!dayDone(d)) d = d.minusDays(1)
        var n = 0
        while (n < 60 && dayDone(d)) { n++; d = d.minusDays(1) }
        return n
    }

    fun count(section: String, i: Int): Int = sp.getInt("c_${today()}_${section}_$i", 0)
    fun setCount(section: String, i: Int, v: Int) { sp.edit().putInt("c_${today()}_${section}_$i", v).apply() }
    fun resetToday(section: String, size: Int) { val e = sp.edit(); for (i in 0 until size) e.remove("c_${today()}_${section}_$i"); e.apply() }

    /** Cards finished today in [section] out of its [cards]. */
    fun done(section: String, cards: List<ACard>): Int = cards.indices.count { count(section, it) >= cards[it].need }

    var lastSection: String
        get() = sp.getString("last_section", "") ?: ""
        set(v) = sp.edit().putString("last_section", v).apply()
    fun resume(section: String): Int = sp.getInt("pos_$section", 0)
    fun setResume(section: String, i: Int) { sp.edit().putInt("pos_$section", i).putString("last_section", section).apply() }

    fun isFav(section: String, i: Int) = favs().contains("$section:$i")
    fun toggleFav(section: String, i: Int): Boolean {
        val s = favs().toMutableSet(); val k = "$section:$i"
        val on = if (s.contains(k)) { s.remove(k); false } else { s.add(k); true }
        sp.edit().putStringSet("favs", s).apply(); return on
    }
    fun favs(): Set<String> = sp.getStringSet("favs", emptySet()) ?: emptySet()

    var vibrate: Boolean
        get() = sp.getBoolean("vibrate", true)
        set(v) = sp.edit().putBoolean("vibrate", v).apply()
    var autoNext: Boolean
        get() = sp.getBoolean("auto_next", true)
        set(v) = sp.edit().putBoolean("auto_next", v).apply()
    var keepAwake: Boolean
        get() = sp.getBoolean("keep_awake", true)
        set(v) = sp.edit().putBoolean("keep_awake", v).apply()

    /** The reading page: only the words (true), or everything on it like the printed guide. */
    var simplePage: Boolean
        get() = sp.getBoolean("simple_page", true)
        set(v) = sp.edit().putBoolean("simple_page", v).apply()

    /** On the simple page: the hadith and the source stay open once they were opened. The chapters of the Sunnah book show them from the start. */
    fun notesOpen(section: String): Boolean = sp.getBoolean(notesKey(section), section.startsWith("s_"))
    fun setNotesOpen(section: String, on: Boolean) = sp.edit().putBoolean(notesKey(section), on).apply()
    private fun notesKey(section: String) = if (section.startsWith("s_")) "notes_sunnah" else "notes_azkar"

    companion object {
        /** Morning before 3 pm, evening until late, then the azkar before sleep. */
        fun timeSection(): String {
            val h = java.time.LocalTime.now().hour
            return when { h in 3..14 -> "morning"; h in 15..20 -> "evening"; else -> "sleep" }
        }

        /** Today's total: finished cards of the three daily sections and how many there are. */
        fun overall(ctx: Context): Pair<Int, Int> {
            val st = AzkarStore(ctx); var d = 0; var n = 0
            for (s in AzkarSections.DAILY) { val c = AzkarCards.load(ctx, s.id); d += st.done(s.id, c); n += c.size }
            return d to n
        }
        fun guideFile(ctx: Context, s: AzkarSection): File = File(File(ctx.applicationContext.filesDir, "guides").apply { mkdirs() }, s.guideFile ?: "x.pdf")
    }
}

/** One search result: a card of a section, with a short piece of its text. */
internal class AzkarHit(val section: String, val index: Int, val title: String, val snippet: String)

/** Searches the typed cards (without diacritics, like the Quran search). */
internal object AzkarSearch {
    fun find(ctx: Context, query: String): List<AzkarHit> {
        val q = ArabicText.normalize(query)
        if (q.length < 2) return emptyList()
        val out = ArrayList<AzkarHit>()
        for (s in AzkarSections.ALL) {
            if (s.isGuide) continue
            AzkarCards.load(ctx, s.id).forEachIndexed { i, c ->
                if (out.size >= 40) return out
                val main = AzkarCards.mainText(ctx, c)
                val all = listOfNotNull(c.title, c.pre, main, c.t2, c.tip) + (c.items ?: emptyList()) + (c.parts?.map { it.text } ?: emptyList())
                if (ArabicText.normalize(all.joinToString(" ")).contains(q)) out += AzkarHit(s.id, i, s.title, snippet(main.ifBlank { all.joinToString(" ") }))
            }
        }
        return out
    }

    private fun snippet(s: String): String = AzkarNotes.strip(s).replace('\n', ' ').trim().let { if (it.length > 90) it.take(90) + "…" else it }
}
