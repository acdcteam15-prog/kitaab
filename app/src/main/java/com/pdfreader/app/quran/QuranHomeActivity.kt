package com.pdfreader.app.quran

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

    private lateinit var idx: QuranIndex
    private lateinit var ayat: List<String>
    private val store by lazy { QuranStore.get(this) }
    private val adapter = QRowAdapter()

    private lateinit var search: EditText
    private lateinit var whole: CheckBox
    private lateinit var continueCard: TextView
    private lateinit var khatmaCard: TextView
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
        val root = QuranUi.vertical(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(QuranUi.color(context, R.attr.kBackground))
        }
        val top = QuranUi.horizontal(this).apply {
            setPadding(QuranUi.dp(context, 4), QuranUi.dp(context, 4), QuranUi.dp(context, 12), QuranUi.dp(context, 4))
            setBackgroundColor(QuranUi.color(context, R.attr.kSurface))
        }
        top.addView(QuranUi.iconButton(this, "→", "رجوع") { finish() })
        top.addView(QuranUi.quranText(this, 24f).apply { text = "القرآن الكريم"; setLineSpacing(0f, 1f) },
            QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(QuranUi.iconButton(this, "🕌", "مواقيت الصلاة") { startActivity(Intent(this, com.pdfreader.app.prayer.PrayerActivity::class.java)) })
        top.addView(QuranUi.iconButton(this, "📖", "القراءة") { chooseReading() })
        top.addView(QuranUi.iconButton(this, "🎙", "القارئ") { chooseReciter() })
        root.addView(top)

        // Search
        val sbar = QuranUi.horizontal(this).apply { setPadding(QuranUi.dp(context, 12), QuranUi.dp(context, 8), QuranUi.dp(context, 12), 0) }
        search = EditText(this).apply {
            hint = "ابحث بكلمة، أو اكتب: البقرة 255 ، 2:255 ، صفحة 50"
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setOnEditorActionListener { _, action, ev ->
                if (action == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { runSearch(); true } else false
            }
        }
        sbar.addView(search, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sbar.addView(QuranUi.iconButton(this, "🔍", "بحث") { runSearch() })
        root.addView(sbar)
        whole = CheckBox(this).apply { text = "كلمة كاملة"; setPadding(QuranUi.dp(context, 4), 0, 0, 0) }
        root.addView(whole, QuranUi.lp().apply { marginStart = QuranUi.dp(this@QuranHomeActivity, 12) })

        // Cards
        val cards = QuranUi.horizontal(this).apply { setPadding(QuranUi.dp(context, 12), QuranUi.dp(context, 4), QuranUi.dp(context, 12), QuranUi.dp(context, 8)) }
        continueCard = cardText().apply { setOnClickListener { QuranReaderActivity.open(this@QuranHomeActivity, store.state.lastG) } }
        khatmaCard = cardText().apply { setOnClickListener { QuranKhatma.show(this@QuranHomeActivity, store.state.lastG) { refresh() } } }
        cards.addView(continueCard, QuranUi.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = QuranUi.dp(this@QuranHomeActivity, 8) })
        cards.addView(khatmaCard, QuranUi.lp(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        root.addView(cards)

        // Tabs
        val tabBar = QuranUi.horizontal(this).apply { setPadding(QuranUi.dp(context, 8), 0, QuranUi.dp(context, 8), 0) }
        listOf("السور", "الأجزاء", "الختمات", "الملاحظات").forEachIndexed { i, label ->
            val t = QuranUi.text(this, label, 15f, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, QuranUi.dp(context, 10), 0, QuranUi.dp(context, 10))
                setOnClickListener { tab = i; searching = false; search.setText(""); refresh() }
            }
            tabs += t
            tabBar.addView(t, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(tabBar)

        val list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        root.addView(list, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    /** Pop-up to choose the reading (qira'a) the Quran opens in; the reader applies it when it opens. */
    private fun chooseReading() {
        val ui = getSharedPreferences("quran_ui", Context.MODE_PRIVATE)
        val cur = Readings.all.indexOfFirst { it.id == ui.getString("reading", Readings.HAFS) }.coerceAtLeast(0)
        val names = Readings.all.map { r ->
            r.name + if (r.id != Readings.HAFS && ReadingReciters.forReading(r.id).isEmpty()) "  (نص بلا صوت)" else ""
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("اختر القراءة")
            .setSingleChoiceItems(names, cur) { d, i ->
                ui.edit().putString("reading", Readings.all[i].id).apply()
                d.dismiss()
                android.widget.Toast.makeText(this, "ستفتح السورة بقراءة ${Readings.all[i].name}", android.widget.Toast.LENGTH_SHORT).show()
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun cardText() = QuranUi.text(this, "", 14f).apply {
        background = QuranUi.card(context, R.attr.kCardBg, 14, R.attr.kDivider)
        val p = QuranUi.dp(context, 12); setPadding(p, p, p, p)
        minLines = 3
    }

    private fun refresh() {
        if (!::continueCard.isInitialized) return
        val st = store.state
        val ar = QuranIndex::toArabicDigits
        continueCard.text = "📖 متابعة القراءة\n${idx.label(st.lastG)}\nصفحة ${ar(idx.pageOf(st.lastG))} · الجزء ${ar(idx.juzOf(st.lastG))}"
        val k = st.khatma
        val today = QuranStore.today()
        khatmaCard.text = if (k == null || k.finished) "🎯 الختمة\nابدأ تتبع ختمة\nالختمات: ${ar(st.khatmasDone)}"
        else {
            val left = k.remainingToday(today)
            "🎯 الختمة ${ar(k.percent())}٪\n" +
                (if (k.days <= 0) "اليوم: ${ar(st.readToday(today))} آية" else if (left == 0) "✅ أتممت ورد اليوم" else "ورد اليوم: بقي ${ar(left)} آية") +
                "\n" + (st.progressG().takeIf { it >= 0 }?.let { "العلامة: ${idx.label(it)}" } ?: "ضع علامة التقدم")
        }
        tabs.forEachIndexed { i, t ->
            t.setTextColor(QuranUi.color(this, if (i == tab && !searching) R.attr.kAccent else R.attr.kTextSecondary))
        }
        if (searching) return
        adapter.rows = when (tab) {
            0 -> idx.surahs.map { s ->
                QRow("${ar(s.number)}. سورة ${s.name}",
                    "${if (s.meccan) "مكية" else "مدنية"} · ${ar(s.ayahCount)} آية · صفحة ${ar(idx.pageOf(s.start))}") {
                    QuranReaderActivity.open(this, s.start)
                }
            }
            1 -> (0 until 30).map { j ->
                val g = idx.juzStarts[j]
                QRow("الجزء ${ar(j + 1)}", idx.label(g), "ص ${ar(idx.pageOf(g))}") { QuranReaderActivity.open(this, g) }
            }
            2 -> historyRows(st)
            else -> st.activeNotes().map { n ->
                QRow("📝 ${idx.label(n.g)}", n.text) { QuranReaderActivity.open(this, n.g) }
            }.ifEmpty { listOf(QRow("لا توجد ملاحظات بعد", "اضغط على أي آية ثم «إضافة ملاحظة»") {}) }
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
            rows += QRow("🎯 الختمة الحالية · ${ar(k.percent())}٪",
                (if (g >= 0) "وصلت إلى ${idx.label(g)}" else "لم تضع علامة التقدم بعد") + " · اليوم ${ar(day)}" +
                    (if (k.readSecs >= 60) " · ${QuranStats.duration(k.readSecs)}" else ""), "تابع") { QuranReaderActivity.openMark(this) }
        } else rows += QRow("🎯 لا توجد ختمة قيد التتبع", "اضغط على آية ثم «تقدم الختمة» لتبدأ", null) {}
        rows += QRow("💬 ${QuranStats.motivation(st, today)}", null) {}
        val sum = QuranStats.summary(st)
        if (sum.count > 0 && st.khitmas.isNotEmpty()) {
            rows += QRow("📊 ${ar(sum.count)} ختمة · المتوسط ${ar(sum.averageDays)} يوماً",
                "الأسرع ${ar(sum.fastestDays)} يوماً · الأطول ${ar(sum.longestDays)} يوماً") {}
            rows += QRow("📈 ${ar(sum.ayatPerDay)} آية يومياً (${ar(Math.round(sum.pagesPerDay).toInt())} صفحات تقريباً)",
                if (sum.minutesPerDay > 0) "⏱ ${ar(sum.minutesPerDay)} دقيقة يومياً · متوسط ${QuranStats.duration(sum.averageReadSecs)} للختمة" else null) {}
        }
        val streak = QuranStats.streak(st, today)
        if (streak >= 1) rows += QRow("🔥 ${ar(streak)} أيام متتالية من القراءة", null) {}
        val list = st.khitmas.sortedByDescending { it.endDay }
        list.forEachIndexed { i, r ->
            val from = java.time.LocalDate.ofEpochDay(r.startDay); val to = java.time.LocalDate.ofEpochDay(r.endDay)
            rows += QRow("✅ ختمة ${ar(list.size - i)} · ${ar(r.days)} يوماً",
                "$from ← $to" + (if (r.readSecs >= 60) " · ⏱ ${QuranStats.duration(r.readSecs)}" else "") +
                    (if (r.plannedDays > 0) " · الهدف ${ar(r.plannedDays)} يوماً" else ""),
                "${ar(r.ayat / r.days.coerceAtLeast(1))} آية/يوم") {}
        }
        if (list.isEmpty()) rows += QRow("لا توجد ختمات مكتملة بعد", "عند وصول علامة التقدم إلى آخر آية تُسجَّل الختمة هنا") {}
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
            val hits = withContext(Dispatchers.Default) { QuranData.search(this@QuranHomeActivity, q, whole.isChecked) }
            val ar = QuranIndex::toArabicDigits
            val head = QRow("نتائج «$q»: ${ar(hits.size)}${if (hits.size >= 500) "+" else ""} آية", null) {}
            val accent = QuranUi.color(this@QuranHomeActivity, R.attr.kAccent)
            val hlc = (accent and 0x00FFFFFF) or 0x66000000
            val wholeWord = whole.isChecked
            adapter.rows = listOf(head) + hits.map { g ->
                val t = android.text.SpannableStringBuilder(ayat[g])
                for (r in ArabicText.highlight(ayat[g], QuranData.searchLine(this@QuranHomeActivity, g), q, wholeWord))
                    t.setSpan(android.text.style.BackgroundColorSpan(hlc), r.first, r.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                QRow(idx.label(g), t, "ص ${ar(idx.pageOf(g))}", quranSubtitle = true) { QuranReaderActivity.open(this@QuranHomeActivity, g) }
            }
        }
    }

    private fun chooseReciter() {
        val cur = Reciters.all.indexOf(Reciters.byId(store.state.reciter))
        AlertDialog.Builder(this).setTitle("اختر القارئ")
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
