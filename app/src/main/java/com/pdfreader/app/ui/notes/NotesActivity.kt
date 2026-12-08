package com.pdfreader.app.ui.notes

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.core.content.FileProvider
import com.pdfreader.app.data.model.Highlight
import java.io.File
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.data.local.AppDatabase
import com.pdfreader.app.data.repository.DriveRepository
import com.pdfreader.app.databinding.ActivitySettingsBinding
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.reader.ReaderActivity
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Every highlight, note and bookmark of every book on one page, grouped by book. Tap an entry to open the book at that page;
 * the menu shares everything as plain text.
 */
class NotesActivity : BaseActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var th: QTheme
    private data class Entry(val bookId: String, val bookName: String, val page: Int, val kind: Int, val text: String, val at: Long, val color: Int = 0)
    private var entries: List<Entry> = emptyList()
    private var query = ""
    private var colourFilter = 0          // 0 = all colours
    private val shown get() = entries.filter { e ->
        (colourFilter == 0 || (e.kind == 0 && e.color == colourFilter)) &&
            (query.isBlank() || e.text.contains(query, true) || e.bookName.contains(query, true))
    }
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        th = QuranThemes.current(this)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply { setDisplayHomeAsUpEnabled(true); title = L.t("Notes and highlights", "الملاحظات والتظليلات") }
    }

    override fun onResume() { super.onResume(); load() }

    private fun load() {
        val owner = PreferenceManager(this).currentUser
        lifecycleScope.launch {
            val db = AppDatabase.getInstance(this@NotesActivity)
            val names = db.progressDao().getAllProgressOnce(owner).associate { it.bookId to it.bookName }
            val list = ArrayList<Entry>()
            db.highlightDao().allForOwner(owner).filter { !it.isDeleted }.forEach {
                list += Entry(it.bookId, names[it.bookId] ?: it.bookId, it.page, 0, it.note, it.createdAt, it.color)
            }
            db.bookmarkDao().allForOwner(owner).filter { !it.isDeleted }.forEach {
                list += Entry(it.bookId, names[it.bookId] ?: it.bookId, it.pageNumber, 1, it.label, it.createdAt)
            }
            entries = list.sortedWith(compareBy({ it.bookName }, { it.page }, { it.kind }))
            render()
            invalidateOptionsMenu()
        }
    }

    private fun render(keepBar: Boolean = false) {
        val root = binding.settingsRoot
        if (keepBar && root.childCount > 0) { while (root.childCount > 1) root.removeViewAt(1) }
        else { root.removeAllViews(); if (entries.isNotEmpty()) root.addView(filterBar()) }
        val entries = shown
        if (entries.isEmpty()) {
            root.addView(TextView(this).apply {
                text = if (this@NotesActivity.entries.isNotEmpty()) L.t("Nothing matches.", "لا توجد نتائج مطابقة.")
                else L.t("No highlights, notes or bookmarks yet.\n\nIn a book, long-press a page to highlight and add a note.",
                    "لا توجد تظليلات أو ملاحظات أو إشارات بعد.\n\nفي الكتاب، اضغط مطولًا على الصفحة للتظليل وإضافة ملاحظة.")
                setTextColor(th.inkSoft); textSize = 14.5f; setPadding(0, (24 * dp).toInt(), 0, 0)
            })
            return
        }
        val fmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        entries.groupBy { it.bookId }.forEach { (_, es) ->
            root.addView(TextView(this).apply {
                text = es.first().bookName; setTextColor(th.accent); textSize = 13.5f; setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding((4 * dp).toInt(), (16 * dp).toInt(), 0, (6 * dp).toInt())
                val id = es.first().bookId
                setOnClickListener { sharePage(id) }
                setOnLongClickListener { sharePage(id); true }
                text = text.toString() + "   ⇪"
            })
            es.forEach { e ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(th.surface, 14f, this@NotesActivity)
                    setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
                    isClickable = true
                    setOnClickListener { open(e) }
                }
                val kind = if (e.kind == 0) L.t("Highlight", "تظليل") else L.t("Bookmark", "إشارة")
                card.addView(TextView(this).apply {
                    text = (if (e.kind == 0 && e.color != 0) "● " else "") + "$kind · " + L.t("page ${e.page + 1}", "صفحة ${e.page + 1}") + " · " + fmt.format(Date(e.at))
                    setTextColor(th.inkSoft); textSize = 11.5f
                    if (e.kind == 0 && e.color != 0) {
                        val sp = android.text.SpannableString(text)
                        sp.setSpan(android.text.style.ForegroundColorSpan(e.color), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        text = sp
                    }
                })
                if (e.text.isNotBlank()) card.addView(TextView(this).apply {
                    text = e.text; setTextColor(th.ink); textSize = 15f; setPadding(0, (4 * dp).toInt(), 0, 0)
                })
                root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = (8 * dp).toInt() })
                card.alpha = 0f; card.translationY = 14 * dp
                card.animate().alpha(1f).translationY(0f).setStartDelay((root.childCount.coerceAtMost(10) * 25).toLong()).setDuration(260).start()
            }
        }
    }

    /** Search box + colour dots at the top of the list. */
    private fun filterBar(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(EditText(this).apply {
            hint = L.t("Search notes and books", "ابحث في الملاحظات والكتب")
            setText(query); setTextColor(th.ink); setHintTextColor(th.inkSoft); textSize = 15f
            background = rounded(th.surface, 14f, this@NotesActivity)
            setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ -> query = v.text.toString(); refreshList(); true }
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {}
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                    val q = s?.toString().orEmpty()
                    if (q != query) { query = q; refreshList() }
                }
            })
        })
        val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, (10 * dp).toInt(), 0, 0) }
        val all = listOf(0) + Highlight.COLORS.toList()
        for (c in all) {
            dots.addView(TextView(this).apply {
                text = if (c == 0) L.t("All", "الكل") else ""
                textSize = 12.5f; gravity = android.view.Gravity.CENTER
                setTextColor(if (c == colourFilter) th.onAccent else th.ink)
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 40 * dp
                    setColor(if (c == 0) (if (colourFilter == 0) th.accent else th.surface) else c)
                    if (c != 0 && c == colourFilter) setStroke((3 * dp).toInt(), th.ink)
                }
                setOnClickListener { colourFilter = c; render() }
            }, LinearLayout.LayoutParams(if (c == 0) (56 * dp).toInt() else (32 * dp).toInt(), (32 * dp).toInt()).apply { marginEnd = (10 * dp).toInt() })
        }
        col.addView(dots)
        return col
    }

    /** Re-draw only the cards while typing, so the search box keeps focus. */
    private fun refreshList() = render(keepBar = true)

    /** One book's highlights and notes as a single, readable HTML page. */
    private fun sharePage(bookId: String) {
        val es = entries.filter { it.bookId == bookId }
        if (es.isEmpty()) return
        fun esc(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>")
        val ar = L.t("en", "ar") == "ar"
        val sb = StringBuilder("<!DOCTYPE html><html lang=\"${if (ar) "ar" else "en"}\" dir=\"${if (ar) "rtl" else "ltr"}\"><head><meta charset=\"utf-8\">")
        sb.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>${esc(es.first().bookName)}</title>")
        sb.append("<style>body{font-family:sans-serif;max-width:640px;margin:24px auto;padding:0 16px;background:#fbf6e9;color:#2b2416}")
        sb.append("h1{font-size:22px}.c{background:#fff;border-radius:14px;padding:12px 14px;margin:10px 0;border-inline-start:6px solid #d9a63a}")
        sb.append(".m{font-size:12px;color:#7a6a4a}</style></head><body><h1>${esc(es.first().bookName)}</h1>")
        val fmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        es.forEach { e ->
            val colour = if (e.kind == 0 && e.color != 0) String.format("#%06X", e.color and 0xFFFFFF) else "#d9a63a"
            sb.append("<div class=\"c\" style=\"border-inline-start-color:$colour\"><div class=\"m\">")
            sb.append(if (e.kind == 0) L.t("Highlight", "تظليل") else L.t("Bookmark", "إشارة"))
            sb.append(" · ").append(L.t("page ${e.page + 1}", "صفحة ${e.page + 1}")).append(" · ").append(fmt.format(Date(e.at))).append("</div>")
            if (e.text.isNotBlank()) sb.append("<div>").append(esc(e.text)).append("</div>")
            sb.append("</div>")
        }
        sb.append("</body></html>")
        try {
            val dir = File(cacheDir, "notes_share").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val safe = es.first().bookName.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "notes" }.take(60)
            val f = File(dir, "$safe - notes.html")
            f.writeText(sb.toString())
            val uri = FileProvider.getUriForFile(this, "$packageName.updates", f)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/html")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                L.t("Share this book's notes", "مشاركة ملاحظات هذا الكتاب")))
        } catch (ex: Exception) {
            Toast.makeText(this, L.t("Could not make the page", "تعذّر إنشاء الصفحة"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun open(e: Entry) {
        val repo = DriveRepository(this)
        val f = repo.getLocalFile(e.bookId)
        if (f == null || !f.exists()) {
            Toast.makeText(this, L.t("Download this book first to open it", "نزّل هذا الكتاب أولًا لفتحه"), Toast.LENGTH_LONG).show(); return
        }
        startActivity(Intent(this, ReaderActivity::class.java).apply {
            putExtra("BOOK_ID", e.bookId); putExtra("BOOK_NAME", e.bookName)
            putExtra("OWNER", PreferenceManager(this@NotesActivity).currentUser)
            putExtra("LOCAL_PATH", f.absolutePath); putExtra("START_PAGE", e.page); putExtra("TOTAL_PAGES", 0)
        })
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, L.t("Share as text", "مشاركة كنص")).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        if (item.itemId == 1) { export(); return true }
        return super.onOptionsItemSelected(item)
    }

    private fun export() {
        if (entries.isEmpty()) { Toast.makeText(this, L.t("Nothing to share yet", "لا يوجد ما يُشارك بعد"), Toast.LENGTH_SHORT).show(); return }
        val sb = StringBuilder()
        entries.groupBy { it.bookId }.forEach { (_, es) ->
            sb.append(es.first().bookName).append('\n')
            es.forEach { e ->
                sb.append(if (e.kind == 0) "• " else "★ ").append(L.t("p. ${e.page + 1}", "ص ${e.page + 1}"))
                if (e.text.isNotBlank()) sb.append(": ").append(e.text)
                sb.append('\n')
            }
            sb.append('\n')
        }
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, L.t("My notes and highlights", "ملاحظاتي وتظليلاتي"))
            .putExtra(Intent.EXTRA_TEXT, sb.toString()), L.t("Share as text", "مشاركة كنص")))
    }
}
