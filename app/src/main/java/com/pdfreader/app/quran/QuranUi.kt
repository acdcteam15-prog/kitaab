package com.pdfreader.app.quran

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.TextStyle
import com.pdfreader.app.ui.base.ThemeColors

/** Small view helpers for the Quran screens (built in code, using the app's theme colours). */
internal object QuranUi {

    fun dp(ctx: Context, v: Number) = (v.toFloat() * ctx.resources.displayMetrics.density).toInt()
    fun color(ctx: Context, attr: Int) = ThemeColors.get(ctx, attr)

    @Volatile private var quranFont: Typeface? = null
    fun quranTypeface(ctx: Context): Typeface = quranFont ?: (runCatching { ResourcesCompat.getFont(ctx, R.font.amiri_quran) }.getOrNull()
        ?: Typeface.SERIF).also { quranFont = it }

    /** Text in the Quran font; marked so the app-wide font choice never replaces it. */
    fun quranText(ctx: Context, sizeSp: Float): TextView = TextView(ctx).apply {
        typeface = QuranFonts.load(ctx)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color(ctx, R.attr.kTextPrimary))
        setLineSpacing(0f, 1.55f)
        textDirection = View.TEXT_DIRECTION_RTL
        gravity = Gravity.START
        tag = TextStyle.KEEP_FONT
    }

    fun text(ctx: Context, s: CharSequence = "", sizeSp: Float = 15f, bold: Boolean = false, secondary: Boolean = false) =
        TextView(ctx).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color(ctx, if (secondary) R.attr.kTextSecondary else R.attr.kTextPrimary))
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun card(ctx: Context, fillAttr: Int = R.attr.kCardBg, radius: Int = 14, strokeAttr: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(ctx, radius).toFloat()
            setColor(color(ctx, fillAttr))
            strokeAttr?.let { setStroke(dp(ctx, 1.5f), color(ctx, it)) }
        }

    /** A flat round icon button (emoji or symbol). */
    fun iconButton(ctx: Context, label: String, desc: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        contentDescription = desc
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setTextColor(color(ctx, R.attr.kTextPrimary))
        gravity = Gravity.CENTER
        val p = dp(ctx, 10); setPadding(p, p, p, p)
        minWidth = dp(ctx, 44); minHeight = dp(ctx, 44)
        val tv = TypedValue()
        if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) setBackgroundResource(tv.resourceId)
        setOnClickListener { onClick() }
    }

    fun pill(ctx: Context, label: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(color(ctx, R.attr.kTextOnAccent))
        background = GradientDrawable().apply { cornerRadius = dp(ctx, 20).toFloat(); setColor(color(ctx, R.attr.kAccent)) }
        val h = dp(ctx, 14); val v = dp(ctx, 8); setPadding(h, v, h, v)
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    fun numberField(ctx: Context, value: Int) = EditText(ctx).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(value.toString())
        setSelectAllOnFocus(true)
        minEms = 3
        gravity = Gravity.CENTER
    }

    fun vertical(ctx: Context, padDp: Int = 0) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(ctx, padDp); setPadding(p, p, p, p)
    }

    fun horizontal(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, weight: Float = 0f) =
        LinearLayout.LayoutParams(w, h, weight)
}

/** A simple list row: title, optional subtitle and trailing text. */
internal data class QRow(
    val title: CharSequence,
    val subtitle: CharSequence? = null,
    val trailing: CharSequence? = null,
    val quranSubtitle: Boolean = false,
    val onLongClick: (() -> Unit)? = null,
    /** A number shown in a ring before the title. */
    val badge: String? = null,
    /** An ayah shown in its card under the text. */
    val ayah: CharSequence? = null,
    /** A surah: revealed in Mecca (true) or Medina (false), shown as a small label at the end of the row. */
    val meccan: Boolean? = null,
    /** The place where the person is reading now: its number stands on a filled star. */
    val here: Boolean = false,
    val onClick: () -> Unit
)

