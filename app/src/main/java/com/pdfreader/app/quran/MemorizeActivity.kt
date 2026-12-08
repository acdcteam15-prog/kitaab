package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Memorisation mode: one ayah at a time. Hide more words step by step, say the ayah from memory, tap a hidden word to check it,
 * count your repetitions, and mark the ayah as memorised. What you memorised is kept on the phone and shown per surah.
 */
class MemorizeActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var idx: QuranIndex
    private lateinit var title: TextView
    private lateinit var ayahTv: TextView
    private lateinit var info: TextView
    private lateinit var repeatBtn: TextView
    private lateinit var doneBtn: TextView
    private lateinit var hideBtn: TextView
    private var g = 0
    private var level = 0
    private var reps = 0
    private val shown = HashSet<Int>()
    private val sp by lazy { getSharedPreferences("memorize", MODE_PRIVATE) }

    private fun done(): MutableSet<String> = HashSet(sp.getStringSet("done", emptySet()) ?: emptySet())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        PrayerUi.themeWindow(this, th)
        g = (savedInstanceState?.getInt("g") ?: intent.getIntExtra(EXTRA_G, sp.getInt("last", 0))).coerceIn(0, QuranIndex.TOTAL - 1)
        build()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { idx = QuranData.index(this@MemorizeActivity); QuranData.ayat(this@MemorizeActivity) }
            show()
        }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("g", g) }

    private fun build() {
        val ctx = this
        val root = PrayerUi.root(ctx, th)
        root.addView(PrayerUi.topBar(ctx, th, L.t("Memorise", "الحفظ"), { finish() }))
        title = PrayerUi.text(ctx, "", 17f, th.accent, true).apply { setPadding(PrayerUi.dp(ctx, 20), PrayerUi.dp(ctx, 4), PrayerUi.dp(ctx, 20), 0); setOnClickListener { pickSurah() } }
        info = PrayerUi.text(ctx, "", 13f, th.inkSoft).apply { setPadding(PrayerUi.dp(ctx, 20), 0, PrayerUi.dp(ctx, 20), PrayerUi.dp(ctx, 8)) }
        ayahTv = QuranUi.quranText(ctx, 28f).apply {
            setTextColor(th.ink); setPadding(PrayerUi.dp(ctx, 20), PrayerUi.dp(ctx, 12), PrayerUi.dp(ctx, 20), PrayerUi.dp(ctx, 12))
            movementMethod = LinkMovementMethod.getInstance(); highlightColor = 0
        }
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(title); addView(info); addView(ayahTv) }
        root.addView(ScrollView(ctx).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        fun row(vararg v: View) = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 4), PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 4))
            v.forEachIndexed { i, x -> addView(x, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = PrayerUi.dp(ctx, 8) }) }
        }
        hideBtn = PrayerUi.pill(ctx, th, L.t("Hide words", "إخفاء كلمات"), true) { level = (level + 1) % 4; shown.clear(); render() }
        val revealBtn = PrayerUi.pill(ctx, th, L.t("Show all", "إظهار الكل"), false) { level = 0; shown.clear(); render() }
        repeatBtn = PrayerUi.pill(ctx, th, L.t("Repeated 0", "كرّرت ٠"), false) { reps++; repeatBtn.text = L.t("Repeated $reps", "كرّرت ${QuranIndex.toArabicDigits(reps)}") }
        doneBtn = PrayerUi.pill(ctx, th, L.t("Memorised", "حفظتها"), false) { toggleDone() }
        root.addView(row(hideBtn, revealBtn))
        root.addView(row(repeatBtn, doneBtn))
        root.addView(row(
            PrayerUi.pill(ctx, th, L.t("› Previous", "› السابقة"), false) { go(g - 1) },
            PrayerUi.pill(ctx, th, L.t("Next ‹", "التالية ‹"), true) { go(g + 1) }))
        root.addView(View(ctx), LinearLayout.LayoutParams(1, PrayerUi.dp(ctx, 12)))
        setContentView(root)
    }

    private fun go(n: Int) { if (n in 0 until QuranIndex.TOTAL) { g = n; level = 0; reps = 0; shown.clear(); show() } }

    private fun show() {
        if (!::idx.isInitialized) return
        sp.edit().putInt("last", g).apply()
        repeatBtn.text = L.t("Repeated $reps", "كرّرت ${QuranIndex.toArabicDigits(reps)}")
        render()
    }

    /** Draws the ayah with some words replaced by a line; a tap on a line shows that word. */
    private fun render() {
        val ar = QuranIndex::toArabicDigits
        val s = idx.surahOf(g)
        title.text = L.t("${s.name} · Ayah ${idx.ayahOf(g)}", "${s.name} · آية ${ar(idx.ayahOf(g))}")
        val words = com.pdfreader.app.quran.QuranFonts.fix(this, QuranData.ayah(this, g)).split(' ').filter { it.isNotEmpty() }
        val sb = SpannableStringBuilder()
        words.forEachIndexed { i, w ->
            if (i > 0) sb.append(' ')
            val hide = i !in shown && when (level) { 1 -> i % 3 == 2; 2 -> i % 2 == 1; 3 -> true; else -> false }
            if (!hide) sb.append(w) else {
                val start = sb.length
                sb.append("ـ".repeat((w.length / 2).coerceIn(3, 6)))
                sb.setSpan(object : ClickableSpan() {
                    override fun onClick(v: View) { shown.add(i); render() }
                    override fun updateDrawState(ds: TextPaint) { ds.color = th.accent; ds.isUnderlineText = false }
                }, start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        sb.append(' ').append(QuranFonts.endMark(this, idx.ayahOf(g)))
        ayahTv.text = sb
        val mem = done()
        val inSurah = (s.start..s.end).count { mem.contains(it.toString()) }
        info.text = L.t("Memorised $inSurah of ${s.ayahCount} in this surah · Level $level of 3", "حفظت ${ar(inSurah)} من ${ar(s.ayahCount)} في هذه السورة · المستوى ${ar(level)} من ٣")
        val has = mem.contains(g.toString())
        doneBtn.text = if (has) L.t("✓ Memorised", "✓ محفوظة") else L.t("Memorised", "حفظتها")
        doneBtn.background = if (has) accentFill(th.accent, 22f, this) else rounded(th.bg, 22f, this, (th.inkSoft and 0x00FFFFFF) or 0x44000000, 1f)
        doneBtn.setTextColor(if (has) th.onAccent else th.ink)
    }

    private fun toggleDone() {
        val mem = done(); val k = g.toString()
        if (!mem.remove(k)) mem.add(k)
        sp.edit().putStringSet("done", mem).apply()
        render()
    }

    private fun pickSurah() {
        val mem = done()
        val names = idx.surahs.map { s -> "${QuranIndex.toArabicDigits(s.number)}. ${s.name}  ·  ${QuranIndex.toArabicDigits((s.start..s.end).count { mem.contains(it.toString()) })}/${QuranIndex.toArabicDigits(s.ayahCount)}" }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Choose a surah", "اختر السورة")).setItems(names) { _, i -> go(idx.surahs[i].start) }.show()
    }

    companion object {
        const val EXTRA_G = "g"
        fun open(ctx: Context, g: Int? = null) {
            val i = Intent(ctx, MemorizeActivity::class.java)
            if (g != null) i.putExtra(EXTRA_G, g)
            ctx.startActivity(i)
        }
    }
}
