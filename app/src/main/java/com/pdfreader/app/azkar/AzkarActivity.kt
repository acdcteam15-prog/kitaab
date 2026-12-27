package com.pdfreader.app.azkar

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.iconRes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.update.CancelToken
import com.pdfreader.app.update.UpdateCancelled
import com.pdfreader.app.update.UpdateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalTime

/** A small progress ring: finished cards of today out of all, in the accent colour of the chosen theme. It sweeps in when shown. */
internal class AzkarRing(ctx: Context, private val th: QTheme) : View(ctx) {
    var done = 0; var total = 0
    private var shown = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }

    fun sweep() {
        android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 750; interpolator = android.view.animation.DecelerateInterpolator(1.6f)
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val w = d * 5f
        p.strokeWidth = w
        val r = RectF(w, w, width - w, height - w)
        p.color = (th.inkSoft and 0x00FFFFFF) or 0x33000000; c.drawArc(r, 0f, 360f, false, p)
        p.color = th.accent
        val frac = if (total > 0) done.toFloat() / total else 0f
        if (frac > 0f) c.drawArc(r, -90f, 360f * frac * shown, false, p)
        t.color = th.ink; t.textSize = 14f * d
        val pct = (frac * 100 * shown).toInt()
        val label = if (L.isAr()) QuranIndex.toArabicDigits(pct) + "٪" else "$pct%"
        c.drawText(label, width / 2f, height / 2f + t.textSize * 0.35f, t)
    }
}

/**
 * The azkar hub: today's progress, the daily azkar, the supplications and the PDF guides. Every section opens in
 * [AzkarReaderActivity] (cards typed from the guides); the three big guides are downloaded once and then work offline.
 */
class AzkarActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private val store by lazy { AzkarStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        PrayerUi.themeWindow(this, th)
        val root = PrayerUi.root(this, th)
        val find = iconRes(this, R.drawable.ic_q_search, L.t("Search", "بحث"), th.ink) { search() }
        val fav = iconRes(this, R.drawable.ic_q_star, L.t("Favourites", "المفضلة"), th.ink) { AzkarReaderActivity.open(this, AzkarReaderActivity.FAVS) }
        val bell = iconRes(this, R.drawable.ic_q_bell, L.t("Reminders", "التذكيرات"), th.ink) { AzkarReminders.show(this, th) }
        root.addView(PrayerUi.topBar(this, th, L.t("Azkar", "الأذكار"), { finish() }, find, fav, bell))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(context, 14), 0, PrayerUi.dp(context, 14), PrayerUi.dp(context, 28)) }
        scroll = ScrollView(this).apply { addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        // The Sunnah page asks for its PDF book: open (or offer to download) that guide
        intent.getStringExtra(EXTRA_GUIDE)?.let { id -> AzkarSections.get(id)?.let { g -> root.post { openGuide(g) } } }
        // A notification or an old shortcut that names the time of day goes straight to the cards
        if (intent.hasExtra(EXTRA_MORNING)) {
            AzkarReaderActivity.open(this, if (intent.getBooleanExtra(EXTRA_MORNING, true)) "morning" else "evening")
        }
    }

    override fun onResume() { super.onResume(); render() }

    private fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        val ar = QuranIndex::toArabicDigits
        fun num(n: Int) = if (L.isAr()) ar(n) else n.toString()

        // ── Today
        val (done, total) = AzkarStore.overall(this)
        val top = PrayerUi.card(this, th, 16, 22f)
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val ring = AzkarRing(this, th).also { it.done = done; it.total = total }
        line.addView(ring, LinearLayout.LayoutParams(PrayerUi.dp(this, 64), PrayerUi.dp(this, 64)))
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(PrayerUi.dp(context, 14), 0, 0, 0) }
        txt.addView(PrayerUi.text(this, L.t("Today's azkar", "أذكار اليوم"), 16f, th.ink, true))
        txt.addView(PrayerUi.text(this, L.t("Completed ${num(done)} of ${num(total)} cards", "أكملت ${num(done)} من ${L.cardsAr(total, true)}"), 12.5f, th.inkSoft).apply { setPadding(0, PrayerUi.dp(context, 2), 0, 0) })
        line.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(line)
        ring.post { ring.sweep() }
        top.addView(weekRow(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = PrayerUi.dp(this@AzkarActivity, 14) })
        val last = store.lastSection.let { if (it.isEmpty() || AzkarSections.get(it)?.isGuide != false) AzkarStore.timeSection() else it }
        val lastTitle = AzkarSections.get(last)?.title ?: ""
        top.addView(PrayerUi.pill(this, th, L.t("Continue: $lastTitle", "متابعة: $lastTitle"), true) { AzkarReaderActivity.open(this, last) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = PrayerUi.dp(this@AzkarActivity, 12) })
        content.addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = PrayerUi.dp(this@AzkarActivity, 4) })

        // ── Daily azkar
        content.addView(PrayerUi.section(this, th, L.t("Daily azkar", "الأذكار اليومية")))
        content.addView(AzkarUi.grid(this, AzkarSections.DAILY.mapIndexed { i, s ->
            val cards = AzkarCards.load(this, s.id)
            val dn = store.done(s.id, cards)
            AzkarUi.tile(this, th, s, L.t("${num(dn)} of ${num(cards.size)} today", "${num(dn)} من ${num(cards.size)} اليوم"), if (cards.isEmpty()) 0f else dn.toFloat() / cards.size, 60L * i) { AzkarReaderActivity.open(this, s.id) }
        }))

        // ── Daily Sunnah: one entry, the chapters are on their own page
        content.addView(PrayerUi.section(this, th, L.t("Daily Sunnah", "السنن اليومية")))
        val sn = SunnahStore(this)
        val sunnahCard = PrayerUi.card(this, th, 16, 22f).apply { isClickable = true; isFocusable = true }
        sunnahCard.addView(PrayerUi.text(this, L.t("Sunnahs of the day and night", "سنن اليوم والليلة"), 16f, th.ink, true))
        sunnahCard.addView(PrayerUi.text(this, L.t("${num(AzkarSections.ALL.count { it.sunnah })} chapters of the book \"1000 Sunnah a day and night\", the Rawatib tracker and reminders", "${num(AzkarSections.ALL.count { it.sunnah })} بابًا من كتاب «١٠٠٠ سنة في اليوم والليلة»، مع متابعة السنن الرواتب والتذكيرات"), 12.5f, th.inkSoft).apply { setPadding(0, PrayerUi.dp(context, 4), 0, 0) })
        sunnahCard.addView(PrayerUi.text(this, L.t("Rawatib today: ${num(sn.rakaat(java.time.LocalDate.now()))} of ${sn.goal(java.time.LocalDate.now())} rak'ahs", "الرواتب اليوم: ${num(sn.rakaat(java.time.LocalDate.now()))} من ${num(sn.goal(java.time.LocalDate.now()))} ركعة"), 12.5f, th.accent, true).apply { setPadding(0, PrayerUi.dp(context, 8), 0, 0) })
        sunnahCard.setOnClickListener { SunnahActivity.open(this) }
        content.addView(sunnahCard)

        // ── Supplications
        content.addView(PrayerUi.section(this, th, L.t("Supplications", "الأدعية")))
        content.addView(AzkarUi.grid(this, AzkarSections.ALL.filter { !it.daily && !it.sunnah && !it.isGuide && !it.duaa }.mapIndexed { i, s ->
            val n = AzkarCards.load(this, s.id).size
            AzkarUi.tile(this, th, s, L.t("${num(n)} cards", L.cardsAr(n)), null, 60L * i) { AzkarReaderActivity.open(this, s.id) }
        }))

        // ── Guides
        content.addView(PrayerUi.section(this, th, L.t("Guides (PDF)", "الأدلة (PDF)")))
        content.addView(AzkarUi.grid(this, AzkarSections.ALL.filter { it.isGuide }.mapIndexed { i, s ->
            val have = AzkarStore.guideFile(this, s).let { it.exists() && it.length() > 100_000 }
            val value = if (have) L.t("Downloaded · works offline", "تم التنزيل · يعمل دون إنترنت") else L.t("Download once · ${num(s.guideMb)} MB", "تنزيل مرة واحدة · ${num(s.guideMb)} ميجابايت")
            AzkarUi.tile(this, th, s, value, null, 60L * i) { openGuide(s) }
        }))
        scroll.post { scroll.scrollTo(0, y) }
    }

    /** The last seven days as small circles (filled when the morning or evening azkar were finished) and the streak. */
    private fun weekRow(): View {
        val d = PrayerUi.dp(this, 1)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val streak = store.streak()
        fun num(n: Int) = if (L.isAr()) QuranIndex.toArabicDigits(n) else n.toString()
        box.addView(PrayerUi.text(this, if (streak > 0) L.t("${num(streak)} days in a row", if (streak == 1) "يوم واحد" else L.rowAr(streak)) else L.t("Finish the morning or evening azkar to start a streak", "أكمل أذكار الصباح أو المساء لتبدأ سلسلة أيام"), 12.5f, if (streak > 0) th.accent else th.inkSoft, streak > 0))
        val dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 8 * d, 0, 0) }
        val loc = if (L.isAr()) java.util.Locale("ar") else java.util.Locale.getDefault()
        val today = java.time.LocalDate.now()
        for (i in 6 downTo 0) {
            val day = today.minusDays(i.toLong())
            val on = store.dayDone(day)
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val dot = View(this).apply {
                background = if (on) accentFill(th.accent, 12f, this@AzkarActivity)
                else rounded(th.surface, 12f, this@AzkarActivity, (th.inkSoft and 0x00FFFFFF) or (if (i == 0) 0xAA000000.toInt() else 0x55000000), if (i == 0) 2f else 1.2f)
                scaleX = 0f; scaleY = 0f
                animate().scaleX(1f).scaleY(1f).setStartDelay(120L + (6 - i) * 60L).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
            }
            col.addView(dot, LinearLayout.LayoutParams(22 * d, 22 * d).apply { gravity = Gravity.CENTER_HORIZONTAL })
            col.addView(PrayerUi.text(this, day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, loc), 10.5f, if (i == 0) th.ink else th.inkSoft, i == 0).apply {
                gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; maxLines = 1; setPadding(0, 3 * d, 0, 0)
            }, LinearLayout.LayoutParams(-1, -2))
            dots.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        box.addView(dots)
        return box
    }

    /** Search all cards: type a few words (no diacritics needed), tap a result to open that card. */
    private fun search() {
        val d = PrayerUi.dp(this, 1)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(18 * d, 6 * d, 18 * d, 6 * d) }
        val input = android.widget.EditText(this).apply {
            hint = L.t("Search the azkar and supplications", "ابحث في الأذكار والأدعية")
            setTextColor(th.ink); setHintTextColor(th.inkSoft); textSize = 15f; setSingleLine()
            background = rounded(th.bg, 14f, this@AzkarActivity, (th.inkSoft and 0x00FFFFFF) or 0x33000000, 1f)
            setPadding(14 * d, 10 * d, 14 * d, 10 * d)
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        val sc = ScrollView(this).apply { addView(results) }
        box.addView(input); box.addView(sc, LinearLayout.LayoutParams(-1, 300 * d).apply { topMargin = 8 * d })
        val dlg = com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Search", "بحث")).setView(box)
            .setNegativeButton(L.t("Close", "إغلاق"), null).create()
        var job: kotlinx.coroutines.Job? = null
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) {}
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {
                job?.cancel()
                val q = t?.toString().orEmpty()
                job = lifecycleScope.launch {
                    kotlinx.coroutines.delay(250)
                    val hits = withContext(Dispatchers.IO) { AzkarSearch.find(this@AzkarActivity, q) }
                    results.removeAllViews()
                    if (hits.isEmpty() && q.trim().length >= 2) results.addView(PrayerUi.text(this@AzkarActivity, L.t("Nothing found", "لا توجد نتائج"), 13.5f, th.inkSoft).apply { setPadding(4 * d, 12 * d, 4 * d, 0) })
                    hits.forEachIndexed { n, h ->
                        val row = PrayerUi.row(this@AzkarActivity, th, h.title, h.snippet) { dlg.dismiss(); AzkarReaderActivity.open(this@AzkarActivity, h.section, h.index) }
                        row.alpha = 0f; results.addView(row)
                        row.animate().alpha(1f).setStartDelay((n.coerceAtMost(8) * 25).toLong()).setDuration(180).start()
                    }
                }
            }
        })
        dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dlg.show()
        input.requestFocus()
    }

    private fun openGuide(s: AzkarSection) {
        val f = AzkarStore.guideFile(this, s)
        if (f.exists() && f.length() > 100_000) { openPdf(s, f); return }
        com.pdfreader.app.ui.base.SheetDialog.Builder(this)
            .setTitle(s.title)
            .setMessage(L.t("This guide is a PDF of about ${s.guideMb} MB. It is downloaded once and then opens offline.", "هذا الدليل ملف PDF بحجم نحو ${QuranIndex.toArabicDigits(s.guideMb)} ميجابايت. يُنزَّل مرة واحدة ثم يُفتح دون إنترنت."))
            .setNegativeButton(L.t("Not now", "ليس الآن"), null)
            .setPositiveButton(L.t("Download", "تنزيل")) { _, _ -> download(s, f) }
            .show()
    }

    private fun download(s: AzkarSection, target: File) {
        val cancel = CancelToken()
        val msg = TextView(this).apply { text = L.t("Connecting…", "جارٍ الاتصال…"); setPadding(PrayerUi.dp(context, 24), PrayerUi.dp(context, 18), PrayerUi.dp(context, 24), PrayerUi.dp(context, 4)) }
        val dlg = com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(s.title).setView(msg).setCancelable(false)
            .setNegativeButton(L.t("Cancel", "إلغاء")) { _, _ -> cancel.cancel() }.show()
        lifecycleScope.launch {
            val result: String? = withContext(Dispatchers.IO) { fetchGuide(s, target, cancel, msg) }
            dlg.dismiss()
            if (result == null) { render(); openPdf(s, target) } else Toast.makeText(this@AzkarActivity, result, Toast.LENGTH_LONG).show()
        }
    }

    /** Downloads the guide (resuming a partial file). Returns null on success, else the message to show. */
    private suspend fun fetchGuide(s: AzkarSection, target: File, cancel: CancelToken, msg: TextView): String? {
        try {
            val repo = UpdateRepository(this)
            val url = repo.guideUrl(s.guideFile ?: "")
            if (url == null) return L.t("The guide is not on the server yet. Build a new version first.", "الدليل غير موجود على الخادم بعد. ابنِ نسخة جديدة أولًا.")
            repo.newNet().download(url, target, cancel) { got ->
                val mb = (got / 1_000_000L).toInt()
                runOnUiThread { msg.text = L.t("Downloading… $mb of ${s.guideMb} MB", "جارٍ التنزيل… ${QuranIndex.toArabicDigits(mb)} من ${QuranIndex.toArabicDigits(s.guideMb)} ميجابايت") }
            }
            if (target.length() < 100_000L) {
                target.delete()
                return L.t("The file is not complete, try again.", "الملف غير مكتمل، حاول مرة أخرى.")
            }
            return null
        } catch (e: UpdateCancelled) {
            return L.t("Cancelled. The part already downloaded is kept.", "أُلغي. يُحفظ الجزء الذي نُزِّل.")
        } catch (e: Exception) {
            val why = e.message ?: e.javaClass.simpleName
            return L.t("Download failed: $why. Try again to continue.", "فشل التنزيل: $why. أعد المحاولة للمتابعة.")
        }
    }

    /** The guides open in Booky's own PDF reader. */
    private fun openPdf(s: AzkarSection, f: File) {
        startActivity(Intent(this, com.pdfreader.app.ui.reader.ReaderActivity::class.java).apply {
            putExtra("BOOK_ID", "azkar-guide-${s.id}")
            putExtra("BOOK_NAME", s.title)
            putExtra("OWNER", "")
            putExtra("LOCAL_PATH", f.path)
            putExtra("START_PAGE", 0)
            putExtra("TOTAL_PAGES", 0)
        })
    }

    companion object {
        const val EXTRA_MORNING = "morning"
        const val EXTRA_GUIDE = "guide"
        /** Opens the hub, or (with [morning] given) the morning / evening cards directly. */
        fun open(ctx: Context, morning: Boolean? = null) {
            if (morning != null) { AzkarReaderActivity.open(ctx, if (morning) "morning" else "evening"); return }
            ctx.startActivity(Intent(ctx, AzkarActivity::class.java))
        }
    }
}
