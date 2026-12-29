package com.pdfreader.app.ui.settings

import android.animation.ValueAnimator
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import com.google.android.material.materialswitch.MaterialSwitch
import com.pdfreader.app.R
import com.pdfreader.app.azkar.AzkarAlertStore
import com.pdfreader.app.azkar.AzkarFonts
import com.pdfreader.app.azkar.AzkarReminders
import com.pdfreader.app.azkar.SunnahReminders
import com.pdfreader.app.azkar.SunnahStore
import com.pdfreader.app.data.model.ReadingTheme
import com.pdfreader.app.data.repository.ProgressRepository
import com.pdfreader.app.databinding.ActivitySettingsBinding
import com.pdfreader.app.prayer.PrayerSettings
import com.pdfreader.app.quran.ArabicText
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranBackground
import com.pdfreader.app.quran.QuranChoices
import com.pdfreader.app.quran.QuranFonts
import com.pdfreader.app.quran.QuranKhatma
import com.pdfreader.app.quran.QuranStore
import com.pdfreader.app.prayer.PrayerScheduler
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.QuranWaqf
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.tafsir.TafsirActivity
import com.pdfreader.app.tafsir.TafsirDb
import com.pdfreader.app.tafsir.TafsirSources
import com.pdfreader.app.ui.base.AppearanceSheet
import com.pdfreader.app.ui.base.DailyTheme
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.SheetDialog
import com.pdfreader.app.ui.base.TextStyle
import com.pdfreader.app.ui.base.Themes
import com.pdfreader.app.update.UpdatePrefs
import com.pdfreader.app.utils.PreferenceManager
import com.pdfreader.app.utils.ReaderPrefs
import com.pdfreader.app.utils.WakeLockManager
import com.pdfreader.app.worker.GoalReminderWorker
import com.pdfreader.app.widget.WidgetKit
import com.pdfreader.app.widget.WidgetPrefs
import com.pdfreader.app.widget.WidgetTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Every setting of the app on one page, in sections that open and close (one open at a time), with a search over all of them.
 * To add a setting, add a [SetRow] to its section in [sections]; the page and the search show it by themselves.
 * [open] opens the page on one section.
 */
class SettingsActivity : com.pdfreader.app.ui.base.BaseActivity() {

    companion object {
        const val LOOK = "look"; const val READER = "reader"; const val LIBRARY = "library"; const val QURAN = "quran"
        const val WIDGETS = "widgets"; const val TIMES = "times"; const val ALERTS = "alerts"; const val OCCASIONS = "occasions"; const val AZKAR = "azkar"
        const val PHONE = "phone"; const val BACKUP = "backup"; const val ACCOUNT = "account"
        private const val EXTRA_SECTION = "section"
        private const val WARN = 0xFFD98324.toInt()
        private const val DANGER = 0xFFD9534F.toInt()

        fun linkTo(ctx: Context, section: String): Intent = Intent(ctx, SettingsActivity::class.java).putExtra(EXTRA_SECTION, section)

        fun open(ctx: Context, section: String) = ctx.startActivity(linkTo(ctx, section))
    }

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PreferenceManager
    private lateinit var wakeLock: WakeLockManager
    private lateinit var progressRepo: ProgressRepository
    private lateinit var prayer: PrayerSettings
    private lateinit var th: QTheme

    private val look by lazy { ReaderPrefs(this) }
    private val quranUi by lazy { getSharedPreferences("quran_ui", MODE_PRIVATE) }
    private val libUi by lazy { getSharedPreferences("library_ui", MODE_PRIVATE) }

