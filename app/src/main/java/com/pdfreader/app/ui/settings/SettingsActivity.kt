package com.pdfreader.app.ui.settings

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
        supportActionBar?.apply { setDisplayHomeAsUpEnabled(true); title = "Settings" }
        build()
    }

    private fun build() {
        val root = binding.settingsRoot
        root.removeAllViews()

        // ── Appearance ──────────────────────────────────────────────────────────
        group(root, "Appearance") { card ->
            val mode = when (prefs.appearance) { "light" -> "Light"; "dark" -> "Dark"; else -> "System" }
            card.valueRow(R.drawable.ic_q_sun, "Theme", "${Themes.entry(prefs.colorTheme).name} · $mode") {
                AppearanceSheet.show(this)
            }
            val nightBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            nightBox.addView(View(this).apply { setBackgroundColor(line) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(14); marginEnd = dp(14) })
            fun hours(h: Int) = "%02d:00".format(h)
            val start = nightBox.valueRow(0, "Dark reading from", hours(prefs.nightModeStartHour), top = false) { }
            val end = nightBox.valueRow(0, "Dark reading until", hours(prefs.nightModeEndHour)) { }
            start.setOnClickListener {
                TimePickerDialog(this, { _, h, _ ->
                    prefs.nightModeStartHour = h
                    (start.getChildAt(start.childCount - 2) as TextView).text = hours(h)
                }, prefs.nightModeStartHour, 0, true).show()
            }
            end.setOnClickListener {
                TimePickerDialog(this, { _, h, _ ->
                    prefs.nightModeEndHour = h
                    (end.getChildAt(end.childCount - 2) as TextView).text = hours(h)
                }, prefs.nightModeEndHour, 0, true).show()
            }
            card.switchRow(R.drawable.ic_q_clock, "Auto night mode", "Switch the reader to dark at night", prefs.autoNightMode) {
                prefs.autoNightMode = it
                nightBox.visibility = if (it) View.VISIBLE else View.GONE
            }
            nightBox.visibility = if (prefs.autoNightMode) View.VISIBLE else View.GONE
            card.addRow(nightBox, divider = false)
            card.sliderRow()
        }

        // ── Reading ─────────────────────────────────────────────────────────────
        group(root, "Reading") { card ->
            card.switchRow(0, getString(R.string.keep_screen_on), null, prefs.keepScreenOn) { prefs.keepScreenOn = it }
            card.switchRow(0, getString(R.string.lock_rotation), null, prefs.lockRotation) { prefs.lockRotation = it }
            card.switchRow(0, getString(R.string.show_page_number), null, prefs.showPageNumber) { prefs.showPageNumber = it }
            card.switchRow(0, getString(R.string.reading_stats), "Time and pages for Reading stats", prefs.enableReadingStats) { prefs.enableReadingStats = it }
            card.segmentedRow(
                getString(R.string.scroll_mode),
                listOf("VERTICAL" to "Vertical", "HORIZONTAL" to "Horizontal"),
                prefs.pageScrollMode
            ) { prefs.pageScrollMode = it }
        }

        // ── Quran and prayer ────────────────────────────────────────────────────
        group(root, "Quran and prayer") { card ->
            card.valueRow(R.drawable.ic_q_book, "Quran", null) {
                startActivity(Intent(this, com.pdfreader.app.quran.QuranHomeActivity::class.java))
            }
            card.valueRow(R.drawable.ic_q_mosque, "Prayer times", null) {
                startActivity(Intent(this, com.pdfreader.app.prayer.PrayerActivity::class.java))
            }
            card.valueRow(R.drawable.ic_q_book, "Tafsir and translation", if (com.pdfreader.app.tafsir.TafsirDb.ready(this)) "Downloaded, works offline" else "Muyassar built in, more to download") {
                com.pdfreader.app.tafsir.TafsirActivity.open(this)
            }
            card.valueRow(R.drawable.ic_q_repeat_one, "Memorisation", "Hide words, repeat, track what you know") {
                com.pdfreader.app.quran.MemorizeActivity.open(this)
            }
            card.valueRow(R.drawable.ic_q_sun, "Azkar", "Morning and evening, offline") {
                com.pdfreader.app.azkar.AzkarActivity.open(this)
            }
            card.valueRow(R.drawable.ic_q_bell, "Prayer alerts and calculation", "Method, adhan, location") {
                startActivity(Intent(this, com.pdfreader.app.prayer.PrayerSettingsActivity::class.java))
            }
        }

        // ── Sync and storage ────────────────────────────────────────────────────
        group(root, "Sync and storage") { card ->
            card.switchRow(R.drawable.ic_q_sync, getString(R.string.auto_sync), null, prefs.autoSyncEnabled) { prefs.autoSyncEnabled = it }
            card.switchRow(0, "Download books on Wi-Fi only", null, prefs.downloadWifiOnly) { prefs.downloadWifiOnly = it }
            card.valueRow(0, "Backup and restore", "Google Drive") { BackupUi.show(this, prefs) }
            card.valueRow(0, "Sync history", null) {
                startActivity(Intent(this, com.pdfreader.app.ui.stats.SyncLogActivity::class.java))
            }
        }

        // ── Account and updates ─────────────────────────────────────────────────
        group(root, "Account and updates") { card ->
            card.valueRow(0, "Profile", prefs.currentUser, chevron = false) { }
            card.valueRow(0, "Switch user", null) {
                prefs.currentUser = ""
                startActivity(
                    Intent(this, com.pdfreader.app.ui.auth.LoginActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }
            card.valueRow(0, getString(R.string.upd_title),
                getString(R.string.upd_menu_summary, com.pdfreader.app.update.UpdateRepository(this).installedName())) {
                startActivity(Intent(this, com.pdfreader.app.update.UpdateActivity::class.java))
            }
            card.valueRow(0, "Clear local progress", null, chevron = false, danger = true) { confirmClearProgress() }
            card.valueRow(0, "Clear weekly summary", null, chevron = false, danger = true) { confirmClearWeekly() }
        }

        com.pdfreader.app.ui.base.TextStyle.apply(root, this)
    }

    // ── Row builders ──────────────────────────────────────────────────────────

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
        row.addView(titleBlock(title, null, danger), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(this@SettingsActivity).apply {
            text = value ?: ""; textSize = 13f; setTextColor(th.inkSoft); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END; maxWidth = dp(190)
            visibility = if (value == null) View.GONE else View.VISIBLE
        })
        // always keep the value view at index (childCount - 2) and the chevron last, so a caller can update the value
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
                tv.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
                tv.background = if (on) rounded(th.accent, 11f, this@SettingsActivity) else null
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
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        val label = TextView(this@SettingsActivity).apply { textSize = 15f; setTextColor(th.ink) }
        val b = prefs.screenBrightness
        label.text = if (b < 0) "Reader brightness: system default" else "Reader brightness: ${(b * 100).toInt()}%"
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
                    label.text = "Reader brightness: system default"
                } else {
                    val v = progress / 100f
                    prefs.screenBrightness = v
                    label.text = "Reader brightness: $progress%"
                    wakeLock.applyBrightness(v)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        box.addView(label)
        box.addView(seek)
        addRow(box)
    }

    // ── Confirmations ─────────────────────────────────────────────────────────

    private fun confirmClearProgress() {
        AlertDialog.Builder(this).setTitle("Clear local progress?")
            .setMessage("Deletes local data for ${prefs.currentUser}. Cloud data stays.")
            .setPositiveButton("Clear") { _, _ ->
                Toast.makeText(this, "Local progress cleared", Toast.LENGTH_SHORT).show()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun confirmClearWeekly() {
        AlertDialog.Builder(this).setTitle("Clear weekly summary?")
            .setMessage("Resets this week's reading stats for ${prefs.currentUser} on this device and Drive.")
            .setPositiveButton("Clear") { _, _ ->
                prefs.clearWeeklySnapshot()
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        progressRepo.deleteWeeklySnapshotFromDrive(prefs.currentUser)
                    }
                }
                Toast.makeText(this, "Weekly summary cleared", Toast.LENGTH_SHORT).show()
            }.setNegativeButton("Cancel", null).show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) onBackPressedDispatcher.onBackPressed()
        return super.onOptionsItemSelected(item)
    }
}
