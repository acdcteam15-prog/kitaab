package com.pdfreader.app.quran

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.ThemeColors

/**
 * A background for the Quran reader of its own, so the app theme (library, PDF reader, prayer screens) stays as it is.
 * The choice is a ready colour or any colour typed as a hex code, made lighter or darker with a slider; the text colours
 * follow it automatically (dark on a light page, light on a dark page) unless the person turns that off.
 */
internal object QuranBackground {
    class Preset(val id: String, val en: String, val ar: String, val color: Int)

    val presets = listOf(
        Preset("paper", "Paper", "ورقي", 0xFFFBF8F1.toInt()),
        Preset("cream", "Cream", "كريمي", 0xFFF5ECD7.toInt()),
        Preset("sepia", "Sepia", "بني فاتح", 0xFFE8D8B8.toInt()),
        Preset("mint", "Mint", "نعناعي", 0xFFE3F0E3.toInt()),
        Preset("sky", "Sky", "سماوي", 0xFFE1EBF5.toInt()),
        Preset("green", "Deep green", "أخضر داكن", 0xFF173A2C.toInt()),
        Preset("navy", "Night blue", "أزرق ليلي", 0xFF14213D.toInt()),
        Preset("dark", "Dark grey", "رمادي داكن", 0xFF222222.toInt()),
        Preset("black", "Black", "أسود", 0xFF000000.toInt())
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("quran_ui", Context.MODE_PRIVATE)

    /** "theme" (the app theme), or "color" (the colour below). */
    private fun mode(ctx: Context) = prefs(ctx).getString("bg_mode", "theme") ?: "theme"
    private fun base(ctx: Context) = prefs(ctx).getInt("bg_color", presets[0].color)
    private fun tint(ctx: Context) = prefs(ctx).getInt("bg_tint", 0)          // -50 (darker) .. 50 (lighter)
    private fun auto(ctx: Context) = prefs(ctx).getBoolean("bg_auto", true)

    fun active(ctx: Context) = mode(ctx) == "color"

    fun summary(ctx: Context): String {
        if (!active(ctx)) return L.t("Same as the app theme", "مثل مظهر التطبيق")
        val p = presets.firstOrNull { it.color == base(ctx) }
        return if (p != null) L.t(p.en, p.ar) else L.t("Custom colour", "لون مخصص")
    }

    /** [color] made lighter (positive [t]) or darker (negative), in percent. */
    fun tinted(color: Int, t: Int): Int =
        if (t >= 0) ColorUtils.blendARGB(color, Color.WHITE, t / 100f) else ColorUtils.blendARGB(color, Color.BLACK, -t / 100f)

    /** The theme the reader draws with: [th] itself, or one built on the chosen background. */
    fun apply(ctx: Context, th: QTheme): QTheme {
        if (!active(ctx)) return th
        return build(th, tinted(base(ctx), tint(ctx)), auto(ctx))
    }

    private fun build(th: QTheme, bg: Int, autoText: Boolean): QTheme {
        val light = ThemeColors.isLight(bg)
        val ink = if (autoText) (if (light) 0xFF1E1A14.toInt() else 0xFFEFEAE0.toInt()) else th.ink
        val soft = if (autoText) ColorUtils.blendARGB(ink, bg, 0.38f) else th.inkSoft
        var accent = th.accent
        if (ColorUtils.calculateContrast(accent, bg) < 3.0) accent = if (light) 0xFF1B6B4A.toInt() else 0xFFE5C06A.toInt()
        return QTheme(
            id = if (light) "light" else "night", name = L.t("Own background", "خلفية خاصة"), custom = true,
            bg = bg, surface = ColorUtils.blendARGB(bg, ink, 0.07f), ink = ink, inkSoft = soft, accent = accent,
            banner = ColorUtils.blendARGB(bg, ink, 0.12f),
            onAccent = if (ThemeColors.isLight(accent)) 0xFF1A1405.toInt() else 0xFFFFFFFF.toInt()
        )
    }

    private fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)

