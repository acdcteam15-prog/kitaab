package com.pdfreader.app.ui.stats

import com.pdfreader.app.ui.base.L

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.R
import com.pdfreader.app.data.local.AppDatabase
import com.pdfreader.app.data.repository.DriveRepository
import com.pdfreader.app.data.repository.ProgressRepository
import com.pdfreader.app.databinding.ActivityStatsBinding
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranStats
import com.pdfreader.app.quran.QuranStore
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Reading stats in the app's own look: streak, this week, all time, the Quran, and one card per book.
 * The heatmap is opened from here (it used to be a separate menu item).
 */
class StatsActivity : com.pdfreader.app.ui.base.BaseActivity() {

    private lateinit var binding: ActivityStatsBinding
    private lateinit var prefs: PreferenceManager
    private lateinit var th: QTheme
    private lateinit var progressRepo: ProgressRepository

    private val d get() = resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * d).toInt()
    private val line get() = (th.inkSoft and 0x00FFFFFF) or 0x33000000

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityStatsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = PreferenceManager(this)
        th = QuranThemes.current(this)
        progressRepo = ProgressRepository(this)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply { setDisplayHomeAsUpEnabled(true); title = L.t("Reading stats", "إحصاءات القراءة") }
        loadStats()
    }

    private class Quran(val streak: Int, val todayMin: Long, val khatmas: Int, val days: List<Pair<String, Long>>)

    private fun loadStats() {
        val dao = AppDatabase.getInstance(this).progressDao()
        val driveRepo = DriveRepository(this)
        lifecycleScope.launch {
            val names = withContext(Dispatchers.IO) {
                driveRepo.getAllDownloadedBooks(prefs.currentUser).associate { it.id to it.name }
            }
            val quran = withContext(Dispatchers.IO) { readQuran() }
            val week = progressRepo.getWeeklySummary(prefs)
            dao.getAllProgressForOwner(prefs.currentUser).collectLatest { list ->
                render(list, names, week, quran)
            }
        }
    }

    private fun readQuran(): Quran {
        val st = QuranStore.get(this).state
        val today = QuranStore.today()
        val days = (6 downTo 0).map { back ->
            val day = today - back
            val label = LocalDate.ofEpochDay(day).dayOfWeek
                .getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()).take(2)
            label to ((st.readSecs[day.toString()] ?: 0L) / 60)
        }
        return Quran(QuranStats.streak(st, today), (st.readSecs[today.toString()] ?: 0L) / 60, st.khatmasDone, days)
    }

    // ── Rendering ─────────────────────────────────────────────────────────────

    private fun render(
        list: List<com.pdfreader.app.data.model.ReadingProgress>,
        names: Map<String, String>,
        week: PreferenceManager.WeekSummary,
        quran: Quran
    ) {
        val root = binding.statsRoot
        root.removeAllViews()

        val totalPages = list.sumOf { it.currentPage }
        val totalMs = list.sumOf { it.totalReadingTimeMs }
        val finished = list.count { it.isFinished }

        root.addView(row(
            tile(R.drawable.ic_q_flame, "${prefs.streakNow}", L.t("Day streak", "أيام متتالية"), L.t("Best ${maxOf(prefs.bestStreak, prefs.readingStreakDays)}", "الأفضل ${maxOf(prefs.bestStreak, prefs.readingStreakDays)}")),
            tile(R.drawable.ic_q_stats, "${week.pagesThisWeek}", L.t("Pages this week", "صفحات هذا الأسبوع"), L.t("${duration(week.minutesThisWeek)} · ${week.daysActive} days", "${duration(week.minutesThisWeek)} · ${L.daysAr(week.daysActive)}"))
        ))
        root.addView(row(
            tile(R.drawable.ic_q_clock, duration(TimeUnit.MILLISECONDS.toMinutes(totalMs)), L.t("Total time", "الوقت الكلي"), L.t("$totalPages pages read", "المقروء: ${L.pagesAr(totalPages)}")),
            tile(R.drawable.ic_q_book, "$finished / ${list.size}", L.t("Books finished", "كتب منتهية"), null)
        ))

        // Quran
        root.addView(section("Quran"))
        root.addView(row(
            tile(R.drawable.ic_q_flame, "${quran.streak}", L.t("Quran streak", "تتابع القرآن"), L.t("${quran.todayMin} min today", "${quran.todayMin} د اليوم")),
            tile(R.drawable.ic_q_check, "${quran.khatmas}", L.t("Khatmas finished", "ختمات منتهية"), null)
        ))
        root.addView(card().apply {
            addView(small(L.t("Minutes read, last 7 days", "دقائق القراءة، آخر ٧ أيام")))
            addView(WeekBars(this@StatsActivity, quran.days, th), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)).apply { topMargin = dp(8) })
        })

        // Books
        root.addView(section(L.t("Books", "الكتب")))
        if (list.isEmpty()) {
            root.addView(card().apply { addView(small(L.t("No reading data yet. Start reading to see your stats.", "لا توجد بيانات قراءة بعد. ابدأ القراءة لترى إحصاءاتك."))) })
        }
        for (p in list.sortedByDescending { it.lastReadTimestamp }) {
            val name = names[p.bookId] ?: p.bookName.ifEmpty { p.bookId.take(12) + "…" }
            val pct = if (p.totalPages > 0) (p.currentPage.toFloat() / p.totalPages * 100).toInt().coerceIn(0, 100) else 0
            val mins = TimeUnit.MILLISECONDS.toMinutes(p.totalReadingTimeMs)
            root.addView(card().apply {
                addView(TextView(this@StatsActivity).apply {
                    text = name; setTextColor(th.ink); textSize = 15f; setTypeface(typeface, Typeface.BOLD)
                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                })
                addView(small(L.t("Page ${p.currentPage + 1} of ${p.totalPages} · $pct% · ${duration(mins)}", "صفحة ${p.currentPage + 1} من ${p.totalPages} · $pct% · ${duration(mins)}") + if (p.isFinished) L.t(" · Finished", " · منتهٍ") else "")
                    .apply { setPadding(0, dp(2), 0, dp(8)) })
                addView(bar(pct))
            }, margins(top = 8))
        }

        // Heatmap
        root.addView(card().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true; isFocusable = true
            setOnClickListener { startActivity(Intent(this@StatsActivity, HeatmapActivity::class.java)) }
            addView(TextView(this@StatsActivity).apply { text = L.t("Reading heatmap", "خريطة القراءة الحرارية"); setTextColor(th.ink); textSize = 15f },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(ImageView(this@StatsActivity).apply { setImageResource(R.drawable.ic_q_chevron); setColorFilter(th.accent) },
                LinearLayout.LayoutParams(dp(20), dp(20)))
        }, margins(top = 16))
    }

    // ── Small view helpers (all in the app theme) ──────────────────────────────

    private fun margins(top: Int = 0) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(top) }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = rounded(th.surface, 18f, this@StatsActivity, line, 1f)
        layoutParams = margins(top = 8)
    }

    private fun small(t: String) = TextView(this).apply { text = t; setTextColor(th.inkSoft); textSize = 12.5f }

    private fun section(t: String) = TextView(this).apply {
        text = t.uppercase(Locale.ROOT); setTextColor(th.accent); textSize = 12f; setTypeface(typeface, Typeface.BOLD)
        letterSpacing = 0.1f; setPadding(dp(2), dp(22), 0, dp(2))
    }

    private fun tile(icon: Int, value: String, label: String, sub: String?): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = rounded(th.surface, 18f, this@StatsActivity, line, 1f)
        val top = LinearLayout(this@StatsActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ImageView(this@StatsActivity).apply { setImageResource(icon); setColorFilter(th.accent) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        top.addView(TextView(this@StatsActivity).apply { text = label; setTextColor(th.inkSoft); textSize = 12.5f; setPadding(dp(8), 0, 0, 0) })
        addView(top)
        addView(TextView(this@StatsActivity).apply {
            text = value; setTextColor(th.ink); textSize = 24f; setTypeface(typeface, Typeface.BOLD); setPadding(0, dp(8), 0, 0)
        })
        addView(TextView(this@StatsActivity).apply {
            text = sub ?: " "; setTextColor(th.inkSoft); textSize = 12f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
    }

    private fun row(a: View, b: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        isBaselineAligned = false
        addView(a, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(5) })
        addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(5) })
        layoutParams = margins(top = 10)
    }

    private fun bar(pct: Int): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = rounded(th.banner, 4f, this@StatsActivity)
        if (pct > 0) addView(View(this@StatsActivity).apply { background = accentFill(th.accent, 4f, this@StatsActivity) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, pct.toFloat()))
        if (pct < 100) addView(View(this@StatsActivity), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, (100 - pct).toFloat()))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8))
    }

    private fun duration(minutes: Long): String =
        if (minutes >= 60) L.t("${minutes / 60} h ${minutes % 60} min", "${minutes / 60} س ${minutes % 60} د") else L.t("$minutes min", "$minutes د")

    /** Seven bars, today highlighted, with the minutes above each bar and the weekday below. */
    private class WeekBars(ctx: android.content.Context, private val days: List<Pair<String, Long>>, private val th: QTheme) : View(ctx) {
        private val d = resources.displayMetrics.density
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 11 * d }
        private val rect = RectF()

        override fun onDraw(c: Canvas) {
            val max = (days.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
            val slot = width / days.size.toFloat()
            val barW = slot * 0.46f
            val labelH = 18 * d
            val topH = 16 * d
            val chartH = height - labelH - topH
            for ((i, p) in days.withIndex()) {
                val cx = slot * i + slot / 2
                val h = (chartH * p.second / max).coerceAtLeast(if (p.second > 0) 4 * d else 3 * d)
                val bottom = topH + chartH
                rect.set(cx - barW / 2, bottom - h, cx + barW / 2, bottom)
                barPaint.color = if (i == days.lastIndex) th.accent else th.banner
                c.drawRoundRect(rect, 6 * d, 6 * d, barPaint)
                text.color = th.inkSoft
                if (p.second > 0) c.drawText(p.second.toString(), cx, bottom - h - 4 * d, text)
                c.drawText(p.first, cx, height - 3 * d, text)
            }
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) onBackPressedDispatcher.onBackPressed()
        return super.onOptionsItemSelected(item)
    }
}
