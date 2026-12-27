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
import com.pdfreader.app.ui.auth.SignInActivity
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
        setContentView(com.pdfreader.app.ui.base.MainBar.wrap(this, binding.root, com.pdfreader.app.ui.base.MainBar.Tab.HOME))
        calmHero()

        prefs        = PreferenceManager(this)
        driveRepo    = DriveRepository(this)
        progressRepo = ProgressRepository(this)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = ""
        setupHeader()
        setupTiles()
        // only on a fresh open: when the screen is rebuilt (rotation, another theme) the same intent must not open the book again
        if (savedInstanceState == null) {
            pendingOpenLast = intent.getBooleanExtra(EXTRA_OPEN_LAST, false)
            pendingOpenBookId = intent.getStringExtra(EXTRA_OPEN_BOOK_ID)
        }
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

    // ── Prayer card: next prayer with a live countdown ──────────────────────────
    private val prayerHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private val prayerTick = object : Runnable {
        override fun run() { updatePrayerCard(); prayerHandler.postDelayed(this, 1000L) }
    }

    override fun onPause() {
        prayerHandler.removeCallbacks(prayerTick)
        super.onPause()
    }

    /** The prayer card is one plain colour of the theme (a gradient only when gradients are chosen). */
    private fun calmHero() {
        if (com.pdfreader.app.ui.base.Gradients.on(this)) return
        binding.todayBody.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = resources.getDimension(R.dimen.radius_hero)
            setColor(androidx.core.graphics.ColorUtils.blendARGB(themeColor(R.attr.kHeroStart), themeColor(R.attr.kHeroEnd), 0.16f))
        }
    }

    /** The prayer card, every second: the next prayer, or (when the iqama countdown is on) the iqama, on Friday the khutbah, after an adhan. */
    private fun updatePrayerCard() {
        val ar = com.pdfreader.app.prayer.PrayerUi::ar
        val st = com.pdfreader.app.prayer.PrayerStore(this)
        val now = System.currentTimeMillis()
        val iq = com.pdfreader.app.prayer.PrayerCountdown.waiting(st, now)
        binding.pbToday.visibility = if (iq == null) View.GONE else View.VISIBLE
        if (iq != null) {
            binding.tvTodayLabel.text = if (iq.soon(now)) L.t("Get ready for the prayer", "استعد للصلاة") else L.t("${iq.word} in", "${iq.word} بعد")
            binding.tvTodayTitle.text = iq.name
            binding.tvTodayBig.text = com.pdfreader.app.prayer.PrayerCountdown.digits(iq.left(now))
            binding.tvTodaySub.text = if (iq.friday) L.t("Go early, listen to the khutbah, and make dua", "بكّر إلى المسجد وأنصت للخطبة وأكثر من الدعاء")
                else L.t("The adhan was called, pray the sunnah and make dua", "رُفع الأذان، فصلِّ السنة وأكثر من الدعاء")
            binding.pbToday.setProgressCompat((iq.passed(now) * 100).toInt(), true)
        } else {
            val s = st.setup()
            val date = java.time.LocalDate.now(s.zone)
            val today = com.pdfreader.app.prayer.PrayerCalc.day(date, s)
            val (p, at) = com.pdfreader.app.prayer.PrayerWidget.next(this, now)
            val shown = if (today.millis(com.pdfreader.app.prayer.Prayer.ISHA) <= now) com.pdfreader.app.prayer.PrayerCalc.day(date.plusDays(1), s) else today
            val iftar = p == com.pdfreader.app.prayer.Prayer.MAGHRIB && st.ramadanActive(date)
            binding.tvTodayLabel.text = L.t("Next", "القادمة")
            val friday = p == com.pdfreader.app.prayer.Prayer.DHUHR && st.isFriday(shown.date)
            binding.tvTodayTitle.text = if (iftar) L.t("Iftar", "الإفطار") else st.name(p, shown.date)
            binding.tvTodayBig.text = com.pdfreader.app.prayer.PrayerCountdown.digits(at - now)
            binding.tvTodaySub.text = ar(shown.clock(p)) + "  ·  " +
                (if (friday) st.khutbah()?.let { L.t("Khutbah ", "الخطبة ") + ar(com.pdfreader.app.prayer.PrayerCalc.clock(it)) + "  ·  " } ?: "" else "") + st.placeLabel
        }
        updateDayPath(st, iq?.prayer, now)
        updateDuhaCard(st, now)
        // the azkar of the adhan are offered in the first quarter of an hour after it
        val called = com.pdfreader.app.prayer.PrayerCountdown.iqamaNow(st, now)
        updateNowCard(if (called != null && now - called.adhanAt < 15 * 60_000L) "s_adhan" else {
            val h = java.time.LocalTime.now().hour
            when { h in 3..10 -> "morning"; h in 15..20 -> "evening"; h >= 21 || h < 3 -> "sleep"; else -> "" }
        }, false)
        val some = listOf(binding.cardRawatib, binding.cardDuha, binding.cardNow, binding.cardFriday, binding.cardFast).any { it.visibility == View.VISIBLE }
        binding.tvSecNow.visibility = if (some) View.VISIBLE else View.GONE
    }

    private var pathMinute = -1L

    /** Once a minute, or when the marked prayer changes: the five prayers on the path of the sun, and the Rawatib to pray now. */
    private fun updateDayPath(st: com.pdfreader.app.prayer.PrayerStore, waitingFor: com.pdfreader.app.prayer.Prayer?, now: Long) {
        val key = now / 60_000L * 10 + (waitingFor?.ordinal ?: 9)
        if (key == pathMinute) return
        pathMinute = key
        updateRawatibCard(now)
        updateFridayCard()           // it comes on Thursday evening, and may be marked from its notification meanwhile
        updateFastCard(st, now)
        val five = com.pdfreader.app.prayer.Prayer.values().filter { it.isPrayer }
        val s = st.setup()
        val date = java.time.LocalDate.now(s.zone)
        val today = com.pdfreader.app.prayer.PrayerCalc.day(date, s)
        // after Isha the card shows tomorrow, unless the iqama of Isha is still awaited
        val over = waitingFor == null && today.millis(com.pdfreader.app.prayer.Prayer.ISHA) <= now
        val day = if (over) com.pdfreader.app.prayer.PrayerCalc.day(date.plusDays(1), s) else today
        val times = LongArray(five.size) { day.millis(five[it]) }
        val marked = if (waitingFor != null) five.indexOf(waitingFor) else times.indexOfFirst { it > now }
        val night = now < today.millis(com.pdfreader.app.prayer.Prayer.SUNRISE) || now >= today.millis(com.pdfreader.app.prayer.Prayer.MAGHRIB)
        binding.dayPath.set(five.map { st.name(it, day.date) }, five.map { com.pdfreader.app.prayer.PrayerUi.ar(day.clock(it)) }, times, marked, night, now)
    }

    /** A sunnah fast: until Maghrib of its day, and from Asr of the day before. */
    private fun updateFastCard(st: com.pdfreader.app.prayer.PrayerStore, now: Long) {
        val s = st.setup()
        val date = java.time.LocalDate.now(s.zone)
        val today = com.pdfreader.app.prayer.PrayerCalc.day(date, s)
        val maghrib = com.pdfreader.app.prayer.Prayer.MAGHRIB
        val fasting = if (now < today.millis(maghrib)) com.pdfreader.app.prayer.SunnahFast.of(date, st.hijriShift) else null
        val coming = if (fasting == null && now >= today.millis(com.pdfreader.app.prayer.Prayer.ASR)) com.pdfreader.app.prayer.SunnahFast.of(date.plusDays(1), st.hijriShift) else null
        val kind = if (st.fastCard) fasting ?: coming else null
        binding.cardFast.visibility = if (kind == null) View.GONE else View.VISIBLE
        if (kind == null) return
        binding.tvFastTitle.text = com.pdfreader.app.prayer.SunnahFast.title(kind)
        binding.tvFastSub.text = if (fasting != null) L.t("Today · iftar ${today.clock(maghrib)}", "اليوم · الإفطار ${today.clock(maghrib)}")
            else com.pdfreader.app.prayer.PrayerCalc.day(date.plusDays(1), s).clock(com.pdfreader.app.prayer.Prayer.FAJR).let { L.t("Tomorrow · Fajr $it", "غدًا · الفجر $it") }
        binding.cardFast.setOnClickListener { startActivity(Intent(this, com.pdfreader.app.prayer.PrayerActivity::class.java)) }
    }

    private var rawatibShown: String? = null

    /** The Rawatib that fit this moment and are not ticked yet, with a button to tick them without leaving Home. */
    private fun updateRawatibCard(now: Long) {
        val sn = com.pdfreader.app.azkar.SunnahStore(this)
        val unit = sn.due(now)
        binding.cardRawatib.visibility = if (unit == null) View.GONE else View.VISIBLE
        if (unit?.id == rawatibShown) return
        rawatibShown = unit?.id
        if (unit == null) return
        val today = java.time.LocalDate.now()
        binding.tvRawatibTitle.text = unit.label
        binding.tvRawatibSub.text = L.t("${sn.rakaat(today)} of ${sn.goal(today)} rak'ahs today", "${sn.rakaat(today)} من ${sn.goal(today)} ${if (sn.goal(today) <= 10) "ركعات" else "ركعة"} اليوم")
        binding.btnRawatib.setOnClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            sn.setTicked(today, unit.id, true)
            // its reminder, if it is still in the notification shade, has done its work
            androidx.core.app.NotificationManagerCompat.from(this).cancel(7390 + com.pdfreader.app.azkar.SunnahStore.RAWATIB.indexOfFirst { u -> u.id == unit.id })
            com.pdfreader.app.widget.SunnahWidget.refresh(this)
            rawatibShown = null
            updateRawatibCard(System.currentTimeMillis())
            updateSunnahCard()
        }
    }

    /** From Thursday evening to the end of Friday: Surat Al-Kahf and its "I read it" button. A tap on the card opens the surah. */
    private fun updateFridayCard() {
        val kahf = com.pdfreader.app.quran.KahfProgress
        val show = kahf.counting()
        binding.cardFriday.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        val done = kahf.done(this)
        val row = kahf.streakText(this)
        binding.tvFridayTitle.text = L.t("Surat Al-Kahf", "سورة الكهف")
        binding.tvFridaySub.text = if (done) L.t("Read ✓", "تمت القراءة ✓") + (if (row.isEmpty()) "" else " · $row") +
                L.t("\nSend salawat on the Prophet ﷺ", "\nأكثر من الصلاة على النبي ﷺ")
            else if (row.isEmpty()) L.t("Sunnah of Friday", "من سنن الجمعة") else L.t("$row, keep it going", "$row، واصل")
        chip(binding.ivFriday, if (done) 1f else 0f)
        binding.cardFriday.setOnClickListener { com.pdfreader.app.quran.QuranReaderActivity.open(this, kahf.FIRST) }
        binding.btnFriday.apply {
            text = if (done) L.t("Undo", "تراجع") else L.t("I read it", "قرأتها")
            backgroundTintList = android.content.res.ColorStateList.valueOf(themeColor(if (done) R.attr.kSurfaceVariant else R.attr.kAccent))
            setTextColor(themeColor(if (done) R.attr.kTextPrimary else R.attr.kTextOnAccent))
            setOnClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                kahf.mark(this@HomeActivity, !done)
                updateFridayCard()
            }
        }
    }

    /** One ayah a day in the Quran font (the same as the widget's); a tap opens its tafsir. */
    private fun updateAyahCard() {
        val ctx = this
        lifecycleScope.launch {
            val (g, ayah, ref) = withContext(Dispatchers.IO) {
                val g = com.pdfreader.app.widget.AyahWidget.todayG(ctx)
                val idx = com.pdfreader.app.quran.QuranData.index(ctx)
                Triple(g, com.pdfreader.app.quran.QuranFonts.fix(ctx, com.pdfreader.app.quran.QuranData.ayah(ctx, g)) + " " + com.pdfreader.app.quran.QuranFonts.endMark(ctx, idx.ayahOf(g)),
                    L.t("Surah ${idx.surahOf(g).name}", "سورة ${idx.surahOf(g).name}"))
            }
            binding.tvAyah.typeface = com.pdfreader.app.quran.QuranFonts.load(ctx)
            binding.tvAyah.text = com.pdfreader.app.quran.QuranFonts.marks(ctx, ayah)
            binding.tvAyahRef.text = ref
            binding.cardAyah.setOnClickListener {
                startActivity(Intent(ctx, com.pdfreader.app.tafsir.TafsirActivity::class.java).putExtra(com.pdfreader.app.tafsir.TafsirActivity.EXTRA_G, g))
            }
        }
    }

    /** The ring round an icon: how much of today's part is done. */
    private fun chip(v: android.widget.ImageView, part: Float) =
        RingChip.set(v, part, themeColor(R.attr.kSurfaceVariant), themeColor(R.attr.kProgressTrack), themeColor(R.attr.kAccent))

    /** Between sunrise and the end of Duha: the time left to its start or end. */
    private fun updateDuhaCard(st: com.pdfreader.app.prayer.PrayerStore, now: Long) {
        val d = com.pdfreader.app.prayer.Duha.inWidgets(st, now)
        binding.cardDuha.visibility = if (d == null) View.GONE else View.VISIBLE
        if (d == null) return
        binding.tvDuhaTitle.text = if (d.running) L.t("Duha time now", "وقت الضحى الآن") else L.t("Duha starts soon", "يقترب وقت الضحى")
        binding.tvDuhaSub.text = com.pdfreader.app.prayer.PrayerUi.ar("${d.window.startClock} – ${d.window.endClock}")
        binding.tvDuhaLeft.text = com.pdfreader.app.prayer.PrayerCountdown.digits(d.target - now)
    }

    /** Sunnah tile: how many of today's Rawatib rak'ahs were prayed (twelve, eight on Friday). */
    private fun updateSunnahCard() {
        val sn = com.pdfreader.app.azkar.SunnahStore(this)
        val today = java.time.LocalDate.now()
        val n = sn.rakaat(today); val goal = sn.goal(today)
        binding.tvSunnahSub.text = L.t("Rawatib: $n of $goal", "الرواتب: $n من $goal")
        chip(binding.ivSunnah, n.toFloat() / goal)
    }

    /** Azkar card: today's progress over the three daily azkar and a button for the ones that fit the time of day. */
    private fun updateAzkarCard() {
        val ctx = this
        val (done, total) = com.pdfreader.app.azkar.AzkarStore.overall(ctx)
        val ar = com.pdfreader.app.quran.QuranIndex::toArabicDigits
        binding.tvAzkarTitle.text = L.t("Azkar", "الأذكار")
        binding.tvAzkarCount.text = L.t("$done of $total today", "${ar(done)} من ${ar(total)} اليوم")
        chip(binding.ivAzkar, if (total == 0) 0f else done.toFloat() / total)
        binding.tileAzkar.setOnClickListener { com.pdfreader.app.azkar.AzkarActivity.open(ctx) }
    }

    // ── The azkar that fit this time of day (the azkar of the adhan while the iqama is awaited) ──
    private var nowMode: String? = null

    /** [mode]: the azkar section to offer, "" for none. */
    private fun updateNowCard(mode: String, force: Boolean) {
        if (mode == nowMode && !force) return
        nowMode = mode
        val ctx = this
        binding.cardNow.visibility = if (mode.isEmpty()) View.GONE else View.VISIBLE
        if (mode.isEmpty()) return
        val adhan = mode == "s_adhan"
        val (done, total) = com.pdfreader.app.azkar.AzkarStore.overall(ctx)
        val ar = com.pdfreader.app.quran.QuranIndex::toArabicDigits
        binding.ivNow.setImageResource(when (mode) { "s_adhan" -> R.drawable.ic_q_mosque; "sleep" -> R.drawable.ic_q_moon; else -> R.drawable.ic_q_sun })
        binding.tvNowTitle.text = if (adhan) L.t("Azkar of the adhan", "أذكار الأذان") else com.pdfreader.app.azkar.AzkarSections.get(mode)?.title ?: L.t("Azkar", "الأذكار")
        binding.tvNowSub.text = if (adhan) L.t("What to say after the adhan", "ما يقال بعد الأذان") else L.t("$done of $total azkar done today", "${ar(done)} من ${ar(total)} من أذكار اليوم")
        binding.cardNow.setOnClickListener { com.pdfreader.app.azkar.AzkarReaderActivity.open(ctx, mode) }
    }

    private fun setupTiles() {
        val ctx = this
        binding.tvSecNow.text = L.t("Now", "الآن")
        binding.tvSecDay.text = L.t("Your day", "يومك")
        binding.tvSecContinue.text = L.t("Continue", "أكمل")
        binding.tvAyahLabel.text = L.t("Ayah of the day", "آية اليوم")
        binding.btnRawatib.text = L.t("Prayed", "صلّيتها")
        binding.cardRawatib.setOnClickListener { com.pdfreader.app.azkar.SunnahActivity.open(ctx) }
        binding.tvQuranTitle.text = L.t("Continue the Quran", "أكمل القرآن")
        binding.cardQuran.setOnClickListener { com.pdfreader.app.quran.QuranReaderActivity.openMark(ctx) }
        binding.cardToday.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.prayer.PrayerActivity::class.java)) }
        binding.cardDuha.setOnClickListener { startActivity(Intent(ctx, com.pdfreader.app.prayer.PrayerActivity::class.java)) }
        binding.tvSunnahTitle.text = L.t("Daily Sunnah", "السنن اليومية")
        binding.tileSunnah.setOnClickListener { com.pdfreader.app.azkar.SunnahActivity.open(ctx) }
        binding.tvDuaaTitle.text = L.t("Duaa", "الدعاء")
        binding.tvDuaaSub.text = L.t("Sunnah, Quran, ruqya", "السنة والقرآن والرقية")
        binding.tileDuaa.setOnClickListener { com.pdfreader.app.azkar.DuaaActivity.open(ctx) }
    }

    private fun updateQuranCard() {
        val ctx = this
        lifecycleScope.launch {
            val (line, part) = withContext(Dispatchers.IO) {
                val idx = com.pdfreader.app.quran.QuranData.index(ctx)
                val st = com.pdfreader.app.quran.QuranStore.get(ctx).state
                val ar = com.pdfreader.app.quran.QuranIndex::toArabicDigits
                val k = st.khatma
                val wird = if (k == null || k.finished || k.days <= 0) "" else {
                    val left = k.remainingToday(com.pdfreader.app.quran.QuranStore.today(), st.readToday(com.pdfreader.app.quran.QuranStore.today()))
                    " · " + if (left == 0) L.t("✅ Today's wird done", "✅ ورد اليوم") else L.t("Wird: $left ayat left", "الورد: ${L.ayatAr(left)}")
                }
                // the card opens the khatma mark, so it names that place
                val at = st.progressG().takeIf { it >= 0 } ?: st.lastG
                // the ring: today's wird, or the whole khatma when it has no set duration
                val day = com.pdfreader.app.quran.QuranStore.today()
                val part = when {
                    k == null || k.finished -> 0f
                    k.days <= 0 -> k.percent() / 100f
                    else -> { val w = k.wirdToday(day, st.readToday(day)); if (w <= 0) 1f else 1f - k.remainingToday(day, st.readToday(day)).toFloat() / w }
                }
                L.t("${idx.label(at)} · p. ${idx.pageOf(at)}$wird", "${idx.label(at)} · ص ${ar(idx.pageOf(at))}$wird") to part
            }
            binding.tvQuranLine.text = line
            chip(binding.ivQuran, part)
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
        binding.tvGreeting.text = if (prefs.isGuest) part else L.t("$part, ${prefs.currentUser}", "$part، ${prefs.currentUser}")
        val today = java.time.LocalDate.now()
        val weekday = today.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, if (L.isAr()) Locale("ar") else Locale.ENGLISH)
        binding.tvDate.text = "$weekday · " + com.pdfreader.app.prayer.PrayerUi.ar(com.pdfreader.app.prayer.PrayerHijri.hijriText(today, com.pdfreader.app.prayer.PrayerStore(this).hijriShift))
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
            // a widget asked for a book that is not on this phone: say so once, and do not open it by surprise later
            if (pendingOpenBookId != null) {
                pendingOpenBookId = null; pendingOpenLast = false
                Toast.makeText(this@HomeActivity, L.t("Download the book first", "نزّل الكتاب أولًا"), Toast.LENGTH_SHORT).show()
            }
            pendingOpenLast = false
        }
    }

    private fun showBooksOnHome() {
        updateContinueReading()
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
        setupHeader()                    // the day or the greeting may have changed meanwhile
        updateNowCard(nowMode ?: "", true)
        updateFridayCard()
        updateAyahCard()
        pathMinute = -1L; rawatibShown = null      // times, language or ticks may have changed on another page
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