/** [flat]: rows without a box of their own, for a list that sits inside one card. */
internal class QRowAdapter(private val th: QTheme? = null, private val flat: Boolean = false) : RecyclerView.Adapter<QRowAdapter.VH>() {
    var rows: List<QRow> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(val root: LinearLayout, val title: TextView, val sub: TextView, val qsub: TextView, val trail: TextView, val badge: TextView, val origin: LinearLayout) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val root = QuranUi.horizontal(ctx).apply {
            val p = QuranUi.dp(ctx, 14); setPadding(p, QuranUi.dp(ctx, 12), p, QuranUi.dp(ctx, 12))
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (th != null && flat) {
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                val tv = TypedValue()
                if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
            } else if (th != null) {
                // card rows in the reader's theme
                background = rounded(th.surface, 16f, ctx, (th.inkSoft and 0x00FFFFFF) or 0x22000000, 1f)
                (layoutParams as RecyclerView.LayoutParams).setMargins(QuranUi.dp(ctx, 14), QuranUi.dp(ctx, 4), QuranUi.dp(ctx, 14), QuranUi.dp(ctx, 4))
            } else {
                val tv = TypedValue()
                if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
            }
        }
        val col = QuranUi.vertical(ctx)
        val title = QuranUi.text(ctx, sizeSp = 16f, bold = true)
        val sub = QuranUi.text(ctx, sizeSp = 13f, secondary = true)
        val qsub = QuranUi.quranText(ctx, 18f).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END }
        col.addView(title); col.addView(sub); col.addView(qsub, QuranUi.lp().apply { topMargin = QuranUi.dp(ctx, 6) })
        if (th != null) AyahCard.style(qsub, th)
        val badge = QuranUi.text(ctx, sizeSp = 13f, bold = true).apply {
            gravity = Gravity.CENTER
            if (th != null) {
                setTextColor(th.accent); includeFontPadding = false
            }
        }
        root.addView(badge, QuranUi.lp(QuranUi.dp(ctx, 42), QuranUi.dp(ctx, 42)).apply { marginEnd = QuranUi.dp(ctx, 12) })
        val trail = QuranUi.text(ctx, sizeSp = 13f, secondary = true).apply { setPadding(QuranUi.dp(ctx, 8), 0, 0, 0) }
        if (th != null) {
            title.setTextColor(th.ink); sub.setTextColor(th.inkSoft); qsub.setTextColor(th.ink); trail.setTextColor(th.accent)
            title.textAlignment = View.TEXT_ALIGNMENT_VIEW_START; sub.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        root.addView(col, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(trail)
        val origin = QuranUi.horizontal(ctx).apply { setPadding(QuranUi.dp(ctx, 9), QuranUi.dp(ctx, 4), QuranUi.dp(ctx, 9), QuranUi.dp(ctx, 4)) }
        origin.addView(android.widget.ImageView(ctx), QuranUi.lp(QuranUi.dp(ctx, 14), QuranUi.dp(ctx, 14)).apply { marginEnd = QuranUi.dp(ctx, 5) })
        origin.addView(QuranUi.text(ctx, sizeSp = 12f, bold = true).apply { includeFontPadding = false })
        root.addView(origin, QuranUi.lp(ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = QuranUi.dp(ctx, 8) })
        return VH(root, title, sub, qsub, trail, badge, origin)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val r = rows[position]
        h.title.text = r.title
        val s = r.subtitle
        val q = r.ayah ?: s.takeIf { r.quranSubtitle }
        h.sub.visibility = if (s != null && !r.quranSubtitle) View.VISIBLE else View.GONE
        h.qsub.visibility = if (q != null) View.VISIBLE else View.GONE
        h.qsub.text = q ?: ""
        h.sub.text = if (r.quranSubtitle) "" else s ?: ""
        h.badge.visibility = if (r.badge == null) View.GONE else View.VISIBLE
        h.badge.text = r.badge ?: ""
        if (th != null && r.badge != null) {
            val soft = (th.accent and 0x00FFFFFF) or 0x1F000000
            h.badge.background = StarBadge(if (r.here) th.accent else soft, if (r.here) th.accent else (th.accent and 0x00FFFFFF) or 0x66000000, h.badge.resources.displayMetrics.density)
            h.badge.setTextColor(if (r.here) th.onAccent else th.accent)
        }
        h.origin.visibility = if (r.meccan == null) View.GONE else View.VISIBLE
        if (r.meccan != null) {
            // two colours, so the two kinds can be told apart while scrolling: the accent for Mecca, the soft ink for Medina
            val c = if (th == null) h.title.currentTextColor else if (r.meccan) th.accent else th.ink
            h.origin.background = GradientDrawable().apply {
                cornerRadius = 20f * h.origin.resources.displayMetrics.density
                if (r.meccan) setColor((c and 0x00FFFFFF) or 0x1F000000)
                else setStroke(QuranUi.dp(h.origin.context, 1), (c and 0x00FFFFFF) or 0x40000000)
            }
            (h.origin.getChildAt(0) as android.widget.ImageView).apply { setImageResource(QuranOrigin.icon(r.meccan)); setColorFilter(c) }
            (h.origin.getChildAt(1) as TextView).apply { text = QuranOrigin.name(r.meccan); setTextColor(c) }
        }
        h.trail.text = r.trailing ?: ""
        h.trail.visibility = if (r.trailing == null) View.GONE else View.VISIBLE
        h.root.setOnClickListener { r.onClick() }
        h.root.setOnLongClickListener { r.onLongClick?.invoke(); r.onLongClick != null }
    }

    override fun getItemCount() = rows.size
}


