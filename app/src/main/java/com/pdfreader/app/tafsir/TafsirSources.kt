package com.pdfreader.app.tafsir

/**
 * The commentaries and translations the Tafsir screen can show. [builtIn] ones are inside the app (always offline);
 * the others are read from the downloaded database (see [TafsirDb]). Table and column names follow the database's own notes.
 */
class TafsirSource(
    val key: String,
    val ar: String,
    /** Short second line: who or what it is. */
    val about: String,
    val builtIn: Boolean,
    val table: String = "",
    /** "sura/aya" tables use these key columns, the others surahNo/ayahNo. */
    val surahCol: String = "",
    val ayahCol: String = "",
    val column: String = "tafsir",
    /** false for English (left to right). */
    val rtl: Boolean = true
) {
    /** The name in the app language. */
    val title: String get() = if (com.pdfreader.app.ui.base.L.isAr()) ar else when (key) {
        "muyassar" -> "Al-Muyassar"; "saadi" -> "Tafsir al-Sa'di"; "katheer" -> "Tafsir Ibn Kathir"; "tabary" -> "Tafsir al-Tabari"
        "baghawy" -> "Tafsir al-Baghawi"; "mukhtasar_ar" -> "Al-Mukhtasar (Arabic)"; "nozool" -> "Reasons of revelation"; else -> ar
    }
}

object TafsirSources {
    const val DB_URL = "https://huggingface.co/datasets/tafsircenter/tafsir-mcp-data/resolve/main/quran.db"
    const val DB_SHA256 = "10e61f615ab5e6a3440e8ecc8ba1dc2273d12cd9048752760fe53a44d191cc27"
    const val DB_BYTES_APPROX = 214L * 1024 * 1024

    val all = listOf(
        TafsirSource("muyassar", "التفسير الميسر", "مجمع الملك فهد · مضمّن في التطبيق", builtIn = true),
        TafsirSource("saadi", "تفسير السعدي", "تيسير الكريم الرحمن", false, "tafsir_saadi", "sura", "aya"),
        TafsirSource("katheer", "تفسير ابن كثير", "تفسير القرآن العظيم", false, "tafsir_katheer", "sura", "aya"),
        TafsirSource("tabary", "تفسير الطبري", "جامع البيان", false, "tafsir_tabary", "sura", "aya"),
        TafsirSource("baghawy", "تفسير البغوي", "معالم التنزيل", false, "tafsir_baghawy", "sura", "aya"),
        TafsirSource("mukhtasar_ar", "المختصر في التفسير", "عربي", false, "QuranTafseer", "surahNo", "ayahNo", "Mukhtasarar"),
        TafsirSource("mukhtasar_en", "Concise commentary", "English · a short commentary, not a literal translation", false, "QuranTafseer", "surahNo", "ayahNo", "Mukhtasaren", rtl = false),
        TafsirSource("mukhtasar_bn", "সংক্ষিপ্ত তাফসীর", "বাংলা · a short commentary, not a literal translation", false, "QuranTafseer", "surahNo", "ayahNo", "Mukhtasarbn", rtl = false),
        TafsirSource("nozool", "أسباب النزول", "الآيات التي لها سبب نزول", false, "ayah_content_nozool", "surahNo", "ayahNo", "nozoolInfo")
    )

    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("tafsir", android.content.Context.MODE_PRIVATE)

    /** Sources the person turned off in Settings (a set of keys). */
    fun disabled(ctx: android.content.Context): Set<String> = prefs(ctx).getStringSet("off", emptySet()) ?: emptySet()

    fun setEnabled(ctx: android.content.Context, key: String, on: Boolean) {
        val off = disabled(ctx).toMutableSet()
        if (on) off.remove(key) else off.add(key)
        prefs(ctx).edit().putStringSet("off", off).apply()
    }

    /** The sources shown as tabs; never empty (Muyassar stays if everything was turned off). */
    fun enabled(ctx: android.content.Context): List<TafsirSource> {
        val off = disabled(ctx)
        return all.filter { it.key !in off }.ifEmpty { listOf(all[0]) }
    }

    fun byKey(k: String) = all.firstOrNull { it.key == k } ?: all[0]
}
