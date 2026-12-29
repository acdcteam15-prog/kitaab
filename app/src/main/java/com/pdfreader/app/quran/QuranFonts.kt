package com.pdfreader.app.quran

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.res.ResourcesCompat
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.TextStyle

/**
 * The fonts the Quran reader can use. Only the Quran text changes (the azkar cards have their own font choice, see AzkarFonts).
 * Every font is a file in assets/quran/fonts/ (licences: FONTS-LICENSES.txt next to them).
 */
internal object QuranFonts {

    class Opt(
        val id: String, val en: String, val ar: String, val descEn: String, val descAr: String,
        val asset: String?,            // null: the Amiri Quran font from res/font
        val waslaAsAlef: Boolean = false   // the Indo-Pak font has no alef wasla (ٱ): it is shown as a plain alef
    )

    val all = listOf(
        Opt("amiri", "Amiri Quran", "الأميري", "The default Quran font", "الخط الافتراضي للمصحف", null),
        Opt("hafs", "Uthmanic Hafs", "الخط العثماني", "King Fahd Complex, Madinah Mushaf style", "مجمع الملك فهد، على نمط مصحف المدينة", "quran/fonts/kfgqpc_hafs.otf"),
        Opt("tajweed", "Tajweed colours", "المصحف الملوّن", "Colour-coded for Tajweed (needs a phone that draws colour fonts)", "ملوّن بأحكام التجويد (يحتاج هاتفًا يدعم الخطوط الملوّنة)", "quran/fonts/kfgqpc_tajweed.ttf"),
        Opt("indopak", "Indopak", "الخط الهندي", "Traditional Indo-Pak style", "الخط الهندي الباكستاني التقليدي", "quran/fonts/noorehuda_indopak.ttf", waslaAsAlef = true),
        Opt("scheherazade", "Scheherazade", "شهرزاد", "Clear, traditional Naskh", "نسخ واضح وتقليدي", "quran/fonts/scheherazade_new.ttf")
    )

    private const val KEY = "quran_font"
    private val cache = HashMap<String, Typeface>()
    @Volatile private var chosen: String? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("quran_ui", Context.MODE_PRIVATE)

    fun current(ctx: Context): Opt {
        val id = chosen ?: (prefs(ctx).getString(KEY, "amiri") ?: "amiri").also { chosen = it }
        return all.firstOrNull { it.id == id } ?: all[0]
    }

    fun set(ctx: Context, id: String) {
        chosen = id; prefs(ctx).edit().putString(KEY, id).apply()
        com.pdfreader.app.widget.AyahWidget.refresh(ctx); QuranMarkWidget.refreshNow(ctx); com.pdfreader.app.widget.SavedAyatWidget.refresh(ctx)      // the widgets write in this font too
    }

    fun load(ctx: Context, o: Opt = current(ctx)): Typeface = synchronized(cache) {
        cache.getOrPut(o.id) {
            val a = o.asset
            (if (a != null) runCatching { Typeface.createFromAsset(ctx.assets, a) }.getOrNull()
            else runCatching { ResourcesCompat.getFont(ctx, R.font.amiri_quran) }.getOrNull()) ?: Typeface.SERIF
        }
    }

    /** The Indo-Pak font has no Arabic digits, so its ring stayed empty: there the ayah signs are drawn with Amiri Quran, number inside. Null: no need. */
    fun markFace(ctx: Context): Typeface? = if (current(ctx).id == "indopak") load(ctx, all[0]) else null

    private val MARK = Regex("\u06DD[\u0660-\u0669]+")

    /** [s] with every end-of-ayah sign in a font that holds the number inside the ring. */
    fun marks(ctx: Context, s: CharSequence): CharSequence {
        val face = markFace(ctx) ?: return s
        val out = android.text.SpannableStringBuilder(s)
        for (m in MARK.findAll(s)) out.setSpan(QuranTypefaceSpan(face), m.range.first, m.range.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }

    /**
     * The text as the chosen font needs it (same length, so search highlights stay in place).
     * The King Fahd fonts draw the silent-letter sign U+06DF as a big dotted ring with a black dot after the word; their small
     * ring above the alef is U+06E0, so that is used instead (display only: the stored text, copy and share are unchanged).
     */
    /** End-of-ayah sign with its number. The King Fahd fonts already draw the number inside a ring, so adding U+06DD gave a second, empty ring: they get the digits only. */
    fun endMark(ctx: Context, n: Int): String {
        val o = current(ctx)
        val digits = QuranIndex.toArabicDigits(n)
        return if (o.id == "hafs" || o.id == "tajweed") digits else "\u06DD$digits"
    }

    fun fix(ctx: Context, s: String): String {
        val o = current(ctx)
        var t = s
        if (o.id == "hafs" || o.id == "tajweed") t = t.replace('\u06DF', '\u06E0')
        // The Hafs font draws the small low meem U+06ED as the same big dotted ring with a black dot (25:12, 24:60 ...).
        // It has a ready kasra + U+06E2 shape (meem under the kasra), same length, so the text is swapped for display only.
        if (o.id == "hafs") t = t.replace("\u064D\u06ED", "\u0650\u06E2").replace("\u06ED", "\u06E2")
        return if (o.waslaAsAlef) t.replace('ٱ', 'ا') else t
    }

    private const val SAMPLE = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"

    /** One card per font with a preview line, like a font picker; [onPicked] runs after the choice is saved. */
    fun pick(activity: Activity, ink: Int, soft: Int, accent: Int, surface: Int, onPicked: () -> Unit) {
        val d = activity.resources.displayMetrics.density
        val now = current(activity).id
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (8 * d).toInt()) }
        var dlg: AlertDialog? = null
        for (o in all) {
            val on = o.id == now
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 16 * d; setColor(surface)
                    setStroke(((if (on) 2.5f else 1f) * d).toInt(), if (on) accent else (soft and 0x00FFFFFF) or 0x44000000)
                }
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setOnClickListener { set(activity, o.id); dlg?.dismiss(); onPicked() }
            }
            row.addView(TextView(activity).apply {
                text = if (o.waslaAsAlef) SAMPLE.replace('ٱ', 'ا') else SAMPLE
                typeface = load(activity, o); tag = TextStyle.KEEP_FONT
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f); setTextColor(ink)
                textDirection = View.TEXT_DIRECTION_RTL; gravity = Gravity.CENTER
                setPadding(0, 0, 0, (4 * d).toInt())
            })
            row.addView(TextView(activity).apply {
                text = (if (on) "✓  " else "") + L.t(o.en, o.ar)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setTextColor(if (on) accent else ink); setTypeface(typeface, Typeface.BOLD)
                textDirection = View.TEXT_DIRECTION_LOCALE; gravity = Gravity.START
            })
            row.addView(TextView(activity).apply {
                text = L.t(o.descEn, o.descAr)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setTextColor(soft)
                textDirection = View.TEXT_DIRECTION_LOCALE; gravity = Gravity.START
            })
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, (6 * d).toInt(), 0, (6 * d).toInt()) })
        }
        dlg = com.pdfreader.app.ui.base.SheetDialog.Builder(activity).setTitle(L.t("Quran font", "خط المصحف"))
            .setView(ScrollView(activity).apply { addView(list) })
            .setNegativeButton(L.t("Close", "إغلاق"), null).show()
    }
}
