package com.pdfreader.app.tafsir

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tafsir and translation of one ayah at a time, with a switcher between the sources and next/previous ayah.
 * The Muyassar tafsir is inside the app. The rest come from the database downloaded once (see [TafsirDownloadService]) and then work offline.
 */
class TafsirActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var idx: QuranIndex
    private var g = 0
    private var key = "muyassar"
    private lateinit var title: TextView
    private lateinit var ayahTv: TextView
    private lateinit var tafTv: TextView
    private lateinit var chips: LinearLayout
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var scroll: SwipeScrollView
    private lateinit var voice: TafsirVoice
    /** This page moves along with what is being read ([TafsirListen]); false when it was opened on another ayah meanwhile. */
    private var follow = false
    /** The words to mark, when the page was opened from the search; only for that ayah and that book. */
    private var query = ""
    /** What is on screen now, for copy and share; empty while loading or when there is no text. */
    private var shown = ""
    private lateinit var downloadBox: LinearLayout
    private lateinit var dlText: TextView
    private lateinit var dlBar: ProgressBar
    private lateinit var dlButton: TextView
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        PrayerUi.themeWindow(this, th)
        g = (savedInstanceState?.getInt("g") ?: intent.getIntExtra(EXTRA_G, 0)).coerceIn(0, QuranIndex.TOTAL - 1)
        query = if (savedInstanceState == null) intent.getStringExtra(EXTRA_QUERY) ?: "" else ""
        key = savedInstanceState?.getString("key") ?: intent.getStringExtra(EXTRA_KEY) ?: getSharedPreferences("tafsir", MODE_PRIVATE).getString("source", "muyassar") ?: "muyassar"
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_LISTENING, false) && TafsirListen.active) { g = TafsirListen.g; key = TafsirListen.key }
        TafsirSources.enabled(this).let { en -> if (en.none { it.key == key }) key = en[0].key }   // a turned-off source is never shown
        build()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { idx = QuranData.index(this@TafsirActivity); QuranData.ayat(this@TafsirActivity) }
            show(false)
        }
    }

    /** Tapped on the listening notification while this page is open: go to what is being read. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_LISTENING, false)) goToReading()
    }

    override fun onStart() {
        super.onStart()
        TafsirListen.listener = listening
        if (follow) sync()                                   // the reading went on while the page was away
        follow = TafsirListen.active && here()
        voice.render(follow)
        if (follow) markSentence(TafsirListen.place)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("g", g); out.putString("key", key) }

    override fun onResume() {
        super.onResume()
        TafsirDownloadService.listener = { s -> ui.post { renderDownload(s) } }
        renderDownload(TafsirDownloadService.state)
    }

    override fun onPause() { TafsirDownloadService.listener = null; super.onPause() }

    /** The reading goes on with the screen locked or another app open, see [TafsirListenService]. */
    override fun onStop() { if (TafsirListen.listener === listening) TafsirListen.listener = null; super.onStop() }

    private fun build() {
        val ctx = this
        val root = PrayerUi.root(ctx, th)
        root.addView(PrayerUi.topBar(ctx, th, L.t("Tafsir", "التفسير"), { finish() },
            com.pdfreader.app.quran.iconRes(ctx, com.pdfreader.app.R.drawable.ic_q_search, L.t("Search the tafsir", "البحث في التفسير"), th.ink, 40) { TafsirSearchActivity.open(ctx, key) },
            com.pdfreader.app.quran.iconRes(ctx, com.pdfreader.app.R.drawable.ic_q_volume, L.t("Listen", "استماع"), th.ink, 40) { listen() },
            com.pdfreader.app.quran.iconRes(ctx, com.pdfreader.app.R.drawable.ic_q_font, L.t("Text size", "حجم الخط"), th.ink, 40) { sizeDialog() },
            com.pdfreader.app.quran.iconRes(ctx, com.pdfreader.app.R.drawable.ic_q_copy, L.t("Copy", "نسخ"), th.ink, 40) { copy() },
            com.pdfreader.app.quran.iconRes(ctx, com.pdfreader.app.R.drawable.ic_q_share, L.t("Share", "مشاركة"), th.ink, 40) { share() }))

        chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(ctx, 10), PrayerUi.dp(ctx, 2), PrayerUi.dp(ctx, 10), PrayerUi.dp(ctx, 6)) }
        chipScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false; layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(chips)
            visibility = if (TafsirSources.enabled(ctx).size > 1) View.VISIBLE else View.GONE   // Settings → "Tafsir and translation tabs"
        }
        root.addView(chipScroll)

        // download card (only while the other sources are missing)
        downloadBox = PrayerUi.card(ctx, th, 14, 18f)
        dlText = PrayerUi.text(ctx, "", 14f, th.ink)
        dlBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        dlButton = PrayerUi.pill(ctx, th, L.t("Download", "تنزيل"), true) { onDownloadTap() }
        downloadBox.addView(dlText)
        downloadBox.addView(dlBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PrayerUi.dp(ctx, 8)).apply { topMargin = PrayerUi.dp(ctx, 8) })
        downloadBox.addView(dlButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = PrayerUi.dp(ctx, 10) })
        root.addView(downloadBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(PrayerUi.dp(ctx, 14), 0, PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 8)) })

        // the ayah
        title = PrayerUi.text(ctx, "", 15f, th.accent, true).apply { setPadding(PrayerUi.dp(ctx, 18), PrayerUi.dp(ctx, 6), PrayerUi.dp(ctx, 18), 0); setOnClickListener { jumpDialog() } }
        ayahTv = com.pdfreader.app.quran.QuranUi.quranText(ctx, 22f).apply { setTextColor(th.ink) }
        com.pdfreader.app.quran.AyahCard.style(ayahTv, th)
        tafTv = PrayerUi.text(ctx, "", textSp(), th.ink).apply { setLineSpacing(0f, 1.4f); setTextIsSelectable(true); setPadding(PrayerUi.dp(ctx, 18), PrayerUi.dp(ctx, 8), PrayerUi.dp(ctx, 18), PrayerUi.dp(ctx, 8)) }
        val attr = View(ctx).apply { minimumHeight = PrayerUi.dp(ctx, 24) }
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(title); addView(ayahTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 8), PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 6)) }); addView(tafTv); addView(attr) }
        scroll = SwipeScrollView(ctx).apply {
            addView(body)
            // the tabs run from right to left, so a finger moving to the right brings in the next one
            canSlide = { dir -> beside(dir) != null }
            onSlide = { dir -> beside(dir)?.let { choose(it) } }
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        voice = TafsirVoice(this, th) { goToReading() }
        root.addView(voice.bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 6), PrayerUi.dp(ctx, 14), 0) })

        // previous / next
        val nav = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER; setPadding(PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 8), PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 12)) }
        nav.addView(PrayerUi.pill(ctx, th, L.t("› Previous ayah", "› الآية السابقة"), false) { if (g > 0) { g--; show() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = PrayerUi.dp(ctx, 8) })
        nav.addView(PrayerUi.pill(ctx, th, L.t("Next ayah ‹", "الآية التالية ‹"), true) { if (g < QuranIndex.TOTAL - 1) { g++; show() } }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(nav)
        setContentView(root)
        buildChips()
    }

    private fun buildChips() {
        chips.removeAllViews()
        val ready = TafsirDb.ready(this)
        for (src in TafsirSources.enabled(this)) {
            val sel = src.key == key
            val label = if (!src.builtIn && !ready) src.title + " ⇩" else src.title
            chips.addView(PrayerUi.pill(this, th, label, sel) { choose(src) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = PrayerUi.dp(this@TafsirActivity, 6) })
        }
        // the chosen source is always in view
        val at = TafsirSources.enabled(this).indexOfFirst { it.key == key }
        chipScroll.post { chips.getChildAt(at)?.let { c -> chipScroll.smoothScrollTo(c.left + c.width / 2 - chipScroll.width / 2, 0) } }
    }

    /** The tab next to the open one: +1 the following, -1 the one before. */
    private fun beside(dir: Int): TafsirSource? {
        val en = TafsirSources.enabled(this)
        return en.getOrNull(en.indexOfFirst { it.key == key } + dir)
    }

    private fun choose(src: TafsirSource) {
        if (src.key == key) return
        key = src.key
        query = ""
        getSharedPreferences("tafsir", MODE_PRIVATE).edit().putString("source", key).apply()
        buildChips(); show()
    }

    /** [byHand]: the person moved to another ayah or book, so the reading moves there too. */
    private fun show(byHand: Boolean = true) {
        if (!::idx.isInitialized) return
        val src = TafsirSources.byKey(key)
        title.text = idx.label(g) + "  ·  " + src.title + "  ▾"
        shown = ""
        scroll.scrollTo(0, 0)
        ayahTv.text = com.pdfreader.app.quran.QuranFonts.marks(this, com.pdfreader.app.quran.QuranFonts.fix(this, QuranData.ayah(this, g)) + "\u00A0" + com.pdfreader.app.quran.QuranFonts.endMark(this, idx.ayahOf(g)))
        val needsDb = !src.builtIn && !TafsirDb.ready(this)
        if (needsDb) { if (byHand && follow) TafsirListen.stop(); tafTv.text = L.t("This source works offline after a one-time download (about 214 MB). Tap “Download” at the top.", "هذا المصدر يعمل بلا إنترنت بعد تنزيله مرة واحدة (نحو ٢١٤ ميجابايت). اضغط «تنزيل» في الأعلى."); return }
        tafTv.text = "…"
        if (byHand && follow && TafsirListen.active) TafsirListen.start(this, g, key)
        val mine = g; val mineKey = key
        lifecycleScope.launch {
            val t = withContext(Dispatchers.IO) { TafsirDb.text(this@TafsirActivity, src, mine) }
            if (mine != g || mineKey != key) return@launch
            tafTv.textDirection = if (src.rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            tafTv.gravity = Gravity.START
            shown = TafsirText.marks(t).first
            tafTv.text = if (t.isNotBlank()) styled(t) else ""
            if (t.isBlank()) tafTv.text = run { if (src.key == "nozool") L.t("No narrated reason of revelation for this ayah in this source.", "لا يوجد سبب نزول مروي لهذه الآية في هذا المصدر.") else L.t("No text for this ayah in this source.", "لا يوجد نص لهذه الآية في هذا المصدر.") }
            if (query.isNotEmpty()) { markQuery(query); query = "" }
            if (follow && here()) markSentence(TafsirListen.place)
        }
    }

    // ── listening
    private fun here() = TafsirListen.g == g && TafsirListen.key == key

    private val listening = object : TafsirListen.Listener {
        override fun onChange() {
            if (follow && TafsirListen.active) sync()
            if (!TafsirListen.active) follow = false
            voice.render(follow)
        }
        override fun onSentence(place: IntRange?) { if (follow && here() || place == null) markSentence(place) }
        override fun onProblem(needsInstall: Boolean) = voice.problem(needsInstall)
    }

    /** Shows the ayah and the book that are being read, if the page is not there already. */
    private fun sync() {
        if (here() || TafsirListen.key.isEmpty()) return
        val other = key != TafsirListen.key
        g = TafsirListen.g; key = TafsirListen.key
        if (other) buildChips()
        show(false)
    }

    private fun goToReading() {
        if (!TafsirListen.active) return
        follow = true; query = ""
        sync()
        voice.render(true)
    }

    private fun listen() {
        if (TafsirListen.active && follow) { TafsirListen.stop(); return }
        if (shown.isBlank()) { Toast.makeText(this, L.t("Nothing to read here", "لا يوجد نص للقراءة هنا"), Toast.LENGTH_SHORT).show(); return }
        follow = true
        TafsirListen.start(this, g, key)
    }

    private val sentenceSpan by lazy { android.text.style.BackgroundColorSpan((th.accent and 0x00FFFFFF) or 0x40000000) }

    /** Colours the sentence being read and keeps it in view. */
    private fun markSentence(place: IntRange?) {
        val sp = tafTv.text as? android.text.Spannable ?: return
        sp.removeSpan(sentenceSpan)
        if (place == null || place.last >= sp.length) return
        sp.setSpan(sentenceSpan, place.first, place.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        showPlace(place.first)
    }

    private fun showPlace(at: Int) {
        val l = tafTv.layout ?: return
        val y = tafTv.top + tafTv.totalPaddingTop + l.getLineTop(l.getLineForOffset(at))
        if (y < scroll.scrollY + PrayerUi.dp(this, 20) || y > scroll.scrollY + scroll.height * 0.65f) scroll.smoothScrollTo(0, (y - scroll.height / 4).coerceAtLeast(0))
    }

    /** The words that were searched for, marked, and the first of them in view. */
    private fun markQuery(words: String) {
        val sp = tafTv.text as? android.text.Spannable ?: return
        val q = TafsirFold.query(words); if (q.isEmpty()) return
        val f = TafsirFold.map(shown); var i = f.text.indexOf(q); var first = -1; var n = 0
        while (i >= 0 && n < 200) {
            val a = f.at[i]; val b = TafsirSearchActivity.end(shown, f.at[i + q.length - 1] + 1)
            sp.setSpan(android.text.style.BackgroundColorSpan((th.accent and 0x00FFFFFF) or 0x55000000), a, b, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (first < 0) first = a
            n++; i = f.text.indexOf(q, i + q.length)
        }
        if (first >= 0) tafTv.post { showPlace(first) }
    }

    private fun jumpDialog() {
        val names = idx.surahs.map { "${QuranIndex.toArabicDigits(it.number)}. ${it.name}" }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Choose a surah", "اختر السورة")).setItems(names) { _, i ->
            val s = idx.surahs[i]
            val ayat = (1..s.ayahCount).map { L.t("Ayah $it", "الآية ${QuranIndex.toArabicDigits(it)}") }.toTypedArray()
            com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(s.name).setItems(ayat) { _, a -> g = s.start + a; show() }.show()
        }.show()
    }

    /** The verses quoted in the commentary in the accent colour, the words al-Mukhtasar stresses in bold. */
    private fun styled(t: String): CharSequence {
        val (text, marks) = TafsirText.marks(t)
        val sb = android.text.SpannableString(text)
        for (m in marks) sb.setSpan(if (m.ayah) android.text.style.ForegroundColorSpan(th.accent) else android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
            m.start, m.end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    // ── text size, copy, share
    private fun textSp() = getSharedPreferences("tafsir", MODE_PRIVATE).getFloat("sp", 16.5f)

    private fun sizeDialog() {
        val sizes = floatArrayOf(14.5f, 16.5f, 19f, 22f, 26f)
        val names = arrayOf(L.t("Small", "صغير"), L.t("Normal", "عادي"), L.t("Large", "كبير"), L.t("Larger", "أكبر"), L.t("Largest", "الأكبر"))
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Text size", "حجم الخط")).setSingleChoiceItems(names, sizes.indexOfFirst { it == textSp() }.coerceAtLeast(0)) { d, i ->
            getSharedPreferences("tafsir", MODE_PRIVATE).edit().putFloat("sp", sizes[i]).apply()
            tafTv.textSize = sizes[i]
            d.dismiss()
        }.show()
    }

    /** The ayah, the commentary, and where they are from; null when there is nothing to send. */
    private fun passage(): String? {
        if (!::idx.isInitialized || shown.isBlank()) return null
        return "﴿" + QuranData.ayah(this, g) + "﴾ [" + idx.label(g) + "]\n\n" + shown + "\n\n— " + TafsirSources.byKey(key).title
    }

    private fun copy() {
        val p = passage() ?: return
        try {
            (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("tafsir", p))
            Toast.makeText(this, L.t("Copied", "تم النسخ"), Toast.LENGTH_SHORT).show()
        } catch (_: RuntimeException) { tooLong() }
    }

    private fun share() {
        val p = passage() ?: return
        try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, p), L.t("Share", "مشاركة"))) }
        catch (_: RuntimeException) { tooLong() }
    }

    /** Android refuses to pass on a very long text (some passages of al-Tabari). */
    private fun tooLong() = Toast.makeText(this, L.t("This text is too long. Press and hold to select a part of it", "النص طويل جدًا، اضغط مطولًا لتحديد جزء منه"), Toast.LENGTH_LONG).show()

    // ── download
    private fun renderDownload(s: TafsirDownloadService.State) {
        if (TafsirDb.ready(this) || s.phase == TafsirDownloadService.Phase.DONE) {
            if (downloadBox.visibility != View.GONE) { downloadBox.visibility = View.GONE; buildChips(); show(false) }
            return
        }
        downloadBox.visibility = View.VISIBLE
        val mb = { b: Long -> (b / (1024 * 1024)).toInt().let { if (L.isAr()) QuranIndex.toArabicDigits(it) else it.toString() } }
        when (s.phase) {
            TafsirDownloadService.Phase.DOWNLOADING -> { dlText.text = L.t("Downloading… ${mb(s.done)} of ${mb(s.total)} MB", "جارٍ التنزيل… ${mb(s.done)} من ${mb(s.total)} ميجابايت"); dlBar.progress = s.percent; dlButton.text = L.t("Pause", "إيقاف مؤقت") }
            TafsirDownloadService.Phase.VERIFYING -> { dlText.text = L.t("Verifying the file…", "جارٍ التحقق من الملف…"); dlBar.progress = 100; dlButton.text = "…" }
            TafsirDownloadService.Phase.PAUSED -> { dlText.text = L.t("Paused at ${mb(s.done)} MB", "متوقف مؤقتًا عند ${mb(s.done)} ميجابايت"); dlBar.progress = s.percent; dlButton.text = L.t("Resume", "متابعة") }
            TafsirDownloadService.Phase.FAILED -> { dlText.text = s.message ?: L.t("Download failed", "تعذّر التنزيل"); dlBar.progress = s.percent; dlButton.text = L.t("Resume", "متابعة") }
            else -> {
                val have = TafsirDb.part(this).length()
                dlText.text = L.t("To read Ibn Kathir, al-Tabari, al-Baghawi, al-Sa'di, al-Mukhtasar (Arabic, English, Bengali) and the reasons of revelation offline, download them once (about 214 MB, Wi-Fi recommended).", "لقراءة ابن كثير والطبري والبغوي والسعدي والمختصر بالعربية والإنجليزية والبنغالية وأسباب النزول بلا إنترنت، نزّلها مرة واحدة (نحو ٢١٤ ميجابايت، يُفضّل واي فاي).") + if (have > 0) L.t("\n${mb(have)} MB already downloaded.", "\nتم تنزيل ${mb(have)} ميجابايت سابقًا.") else ""
                dlBar.progress = if (have > 0) ((have * 100) / TafsirSources.DB_BYTES_APPROX).toInt().coerceIn(0, 100) else 0
                dlButton.text = if (have > 0) L.t("Resume", "متابعة") else L.t("Download", "تنزيل")
            }
        }
    }

    private fun onDownloadTap() {
        when (TafsirDownloadService.state.phase) {
            TafsirDownloadService.Phase.DOWNLOADING -> TafsirDownloadService.pause()
            TafsirDownloadService.Phase.VERIFYING -> {}
            else -> {
                if (isMetered()) {
                    com.pdfreader.app.ui.base.SheetDialog.Builder(this).setMessage(L.t("The file is about 214 MB and you are on mobile data. Continue?", "الملف نحو ٢١٤ ميجابايت وأنت على شبكة بيانات الهاتف. هل تريد المتابعة؟"))
                        .setPositiveButton(L.t("Resume", "متابعة")) { _, _ -> TafsirDownloadService.start(this) }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
                } else TafsirDownloadService.start(this)
            }
        }
    }

    private fun isMetered(): Boolean =
        (getSystemService(CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered

    companion object {
        const val EXTRA_G = "g"
        private const val EXTRA_KEY = "key"
        private const val EXTRA_QUERY = "query"
        private const val EXTRA_LISTENING = "listening"

        /** From the listening notification: the page of what is being read. */
        fun listening(ctx: Context): Intent = Intent(ctx, TafsirActivity::class.java).putExtra(EXTRA_LISTENING, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun open(ctx: Context, g: Int = 0) { ctx.startActivity(Intent(ctx, TafsirActivity::class.java).putExtra(EXTRA_G, g)) }

        /** Opens the book [key] at ayah [g] with the words of [query] marked (from the search). */
        fun open(ctx: Context, g: Int, key: String, query: String) {
            ctx.startActivity(Intent(ctx, TafsirActivity::class.java).putExtra(EXTRA_G, g).putExtra(EXTRA_KEY, key).putExtra(EXTRA_QUERY, query))
        }
    }
}
