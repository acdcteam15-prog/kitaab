package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/** One search hit as the results sheet shows it: the surah is a clear chip, the ayah number and page are small, then the ayah. */
internal class SearchHit(val surah: String, val ayah: Int, val page: Int, val text: CharSequence, val onClick: () -> Unit)

/**
 * The search box and the results list, as dark bottom sheets in the reader's theme, right-to-left.
 * Kept free of the reader's state: the reader passes what to do.
 */
internal object QuranSearchUi {

    internal fun sheet(ctx: Context, th: QTheme, content: View, full: Boolean): BottomSheetDialog {
        val d = ctx.resources.displayMetrics.density
        val dlg = BottomSheetDialog(ctx)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = GradientDrawable().apply {
                setColor(th.surface)
                val r = 26 * d; cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            addView(View(ctx).apply { background = rounded((th.inkSoft and 0x00FFFFFF) or 0x55000000, 3f, ctx) },
                LinearLayout.LayoutParams((44 * d).toInt(), (5 * d).toInt()).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = (10 * d).toInt(); bottomMargin = (6 * d).toInt() })
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (full) 0 else ViewGroup.LayoutParams.WRAP_CONTENT, if (full) 1f else 0f))
        }
        dlg.setContentView(box, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (full) (ctx.resources.displayMetrics.heightPixels * 0.86f).toInt() else ViewGroup.LayoutParams.WRAP_CONTENT))
        dlg.setOnShowListener {
            dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
            dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dlg.behavior.skipCollapsed = true
        }
        return dlg
    }

    private fun chip(ctx: Context, th: QTheme, label: String, filled: Boolean, onClick: () -> Unit): TextView {
        val d = ctx.resources.displayMetrics.density
        return TextView(ctx).apply {
            text = label; gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(if (filled) th.onAccent else th.ink)
            background = if (filled) accentFill(th.accent, 22f, ctx) else rounded(th.bg, 22f, ctx, (th.inkSoft and 0x00FFFFFF) or 0x44000000, 1f)
            setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
            setOnClickListener { onClick() }
        }
    }

    /** Search words, or go to a reference. Only a short grey hint; the field itself is clean. */
    fun showSearch(ctx: Context, th: QTheme, initial: String, whole: Boolean, onGo: (String, Boolean) -> Unit, onSurahs: () -> Unit, onJuz: () -> Unit) {
        val d = ctx.resources.displayMetrics.density
        lateinit var dlg: BottomSheetDialog
        val wholeWord = false   // the whole-word option was removed
        val input = EditText(ctx).apply {
            hint = L.t("Search or go to", "ابحث أو انتقل")
            setHintTextColor((th.inkSoft and 0x00FFFFFF) or 0xAA000000.toInt())
            setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            background = rounded(th.bg, 16f, ctx, (th.inkSoft and 0x00FFFFFF) or 0x44000000, 1f)
            setPadding((16 * d).toInt(), (13 * d).toInt(), (16 * d).toInt(), (13 * d).toInt())
            setText(initial); setSelectAllOnFocus(true)
        }
        fun go() {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return
            dlg.dismiss(); onGo(q, wholeWord)
        }
        val chips = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(chip(ctx, th, L.t("Surahs", "السور"), false) { dlg.dismiss(); onSurahs() })
            addView(chip(ctx, th, L.t("Juz", "الأجزاء"), false) { dlg.dismiss(); onJuz() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = (8 * d).toInt() })
        }
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), (22 * d).toInt())
            addView(TextView(ctx).apply { text = L.t("Search and go to", "بحث وانتقال"); setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); setTypeface(typeface, Typeface.BOLD); textAlignment = View.TEXT_ALIGNMENT_VIEW_START })
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (14 * d).toInt() })
            addView(TextView(ctx).apply {
                text = L.t("Example: Baqarah 255 · 2:255 · Yasin · page 50", "مثال: البقرة ٢٥٥ · ٢:٢٥٥ · يس · صفحة ٥٠")
                setTextColor((th.inkSoft and 0x00FFFFFF) or 0xAA000000.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                setPadding((4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), 0)
            })
            addView(chips, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (14 * d).toInt() })
            addView(chip(ctx, th, L.t("Search", "بحث"), true) { go() }.apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); setTypeface(typeface, Typeface.BOLD) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (16 * d).toInt() })
        }
        dlg = sheet(ctx, th, body, full = false)
        input.setOnEditorActionListener { _, _, _ -> go(); true }
        dlg.setOnShowListener {
            dlg.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
            dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            dlg.behavior.skipCollapsed = true
            input.requestFocus()
            dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dlg.show()
    }

    /** Results: a card per ayah. The surah name is a bold gold chip, apart from the ayah number and the page; the ayah text is in the Quran font. */
    fun showResults(ctx: Context, th: QTheme, query: String, hits: List<SearchHit>, more: Boolean, onHighlight: () -> Unit, onNew: () -> Unit) {
        val d = ctx.resources.displayMetrics.density
        val ar = QuranIndex::toArabicDigits
        lateinit var dlg: BottomSheetDialog
        val list = RecyclerView(ctx).apply {
            layoutManager = LinearLayoutManager(ctx)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            clipToPadding = false
            setPadding((14 * d).toInt(), (4 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = hits.size
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val card = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
                        background = rounded(th.bg, 16f, ctx, (th.inkSoft and 0x00FFFFFF) or 0x2A000000, 1f)
                        setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (8 * d).toInt() }
                    }
                    val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
                    val chipTv = TextView(ctx).apply {
                        setTextColor(th.onAccent); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f); setTypeface(typeface, Typeface.BOLD)
                        background = accentFill(th.accent, 12f, ctx)
                        setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt())
                        tag = "chip"
                    }
                    val meta = TextView(ctx).apply {
                        setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); tag = "meta"
                        setPaddingRelative((10 * d).toInt(), 0, 0, 0)
                    }
                    head.addView(chipTv); head.addView(meta)
                    val body = QuranUi.quranText(ctx, 22f).apply { tag = "body"; setTextColor(th.ink); setPadding(0, (12 * d).toInt(), 0, 0); setLineSpacing(0f, 1.3f); textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
                    AyahCard.style(body, th)
                    card.addView(head); card.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (10 * d).toInt() })
                    return object : RecyclerView.ViewHolder(card) {}
                }
                override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
                    val hit = hits[position]
                    h.itemView.findViewWithTag<TextView>("chip").text = hit.surah
                    h.itemView.findViewWithTag<TextView>("meta").text = L.t("Ayah ${hit.ayah}  ·  p. ${hit.page}", "آية ${ar(hit.ayah)}  ·  ص ${ar(hit.page)}")
                    h.itemView.findViewWithTag<TextView>("body").text = hit.text
                    h.itemView.setOnClickListener { dlg.dismiss(); hit.onClick() }
                }
            }
        }
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding((20 * d).toInt(), (6 * d).toInt(), (20 * d).toInt(), (10 * d).toInt())
            addView(TextView(ctx).apply {
                text = "«$query»"; setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f); setTypeface(typeface, Typeface.BOLD)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            })
            addView(TextView(ctx).apply {
                text = L.t("${hits.size}${if (more) "+" else ""} ayat", if (more) "${hits.size}+ آية" else L.ayatAr(hits.size)); setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            })
        }
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
            addView(chip(ctx, th, L.t("Highlight in the Mushaf", "تمييز في المصحف"), true) { dlg.dismiss(); onHighlight() }.apply { setTypeface(typeface, Typeface.BOLD) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(chip(ctx, th, L.t("New search", "بحث جديد"), false) { dlg.dismiss(); onNew() },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (10 * d).toInt() })
        }
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(header)
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(footer)
        }
        dlg = sheet(ctx, th, body, full = true)
        dlg.show()
    }
}
