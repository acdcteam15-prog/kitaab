package com.pdfreader.app.ui.base

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.pdfreader.app.R
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.utils.PreferenceManager

/**
 * The one place where the look of the whole app is chosen: light / dark / follow the phone, and the colour
 * palette. Used by Settings, the Quran reader menu and the library menu, so every screen changes together.
 */
internal object AppearanceSheet {

    fun show(act: Activity, @Suppress("UNUSED_PARAMETER") ignored: Boolean = false) {
        val arabic = L.isAr()
        val th = QuranThemes.current(act)
        val d = act.resources.displayMetrics.density
        val dlg = BottomSheetDialog(act)
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (arabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding((18 * d).toInt(), (10 * d).toInt(), (18 * d).toInt(), (24 * d).toInt())
            background = GradientDrawable().apply {
                setColor(th.surface)
                val r = 26 * d; cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        box.addView(View(act).apply { background = rounded((th.inkSoft and 0x00FFFFFF) or 0x55000000, 3f, act) },
            LinearLayout.LayoutParams((44 * d).toInt(), (5 * d).toInt()).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = (12 * d).toInt() })
        box.addView(TextView(act).apply {
            text = if (arabic) "المظهر" else "Appearance"
            setTextColor(th.ink); textSize = 19f; setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(content(act, arabic) { dlg.dismiss() })
        dlg.setContentView(ScrollView(act).apply { addView(box) })
        dlg.setOnShowListener {
            dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
            dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dlg.behavior.skipCollapsed = true
        }
        dlg.show()
    }

    /** The mode chips and the colour swatches. [closeSheet] is called before the screen is rebuilt in the new colours. */
    fun content(act: Activity, @Suppress("UNUSED_PARAMETER") ignored: Boolean, closeSheet: () -> Unit): LinearLayout {
        val arabic = L.isAr()
        val th = QuranThemes.current(act)
        val d = act.resources.displayMetrics.density
        val prefs = PreferenceManager(act)
        fun dp(v: Int) = (v * d).toInt()
        val strokeSoft = (th.inkSoft and 0x00FFFFFF) or 0x33000000

        val root = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        fun label(t: String) = TextView(act).apply {
            text = t; setTextColor(th.inkSoft); textSize = 12f; setTypeface(typeface, Typeface.BOLD)
            letterSpacing = 0.06f; setPadding(0, dp(16), 0, dp(8))
        }

        // ── Mode: system / light / dark ──────────────────────────────────────────────
        root.addView(label(if (arabic) "الوضع" else "MODE"))
        val seg = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(th.bg, 16f, act, strokeSoft, 1f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val modes = listOf(
            "system" to (if (arabic) "النظام" else "System"),
            "light" to (if (arabic) "فاتح" else "Light"),
            "dark" to (if (arabic) "داكن" else "Dark")
        )
        for ((key, name) in modes) {
            val selected = prefs.appearance == key
            seg.addView(TextView(act).apply {
                text = name; gravity = Gravity.CENTER; textSize = 14f
                setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) th.onAccent else th.ink)
                if (selected) background = accentFill(th.accent, 12f, act)
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    if (prefs.appearance != key) {
                        prefs.appearance = key
                        com.pdfreader.app.widget.WidgetTheme.refreshAll(act)
                        closeSheet()
                        Themes.applyAppearance(act)      // rebuilds the open screens in the new mode
                    }
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(seg)

        // ── Colour palette ───────────────────────────────────────────────────────────
        root.addView(label(if (arabic) "اللون" else "COLOUR"))
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        val selectedKey = Themes.currentKey(act)
        for (e in Themes.all) {
            val preview = ContextThemeWrapper(act, R.style.Theme_PDFReader)
            if (e.overlay != 0) preview.theme.applyStyle(e.overlay, true)
            fun c(attr: Int) = ThemeColors.get(preview, attr)
            val chosen = e.key == selectedKey
            val card = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(10), dp(10), dp(10), dp(8))
                background = rounded(c(R.attr.kBackground), 14f, act, if (chosen) th.accent else strokeSoft, if (chosen) 2.5f else 1f)
                isClickable = true; isFocusable = true
                contentDescription = Themes.label(e)
                setOnClickListener {
                    if (!chosen) {
                        prefs.colorTheme = e.key
                        com.pdfreader.app.widget.WidgetTheme.refreshAll(act)
                        closeSheet()
                        act.recreate()
                    }
                }
            }
            val dots = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (attr in intArrayOf(R.attr.kSurface, R.attr.kBrand, R.attr.kAccent)) {
                dots.addView(View(act).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(c(attr)); setStroke(dp(1), c(R.attr.kDivider))
                    }
                }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginStart = dp(2); marginEnd = dp(2) })
            }
            card.addView(dots)
            card.addView(TextView(act).apply {
                text = Themes.label(e); textSize = 12f; setTextColor(c(R.attr.kTextPrimary)); setPadding(0, dp(6), 0, 0)
            })
            row.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(10); marginStart = dp(2) })
        }
        root.addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        })
        // ── Gradient or flat colours ─────────────────────────────────────────────────
        root.addView(label(if (arabic) "التدرّج" else "GRADIENT"))
        val gseg = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(th.bg, 16f, act, strokeSoft, 1f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val gradOn = com.pdfreader.app.utils.ReaderPrefs(act).gradients
        for ((value, name) in listOf(true to (if (arabic) "تدرّج واضح" else "Gradient"), false to (if (arabic) "لون ثابت" else "Flat colour"))) {
            val selected = gradOn == value
            gseg.addView(TextView(act).apply {
                text = name; gravity = Gravity.CENTER; textSize = 14f
                setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) th.onAccent else th.ink)
                if (selected) background = com.pdfreader.app.quran.accentFill(th.accent, 12f, act)
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener {
                    if (gradOn != value) {
                        com.pdfreader.app.utils.ReaderPrefs(act).gradients = value
                        com.pdfreader.app.widget.WidgetTheme.refreshAll(act)
                        closeSheet()
                        act.recreate()
                    }
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(gseg)
        root.addView(TextView(act).apply {
            text = if (arabic) "اللون والوضع يطبَّقان على كل الشاشات: المكتبة وقارئ PDF والقرآن ومواقيت الصلاة."
            else "The mode and colour apply to every screen: library, PDF reader, Quran and prayer times."
            setTextColor(th.inkSoft); textSize = 12f; setPadding(0, dp(14), 0, 0)
        })
        return root
    }
}
