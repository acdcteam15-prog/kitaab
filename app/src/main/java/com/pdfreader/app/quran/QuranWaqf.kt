package com.pdfreader.app.quran

import android.content.Context
import android.text.Spannable
import android.text.style.ForegroundColorSpan
import com.pdfreader.app.ui.base.L

/**
 * The stop (waqf) signs of the printed Madani mushaf: ۖ ۗ ۚ ۘ ۛ, and ۙ (لا, do not stop here) of its first edition.
 * The bundled Hafs text carries none, so assets/quran/waqf.txt lists, for 4,272 places, the ayah (global index), the word and the sign
 * (taken from the Tanzil Uthmani text with pause marks and matched word by word to quran.txt). A sign is added at the end of its word
 * with no space, so the number of words, the printed-page layout, the audio timings and the search highlight are all unchanged.
 * assets/quran/waqf_la.txt lists the 67 places of ۙ in the same form. The newer Madani print dropped that sign, so it has a switch of
 * its own ([la]); where the newer print has another sign on the same word (74:31) the newer one is kept.
 * The Indo-Pak font has its own stop signs and no glyphs for these, so it is left as it was.
 */
internal object QuranWaqf {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("quran_ui", Context.MODE_PRIVATE)

    /** Show the stop marks (on by default). */
    fun on(ctx: Context) = prefs(ctx).getBoolean("waqf", true)
    fun setOn(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("waqf", v).apply()

    /** Show the "do not stop" sign ۙ of the first Madani edition (on by default). */
    fun la(ctx: Context) = prefs(ctx).getBoolean("waqf_la", true)
    fun setLa(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("waqf_la", v).apply()

    /** Draw the marks in the accent colour (list view only; off by default). */
    fun colored(ctx: Context) = prefs(ctx).getBoolean("waqf_color", false)
    fun setColored(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("waqf_color", v).apply()

    /** True when the text of the Quran should carry the marks right now. */
    fun enabled(ctx: Context) = on(ctx) && QuranFonts.current(ctx).id != "indopak"

    fun isMark(c: Char) = c in 'ۖ'..'ۛ'

    /** [base] with every sign put at the end of its word; [la]: with the "do not stop" signs too. */
    fun build(ctx: Context, base: List<String>, la: Boolean): List<String> {
        val marked = add(ctx, base, "quran/waqf.txt")
        return if (la) add(ctx, marked, "quran/waqf_la.txt") else marked
    }

    private fun add(ctx: Context, base: List<String>, file: String): List<String> {
        val out = ArrayList<String>(base)
        val words = HashMap<Int, MutableList<String>>()
        ctx.assets.open(file).bufferedReader(Charsets.UTF_8).useLines { seq ->
            var g = -1
            var w: MutableList<String>? = null
            for (line in seq) {
                val p = line.trim().split(' ')
                if (p.size != 3) continue
                val gi = p[0].toIntOrNull() ?: continue
                val wi = p[1].toIntOrNull() ?: continue
                if (gi < 0 || gi >= out.size) continue
                if (gi != g) { g = gi; w = words.getOrPut(gi) { out[gi].split(' ').toMutableList() } }
                val list = w ?: continue
                if (wi in list.indices && list[wi].none { isMark(it) }) list[wi] = list[wi] + p[2]
            }
        }
        for ((gi, list) in words) out[gi] = list.joinToString(" ")
        return out
    }

    /**
     * Colours the signs inside [text] from [from] on. A sign is a combining mark: it is coloured together with the letter it sits on
     * (the last letter of its word) so the font still draws it in the right place.
     */
    fun colorMarks(text: Spannable, from: Int, color: Int) {
        var i = from
        while (i < text.length) {
            if (isMark(text[i])) {
                var s = i
                while (s > from && isCombining(text[s - 1])) s--
                if (s > from) s--                       // the base letter itself
                text.setSpan(ForegroundColorSpan(color), s, i + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            i++
        }
    }

    private fun isCombining(c: Char) = c in 'ً'..'ٟ' || c == 'ٰ' || c in 'ۖ'..'ۭ'

    /** What each sign means, for the legend. */
    class Sign(val mark: String, val name: String, val en: String, val ar: String)
    val legend = listOf(
        Sign("ۖ", "صلى", "Continuing is better (stopping is allowed)", "الوصل أولى"),
        Sign("ۗ", "قلى", "Stopping is better (continuing is allowed)", "الوقف أولى"),
        Sign("ۚ", "ج", "Stopping and continuing are equal", "جائز الوقف والوصل"),
        Sign("ۘ", "م", "A required stop", "لازم الوقف"),
        Sign("ۙ", "لا", "Do not stop here: carry on reading. If you ran out of breath, go back a little and join", "لا تقف هنا: صِل القراءة، فإن انقطع نفسك فارجع قليلًا ثم صِل"),
        Sign("ۛ", "∴", "Stop at one of the two places, not both", "المعانقة: الوقف على أحد الموضعين")
    )

    /** Settings sheet: the two switches and the legend. [changed] runs after the person leaves with a different setting. */
    fun show(activity: android.app.Activity, th: QTheme, changed: () -> Unit) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        var on = on(activity); var la = la(activity); var color = colored(activity)
        val box = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL; layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        fun check(label: String, v: Boolean, f: (Boolean) -> Unit) = android.widget.CheckBox(activity).apply {
            text = label; isChecked = v; setTextColor(th.ink); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            setOnCheckedChangeListener { _, b -> f(b) }
        }
        box.addView(check(L.t("Show the stop marks", "إظهار علامات الوقف"), on) { on = it })
        box.addView(check(L.t("Show «لا» (do not stop), as in the first Madinah edition", "إظهار علامة «لا» (الوقف الممنوع) كما في الطبعة الأولى لمصحف المدينة"), la) { la = it })
        box.addView(check(L.t("Colour the marks (list view)", "تلوين العلامات (عرض القائمة)"), color) { color = it })
        if (QuranFonts.current(activity).id == "indopak")
            box.addView(android.widget.TextView(activity).apply {
                text = L.t("The Indo-Pak font has no glyphs for these marks; choose another Quran font to see them.", "الخط الهندي لا يحتوي رموز العلامات؛ اختر خطًا آخر لتظهر.")
                setTextColor(th.accent); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f); setPadding(0, dp(4), 0, dp(4))
            })
        box.addView(android.widget.TextView(activity).apply {
            text = L.t("What the signs mean", "معاني العلامات"); setTextColor(th.accent); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = com.pdfreader.app.ui.base.TextStyle.face(context, true); setPadding(0, dp(14), 0, dp(6))
        })
        val face = QuranFonts.load(activity)
        for (s in legend) {
            val row = android.widget.LinearLayout(activity).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL; setPadding(0, dp(5), 0, dp(5))
            }
            row.addView(android.widget.TextView(activity).apply {
                text = "ـ" + s.mark; typeface = face; tag = com.pdfreader.app.ui.base.TextStyle.KEEP_FONT
                setTextColor(th.accent); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 26f); gravity = android.view.Gravity.CENTER
                minWidth = dp(44)
            })
            row.addView(android.widget.TextView(activity).apply {
                text = s.name; setTextColor(th.ink); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = com.pdfreader.app.ui.base.TextStyle.face(context, true); minWidth = dp(40); setPadding(dp(6), 0, dp(6), 0)
            })
            row.addView(android.widget.TextView(activity).apply {
                text = L.t(s.en, s.ar); setTextColor(th.inkSoft); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f)
            }, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        }
        com.pdfreader.app.ui.base.SheetDialog.Builder(activity).setTitle(L.t("Stop marks", "علامات الوقف"))
            .setView(android.widget.ScrollView(activity).apply { addView(box) })
            .setPositiveButton(L.t("Done", "تم")) { _, _ ->
                val was = listOf(on(activity), la(activity), colored(activity))
                setOn(activity, on); setLa(activity, la); setColored(activity, color)
                if (was != listOf(on, la, color)) changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }
}