/** The look of the Quran screens: warm "mushaf paper" (default), plain white, or deep night green. */
internal class QTheme(
    val id: String, val name: String,
    val bg: Int, val surface: Int, val ink: Int, val inkSoft: Int, val accent: Int, val banner: Int, val onAccent: Int,
    /** True for the reader's own background (see QuranBackground): drawn as a plain colour, never as the theme's gradient. */
    val custom: Boolean = false
)

/**
 * The Quran and prayer screens do not have a look of their own any more: they read the app's colour theme
 * (Settings > Appearance), so the library, the PDF reader, the Quran and the prayer screens always match.
 */
internal object QuranThemes {
    /** The theme of the Quran reader: the app theme, unless the person chose a background of their own for the Quran (see [QuranBackground]). */
    fun reader(ctx: Context): QTheme = QuranBackground.apply(ctx, current(ctx))

    fun current(ctx: Context): QTheme {
        fun c(attr: Int) = ThemeColors.get(ctx, attr)
        val bg = c(R.attr.kBackground)
        val dark = !ThemeColors.isLight(bg)
        val accent = c(R.attr.kAccentDark)          // the readable accent: deeper by day, lighter by night
        return QTheme(
            id = if (dark) "night" else "light",
            name = if (dark) com.pdfreader.app.ui.base.L.t("Dark", "داكن") else com.pdfreader.app.ui.base.L.t("Light", "فاتح"),
            bg = bg, surface = c(R.attr.kSurface), ink = c(R.attr.kTextPrimary), inkSoft = c(R.attr.kTextSecondary),
            accent = accent, banner = c(R.attr.kSurfaceVariant),
            onAccent = if (ThemeColors.isLight(accent)) 0xFF1A1405.toInt() else 0xFFFFFFFF.toInt()
        )
    }
}

internal fun rounded(color: Int, radiusDp: Float, ctx: Context, strokeColor: Int? = null, strokeDp: Float = 1.2f): GradientDrawable {
    val density = ctx.resources.displayMetrics.density
    val radius = com.pdfreader.app.ui.base.Corners.of(ctx, radiusDp)
    // The theme's own surface / background / card colour becomes the theme's gradient everywhere it is used
    val g = com.pdfreader.app.ui.base.Gradients.fillFor(ctx, color, radius * density) ?: GradientDrawable().apply {
        cornerRadius = radius * density
        setColor(color)
    }
    if (strokeColor != null) g.setStroke((strokeDp * density).toInt(), strokeColor)
    return g
}

/** A filled accent shape: a soft gradient of the accent when gradients are on, a flat colour when off. */
internal fun accentFill(color: Int, radiusDp: Float, ctx: Context): android.graphics.drawable.Drawable =
    if (com.pdfreader.app.ui.base.Gradients.on(ctx)) com.pdfreader.app.ui.base.Gradients.accent(color, com.pdfreader.app.ui.base.Corners.of(ctx, radiusDp) * ctx.resources.displayMetrics.density)
    else rounded(color, radiusDp, ctx)

