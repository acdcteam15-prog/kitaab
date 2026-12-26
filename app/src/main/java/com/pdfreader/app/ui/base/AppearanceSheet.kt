package com.pdfreader.app.ui.base

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.utils.PreferenceManager
import com.pdfreader.app.utils.ReaderPrefs

/**
 * The one place where the look of the whole app is chosen, in three parts: Theme (light / dark, a theme for the day and
 * one for the night), Accent (the colour of buttons and marks) and Style (corners, background). Used by Settings and the
 * Quran reader menu. A choice is applied at once and the sheet comes back on the same part, so several can be tried in a row.
 */
internal object AppearanceSheet {

    private enum class Part { THEME, ACCENT, STYLE }

    private var part = Part.THEME
    private var forNight = false
    private var scrollY = 0
    private var choosing = false     // ticking which themes take turns

    // set while the screen behind the sheet is being rebuilt
    private var backOn: Class<*>? = null
    private var backAt = 0L

    fun show(act: Activity, @Suppress("UNUSED_PARAMETER") ignored: Boolean = false) {
        part = Part.THEME; scrollY = 0; choosing = false
        forNight = Themes.isNight(act) && PreferenceManager(act).nightTheme.isNotEmpty()
        open(act)
    }

    /** Called by every screen when it is ready: brings the sheet back after a choice rebuilt the screen. */
    fun reopen(act: Activity) {
        if (backOn != act.javaClass) return
        backOn = null
        if (SystemClock.uptimeMillis() - backAt < 3_000 && !act.isFinishing) act.window.decorView.post { if (!act.isFinishing && !act.isDestroyed) open(act) }
    }

    private fun open(act: Activity) = Page(act).show()

    private class Page(private val act: Activity) {
        private val th = QuranThemes.current(act)
        private val d = act.resources.displayMetrics.density
        private val prefs = PreferenceManager(act)
        private val look = ReaderPrefs(act)
        private val dlg = BottomSheetDialog(act)
        private val line = (th.inkSoft and 0x00FFFFFF) or 0x33000000
        private val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        private val scroller = NestedScrollView(act).apply { isVerticalScrollBarEnabled = false }
        private fun dp(v: Int) = (v * d).toInt()

