package com.pdfreader.app.tafsir

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Search for words inside the commentaries: one book or all of them. Results come in while the search is still running. */
class TafsirSearchActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var idx: QuranIndex
    private lateinit var input: EditText
    private lateinit var chips: LinearLayout
    private lateinit var status: TextView
    private lateinit var list: RecyclerView
    private val ui = Handler(Looper.getMainLooper())

    private class Hit(val g: Int, val src: TafsirSource, val text: CharSequence)

    private val hits = ArrayList<Hit>()
    /** Key of the book to search; "" = all that are turned on. */
    private var book = ""
    private var asked = ""
    /** Goes up with every new search; an older one that is still running sees it and stops. */
    @Volatile private var turn = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        PrayerUi.themeWindow(this, th)
        book = savedInstanceState?.getString("book") ?: intent.getStringExtra(EXTRA_BOOK) ?: ""
        build()
        input.requestFocus()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("book", book) }

    override fun onDestroy() { turn++; ui.removeCallbacksAndMessages(null); super.onDestroy() }

    private fun dp(v: Int) = PrayerUi.dp(this, v)

    private fun build() {
        val root = PrayerUi.root(this, th)
        root.addView(PrayerUi.topBar(this, th, L.t("Search the tafsir", "البحث في التفسير"), { finish() }))
        input = EditText(this).apply {
            hint = L.t("A word or a phrase", "كلمة أو عبارة")
            setHintTextColor((th.inkSoft and 0x00FFFFFF) or 0xAA000000.toInt()); setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEARCH
            textDirection = View.TEXT_DIRECTION_ANY_RTL; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            background = rounded(th.surface, 18f, context, (th.inkSoft and 0x00FFFFFF) or 0x44000000, 1f)
            setPadding(dp(16), dp(13), dp(16), dp(13))
            setOnEditorActionListener { _, _, _ -> hideKeyboard(); search(); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { ui.removeCallbacks(later); ui.postDelayed(later, 600L) }
            })
        }
        root.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(14), dp(2), dp(14), dp(8)) })
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(dp(14), 0, dp(14), dp(4)) }
        root.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(chips) })
        status = PrayerUi.text(this, "", 13f, th.inkSoft).apply { setPadding(dp(20), dp(6), dp(20), dp(6)) }
        root.addView(status)
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context); layoutDirection = View.LAYOUT_DIRECTION_RTL; clipToPadding = false
            setPadding(dp(14), dp(2), dp(14), dp(20)); adapter = Results()
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        buildChips()
        if (!TafsirDb.ready(this)) status.text = L.t("Only al-Muyassar is on the phone. Download the other books from the tafsir page to search them too.", "التفسير الميسر فقط موجود في الهاتف. نزّل بقية الكتب من صفحة التفسير لتبحث فيها أيضًا.")
    }

    /** The books that can be searched now. */
    private fun books(): List<TafsirSource> { val ready = TafsirDb.ready(this); return TafsirSources.enabled(this).filter { it.builtIn || ready } }

    private fun buildChips() {
        chips.removeAllViews()
        if (book.isNotEmpty() && books().none { it.key == book }) book = ""
        fun add(label: String, key: String) = chips.addView(PrayerUi.pill(this, th, label, key == book) { book = key; buildChips(); asked = ""; search() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        add(L.t("All", "الكل"), "")
        books().forEach { add(it.title, it.key) }
    }

    private val later = Runnable { search() }

    private fun hideKeyboard() { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0) }

    private fun search() {
        ui.removeCallbacks(later)
        val q = TafsirFold.query(input.text.toString())
        if (q == asked) return
        asked = q
        val me = ++turn
        hits.clear(); list.adapter?.notifyDataSetChanged()
        if (q.length < 2) { status.text = ""; return }
        val where = books().filter { book.isEmpty() || it.key == book }
        val app = applicationContext
        val ink = th.accent
        status.text = L.t("Searching…", "جارٍ البحث…")
        lifecycleScope.launch(Dispatchers.IO) {
            if (!::idx.isInitialized) idx = QuranData.index(app)
            var total = 0; val batch = ArrayList<Hit>(); var lastPost = 0L
            fun flush(done: Boolean) {
                val part = ArrayList(batch); batch.clear(); val n = total
                ui.post { if (me == turn) add(part, n, done) }
            }
            for (src in where) {
                var before = ""
                TafsirDb.scan(app, src) { g, raw ->
                    // several ayat explained together carry the same text: it is listed once, at the first of them
                    if (raw != before) {
                        before = raw
                        if (TafsirFold.raw(raw).contains(q)) {
                            val text = snippet(raw, src, q, ink)
                            if (text != null) { total++; if (total <= MAX) batch.add(Hit(g, src, text)) }
                        }
                    }
                    val now = System.currentTimeMillis()
                    if (batch.isNotEmpty() && now - lastPost > 250L) { lastPost = now; flush(false) }
                    me == turn && total <= MAX
                }
                if (me != turn || total > MAX) break
            }
            flush(true)
        }
    }

    private fun add(part: List<Hit>, total: Int, done: Boolean) {
        val at = hits.size
        hits.addAll(part)
        if (part.isNotEmpty()) list.adapter?.notifyItemRangeInserted(at, part.size)
        val n = PrayerUi.ar(hits.size.toString())
        status.text = when {
            !done -> L.t("$n so far…", "$n حتى الآن…")
            total > MAX -> L.t("The first $n results. Add a word to narrow the search", "أول $n نتيجة. أضف كلمة لتضييق البحث")
            hits.isEmpty() -> L.t("No results", "لا توجد نتائج")
            else -> L.t("$n results", "عدد النتائج: $n")
        }
    }

    /** The words around the first match, with the match in colour; null when the match was not in the author's text. */
    private fun snippet(raw: String, src: TafsirSource, q: String, ink: Int): CharSequence? {
        val shown = TafsirText.marks(TafsirText.clean(raw, src.key)).first
        val f = TafsirFold.map(shown)
        val i = f.text.indexOf(q); if (i < 0) return null
        val a = f.at[i]; val b = end(shown, f.at[i + q.length - 1] + 1)
        var from = (a - 70).coerceAtLeast(0); var to = (b + 110).coerceAtMost(shown.length)
        if (from > 0) shown.indexOf(' ', from).let { if (it in 0 until a) from = it + 1 }
        if (to < shown.length) shown.lastIndexOf(' ', to).let { if (it > b) to = it }
        val head = if (from > 0) "… " else ""
        val s = SpannableString(head + shown.substring(from, to).replace('\n', ' ') + if (to < shown.length) " …" else "")
        val x = head.length + a - from; val y = head.length + b - from
        s.setSpan(ForegroundColorSpan(ink), x, y, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(StyleSpan(android.graphics.Typeface.BOLD), x, y, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    private inner class Results : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = hits.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val c = PrayerUi.card(this@TafsirSearchActivity, th, 14, 18f)
            c.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            c.addView(PrayerUi.text(this@TafsirSearchActivity, "", 13f, th.accent, true))
            c.addView(PrayerUi.text(this@TafsirSearchActivity, "", 16f, th.ink).apply { setLineSpacing(0f, 1.25f); setPadding(0, dp(6), 0, 0); gravity = Gravity.START })
            return object : RecyclerView.ViewHolder(c) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val hit = hits[position]
            val c = h.itemView as LinearLayout
            (c.getChildAt(0) as TextView).text = idx.label(hit.g) + "  ·  " + hit.src.title
            (c.getChildAt(1) as TextView).apply { textDirection = if (hit.src.rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR; text = hit.text }
            c.setOnClickListener { hideKeyboard(); TafsirActivity.open(this@TafsirSearchActivity, hit.g, hit.src.key, input.text.toString()) }
        }
    }

    companion object {
        private const val EXTRA_BOOK = "book"
        private const val MAX = 300

        /** [i] moved past the vowel marks that belong to the last matched letter. */
        internal fun end(s: String, i: Int): Int { var k = i; while (k < s.length && s[k] in '\u064b'..'\u0670') k++; return k }

        fun open(ctx: Context, book: String) = ctx.startActivity(Intent(ctx, TafsirSearchActivity::class.java).putExtra(EXTRA_BOOK, book))
    }
}