/** A card background: the surface with a light wash of the accent (gradients on) or the flat surface, with a soft outline. */
internal fun surfaceFill(th: QTheme, radiusDp: Float, ctx: Context, strokeColor: Int?, strokeDp: Float = 1f): android.graphics.drawable.Drawable {
    if (!com.pdfreader.app.ui.base.Gradients.on(ctx)) return rounded(th.surface, radiusDp, ctx, strokeColor, strokeDp)
    return com.pdfreader.app.ui.base.Gradients.surface(th.surface, th.accent, com.pdfreader.app.ui.base.Corners.of(ctx, radiusDp) * ctx.resources.displayMetrics.density).apply {
        if (strokeColor != null) setStroke((strokeDp * ctx.resources.displayMetrics.density).toInt(), strokeColor)
    }
}

/** The page behind a code-built screen. */
internal fun pageFill(th: QTheme, ctx: Context): android.graphics.drawable.Drawable =
    if (th.custom) android.graphics.drawable.ColorDrawable(th.bg)
    else com.pdfreader.app.ui.base.Backdrop.over(ctx,
        if (com.pdfreader.app.ui.base.Gradients.on(ctx)) com.pdfreader.app.ui.base.Gradients.page(th.bg, th.accent)
        else android.graphics.drawable.ColorDrawable(th.bg), th.bg, th.accent)

/** A vector icon button (tinted), 44dp touch target. */
internal fun iconRes(ctx: Context, res: Int, desc: String, tint: Int, sizeDp: Int = 44, onClick: () -> Unit) =
    android.widget.ImageView(ctx).apply {
        setImageResource(res)
        setColorFilter(tint)
        contentDescription = desc
        val p = QuranUi.dp(ctx, (sizeDp - 24) / 2f)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(QuranUi.dp(ctx, sizeDp), QuranUi.dp(ctx, sizeDp))
        val tv = TypedValue()
        if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) setBackgroundResource(tv.resourceId)
        setOnClickListener { onClick() }
    }

/**
 * One row or tile of a sheet. [keepOpen]: the sheet stays on screen after the tap (a switch that updates in place).
 * [selected]: draws a check mark and the accent colour (used by the choice pages).
 */
internal class SheetItem(val icon: Int, val label: String, val value: String? = null, val onClick: () -> Unit) {
    var keepOpen = false
    var selected = false
    /** A font to draw the label in (the font choice rows show each font in itself). */
    var face: Typeface? = null
    fun font(t: Typeface?) = apply { face = t }
    fun keep() = apply { keepOpen = true }
    fun sel(on: Boolean) = apply { selected = on }
}

/** The sheet that is on screen. A new sheet asked for from the same screen replaces its content in place instead of closing it and opening another. */
internal class QuranSheetHost(val ctx: Context, val dlg: com.google.android.material.bottomsheet.BottomSheetDialog, val scroll: ScrollView) {
    var gen = 0
    private var pending: View? = null

    /** Swaps the content with a short fade; the sheet itself never moves, so nothing flickers or overlaps. */
    fun swap(v: View) {
        pending = v; gen++
        scroll.animate().cancel()
        scroll.animate().alpha(0f).setDuration(60).withEndAction {
            pending?.let { scroll.removeAllViews(); scroll.addView(it); scroll.scrollTo(0, 0); pending = null }
            scroll.animate().alpha(1f).setDuration(120).start()
        }.start()
    }
}

private var liveSheet: QuranSheetHost? = null

