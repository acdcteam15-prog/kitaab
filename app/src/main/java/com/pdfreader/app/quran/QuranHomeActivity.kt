package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Entry of the Quran section: search, "continue reading", the khatma card, and lists of surahs, juz,
 * bookmarks and notes. Everything opens the mushaf ([QuranReaderActivity]) at the chosen ayah.
 */
class QuranHomeActivity : BaseActivity() {

    override val autoBars get() = false

    private lateinit var idx: QuranIndex
    private lateinit var ayat: List<String>
    private val store by lazy { QuranStore.get(this) }
    private lateinit var adapter: QRowAdapter
    private lateinit var th: QTheme
    private val wholeWord = false   // the whole-word option was removed

    private lateinit var search: EditText
    private lateinit var cMain: TextView
    private lateinit var cSub: TextView
    private lateinit var kLabel: TextView
    private lateinit var kMain: TextView
    private lateinit var kSub: TextView
    private val tabs = ArrayList<TextView>()
    private var tab = 0
    private var searching = false
        set(v) { field = v; backFromSearch.isEnabled = v }
    private val backFromSearch = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { searching = false; search.setText(""); refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = intent.getIntExtra(EXTRA_TAB, 0).coerceIn(0, 3)
        th = QuranThemes.current(this)
        adapter = QRowAdapter(th)
        com.pdfreader.app.prayer.PrayerUi.themeWindow(this, th)
        setContentView(QuranUi.text(this, "…", 18f).apply { gravity = Gravity.CENTER })
        // Back closes the search results first
        onBackPressedDispatcher.addCallback(this, backFromSearch)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { idx = QuranData.index(this@QuranHomeActivity); ayat = QuranData.ayat(this@QuranHomeActivity) }
            buildUi()
            refresh()
            QuranSync.pull(this@QuranHomeActivity) { if (it) refresh() }
        }
    }

    private fun buildUi() {
        val P = com.pdfreader.app.prayer.PrayerUi
        val root = P.root(this, th)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(P.dp(context, 6), P.dp(context, 6), P.dp(context, 6), P.dp(context, 6)) }
        top.addView(QuranUi.quranText(this, 27f).apply { text = L.t("The Holy Quran", "القرآن الكريم"); setTextColor(th.ink); setLineSpacing(0f, 1f); setPaddingRelative(P.dp(context, 12), 0, 0, 0) },
            QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(iconRes(this, R.drawable.ic_q_repeat_one, L.t("Memorisation", "الحفظ"), th.accent) { MemorizeActivity.open(this) })
        top.addView(iconRes(this, R.drawable.ic_q_book, L.t("Reading", "القراءة"), th.accent) { chooseReading() })
        top.addView(iconRes(this, R.drawable.ic_q_play, L.t("Reciter", "القارئ"), th.accent) { chooseReciter() })
        root.addView(top)

        // Search: one rounded field, a whole-word chip under it
        val sbox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(th.surface, 18f, context, (th.inkSoft and 0x00FFFFFF) or 0x33000000, 1f)
            setPadding(P.dp(context, 14), 0, P.dp(context, 4), 0)
        }
        search = EditText(this).apply {
            hint = L.t("Search a word or jump: Baqarah 255 · page 50", "ابحث بكلمة أو اذهب: البقرة ٢٥٥ · صفحة ٥٠")
            setHintTextColor((th.inkSoft and 0x00FFFFFF) or 0xAA000000.toInt()); setTextColor(th.ink); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true; background = null
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            layoutDirection = View.LAYOUT_DIRECTION_RTL; textDirection = View.TEXT_DIRECTION_ANY_RTL; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(0, P.dp(context, 14), 0, P.dp(context, 14))
            setOnEditorActionListener { _, action, ev ->
                if (action == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { runSearch(); true } else false
            }
        }
        sbox.addView(search, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sbox.addView(iconRes(this, R.drawable.ic_q_search, L.t("Search", "بحث"), th.accent) { runSearch() })
        root.addView(sbox, QuranUi.lp().apply { setMargins(P.dp(this@QuranHomeActivity, 14), P.dp(this@QuranHomeActivity, 6), P.dp(this@QuranHomeActivity, 14), 0) })
        // Two cards: continue reading and the khitma
        fun infoCard(label: String?, onClick: () -> Unit): Triple<TextView, TextView, TextView> {
            val c = P.card(this, th, 14, 20f)
            val l = P.text(this, label ?: "", 12f, th.accent, true)
            val m = P.text(this, "", 16.5f, th.ink, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, P.dp(context, 4), 0, 0) }
            val sub = P.text(this, "", 12.5f, th.inkSoft).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, P.dp(context, 2), 0, 0) }
            c.addView(l); c.addView(m); c.addView(sub)
            c.setOnClickListener { onClick() }
            c.tag = Triple(l, m, sub)
            cardsRow.addView(c, QuranUi.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (cardsRow.childCount == 0) marginEnd = P.dp(this@QuranHomeActivity, 10) })
            return Triple(l, m, sub)
        }
        cardsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(P.dp(context, 14), P.dp(context, 12), P.dp(context, 14), P.dp(context, 8)) }
        val cc = infoCard(L.t("Continue reading", "متابعة القراءة")) { QuranReaderActivity.open(this, store.state.lastG) }
        cMain = cc.second; cSub = cc.third
        val kc = infoCard(null) { QuranKhatma.show(this, store.state.lastG) { refresh() } }
        kLabel = kc.first; kMain = kc.second; kSub = kc.third
        root.addView(cardsRow)

        // Tabs as chips
        val tabBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(P.dp(context, 10), P.dp(context, 4), P.dp(context, 10), P.dp(context, 8)) }
        listOf(L.t("Surahs", "السور"), L.t("Juz", "الأجزاء"), L.t("Khatmas", "الختمات"), L.t("Notes", "الملاحظات")).forEachIndexed { i, label ->
            val t = TextView(this).apply {
                text = label; gravity = Gravity.CENTER; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, P.dp(context, 9), 0, P.dp(context, 9))
                setOnClickListener { tab = i; searching = false; search.setText(""); refresh() }
            }
            tabs += t
            tabBar.addView(t, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(P.dp(this@QuranHomeActivity, 4), 0, P.dp(this@QuranHomeActivity, 4), 0) })
        }
        root.addView(tabBar)

        val list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        list.clipToPadding = false
        list.setPadding(0, 0, 0, P.dp(this, 20))
        root.addView(list, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(com.pdfreader.app.ui.base.MainBar.bar(this, com.pdfreader.app.ui.base.MainBar.Tab.QURAN), com.pdfreader.app.ui.base.MainBar.params(this))
        setContentView(root)
    }

    private lateinit var cardsRow: LinearLayout

    /** Pop-up to choose the reading (qira'a) the Quran opens in; the reader applies it when it opens. */
    private fun chooseReading() {
        val ui = getSharedPreferences("quran_ui", Context.MODE_PRIVATE)
        val cur = Readings.all.indexOfFirst { it.id == ui.getString("reading", Readings.HAFS) }.coerceAtLeast(0)
        val names = Readings.all.map { r ->
            r.name + if (r.id != Readings.HAFS && ReadingReciters.forReading(r.id).isEmpty()) L.t("  (text only, no audio)", "  (نص بلا صوت)") else ""
        }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Choose the reading", "اختر القراءة"))
            .setSingleChoiceItems(names, cur) { d, i ->
                ui.edit().putString("reading", Readings.all[i].id).apply()
                d.dismiss()
                android.widget.Toast.makeText(this, L.t("The surah will open in the reading ${Readings.all[i].name}", "ستفتح السورة بقراءة ${Readings.all[i].name}"), android.widget.Toast.LENGTH_SHORT).show()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun refresh() {
        if (!::cMain.isInitialized) return
        val st = store.state
        val ar = QuranIndex::toArabicDigits
        cMain.text = idx.label(st.lastG)
        cSub.text = L.t("Page ${idx.pageOf(st.lastG)} · Juz ${idx.juzOf(st.lastG)}", "صفحة ${ar(idx.pageOf(st.lastG))} · الجزء ${ar(idx.juzOf(st.lastG))}")
        val k = st.khatma
        val today = QuranStore.today()
        if (k == null || k.finished) {
            kLabel.text = L.t("Khatma", "الختمة"); kMain.text = L.t("Start tracking a khatma", "ابدأ تتبع ختمة"); kSub.text = L.t("Completed khatmas: ${st.khatmasDone}", "الختمات المكتملة: ${ar(st.khatmasDone)}")
        } else {
            val left = k.remainingToday(today, st.readToday(today))
            kLabel.text = L.t("Khatma ${k.percent()}%", "الختمة ${ar(k.percent())}٪")
            kMain.text = if (k.days <= 0) L.t("Today: ${st.readToday(today)} ayat", "اليوم: ${ar(st.readToday(today))} آية") else if (left == 0) L.t("✅ Today's wird is done", "✅ أتممت ورد اليوم") else L.t("Today's wird: $left ayat left", "ورد اليوم: بقي ${ar(left)} آية")
            kSub.text = st.progressG().takeIf { it >= 0 }?.let { L.t("Mark: ${idx.label(it)}", "العلامة: ${idx.label(it)}") } ?: L.t("Set the progress mark", "ضع علامة التقدم")
        }
        tabs.forEachIndexed { i, t ->
            val on = i == tab && !searching
            t.setTextColor(if (on) th.onAccent else th.inkSoft)
            t.background = if (on) accentFill(th.accent, 20f, this) else rounded(th.surface, 20f, this)
            t.typeface = com.pdfreader.app.ui.base.TextStyle.face(this, on)
        }
        if (searching) return
        adapter.rows = when (tab) {
            0 -> idx.surahs.map { s ->
                QRow(L.t("${s.number}. Surah ${s.name}", "${ar(s.number)}. سورة ${s.name}"),
                    L.t("${if (s.meccan) "Meccan" else "Medinan"} · ${s.ayahCount} ayat · page ${idx.pageOf(s.start)}", "${if (s.meccan) "مكية" else "مدنية"} · ${ar(s.ayahCount)} آية · صفحة ${ar(idx.pageOf(s.start))}")) {
                    QuranReaderActivity.open(this, s.start)
                }
            }
            1 -> (0 until 30).map { j ->
                val g = idx.juzStarts[j]
                QRow(L.t("Juz ${j + 1}", "الجزء ${ar(j + 1)}"), idx.label(g), L.t("p. ${idx.pageOf(g)}", "ص ${ar(idx.pageOf(g))}")) { QuranReaderActivity.open(this, g) }
            }
            2 -> historyRows(st)
            else -> st.activeNotes().map { n ->
                QRow("📝 ${idx.label(n.g)}", n.text) { QuranReaderActivity.open(this, n.g) }
            }.ifEmpty { listOf(QRow(L.t("No notes yet", "لا توجد ملاحظات بعد"), L.t("Tap any ayah, then “Add note”", "اضغط على أي آية ثم «إضافة ملاحظة»")) {}) }
        }
    }

    /** The khitma table: the running khitma, your numbers, then every finished khitma (newest first). */
    private fun historyRows(st: QuranState): List<QRow> {
        val ar = QuranIndex::toArabicDigits
        val today = QuranStore.today()
        val rows = ArrayList<QRow>()
        val k = st.khatma
        val g = st.progressG()
        if (k != null && !k.finished) {
            val day = (today - k.startDay + 1).coerceAtLeast(1).toInt()
            rows += QRow(L.t("🎯 Current khatma · ${k.percent()}%", "🎯 الختمة الحالية · ${ar(k.percent())}٪"),
                (if (g >= 0) L.t("You reached ${idx.label(g)}", "وصلت إلى ${idx.label(g)}") else L.t("No progress mark yet", "لم تضع علامة التقدم بعد")) + L.t(" · Day $day", " · اليوم ${ar(day)}") +
                    (if (k.readSecs >= 60) " · ${QuranStats.duration(k.readSecs)}" else ""), L.t("Continue", "تابع")) { QuranReaderActivity.openMark(this) }
        } else rows += QRow(L.t("🎯 No khatma being tracked", "🎯 لا توجد ختمة قيد التتبع"), L.t("Tap an ayah, then “Khatma progress” to start", "اضغط على آية ثم «تقدم الختمة» لتبدأ"), null) {}
        rows += QRow("💬 ${QuranStats.motivation(st, today)}", null) {}
        val sum = QuranStats.summary(st)
        if (sum.count > 0 && st.khitmas.isNotEmpty()) {
            rows += QRow(L.t("📊 ${sum.count} khatmas · average ${sum.averageDays} days", "📊 ${ar(sum.count)} ختمة · المتوسط ${ar(sum.averageDays)} يوماً"),
                L.t("Fastest ${sum.fastestDays} days · longest ${sum.longestDays} days", "الأسرع ${ar(sum.fastestDays)} يوماً · الأطول ${ar(sum.longestDays)} يوماً")) {}
            rows += QRow(L.t("📈 ${sum.ayatPerDay} ayat a day (about ${Math.round(sum.pagesPerDay).toInt()} pages)", "📈 ${ar(sum.ayatPerDay)} آية يومياً (${ar(Math.round(sum.pagesPerDay).toInt())} صفحات تقريباً)"),
                if (sum.minutesPerDay > 0) L.t("⏱ ${sum.minutesPerDay} min a day · average ${QuranStats.duration(sum.averageReadSecs)} per khatma", "⏱ ${ar(sum.minutesPerDay)} دقيقة يومياً · متوسط ${QuranStats.duration(sum.averageReadSecs)} للختمة") else null) {}
        }
        val streak = QuranStats.streak(st, today)
        if (streak >= 1) rows += QRow(L.t("🔥 $streak days in a row of reading", "🔥 ${ar(streak)} أيام متتالية من القراءة"), null) {}
        val list = st.khitmas.sortedByDescending { it.endDay }
        list.forEachIndexed { i, r ->
            val from = java.time.LocalDate.ofEpochDay(r.startDay); val to = java.time.LocalDate.ofEpochDay(r.endDay)
            rows += QRow(L.t("✅ Khatma ${list.size - i} · ${r.days} days", "✅ ختمة ${ar(list.size - i)} · ${ar(r.days)} يوماً"),
                "$from ← $to" + (if (r.readSecs >= 60) " · ⏱ ${QuranStats.duration(r.readSecs)}" else "") +
                    (if (r.plannedDays > 0) L.t(" · target ${r.plannedDays} days", " · الهدف ${ar(r.plannedDays)} يوماً") else ""),
                L.t("${r.ayat / r.days.coerceAtLeast(1)} ayat/day", "${ar(r.ayat / r.days.coerceAtLeast(1))} آية/يوم")) {}
        }
        if (list.isEmpty()) rows += QRow(L.t("No completed khatmas yet", "لا توجد ختمات مكتملة بعد"), L.t("When the progress mark reaches the last ayah, the khatma is recorded here", "عند وصول علامة التقدم إلى آخر آية تُسجَّل الختمة هنا")) {}
        return rows
    }

    private fun runSearch() {
        val q = search.text.toString().trim()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        if (q.isEmpty()) { searching = false; refresh(); return }
        idx.parseReference(q)?.let { QuranReaderActivity.open(this, it); return }
        searching = true
        refresh()
        lifecycleScope.launch {
            val hits = withContext(Dispatchers.Default) { QuranData.search(this@QuranHomeActivity, q, wholeWord) }
            val ar = QuranIndex::toArabicDigits
            val head = QRow(L.t("Results for “$q”: ${hits.size}${if (hits.size >= 500) "+" else ""} ayat", "نتائج «$q»: ${ar(hits.size)}${if (hits.size >= 500) "+" else ""} آية"), null) {}
            val accent = QuranUi.color(this@QuranHomeActivity, R.attr.kAccent)
            val hlc = (accent and 0x00FFFFFF) or 0x66000000
            adapter.rows = listOf(head) + hits.map { g ->
                val t = android.text.SpannableStringBuilder(com.pdfreader.app.quran.QuranFonts.fix(this@QuranHomeActivity, ayat[g]))
                for (r in ArabicText.highlight(ayat[g], QuranData.searchLine(this@QuranHomeActivity, g), q, wholeWord))
                    t.setSpan(android.text.style.BackgroundColorSpan(hlc), r.first, r.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                QRow(idx.label(g), t, L.t("p. ${idx.pageOf(g)}", "ص ${ar(idx.pageOf(g))}"), quranSubtitle = true) { QuranReaderActivity.open(this@QuranHomeActivity, g) }
            }
        }
    }

    private fun chooseReciter() {
        val cur = Reciters.all.indexOf(Reciters.byId(store.state.reciter))
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Choose the reciter", "اختر القارئ"))
            .setSingleChoiceItems(Reciters.all.map { it.name }.toTypedArray(), cur) { d, i ->
                store.edit { it.reciter = Reciters.all[i].id; it.reciterAt = System.currentTimeMillis() }
                d.dismiss()
            }.show()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        QuranSync.listen(this) { refresh() }
    }

    override fun onPause() {
        super.onPause()
        QuranSync.stopListening()
    }


    companion object {
        const val EXTRA_TAB = "tab"
        /** Opens the Quran home on the khitma table. */
        fun openHistory(ctx: Context) = ctx.startActivity(Intent(ctx, QuranHomeActivity::class.java).putExtra(EXTRA_TAB, 2))
    }
}
