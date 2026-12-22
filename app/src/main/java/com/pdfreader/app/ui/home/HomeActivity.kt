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

    private var hasLoadedOnce = false

    companion object {
        /** Widget / reminder tap: open the last book straight away. */
        const val EXTRA_OPEN_LAST = "open_last"
        /** Shelf widget tap: open this exact book straight away. */
        const val EXTRA_OPEN_BOOK_ID = "open_book_id"
        private const val THIRTY_DAYS = 30L * 24 * 60 * 60 * 1000
    }

    private var pendingOpenLast = false
    private var pendingOpenBookId: String? = null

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
        setupTiles()
        pendingOpenLast = intent.getBooleanExtra(EXTRA_OPEN_LAST, false)
        pendingOpenBookId = intent.getStringExtra(EXTRA_OPEN_BOOK_ID)
        setupSwipeRefresh()
        setupContinueReading()
        applyAutoNightMode()
        loadBooks()
        observeProgressUpdates()
        observeSyncState()
        SyncPullWorker.schedule(this)   // 15-min safety net; real-time sync is app-level
    }

    // ── Live Room updates (from sync on this or the other device) ─────────────
    private fun observeProgressUpdates() {
        lifecycleScope.launch {
            progressRepo.getAllProgressFlow(prefs.currentUser).collectLatest { progressList ->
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
        // between an adhan and its iqama the tile and the Today card count down to the iqama instead
        val iq = com.pdfreader.app.prayer.PrayerCountdown.iqamaNow(st, now)
        iqama = iq
        if (iq != null) {
            binding.tvPrayerNext.text = L.t("Iqama of ${iq.prayer.label} in", "إقامة ${iq.prayer.label} بعد")
            binding.tvPrayerCountdown.text = com.pdfreader.app.prayer.PrayerCountdown.digits(iq.left(now))
        } else binding.tvPrayerCountdown.text = count
        prayerName = name; prayerClock = ar(shown.clock(p)); prayerLeft = left
        updateTodayCard(false)
    }

    /** Sunnah tile: how many of the twelve Rawatib rak'ahs were prayed today. */
    private fun updateSunnahCard() {
        val n = com.pdfreader.app.azkar.SunnahStore(this).rakaat(java.time.LocalDate.now())
        val ar = com.pdfreader.app.quran.QuranIndex::toArabicDigits
        binding.tvSunnahSub.text = L.t("Rawatib today: $n of 12 rak'ahs", "الرواتب اليوم: ${ar(n)} من ١٢ ركعة")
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

    private var prayerLeft = 0L

    /** The iqama being waited for, or null. */
    private var iqama: com.pdfreader.app.prayer.PrayerCountdown.Iqama? = null

    private var quranLineText = ""

    /** After an adhan: the iqama. Soon before a prayer: the countdown. Morning / evening / night: that azkar. Otherwise: go on with the Quran. */
    private fun updateTodayCard(force: Boolean) {
        val ctx = this
        val h = java.time.LocalTime.now().hour
        val iq = iqama
        val mode = when {
            iq != null -> "iqama"
            prayerLeft in 1..1800 -> "prayer"
            h in 3..10 -> "morning"
            h in 15..20 -> "evening"
            h >= 21 || h < 3 -> "sleep"
            else -> "quran"
        }
        binding.tvTodayBig.visibility = if (mode == "prayer" || mode == "iqama") View.VISIBLE else View.GONE
        if (iq != null) {
            val now = System.currentTimeMillis()
            binding.tvTodayTitle.text = L.t("Iqama of ${iq.prayer.label}", "إقامة ${iq.prayer.label}")
            binding.tvTodayBig.text = com.pdfreader.app.prayer.PrayerCountdown.digits(iq.left(now))
            binding.tvTodaySub.text = if (iq.soon(now)) L.t("Get ready for the prayer", "استعد للصلاة")
                else L.t("The adhan was called, pray the sunnah and make dua", "رُفع الأذان، فصلِّ السنة وأكثر من الدعاء")
            binding.pbToday.visibility = View.VISIBLE
            binding.pbToday.setProgressCompat((iq.passed(now) * 100).toInt(), true)
            if (mode == todayMode && !force) return
        } else if (mode == "prayer") {
            binding.tvTodayTitle.text = prayerName
            binding.tvTodayBig.text = com.pdfreader.app.prayer.PrayerCountdown.digits(prayerLeft * 1000L)
            if (mode == todayMode && !force) return
        } else if (mode == todayMode && !force) return
        val changed = mode != todayMode
        todayMode = mode
        val ar = com.pdfreader.app.quran.QuranIndex::toArabicDigits
        val hijri = com.pdfreader.app.prayer.PrayerHijri.hijriText(java.time.LocalDate.now(), com.pdfreader.app.prayer.PrayerStore(ctx).hijriShift)
        binding.tvTodayLabel.text = L.t("Today · $hijri", "اليوم · $hijri")
        when (mode) {
            "iqama" -> {
                binding.ivTodayIcon.setImageResource(R.drawable.ic_q_mosque)
                binding.tvTodayAction.text = L.t("Azkar of the adhan", "أذكار الأذان")
                binding.cardToday.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.prayer.PrayerActivity::class.java)) }
                binding.tvTodayAction.setOnClickListener { com.pdfreader.app.azkar.AzkarReaderActivity.open(ctx, "s_adhan") }
            }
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
        binding.tileQuran.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.quran.QuranHomeActivity::class.java)) }
        binding.tilePrayer.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.prayer.PrayerActivity::class.java)) }
        binding.tvSunnahTitle.text = L.t("Daily Sunnah", "السنن اليومية")
        binding.tileSunnah.setOnClickListener { com.pdfreader.app.azkar.SunnahActivity.open(ctx) }
        binding.tvDuaaTitle.text = L.t("Duaa", "الدعاء")
        binding.tvDuaaSub.text = L.t("From the Sunnah, the Quran and ruqya", "من السنة والقرآن والرقية الشرعية")
        binding.tileDuaa.setOnClickListener { com.pdfreader.app.azkar.DuaaActivity.open(ctx) }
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
                    val left = k.remainingToday(com.pdfreader.app.quran.QuranStore.today(), st.readToday(com.pdfreader.app.quran.QuranStore.today()))
                    " · " + if (left == 0) L.t("✅ Today's wird done", "✅ ورد اليوم") else L.t("Wird: $left ayat left", "الورد: ${ar(left)} آية")
                }
                L.t("${idx.label(st.lastG)} · p. ${idx.pageOf(st.lastG)}$wird", "${idx.label(st.lastG)} · ص ${ar(idx.pageOf(st.lastG))}$wird")
            }
            binding.tvQuranLine.text = line
            quranLineText = line
            if (todayMode == "quran") updateTodayCard(true)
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

    private fun setupHeader() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (hour) { in 5..11 -> L.t("Good morning", "صباح الخير"); in 12..16 -> L.t("Good afternoon", "طاب يومك"); else -> L.t("Good evening", "مساء الخير") }
        binding.tvGreeting.text = "$part، ${prefs.currentUser}"
        binding.tvGreeting.alpha = 1f; binding.tvGreeting.translationX = 0f; binding.tvGreeting.visibility = View.VISIBLE
        supportActionBar?.title = ""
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
        val n = allBooks.count { it.second?.isFinished != true }
        binding.tvTileLibrary.text = if (n == 0) L.t("Your books", "كتبك") else L.t("$n on this phone", "$n على هذا الهاتف")
        tryOpenLast()
    }

    /** Widget / reminder tap: open the last book straight away. */
    private fun tryOpenLast() {
        val wanted = pendingOpenBookId
        if (wanted != null) {
            allBooks.find { it.first.id == wanted }?.let {
                pendingOpenBookId = null; pendingOpenLast = false
                openBook(it.first, it.second)
            }
            return
        }
        if (!pendingOpenLast) return
        allBooks.find { it.first.id == prefs.lastOpenedBookId && it.first.localPath != null }?.let {
            pendingOpenLast = false
            openBook(it.first, it.second)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val id = intent.getStringExtra(EXTRA_OPEN_BOOK_ID)
        if (id != null) {
            pendingOpenBookId = id
            if (allBooks.isNotEmpty()) tryOpenLast()
        } else if (intent.getBooleanExtra(EXTRA_OPEN_LAST, false)) {
            pendingOpenLast = true
            if (allBooks.isNotEmpty()) tryOpenLast()
        }
    }

    override fun onResume() {
        super.onResume()
        isOpeningBook = false
        applyAutoNightMode()
        updateQuranCard()
        updateAzkarCard()
        updateSunnahCard()
        updateTodayCard(true)
        prayerHandler.removeCallbacks(prayerTick); prayerHandler.post(prayerTick)
        refreshUpdateBanner()
        if (hasLoadedOnce) {
            loadBooks()
            }
        hasLoadedOnce = true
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
        R.id.action_settings -> { startActivity(Intent(this, SettingsActivity::class.java)); true }
        else -> super.onOptionsItemSelected(item)
    }

}