        fun show() {
            val box = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = if (L.isAr()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                setPadding(dp(18), dp(10), dp(18), 0)
                background = GradientDrawable().apply { setColor(th.surface); val r = 26 * d; cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
            }
            box.addView(View(act).apply { background = rounded((th.inkSoft and 0x00FFFFFF) or 0x55000000, 3f, act) },
                LinearLayout.LayoutParams(dp(44), dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(12) })
            val head = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
            head.addView(text(L.t("Appearance", "المظهر"), 19f, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            head.addView(pill(L.t("Surprise me", "فاجئني")) { surprise() })
            box.addView(head)
            box.addView(segments(listOf(L.t("Theme", "السمة"), L.t("Accent", "اللون المميز"), L.t("Style", "الشكل")), part.ordinal) { i ->
                part = Part.values()[i]; scrollY = 0; dlg.dismiss(); open(act)
            }, top(12))
            body.setPadding(0, 0, 0, dp(24))
            when (part) { Part.THEME -> themePart(); Part.ACCENT -> accentPart(); Part.STYLE -> stylePart() }
            scroller.addView(body)
            box.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            TextStyle.apply(box, act)
            dlg.setContentView(box, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (act.resources.displayMetrics.heightPixels * 0.72f).toInt()))
            dlg.setOnShowListener {
                dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
                dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
                dlg.behavior.skipCollapsed = true
                scroller.scrollTo(0, scrollY)
            }
            dlg.show()
        }

        // ── Theme ────────────────────────────────────────────────────────────

        private fun themePart() {
            val daily = DailyTheme.enabled(act)
            val today = DailyTheme.today(act)
            body.addView(toggle(L.t("A new theme every day", "سمة جديدة كل يوم"),
                if (daily) L.t("Today: ", "اليوم: ") + DailyTheme.title(act) + L.t(" · changes at Fajr", " · تتغيّر مع الفجر")
                else L.t("It changes at Fajr, everywhere in Booky", "تتغيّر مع الفجر في كل أنحاء التطبيق"), daily) { on ->
                choosing = false
                set(alarms = true) { DailyTheme.setEnabled(act, on) }
            }, top(14))
            if (daily) {
                body.addView(toggle(L.t("Special days", "المناسبات"), L.t("Friday, Ramadan, the Eids and National Day", "الجمعة ورمضان والعيدان واليوم الوطني"),
                    DailyTheme.specialDays(act)) { on -> set { DailyTheme.setSpecialDays(act, on) } }, top(8))
                body.addView(toggle(L.t("Morning note", "إشعار الصباح"), L.t("A quiet notification at sunrise with the day's theme", "إشعار هادئ عند الشروق بسمة اليوم"),
                    DailyTheme.morningNote(act)) { on -> set(alarms = true) { DailyTheme.setMorningNote(act, on) } }, top(8))
                val count = L.n("${DailyTheme.pool(act).size}")
                val total = L.n("${Themes.all.size}")
                body.addView(choice(if (choosing) L.t("Done", "تم") else L.t("Themes in turn: $count of $total · choose", "السمات المتناوبة: $count من $total · اختر"), false) {
                    choosing = !choosing; scrollY = scroller.scrollY; dlg.dismiss(); open(act)
                }, top(10))
            }
            val modes = listOf("system" to L.t("System", "النظام"), "light" to L.t("Light", "فاتح"), "dark" to L.t("Dark", "داكن"))
            body.addView(label(L.t("Mode", "الوضع")))
            body.addView(segments(modes.map { it.second }, modes.indexOfFirst { it.first == prefs.appearance }.coerceAtLeast(0)) { i ->
                val before = Themes.isNight(act)
                prefs.appearance = modes[i].first
                com.pdfreader.app.widget.WidgetTheme.refreshAll(act)
                // Android rebuilds the screen itself when light and dark really change
                if (Themes.isNight(act) != before) { remember(); dlg.dismiss(); Themes.applyAppearance(act) }
                else { Themes.applyAppearance(act); dlg.dismiss(); open(act) }
            })
            if (!daily) {
                body.addView(label(L.t("Choose for", "اختر لـ")))
                body.addView(segments(listOf(L.t("Day", "النهار"), L.t("Night", "الليل")), if (forNight) 1 else 0) { i ->
                    forNight = i == 1; scrollY = scroller.scrollY; dlg.dismiss(); open(act)
                })
            }
            val night = if (daily) Themes.isNight(act) else forNight
            val chosen = when {
                daily -> today?.key ?: ""
                forNight -> prefs.nightTheme
                else -> Themes.entry(prefs.colorTheme).key
            }
            if (!daily && forNight) body.addView(choice(L.t("Same theme as the day", "نفس سمة النهار"), chosen.isEmpty()) { set { prefs.nightTheme = "" } }, top(12))
            if (daily) body.addView(note(if (choosing) L.t("Tap a theme to take it out of the turns or put it back.", "المس سمة لإخراجها من التناوب أو إعادتها.")
                else L.t("Tap a theme to keep it. The daily change then turns off.", "المس سمة لتثبيتها، فيتوقف التغيير اليومي.")))
            val out = DailyTheme.excluded(act)
            grid(3, Themes.all) { e ->
                val on = if (choosing) e.key !in out else e.key == chosen
                val cell = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true; isFocusable = true; isSelected = on; contentDescription = Themes.label(e)
                    setPadding(dp(4), dp(4), dp(4), dp(6))
                    background = frame(on, 16f)
                    setOnClickListener {
                        when {
                            choosing -> set { DailyTheme.toggle(act, e.key) }
                            daily -> set(alarms = true) { DailyTheme.setEnabled(act, false); prefs.colorTheme = e.key; prefs.nightTheme = "" }
                            !on -> set { if (forNight) prefs.nightTheme = e.key else prefs.colorTheme = e.key }
                        }
                    }
                }
                if (choosing && !on) cell.alpha = 0.4f
                cell.addView(ThemePreview(act, Themes.themed(act, e, night), Corners.scale(act), Themes.pattern(act)),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(128)))
                cell.addView(text((if (choosing && on) "✓ " else "") + Themes.label(e), 12.5f, on).apply { gravity = Gravity.CENTER; maxLines = 1; if (on) setTextColor(th.accent) }, top(5))
                Motion.press(cell)
                cell
            }
        }

        // ── Accent ───────────────────────────────────────────────────────────

