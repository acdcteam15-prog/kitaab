package com.pdfreader.app.ui.home

import com.pdfreader.app.ui.base.L

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Bundle
import android.util.Log
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SearchView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.pdfreader.app.KitaabApplication
import com.pdfreader.app.R
import com.pdfreader.app.data.model.Book
import com.pdfreader.app.data.model.ReadingProgress
import com.pdfreader.app.data.model.prettyTitle
import com.pdfreader.app.data.pdf.cleanBookName
import com.pdfreader.app.data.repository.DriveRepository
import com.pdfreader.app.data.repository.ProgressRepository
import com.pdfreader.app.databinding.ActivityHomeBinding
import com.pdfreader.app.databinding.BottomSheetBookDetailsBinding
import com.pdfreader.app.databinding.DialogAddPdfBinding
import com.pdfreader.app.sync.NetworkMonitor
import com.pdfreader.app.ui.auth.LoginActivity
import com.pdfreader.app.ui.finished.FinishedShelfActivity
import com.pdfreader.app.ui.reader.ReaderActivity
import com.pdfreader.app.ui.settings.SettingsActivity
import com.pdfreader.app.ui.upload.PdfEditActivity
import com.pdfreader.app.ui.stats.StatsActivity
import com.pdfreader.app.utils.PreferenceManager
import com.pdfreader.app.worker.DownloadWorker
import com.pdfreader.app.worker.SyncPullWorker
import com.pdfreader.app.worker.UploadWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.abs

class HomeActivity : com.pdfreader.app.ui.base.BaseActivity() {

    private val TAG = "HomeActivity"

    private lateinit var binding: ActivityHomeBinding
    private lateinit var prefs: PreferenceManager
    private lateinit var driveRepo: DriveRepository
    private lateinit var progressRepo: ProgressRepository
    private lateinit var bookAdapter: BookAdapter
    private lateinit var readingAdapter: CoverRowAdapter
    private lateinit var finishedRowAdapter: CoverRowAdapter
    private var finishedList: List<ReadingProgress> = emptyList()
    private var skeletonAnim: ObjectAnimator? = null

    private var allBooks: List<Pair<Book, ReadingProgress?>> = emptyList()
    private var isOpeningBook = false   // prevents double-launch on rapid taps
    private var currentSort   = SortMode.LAST_READ
    private var currentSearch = ""
    private var finishedCount = 0
    private var hasLoadedOnce = false

    enum class SortMode { NAME, LAST_READ, PROGRESS }

    /** Smart shelves (#10): filters that fill themselves. */
    enum class Smart(val label: String) { ALL("All"), ALMOST(L.t("🏁 Almost done", "🏁 على وشك الانتهاء")), FORGOTTEN(L.t("💤 Forgotten", "💤 منسي")), NOT_STARTED(L.t("✨ Not started", "✨ لم يبدأ")) }
    private var smart = Smart.ALL
    private val smartChips = mutableMapOf<Smart, com.google.android.material.chip.Chip>()

    companion object {
        /** Widget / reminder tap: open the last book straight away. */
        const val EXTRA_OPEN_LAST = "open_last"
        private const val THIRTY_DAYS = 30L * 24 * 60 * 60 * 1000
    }
    private var pendingOpenLast = false

    private val app get() = application as KitaabApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHomeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs        = PreferenceManager(this)
        driveRepo    = DriveRepository(this)
        progressRepo = ProgressRepository(this)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = ""
        setupHeader()
        startSkeleton()

