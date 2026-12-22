package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranSearchUi
import com.pdfreader.app.quran.QuranUi
import com.pdfreader.app.quran.iconRes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded

/** Shared look of the prayer screens: the reader's theme (paper / white / night), gold accent, right-to-left. */
internal object PrayerUi {
    fun ar(s: String) = if (!com.pdfreader.app.ui.base.L.isAr()) s else s.map { if (it in '0'..'9') '٠' + (it - '0') else it }.joinToString("")
    fun dp(ctx: Context, v: Number) = QuranUi.dp(ctx, v)

    /** Window colours and status-bar icons from the theme, so the bars blend with the screen. */
    fun themeWindow(a: Activity, th: QTheme) {
        a.window.setBackgroundDrawable(com.pdfreader.app.quran.pageFill(th, a))
        a.window.statusBarColor = if (com.pdfreader.app.ui.base.Gradients.on(a)) com.pdfreader.app.ui.base.Gradients.pageColors(th.bg, th.accent).first() else th.bg
        a.window.navigationBarColor = if (com.pdfreader.app.ui.base.Gradients.on(a)) com.pdfreader.app.ui.base.Gradients.pageColors(th.bg, th.accent).last() else th.bg
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
            isAppearanceLightStatusBars = th.id != "night"; isAppearanceLightNavigationBars = th.id != "night"
        }
    }

    fun text(ctx: Context, s: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply {
        text = s; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    }

    fun root(ctx: Context, th: QTheme) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; background = com.pdfreader.app.quran.pageFill(th, ctx)
    }

    fun topBar(ctx: Context, th: QTheme, title: String, onBack: (() -> Unit)?, vararg actions: View): LinearLayout {
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6))
        }
        // the main pages have the bar at the foot instead of a back arrow
        if (onBack != null) bar.addView(iconRes(ctx, com.pdfreader.app.R.drawable.ic_q_back, L.t("Back", "رجوع"), th.ink) { onBack() })
        bar.addView(text(ctx, title, if (onBack == null) 22f else 19f, th.ink, true).apply { setPaddingRelative(dp(ctx, if (onBack == null) 14 else 6), 0, dp(ctx, 6), 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.forEach { bar.addView(it) }
        return bar
    }

    fun card(ctx: Context, th: QTheme, padDp: Int = 16, radius: Float = 20f): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
        background = com.pdfreader.app.quran.surfaceFill(th, radius, ctx, if (com.pdfreader.app.ui.base.Gradients.on(ctx)) (th.inkSoft and 0x00FFFFFF) or 0x22000000 else null, 1f)
        setPadding(dp(ctx, padDp), dp(ctx, padDp), dp(ctx, padDp), dp(ctx, padDp))
    }

    fun section(ctx: Context, th: QTheme, title: String) = text(ctx, title, 13f, th.accent, true).apply {
        setPadding(dp(ctx, 6), dp(ctx, 18), dp(ctx, 6), dp(ctx, 6))
    }

    /** One settings row: title with its current value in small grey text under it. */
    fun row(ctx: Context, th: QTheme, title: String, value: String?, onClick: () -> Unit): View {
        val r = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(ctx, 4), dp(ctx, 13), dp(ctx, 4), dp(ctx, 13))
            val tv = TypedValue()
            if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
            setOnClickListener { onClick() }
        }
        val block = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        block.addView(text(ctx, title, 15.5f, th.ink))
        if (!value.isNullOrEmpty()) block.addView(text(ctx, value, 12f, th.inkSoft).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(ctx, 2), 0, 0) })
        r.addView(block, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return r
    }

    fun divider(ctx: Context, th: QTheme) = View(ctx).apply { setBackgroundColor((th.inkSoft and 0x00FFFFFF) or 0x22000000) }

    fun pill(ctx: Context, th: QTheme, label: String, filled: Boolean, onClick: () -> Unit) = TextView(ctx).apply {
        text = label; gravity = Gravity.CENTER; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(if (filled) th.onAccent else th.ink)
        background = if (filled) accentFill(th.accent, 22f, ctx) else rounded(th.bg, 22f, ctx, (th.inkSoft and 0x00FFFFFF) or 0x44000000, 1f)
        setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10))
        setOnClickListener { onClick() }
    }

    /** Bottom sheet: search any listed city (Arabic or English name). */
    fun citySheet(ctx: Context, th: QTheme, onPick: (PrayerCity) -> Unit) {
        lateinit var dlg: com.google.android.material.bottomsheet.BottomSheetDialog
        var list: List<PrayerCity> = PrayerCities.all
        val rv = RecyclerView(ctx).apply { layoutManager = LinearLayoutManager(ctx); layoutDirection = View.LAYOUT_DIRECTION_RTL; clipToPadding = false; setPadding(dp(ctx, 12), 0, dp(ctx, 12), dp(ctx, 12)) }
        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = list.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
                    setPadding(dp(ctx, 8), dp(ctx, 11), dp(ctx, 8), dp(ctx, 11))
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    val tv = TypedValue()
                    if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
                    addView(text(ctx, "", 16f, th.ink).apply { tag = "ar" })
                    addView(text(ctx, "", 12f, th.inkSoft).apply { tag = "en" })
                }
                return object : RecyclerView.ViewHolder(row) {}
            }
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
                val c = list[position]
                h.itemView.findViewWithTag<TextView>("ar").text = c.label
                h.itemView.findViewWithTag<TextView>("en").text = if (com.pdfreader.app.ui.base.L.isAr()) c.en else c.ar
                h.itemView.setOnClickListener { dlg.dismiss(); onPick(c) }
            }
        }
        rv.adapter = adapter
        val input = EditText(ctx).apply {
            hint = L.t("Search for a city", "ابحث عن مدينة")
            setHintTextColor((th.inkSoft and 0x00FFFFFF) or 0xAA000000.toInt()); setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isSingleLine = true; layoutDirection = View.LAYOUT_DIRECTION_RTL; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            background = rounded(th.bg, 16f, ctx, (th.inkSoft and 0x00FFFFFF) or 0x44000000, 1f)
            setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { list = PrayerCities.search(s?.toString() ?: ""); adapter.notifyDataSetChanged() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(text(ctx, L.t("Choose a city", "اختر المدينة"), 19f, th.ink, true).apply { setPadding(dp(ctx, 20), dp(ctx, 6), dp(ctx, 20), dp(ctx, 10)) })
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(ctx, 16), 0, dp(ctx, 16), dp(ctx, 8)) })
            addView(rv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        dlg = QuranSearchUi.sheet(ctx, th, body, full = true)
        dlg.show()
    }
}
