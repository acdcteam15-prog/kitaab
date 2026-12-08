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
import android.widget.ScrollView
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
        key = savedInstanceState?.getString("key") ?: getSharedPreferences("tafsir", MODE_PRIVATE).getString("source", "muyassar") ?: "muyassar"
        TafsirSources.enabled(this).let { en -> if (en.none { it.key == key }) key = en[0].key }   // a turned-off source is never shown
        build()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { idx = QuranData.index(this@TafsirActivity); QuranData.ayat(this@TafsirActivity) }
            show()
        }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("g", g); out.putString("key", key) }

    override fun onResume() {
        super.onResume()
        TafsirDownloadService.listener = { s -> ui.post { renderDownload(s) } }
        renderDownload(TafsirDownloadService.state)
    }

    override fun onPause() { TafsirDownloadService.listener = null; super.onPause() }

    private fun build() {
        val ctx = this
        val root = PrayerUi.root(ctx, th)
        root.addView(PrayerUi.topBar(ctx, th, L.t("Tafsir", "التفسير"), { finish() }))

        chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(ctx, 10), PrayerUi.dp(ctx, 2), PrayerUi.dp(ctx, 10), PrayerUi.dp(ctx, 6)) }
        root.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false; layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(chips)
            visibility = if (TafsirSources.enabled(ctx).size > 1) View.VISIBLE else View.GONE   // Settings → "Tafsir and translation tabs"
        })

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
        ayahTv = com.pdfreader.app.quran.QuranUi.quranText(ctx, 22f).apply { setTextColor(th.ink); setPadding(PrayerUi.dp(ctx, 18), PrayerUi.dp(ctx, 8), PrayerUi.dp(ctx, 18), PrayerUi.dp(ctx, 8)) }
        tafTv = PrayerUi.text(ctx, "", 16.5f, th.ink).apply { setLineSpacing(0f, 1.4f); setTextIsSelectable(true); setPadding(PrayerUi.dp(ctx, 18), PrayerUi.dp(ctx, 8), PrayerUi.dp(ctx, 18), PrayerUi.dp(ctx, 8)) }
        val attr = View(ctx).apply { minimumHeight = PrayerUi.dp(ctx, 24) }
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(title); addView(ayahTv); addView(tafTv); addView(attr) }
        root.addView(ScrollView(ctx).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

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
    }

    private fun choose(src: TafsirSource) {
        key = src.key
        getSharedPreferences("tafsir", MODE_PRIVATE).edit().putString("source", key).apply()
        buildChips(); show()
    }

    private fun show() {
        if (!::idx.isInitialized) return
        val src = TafsirSources.byKey(key)
        title.text = idx.label(g) + "  ·  " + src.title
        ayahTv.text = com.pdfreader.app.quran.QuranFonts.fix(this, QuranData.ayah(this, g)) + " " + com.pdfreader.app.quran.QuranFonts.endMark(this, idx.ayahOf(g))
        val needsDb = !src.builtIn && !TafsirDb.ready(this)
        if (needsDb) { tafTv.text = L.t("This source works offline after a one-time download (about 214 MB). Tap “Download” at the top.", "هذا المصدر يعمل بلا إنترنت بعد تنزيله مرة واحدة (نحو ٢١٤ ميجابايت). اضغط «تنزيل» في الأعلى."); return }
        tafTv.text = "…"
        val mine = g; val mineKey = key
        lifecycleScope.launch {
            val t = withContext(Dispatchers.IO) { TafsirDb.text(this@TafsirActivity, src, mine) }
            if (mine != g || mineKey != key) return@launch
            tafTv.textDirection = if (src.rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
            tafTv.gravity = Gravity.START
            tafTv.text = t.ifBlank { if (src.key == "nozool") L.t("No narrated reason of revelation for this ayah in this source.", "لا يوجد سبب نزول مروي لهذه الآية في هذا المصدر.") else L.t("No text for this ayah in this source.", "لا يوجد نص لهذه الآية في هذا المصدر.") }
        }
    }

    private fun jumpDialog() {
        val names = idx.surahs.map { "${QuranIndex.toArabicDigits(it.number)}. ${it.name}" }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Choose a surah", "اختر السورة")).setItems(names) { _, i -> g = idx.surahs[i].start; show() }.show()
    }

    // ── download
    private fun renderDownload(s: TafsirDownloadService.State) {
        if (TafsirDb.ready(this) || s.phase == TafsirDownloadService.Phase.DONE) {
            if (downloadBox.visibility != View.GONE) { downloadBox.visibility = View.GONE; buildChips(); show() }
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
        fun open(ctx: Context, g: Int = 0) { ctx.startActivity(Intent(ctx, TafsirActivity::class.java).putExtra(EXTRA_G, g)) }
    }
}