    /** The picker. Nothing is saved until "Apply"; [changed] runs after it so the reader can redraw. */
    fun show(activity: Activity, th: QTheme, changed: () -> Unit) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        var useColor = active(activity)
        var color = base(activity)
        var tintV = tint(activity)
        var autoText = auto(activity)

        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val preview = TextView(activity).apply {
            text = QuranData.BASMALA + "  ﴿١﴾"; typeface = QuranFonts.load(activity); tag = com.pdfreader.app.ui.base.TextStyle.KEEP_FONT
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f); gravity = Gravity.CENTER; setPadding(dp(12), dp(18), dp(12), dp(18))
            textDirection = View.TEXT_DIRECTION_RTL
        }
        val hexField = EditText(activity).apply {
            hint = "#RRGGBB"; setSingleLine(); textDirection = View.TEXT_DIRECTION_LTR; setTextColor(th.ink); setHintTextColor(th.inkSoft)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val tintBar = SeekBar(activity).apply { max = 100; progress = tintV + 50 }
        val swatches = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        var updatingHex = false

        fun shown(): Int = if (useColor) tinted(color, tintV) else th.bg
        fun refresh() {
            val bg = shown()
            val p = if (useColor) build(th, bg, autoText) else th
            preview.setTextColor(p.ink)
            preview.background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(bg); setStroke(dp(1), p.inkSoft and 0x00FFFFFF or 0x55000000) }
            for (i in 0 until swatches.childCount) {
                val v = swatches.getChildAt(i)
                val sel = if (i == 0) !useColor else useColor && presets[i - 1].color == color
                v.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (i == 0) th.bg else presets[i - 1].color)
                    setStroke(dp(if (sel) 3 else 1), if (sel) th.accent else (th.inkSoft and 0x00FFFFFF or 0x66000000))
                }
            }
            updatingHex = true; hexField.setText(if (useColor) hex(color) else ""); updatingHex = false
        }
        fun swatch(label: String, onTap: () -> Unit) = TextView(activity).apply {
            text = label; gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setTextColor(th.inkSoft)
            setOnClickListener { onTap(); refresh() }
        }
        swatches.addView(swatch("") { useColor = false }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        for (p in presets) swatches.addView(swatch("") { useColor = true; color = p.color }, LinearLayout.LayoutParams(dp(46), dp(46)).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        // the first swatch is the app theme: a small label under the row says so

        fun label(t: String) = TextView(activity).apply {
            text = t; setTextColor(th.accent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); typeface = com.pdfreader.app.ui.base.TextStyle.face(context, true); setPadding(0, dp(12), 0, dp(4))
        }
        box.addView(preview)
        box.addView(label(L.t("Colour", "اللون")))
        box.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; layoutDirection = View.LAYOUT_DIRECTION_RTL; addView(swatches) })
        box.addView(TextView(activity).apply {
            text = L.t("First circle: the app theme. Then paper, cream, sepia, mint, sky, deep green, night blue, dark grey, black.",
                "الدائرة الأولى: مظهر التطبيق. ثم ورقي، كريمي، بني فاتح، نعناعي، سماوي، أخضر داكن، أزرق ليلي، رمادي داكن، أسود.")
            setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setPadding(0, dp(2), 0, 0)
        })
        box.addView(label(L.t("Any colour (hex code)", "أي لون (رمز hex)")))
        box.addView(hexField)
        hexField.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                if (updatingHex) return
                val t = s.toString().trim().let { if (it.startsWith("#")) it else "#$it" }
                if (t.length == 7) runCatching { Color.parseColor(t) }.onSuccess {
                    useColor = true; color = it or 0xFF000000.toInt()
                    val bg = tinted(color, tintV); val p = build(th, bg, autoText)
                    preview.setTextColor(p.ink)
                    preview.background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(bg); setStroke(dp(1), p.inkSoft and 0x00FFFFFF or 0x55000000) }
                }
            }
        })
        box.addView(label(L.t("Darker  ←  →  Lighter", "أغمق  ←  →  أفتح")))
        box.addView(tintBar)
        tintBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) { tintV = p - 50; refresh() } }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        box.addView(CheckBox(activity).apply {
            text = L.t("Text colour follows the background", "لون النص يتبع الخلفية"); isChecked = autoText
            setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setOnCheckedChangeListener { _, b -> autoText = b; refresh() }
        })
        refresh()

        com.pdfreader.app.ui.base.SheetDialog.Builder(activity).setTitle(L.t("Quran background", "خلفية المصحف"))
            .setView(android.widget.ScrollView(activity).apply { addView(box) })
            .setPositiveButton(L.t("Apply", "تطبيق")) { _, _ ->
                prefs(activity).edit().putString("bg_mode", if (useColor) "color" else "theme").putInt("bg_color", color)
                    .putInt("bg_tint", tintV).putBoolean("bg_auto", autoText).apply()
                changed()
            }
            .setNeutralButton(L.t("App theme", "مظهر التطبيق")) { _, _ ->
                prefs(activity).edit().putString("bg_mode", "theme").apply(); changed()
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }
}
