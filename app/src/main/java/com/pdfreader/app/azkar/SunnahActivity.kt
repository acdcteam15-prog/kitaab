package com.pdfreader.app.azkar

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerStore
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.iconRes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import java.time.LocalDate

/**
 * The Daily Sunnah page: the Rawatib rak'ahs of today (tick each group when you pray it) with the last seven days,
 * the sunnah of the day, and every chapter of the book "1000 Sunnah a day and night" as a tile.
 */
class SunnahActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private val store by lazy { SunnahStore(this) }
    private val azkar by lazy { AzkarStore(this) }

    // Parts that change when a group is ticked, so the page is not rebuilt (and does not flicker)
    private var ring: AzkarRing? = null
    private var summary: TextView? = null
    private var streakLine: TextView? = null
    private var weekHolder: FrameLayout? = null

    /** The day the Rawatib card shows; null = today. */
    private var picked: LocalDate? = null
    private val day: LocalDate get() = picked?.takeIf { store.editable(it) } ?: LocalDate.now()
    /** Opens a locked group by itself when its prayer time comes while the page is on screen. */
    private val unlock = Runnable { render() }

    private fun num(n: Int) = if (L.isAr()) QuranIndex.toArabicDigits(n) else n.toString()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        PrayerUi.themeWindow(this, th)
        val root = PrayerUi.root(this, th)
        val bell = iconRes(this, R.drawable.ic_q_bell, L.t("Reminders", "التذكيرات"), th.ink) { SunnahReminders.show(this, th) }
        val book = iconRes(this, R.drawable.ic_q_book, L.t("The book (PDF)", "الكتاب (PDF)"), th.ink) {
            startActivity(Intent(this, AzkarActivity::class.java).putExtra(AzkarActivity.EXTRA_GUIDE, "sunnah1000"))
        }
        val calendar = iconRes(this, R.drawable.ic_q_history, L.t("Calendar", "التقويم"), th.ink) {
            SunnahCalendar.show(this, th, store, day) { pickDay(it) }
        }
        root.addView(PrayerUi.topBar(this, th, L.t("Daily Sunnah", "السنن اليومية"), { finish() }, calendar, book, bell))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(context, 14), 0, PrayerUi.dp(context, 14), PrayerUi.dp(context, 28)) }
        scroll = ScrollView(this).apply { addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); render() }

    override fun onPause() { super.onPause(); scroll.removeCallbacks(unlock) }

    private fun pickDay(d: LocalDate) {
        picked = d.takeIf { it != LocalDate.now() }
        render()
        scroll.post { scroll.smoothScrollTo(0, 0) }
    }

    /** Draws again at the next prayer time of today, and at midnight. */
    private fun waitForNext() {
        scroll.removeCallbacks(unlock)
        val now = System.currentTimeMillis()
        val today = LocalDate.now()
        val midnight = today.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val next = (store.units(today).map { store.opensAt(today, it) }.filter { it > now } + midnight).minOrNull() ?: return
        scroll.postDelayed(unlock, next - now + 500L)
    }

    private fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        val d = PrayerUi.dp(this, 1)
        val today = LocalDate.now()
        val shown = day

        // ── Rawatib: ring, text, week
        val top = PrayerUi.card(this, th, 16, 22f)
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val r = AzkarRing(this, th).also { it.done = store.rakaat(shown); it.total = store.goal(shown) }
        ring = r
        line.addView(r, LinearLayout.LayoutParams(64 * d, 64 * d))
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(14 * d, 0, 0, 0) }
        txt.addView(PrayerUi.text(this, if (shown == today) L.t("The Rawatib sunnah today", "السنن الرواتب اليوم") else L.t("Rawatib of ", "رواتب ") + dayName(shown), 16f, th.ink, true))
        val sm = PrayerUi.text(this, summaryText(), 12.5f, th.inkSoft).apply { setPadding(0, 2 * d, 0, 0) }
        summary = sm
        txt.addView(sm)
        line.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(line)
        r.post { r.sweep() }
        val sl = PrayerUi.text(this, streakText(), 12.5f, if (store.streak() > 0) th.accent else th.inkSoft, store.streak() > 0).apply { setPadding(0, 14 * d, 0, 0) }
        streakLine = sl
        top.addView(sl)
        val holder = FrameLayout(this)
        weekHolder = holder
        holder.addView(weekRow(true))
        top.addView(holder, LinearLayout.LayoutParams(-1, -2))
        top.addView(PrayerUi.text(this, L.t("Forgot one? Tap a day to fill it in", "فاتك التسجيل؟ المس اليوم لتسجّله"), 11.5f, th.inkSoft).apply { setPadding(0, 6 * d, 0, 0) })
        // the groups of the day shown
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        store.units(shown).forEachIndexed { i, u ->
            if (i > 0) list.addView(PrayerUi.divider(this, th), LinearLayout.LayoutParams(-1, 1))
            list.addView(rawatibRow(u, shown))
        }
        top.addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10 * d })
        if (shown != today) {
            val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
            if (!store.full(shown)) buttons.addView(PrayerUi.pill(this, th, L.t("Fill the whole day", "سجّل اليوم كاملًا"), true) { fillDay(shown) },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = 8 * d })
            buttons.addView(PrayerUi.pill(this, th, L.t("Back to today", "العودة إلى اليوم"), false) { pickDay(today) }, LinearLayout.LayoutParams(-2, -2))
            top.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10 * d })
        }
        content.addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 4 * d })
        waitForNext()

        // ── The sunnah of the day
        val pick = store.pick(today)
        if (pick != null) {
            content.addView(PrayerUi.section(this, th, L.t("Sunnah of the day", "سنة اليوم")))
            val c = PrayerUi.card(this, th, 16, 22f).apply { isClickable = true; isFocusable = true }
            c.addView(PrayerUi.text(this, pick.title, 15.5f, th.ink, true))
            c.addView(PrayerUi.text(this, pick.snippet, 14f, th.inkSoft).apply { setPadding(0, 6 * d, 0, 0); maxLines = 4; ellipsize = android.text.TextUtils.TruncateAt.END })
            c.addView(PrayerUi.pill(this, th, L.t("Read the card", "اقرأ البطاقة"), true) { AzkarReaderActivity.open(this, pick.section, pick.index) },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = 12 * d })
            c.setOnClickListener { AzkarReaderActivity.open(this, pick.section, pick.index) }
            content.addView(c)
        }

        // ── Chapters
        content.addView(PrayerUi.section(this, th, L.t("Chapters of the book", "أبواب الكتاب")))
        content.addView(PrayerUi.text(this, L.t("From the book \"1000 Sunnah a day and night\" (rasoulallah.net)", "من كتاب «١٠٠٠ سنة في اليوم والليلة» — rasoulallah.net"), 11.5f, th.inkSoft).apply { setPadding(6 * d, 0, 6 * d, 2 * d) })
        content.addView(PrayerUi.text(this, L.t("Hold a card, then drag it to rearrange the chapters", "اضغط مطولًا على أي بطاقة ثم اسحبها لإعادة ترتيب الأبواب"), 11.5f, th.inkSoft).apply { setPadding(6 * d, 0, 6 * d, 4 * d) })
        if (store.chapterOrder.isNotEmpty()) {
            content.addView(PrayerUi.text(this, L.t("Back to the book's order", "العودة إلى ترتيب الكتاب"), 12.5f, th.accent, true).apply {
                setPadding(6 * d, 2 * d, 6 * d, 8 * d); isClickable = true
                setOnClickListener { store.chapterOrder = emptyList(); render() }
            })
        } else content.addView(View(this), LinearLayout.LayoutParams(-1, 4 * d))
        val grid = ReorderGrid(this) { ids -> store.chapterOrder = ids }
        grid.setTiles(store.orderedChapters().mapIndexed { i, s ->
            val cards = AzkarCards.load(this, s.id)
            val dn = azkar.done(s.id, cards)
            AzkarUi.tile(this, th, s, L.t("${num(dn)} of ${num(cards.size)} today", "${num(dn)} من ${num(cards.size)} اليوم"),
                if (cards.isEmpty()) 0f else dn.toFloat() / cards.size, (40L * i).coerceAtMost(500L)) { AzkarReaderActivity.open(this, s.id) }.also { it.tag = s.id }
        })
        content.addView(grid, LinearLayout.LayoutParams(-1, -2))
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun summaryText(): String {
        val shown = day
        val n = store.rakaat(shown); val goal = store.goal(shown)
        return when {
            n >= goal && goal < 12 -> L.t("All the Rawatib of Friday done. May Allah accept.", "أتممت رواتب يوم الجمعة. تقبّل الله.")
            n >= goal -> L.t("All twelve rak'ahs done. May Allah accept.", "أتممت الركعات الاثنتي عشرة. تقبّل الله.")
            goal < 12 -> L.t("${num(n)} of $goal rak'ahs · Friday", "${num(n)} من ${num(goal)} ركعات · يوم الجمعة")
            else -> L.t("${num(n)} of 12 rak'ahs", "${num(n)} من ١٢ ركعة")
        }
    }

    private fun dayName(d: LocalDate): String {
        if (d == LocalDate.now().minusDays(1)) return L.t("yesterday", "أمس")
        val loc = if (L.isAr()) java.util.Locale("ar") else java.util.Locale.ENGLISH
        return L.n(d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM", loc)))
    }

    /** Every group of a past day at once. */
    private fun fillDay(d: LocalDate) {
        store.units(d).forEach { store.setTicked(d, it.id, true) }
        celebrate()
        com.pdfreader.app.widget.SunnahWidget.refresh(this)
        render()
    }

    private fun celebrate() {
        val s = store.streak()
        val more = if (s > 1) L.t(" $s days in a row!", " سلسلة الأيام: $s") else ""
        android.widget.Toast.makeText(this, L.t("✨ A full day, may Allah accept it.", "✨ يوم كامل، تقبّل الله.") + more, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun streakText(): String {
        val s = store.streak()
        return if (s > 0) when {
            s == 1 -> L.t("1 day with all the Rawatib", "يوم واحد بكل الرواتب")
            s == 2 -> L.t("2 days in a row with all the Rawatib", "يومان متتاليان بكل الرواتب")
            s <= 10 -> L.t("$s days in a row with all the Rawatib", "${num(s)} أيام متتالية بكل الرواتب")
            else -> L.t("$s days in a row with all the Rawatib", "${num(s)} يومًا متتاليًا بكل الرواتب")
        }
        else L.t("Pray all the Rawatib of the day to start a streak", "صلِّ رواتب اليوم كلها لتبدأ سلسلة أيام")
    }

    /**
     * One group of Rawatib: a round check, its name and the time of the prayer it belongs to. Tap to tick. Before that time
     * it shows a lock.
     */
    private fun rawatibRow(u: RawatibUnit, date: LocalDate): View {
        val d = PrayerUi.dp(this, 1)
        var on = store.ticked(date, u.id)
        val locked = !on && !store.open(date, u)
        val time = store.clock(date, u)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(2 * d, 11 * d, 2 * d, 11 * d); isClickable = true; isFocusable = true
        }
        val chk = ImageView(this).apply {
            setImageResource(if (locked) R.drawable.ic_q_lock else R.drawable.ic_q_check)
            setColorFilter(if (locked) th.inkSoft else th.onAccent); setPadding(5 * d, 5 * d, 5 * d, 5 * d)
        }
        fun paint() {
            chk.background = if (on) accentFill(th.accent, 16f, this) else rounded(th.surface, 16f, this, (th.inkSoft and 0x00FFFFFF) or 0x88000000.toInt(), 1.6f)
            chk.imageAlpha = if (on || locked) 255 else 0
        }
        paint()
        row.addView(chk, LinearLayout.LayoutParams(28 * d, 28 * d))
        val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(14 * d, 0, 0, 0) }
        block.addView(PrayerUi.text(this, u.label, 15.5f, th.ink))
        val sub = if (locked) L.t("Opens at ", "يُفتح الساعة ") + time else L.t("Prayer time ", "وقت الصلاة ") + time
        block.addView(PrayerUi.text(this, sub, 12f, th.inkSoft).apply { setPadding(0, 1 * d, 0, 0) })
        row.addView(block, LinearLayout.LayoutParams(0, -2, 1f))
        if (locked) row.alpha = 0.55f
        row.setOnClickListener {
            // asked again at the tap: the time may have come since the row was drawn
            if (!store.setTicked(date, u.id, !on)) {
                android.widget.Toast.makeText(this, L.t("Its time has not come yet. It opens at $time.", "لم يدخل وقتها بعد. تُفتح الساعة $time."), android.widget.Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            row.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            com.pdfreader.app.widget.SunnahWidget.refresh(this)
            if (locked) { render(); return@setOnClickListener }
            on = !on
            paint()
            if (on) chk.animate().scaleX(1.25f).scaleY(1.25f).setDuration(110).withEndAction { chk.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start() }.start()
            if (on && store.full(date)) celebrate()
            // a past day has its "fill" button to show or hide
            if (date != LocalDate.now()) render() else refreshTop()
        }
        return row
    }

    /** Ring, texts and week dots follow a tick without rebuilding the page. */
    private fun refreshTop() {
        val n = store.rakaat(day)
        ring?.let { it.done = n; it.invalidate() }
        summary?.text = summaryText()
        streakLine?.apply { text = streakText(); setTextColor(if (store.streak() > 0) th.accent else th.inkSoft) }
        weekHolder?.let { it.removeAllViews(); it.addView(weekRow(false)) }
    }

    /** The last seven days: filled when all the Rawatib of that day were prayed, half filled when some were. A tap opens that day. */
    private fun weekRow(animate: Boolean): View {
        val d = PrayerUi.dp(this, 1)
        val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 8 * d, 0, 0) }
        val loc = if (L.isAr()) java.util.Locale("ar") else java.util.Locale.getDefault()
        val today = LocalDate.now()
        for (i in 6 downTo 0) {
            val date = today.minusDays(i.toLong())
            val n = store.rakaat(date)
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val dot = View(this).apply {
                background = when {
                    store.full(date) -> accentFill(th.accent, 12f, this@SunnahActivity)
                    n > 0 -> rounded((th.accent and 0x00FFFFFF) or 0x66000000, 12f, this@SunnahActivity, th.accent, 1.2f)
                    else -> rounded(th.surface, 12f, this@SunnahActivity, (th.inkSoft and 0x00FFFFFF) or (if (date == day) 0xAA000000.toInt() else 0x55000000), if (date == day) 2f else 1.2f)
                }
                if (animate) {
                    scaleX = 0f; scaleY = 0f
                    animate().scaleX(1f).scaleY(1f).setStartDelay(120L + (6 - i) * 60L).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
                }
            }
            col.addView(dot, LinearLayout.LayoutParams(22 * d, 22 * d).apply { gravity = Gravity.CENTER_HORIZONTAL })
            col.addView(PrayerUi.text(this, date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, loc), 10.5f, if (date == day) th.ink else th.inkSoft, date == day).apply {
                gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; maxLines = 1; setPadding(0, 3 * d, 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
            if (date == day) col.background = rounded((th.accent and 0x00FFFFFF) or 0x1F000000, 12f, this)
            col.setPadding(0, 4 * d, 0, 4 * d)
            col.setOnClickListener { pickDay(date) }
            dots.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        return dots
    }

    companion object {
        fun open(ctx: Context) { ctx.startActivity(Intent(ctx, SunnahActivity::class.java)) }
    }
}
