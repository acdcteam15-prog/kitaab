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
        set(v) { field = v }
    private val backFromSearch = object : androidx.activity.OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { closeSearch() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = intent.getIntExtra(EXTRA_TAB, 0).coerceIn(0, 3)
        th = QuranThemes.current(this)
        adapter = QRowAdapter(th, flat = true)
        com.pdfreader.app.prayer.PrayerUi.themeWindow(this, th)
        setContentView(QuranUi.text(this, "…", 18f).apply { gravity = Gravity.CENTER })
        // Back closes the search results first
        onBackPressedDispatcher.addCallback(this, backFromSearch)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { idx = QuranData.index(this@QuranHomeActivity); ayat = QuranData.ayat(this@QuranHomeActivity) }
            buildUi()
            refresh()
            if (intent.getBooleanExtra(EXTRA_SEARCH, false) && savedInstanceState == null) openSearch()
            QuranSync.pull(this@QuranHomeActivity) { if (it) refresh() }
        }
    }

    private fun buildUi() {
        val P = com.pdfreader.app.prayer.PrayerUi
        val root = P.root(this, th)
        fun px(v: Int) = P.dp(this, v)

        // Top: the title and a magnifier; the magnifier opens the search field in the title's place
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(6), px(6), px(6), px(6)); minimumHeight = px(66) }
        titleBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleBar.addView(P.text(this, L.t("The Holy Quran", "القرآن الكريم"), 22f, th.ink, true).apply { setPaddingRelative(px(12), 0, 0, 0) },
            QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        titleBar.addView(iconRes(this, R.drawable.ic_q_search, L.t("Search", "بحث"), th.accent) { openSearch() })
        titleBar.addView(iconRes(this, R.drawable.ic_q_repeat_one, L.t("Memorisation", "الحفظ"), th.accent) { MemorizeActivity.open(this) })
        titleBar.addView(iconRes(this, R.drawable.ic_tune, L.t("Quran settings", "إعدادات القرآن"), th.accent) {
            com.pdfreader.app.ui.settings.SettingsActivity.open(this, com.pdfreader.app.ui.settings.SettingsActivity.QURAN)
        })
        top.addView(titleBar, QuranUi.lp())

        sbox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(th.surface, 26f, context, (th.accent and 0x00FFFFFF) or 0x66000000, 1f)
            elevation = px(3).toFloat()
            visibility = View.GONE
            setPadding(px(4), 0, px(4), 0)
        }
        search = EditText(this).apply {
            hint = L.t("Word, surah, 2:255 or page 50", "كلمة أو سورة أو البقرة ٢٥٥ أو صفحة ٥٠")
            setHintTextColor((th.inkSoft and 0x00FFFFFF) or 0xAA000000.toInt()); setTextColor(th.ink); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true; background = null
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            layoutDirection = View.LAYOUT_DIRECTION_RTL; textDirection = View.TEXT_DIRECTION_ANY_RTL; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(px(4), px(12), px(4), px(12))
            setOnEditorActionListener { _, action, ev ->
                if (action == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { runSearch(); true } else false
            }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { suggest(s?.toString().orEmpty().trim()) }
            })
        }
        sbox.addView(iconRes(this, R.drawable.ic_q_back, L.t("Close search", "إغلاق البحث"), th.accent) { closeSearch() })
        sbox.addView(search, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sbox.addView(iconRes(this, R.drawable.ic_q_search, L.t("Search", "بحث"), th.accent) { runSearch() })
        top.addView(sbox, QuranUi.lp().apply { setMargins(px(8), 0, px(8), 0) })
        root.addView(top)

        // First card: the khatma with today's wird, "continue reading" under it, then the reading and the reciter
        header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val card = P.card(this, th, 16, 22f).apply { elevation = px(4).toFloat() }
        header.addView(card, QuranUi.lp())
        val khatma = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setOnClickListener { QuranKhatma.show(this@QuranHomeActivity, store.state.lastG) { refresh() } } }
        kLabel = P.text(this, "", 12.5f, th.accent, true)
        kMain = P.text(this, "", 18f, th.ink, true).apply { setPadding(0, px(4), 0, 0) }
        wirdBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; layoutDirection = View.LAYOUT_DIRECTION_RTL
            progressTintList = android.content.res.ColorStateList.valueOf(th.accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf((th.inkSoft and 0x00FFFFFF) or 0x55000000)
        }
        kSub = P.text(this, "", 12.5f, th.inkSoft)
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(kLabel); words.addView(kMain)
        words.addView(wirdBar, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, px(10)).apply { topMargin = px(6); bottomMargin = px(4) })
        words.addView(kSub)
        ring = KhatmaRing(this, th)
        khatma.addView(ring, QuranUi.lp(px(76), px(76)).apply { marginEnd = px(14) })
        khatma.addView(words, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        com.pdfreader.app.ui.base.Motion.press(khatma)
        card.addView(khatma)
        card.addView(P.divider(this, th), QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, px(1)).apply { topMargin = px(14); bottomMargin = px(12) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setOnClickListener { QuranReaderActivity.open(this@QuranHomeActivity, store.state.lastG) } }
        val cont = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        cont.addView(P.text(this, L.t("Continue reading", "متابعة القراءة"), 12.5f, th.accent, true))
        cMain = P.text(this, "", 16f, th.ink, true)
        cSub = P.text(this, "", 12.5f, th.inkSoft)
        cont.addView(cMain); cont.addView(cSub)
        row.addView(cont, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(P.pill(this, th, L.t("Open", "افتح"), true) { QuranReaderActivity.open(this, store.state.lastG) }.also { com.pdfreader.app.ui.base.Motion.press(it) })
        card.addView(row)
        // what the mushaf opens in, one tap to change
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        readingChip = chip(R.drawable.ic_q_book, L.t("Reading", "القراءة")) { QuranChoices.pickReading(this) { refresh() } }
        reciterChip = chip(R.drawable.ic_q_play, L.t("Reciter", "القارئ")) { QuranChoices.pickReciter(this) { refresh() } }
        chips.addView(readingChip.parent as View, QuranUi.lp(0, px(44), 1f).apply { marginEnd = px(8) })
        chips.addView(reciterChip.parent as View, QuranUi.lp(0, px(44), 1f))
        card.addView(chips, QuranUi.lp().apply { topMargin = px(12) })

        // Second card: the last seven days
        val week = P.card(this, th, 14, 22f).apply { elevation = px(4).toFloat() }
        val weekTop = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        weekTop.addView(P.text(this, L.t("Your week", "أسبوعك مع القرآن"), 12.5f, th.accent, true), QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        streakRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        streakRow.addView(android.widget.ImageView(this).apply { setImageResource(R.drawable.ic_q_flame); setColorFilter(th.accent) }, QuranUi.lp(px(16), px(16)).apply { marginEnd = px(4) })
        streakTv = P.text(this, "", 12.5f, th.ink, true)
        streakRow.addView(streakTv)
        weekTop.addView(streakRow)
        weekTv = P.text(this, "", 12.5f, th.inkSoft).apply { setPadding(0, px(2), 0, px(8)) }
        bars = WeekBars(this, th) { showDay() }
        week.addView(weekTop); week.addView(weekTv)
        week.addView(bars, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, px(82)))
        header.addView(week, QuranUi.lp().apply { topMargin = px(10) })
        // the card slides away with the finger while the list is scrolled, and comes back when the list is pulled down
        header.layoutParams = android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(px(14), px(4), px(14), px(8)) }
        fold = com.pdfreader.app.ui.base.FoldHeader(this, header)
        val column = com.pdfreader.app.ui.base.FoldColumn(this, fold).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        root.addView(column, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Tabs: one rounded strip, the open one filled
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rounded(th.surface, 24f, context, (th.inkSoft and 0x00FFFFFF) or 0x33000000, 1f)
            setPadding(px(4), px(4), px(4), px(4))
        }
        listOf(L.t("Surahs", "السور"), L.t("Juz", "الأجزاء"), L.t("Khatmas", "الختمات"), L.t("Saved", "محفوظاتي")).forEachIndexed { i, label ->
            val t = TextView(this).apply {
                text = label; gravity = Gravity.CENTER; setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; minHeight = px(40)
                setOnClickListener { tab = i; closeSearch(); header.visibility = View.VISIBLE; fold.reset() }
            }
            tabs += t
            tabBar.addView(t, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        column.addView(tabBar, QuranUi.lp().apply { setMargins(px(14), px(4), px(14), px(10)) })

        val list = RecyclerView(this)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        list.addItemDecoration(androidx.recyclerview.widget.DividerItemDecoration(this, LinearLayoutManager.VERTICAL).apply {
            setDrawable(android.graphics.drawable.GradientDrawable().apply { setColor((th.inkSoft and 0x00FFFFFF) or 0x26000000); setSize(0, px(1).coerceAtLeast(1)) })
        })
        val box = android.widget.FrameLayout(this).apply {
            background = rounded(th.surface, 22f, context, (th.inkSoft and 0x00FFFFFF) or 0x33000000, 1f)
            elevation = px(4).toFloat()
            clipToOutline = true
            addView(list, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        column.addView(box, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(px(14), 0, px(14), px(8)) })
        root.addView(com.pdfreader.app.ui.base.MainBar.bar(this, com.pdfreader.app.ui.base.MainBar.Tab.QURAN), com.pdfreader.app.ui.base.MainBar.params(this))
        setContentView(root)
    }

    private lateinit var titleBar: LinearLayout
    private lateinit var sbox: LinearLayout
    private lateinit var header: LinearLayout
    private lateinit var fold: com.pdfreader.app.ui.base.FoldHeader
    private lateinit var wirdBar: android.widget.ProgressBar
    private lateinit var ring: KhatmaRing
    private lateinit var bars: WeekBars
    private lateinit var weekTv: TextView
    private lateinit var streakTv: TextView
    private lateinit var streakRow: LinearLayout
    private lateinit var readingChip: TextView
    private lateinit var reciterChip: TextView

    /** A quiet pill with an icon; the returned text shows the current choice. */
    private fun chip(icon: Int, name: String, onClick: () -> Unit): TextView {
        val P = com.pdfreader.app.prayer.PrayerUi
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(th.bg, 22f, context, (th.inkSoft and 0x00FFFFFF) or 0x33000000, 1f)
            setPadding(P.dp(context, 12), 0, P.dp(context, 10), 0)
            contentDescription = name; setOnClickListener { onClick() }
        }
        box.addView(android.widget.ImageView(this).apply { setImageResource(icon); setColorFilter(th.accent) }, QuranUi.lp(P.dp(this, 18), P.dp(this, 18)).apply { marginEnd = P.dp(this@QuranHomeActivity, 8) })
        val t = P.text(this, "", 13f, th.ink).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        box.addView(t, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        com.pdfreader.app.ui.base.Motion.press(box)
        return t
    }

    /** The line above the bars: the whole week, or the day that was tapped. */
    private fun showDay() {
        val week = QuranStats.week(store.state, QuranStore.today())
        fun line(minutes: Int, ayat: Int) = QuranStats.duration(minutes * 60L) + if (ayat > 0) L.t(" · $ayat ayat of the khatma", " · ${L.ayatAr(ayat)} من الختمة") else ""
        val i = bars.picked
        weekTv.text = when {
            week.all { it.minutes == 0 && it.ayat == 0 } -> L.t("The days fill as you read or listen in the app", "تمتلئ الأيام كلما قرأت أو استمعت في التطبيق")
            i == 6 -> L.t("Today ", "اليوم ") + line(week[6].minutes, week[6].ayat) + L.t(" · week ", " · الأسبوع ") + QuranStats.duration(week.sumOf { it.minutes } * 60L)
            else -> WeekBars.dayName(week[i].day, false) + ": " + line(week[i].minutes, week[i].ayat)
        }
    }

    private var searchJob: kotlinx.coroutines.Job? = null

    private val keyboard get() = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    private fun openSearch() {
        backFromSearch.isEnabled = true
        android.transition.TransitionManager.beginDelayedTransition(sbox.parent as ViewGroup)
        titleBar.visibility = View.GONE; sbox.visibility = View.VISIBLE
        search.requestFocus()
        search.post { keyboard.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun closeSearch() {
        backFromSearch.isEnabled = false
        searchJob?.cancel()
        keyboard.hideSoftInputFromWindow(search.windowToken, 0)
        android.transition.TransitionManager.beginDelayedTransition(sbox.parent as ViewGroup)
        sbox.visibility = View.GONE; titleBar.visibility = View.VISIBLE
        searching = false
        search.setText("")
        header.visibility = View.VISIBLE
        refresh()
    }

    /** Results while the person types: the place a reference names, surahs by name, then ayat. */
    private fun suggest(q: String) {
        searchJob?.cancel()
        if (sbox.visibility != View.VISIBLE) return
        if (q.isEmpty()) { if (searching) { searching = false; header.visibility = View.VISIBLE; refresh() }; return }
        searchJob = lifecycleScope.launch {
            kotlinx.coroutines.delay(250)
            showResults(q)
        }
    }

    private suspend fun showResults(q: String) {
        val ar = QuranIndex::toArabicDigits
        fun plain(s: String) = s.filter { it !in '\u064B'..'\u065F' }.replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').lowercase()
        val words = plain(q.removePrefix("سورة").trim())
        val places = ArrayList<QRow>()
        idx.parseReference(q)?.let { g -> places += QRow(L.t("Go to ${idx.label(g)}", "اذهب إلى ${idx.label(g)}"), L.t("page ${idx.pageOf(g)}", "صفحة ${ar(idx.pageOf(g))}")) { QuranReaderActivity.open(this, g) } }
        if (words.isNotEmpty()) places += idx.surahs.filter { plain(it.name).contains(words) }.map { surahRow(it) }
        val hits = if (q.length < 2) emptyList() else withContext(Dispatchers.Default) { QuranData.search(this@QuranHomeActivity, q, wholeWord) }
        searching = true
        header.visibility = View.GONE
        tabs.forEach { it.setTextColor(th.inkSoft); it.background = null }
        val accent = QuranUi.color(this, R.attr.kAccent)
        val hlc = (accent and 0x00FFFFFF) or 0x66000000
        val head = QRow(L.t("“$q”: ${hits.size}${if (hits.size >= 500) "+" else ""} ayat", "«$q»: ${if (hits.size >= 500) "${hits.size}+ آية" else L.ayatAr(hits.size)}"), null) {}
        adapter.rows = places + head + hits.map { g ->
            val t = android.text.SpannableStringBuilder(QuranFonts.fix(this, ayat[g]))
            for (r in ArabicText.highlight(ayat[g], QuranData.searchLine(this, g), q, wholeWord))
                t.setSpan(android.text.style.BackgroundColorSpan(hlc), r.first, r.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            QRow(idx.label(g), t, L.t("p. ${idx.pageOf(g)}", "ص ${ar(idx.pageOf(g))}"), quranSubtitle = true) { QuranReaderActivity.open(this@QuranHomeActivity, g) }
        }
    }

    private fun surahRow(s: QuranIndex.Surah): QRow {
        val here = idx.surahOf(store.state.lastG).number == s.number
        return QRow(L.t("Surah ${s.name}", "سورة ${s.name}"),
            L.t("${s.ayahCount} ayat · page ${idx.pageOf(s.start)}", "${L.ayatAr(s.ayahCount)} · صفحة ${idx.pageOf(s.start)}") + if (here) L.t(" · you are here", " · أنت هنا") else "",
            badge = L.t("${s.number}", "${s.number}"), meccan = s.meccan, here = here, onLongClick = { pinSurah(s.number) }) { QuranReaderActivity.open(this, s.start) }
    }

    private fun refresh() {
        if (!::cMain.isInitialized) return
        val st = store.state
        val ar = QuranIndex::toArabicDigits
        cMain.text = idx.label(st.lastG)
        cSub.text = L.t("Page ${idx.pageOf(st.lastG)} · Juz ${idx.juzOf(st.lastG)}", "صفحة ${ar(idx.pageOf(st.lastG))} · الجزء ${ar(idx.juzOf(st.lastG))}")
        val k = st.khatma
        val today = QuranStore.today()
        readingChip.text = QuranChoices.readingName(this)
        reciterChip.text = QuranChoices.reciterName(this)
        bars.set(QuranStats.week(st, today)); showDay()
        val streak = QuranStats.streak(st, today)
        streakRow.visibility = if (streak >= 2) View.VISIBLE else View.GONE
        streakTv.text = L.t("$streak days in a row", L.rowAr(streak))
        ring.visibility = if (k == null || k.finished) View.GONE else View.VISIBLE
        if (k != null && !k.finished) ring.set(k.percent())
        if (k == null || k.finished) {
            kLabel.text = L.t("Khatma", "الختمة"); kMain.text = L.t("Start tracking a khatma", "ابدأ تتبع ختمة"); kSub.text = L.t("Completed khatmas: ${st.khatmasDone}", "الختمات المكتملة: ${ar(st.khatmasDone)}")
            wirdBar.visibility = View.GONE
        } else {
            val left = k.remainingToday(today, st.readToday(today))
            val goal = k.wirdToday(today, st.readToday(today))
            wirdBar.visibility = if (goal > 0) View.VISIBLE else View.GONE
            if (goal > 0) wirdBar.progress = ((goal - left) * 100 / goal).coerceIn(0, 100)
            kLabel.text = L.t("Khatma · ${k.pagesLeft()} pages left", "الختمة · بقي ${L.pagesAr(k.pagesLeft())}")
            kMain.text = if (k.days <= 0) L.t("Today: ${st.readToday(today)} ayat", "اليوم: ${L.ayatAr(st.readToday(today))}") else if (left == 0) L.t("Today's wird is done ✓", "أتممت ورد اليوم ✓") else L.t("Today's wird: $left ayat left", "ورد اليوم: بقي ${L.ayatAr(left)}")
            kSub.text = st.progressG().takeIf { it >= 0 }?.let { L.t("Mark: ${idx.label(it)}", "العلامة: ${idx.label(it)}") } ?: L.t("Set the progress mark", "ضع علامة التقدم")
            QuranStats.forecast(st, today)?.let { kSub.append("\n$it") }
        }
        tabs.forEachIndexed { i, t ->
            val on = i == tab && !searching
            t.setTextColor(if (on) th.onAccent else th.inkSoft)
            t.background = if (on) accentFill(th.accent, 20f, this) else null
            t.typeface = com.pdfreader.app.ui.base.TextStyle.face(this, on)
        }
        if (searching) return
        adapter.rows = when (tab) {
            0 -> idx.surahs.map { surahRow(it) }
            1 -> (0 until 30).map { j ->
                val g = idx.juzStarts[j]
                QRow(L.t("Juz ${j + 1}", "الجزء ${ar(j + 1)}"), idx.label(g), L.t("p. ${idx.pageOf(g)}", "ص ${ar(idx.pageOf(g))}"),
                    badge = "${j + 1}".let { L.t(it, it) }, here = idx.juzOf(st.lastG) == j + 1) { QuranReaderActivity.open(this, g) }
            }
            2 -> historyRows(st)
            else -> savedRows(st)
        }
    }

    /** The favourite ayahs (the newest first), then the notes in the order of the mushaf. */
    private fun savedRows(st: QuranState): List<QRow> {
        val fav = st.favourites().map { b ->
            QRow("★ " + idx.label(b.g), st.noteOf(b.g), ayah = QuranFonts.fix(this, ayat[b.g]), onLongClick = { unsave(b.g) }) { QuranReaderActivity.open(this, b.g) }
        }
        val notes = st.activeNotes().filter { !st.isBookmarked(it.g) }.map { n ->
            QRow(idx.label(n.g), n.text, ayah = QuranFonts.fix(this, ayat[n.g])) { QuranReaderActivity.open(this, n.g) }
        }
        return (fav + notes).ifEmpty { listOf(QRow(L.t("Nothing saved yet", "لا توجد محفوظات بعد"), L.t("Tap any ayah, then “Favourite” or “Note”", "اضغط على أي آية ثم «المفضلة» أو «ملاحظة»")) {}) }
    }

    /** Hold a favourite: take it out of the list. */
    private fun unsave(g: Int) {
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(idx.label(g))
            .setMessage(L.t("Remove this ayah from the favourites?", "إزالة هذه الآية من المفضلة؟"))
            .setNegativeButton(L.t("Cancel", "إلغاء"), null)
            .setPositiveButton(L.t("Remove", "إزالة")) { _, _ -> store.edit { if (it.isBookmarked(g)) it.toggleBookmark(g, System.currentTimeMillis()) }; refresh() }.show()
    }

    /** Hold a surah: a shortcut to it on the home screen. */
    private fun pinSurah(n: Int) {
        if (!com.pdfreader.app.widget.SurahShortcuts.pin(this, n))
            android.widget.Toast.makeText(this, L.t("Add it from the widgets of the home screen", "أضفها من ويدجت الشاشة الرئيسية"), android.widget.Toast.LENGTH_LONG).show()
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
            rows += QRow(L.t("📊 ${sum.count} khatmas · average ${sum.averageDays} days", "📊 ${L.khatmasAr(sum.count)} · المتوسط ${L.daysAr(sum.averageDays)}"),
                L.t("Fastest ${sum.fastestDays} days · longest ${sum.longestDays} days", "الأسرع ${L.daysAr(sum.fastestDays)} · الأطول ${L.daysAr(sum.longestDays)}")) {}
            rows += QRow(L.t("📈 ${sum.ayatPerDay} ayat a day (about ${Math.round(sum.pagesPerDay).toInt()} pages)", "📈 ${L.ayatAr(sum.ayatPerDay)} يوميًا (${L.pagesAr(Math.round(sum.pagesPerDay).toInt())} تقريبًا)"),
                if (sum.minutesPerDay > 0) L.t("⏱ ${sum.minutesPerDay} min a day · average ${QuranStats.duration(sum.averageReadSecs)} per khatma", "⏱ ${L.minutesAr(sum.minutesPerDay)} يوميًا · متوسط ${QuranStats.duration(sum.averageReadSecs)} للختمة") else null) {}
        }
        val streak = QuranStats.streak(st, today)
        if (streak >= 1) rows += QRow(L.t("🔥 $streak days in a row of reading", if (streak == 1) "🔥 يوم واحد من القراءة" else "🔥 ${L.rowAr(streak)} من القراءة"), null) {}
        val list = st.khitmas.sortedByDescending { it.endDay }
        list.forEachIndexed { i, r ->
            val from = java.time.LocalDate.ofEpochDay(r.startDay); val to = java.time.LocalDate.ofEpochDay(r.endDay)
            rows += QRow(L.t("✅ Khatma ${list.size - i} · ${r.days} days", "✅ ختمة ${ar(list.size - i)} · ${L.daysAr(r.days)}"),
                "$from ← $to" + (if (r.readSecs >= 60) " · ⏱ ${QuranStats.duration(r.readSecs)}" else "") +
                    (if (r.plannedDays > 0) L.t(" · target ${r.plannedDays} days", " · الهدف ${L.daysAr(r.plannedDays)}") else ""),
                L.t("${r.ayat / r.days.coerceAtLeast(1)} ayat/day", "${ar(r.ayat / r.days.coerceAtLeast(1))} آية/يوم")) {}
        }
        if (list.isEmpty()) rows += QRow(L.t("No completed khatmas yet", "لا توجد ختمات مكتملة بعد"), L.t("When the progress mark reaches the last ayah, the khatma is recorded here", "عند وصول علامة التقدم إلى آخر آية تُسجَّل الختمة هنا")) {}
        return rows
    }

    private fun runSearch() {
        val q = search.text.toString().trim()
        keyboard.hideSoftInputFromWindow(search.windowToken, 0)
        if (q.isEmpty()) return
        searchJob?.cancel()
        idx.parseReference(q)?.let { QuranReaderActivity.open(this, it); return }
        searchJob = lifecycleScope.launch { showResults(q) }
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
        /** Opens with the search field ready to type in. */
        const val EXTRA_SEARCH = "search"
        /** The tab with the favourite ayahs and the notes. */
        const val TAB_SAVED = 3
        /** Opens the Quran home on the khitma table. */
        fun openHistory(ctx: Context) = ctx.startActivity(Intent(ctx, QuranHomeActivity::class.java).putExtra(EXTRA_TAB, 2))
    }
}
