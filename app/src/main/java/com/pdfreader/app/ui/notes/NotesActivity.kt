package com.pdfreader.app.ui.notes

import android.content.Intent
import android.os.Bundle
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
    private data class Entry(val bookId: String, val bookName: String, val page: Int, val kind: Int, val text: String, val at: Long)
    private var entries: List<Entry> = emptyList()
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
                list += Entry(it.bookId, names[it.bookId] ?: it.bookId, it.page, 0, it.note, it.createdAt)
            }
            db.bookmarkDao().allForOwner(owner).filter { !it.isDeleted }.forEach {
                list += Entry(it.bookId, names[it.bookId] ?: it.bookId, it.pageNumber, 1, it.label, it.createdAt)
            }
            entries = list.sortedWith(compareBy({ it.bookName }, { it.page }, { it.kind }))
            render()
            invalidateOptionsMenu()
        }
    }

    private fun render() {
        val root = binding.settingsRoot
        root.removeAllViews()
        if (entries.isEmpty()) {
            root.addView(TextView(this).apply {
                text = L.t("No highlights, notes or bookmarks yet.\n\nIn a book, long-press a page to highlight and add a note.",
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
                    text = "$kind · " + L.t("page ${e.page + 1}", "صفحة ${e.page + 1}") + " · " + fmt.format(Date(e.at))
                    setTextColor(th.inkSoft); textSize = 11.5f
                })
                if (e.text.isNotBlank()) card.addView(TextView(this).apply {
                    text = e.text; setTextColor(th.ink); textSize = 15f; setPadding(0, (4 * dp).toInt(), 0, 0)
                })
                root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { bottomMargin = (8 * dp).toInt() })
            }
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