private fun buildSheetBox(ctx: Context, th: QTheme, title: String, subtitle: String?, items: List<SheetItem>, grid: Boolean, click: (SheetItem) -> Unit): View {
    val d = ctx.resources.displayMetrics.density
    val box = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setPadding((18 * d).toInt(), (10 * d).toInt(), (18 * d).toInt(), (22 * d).toInt())
        background = GradientDrawable().apply {
            setColor(th.surface)
            val r = 26 * d; cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }
    box.addView(View(ctx).apply { background = rounded(th.inkSoft and 0x00FFFFFF or 0x55000000, 3f, ctx) },
        LinearLayout.LayoutParams((44 * d).toInt(), (5 * d).toInt()).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = (12 * d).toInt() })
    box.addView(TextView(ctx).apply { text = title; setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); setTypeface(typeface, Typeface.BOLD) })
    if (subtitle != null) box.addView(TextView(ctx).apply { text = subtitle; setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(0, (2 * d).toInt(), 0, 0) })
    box.addView(View(ctx), LinearLayout.LayoutParams(1, (12 * d).toInt()))

    if (grid) {
        items.chunked(3).forEach { rowItems ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { item ->
                val tile = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                    background = rounded(th.bg, 16f, ctx, th.inkSoft and 0x00FFFFFF or 0x33000000, 1f)
                    setPadding(0, (14 * d).toInt(), 0, (12 * d).toInt())
                    setOnClickListener { click(item) }
                }
                tile.addView(android.widget.ImageView(ctx).apply { setImageResource(item.icon); setColorFilter(th.accent) },
                    LinearLayout.LayoutParams((26 * d).toInt(), (26 * d).toInt()))
                tile.addView(TextView(ctx).apply {
                    text = item.label; setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f); gravity = Gravity.CENTER
                    setPadding((4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), 0)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins((4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt(), (4 * d).toInt()) })
            }
            repeat(3 - rowItems.size) { row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f)) }
            box.addView(row)
        }
    } else {
        items.forEach { item ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (12 * d).toInt(), 0, (12 * d).toInt())
                val tv = TypedValue()
                if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
                setOnClickListener { click(item) }
            }
            if (item.icon != 0) row.addView(android.widget.ImageView(ctx).apply { setImageResource(item.icon); setColorFilter(th.accent) },
                LinearLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt()).apply { marginEnd = (16 * d).toInt() })
            val block = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            block.addView(TextView(ctx).apply {
                text = item.label; setTextColor(if (item.selected) th.accent else th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                if (item.face != null) { typeface = item.face; tag = TextStyle.KEEP_FONT }
                else if (item.selected) setTypeface(typeface, Typeface.BOLD)
            })
            if (!item.value.isNullOrEmpty()) block.addView(TextView(ctx).apply { text = item.value; setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, (2 * d).toInt(), 0, 0) })
            row.addView(block, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (item.selected) row.addView(android.widget.ImageView(ctx).apply { setImageResource(R.drawable.ic_q_check); setColorFilter(th.accent) },
                LinearLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt()).apply { marginStart = (12 * d).toInt() })
            box.addView(row)
        }
    }
    return box
}

/** A tap: run the action; the sheet closes afterwards unless the action showed another sheet in it (or asked to stay open). */
private fun tapSheetItem(host: QuranSheetHost, item: SheetItem) {
    val g = host.gen
    item.onClick()
    if (!item.keepOpen) host.scroll.post { if (host.gen == g && host.dlg.isShowing) host.dlg.dismiss() }
}

/**
 * A rounded bottom sheet. [grid] = tiles of icon + label, 3 per row; otherwise a list of rows.
 * If a sheet is already open on this screen, its content is replaced in place (no closing and re-opening, no flicker).
 */
internal fun showQuranSheet(ctx: Context, th: QTheme, title: String, subtitle: String?, items: List<SheetItem>, grid: Boolean) {
    val live = liveSheet?.takeIf { it.ctx === ctx && it.dlg.isShowing }
    if (live != null) {
        live.swap(buildSheetBox(ctx, th, title, subtitle, items, grid) { tapSheetItem(live, it) })
        return
    }
    val dlg = com.google.android.material.bottomsheet.BottomSheetDialog(ctx)
    val sv = ScrollView(ctx).apply { isFillViewport = false }
    val host = QuranSheetHost(ctx, dlg, sv)
    sv.addView(buildSheetBox(ctx, th, title, subtitle, items, grid) { tapSheetItem(host, it) })
    dlg.setContentView(sv)
    dlg.setOnShowListener {
        dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
        dlg.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.skipCollapsed = true
    }
    dlg.setOnDismissListener { if (liveSheet === host) liveSheet = null }
    liveSheet = host
    dlg.show()
}

/**
 * A short list of choices shown inside the open sheet (no new pop-up). Tapping one calls [onPick]; [onBack] is the "Back" row.
 * [current] is the index to tick (or -1).
 */
internal fun showQuranChoices(ctx: Context, th: QTheme, title: String, subtitle: String?, labels: List<String>, current: Int,
                              onPick: (Int) -> Unit, onBack: () -> Unit) {
    val items = ArrayList<SheetItem>()
    labels.forEachIndexed { i, l -> items += SheetItem(0, l, null) { onPick(i) }.sel(i == current).keep() }
    items += SheetItem(R.drawable.ic_q_back, com.pdfreader.app.ui.base.L.t("Back", "رجوع"), null) { onBack() }.keep()
    showQuranSheet(ctx, th, title, subtitle, items, grid = false)
}