        setupRecycler()
        setupRows()
        setupSmartShelves()
        setupGoalRing()
        setupTiles()
        pendingOpenLast = intent.getBooleanExtra(EXTRA_OPEN_LAST, false)
        setupSwipeRefresh()
        setupContinueReading()
        setupSearch()
        updateStreakBanner()
        applyAutoNightMode()
        loadBooks()
        loadWeeklySummary()
        observeProgressUpdates()
        observeSyncState()
        observeDownloads()
        setupAddButton()
        observeUploads()
        SyncPullWorker.schedule(this)   // 15-min safety net; real-time sync is app-level
    }

    // ── Live Room updates (from sync on this or the other device) ─────────────
    private fun observeProgressUpdates() {
        lifecycleScope.launch {
            progressRepo.getAllProgressFlow(prefs.currentUser).collectLatest { progressList ->
                finishedList  = progressList.filter { it.isFinished }.sortedByDescending { it.finishedAt }
                finishedCount = finishedList.size
                updateFinishedEntry()
                updateHeaderSubtitle()
                if (allBooks.isEmpty()) return@collectLatest
                val progressMap = progressList.associateBy { it.bookId }
                val updated = allBooks.map { (book, _) -> Pair(book, progressMap[book.id]) }
                if (updated != allBooks) {
                    allBooks = updated
                    applyFilters()
                }
            }
        }
    }

    // ── Sync status + offline banner (reactive, no leaked callbacks) ─────────
    private fun observeSyncState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(NetworkMonitor.online, progressRepo.pendingCountFlow(prefs.currentUser), uploadStatus) { online, pending, up ->
                    Triple(online, pending, up)
                }.collectLatest { (online, pending, up) ->
                    animateVisibility(binding.tvOfflineBanner, !online)
                    binding.tvSyncStatus.text = when {
                        up.count > 0 && !online -> L.t("⏸ ${up.count} upload(s) waiting for internet", "⏸ ${up.count} ملف بانتظار الإنترنت للرفع")
                        up.count > 0            -> uploadingLabel(up)
                        pending > 0 && !online  -> L.t("⏸ $pending change(s) waiting for internet", "⏸ $pending تغيير بانتظار الإنترنت")
                        pending > 0             -> L.t("⬆ Syncing $pending change(s)…", "⬆ جارٍ مزامنة $pending تغيير…")
                        else                    -> L.t("✓ All changes synced", "✓ تمت مزامنة كل التغييرات")
                    }
                    binding.tvSyncStatus.setTextColor(
                        if (pending > 0 || up.count > 0) themeColor(R.attr.kAccentDark) else getColor(android.R.color.holo_green_dark)
                    )
                }
            }
        }
    }

    private fun animateVisibility(v: View, show: Boolean) {
        if (show && v.visibility != View.VISIBLE) {
            v.alpha = 0f; v.visibility = View.VISIBLE
            v.animate().alpha(1f).setDuration(200).start()
        } else if (!show && v.visibility == View.VISIBLE) {
            v.animate().alpha(0f).setDuration(200).withEndAction { v.visibility = View.GONE }.start()
        }
    }

    // ── Weekly summary ────────────────────────────────────────────────────────
    private fun loadWeeklySummary() {
        lifecycleScope.launch {
            val summary = progressRepo.getWeeklySummary(prefs)
            if (summary.pagesThisWeek > 0 || summary.minutesThisWeek > 0) {
                binding.cardWeeklySummary.visibility = View.VISIBLE
                binding.tvWeekPages.text   = summary.pagesThisWeek.toString()
                binding.tvWeekMinutes.text = summary.minutesThisWeek.toString()
                binding.tvWeekDays.text    = summary.daysActive.toString()
                weekPages = summary.pagesThisWeek
                updateHeaderSubtitle()
            } else {
                binding.cardWeeklySummary.visibility = View.GONE
            }
        }
    }

    // ── Streak banner ─────────────────────────────────────────────────────────
    /** Quran card at the top of the library: where you stopped and today's khatma wird. */
    // ── Prayer card: next prayer with a live countdown ──────────────────────────
    private val prayerHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val prayerTick = object : Runnable {
        override fun run() { updatePrayerCard(); prayerHandler.postDelayed(this, 1000L) }
    }

    override fun onPause() {
        prayerHandler.removeCallbacks(prayerTick)
        super.onPause()
    }

    private fun updatePrayerCard() {
        val ar = com.pdfreader.app.prayer.PrayerUi::ar
        val st = com.pdfreader.app.prayer.PrayerStore(this)
        val s = st.setup()
        val now = System.currentTimeMillis()
        val date = java.time.LocalDate.now(s.zone)
        val today = com.pdfreader.app.prayer.PrayerCalc.day(date, s)
        val (p, at) = com.pdfreader.app.prayer.PrayerWidget.next(this, now)
        val shown = if (today.millis(com.pdfreader.app.prayer.Prayer.ISHA) <= now) com.pdfreader.app.prayer.PrayerCalc.day(date.plusDays(1), s) else today
        val ramadan = st.ramadanActive(date)
        val name = if (ramadan && p == com.pdfreader.app.prayer.Prayer.MAGHRIB) L.t("Iftar", "الإفطار") else p.label
        binding.tvPrayerNext.text = "$name · ${ar(shown.clock(p))}"
        val left = ((at - now) / 1000L).coerceAtLeast(0)
        val count = ar("%02d:%02d:%02d".format(left / 3600, left % 3600 / 60, left % 60))
        binding.tvPrayerCountdown.text = count
        prayerName = name; prayerClock = ar(shown.clock(p)); prayerCount = count; prayerLeft = left
        updateTodayCard(false)
    }

    /** Azkar card: today's progress over the three daily azkar and a button for the ones that fit the time of day. */
    private fun updateAzkarCard() {
        val ctx = this
        val (done, total) = com.pdfreader.app.azkar.AzkarStore.overall(ctx)
        val h = java.time.LocalTime.now().hour
        val section = when { h in 3..14 -> "morning"; h in 15..20 -> "evening"; else -> "sleep" }
        val name = com.pdfreader.app.azkar.AzkarSections.get(section)?.title ?: ""
        val ar = com.pdfreader.app.quran.QuranIndex::toArabicDigits
        binding.tvAzkarTitle.text = L.t("Azkar", "الأذكار")
        binding.tvAzkarCount.text = L.t("$done of $total today", "${ar(done)} من ${ar(total)} اليوم")
        binding.tileAzkar.setOnClickListener { com.pdfreader.app.azkar.AzkarActivity.open(ctx) }
    }

    // ── Today card: one card that follows the time of day ─────────────────────────
    private var todayMode = ""
    private var prayerName = ""
    private var prayerClock = ""
    private var prayerCount = ""
    private var prayerLeft = 0L
    private var quranLineText = ""

    /** Soon before a prayer: the countdown. Morning / evening / night: that azkar. Otherwise: go on with the Quran. */
    private fun updateTodayCard(force: Boolean) {
        val ctx = this
        val h = java.time.LocalTime.now().hour
        val mode = when {
            prayerLeft in 1..1800 -> "prayer"
            h in 3..10 -> "morning"
            h in 15..20 -> "evening"
            h >= 21 || h < 3 -> "sleep"
            else -> "quran"
        }
        if (mode == "prayer") {
            binding.tvTodayTitle.text = L.t("$prayerName in $prayerCount", "$prayerName بعد $prayerCount")
            if (mode == todayMode && !force) return
        } else if (mode == todayMode && !force) return
        val changed = mode != todayMode
        todayMode = mode
        val ar = com.pdfreader.app.quran.QuranIndex::toArabicDigits
        binding.tvTodayLabel.text = L.t("TODAY", "اليوم")
        when (mode) {
            "prayer" -> {
                binding.ivTodayIcon.setImageResource(R.drawable.ic_q_mosque)
                binding.tvTodaySub.text = L.t("Prayer time at $prayerClock", "موعد الصلاة $prayerClock")
                binding.pbToday.visibility = View.GONE
                binding.tvTodayAction.text = L.t("Open prayer times", "فتح مواقيت الصلاة")
                val go = View.OnClickListener { startActivity(Intent(ctx, com.pdfreader.app.prayer.PrayerActivity::class.java)) }
                binding.cardToday.setOnClickListener(go); binding.tvTodayAction.setOnClickListener(go)
            }
            "quran" -> {
                binding.ivTodayIcon.setImageResource(R.drawable.ic_q_book)
                binding.tvTodayTitle.text = L.t("Continue the Quran", "أكمل القرآن")
                binding.tvTodaySub.text = quranLineText
                binding.pbToday.visibility = View.GONE
                binding.tvTodayAction.text = L.t("Continue", "متابعة")
                binding.cardToday.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.quran.QuranHomeActivity::class.java)) }
                binding.tvTodayAction.setOnClickListener { com.pdfreader.app.quran.QuranReaderActivity.open(ctx) }
            }
            else -> {
                val (done, total) = com.pdfreader.app.azkar.AzkarStore.overall(ctx)
                val name = com.pdfreader.app.azkar.AzkarSections.get(mode)?.title ?: ""
                binding.ivTodayIcon.setImageResource(if (mode == "sleep") R.drawable.ic_q_moon else R.drawable.ic_q_sun)
                binding.tvTodayTitle.text = name
                binding.tvTodaySub.text = L.t("$done of $total azkar done today", "${ar(done)} من ${ar(total)} من أذكار اليوم")
                binding.pbToday.visibility = View.VISIBLE
                binding.pbToday.setProgressCompat(if (total == 0) 0 else done * 100 / total, true)
                binding.tvTodayAction.text = L.t("Open $name", "فتح $name")
                binding.cardToday.setOnClickListener { com.pdfreader.app.azkar.AzkarActivity.open(ctx) }
                binding.tvTodayAction.setOnClickListener { com.pdfreader.app.azkar.AzkarReaderActivity.open(ctx, mode) }
            }
        }
        if (changed) {   // the card's content fades in when the time of day moves on
            binding.todayBody.alpha = 0.2f
            binding.todayBody.animate().alpha(1f).setDuration(320).start()
        }
    }

    private fun setupTiles() {
        val ctx = this
        binding.tvLibraryTitle.text = L.t("Library", "المكتبة")
        binding.tvQuranTitle.text = L.t("Quran", "القرآن")
        binding.tvPrayerTitle.text = L.t("Prayer", "الصلاة")
        binding.tileLibrary.setOnClickListener {
            binding.appBar.setExpanded(false, true)
            binding.scrollContent.post { binding.scrollContent.smoothScrollTo(0, binding.sectionLibrary.top) }
        }
        binding.tileQuran.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.quran.QuranHomeActivity::class.java)) }
        binding.tilePrayer.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.prayer.PrayerActivity::class.java)) }
    }

    private fun updateQuranCard() {
        val ctx = this
        lifecycleScope.launch {
            val line = withContext(Dispatchers.IO) {
                val idx = com.pdfreader.app.quran.QuranData.index(ctx)
                val st = com.pdfreader.app.quran.QuranStore.get(ctx).state
                val ar = com.pdfreader.app.quran.QuranIndex::toArabicDigits
                val k = st.khatma
                val wird = if (k == null || k.finished || k.days <= 0) "" else {
                    val left = k.remainingToday(com.pdfreader.app.quran.QuranStore.today())
                    " · " + if (left == 0) L.t("✅ Today's wird done", "✅ ورد اليوم") else L.t("Wird: $left ayat left", "الورد: ${ar(left)} آية")
                }
                L.t("${idx.label(st.lastG)} · p. ${idx.pageOf(st.lastG)}$wird", "${idx.label(st.lastG)} · ص ${ar(idx.pageOf(st.lastG))}$wird")
            }
            binding.tvQuranLine.text = line
            quranLineText = line
            if (todayMode == "quran") updateTodayCard(true)
        }
    }

    private fun updateStreakBanner() {
        val streak = prefs.readingStreakDays
        if (streak >= 2) {
            binding.tvStreakBanner.visibility = View.VISIBLE
            binding.tvStreakBanner.text = L.t("🔥 $streak-day streak", "🔥 $streak يومًا متتاليًا")
        } else {
            binding.tvStreakBanner.visibility = View.GONE
        }
    }

    // ── Auto Night Mode ───────────────────────────────────────────────────────
    private fun applyAutoNightMode() {
        if (!prefs.autoNightMode) return
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val nightStart = prefs.nightModeStartHour
        val nightEnd   = prefs.nightModeEndHour
        val isNight = if (nightStart > nightEnd) hour >= nightStart || hour < nightEnd
                      else hour in nightStart until nightEnd
        if (isNight && prefs.readingTheme != "NIGHT" && prefs.readingTheme != "DARK") {
            prefs.readingTheme = "DARK"
        }
    }

    // ── Continue Reading ──────────────────────────────────────────────────────
    private fun setupContinueReading() {
        binding.cardContinueReading.visibility = View.GONE
        val open = View.OnClickListener {
            val pair = allBooks.find { it.first.id == prefs.lastOpenedBookId } ?: return@OnClickListener
            openBook(pair.first, pair.second)
        }
        binding.btnContinueReading.setOnClickListener(open)
        binding.cardContinueReading.setOnClickListener(open)
    }

    private fun updateContinueReading() {
        val bookId = prefs.lastOpenedBookId
        val pair = allBooks.find { it.first.id == bookId }
        if (bookId.isEmpty() || pair == null || pair.first.localPath == null || pair.second?.isFinished == true) {
            binding.cardContinueReading.visibility = View.GONE; return
        }
        val (book, progress) = pair
        if (binding.cardContinueReading.visibility != View.VISIBLE) {
            binding.cardContinueReading.visibility = View.VISIBLE
            binding.cardContinueReading.startAnimation(AnimationUtils.loadAnimation(this, R.anim.item_fade_up))
        }
        binding.tvContinueTitle.text = book.displayName
        Glide.with(this).load(coverOf(book) ?: R.drawable.ic_pdf_placeholder)
            .placeholder(R.drawable.ic_pdf_placeholder).centerCrop().into(binding.ivContinueCover)
        if (progress != null && progress.totalPages > 0) {
            binding.tvContinuePage.text = L.t("Page ${progress.currentPage + 1} / ${progress.totalPages} • ${progress.percent}%", "صفحة ${progress.currentPage + 1} / ${progress.totalPages} • ${progress.percent}%")
            binding.progressContinue.setProgress(progress.percent, true)
        } else {
            binding.tvContinuePage.text = L.t("Start reading", "ابدأ القراءة")
            binding.progressContinue.progress = 0
        }
    }

    // ── Smart shelves (#10) ──────────────────────────────────────────────────

    private fun matches(s: Smart, pair: Pair<Book, ReadingProgress?>): Boolean {
        val (book, p) = pair
        return when (s) {
            Smart.ALL         -> true
            Smart.ALMOST      -> p != null && p.totalPages > 0 && p.percent >= 80
            Smart.FORGOTTEN   -> p != null && p.currentPage > 0 &&
                                 p.lastReadTimestamp < System.currentTimeMillis() - THIRTY_DAYS
            Smart.NOT_STARTED -> book.localPath != null && (p == null || p.currentPage == 0)
        }
    }

    private fun setupSmartShelves() {
        Smart.values().forEach { s ->
            val chip = com.google.android.material.chip.Chip(this, null,
                com.google.android.material.R.attr.chipStyle).apply {
                text = s.label
                isCheckable = true
                isChecked = s == smart
                setOnClickListener {
                    if (smart != s) {
                        smart = s
                        applyFilters()
                        binding.rvBooks.scheduleLayoutAnimation()
                    }
                    isChecked = true
                }
            }
            smartChips[s] = chip
            binding.chipsSmart.addView(chip)
        }
    }

    private fun updateSmartCounts(active: List<Pair<Book, ReadingProgress?>>) {
        smartChips.forEach { (s, chip) ->
            val n = active.count { matches(s, it) }
            chip.text = if (s == Smart.ALL) "${s.label} ($n)" else "${s.label}  $n"
            // Hide empty smart shelves (except the one currently selected)
            chip.visibility = if (s == Smart.ALL || n > 0 || s == smart) View.VISIBLE else View.GONE
        }
    }

    // ── Daily goal ring + reminder (#11) ─────────────────────────────────────

    private val notifPermission = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            prefs.goalReminderEnabled = false
            com.pdfreader.app.worker.GoalReminderWorker.schedule(this)
            Toast.makeText(this, L.t("Reminder needs notification permission", "التذكير يحتاج إذن الإشعارات"), Toast.LENGTH_LONG).show()
        }
    }

    private fun setupGoalRing() {
        binding.goalRing.set(prefs.pagesToday, prefs.dailyPageGoal, animate = false)
        binding.goalRing.setOnClickListener { showGoalDialog() }
    }

    private fun showGoalDialog() {
        val goals = intArrayOf(5, 10, 20, 30, 50, 100)
        val labels = goals.map { L.t("$it pages a day", "$it صفحة يوميًا") }.toTypedArray()
        val current = goals.indexOf(prefs.dailyPageGoal).coerceAtLeast(-1)
        val remindLabel = if (prefs.goalReminderEnabled)
            L.t("🔔 Reminder at %02d:%02d (tap to change)", "🔔 التذكير عند %02d:%02d (اضغط للتغيير)").format(prefs.goalReminderMinutes / 60, prefs.goalReminderMinutes % 60)
        else L.t("🔕 Daily reminder: off", "🔕 التذكير اليومي: متوقف")
        AlertDialog.Builder(this)
            .setTitle(L.t("🎯 Daily goal — ${prefs.pagesToday} / ${prefs.dailyPageGoal} today", "🎯 هدف اليوم — ${prefs.pagesToday} / ${prefs.dailyPageGoal}"))
            .setSingleChoiceItems(labels, current) { d, i ->
                prefs.dailyPageGoal = goals[i]
                binding.goalRing.set(prefs.pagesToday, prefs.dailyPageGoal)
                com.pdfreader.app.widget.ReadingWidget.refresh(this)
                d.dismiss()
            }
            .setNeutralButton(remindLabel) { _, _ -> showReminderDialog() }
            .setNegativeButton(L.t("Close", "إغلاق"), null)
            .show()
    }

    private fun showReminderDialog() {
        val opts = arrayOf("Off", L.t("Pick a time…", "اختر وقتًا…"))
        AlertDialog.Builder(this).setTitle(L.t("Daily reading reminder", "تذكير القراءة اليومي"))
            .setItems(opts) { _, i ->
                if (i == 0) {
                    prefs.goalReminderEnabled = false
                    com.pdfreader.app.worker.GoalReminderWorker.schedule(this)
                    Toast.makeText(this, L.t("Reminder off", "التذكير متوقف"), Toast.LENGTH_SHORT).show()
                } else {
                    val m = prefs.goalReminderMinutes
                    android.app.TimePickerDialog(this, { _, h, min ->
                        prefs.goalReminderMinutes = h * 60 + min
                        prefs.goalReminderEnabled = true
                        com.pdfreader.app.worker.GoalReminderWorker.schedule(this)
                        if (android.os.Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        Toast.makeText(this, L.t("🔔 I'll remind you at %02d:%02d if the goal isn't met", "🔔 سأذكّرك عند %02d:%02d إن لم يتحقق الهدف").format(h, min),
                            Toast.LENGTH_LONG).show()
                    }, m / 60, m % 60, true).show()
                }
            }.show()
    }

    // Upload status (Backup & restore moved to Settings)

    private data class UploadStatus(val count: Int = 0, val progress: Int = -1, val name: String = "")

    private val uploadStatus = MutableStateFlow(UploadStatus())
    private val finishedUploads = mutableSetOf<String>()
    private var uploadsPrimed = false   // the first WorkManager emission only records old results silently

    private val pickPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) stagePickedPdf(uri)
    }

    /** The editor queues the upload itself and returns RESULT_OK; cancel returns RESULT_CANCELED. */
    private val editPdf = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) toastUploadQueued()
    }

    private fun setupAddButton() {
        binding.fabAdd.setOnClickListener {
            Log.d(TAG, "+ tapped → opening PDF picker")
            try {
                pickPdf.launch(arrayOf("application/pdf"))
            } catch (e: Exception) {
                Log.e(TAG, "Picker failed: ${e.message}")
                Toast.makeText(this, L.t("Couldn't open the file picker: ${e.message}", "تعذّر فتح منتقي الملفات: ${e.message}"), Toast.LENGTH_LONG).show()
            }
        }

        // Slide away while scrolling down the library, come back on scroll up
        binding.scrollContent.setOnScrollChangeListener(NestedScrollView.OnScrollChangeListener { _, _, y, _, oldY ->
            if (y > oldY + 4) binding.fabAdd.hide() else if (y < oldY - 4) binding.fabAdd.show()
        })

        // Keep the button clear of the navigation bar (edge-to-edge on Android 15)
        val base = (16 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.fabAdd) { v, insets ->
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            v.updateLayoutParams<ViewGroup.MarginLayoutParams> { bottomMargin = base + nav }
            insets
        }
    }

    /** Copies the picked PDF into private storage (picker URIs can't be seeked or read later). */
    private fun stagePickedPdf(uri: Uri) {
        lifecycleScope.launch {
            val busy = showBusyDialog(L.t("Reading PDF…", "جارٍ قراءة PDF…"))
            val staged = withContext(Dispatchers.IO) { runCatching { copyToStaging(uri) } }
            busy.dismiss()
            staged.fold(
                onSuccess = { (file, name) -> showAddChoiceDialog(file, name) },
                onFailure = { Toast.makeText(this@HomeActivity, it.message ?: L.t("Couldn't read that file", "تعذّرت قراءة هذا الملف"), Toast.LENGTH_LONG).show() }
            )
        }
    }

    private fun copyToStaging(uri: Uri): Pair<File, String> {
        val dir  = File(filesDir, "pending_uploads").apply { mkdirs() }
        val file = File(dir, UUID.randomUUID().toString() + ".pdf")
        try {
            val input = contentResolver.openInputStream(uri) ?: throw IOException(L.t("Couldn't open that file", "تعذّر فتح هذا الملف"))
            input.use { src -> FileOutputStream(file).use { out -> src.copyTo(out) } }
            // Must really be a PDF — the header sits within the first KB
            val head = ByteArray(1024)
            val n = file.inputStream().use { it.read(head) }
            if (n <= 0 || !String(head, 0, n, Charsets.ISO_8859_1).contains("%PDF-"))
                throw IOException(L.t("That isn't a PDF file", "هذا ليس ملف PDF"))
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        val raw = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "Untitled"
        return file to cleanBookName(raw)
    }

    /** "Preview before uploading?" — with the book name editable right here. */
    private fun showAddChoiceDialog(file: File, name: String) {
        val view = DialogAddPdfBinding.inflate(layoutInflater)
        view.etName.setText(name)
        view.etName.setSelection(view.etName.length())
        view.tvMeta.text = "💾 %.1f MB".format(file.length() / 1_048_576f)
        fun chosenName() = cleanBookName(view.etName.text?.toString().orEmpty())

        var handedOff = false   // the editor / upload worker now owns the staged file
        AlertDialog.Builder(this)
            .setTitle(L.t("Add to your library", "إضافة إلى مكتبتك"))
            .setView(view.root)
            .setPositiveButton(L.t("Preview & edit", "معاينة وتعديل")) { _, _ ->
                handedOff = true
                editPdf.launch(Intent(this, PdfEditActivity::class.java)
                    .putExtra(PdfEditActivity.EXTRA_PATH, file.absolutePath)
                    .putExtra(PdfEditActivity.EXTRA_NAME, chosenName()))
            }
            .setNegativeButton(L.t("Upload now", "رفع الآن")) { _, _ ->
                handedOff = true
                UploadWorker.enqueue(this, file, chosenName(), prefs.currentUser)
                toastUploadQueued()
            }
            .setNeutralButton(L.t("Cancel", "إلغاء"), null)
            .setOnDismissListener { if (!handedOff) file.delete() }
            .show()
    }

    private fun toastUploadQueued() {
        Toast.makeText(this,
            if (NetworkMonitor.online.value) L.t("⬆ Uploading to your Drive…", "⬆ جارٍ الرفع إلى Drive…") else L.t("Queued — will upload when online", "في الانتظار — سيُرفع عند توفر الإنترنت"),
            Toast.LENGTH_SHORT).show()
    }

    private fun showBusyDialog(message: String): AlertDialog {
        val pad = (24 * resources.displayMetrics.density).toInt()
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(android.widget.ProgressBar(this@HomeActivity))
            addView(android.widget.TextView(this@HomeActivity).apply {
                text = message; textSize = 15f; setPadding(pad, 0, 0, 0)
            })
        }
        return AlertDialog.Builder(this).setView(row).setCancelable(false).show()
    }

    private fun uploadingLabel(up: UploadStatus): String {
        val title = if (up.name.length > 22) up.name.take(21) + "…" else up.name
        val pct   = if (up.progress >= 0) " ${up.progress}%" else "…"
        val more  = if (up.count > 1) " (+${up.count - 1})" else ""
        return if (title.isEmpty()) L.t("⬆ Uploading…$more", "⬆ جارٍ الرفع…$more") else L.t("⬆ Uploading $title$pct$more", "⬆ جارٍ رفع $title$pct$more")
    }

    /** Upload progress → status pill; refresh the library the moment a book lands on Drive. */
    private fun observeUploads() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WorkManager.getInstance(this@HomeActivity)
                    .getWorkInfosByTagFlow(UploadWorker.TAG_ALL)
                    .collectLatest { infos ->
                        var active = 0
                        var progress = -1
                        var name = ""
                        val done = mutableListOf<String>()
                        for (info in infos) {
                            val id = info.tags.firstOrNull { it.startsWith(UploadWorker.ID_PREFIX) }
                                ?.removePrefix(UploadWorker.ID_PREFIX) ?: continue
                            val title = info.tags.firstOrNull { it.startsWith(UploadWorker.NAME_PREFIX) }
                                ?.removePrefix(UploadWorker.NAME_PREFIX).orEmpty()
                            when (info.state) {
                                WorkInfo.State.RUNNING -> {
                                    active++
                                    progress = info.progress.getInt(UploadWorker.K_PROGRESS, 0)
                                    name = title
                                }
                                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                                    active++
                                    if (name.isEmpty()) name = title
                                }
                                WorkInfo.State.SUCCEEDED ->
                                    if (finishedUploads.add(id) && uploadsPrimed)
                                        done += info.outputData.getString(UploadWorker.K_NAME) ?: title
                                WorkInfo.State.FAILED ->
                                    if (finishedUploads.add(id) && uploadsPrimed) Toast.makeText(
                                        this@HomeActivity,
                                        info.outputData.getString(UploadWorker.K_ERROR).let { err -> L.t("Upload failed: ${err ?: "unknown error"}", "فشل الرفع: ${err ?: "خطأ غير معروف"}") },
                                        Toast.LENGTH_LONG).show()
                                else -> {}
                            }
                        }
                        uploadStatus.value = UploadStatus(active, progress, name)
                        uploadsPrimed = true
                        if (done.isNotEmpty()) {
                            Toast.makeText(this@HomeActivity,
                                done.joinToString { "“" + prettyTitle(it) + "”" }.let { names -> L.t("✓ $names added to your library", "✓ أُضيف $names إلى مكتبتك") },
                                Toast.LENGTH_LONG).show()
                            loadBooks()
                        }
                    }
            }
        }
    }

    // ── Header (greeting, collapse behaviour) ────────────────────────────────
    private var weekPages = 0

    private fun setupHeader() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (hour) { in 5..11 -> L.t("Good morning", "صباح الخير"); in 12..16 -> L.t("Good afternoon", "طاب يومك"); else -> L.t("Good evening", "مساء الخير") }
        binding.tvGreeting.text = "$part, ${prefs.currentUser}"
        updateHeaderSubtitle()

        // Show the compact title only once the header has collapsed
        binding.appBar.addOnOffsetChangedListener { bar, offset ->
            val collapsed = abs(offset) >= bar.totalScrollRange * 0.85f
            val title = if (collapsed) L.t("${prefs.currentUser}'s Library", "مكتبة ${prefs.currentUser}") else ""
            if (supportActionBar?.title != title) supportActionBar?.title = title
            binding.headerContent.alpha = (1f - (abs(offset).toFloat() / bar.totalScrollRange.coerceAtLeast(1)) * 1.4f).coerceIn(0f, 1f)
        }
    }

    private fun updateHeaderSubtitle() {
        val parts = mutableListOf<String>()
        val reading = allBooks.count { (_, p) -> p != null && p.currentPage > 0 && !p.isFinished }
        if (reading > 0) parts += L.t("$reading in progress", "$reading قيد القراءة")
        if (weekPages > 0) parts += L.t("$weekPages pages this week", "$weekPages صفحة هذا الأسبوع")
        if (finishedCount > 0) parts += L.t("$finishedCount finished", "$finishedCount منتهية")
        binding.tvHeaderSubtitle.text = if (parts.isEmpty()) L.t("What are we reading today?", "ماذا نقرأ اليوم؟") else parts.joinToString("  •  ")
    }

    // ── Skeleton while the first load runs ──────────────────────────────────
    private fun startSkeleton() {
        binding.layoutSkeleton.visibility = View.VISIBLE
        skeletonAnim = ObjectAnimator.ofFloat(binding.layoutSkeleton, View.ALPHA, 1f, 0.45f).apply {
            duration = 750; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
        }
    }

    private fun stopSkeleton() {
        if (binding.layoutSkeleton.visibility != View.VISIBLE) return
        skeletonAnim?.cancel(); skeletonAnim = null
        binding.layoutSkeleton.animate().alpha(0f).setDuration(180)
            .withEndAction { binding.layoutSkeleton.visibility = View.GONE }.start()
    }

    // ── Horizontal shelf rows ─────────────────────────────────────────────────
    private fun setupRows() {
        readingAdapter = CoverRowAdapter(
            onClick = { item -> allBooks.find { it.first.id == item.id }?.let { openBook(it.first, it.second) } },
            onLongClick = { item -> allBooks.find { it.first.id == item.id }?.let { showBookOptions(it.first) } }
        )
        binding.rvReading.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvReading.adapter = readingAdapter

        finishedRowAdapter = CoverRowAdapter(
            onClick = { startActivity(Intent(this, FinishedShelfActivity::class.java)) }
        )
        binding.rvFinishedBooks.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvFinishedBooks.adapter = finishedRowAdapter
        binding.tvFinishedHeader.setOnClickListener {
            startActivity(Intent(this, FinishedShelfActivity::class.java))
        }
    }

    private fun coverOf(book: Book): Any? = when {
        book.localThumbPath != null && File(book.localThumbPath).exists() -> File(book.localThumbPath)
        book.thumbnailUrl != null -> book.thumbnailUrl
        else -> null
    }

    private fun finishedCover(bookId: String): File? =
        progressRepo.archivedCoverFile(bookId).takeIf { it.exists() }
            ?: File(File(getExternalFilesDir(null), "thumbs"), "$bookId.png").takeIf { it.exists() }

    private fun updateReadingRow(active: List<Pair<Book, ReadingProgress?>>) {
        val heroId = prefs.lastOpenedBookId
        val items = active
            .filter { (b, p) -> p != null && p.currentPage > 0 && b.localPath != null && b.id != heroId }
            .sortedByDescending { it.second?.lastReadTimestamp ?: 0L }
            .take(12)
            .map { (b, p) -> CoverItem(b.id, b.displayName, "${p!!.percent}%", coverOf(b), p.percent) }
        readingAdapter.submitList(items)
        binding.sectionReading.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun updateFinishedEntry() {
        val sdf = SimpleDateFormat("MMM yyyy", Locale.getDefault())
        finishedRowAdapter.submitList(finishedList.take(12).map { p ->
            CoverItem(p.bookId, com.pdfreader.app.data.model.prettyTitle(p.bookName.ifEmpty { "Book" }),
                sdf.format(Date(p.finishedAt)), finishedCover(p.bookId))
        })
        // the Finished shelf is no longer on the page: a small trophy button in the toolbar opens it
        binding.sectionFinished.visibility = View.GONE
    }

    // ── Search ────────────────────────────────────────────────────────────────
    private fun setupSearch() { /* the magnifier in the toolbar (see onCreateOptionsMenu) replaces the old search bar */ }

    // ── Filters ───────────────────────────────────────────────────────────────
    private fun applyFilters() {
        // Finished books leave the library — they live on the Finished shelf
        var list = allBooks.filter { it.second?.isFinished != true }
        updateSmartCounts(list)
        list = list.filter { matches(smart, it) }
        if (currentSearch.isNotEmpty()) {
            list = list.filter { it.first.displayName.contains(currentSearch, ignoreCase = true) }
        }
        list = when (currentSort) {
            SortMode.NAME      -> list.sortedBy { it.first.displayName }
            SortMode.LAST_READ -> list.sortedByDescending { it.second?.lastReadTimestamp ?: 0L }
            SortMode.PROGRESS  -> list.sortedByDescending { it.second?.percent ?: 0 }
        }
        bookAdapter.submitList(list)
        binding.tvBookCount.text = L.t("${list.size} book${if (list.size == 1) "" else "s"}", "${list.size} كتاب")
        if (currentSearch.isEmpty()) binding.tvTileLibrary.text = binding.tvBookCount.text
        updateReadingRow(allBooks.filter { it.second?.isFinished != true })
        updateHeaderSubtitle()
        stopSkeleton()
        if (pendingOpenLast) {
            allBooks.find { it.first.id == prefs.lastOpenedBookId && it.first.localPath != null }?.let {
                pendingOpenLast = false
                openBook(it.first, it.second)
            }
        }
        if (list.isEmpty() && allBooks.isNotEmpty() && currentSearch.isEmpty()) {
            binding.layoutEmpty.visibility = View.VISIBLE
            binding.tvEmptySubtitle.text   = L.t("All caught up — every book is on your Finished shelf 🏆", "أنهيت كل شيء — كل كتبك في رف المنتهية 🏆")
        } else if (allBooks.isNotEmpty()) {
            binding.layoutEmpty.visibility = View.GONE
        }
        updateContinueReading()
    }

    private fun showSortDialog() {
        val options = arrayOf(L.t("📝 By Name", "📝 حسب الاسم"), L.t("🕐 Last Read", "🕐 آخر قراءة"), L.t("📊 By Progress", "📊 حسب التقدم"))
        AlertDialog.Builder(this)
            .setTitle(L.t("Sort Books", "ترتيب الكتب"))
            .setSingleChoiceItems(options, currentSort.ordinal) { d, which ->
                currentSort = SortMode.values()[which]; applyFilters(); d.dismiss()
            }.show()
    }

    // ── Recycler ──────────────────────────────────────────────────────────────
    private fun setupRecycler() {
        bookAdapter = BookAdapter(
            onReadClick        = { book, progress ->
                if (book.localPath == null) downloadBook(book) else openBook(book, progress)
            },
            onDownloadClick    = { book -> downloadBook(book) },
            onDeleteLocalClick = { book -> confirmDeleteLocal(book) },
            onCategoryClick    = { book -> showBookOptions(book) }
        )
        binding.rvBooks.apply {
            layoutManager = GridLayoutManager(this@HomeActivity, 3)
            adapter = bookAdapter
            setHasFixedSize(false)
            itemAnimator?.changeDuration = 150
            layoutAnimation = AnimationUtils.loadLayoutAnimation(this@HomeActivity, R.anim.layout_fade_up)
        }
    }

    private fun confirmDeleteLocal(book: Book) {
        AlertDialog.Builder(this)
            .setTitle(L.t("Delete local copy?", "حذف النسخة المحلية؟"))
            .setMessage(L.t("\"${book.name}\" will be removed from this device. Your progress, pin and bookmarks are kept.", "ستُحذف «${book.name}» من هذا الجهاز. يبقى تقدمك وعلامتك وإشاراتك."))
            .setPositiveButton(L.t("Delete", "حذف")) { _, _ ->
                driveRepo.deleteLocalPdf(book.id)
                Toast.makeText(this, L.t("Local copy deleted", "تم حذف النسخة المحلية"), Toast.LENGTH_SHORT).show()
                loadBooks()
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    /** Long-press menu on a book card. */
    private fun showBookOptions(book: Book) {
        val progress = allBooks.find { it.first.id == book.id }?.second
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions += L.t("ℹ Details", "ℹ التفاصيل") to { showBookDetailsSheet(book, progress) }
        actions += L.t("🏷 Set category", "🏷 تحديد التصنيف") to { showSetCategoryDialog(book) }
        actions += L.t("✅ Move to Finished shelf", "✅ نقل إلى رف المنتهية") to {
            lifecycleScope.launch {
                progressRepo.setFinished(book.id, prefs.currentUser, book.name, true, progress?.totalPages ?: 0)
                Toast.makeText(this@HomeActivity, L.t("Moved to Finished shelf", "تم النقل إلى رف المنتهية"), Toast.LENGTH_SHORT).show()
                if (book.localPath != null) {
                    AlertDialog.Builder(this@HomeActivity)
                        .setTitle(L.t("Delete the PDF too?", "حذف ملف PDF أيضًا؟"))
                        .setMessage(L.t("The reading record stays on the Finished shelf.", "يبقى سجل القراءة في رف المنتهية."))
                        .setPositiveButton(L.t("Delete PDF", "حذف PDF")) { _, _ -> driveRepo.deleteLocalPdf(book.id); loadBooks() }
                        .setNegativeButton(L.t("Keep", "إبقاء"), null).show()
                }
            }
            Unit
        }
        if (book.localPath != null) actions += L.t("🗑 Delete local copy", "🗑 حذف النسخة المحلية") to { confirmDeleteLocal(book) }

        AlertDialog.Builder(this)
            .setTitle(book.displayName)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    // ── Download queue (#10) ─────────────────────────────────────────────────

    /** Tap = queue (or cancel if already queued). Runs in WorkManager with live progress. */
    private fun downloadBook(book: Book) {
        if (bookAdapter.downloads.containsKey(book.id)) {
            DownloadWorker.cancel(this, book.id)
            Toast.makeText(this, L.t("Download cancelled", "أُلغي التنزيل"), Toast.LENGTH_SHORT).show()
            return
        }
        DownloadWorker.enqueue(this, book.driveFileId, book.name, book.owner, book.thumbnailUrl)
        val msg = when {
            prefs.downloadWifiOnly && !isOnWifi() -> L.t("Queued — will download on Wi-Fi", "في الانتظار — سيُنزَّل على الواي فاي")
            !NetworkMonitor.online.value          -> L.t("Queued — will download when online", "في الانتظار — سيُنزَّل عند توفر الإنترنت")
            else                                  -> L.t("Downloading ${book.displayName}…", "جارٍ تنزيل ${book.displayName}…")
        }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private val finishedDownloads = mutableSetOf<String>()

    private fun observeDownloads() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WorkManager.getInstance(this@HomeActivity)
                    .getWorkInfosByTagFlow(DownloadWorker.TAG_ALL)
                    .collectLatest { infos ->
                        val map = mutableMapOf<String, Int>()
                        var newlyDone = false
                        for (info in infos) {
                            val id = info.tags.firstOrNull { it.startsWith("dl:") }?.removePrefix("dl:") ?: continue
                            when (info.state) {
                                WorkInfo.State.RUNNING  -> map[id] = info.progress.getInt(DownloadWorker.K_PROGRESS, 0)
                                WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> map[id] = -1
                                WorkInfo.State.SUCCEEDED -> if (finishedDownloads.add(id)) newlyDone = true
                                WorkInfo.State.FAILED -> if (finishedDownloads.add(id)) Toast.makeText(
                                    this@HomeActivity, L.t("A download failed — tap ⬇ to retry", "فشل تنزيل — اضغط ⬇ لإعادة المحاولة"), Toast.LENGTH_LONG).show()
                                else -> {}
                            }
                        }
                        bookAdapter.downloads = map
                        if (newlyDone) loadBooks()
                    }
            }
        }
        // Old finished work records would re-trigger; start from a clean slate
        WorkManager.getInstance(this).pruneWork()
    }

    private fun isOnWifi(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun openBook(book: Book, progress: ReadingProgress?) {
        if (book.localPath == null) { Toast.makeText(this, L.t("Download the book first", "نزّل الكتاب أولًا"), Toast.LENGTH_SHORT).show(); return }
        if (isOpeningBook) return
        isOpeningBook = true
        prefs.lastOpenedBookId = book.id
        lifecycleScope.launch {
            try {
                // What THIS device had, before syncing
                val before = progressRepo.getProgressLocal(book.id, prefs.currentUser)
                // Pushes any pending local change first, then merges cloud (max ~3.5 s)
                val latest = progressRepo.getProgress(book.id, prefs.currentUser)

                // #12: if the other device moved the book, don't jump silently —
                // open where this device was and let the reader offer the jump.
                val movedRemotely = before != null && latest != null && before.currentPage > 0 &&
                        latest.currentPage != before.currentPage &&
                        latest.lastReadTimestamp > before.lastReadTimestamp
                val startPage = if (movedRemotely) before!!.currentPage
                                else latest?.currentPage ?: progress?.currentPage ?: 0

                val intent = (Intent(this@HomeActivity, ReaderActivity::class.java).apply {
                    putExtra("BOOK_ID",     book.id)
                    putExtra("BOOK_NAME",   book.name)
                    putExtra("OWNER",       book.owner)
                    putExtra("LOCAL_PATH",  book.localPath)
                    putExtra("START_PAGE",  startPage)
                    putExtra("TOTAL_PAGES", latest?.totalPages ?: progress?.totalPages ?: 0)
                    if (movedRemotely) putExtra("REMOTE_PAGE", latest!!.currentPage)
                })
                // UI 7: the page grows out of the cover you tapped
                val w = (96 * resources.displayMetrics.density).toInt()
                val h = (140 * resources.displayMetrics.density).toInt()
                val opts = androidx.core.app.ActivityOptionsCompat.makeScaleUpAnimation(
                    window.decorView, (lastTapX - w / 2).toInt(), (lastTapY - h / 2).toInt(), w, h)
                startActivity(intent, opts.toBundle())
            } finally {
                isOpeningBook = false
            }
        }
    }

    private fun showSetCategoryDialog(book: Book) {
        val categories = arrayOf(L.t("📖 Religion", "📖 دين"), L.t("🔬 Science", "🔬 علوم"), L.t("📚 Literature", "📚 أدب"),
            L.t("💼 Business", "💼 أعمال"), L.t("🏥 Health", "🏥 صحة"), L.t("🎨 Arts", "🎨 فنون"), "Other", "Uncategorized")
        AlertDialog.Builder(this)
            .setTitle(L.t("Set Category for\n${book.name}", "تصنيف\n${book.name}"))
            .setItems(categories) { _, which ->
                lifecycleScope.launch {
                    progressRepo.setCategory(book.id, prefs.currentUser, categories[which])
                    Toast.makeText(this@HomeActivity, L.t("Category: ${categories[which]}", "التصنيف: ${categories[which]}"), Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    // ── Load ──────────────────────────────────────────────────────────────────
    private fun setupSwipeRefresh() {
        binding.swipeRefresh.setOnRefreshListener {
            app.requestSync("pull-to-refresh")
            loadBooks()
        }
        binding.swipeRefresh.setColorSchemeColors(themeColor(R.attr.kAccent))
    }

    private fun loadBooks() {
        binding.swipeRefresh.isRefreshing = binding.layoutSkeleton.visibility != View.VISIBLE
        binding.layoutEmpty.visibility    = View.GONE
        val user = prefs.currentUser

        lifecycleScope.launch {
            // Step 1: downloaded books — file IO + cover rendering OFF the main thread (was a jank source)
            val localBooks = withContext(Dispatchers.IO) {
                driveRepo.getAllDownloadedBooks(user).map { it to progressRepo.getProgressLocal(it.id, user) }
            }
            Log.d(TAG, "Local books found: ${localBooks.size} for user=$user")
            val firstShow = allBooks.isEmpty()
            if (localBooks.isNotEmpty()) {
                allBooks = localBooks
                applyFilters()
                if (firstShow) binding.rvBooks.scheduleLayoutAnimation()
            }

            // Step 2: offline path
            if (!NetworkMonitor.online.value) {
                binding.swipeRefresh.isRefreshing = false
                stopSkeleton()
                if (localBooks.isEmpty()) {
                    binding.layoutEmpty.visibility = View.VISIBLE
                    binding.tvEmptySubtitle.text   = L.t("No internet. Connect to load your library.", "لا يوجد إنترنت. اتصل لتحميل مكتبتك.")
                }
                return@launch
            }

            // Step 3: Drive book list
            driveRepo.getBooksForUser(user).fold(
                onSuccess = { driveBooks ->
                    binding.swipeRefresh.isRefreshing = false
                    stopSkeleton()
                    if (driveBooks.isEmpty()) {
                        if (localBooks.isEmpty()) {
                            binding.layoutEmpty.visibility = View.VISIBLE
                            binding.tvEmptySubtitle.text   =
                                L.t("No books found in Drive.\nMake sure your Drive has:\nMy Drive › Books › $user › *.pdf", "لا توجد كتب في Drive.\nتأكد أن Drive يحتوي:\nMy Drive › Books › $user › *.pdf")
                        }
                        return@fold
                    }
                    // Keep downloaded books even if they were removed from Drive
                    val driveIds = driveBooks.map { it.id }.toSet()
                    val merged = withContext(Dispatchers.IO) {
                        driveBooks.map { it to progressRepo.getProgressLocal(it.id, user) } +
                            localBooks.filter { it.first.id !in driveIds }
                    }
                    val wasEmpty = allBooks.isEmpty()
                    allBooks = merged
                    applyFilters()
                    if (wasEmpty) binding.rvBooks.scheduleLayoutAnimation()
                },
                onFailure = { e ->
                    Log.e(TAG, "Drive fetch failed: ${e.javaClass.simpleName}: ${e.message}")
                    binding.swipeRefresh.isRefreshing = false
                    stopSkeleton()
                    val msg = when {
                        e.message?.contains("Unable to resolve host") == true ||
                        e.message?.contains("failed to connect") == true       -> L.t("Network error — check your connection", "خطأ في الشبكة — تحقق من اتصالك")
                        e.message?.contains("401") == true ||
                        e.message?.contains("403") == true                     -> L.t("Sign-in expired — please sign out and back in", "انتهت جلسة الدخول — سجّل الخروج ثم ادخل من جديد")
                        e.message?.contains(L.t("Books' folder not found", "مجلد Books غير موجود")) == true ->
                            L.t("Drive folder not found.\nExpected: My Drive › Books › $user", "مجلد Drive غير موجود.\nالمتوقع: My Drive › Books › $user")
                        e.message?.contains("not found inside") == true        ->
                            L.t("User folder not found.\nExpected: My Drive › Books › $user", "مجلد المستخدم غير موجود.\nالمتوقع: My Drive › Books › $user")
                        else -> L.t("Could not load library: ${e.message}", "تعذّر تحميل المكتبة: ${e.message}")
                    }
                    if (localBooks.isEmpty()) {
                        binding.layoutEmpty.visibility = View.VISIBLE
                        binding.tvEmptySubtitle.text   = msg
                    } else {
                        Toast.makeText(this@HomeActivity, msg, Toast.LENGTH_LONG).show()
                    }
                }
            )
        }
    }

    // ── Book details bottom sheet ────────────────────────────────────────────
    private fun showBookDetailsSheet(book: Book, progress: ReadingProgress?) {
        val dialog = BottomSheetDialog(this)
        val sheet  = BottomSheetBookDetailsBinding.inflate(layoutInflater)
        dialog.setContentView(sheet.root)

        val sdf   = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        val hours = if (progress != null) progress.totalReadingTimeMs / 3_600_000f else 0f

        sheet.tvDetailTitle.text      = book.name
        sheet.tvDetailPages.text      = (progress?.currentPage ?: 0).toString()
        sheet.tvDetailHours.text      = "%.1f".format(hours)
        sheet.tvDetailProgress.text   = "${progress?.percent ?: 0}%"
        sheet.tvDetailTotalPages.text = L.t("📄 Total pages: ${progress?.totalPages ?: "—"}", "📄 عدد الصفحات: ${progress?.totalPages ?: "—"}")
        sheet.tvDetailFileSize.text   = L.t("💾 File size: ${if (book.fileSize > 0) "%.1f MB".format(book.fileSize / 1_048_576f) else "Not downloaded"}", "💾 حجم الملف: ${if (book.fileSize > 0) "%.1f MB".format(book.fileSize / 1_048_576f) else "غير منزَّل"}")
        sheet.tvDetailLastRead.text   = L.t("🕐 Last read: ", "🕐 آخر قراءة: ") + (if (progress != null) sdf.format(Date(progress.lastReadTimestamp)) else L.t("Never", "أبدًا"))
        sheet.tvDetailSyncStatus.text = L.t("☁ Sync: ", "☁ المزامنة: ") + (if (progress?.isSynced == true) L.t("✓ Synced", "✓ تمت") else if (progress != null) L.t("⬆ Pending upload", "⬆ بانتظار الرفع") else "—")
        sheet.tvDetailTitle.setOnLongClickListener { dialog.dismiss(); showSetCategoryDialog(book); true }
        dialog.show()
    }

    // ── Lifecycle ────────────────────────────────────────────────────────────
    // Where the user last touched: the reader opens from that point (cover → page)
    private var lastTapX = 0f
    private var lastTapY = 0f
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) { lastTapX = ev.x; lastTapY = ev.y }
        return super.dispatchTouchEvent(ev)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_LAST, false)) {
            pendingOpenLast = true
            if (allBooks.isNotEmpty()) applyFilters()
        }
    }

    override fun onDestroy() {
        skeletonAnim?.cancel()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        isOpeningBook = false
        applyAutoNightMode()
        updateStreakBanner()
        updateQuranCard()
        updateAzkarCard()
        updateTodayCard(true)
        prayerHandler.removeCallbacks(prayerTick); prayerHandler.post(prayerTick)
        refreshUpdateBanner()
        if (hasLoadedOnce) {
            loadBooks()
            loadWeeklySummary()
        }
        hasLoadedOnce = true
        binding.goalRing.set(prefs.pagesToday, prefs.dailyPageGoal)
        com.pdfreader.app.widget.ReadingWidget.refresh(this)
        // Push-then-pull (debounced). Replaces the old immediate pull that could race the reader's upload.
        app.requestSync("home-resume")
    }

    /** Shows the "update available" banner from the saved check, and the one-time "updated to X" message. */
    private fun refreshUpdateBanner() {
        val updates = com.pdfreader.app.update.UpdateRepository(this)
        val offer = updates.pendingOffer()
        // A download that was waiting (Wi-Fi, internet) or stopped by closing the app continues; never on mobile data.
        if (offer != null) com.pdfreader.app.update.UpdateEngine.resumeIfNeeded(this)
        if (offer == null) {
            binding.cardUpdateBanner.visibility = View.GONE
        } else {
            binding.tvUpdateBanner.text = getString(
                if (offer.required) R.string.upd_banner_required else R.string.upd_banner, offer.versionName
            )
            binding.cardUpdateBanner.setOnClickListener {
                startActivity(android.content.Intent(this, com.pdfreader.app.update.UpdateActivity::class.java))
            }
            binding.cardUpdateBanner.visibility = View.VISIBLE
        }
        updates.consumeUpdatedVersionName()?.let { name ->
            com.google.android.material.snackbar.Snackbar
                .make(binding.root, getString(R.string.upd_updated_to, name), com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .show()
        }
    }

    // NOTE: no onDestroy → stopListening(). The Firebase listener belongs to the Application;
    // stopping it here silently killed real-time sync for the rest of the process.

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_home, menu)
        // Search is the magnifier in the toolbar: it opens a search field over the toolbar and filters the library as you type
        val item = menu.findItem(R.id.action_search)
        val sv = item.actionView as androidx.appcompat.widget.SearchView
        sv.queryHint = L.t("Search your library…", "ابحث في مكتبتك…")
        sv.maxWidth = Int.MAX_VALUE
        sv.setOnQueryTextListener(object : androidx.appcompat.widget.SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(q: String?) = false
            override fun onQueryTextChange(q: String?): Boolean {
                currentSearch = q?.trim() ?: ""
                applyFilters()
                return true
            }
        })
        item.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(i: MenuItem) = true
            override fun onMenuItemActionCollapse(i: MenuItem): Boolean { currentSearch = ""; applyFilters(); return true }
        })
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_refresh     -> { app.requestSync("menu-refresh"); loadBooks(); true }
        R.id.action_sort        -> { showSortDialog(); true }
        R.id.action_finished    -> { startActivity(Intent(this, FinishedShelfActivity::class.java)); true }
        R.id.action_shelves     -> { startActivity(Intent(this, com.pdfreader.app.ui.shelves.ShelvesActivity::class.java)); true }
        R.id.action_stats       -> { startActivity(Intent(this, StatsActivity::class.java)); true }
        R.id.action_appearance  -> { com.pdfreader.app.ui.base.AppearanceSheet.show(this); true }
        R.id.action_settings    -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
        else -> super.onOptionsItemSelected(item)
    }
}
