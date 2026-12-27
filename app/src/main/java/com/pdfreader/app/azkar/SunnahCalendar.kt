package com.pdfreader.app.azkar

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.SheetDialog
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle

/**
 * The month of the Rawatib: a filled day had all of them, a tinted day some. A tap on one of the days that can still be changed
 * opens it on the Sunnah page; an older day only tells what was kept.
 */
internal object SunnahCalendar {

    fun show(ctx: Context, th: QTheme, store: SunnahStore, selected: LocalDate, onPick: (LocalDate) -> Unit) {
        val d = PrayerUi.dp(ctx, 1)
        val today = LocalDate.now()
        val first = YearMonth.from(today.minusDays(SunnahStore.HISTORY_DAYS))
        val last = YearMonth.from(today)
        var month = YearMonth.from(selected)
        val loc = if (L.isAr()) java.util.Locale("ar") else java.util.Locale.ENGLISH
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (L.isAr()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding(14 * d, 14 * d, 14 * d, 18 * d)
            background = rounded(th.bg, 22f, ctx)
        }
        val dialog = SheetDialog.Builder(ctx).setView(box).create()

        fun cell(text: String, color: Int, sp: Float, bold: Boolean) = PrayerUi.text(ctx, text, sp, color, bold).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
        }

        fun draw() {
            box.removeAllViews()
            val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            fun arrow(back: Boolean): TextView {
                val on = if (back) month > first else month < last
                val sign = if (back != L.isAr()) "‹" else "›"
                return cell(sign, th.ink, 28f, false).apply {
                    textDirection = View.TEXT_DIRECTION_LTR
                    contentDescription = if (back) L.t("Month before", "الشهر السابق") else L.t("Month after", "الشهر التالي")
                    alpha = if (on) 1f else 0.25f
                    if (on) setOnClickListener { month = if (back) month.minusMonths(1) else month.plusMonths(1); draw() }
                }
            }
            head.addView(arrow(true), LinearLayout.LayoutParams(48 * d, 44 * d))
            head.addView(cell(month.month.getDisplayName(TextStyle.FULL_STANDALONE, loc) + " " + L.n(month.year.toString()), th.ink, 17f, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(arrow(false), LinearLayout.LayoutParams(48 * d, 44 * d))
            box.addView(head)

            fun week() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            val names = week()
            val sunday = LocalDate.of(2023, 1, 1)
            for (i in 0..6) names.addView(cell(sunday.plusDays(i.toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, loc), th.inkSoft, 11f, false),
                LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(names)

            val lead = month.atDay(1).dayOfWeek.value % 7      // Sunday first
            var row = week()
            var fullDays = 0; var rakaat = 0; var run = 0; var best = 0
            for (i in 0 until lead + month.lengthOfMonth()) {
                if (i % 7 == 0) { row = week(); box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 4 * d }) }
                if (i < lead) { row.addView(View(ctx), LinearLayout.LayoutParams(0, 36 * d, 1f)); continue }
                val day = month.atDay(i - lead + 1)
                val future = day.isAfter(today)
                val n = if (future) 0 else store.rakaat(day)
                val full = !future && store.full(day)
                if (full) { fullDays++; run++; best = maxOf(best, run) } else if (day != today) run = 0
                rakaat += n
                val v = cell(L.n(day.dayOfMonth.toString()), if (full) th.onAccent else th.ink, 14f, day == today)
                val ring = if (day == selected) th.ink else (th.inkSoft and 0x00FFFFFF) or 0x66000000
                v.background = when {
                    full -> accentFill(th.accent, 18f, ctx)
                    n > 0 -> rounded((th.accent and 0x00FFFFFF) or 0x55000000, 18f, ctx, th.accent, 1.2f)
                    store.editable(day) -> rounded(th.surface, 18f, ctx, ring, if (day == selected) 2f else 1f)
                    else -> null
                }
                v.alpha = if (future) 0.3f else 1f
                if (!future) v.setOnClickListener {
                    if (store.editable(day)) { dialog.dismiss(); onPick(day) }
                    else Toast.makeText(ctx, L.t("$n of ${store.goal(day)} rak'ahs. Only the last 7 days can be changed.",
                        "صليت $n من ${store.goal(day)}. يمكن تعديل آخر ٧ أيام فقط."), Toast.LENGTH_SHORT).show()
                }
                val holder = LinearLayout(ctx).apply { gravity = Gravity.CENTER }
                holder.addView(v, LinearLayout.LayoutParams(36 * d, 36 * d))
                row.addView(holder, LinearLayout.LayoutParams(0, 36 * d, 1f))
            }
            while (row.childCount < 7) row.addView(View(ctx), LinearLayout.LayoutParams(0, 36 * d, 1f))

            box.addView(cell(L.t("Full days: $fullDays · Rak'ahs: $rakaat · Best run: $best",
                "أيام مكتملة: $fullDays · الركعات: $rakaat · أطول سلسلة: $best"), th.accent, 13f, true),
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = 14 * d })
        }
        draw()
        dialog.show()
    }
}
