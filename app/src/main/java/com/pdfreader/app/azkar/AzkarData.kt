package com.pdfreader.app.azkar

import android.content.Context
import com.pdfreader.app.quran.QuranData

/**
 * Morning and evening azkar, offline. The Quran parts (Ayat al-Kursi and the last three surahs) are read from the bundled mushaf
 * text, so they are never retyped. The rest are the well-known authentic supplications in short form; check the wording against
 * a trusted book such as Hisn al-Muslim if you want to be sure of it.
 */
object AzkarData {
    class Dhikr(val id: String, val text: String, val times: Int, val note: String = "")

    private class Item(val id: String, val am: String?, val pm: String?, val times: Int, val note: String = "", val quran: List<Pair<Int, Int>>? = null)

    private val items = listOf(
        Item("kursi", null, null, 1, "آية الكرسي", listOf(2 to 255)),
        Item("ikhlas", null, null, 3, "سورة الإخلاص", listOf(112 to 1, 112 to 2, 112 to 3, 112 to 4)),
        Item("falaq", null, null, 3, "سورة الفلق", listOf(113 to 1, 113 to 2, 113 to 3, 113 to 4, 113 to 5)),
        Item("nas", null, null, 3, "سورة الناس", listOf(114 to 1, 114 to 2, 114 to 3, 114 to 4, 114 to 5, 114 to 6)),
        Item("mulk",
            "أصبحنا وأصبح الملك لله والحمد لله، لا إله إلا الله وحده لا شريك له، له الملك وله الحمد وهو على كل شيء قدير، رب أسألك خير ما في هذا اليوم وخير ما بعده، وأعوذ بك من شر ما في هذا اليوم وشر ما بعده، رب أعوذ بك من الكسل وسوء الكبر، رب أعوذ بك من عذاب في النار وعذاب في القبر.",
            "أمسينا وأمسى الملك لله والحمد لله، لا إله إلا الله وحده لا شريك له، له الملك وله الحمد وهو على كل شيء قدير، رب أسألك خير ما في هذه الليلة وخير ما بعدها، وأعوذ بك من شر ما في هذه الليلة وشر ما بعدها، رب أعوذ بك من الكسل وسوء الكبر، رب أعوذ بك من عذاب في النار وعذاب في القبر.", 1),
        Item("bika",
            "اللهم بك أصبحنا، وبك أمسينا، وبك نحيا، وبك نموت، وإليك النشور.",
            "اللهم بك أمسينا، وبك أصبحنا، وبك نحيا، وبك نموت، وإليك المصير.", 1),
        Item("sayyid",
            "اللهم أنت ربي لا إله إلا أنت، خلقتني وأنا عبدك، وأنا على عهدك ووعدك ما استطعت، أعوذ بك من شر ما صنعت، أبوء لك بنعمتك علي، وأبوء بذنبي، فاغفر لي فإنه لا يغفر الذنوب إلا أنت.",
            null, 1, "سيد الاستغفار"),
        Item("radeetu", "رضيت بالله ربًا، وبالإسلام دينًا، وبمحمد صلى الله عليه وسلم نبيًا.", null, 3),
        Item("bismillah", "بسم الله الذي لا يضر مع اسمه شيء في الأرض ولا في السماء وهو السميع العليم.", null, 3),
        Item("afini", "اللهم عافني في بدني، اللهم عافني في سمعي، اللهم عافني في بصري، لا إله إلا أنت.", null, 3),
        Item("hasbi", "حسبي الله لا إله إلا هو عليه توكلت وهو رب العرش العظيم.", null, 7),
        Item("kalimat", null, "أعوذ بكلمات الله التامات من شر ما خلق.", 3),
        Item("afw", "اللهم إني أسألك العفو والعافية في ديني ودنياي وأهلي ومالي.", null, 1),
        Item("subhan", "سبحان الله وبحمده.", null, 100),
        Item("tahlil", "لا إله إلا الله وحده لا شريك له، له الملك وله الحمد وهو على كل شيء قدير.", null, 10),
        Item("istighfar", "أستغفر الله وأتوب إليه.", null, 100),
        Item("salat", "اللهم صل وسلم على نبينا محمد.", null, 10)
    )

    /** The list for the morning ([morning] true) or the evening. */
    fun list(ctx: Context, morning: Boolean): List<Dhikr> {
        val idx = QuranData.index(ctx)
        return items.mapNotNull { it ->
            if (it.quran != null) {
                val text = it.quran.joinToString(" ") { (s, a) -> QuranData.ayah(ctx, idx.global(s, a)) }
                Dhikr(it.id, text, it.times, it.note)
            } else {
                val t = if (morning) it.am else (it.pm ?: it.am)   // one wording for both times unless an evening one is given
                if (t == null) null else Dhikr(it.id, t, it.times, it.note)
            }
        }
    }
}
