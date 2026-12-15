package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.BaseActivity
import java.time.LocalDate

/** The whole month's table: one row per day, the six times, today highlighted; month by month. */
class PrayerMonthActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var store: PrayerStore
    private var month: LocalDate = LocalDate.now().withDayOfMonth(1)
    private lateinit var title: TextView
    private lateinit var table: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        store = PrayerStore(this)
        PrayerUi.themeWindow(this, th)
        month = LocalDate.now(store.setup().zone).withDayOfMonth(1)
        val root = PrayerUi.root(this, th)
        root.addView(PrayerUi.topBar(this, th, L.t("Month table", "جدول الشهر"), { finish() }))
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        fun arrow(label: String, onClick: () -> Unit) = PrayerUi.text(this, label, 30f, th.ink).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; minWidth = PrayerUi.dp(context, 56); minHeight = PrayerUi.dp(context, 48); setOnClickListener { onClick() }
        }
        nav.addView(arrow("›") { month = month.minusMonths(1); render() })
        title = PrayerUi.text(this, "", 17f, th.ink, true).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }
        nav.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        nav.addView(arrow("‹") { month = month.plusMonths(1); render() })
        root.addView(nav)
        table = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(context, 10), 0, PrayerUi.dp(context, 10), PrayerUi.dp(context, 20)) }
        root.addView(ScrollView(this).apply { addView(table) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        render()
    }

    private fun cell(s: String, w: Float, color: Int, bold: Boolean = false, sp: Float = 13f) =
        PrayerUi.text(this, s, sp, color, bold).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; textDirection = View.TEXT_DIRECTION_LTR }
            .also { it.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w) }

    private fun render() {
        val s = store.setup()
        val today = LocalDate.now(s.zone)
        title.text = PrayerUi.ar("${PrayerHijri.gregorianMonths[month.monthValue - 1]} ${month.year}") + "  ·  " + store.placeLabel
        table.removeAllViews()
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(0, PrayerUi.dp(context, 8), 0, PrayerUi.dp(context, 8)) }
        head.addView(cell(L.t("Today", "اليوم"), 1.5f, th.accent, true, 12f))
        for (p in Prayer.values()) head.addView(cell(p.label, 1f, th.accent, true, 12f))
        table.addView(head)
        for (d in 1..month.lengthOfMonth()) {
            val date = month.withDayOfMonth(d)
            val t = PrayerCalc.day(date, s)
            val isToday = date == today
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(0, PrayerUi.dp(context, 9), 0, PrayerUi.dp(context, 9))
                if (isToday) background = rounded((th.accent and 0x00FFFFFF) or 0x2E000000, 12f, context, th.accent, 1.2f)
                else if (date.dayOfWeek == java.time.DayOfWeek.FRIDAY) background = rounded(th.surface, 12f, context)
            }
            val h = PrayerHijri.of(date, store.hijriShift)
            val dayCell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f) }
            dayCell.addView(PrayerUi.text(this, PrayerUi.ar("$d") + " " + PrayerHijri.weekdays[date.dayOfWeek.value - 1], 12.5f, if (isToday) th.accent else th.ink, isToday).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER })
            dayCell.addView(PrayerUi.text(this, PrayerUi.ar("${h.day}/${h.month}"), 10.5f, th.inkSoft).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER })
            row.addView(dayCell)
            for (p in Prayer.values()) row.addView(cell(PrayerUi.ar(t.clock(p)), 1f, if (p == Prayer.SUNRISE) th.inkSoft else th.ink, isToday))
            row.setOnClickListener { showDay(date, t) }
            table.addView(row)
        }
        val official = PrayerCalc.isOfficial(month, s)
        val note = if (official) L.t("Times are the official Awqaf / TAMM table (Abu Dhabi area). Tap a day for the iqama times.", "الأوقات من الجدول الرسمي للأوقاف / تم (منطقة أبوظبي). اضغط على اليوم لعرض الإقامة.")
        else L.t("Times are calculated for this month. Tap a day for the iqama times.", "أوقات هذا الشهر محسوبة بالمعادلة. اضغط على اليوم لعرض الإقامة.")
        table.addView(PrayerUi.text(this, note, 11.5f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 8), PrayerUi.dp(context, 14), PrayerUi.dp(context, 8), 0); textAlignment = View.TEXT_ALIGNMENT_CENTER })
    }

    /** Iqama gap after the call to prayer, in minutes: the person's own setting (defaults from the Awqaf page). */
    private fun iqamaGap(p: Prayer) = if (p == Prayer.SUNRISE) 0 else store.iqama(p)

    private fun showDay(date: LocalDate, t: DayTimes) {
        val h = PrayerHijri.of(date, store.hijriShift)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), PrayerUi.dp(context, 4))
        }
        box.addView(PrayerUi.text(this, PrayerUi.ar("${date.dayOfMonth} ${PrayerHijri.gregorianMonths[date.monthValue - 1]} ${date.year}  ·  ${h.day}/${h.month}/${h.year}"), 13f, th.inkSoft))
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(0, PrayerUi.dp(context, 10), 0, PrayerUi.dp(context, 4)) }
        head.addView(cell("", 1.3f, th.accent, true, 12f))
        head.addView(cell(L.t("Time", "الوقت"), 1f, th.accent, true, 12f))
        head.addView(cell(L.t("Iqama", "الإقامة"), 1f, th.accent, true, 12f))
        box.addView(head)
        for (p in Prayer.values()) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(0, PrayerUi.dp(context, 7), 0, PrayerUi.dp(context, 7)) }
            r.addView(cell(p.label, 1.3f, th.ink, true, 14f))
            r.addView(cell(PrayerUi.ar(t.clock(p)), 1f, th.ink, false, 14f))
            val gap = iqamaGap(p)
            r.addView(cell(if (gap > 0) PrayerUi.ar(PrayerCalc.clock(t.minute(p) + gap)) else "—", 1f, th.inkSoft, false, 14f))
            box.addView(r)
        }
        box.addView(PrayerUi.text(this, L.t("Iqama is the usual gap after the call after the call, as set in Prayer settings > Iqama minutes.", "الإقامة حسب الفاصل بعد الأذان كما ضبطته في إعدادات الصلاة > دقائق الإقامة."), 11.5f, th.inkSoft).apply { setPadding(0, PrayerUi.dp(context, 10), 0, 0) })
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(PrayerHijri.weekdays[date.dayOfWeek.value - 1]).setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton(L.t("Close", "إغلاق"), null).show()
    }
}
