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

    private var allBooks: List<Pair<Book, ReadingProgress?>> = emptyList()

    private var isOpeningBook = false   // prevents double-launch on rapid taps

    private var finishedCount = 0

    private var hasLoadedOnce = false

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
        setupGoalRing()
        setupTiles()
        pendingOpenLast = intent.getBooleanExtra(EXTRA_OPEN_LAST, false)
        setupSwipeRefresh()
        setupContinueReading()
        updateStreakBanner()
        applyAutoNightMode()
        loadBooks()
        loadWeeklySummary()
        observeProgressUpdates()
        observeSyncState()
        SyncPullWorker.schedule(this)   // 15-min safety net; real-time sync is app-level
    }

    // ── Live Room updates (from sync on this or the other device) ─────────────
    private fun observeProgressUpdates() {
        lifecycleScope.launch {
            progressRepo.getAllProgressFlow(prefs.currentUser).collectLatest { progressList ->
                finishedCount = progressList.count { it.isFinished }
                updateHeaderSubtitle()
                if (allBooks.isEmpty()) return@collectLatest
                val progressMap = progressList.associateBy { it.bookId }
                val updated = allBooks.map { (book, _) -> Pair(book, progressMap[book.id]) }
                if (updated != allBooks) { allBooks = updated; showBooksOnHome() }
            }
        }
    }

    // ── Sync status + offline banner (reactive, no leaked callbacks) ─────────
    private fun observeSyncState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(NetworkMonitor.online, progressRepo.pendingCountFlow(prefs.currentUser)) { online, pending -> online to pending }
                    .collectLatest { (online, pending) ->
                        animateVisibility(binding.tvOfflineBanner, !online)
                        binding.tvSyncStatus.text = when {
                            pending > 0 && !online -> L.t("⏸ $pending change(s) waiting for internet", "⏸ $pending تغيير بانتظار الإنترنت")
                            pending > 0            -> L.t("⬆ Syncing $pending change(s)…", "⬆ جارٍ مزامنة $pending تغيير…")
                            else                   -> L.t("✓ All changes synced", "✓ تمت مزامنة كل التغييرات")
                        }
                        binding.tvSyncStatus.setTextColor(
                            if (pending > 0) themeColor(R.attr.kAccentDark) else getColor(android.R.color.holo_green_dark)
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
        binding.tileLibrary.setOnClickListener { startActivity(Intent(ctx, LibraryActivity::class.java)) }
        binding.chipStats.text = L.t("📊 Reading stats", "📊 إحصاءات القراءة")
        binding.chipShelves.text = L.t("🗂 Shelves", "🗂 أرففي")
        binding.chipFinished.text = L.t("🏆 Finished", "🏆 المنتهية")
        binding.chipStats.setOnClickListener { startActivity(Intent(ctx, StatsActivity::class.java)) }
        binding.chipShelves.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.ui.shelves.ShelvesActivity::class.java)) }
        binding.chipFinished.setOnClickListener { startActivity(Intent(ctx, FinishedShelfActivity::class.java)) }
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

    private fun coverOf(book: Book): Any? = when {
        book.localThumbPath != null && File(book.localThumbPath).exists() -> File(book.localThumbPath)
        book.thumbnailUrl != null -> book.thumbnailUrl
        else -> null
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

    // ── Load ──────────────────────────────────────────────────────────────────
    private fun setupSwipeRefresh() {
        binding.swipeRefresh.setOnRefreshListener {
            app.requestSync("pull-to-refresh")
            loadBooks()
        }
        binding.swipeRefresh.setColorSchemeColors(themeColor(R.attr.kAccent))
    }

    // ── Lifecycle ────────────────────────────────────────────────────────────
    // Where the user last touched: the reader opens from that point (cover → page)
    private var lastTapX = 0f

    private var lastTapY = 0f

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) { lastTapX = ev.x; lastTapY = ev.y }
        return super.dispatchTouchEvent(ev)
    }

    /** Home only needs the books on this phone: the Continue card, the subtitle and the Library tile. The whole library is its own page. */
    private fun loadBooks() {
        val user = prefs.currentUser
        lifecycleScope.launch {
            val local = withContext(Dispatchers.IO) {
                driveRepo.getAllDownloadedBooks(user).map { it to progressRepo.getProgressLocal(it.id, user) }
            }
            allBooks = local
            binding.swipeRefresh.isRefreshing = false
            showBooksOnHome()
        }
    }

    private fun showBooksOnHome() {
        updateContinueReading()
        updateHeaderSubtitle()
        val n = allBooks.count { it.second?.isFinished != true }
        binding.tvTileLibrary.text = if (n == 0) L.t("Your books", "كتبك") else L.t("$n on this phone", "$n على هذا الهاتف")
        tryOpenLast()
    }

    /** Widget / reminder tap: open the last book straight away. */
    private fun tryOpenLast() {
        if (!pendingOpenLast) return
        allBooks.find { it.first.id == prefs.lastOpenedBookId && it.first.localPath != null }?.let {
            pendingOpenLast = false
            openBook(it.first, it.second)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_LAST, false)) {
            pendingOpenLast = true
            if (allBooks.isNotEmpty()) tryOpenLast()
        }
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
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_finished -> { startActivity(Intent(this, FinishedShelfActivity::class.java)); true }
        R.id.action_settings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
        else -> super.onOptionsItemSelected(item)
    }

}
