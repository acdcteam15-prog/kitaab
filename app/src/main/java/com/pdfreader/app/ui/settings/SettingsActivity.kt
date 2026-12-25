package com.pdfreader.app.ui.settings

import com.pdfreader.app.ui.base.L

import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.android.material.materialswitch.MaterialSwitch
import com.pdfreader.app.R
import com.pdfreader.app.data.repository.ProgressRepository
import com.pdfreader.app.databinding.ActivitySettingsBinding
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.AppearanceSheet
import com.pdfreader.app.ui.base.Themes
import com.pdfreader.app.utils.PreferenceManager
import com.pdfreader.app.utils.WakeLockManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One Settings page with sections. Every row shares the look of the rest of the app (same colours, same
 * rounded cards as the Quran and prayer screens); the prayer and Quran settings are one tap away from here.
 */
class SettingsActivity : com.pdfreader.app.ui.base.BaseActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PreferenceManager
    private lateinit var wakeLock: WakeLockManager
    private lateinit var progressRepo: ProgressRepository
    private lateinit var th: QTheme

    private val d get() = resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * d).toInt()
    private val line get() = (th.inkSoft and 0x00FFFFFF) or 0x33000000

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = PreferenceManager(this)
        wakeLock = WakeLockManager(this)
        progressRepo = ProgressRepository(this)
        th = QuranThemes.current(this)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply { setDisplayHomeAsUpEnabled(true); title = L.t("Settings", "الإعدادات") }
        build()
    }

    private fun build() {
        val root = binding.settingsRoot
        root.removeAllViews()
        // ── Appearance and reader ───────────────────────────────────────────────
        group(root, L.t("Appearance and reader", "المظهر والقارئ")) { card ->
            card.valueRow(R.drawable.ic_q_language, L.t("Language", "اللغة"), languageName()) { chooseLanguage() }
            val mode = when (prefs.appearance) { "light" -> L.t("Light", "فاتح"); "dark" -> L.t("Dark", "داكن"); else -> L.t("System", "النظام") }
            card.valueRow(R.drawable.ic_palette, L.t("Theme", "السمة"), "${Themes.label(Themes.active(this))} · $mode") {
                AppearanceSheet.show(this)
            }
            val nightBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            nightBox.addView(View(this).apply { setBackgroundColor(line) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(14); marginEnd = dp(14) })
            fun hours(h: Int) = "%02d:00".format(h)
            val start = nightBox.valueRow(R.drawable.ic_q_moon, L.t("Dark reading from", "القراءة الداكنة من"), hours(prefs.nightModeStartHour), top = false) { }
            val end = nightBox.valueRow(R.drawable.ic_q_sun, L.t("Dark reading until", "القراءة الداكنة حتى"), hours(prefs.nightModeEndHour)) { }
            start.setOnClickListener {
                TimePickerDialog(this, { _, h, _ ->
                    prefs.nightModeStartHour = h
                    start.findViewWithTag<TextView>("val").text = hours(h)
                }, prefs.nightModeStartHour, 0, true).show()
            }
            end.setOnClickListener {
                TimePickerDialog(this, { _, h, _ ->
                    prefs.nightModeEndHour = h
                    end.findViewWithTag<TextView>("val").text = hours(h)
                }, prefs.nightModeEndHour, 0, true).show()
            }
            card.switchRow(R.drawable.ic_q_clock, L.t("Auto night mode", "الوضع الليلي التلقائي"), L.t("Switch the reader to dark at night", "تحويل القارئ إلى الداكن ليلًا"), prefs.autoNightMode) {
                prefs.autoNightMode = it
                nightBox.visibility = if (it) View.VISIBLE else View.GONE
            }
            nightBox.visibility = if (prefs.autoNightMode) View.VISIBLE else View.GONE
            card.addRow(nightBox, divider = false)
            card.sliderRow()

            // The four reader switches live in one row (a tick list), the scroll direction in another
            val readerNames = arrayOf(getString(R.string.keep_screen_on), getString(R.string.lock_rotation), getString(R.string.show_page_number), getString(R.string.reading_stats))
            fun readerOn() = booleanArrayOf(prefs.keepScreenOn, prefs.lockRotation, prefs.showPageNumber, prefs.enableReadingStats)
            fun readerSummary(): String = readerOn().withIndex().filter { it.value }.joinToString(" · ") { readerNames[it.index] }.ifEmpty { L.t("All off", "الكل متوقف") }
            val readerRow = card.valueRow(R.drawable.ic_q_screen, L.t("Reader options", "خيارات القارئ"), readerSummary()) { }
            readerRow.setOnClickListener {
                val on = readerOn()
                com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Reader options", "خيارات القارئ"))
                    .setMultiChoiceItems(readerNames, on) { _, i, v -> on[i] = v }
                    .setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
                        prefs.keepScreenOn = on[0]; prefs.lockRotation = on[1]; prefs.showPageNumber = on[2]; prefs.enableReadingStats = on[3]
                        readerRow.findViewWithTag<TextView>("val").apply { text = readerSummary(); visibility = View.VISIBLE }
                    }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
            }
            val scrollKeys = arrayOf("VERTICAL", "HORIZONTAL")
            val scrollNames = arrayOf(L.t("Vertical", "عمودي"), L.t("Horizontal", "أفقي"))
            fun scrollName() = scrollNames[scrollKeys.indexOf(prefs.pageScrollMode).coerceAtLeast(0)]
            val scrollRow = card.valueRow(R.drawable.ic_q_range, getString(R.string.scroll_mode), scrollName()) { }
            scrollRow.setOnClickListener {
                com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(getString(R.string.scroll_mode))
                    .setSingleChoiceItems(scrollNames, scrollKeys.indexOf(prefs.pageScrollMode).coerceAtLeast(0)) { dlg, i ->
                        prefs.pageScrollMode = scrollKeys[i]
                        scrollRow.findViewWithTag<TextView>("val").text = scrollName()
                        dlg.dismiss()
                    }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
            }
        }

        // ── Library and sync ────────────────────────────────────────────────────
        group(root, L.t("Library and sync", "المكتبة والمزامنة")) { card ->
            val libUi = getSharedPreferences("library_ui", MODE_PRIVATE)
            val sortNames = arrayOf(L.t("Name", "الاسم"), L.t("Last read", "آخر قراءة"), L.t("Progress", "التقدم"))
            val sortKeys = arrayOf("NAME", "LAST_READ", "PROGRESS")
            fun sortName() = sortNames[sortKeys.indexOf(libUi.getString("sort", "LAST_READ")).coerceAtLeast(0)]
            val sortRow = card.valueRow(R.drawable.ic_q_library, L.t("Order of books", "ترتيب الكتب"), sortName()) { }
            sortRow.setOnClickListener {
                com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Order of books", "ترتيب الكتب"))
                    .setSingleChoiceItems(sortNames, sortKeys.indexOf(libUi.getString("sort", "LAST_READ")).coerceAtLeast(0)) { dlg, i ->
                        libUi.edit().putString("sort", sortKeys[i]).apply()
                        sortRow.findViewWithTag<TextView>("val").text = sortName()
                        dlg.dismiss()
                    }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
            }
            card.switchRow(R.drawable.ic_q_sync, getString(R.string.auto_sync), null, prefs.autoSyncEnabled) { prefs.autoSyncEnabled = it }
            card.valueRow(R.drawable.ic_q_update, L.t("Sync now", "مزامنة الآن"), L.t("Send and fetch your reading progress", "إرسال تقدم القراءة وجلبه"), chevron = false) {
                (application as com.pdfreader.app.KitaabApplication).requestSync("settings-sync")
                Toast.makeText(this, L.t("Syncing…", "جارٍ المزامنة…"), Toast.LENGTH_SHORT).show()
            }
            card.switchRow(R.drawable.ic_q_wifi, L.t("Download books on Wi-Fi only", "تنزيل الكتب على الواي فاي فقط"), null, prefs.downloadWifiOnly) { prefs.downloadWifiOnly = it }
            card.valueRow(R.drawable.ic_q_cloud, L.t("Backup and restore", "النسخ الاحتياطي والاستعادة"), L.t("Google Drive", "Google Drive")) { BackupUi.show(this, prefs) }
            storageRow = card.valueRow(R.drawable.ic_q_download, L.t("Storage", "التخزين"), "…") { StorageUi.show(this) { refreshStorage() } }
            card.valueRow(R.drawable.ic_q_note, L.t("Error log", "سجل الأخطاء"), L.t("Share it if the app closed", "شاركه إذا توقف التطبيق")) { showErrorLog() }
            refreshStorage()
            card.valueRow(R.drawable.ic_q_note, L.t("Notes and highlights", "الملاحظات والتظليلات"), null) {
                startActivity(Intent(this, com.pdfreader.app.ui.notes.NotesActivity::class.java))
            }
            card.valueRow(R.drawable.ic_q_history, L.t("Sync history", "سجل المزامنة"), null) {
                startActivity(Intent(this, com.pdfreader.app.ui.stats.SyncLogActivity::class.java))
            }
        }

        // ── Quran, prayer and azkar ─────────────────────────────────────────────
        group(root, L.t("Quran, prayer and azkar", "القرآن والصلاة والأذكار")) { card ->
            card.valueRow(R.drawable.ic_q_font, L.t("Quran font", "خط المصحف"), com.pdfreader.app.quran.QuranFonts.current(this).let { L.t(it.en, it.ar) }) {
                com.pdfreader.app.quran.QuranFonts.pick(this, th.ink, th.inkSoft, th.accent, th.surface) { build() }
            }
            card.valueRow(R.drawable.ic_q_book, L.t("Tafsir and translation", "التفسير والترجمة"), if (com.pdfreader.app.tafsir.TafsirDb.ready(this)) L.t("Downloaded, works offline", "تم التنزيل، يعمل بلا إنترنت") else L.t("Muyassar built in, more to download", "الميسر مضمّن، والباقي يُنزَّل")) {
                com.pdfreader.app.tafsir.TafsirActivity.open(this)
            }
            card.valueRow(R.drawable.ic_q_book, L.t("Tafsir and translation tabs", "تبويبات التفسير والترجمة"),
                L.t("${com.pdfreader.app.tafsir.TafsirSources.enabled(this).size} of ${com.pdfreader.app.tafsir.TafsirSources.all.size} shown", "${com.pdfreader.app.tafsir.TafsirSources.enabled(this).size} من ${com.pdfreader.app.tafsir.TafsirSources.all.size} ظاهرة")) {
                val all = com.pdfreader.app.tafsir.TafsirSources.all
                val off = com.pdfreader.app.tafsir.TafsirSources.disabled(this)
                val checked = BooleanArray(all.size) { all[it].key !in off }
                com.pdfreader.app.ui.base.SheetDialog.Builder(this)
                    .setTitle(L.t("Show these tabs", "التبويبات الظاهرة"))
                    .setMultiChoiceItems(all.map { it.title }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
                    .setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
                        all.forEachIndexed { i, s -> com.pdfreader.app.tafsir.TafsirSources.setEnabled(this, s.key, checked[i]) }
                        build()
                    }
                    .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
            }
            card.valueRow(R.drawable.ic_q_bell, L.t("Prayer alerts and calculation", "تنبيهات الصلاة وطريقة الحساب"), L.t("Method, adhan, location", "الطريقة والأذان والموقع")) {
                startActivity(Intent(this, com.pdfreader.app.prayer.PrayerSettingsActivity::class.java))
            }
        }

        // ── Account and updates ─────────────────────────────────────────────────
        group(root, L.t("Account and updates", "الحساب والتحديثات")) { card ->
            if (prefs.isGuest) card.valueRow(R.drawable.ic_q_cloud, L.t("Connect Google Drive", "ربط Google Drive"), L.t("Keep your books safe and read on another phone", "احفظ كتبك واقرأ على هاتف آخر")) {
                startActivity(com.pdfreader.app.ui.auth.LoginActivity.connect(this))
            } else card.valueRow(R.drawable.ic_q_user, L.t("Switch user", "تبديل المستخدم"), prefs.currentUser) { switchUser() }
            card.valueRow(R.drawable.ic_q_book, L.t("Set up my books", "إعداد كتبي"), L.t("Step by step", "خطوة بخطوة")) {
                startActivity(com.pdfreader.app.ui.setup.BookSetupActivity.intent(this))
            }
            card.valueRow(R.drawable.ic_q_share, L.t("Invite a friend", "دعوة صديق"), L.t("QR code, link or the app file", "رمز QR أو رابط أو ملف التطبيق")) {
                startActivity(Intent(this, com.pdfreader.app.share.InviteActivity::class.java))
            }
            card.valueRow(R.drawable.ic_q_update, getString(R.string.upd_title),
                getString(R.string.upd_menu_summary, com.pdfreader.app.update.UpdateRepository(this).installedName())) {
                startActivity(Intent(this, com.pdfreader.app.update.UpdateActivity::class.java))
            }
            card.valueRow(R.drawable.ic_delete, L.t("Clear data", "مسح البيانات"), L.t("Local progress or the weekly summary", "التقدم المحلي أو ملخص الأسبوع"), chevron = false, danger = true) {
                com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Clear data", "مسح البيانات"))
                    .setItems(arrayOf(L.t("Clear local progress", "مسح التقدم المحلي"), L.t("Clear weekly summary", "مسح ملخص الأسبوع"))) { _, i ->
                        if (i == 0) confirmClearProgress() else confirmClearWeekly()
                    }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
            }
        }

        com.pdfreader.app.ui.base.TextStyle.apply(root, this)
    }

    /** The last crashes, to share or to clear. */
    private fun showErrorLog() {
        val log = com.pdfreader.app.utils.ErrorLog.read(this)
        val d = com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Error log", "سجل الأخطاء"))
        if (log.isBlank()) { d.setMessage(L.t("No errors recorded.", "لا توجد أخطاء مسجلة.")).setPositiveButton(L.t("Close", "إغلاق"), null).show(); return }
        d.setMessage(log.take(3_000))
            .setPositiveButton(L.t("Share", "مشاركة")) { _, _ ->
                startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, log), L.t("Share", "مشاركة")))
            }
            .setNegativeButton(L.t("Clear", "مسح")) { _, _ -> com.pdfreader.app.utils.ErrorLog.clear(this) }
            .show()
    }

    private var storageRow: View? = null
    private fun refreshStorage() {
        lifecycleScope.launch { storageRow?.findViewWithTag<TextView>("val")?.text = StorageUi.total(this@SettingsActivity) }
    }

    // ── Row builders ──────────────────────────────────────────────────────────

    private fun languageName() = when (L.choice()) { L.AR -> "العربية"; L.EN -> "English"; else -> L.t("Follow the phone", "حسب الهاتف") }

    /** Arabic, English, or follow the phone. The whole app restarts in the new language. */
    private fun chooseLanguage() {
        val keys = arrayOf(L.SYSTEM, L.AR, L.EN)
        val names = arrayOf(L.t("Follow the phone", "حسب الهاتف"), "العربية", "English")
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Language", "اللغة"))
            .setSingleChoiceItems(names, keys.indexOf(L.choice()).coerceAtLeast(0)) { d, i ->
                d.dismiss()
                if (keys[i] != L.choice()) L.set(this, keys[i])
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun group(root: LinearLayout, title: String, fill: (LinearLayout) -> Unit) {
        root.addView(TextView(this).apply {
            text = title.uppercase(java.util.Locale.ROOT)
            setTextColor(th.accent); textSize = 12f; setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.1f; setPadding(dp(4), dp(20), 0, dp(8))
        })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(th.surface, 18f, this@SettingsActivity, line, 1f)
        }
        fill(card)
        root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun LinearLayout.addRow(v: View, divider: Boolean = true) {
        if (divider && childCount > 0) {
            addView(View(this@SettingsActivity).apply { setBackgroundColor(line) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(14); marginEnd = dp(14) })
        }
        addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun rowBox(icon: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(54)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        if (icon != 0) addView(ImageView(this@SettingsActivity).apply { setImageResource(icon); setColorFilter(th.accent) },
            LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
    }

    private fun titleBlock(title: String, sub: String?, danger: Boolean = false): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(this@SettingsActivity).apply {
            text = title; textSize = 15f
            setTextColor(if (danger) 0xFFD9534F.toInt() else th.ink)
        })
        if (sub != null) addView(TextView(this@SettingsActivity).apply { text = sub; textSize = 12f; setTextColor(th.inkSoft) })
    }

    /** A row with an optional icon, a title, a value on the right and a chevron. Returns the row. */
    private fun LinearLayout.valueRow(
        icon: Int, title: String, value: String?, chevron: Boolean = true, danger: Boolean = false, top: Boolean = true,
        onClick: () -> Unit
    ): LinearLayout {
        val row = rowBox(icon)
        // the title with its value under it, smaller
        val block = titleBlock(title, null, danger)
        block.addView(TextView(this@SettingsActivity).apply {
            tag = "val"
            text = value ?: ""; textSize = 11.5f; setTextColor(th.inkSoft); maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
        })
        row.addView(block, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        // the value view has the tag "val" so a caller can update it
        row.addView(ImageView(this@SettingsActivity).apply {
            setImageResource(R.drawable.ic_q_chevron); setColorFilter(th.inkSoft)
            visibility = if (chevron) View.VISIBLE else View.GONE
        }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(6) })
        row.isClickable = true; row.isFocusable = true
        val tv = android.util.TypedValue()
        if (theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) row.setBackgroundResource(tv.resourceId)
        row.setOnClickListener { onClick() }
        addRow(row, divider = top)
        return row
    }

    private fun LinearLayout.switchRow(icon: Int, title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
        val row = rowBox(icon)
        row.addView(titleBlock(title, sub), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = MaterialSwitch(this@SettingsActivity).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        addRow(row)
    }

    private fun LinearLayout.segmentedRow(title: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
        val box = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
        }
        box.addView(TextView(this@SettingsActivity).apply { text = title; textSize = 15f; setTextColor(th.ink) })
        val seg = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(th.bg, 14f, this@SettingsActivity, line, 1f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val labels = ArrayList<Pair<String, TextView>>()
        fun paint(key: String) {
            for ((k, tv) in labels) {
                val on = k == key
                tv.setTextColor(if (on) th.onAccent else th.ink)
                tv.typeface = com.pdfreader.app.ui.base.TextStyle.face(this@SettingsActivity, on)
                tv.background = if (on) accentFill(th.accent, 11f, this@SettingsActivity) else null
            }
        }
        for ((key, label) in options) {
            val tv = TextView(this@SettingsActivity).apply {
                text = label; gravity = Gravity.CENTER; textSize = 14f; setPadding(0, dp(9), 0, dp(9))
                setOnClickListener { paint(key); onPick(key) }
            }
            labels += key to tv
            seg.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        paint(selected)
        box.addView(seg, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        addRow(box)
    }

    /** Reader brightness: 0 = follow the system, otherwise a percentage. */
    private fun LinearLayout.sliderRow() {
        val box = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
        }
        val label = TextView(this@SettingsActivity).apply { textSize = 15f; setTextColor(th.ink) }
        val b = prefs.screenBrightness
        label.text = if (b < 0) L.t("Reader brightness: system default", "سطوع القارئ: افتراضي النظام") else L.t("Reader brightness: ${(b * 100).toInt()}%", "سطوع القارئ: ${(b * 100).toInt()}%")
        val seek = SeekBar(this@SettingsActivity).apply {
            max = 100
            progress = if (b < 0) 0 else (b * 100).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(th.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(th.accent)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) prefs.readerDim = 0f   // the slider replaces any extra night dimming
                if (progress == 0) {
                    prefs.screenBrightness = -1f
                    label.text = L.t("Reader brightness: system default", "سطوع القارئ: افتراضي النظام")
                } else {
                    val v = progress / 100f
                    prefs.screenBrightness = v
                    label.text = L.t("Reader brightness: $progress%", "سطوع القارئ: $progress%")
                    wakeLock.applyBrightness(v)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        box.addView(label)
        box.addView(seek)
        val row = rowBox(R.drawable.ic_q_sun)
        row.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addRow(row)
    }

    /** Signs out of Google as well, so the next person chooses their own account (it used to stay on the old one). */
    private fun switchUser() {
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Switch user?", "تبديل المستخدم؟"))
            .setMessage(L.t("Booky signs out of this Google account. Your books and progress stay in your Google Drive.", "سيخرج Booky من حساب Google هذا. تبقى كتبك وتقدّمك في Google Drive."))
            .setPositiveButton(L.t("Switch", "تبديل")) { _, _ ->
                val person = com.pdfreader.app.data.sync.DriveAccess.person(this, prefs.currentUser)
                com.pdfreader.app.data.sync.DriveAccess.client(this).signOut().addOnCompleteListener {
                    com.pdfreader.app.sync.FirebaseSyncManager.stopListening()
                    com.pdfreader.app.data.sync.DriveStore(this).forgetFolders()
                    com.pdfreader.app.quran.QuranStore.get(this).park(person)
                    prefs.currentUser = ""
                    startActivity(
                        Intent(this, com.pdfreader.app.ui.auth.LoginActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                }
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── Confirmations ─────────────────────────────────────────────────────────

    private fun confirmClearProgress() {
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Clear local progress?", "مسح التقدم المحلي؟"))
            .setMessage(L.t("Deletes local data for ${prefs.displayName}. Cloud data stays.", "يحذف البيانات المحلية لـ ${prefs.displayName}. تبقى بيانات السحابة."))
            .setPositiveButton(L.t("Clear", "مسح")) { _, _ ->
                Toast.makeText(this, L.t("Local progress cleared", "تم مسح التقدم المحلي"), Toast.LENGTH_SHORT).show()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun confirmClearWeekly() {
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Clear weekly summary?", "مسح ملخص الأسبوع؟"))
            .setMessage(L.t("Resets this week's reading stats for ${prefs.displayName} on this device and Drive.", "يعيد ضبط إحصاءات هذا الأسبوع لـ ${prefs.displayName} على هذا الجهاز وDrive."))
            .setPositiveButton(L.t("Clear", "مسح")) { _, _ ->
                prefs.clearWeeklySnapshot()
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        progressRepo.deleteWeeklySnapshotFromDrive(prefs.currentUser)
                    }
                }
                Toast.makeText(this, L.t("Weekly summary cleared", "تم مسح ملخص الأسبوع"), Toast.LENGTH_SHORT).show()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) onBackPressedDispatcher.onBackPressed()
        return super.onOptionsItemSelected(item)
    }
}