        private fun accentPart() {
            body.addView(note(L.t("The colour of buttons, marks and progress. It works with every theme.", "لون الأزرار والعلامات والتقدّم، ويناسب كل السمات.")))
            if (DailyTheme.today(act)?.occasion != null) body.addView(note(L.t("Today is a special day with an accent of its own. Your choice shows from the next day.",
                "اليوم مناسبة لها لونها الخاص، ويظهر اختيارك من الغد.")))
            grid(4, listOf(Themes.Accent("", "From theme", "من السمة", 0)) + Themes.accents) { a ->
                val on = prefs.accentColor == a.key
                val cell = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true; isFocusable = true; isSelected = on; contentDescription = a.label()
                    setPadding(dp(4), dp(10), dp(4), dp(8)); background = frame(on, 16f)
                    setOnClickListener { if (!on) set { prefs.accentColor = a.key } }
                }
                val c = Themes.themed(act, Themes.active(act), Themes.isNight(act), a.key)
                cell.addView(View(act).apply {
                    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                        ThemeColors.get(c, com.pdfreader.app.R.attr.kAccent), ThemeColors.get(c, com.pdfreader.app.R.attr.kAccentDark))).apply { shape = GradientDrawable.OVAL }
                }, LinearLayout.LayoutParams(dp(42), dp(42)))
                cell.addView(text(a.label(), 12f, on).apply { gravity = Gravity.CENTER; maxLines = 1; if (on) setTextColor(th.accent) }, top(6))
                Motion.press(cell)
                cell
            }
        }

        // ── Style ────────────────────────────────────────────────────────────

        private fun stylePart() {
            val corners = listOf(Corners.SQUARE to L.t("Sharp", "حادة"), Corners.SOFT to L.t("Soft", "ناعمة"), Corners.ROUND to L.t("Round", "مستديرة"))
            body.addView(label(L.t("Corners of the cards", "زوايا البطاقات")))
            body.addView(segments(corners.map { it.second }, corners.indexOfFirst { it.first == look.corners }.coerceAtLeast(0)) { i -> set { look.corners = corners[i].first } })
            body.addView(label(L.t("Colour of the pages", "لون الصفحات")))
            body.addView(segments(listOf(L.t("Flat", "لون ثابت"), L.t("Gradient", "تدرّج")), if (look.gradients) 1 else 0) { i -> set { look.gradients = i == 1 } })
            body.addView(label(L.t("Pattern behind the pages", "زخرفة خلف الصفحات")))
            if (DailyTheme.today(act)?.occasion?.pattern != null) body.addView(note(L.t("Today's special look has a pattern of its own.", "لمظهر اليوم زخرفته الخاصة.")))
            grid(4, Backdrop.all) { key ->
                val on = look.pattern == key
                val cell = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    isClickable = true; isFocusable = true; isSelected = on; contentDescription = Backdrop.name(key)
                    setPadding(dp(4), dp(4), dp(4), dp(6)); background = frame(on, 16f)
                    setOnClickListener { if (!on) set { look.pattern = key } }
                }
                cell.addView(ThemePreview(act, Themes.themed(act, Themes.active(act), Themes.isNight(act)), Corners.scale(act), key),
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(104)))
                cell.addView(text(Backdrop.name(key), 12f, on).apply { gravity = Gravity.CENTER; if (on) setTextColor(th.accent) }, top(5))
                Motion.press(cell)
                cell
            }
            body.addView(choice(L.t("Back to the original look", "العودة إلى المظهر الأصلي"), false) { set(alarms = true) {
                DailyTheme.setEnabled(act, false)
                prefs.colorTheme = "booky"; prefs.nightTheme = ""; prefs.accentColor = ""
                look.corners = Corners.SOFT; look.pattern = Backdrop.NONE; look.gradients = false
            } }, top(18))
            body.addView(note(L.t("The look applies to every screen. The Quran page can also have a background of its own, from its menu.",
                "يُطبَّق المظهر على كل الشاشات، ويمكن لصفحة القرآن أن تكون لها خلفية خاصة من قائمتها.")))
        }

        /** Another theme, always different from the one on screen; the rest of the look stays. */
        private fun surprise() {
            if (DailyTheme.enabled(act)) { set { DailyTheme.swap(act) }; return }
            val now = Themes.currentKey(act)
            val e = Themes.all.filter { it.key != now }.random()
            set { if (Themes.isNight(act) && prefs.nightTheme.isNotEmpty()) prefs.nightTheme = e.key else prefs.colorTheme = e.key }
        }

        // ── Applying ─────────────────────────────────────────────────────────

        private fun remember() { backOn = act.javaClass; backAt = SystemClock.uptimeMillis(); scrollY = scroller.scrollY }

        /** Saves a choice. The screen is rebuilt only when it changes what is on screen now. */
        private fun set(alarms: Boolean = false, change: () -> Unit) {
            body.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            val before = Themes.signature(act)
            change()
            if (alarms) com.pdfreader.app.prayer.PrayerScheduler.schedule(act)     // the morning note has an alarm
            com.pdfreader.app.widget.WidgetTheme.refreshAll(act)
            remember()
            dlg.dismiss()
            if (Themes.signature(act) != before) ThemeFade.recreate(act) else { backOn = null; open(act) }
        }

        // ── Building blocks ──────────────────────────────────────────────────

        private fun top(v: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(v) }

        private fun text(s: String, size: Float, bold: Boolean) = TextView(act).apply { text = s; textSize = size; setTextColor(th.ink); typeface = TextStyle.face(act, bold) }
        private fun label(s: String) = text(s, 13f, true).apply { setTextColor(th.inkSoft); setPadding(0, dp(18), 0, dp(8)) }
        private fun note(s: String) = text(s, 13f, false).apply { setTextColor(th.inkSoft); setPadding(0, dp(16), 0, dp(4)) }

        private fun frame(on: Boolean, r: Float): Drawable = GradientDrawable().apply {
            cornerRadius = r * d; setColor(if (on) (th.accent and 0x00FFFFFF) or 0x1F000000 else 0)
            setStroke(if (on) dp(2) else dp(1), if (on) th.accent else line)
        }

        private fun pill(s: String, click: () -> Unit) = text(s, 13f, true).apply {
            setTextColor(th.accent); gravity = Gravity.CENTER; minHeight = dp(40); setPadding(dp(14), 0, dp(14), 0)
            background = GradientDrawable().apply { cornerRadius = 20 * d; setColor((th.accent and 0x00FFFFFF) or 0x1F000000) }
            setOnClickListener { click() }
            Motion.press(this)
        }

        private fun choice(s: String, on: Boolean, click: () -> Unit) = text(s, 14.5f, on).apply {
            gravity = Gravity.CENTER; minHeight = dp(48); background = frame(on, 14f); if (on) setTextColor(th.accent)
            setOnClickListener { if (!on) click() }
        }

        private fun segments(names: List<String>, selected: Int, pick: (Int) -> Unit) = LinearLayout(act).apply {
            background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(th.bg); setStroke(dp(1), line) }
            setPadding(dp(4), dp(4), dp(4), dp(4))
            names.forEachIndexed { i, n ->
                val on = i == selected
                addView(text(n, 14f, on).apply {
                    gravity = Gravity.CENTER; minHeight = dp(40); isSelected = on
                    setTextColor(if (on) th.onAccent else th.ink)
                    if (on) background = accentFill(th.accent, 12f, act)
                    setOnClickListener { if (!on) pick(i) }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        }

        /** A row with a switch: title, one line under it. */
        private fun toggle(title: String, hint: String, on: Boolean, change: (Boolean) -> Unit) = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(56)
            setPadding(dp(14), dp(8), dp(10), dp(8)); background = frame(on, 14f)
            val words = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
            words.addView(text(title, 14.5f, true))
            words.addView(text(hint, 12f, false).apply { setTextColor(th.inkSoft) })
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = SwitchCompat(act).apply {
                isChecked = on; contentDescription = title
                val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
                thumbTintList = ColorStateList(states, intArrayOf(th.accent, th.inkSoft))
                trackTintList = ColorStateList(states, intArrayOf((th.accent and 0x00FFFFFF) or 0x66000000, (th.inkSoft and 0x00FFFFFF) or 0x44000000))
                setOnCheckedChangeListener { _, v -> change(v) }
            }
            addView(sw)
            setOnClickListener { sw.toggle() }
        }

        private fun <T> grid(columns: Int, items: List<T>, cell: (T) -> View) = items.chunked(columns).forEach { group ->
            val row = LinearLayout(act)
            for (i in 0 until columns) row.addView(group.getOrNull(i)?.let(cell) ?: View(act),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
            body.addView(row, top(10))
        }
    }
}
