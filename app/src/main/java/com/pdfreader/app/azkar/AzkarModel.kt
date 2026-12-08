package com.pdfreader.app.azkar

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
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
    val guideMb: Int = 0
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
        AzkarSection("morning", "أذكار الصباح", "Morning azkar", com.pdfreader.app.R.drawable.ic_q_sun, daily = true),
        AzkarSection("evening", "أذكار المساء", "Evening azkar", com.pdfreader.app.R.drawable.ic_q_sun, daily = true),
        AzkarSection("sleep", "أذكار النوم", "Azkar before sleep", com.pdfreader.app.R.drawable.ic_q_clock, daily = true),
        AzkarSection("travel", "دعاء السفر", "Travel supplications", com.pdfreader.app.R.drawable.ic_q_compass),
        AzkarSection("istikhara", "دعاء الاستخارة", "Istikhara prayer", com.pdfreader.app.R.drawable.ic_q_book),
        AzkarSection("newborn", "التهنئة بالمولود", "Congratulating on a newborn", com.pdfreader.app.R.drawable.ic_q_note),
        AzkarSection("dua_quran", "الدعاء من القرآن", "Dua from the Quran", com.pdfreader.app.R.drawable.ic_q_book),
        AzkarSection("ruqya", "الرقية الشرعية", "Ruqya", com.pdfreader.app.R.drawable.ic_q_note),
        AzkarSection("dua_sunnah", "الدعاء من السنة", "Dua from the Sunnah", com.pdfreader.app.R.drawable.ic_q_star),
        AzkarSection("salah", "كيفية الصلاة", "How to pray (guide)", com.pdfreader.app.R.drawable.ic_q_mosque, guideFile = "azkar-guide-salah.pdf", guideMb = 13),
        AzkarSection("hajj", "دليل الحج", "Hajj guide", com.pdfreader.app.R.drawable.ic_q_mosque, guideFile = "azkar-guide-hajj.pdf", guideMb = 36),
        AzkarSection("umrah", "دليل العمرة", "Umrah guide", com.pdfreader.app.R.drawable.ic_q_mosque, guideFile = "azkar-guide-umrah.pdf", guideMb = 3)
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
                if (whole) sb.append(" ۝").append(QuranIndex.toArabicDigits(a))
                if (a < q[2]) sb.append(' ')
            }
            return sb.append("﴾").toString()
        }
        return c.t ?: ""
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
    private val sp = ctx.applicationContext.getSharedPreferences("azkar2", Context.MODE_PRIVATE)
    private fun today() = LocalDate.now().toString()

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

    companion object {
        /** Today's total: finished cards of the three daily sections and how many there are. */
        fun overall(ctx: Context): Pair<Int, Int> {
            val st = AzkarStore(ctx); var d = 0; var n = 0
            for (s in AzkarSections.DAILY) { val c = AzkarCards.load(ctx, s.id); d += st.done(s.id, c); n += c.size }
            return d to n
        }
        fun guideFile(ctx: Context, s: AzkarSection): File = File(File(ctx.applicationContext.filesDir, "guides").apply { mkdirs() }, s.guideFile ?: "x.pdf")
    }
}