    private val d get() = resources.displayMetrics.density
    private fun dp(v: Number) = (v.toFloat() * d).toInt()
    private val line get() = (th.inkSoft and 0x00FFFFFF) or 0x33000000

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PreferenceManager(this)
        wakeLock = WakeLockManager(this)
        progressRepo = ProgressRepository(this)
        th = QuranThemes.current(this)
        prayer = PrayerSettings(this, th) { refresh() }
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply { setDisplayHomeAsUpEnabled(true); title = L.t("Settings", "الإعدادات") }
        onBackPressedDispatcher.addCallback(this, backFromSearch)
        build()
        // a new theme or language rebuilds the screen: the section that was open is open again
        val wanted = if (savedInstanceState != null) savedInstanceState.getString(EXTRA_SECTION) else intent.getStringExtra(EXTRA_SECTION)
        cards.firstOrNull { it.section.id == wanted }?.let { show(it, animate = false, scroll = savedInstanceState == null) }
        refreshStorage()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_SECTION, opened?.section?.id)
    }

    /** Back from a pop-up, a phone setting or another screen: the values may have changed there. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || cards.isEmpty()) return
        refresh()
        if (opened?.section?.id == BACKUP) refreshStorage()
    }

    // ── The page ────────────────────────────────────────────────────────────────

    private class Card(val section: SetSection, val box: LinearLayout, val summary: TextView, val badge: TextView, val arrow: ImageView, val body: LinearLayout)

    private val cards = ArrayList<Card>()
    private var opened: Card? = null
    private var move: ValueAnimator? = null
    private lateinit var search: EditText
    private lateinit var clear: View
    private lateinit var found: LinearLayout
    private var query = ""
    private val scroller get() = binding.settingsRoot.parent as ScrollView
    private val backFromSearch = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { closeSearch() }
    }

    private fun build() {
        val root = binding.settingsRoot
        root.isFocusableInTouchMode = true            // so the search field does not open the keyboard by itself
        root.addView(searchBox(), below(0))
        found = column().apply { visibility = View.GONE }
        root.addView(found, below(0))
        for (s in sections()) {
            val c = card(s)
            cards += c
            root.addView(c.box, below(10))
        }
        TextStyle.apply(root, this)
        refresh()
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun below(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }
    private fun cardFill() = rounded(th.surface, 20f, this, line, 1f)
    private fun ripple(v: View) {
        val tv = android.util.TypedValue()
        if (theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) v.setBackgroundResource(tv.resourceId)
    }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply { text = s; textSize = size; setTextColor(color); typeface = TextStyle.face(context, bold); textAlignment = View.TEXT_ALIGNMENT_VIEW_START }

    private fun card(s: SetSection): Card {
        val box = column().apply { background = cardFill(); clipToOutline = true }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(68)
            setPadding(dp(14), dp(10), dp(14), dp(10)); isClickable = true; isFocusable = true
        }
        ripple(head)
        head.addView(ImageView(this).apply {
            setImageResource(s.icon); setColorFilter(th.accent); setPadding(dp(9), dp(9), dp(9), dp(9))
            background = rounded((th.accent and 0x00FFFFFF) or 0x1F000000, 13f, context)
        }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(14) })
        val words = column()
        val summary = text("", 12f, th.inkSoft).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        words.addView(text(s.title, 16f, th.ink, true)); words.addView(summary)
        head.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val badge = text("", 12f, 0xFFFFFFFF.toInt(), true).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; includeFontPadding = false; visibility = View.GONE
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(WARN) }
        }
        head.addView(badge, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(8) })
        val arrow = ImageView(this).apply { setImageResource(R.drawable.ic_q_chevron); setColorFilter(th.inkSoft); rotation = 90f }
        head.addView(arrow, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(8) })
        val body = column().apply { visibility = View.GONE }
        box.addView(head); box.addView(body, below(0))
        val c = Card(s, box, summary, badge, arrow, body)
        head.setOnClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            if (opened === c) show(null, true, false) else show(c, true, true)
        }
        return c
    }

    /** Opens [next] and closes the open one in the same movement; the opened section ends at the top of the screen. */
    private fun show(next: Card?, animate: Boolean, scroll: Boolean) {
        move?.end()
        val old = opened
        opened = next
        if (next != null) { fill(next.body, next.section.rows()); next.body.visibility = View.VISIBLE }
        for (c in cards) {
            androidx.core.view.ViewCompat.setStateDescription(c.box.getChildAt(0), if (c === next) L.t("Open", "مفتوح") else L.t("Closed", "مغلق"))
            c.arrow.animate().rotation(if (c === next) 270f else 90f).setDuration(if (animate) 220 else 0).start()
        }
        fun height(v: View, h: Int) { v.layoutParams = v.layoutParams.apply { height = h } }
        fun finish() {
            old?.body?.apply { visibility = View.GONE; removeAllViews(); height(this, ViewGroup.LayoutParams.WRAP_CONTENT) }
            next?.body?.let { height(it, ViewGroup.LayoutParams.WRAP_CONTENT) }
        }
        val root = binding.settingsRoot
        if (!animate) {
            finish()
            if (next != null && scroll) root.post { scroller.scrollTo(0, next.box.top - dp(8)) }
            return
        }
        val from = old?.body?.height ?: 0
        val to = next?.body?.let {
            it.measure(View.MeasureSpec.makeMeasureSpec(root.width - root.paddingLeft - root.paddingRight, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            it.measuredHeight
        } ?: 0
        // where the opened section will stand once the one above it is closed
        val above = if (old != null && next != null && cards.indexOf(old) < cards.indexOf(next)) from else 0
        val y0 = scroller.scrollY
        val y1 = if (next == null) y0 else maxOf(0, next.box.top - above - dp(8))
        next?.body?.let { height(it, 0); it.alpha = 0f }
        move = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 280; interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener {
                val f = it.animatedValue as Float
                old?.body?.let { b -> height(b, (from * (1 - f)).toInt()) }
                next?.body?.let { b -> height(b, (to * f).toInt()); b.alpha = f }
                if (next != null && scroll) scroller.scrollTo(0, (y0 + (y1 - y0) * f).toInt())
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    move = null
                    finish()
                    next?.body?.alpha = 1f
                    if (next != null && scroll) root.post { if (opened === next) scroller.smoothScrollTo(0, y1) }
                }
            })
            start()
        }
    }

    override fun onDestroy() { move?.cancel(); super.onDestroy() }

    /** Shows what is saved now: the line and the badge of every section, and the rows on the screen. */
    private fun refresh() {
        if (isFinishing || isDestroyed || turning) return
        for (c in cards) {
            c.summary.text = c.section.summary()
            val n = c.section.alert()
            c.badge.visibility = if (n > 0) View.VISIBLE else View.GONE
            c.badge.text = L.n("$n")
        }
        if (move != null) return
        if (query.isNotEmpty()) showFound() else opened?.let { fill(it.body, it.section.rows()) }
    }

    /** A switch is moving: the page is drawn again when it has reached its place ([refreshSoon]). */
    private var turning = false
    private val later = Runnable { refresh() }
    private fun refreshSoon() { binding.root.removeCallbacks(later); binding.root.postDelayed(later, 260) }

    // ── Search ──────────────────────────────────────────────────────────────────

    private fun searchBox(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = rounded(th.surface, 26f, context, line, 1f)
            setPadding(dp(16), 0, dp(6), 0); minimumHeight = dp(52)
        }
        box.addView(ImageView(this).apply { setImageResource(R.drawable.ic_q_search); setColorFilter(th.accent) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        search = EditText(this).apply {
            hint = L.t("Search the settings", "ابحث في الإعدادات"); background = null; isSingleLine = true; textSize = 15f
            setTextColor(th.ink); setHintTextColor((th.inkSoft and 0x00FFFFFF) or 0xAA000000.toInt())
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START; imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(12), 0, dp(8), 0)
            isSaveEnabled = false
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filter(s.toString()) }
            })
        }
        box.addView(search, LinearLayout.LayoutParams(0, dp(52), 1f))
        clear = com.pdfreader.app.quran.iconRes(this, R.drawable.ic_q_back, L.t("Clear the search", "مسح البحث"), th.inkSoft) { closeSearch() }.apply { visibility = View.GONE }
        box.addView(clear)
        return box
    }

    private fun closeSearch() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        search.setText(""); binding.settingsRoot.requestFocus()
    }

    private fun filter(q: String) {
        query = q.trim()
        val on = query.isNotEmpty()
        backFromSearch.isEnabled = on
        clear.visibility = if (on) View.VISIBLE else View.GONE
        found.visibility = if (on) View.VISIBLE else View.GONE
        for (c in cards) c.box.visibility = if (on) View.GONE else View.VISIBLE
        if (on) showFound() else { found.removeAllViews(); refresh() }
    }

    private fun plain(s: String) = ArabicText.normalize(s).lowercase()

    /** Every row that has all the typed words in its name, its value or the titles over it; the rows work right here. */
    private fun showFound() {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        found.removeAllViews()
        for (c in cards) {
            var head = ""
            val hits = ArrayList<SetItem>()
            for (item in c.section.rows()) {
                val own = when (item) {
                    is SetHead -> { head = item.title; null }
                    is SetRow -> item.title + " " + item.value.orEmpty()
                    is SetView -> item.title
                    is SetNote -> null
                } ?: continue
                val all = plain(own + " " + head + " " + c.section.title)
                if (words.all { it in all }) hits += item
            }
            if (hits.isEmpty()) continue
            found.addView(text(c.section.title, 13f, th.accent, true).apply { setPadding(dp(6), dp(16), dp(6), dp(6)) })
            val box = column().apply { background = cardFill(); clipToOutline = true }
            fill(box, hits)
            found.addView(box, below(0))
        }
        if (found.childCount == 0) found.addView(text(L.t("No setting has these words", "لا يوجد إعداد بهذه الكلمات"), 14f, th.inkSoft).apply {
            textAlignment = View.TEXT_ALIGNMENT_CENTER; setPadding(0, dp(36), 0, 0)
        })
        TextStyle.apply(found, this)
    }

    // ── Rows ────────────────────────────────────────────────────────────────────

    private fun fill(body: LinearLayout, items: List<SetItem>) {
        body.removeAllViews()
        fun divider() = body.addView(View(this).apply { setBackgroundColor(line) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(50); marginEnd = dp(14) })
        var before: SetItem? = null
        for (item in items) {
            when (item) {
                is SetHead -> body.addView(text(item.title, 12.5f, th.accent, true).apply { setPadding(dp(16), dp(if (before == null) 4 else 18), dp(16), dp(4)) })
                is SetNote -> body.addView(text(item.text, 12f, th.inkSoft).apply { setPadding(dp(16), dp(6), dp(16), dp(6)) })
                is SetRow -> { if (before is SetRow || before is SetView) divider(); body.addView(row(item)) }
                is SetView -> { if (before is SetRow || before is SetView) divider(); body.addView(item.build()) }
            }
            before = item
        }
        body.setPadding(0, 0, 0, dp(8))
        TextStyle.apply(body, this)
    }

    private fun rowBox(icon: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPadding(dp(16), dp(8), dp(14), dp(8))
        addView(ImageView(this@SettingsActivity).apply { setImageResource(icon); setColorFilter(th.accent) },
            LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
    }

    private fun row(r: SetRow): View {
        val box = rowBox(r.icon)
        val words = column()
        words.addView(text(r.title, 15f, if (r.danger) DANGER else th.ink))
        if (!r.value.isNullOrEmpty()) words.addView(text(r.value, 12f, if (r.warn) WARN else th.inkSoft, r.warn).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        box.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        ripple(box)
        if (r.on != null) {
            val sw = MaterialSwitch(this).apply {
                isChecked = r.on; contentDescription = r.title
                setOnCheckedChangeListener { _, _ -> turning = true; r.click(); turning = false; refreshSoon() }
            }
            box.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) })
            box.setOnClickListener { sw.toggle() }
        } else {
            if (r.chevron) box.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_q_chevron); setColorFilter(th.inkSoft)
                if (L.isAr()) scaleX = -1f                  // it points the way the page reads
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(8) })
            box.setOnClickListener { r.click(); refreshSoon() }
        }
        return box
    }

    /** A short list of choices in a sheet. */
    private fun choose(title: String, names: List<String>, current: Int, pick: (Int) -> Unit) {
        SheetDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(names.toTypedArray(), current) { dlg, i -> pick(i); dlg.dismiss(); refresh() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun clock(minutes: Int) = L.n("%02d:%02d".format(java.util.Locale.ROOT, minutes / 60, minutes % 60))
    private fun pickTime(minutes: Int, pick: (Int) -> Unit) =
        TimePickerDialog(this, { _, h, m -> pick(h * 60 + m); refresh() }, minutes / 60, minutes % 60, android.text.format.DateFormat.is24HourFormat(this)).show()

    private fun go(screen: Class<*>) = startActivity(Intent(this, screen))

    // ── What is in each section ─────────────────────────────────────────────────

    private fun sections(): List<SetSection> = listOf(
        SetSection(LOOK, R.drawable.ic_palette, L.t("Appearance and language", "المظهر واللغة"),
            { themeName() + " · " + languageName() }) { lookRows() },
        SetSection(WIDGETS, R.drawable.ic_s_rows, L.t("Widgets", "الويدجت"), { widgetSummary() }) { widgetRows() },
        SetSection(READER, R.drawable.ic_q_screen, L.t("Book reader", "قارئ الكتب"),
            { L.t("Brightness, pages, daily goal", "السطوع والصفحات والهدف اليومي") }) { readerRows() },
        SetSection(LIBRARY, R.drawable.ic_q_library, L.t("Library and sync", "المكتبة والمزامنة"),
            { L.t("Order: ", "الترتيب: ") + sortName() + " · " + if (prefs.autoSyncEnabled) L.t("syncs by itself", "مزامنة تلقائية") else L.t("sync is off", "المزامنة متوقفة") }) { libraryRows() },
        SetSection(QURAN, R.drawable.ic_h_quran, L.t("Quran and tafsir", "القرآن والتفسير"),
            { QuranChoices.readingName(this) + " · " + QuranChoices.reciterName(this) }) { quranRows() },
        SetSection(TIMES, R.drawable.ic_q_mosque, L.t("Prayer times", "مواقيت الصلاة"), { prayer.timesSummary() }) { prayer.times() },
        SetSection(ALERTS, R.drawable.ic_q_bell, L.t("Adhan and prayer alerts", "الأذان وتنبيهات الصلاة"), { prayer.alertsSummary() }) { prayer.alerts() },
        SetSection(OCCASIONS, R.drawable.ic_s_mimbar, L.t("Iqama, Duha, Friday, Ramadan", "الإقامة والضحى والجمعة ورمضان"),
            { L.t("Countdown, khutbah, Al-Kahf, imsak", "العدّاد والخطبة والكهف والإمساك") }) { prayer.occasions() },
        SetSection(AZKAR, R.drawable.ic_h_azkar, L.t("Azkar and Sunnah", "الأذكار والسنن"), { azkarSummary() }) { azkarRows() },
        SetSection(PHONE, R.drawable.ic_s_shield_check, L.t("Phone permissions", "أذونات الهاتف"), { prayer.phoneSummary() }, { prayer.missing() }) { prayer.phone() },
        SetSection(BACKUP, R.drawable.ic_q_cloud, L.t("Backup and storage", "النسخ الاحتياطي والتخزين"), { backupSummary() }) { backupRows() },
        SetSection(ACCOUNT, R.drawable.ic_q_user, L.t("Account and updates", "الحساب والتحديثات"),
            { prefs.displayName + " · " + L.t("version ", "الإصدار ") + L.n(com.pdfreader.app.update.UpdateRepository(this).installedName()) }) { accountRows() }
    )

    private fun themeName(): String {
        val mode = when (prefs.appearance) { "light" -> L.t("Light", "فاتح"); "dark" -> L.t("Dark", "داكن"); else -> L.t("System", "النظام") }
        val daily = if (DailyTheme.enabled(this)) L.t("Daily: ", "يوميًا: ") else ""
        return daily + Themes.label(Themes.active(this)) + " · " + mode
    }

    private fun toggleDailyTheme() {
        DailyTheme.setEnabled(this, !DailyTheme.enabled(this))
        PrayerScheduler.schedule(this)
        com.pdfreader.app.widget.WidgetTheme.refreshAll(this)
        window.decorView.post { com.pdfreader.app.ui.base.ThemeFade.recreate(this) }
    }

    private fun lookRows(): List<SetItem> = listOf(
        SetRow(R.drawable.ic_palette, L.t("Theme, accent and style", "السمة واللون والشكل"), themeName()) { AppearanceSheet.show(this) },
        SetRow(R.drawable.ic_q_sun, L.t("A new theme every day", "سمة جديدة كل يوم"), L.t("Changes at Fajr: screens, widgets, icon and notifications", "تتغيّر مع الفجر: الشاشات والويدجت والأيقونة والإشعارات"),
            on = DailyTheme.enabled(this)) { toggleDailyTheme() },
        SetRow(R.drawable.ic_q_star, L.t("App icon follows the theme", "أيقونة التطبيق حسب السمة"),
            L.t("With the accent, by day and by night. It changes when you leave the app. Some phones move the icon on the home screen.", "مع اللون المختار، نهارًا وليلًا. تتغيّر عند الخروج من التطبيق، وقد تنقل بعض الهواتف مكان الأيقونة."),
            on = com.pdfreader.app.ui.base.AppIcon.follows(this)) { com.pdfreader.app.ui.base.AppIcon.setFollows(this, !com.pdfreader.app.ui.base.AppIcon.follows(this)) },
        SetRow(R.drawable.ic_q_language, L.t("Language", "اللغة"), languageName()) { chooseLanguage() }
    )

    // ── Widgets
    private fun glass() = 100 - WidgetPrefs.opacity(this)
    private fun widgetSummary() = if (glass() == 0) L.t("App theme, full background", "سمة التطبيق بخلفية كاملة")
        else L.t("App theme, ${glass()}% see-through", "سمة التطبيق بشفافية ${glass()}%")

    private fun widgetRows(): List<SetItem> {
        val inks = listOf(WidgetPrefs.THEME to L.t("From the theme", "من السمة"), WidgetPrefs.WHITE to L.t("White (dark wallpaper)", "أبيض (خلفية داكنة)"), WidgetPrefs.DARK to L.t("Black (light wallpaper)", "أسود (خلفية فاتحة)"))
        val add = L.t("Add a widget", "أضف ويدجت")
        val manager = android.appwidget.AppWidgetManager.getInstance(this)
        val rows = ArrayList<SetItem>()
        rows += SetNote(L.t("Widgets always take the theme of the app, by day and by night.", "يأخذ الويدجت سمة التطبيق دائمًا، نهارًا وليلًا."))
        rows += SetView(L.t("Transparency", "الشفافية")) { transparency() }
        // on a full background the theme's own colours are always readable
        if (WidgetPrefs.opacity(this) < 60) rows += SetRow(R.drawable.ic_palette, L.t("Colour of the text", "لون النص"), inks.firstOrNull { it.first == WidgetPrefs.ink(this) }?.second) {
            choose(L.t("Colour of the text", "لون النص"), inks.map { it.second }, inks.indexOfFirst { it.first == WidgetPrefs.ink(this) }) {
                WidgetPrefs.setInk(this, inks[it].first); WidgetTheme.refreshAll(this)
            }
        }
        rows += SetRow(R.drawable.ic_q_star, L.t("Light and star behind the text", "ضوء ونجمة خلف النص"), L.t("Off: a plain card", "عند الإيقاف: بطاقة سادة"), on = WidgetPrefs.art(this)) {
            WidgetPrefs.setArt(this, !WidgetPrefs.art(this)); WidgetTheme.refreshAll(this)
        }
        if (manager.isRequestPinAppWidgetSupported) {
            rows += SetHead(add)
            val names = manager.getInstalledProvidersForPackage(packageName, null).associate { it.provider to it.loadLabel(packageManager) }
            for (f in WidgetKit.faces) {
                val at = android.content.ComponentName(this, f.cls)
                val n = manager.getAppWidgetIds(at).size
                val name = names[at] ?: continue
                rows += SetRow(R.drawable.ic_s_rows, name, when (n) { 0 -> null; 1 -> L.t("On the home screen", "على الشاشة الرئيسية"); else -> L.t("$n on the home screen", "$n على الشاشة الرئيسية") }) {
                    manager.requestPinAppWidget(at, null, null)
                }
            }
        }
        return rows
    }

    /** 0 = the full card of the theme, 100 = only the text over the wallpaper. */
    private fun transparency(): View {
        val box = column()
        fun words(v: Int) = L.t("Transparency: $v%", "الشفافية: $v%")
        val label = text(words(glass()), 15f, th.ink)
        val seek = SeekBar(this).apply {
            max = 20; progress = glass() / 5          // steps of 5%
            contentDescription = L.t("Transparency of the widgets", "شفافية الويدجت")
            progressTintList = android.content.res.ColorStateList.valueOf(th.accent); thumbTintList = android.content.res.ColorStateList.valueOf(th.accent)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                label.text = words(progress * 5)
                if (!fromUser) return
                WidgetPrefs.setOpacity(this@SettingsActivity, 100 - progress * 5)
                WidgetTheme.refreshAll(this@SettingsActivity)
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) = refreshSoon()
        })
        box.addView(label); box.addView(seek)
        return rowBox(R.drawable.ic_tune).apply { addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
    }

    private fun readerRows(): List<SetItem> {
        val papers = ReadingTheme.values()
        val paper = papers.firstOrNull { it.name == prefs.readingTheme } ?: papers[0]
        val markers = listOf("RIBBON" to L.t("Ribbon", "شريط"), "LINE" to L.t("Line", "خط"), "HIGHLIGHT" to L.t("Band", "شريحة"))
        val vertical = prefs.pageScrollMode != "HORIZONTAL"
        val scrolls = listOf(L.t("Vertical", "عمودي"), L.t("Horizontal", "أفقي"))
        val goals = (listOf(5, 10, 20, 30, 50, 100) + prefs.dailyPageGoal).distinct().sorted()
        fun hour(h: Int) = clock(h * 60)
        return listOf(
            SetHead(L.t("Light", "الإضاءة")),
            SetView(L.t("Reader brightness", "سطوع القارئ")) { brightness() },
            SetRow(R.drawable.ic_q_clock, L.t("Auto night mode", "الوضع الليلي التلقائي"), L.t("Switch the reader to dark at night", "تحويل القارئ إلى الداكن ليلًا"), on = prefs.autoNightMode) { prefs.autoNightMode = !prefs.autoNightMode },
            if (prefs.autoNightMode) SetRow(R.drawable.ic_q_moon, L.t("Dark reading from", "القراءة الداكنة من"), hour(prefs.nightModeStartHour)) { pickTime(prefs.nightModeStartHour * 60) { prefs.nightModeStartHour = it / 60 } } else null,
            if (prefs.autoNightMode) SetRow(R.drawable.ic_q_sun, L.t("Dark reading until", "القراءة الداكنة حتى"), hour(prefs.nightModeEndHour)) { pickTime(prefs.nightModeEndHour * 60) { prefs.nightModeEndHour = it / 60 } } else null,
            SetRow(R.drawable.ic_q_screen, getString(R.string.keep_screen_on), on = prefs.keepScreenOn) { prefs.keepScreenOn = !prefs.keepScreenOn },
            SetHead(L.t("Pages", "الصفحات")),
            SetRow(R.drawable.ic_palette, L.t("Paper colour", "لون الورق"), paper.label) {
                choose(L.t("Paper colour", "لون الورق"), papers.map { it.label }, papers.indexOf(paper)) { prefs.readingTheme = papers[it].name }
            },
            SetRow(R.drawable.ic_q_moon, L.t("Dark pages", "صفحات داكنة"), L.t("Light text on a dark page", "نص فاتح على صفحة داكنة"), on = prefs.invertPages) { prefs.invertPages = !prefs.invertPages },
            SetRow(R.drawable.ic_q_book, L.t("Book mode", "وضع الكتاب"), L.t("One page at a time, turned like paper", "صفحة واحدة تُقلَّب كالورق"), on = prefs.pageTurnAnimation) { prefs.pageTurnAnimation = !prefs.pageTurnAnimation },
            SetRow(R.drawable.ic_q_prev, L.t("Arabic page order", "ترتيب الصفحات العربي"), L.t("The next page is on the left", "الصفحة التالية جهة اليسار"), on = prefs.rtlPageOrder) { prefs.rtlPageOrder = !prefs.rtlPageOrder },
            SetRow(R.drawable.ic_q_fullscreen, L.t("Crop the margins", "قص الهوامش"), L.t("In book mode", "في وضع الكتاب"), on = prefs.cropMargins) { prefs.cropMargins = !prefs.cropMargins },
            SetRow(R.drawable.ic_q_range, getString(R.string.scroll_mode), scrolls[if (vertical) 0 else 1]) {
                choose(getString(R.string.scroll_mode), scrolls, if (vertical) 0 else 1) { prefs.pageScrollMode = if (it == 0) "VERTICAL" else "HORIZONTAL" }
            },
            SetRow(R.drawable.ic_q_lock, getString(R.string.lock_rotation), on = prefs.lockRotation) { prefs.lockRotation = !prefs.lockRotation },
            SetRow(R.drawable.ic_s_doc, getString(R.string.show_page_number), on = prefs.showPageNumber) { prefs.showPageNumber = !prefs.showPageNumber },
            SetRow(R.drawable.ic_q_bookmark, L.t("Look of the place marker", "شكل علامة الموضع"), markers.firstOrNull { it.first == prefs.pinStyle }?.second ?: markers[0].second) {
                choose(L.t("Look of the place marker", "شكل علامة الموضع"), markers.map { it.second }, markers.indexOfFirst { it.first == prefs.pinStyle }) { prefs.pinStyle = markers[it].first }
            },
            SetHead(L.t("Goal", "الهدف")),
            SetRow(R.drawable.ic_s_flag, L.t("Daily goal", "الهدف اليومي"), L.t("${prefs.dailyPageGoal} pages a day · ${prefs.pagesToday} today", "${L.pagesAr(prefs.dailyPageGoal)} يوميًا · ${prefs.pagesToday} اليوم")) {
                choose(L.t("Daily goal", "الهدف اليومي"), goals.map { L.t("$it pages a day", "${L.pagesAr(it)} يوميًا") }, goals.indexOf(prefs.dailyPageGoal)) {
                    prefs.dailyPageGoal = goals[it]; com.pdfreader.app.widget.ReadingWidget.refresh(this)
                }
            },
            SetRow(R.drawable.ic_q_bell, L.t("Remind me of the goal", "ذكّرني بالهدف"), L.t("Only when it is not reached yet", "إن لم يتحقق بعد"), on = prefs.goalReminderEnabled) {
                prefs.goalReminderEnabled = !prefs.goalReminderEnabled
                GoalReminderWorker.schedule(this)
                if (prefs.goalReminderEnabled) prayer.needNotifications()
            },
            if (prefs.goalReminderEnabled) SetRow(R.drawable.ic_q_clock, L.t("Time of the reminder", "وقت التذكير"), clock(prefs.goalReminderMinutes)) {
                pickTime(prefs.goalReminderMinutes) { prefs.goalReminderMinutes = it; GoalReminderWorker.schedule(this) }
            } else null,
            SetRow(R.drawable.ic_q_stats, getString(R.string.reading_stats), on = prefs.enableReadingStats) { prefs.enableReadingStats = !prefs.enableReadingStats }
        ).filterNotNull()
    }

    private val sortKeys = listOf("NAME", "LAST_READ", "PROGRESS")
    private fun sortNames() = listOf(L.t("Name", "الاسم"), L.t("Last read", "آخر قراءة"), L.t("Progress", "التقدم"))
    private fun sortIndex() = sortKeys.indexOf(libUi.getString("sort", "LAST_READ")).coerceAtLeast(0)
    private fun sortName() = sortNames()[sortIndex()]

    private fun libraryRows(): List<SetItem> {
        val columns = listOf(2, 3, 4)
        val sizes = listOf(L.t("Large, 2 in a row", "كبيرة، ٢ في الصف"), L.t("Medium, 3 in a row", "متوسطة، ٣ في الصف"), L.t("Small, 4 in a row", "صغيرة، ٤ في الصف"))
        return listOf(
            SetHead(L.t("Library", "المكتبة")),
            SetRow(R.drawable.ic_q_library, L.t("Order of books", "ترتيب الكتب"), sortName()) {
                choose(L.t("Order of books", "ترتيب الكتب"), sortNames(), sortIndex()) { libUi.edit().putString("sort", sortKeys[it]).apply() }
            },
            SetRow(R.drawable.ic_s_rows, L.t("Size of the covers", "حجم الأغلفة"), sizes[columns.indexOf(look.libraryColumns).coerceAtLeast(0)]) {
                choose(L.t("Size of the covers", "حجم الأغلفة"), sizes, columns.indexOf(look.libraryColumns)) { look.libraryColumns = columns[it] }
            },
            SetRow(R.drawable.ic_q_wifi, L.t("Download books on Wi-Fi only", "تنزيل الكتب على الواي فاي فقط"), on = prefs.downloadWifiOnly) { prefs.downloadWifiOnly = !prefs.downloadWifiOnly },
            SetRow(R.drawable.ic_q_note, L.t("Notes and highlights", "الملاحظات والتظليلات")) { go(com.pdfreader.app.ui.notes.NotesActivity::class.java) },
            SetHead(L.t("Sync", "المزامنة")),
            SetRow(R.drawable.ic_q_sync, getString(R.string.auto_sync), on = prefs.autoSyncEnabled) { prefs.autoSyncEnabled = !prefs.autoSyncEnabled },
            SetRow(R.drawable.ic_q_update, L.t("Sync now", "مزامنة الآن"), L.t("Send and fetch your reading progress", "إرسال تقدم القراءة وجلبه"), chevron = false) {
                (application as com.pdfreader.app.KitaabApplication).requestSync("settings-sync")
                Toast.makeText(this, L.t("Syncing…", "جارٍ المزامنة…"), Toast.LENGTH_SHORT).show()
            },
            SetRow(R.drawable.ic_q_history, L.t("Sync history", "سجل المزامنة")) { go(com.pdfreader.app.ui.stats.SyncLogActivity::class.java) }
        )
    }

    private fun quranRows(): List<SetItem> {
        fun flag(key: String, def: Boolean) = quranUi.getBoolean(key, def)
        fun flip(key: String, def: Boolean) = quranUi.edit().putBoolean(key, !flag(key, def)).apply()
        val pages = flag("page_mode", true)
        val updown = quranUi.getString("turn_style", "h") == "v"
        val turns = listOf(L.t("Left / right, like a book", "يمين / يسار، كالكتاب"), L.t("Up / down", "أعلى / أسفل"))
        val tafsir = getSharedPreferences("tafsir", MODE_PRIVATE)
        val sizes = floatArrayOf(14.5f, 16.5f, 19f, 22f, 26f)
        val sizeNames = listOf(L.t("Small", "صغير"), L.t("Normal", "عادي"), L.t("Large", "كبير"), L.t("Larger", "أكبر"), L.t("Largest", "الأكبر"))
        val size = sizes.indexOfFirst { it == tafsir.getFloat("sp", 16.5f) }.coerceAtLeast(0)
        return listOf(
            SetHead(L.t("Reading and listening", "القراءة والاستماع")),
            SetRow(R.drawable.ic_q_book, L.t("Reading", "القراءة"), QuranChoices.readingName(this)) { QuranChoices.pickReading(this) { refresh() } },
            SetRow(R.drawable.ic_q_play, L.t("Reciter", "القارئ"), QuranChoices.reciterName(this)) { QuranChoices.pickReciter(this) { refresh() } },
            SetRow(R.drawable.ic_s_book_check, L.t("Khatma and daily wird", "الختمة والورد اليومي"), khatmaLine()) {
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { com.pdfreader.app.quran.QuranData.index(this@SettingsActivity) }      // read from the files once, not on the screen's thread
                    QuranKhatma.show(this@SettingsActivity, QuranStore.get(this@SettingsActivity).state.lastG) { refresh() }
                }
            },
            SetHead(L.t("Look of the mushaf", "شكل المصحف")),
            SetRow(R.drawable.ic_q_font, L.t("Quran font", "خط المصحف"), QuranFonts.current(this).let { L.t(it.en, it.ar) }) { QuranFonts.pick(this, th.ink, th.inkSoft, th.accent, th.surface) { refresh() } },
            SetRow(R.drawable.ic_palette, L.t("Quran background", "خلفية المصحف"), QuranBackground.summary(this)) { QuranBackground.show(this, th) { refresh() } },
            SetRow(R.drawable.ic_q_stop, L.t("Stop marks", "علامات الوقف"), if (QuranWaqf.enabled(this)) L.t("Shown", "ظاهرة") else L.t("Hidden", "مخفية")) { QuranWaqf.show(this, th) { refresh() } },
            SetHead(L.t("Pages", "الصفحات")),
            SetRow(R.drawable.ic_s_doc, L.t("Full mushaf pages", "صفحات المصحف كاملة"), L.t("Off: a list of ayat with a bigger font", "عند الإيقاف: قائمة آيات بخط أكبر"), on = pages) { flip("page_mode", true) },
            if (pages) SetRow(R.drawable.ic_q_next, L.t("Page turning", "التقليب"), turns[if (updown) 1 else 0]) {
                choose(L.t("Page turning", "التقليب"), turns, if (updown) 1 else 0) { quranUi.edit().putString("turn_style", if (it == 1) "v" else "h").apply() }
            } else null,
            if (pages) SetRow(R.drawable.ic_q_fullscreen, L.t("Hide bars by tapping the margin", "إخفاء الأشرطة بلمس الهامش"), on = flag("auto_hide", false)) { flip("auto_hide", false) } else null,
            SetRow(R.drawable.ic_q_screen, L.t("Keep the screen on", "إبقاء الشاشة مضاءة"), on = flag("keep_on", false)) { flip("keep_on", false) },
            SetNote(L.t("The size of the text is set in the mushaf itself, from its menu, where you see the page change.", "يُضبط حجم النص من قائمة المصحف نفسه، حيث ترى الصفحة وهي تتغيّر.")),
            SetHead(L.t("Tafsir", "التفسير")),
            SetRow(R.drawable.ic_q_download, L.t("Tafsir and translation", "التفسير والترجمة"), if (TafsirDb.ready(this)) L.t("Downloaded, works offline", "تم التنزيل، يعمل بلا إنترنت") else L.t("Muyassar built in, more to download", "الميسر مضمّن، والباقي يُنزَّل")) { TafsirActivity.open(this) },
            SetRow(R.drawable.ic_s_rows, L.t("Tafsir and translation tabs", "تبويبات التفسير والترجمة"),
                L.t("${TafsirSources.enabled(this).size} of ${TafsirSources.all.size} shown", "${TafsirSources.enabled(this).size} من ${TafsirSources.all.size} ظاهرة")) { chooseTafsirTabs() },
            SetRow(R.drawable.ic_q_font, L.t("Text size of the tafsir", "حجم خط التفسير"), sizeNames[size]) {
                choose(L.t("Text size of the tafsir", "حجم خط التفسير"), sizeNames, size) { tafsir.edit().putFloat("sp", sizes[it]).apply() }
            }
        ).filterNotNull()
    }

    private fun khatmaLine(): String {
        val st = QuranStore.get(this).state
        val k = st.khatma
        return if (k == null || k.finished) L.t("No khatma being tracked", "لا توجد ختمة قيد التتبع")
            else if (k.days > 0) L.t("In ${k.days} days", "في ${L.daysAr(k.days, true)}") else L.t("No set duration", "بلا مدة محددة")
    }

    private fun chooseTafsirTabs() {
        val all = TafsirSources.all
        val off = TafsirSources.disabled(this)
        val checked = BooleanArray(all.size) { all[it].key !in off }
        SheetDialog.Builder(this).setTitle(L.t("Show these tabs", "التبويبات الظاهرة"))
            .setMultiChoiceItems(all.map { it.title }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(L.t("Save", "حفظ")) { _, _ -> all.forEachIndexed { i, s -> TafsirSources.setEnabled(this, s.key, checked[i]) }; refresh() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun azkarOn(): String = AzkarAlertStore(this).let { st -> AzkarAlertStore.ALERTS.filter { st.on(it) }.joinToString(" · ") { it.title.substringBefore(" (") } }
    private fun azkarSummary(): String = azkarOn().ifEmpty { L.t("No azkar reminders", "لا تذكيرات للأذكار") }

    private fun azkarRows(): List<SetItem> {
        val sn = SunnahStore(this)
        val on = listOfNotNull(L.t("Sunnah of the day", "سنة اليوم").takeIf { sn.dailyOn }, L.t("Rawatib", "الرواتب").takeIf { sn.rawatibOn },
            sn.chapterRemindersOn().takeIf { it > 0 }?.let { L.t("$it chapters", "$it من الأبواب") })
        return listOf(
            SetRow(R.drawable.ic_q_bell, L.t("Azkar reminders", "تذكيرات الأذكار"), azkarOn().ifEmpty { L.t("Off", "متوقفة") }) { AzkarReminders.show(this, th) },
            SetRow(R.drawable.ic_q_star, L.t("Sunnah reminders", "تذكيرات السنن"), on.joinToString(" · ").ifEmpty { L.t("Off", "متوقفة") }) { SunnahReminders.show(this, th) { refresh() } },
            SetRow(R.drawable.ic_q_font, L.t("Text size of the cards", "حجم خط البطاقات"), AzkarFonts.sizes[AzkarFonts.sizeIndex(this)].name) {
                choose(L.t("Text size of the cards", "حجم خط البطاقات"), AzkarFonts.sizes.map { it.name }, AzkarFonts.sizeIndex(this)) { AzkarFonts.setSize(this, it) }
            }
        )
    }

    private var storageText = "…"
    private fun refreshStorage() {
        lifecycleScope.launch { storageText = StorageUi.total(this@SettingsActivity); refresh() }
    }

    private fun lastBackup(): String = if (prefs.lastBackupAt <= 0) L.t("No backup yet", "لا توجد نسخة بعد")
        else L.t("Last: ", "آخر نسخة: ") + L.n(java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale(if (L.isAr()) "ar" else "en")).format(java.util.Date(prefs.lastBackupAt)))
    private fun backupSummary(): String = lastBackup() + " · " + L.n(storageText)

    private fun backupRows(): List<SetItem> = listOf(
        SetRow(R.drawable.ic_q_cloud, L.t("Backup and restore", "النسخ الاحتياطي والاستعادة"), lastBackup()) { BackupUi.show(this, prefs) },
        SetRow(R.drawable.ic_q_download, L.t("Storage", "التخزين"), L.n(storageText)) { StorageUi.show(this) { refreshStorage() } },
        SetRow(R.drawable.ic_delete, L.t("Clear data", "مسح البيانات"), L.t("Local progress or the weekly summary", "التقدم المحلي أو ملخص الأسبوع"), chevron = false, danger = true) {
            SheetDialog.Builder(this).setTitle(L.t("Clear data", "مسح البيانات"))
                .setItems(arrayOf(L.t("Clear local progress", "مسح التقدم المحلي"), L.t("Clear weekly summary", "مسح ملخص الأسبوع"))) { _, i ->
                    if (i == 0) confirmClearProgress() else confirmClearWeekly()
                }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
        }
    )

    private fun accountRows(): List<SetItem> {
        val updates = UpdatePrefs(this)
        return listOf(
            if (prefs.isGuest) SetRow(R.drawable.ic_q_cloud, L.t("Connect Google Drive", "ربط Google Drive"), L.t("Keep your books safe and read on another phone", "احفظ كتبك واقرأ على هاتف آخر")) {
                startActivity(com.pdfreader.app.ui.auth.SignInActivity.connect(this))
            } else SetRow(R.drawable.ic_q_user, L.t("Switch user", "تبديل المستخدم"), prefs.currentUser) { switchUser() },
            SetRow(R.drawable.ic_q_book, L.t("Set up my books", "إعداد كتبي"), L.t("Step by step", "خطوة بخطوة")) { startActivity(com.pdfreader.app.ui.setup.BookSetupActivity.intent(this)) },
            SetRow(R.drawable.ic_q_share, L.t("Invite a friend", "دعوة صديق"), L.t("QR code, link or the app file", "رمز QR أو رابط أو ملف التطبيق")) { go(com.pdfreader.app.share.InviteActivity::class.java) },
            SetHead(L.t("Updates", "التحديثات")),
            SetRow(R.drawable.ic_q_update, getString(R.string.upd_title), getString(R.string.upd_menu_summary, com.pdfreader.app.update.UpdateRepository(this).installedName())) { go(com.pdfreader.app.update.UpdateActivity::class.java) },
            SetRow(R.drawable.ic_q_sync, L.t("Look for updates by itself", "البحث عن التحديثات تلقائيًا"), on = updates.autoCheck) { updates.autoCheck = !updates.autoCheck },
            SetRow(R.drawable.ic_q_note, L.t("Error log", "سجل الأخطاء"), L.t("Share it if the app closed", "شاركه إذا توقف التطبيق")) { showErrorLog() }
        )
    }

    /** The last crashes, to share or to clear. */
    private fun showErrorLog() {
        val log = com.pdfreader.app.utils.ErrorLog.read(this)
        val d = SheetDialog.Builder(this).setTitle(L.t("Error log", "سجل الأخطاء"))
        if (log.isBlank()) { d.setMessage(L.t("No errors recorded.", "لا توجد أخطاء مسجلة.")).setPositiveButton(L.t("Close", "إغلاق"), null).show(); return }
        d.setMessage(log.take(3_000))
            .setPositiveButton(L.t("Share", "مشاركة")) { _, _ ->
                startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, log), L.t("Share", "مشاركة")))
            }
            .setNegativeButton(L.t("Clear", "مسح")) { _, _ -> com.pdfreader.app.utils.ErrorLog.clear(this) }
            .show()
    }

    private fun languageName() = when (L.choice()) { L.AR -> "العربية"; L.EN -> "English"; else -> L.t("Follow the phone", "حسب الهاتف") }

    /** Arabic, English, or follow the phone. The whole app restarts in the new language. */
    private fun chooseLanguage() {
        val keys = arrayOf(L.SYSTEM, L.AR, L.EN)
        val names = arrayOf(L.t("Follow the phone", "حسب الهاتف"), "العربية", "English")
        SheetDialog.Builder(this).setTitle(L.t("Language", "اللغة"))
            .setSingleChoiceItems(names, keys.indexOf(L.choice()).coerceAtLeast(0)) { d, i ->
                d.dismiss()
                if (keys[i] != L.choice()) L.set(this, keys[i])
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    /** Reader brightness: 0 = follow the system, otherwise a percentage. */
    private fun brightness(): View {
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
        return row
    }

    /** Signs out of Google as well, so the next person chooses their own account (it used to stay on the old one). */
    private fun switchUser() {
        SheetDialog.Builder(this).setTitle(L.t("Switch user?", "تبديل المستخدم؟"))
            .setMessage(L.t("Booky signs out of this Google account. Your books and progress stay in your Google Drive.", "سيخرج Booky من حساب Google هذا. تبقى كتبك وتقدّمك في Google Drive."))
            .setPositiveButton(L.t("Switch", "تبديل")) { _, _ ->
                val person = com.pdfreader.app.data.sync.DriveAccess.person(this, prefs.currentUser)
                com.pdfreader.app.data.sync.DriveAccess.client(this).signOut().addOnCompleteListener {
                    com.pdfreader.app.sync.FirebaseSyncManager.stopListening()
                    com.pdfreader.app.data.sync.DriveStore(this).forgetFolders()
                    com.pdfreader.app.quran.QuranStore.get(this).park(person)
                    prefs.currentUser = ""
                    startActivity(
                        Intent(this, com.pdfreader.app.ui.auth.SignInActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                }
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── Confirmations ─────────────────────────────────────────────────────────

    private fun confirmClearProgress() {
        lifecycleScope.launch {
            val owner = prefs.currentUser
            val waiting = if (prefs.isGuest) 0 else progressRepo.unsyncedCount(owner)
            val what = L.t("Deletes from this phone the page you reached in every book, the reading time, the finished books, today's pages, the streak and the weekly summary. The books, bookmarks, highlights and the Quran stay.",
                "يحذف من هذا الهاتف الصفحة التي وصلت إليها في كل كتاب، ووقت القراءة، والكتب المنتهية، وصفحات اليوم، والتتابع، وملخص الأسبوع. تبقى الكتب والعلامات والتظليل والقرآن.")
            val after = when {
                prefs.isGuest -> L.t("You are reading without an account, so there is no other copy. This cannot be undone.", "أنت تقرأ بلا حساب، فلا توجد نسخة أخرى، ولا يمكن التراجع.")
                waiting > 0 -> L.t("The copy in your Google Drive stays and comes back with the next sync, but the progress of $waiting books is not in Drive yet and will be lost.",
                    "تبقى النسخة في Google Drive وتعود مع المزامنة التالية، لكن تقدم $waiting من الكتب لم يصل إلى Drive بعد وسيضيع.")
                else -> L.t("The copy in your Google Drive stays, and comes back with the next sync.", "تبقى النسخة في Google Drive، وتعود مع المزامنة التالية.")
            }
            if (isFinishing || isDestroyed) return@launch
            SheetDialog.Builder(this@SettingsActivity).setTitle(L.t("Clear local progress?", "مسح التقدم المحلي؟")).setMessage("$what\n\n$after")
                .setPositiveButton(L.t("Clear", "مسح")) { _, _ -> clearProgress(owner) }
                .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
        }
    }

    private fun clearProgress(owner: String) {
        lifecycleScope.launch {
            val n = runCatching { progressRepo.clearLocalProgress(owner) }.getOrElse {
                Toast.makeText(this@SettingsActivity, L.t("Could not clear the progress", "تعذّر مسح التقدم"), Toast.LENGTH_LONG).show(); return@launch
            }
            prefs.clearReading()
            com.pdfreader.app.widget.ReadingWidget.refresh(this@SettingsActivity)
            Toast.makeText(this@SettingsActivity, L.t("Progress of $n books cleared", "تم مسح تقدم $n من الكتب"), Toast.LENGTH_SHORT).show()
            refresh()
        }
    }

    private fun confirmClearWeekly() {
        SheetDialog.Builder(this).setTitle(L.t("Clear weekly summary?", "مسح ملخص الأسبوع؟"))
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
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
