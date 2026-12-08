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

/** A small progress ring: finished cards of today out of all, in the accent colour of the chosen theme. */
internal class AzkarRing(ctx: Context, private val th: QTheme) : View(ctx) {
    var done = 0; var total = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    override fun onDraw(c: Canvas) {
        val w = resources.displayMetrics.density * 5f
        p.strokeWidth = w
        val r = RectF(w, w, width - w, height - w)
        p.color = (th.inkSoft and 0x00FFFFFF) or 0x33000000; c.drawArc(r, 0f, 360f, false, p)
        p.color = th.accent
        if (total > 0) c.drawArc(r, -90f, 360f * done / total, false, p)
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
        val fav = iconRes(this, R.drawable.ic_q_star, L.t("Favourites", "المفضلة"), th.ink) { AzkarReaderActivity.open(this, AzkarReaderActivity.FAVS) }
        val bell = iconRes(this, R.drawable.ic_q_bell, L.t("Reminders", "التذكيرات"), th.ink) { AzkarReminders.show(this, th) }
        root.addView(PrayerUi.topBar(this, th, L.t("Azkar", "الأذكار"), { finish() }, fav, bell))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(context, 14), 0, PrayerUi.dp(context, 14), PrayerUi.dp(context, 28)) }
        scroll = ScrollView(this).apply { addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        // A notification or an old shortcut that names the time of day goes straight to the cards
        if (intent.hasExtra(EXTRA_MORNING)) {
            AzkarReaderActivity.open(this, if (intent.getBooleanExtra(EXTRA_MORNING, true)) "morning" else "evening")
        }
    }

    override fun onResume() { super.onResume(); render() }

    private fun group(vararg views: View): LinearLayout {
        val c = PrayerUi.card(this, th, 8, 20f)
        views.forEachIndexed { i, v ->
            c.addView(v)
            if (i < views.size - 1) c.addView(PrayerUi.divider(this, th), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        }
        return c
    }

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
        txt.addView(PrayerUi.text(this, L.t("Completed ${num(done)} of ${num(total)} cards", "أكملت ${num(done)} من ${num(total)} بطاقة"), 12.5f, th.inkSoft).apply { setPadding(0, PrayerUi.dp(context, 2), 0, 0) })
        line.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(line)
        val last = store.lastSection.let { if (it.isEmpty() || AzkarSections.get(it)?.isGuide != false) timeSection() else it }
        val lastTitle = AzkarSections.get(last)?.title ?: ""
        top.addView(PrayerUi.pill(this, th, L.t("Continue: $lastTitle", "متابعة: $lastTitle"), true) { AzkarReaderActivity.open(this, last) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = PrayerUi.dp(this@AzkarActivity, 12) })
        content.addView(top, LinearLayout.LayoutParams(-1, -2).apply { topMargin = PrayerUi.dp(this@AzkarActivity, 4) })

        // ── Daily azkar
        content.addView(PrayerUi.section(this, th, L.t("Daily azkar", "الأذكار اليومية")))
        content.addView(group(*AzkarSections.DAILY.map { s ->
            val cards = AzkarCards.load(this, s.id)
            PrayerUi.row(this, th, s.title, L.t("${num(store.done(s.id, cards))} of ${num(cards.size)} today", "${num(store.done(s.id, cards))} من ${num(cards.size)} اليوم")) { AzkarReaderActivity.open(this, s.id) }
        }.toTypedArray()))

        // ── Supplications
        content.addView(PrayerUi.section(this, th, L.t("Supplications", "الأدعية")))
        content.addView(group(*AzkarSections.ALL.filter { !it.daily && !it.isGuide }.map { s ->
            val n = AzkarCards.load(this, s.id).size
            PrayerUi.row(this, th, s.title, L.t("${num(n)} cards", "${num(n)} بطاقة")) { AzkarReaderActivity.open(this, s.id) }
        }.toTypedArray()))

        // ── Guides
        content.addView(PrayerUi.section(this, th, L.t("Guides (PDF)", "الأدلة (PDF)")))
        content.addView(group(*AzkarSections.ALL.filter { it.isGuide }.map { s ->
            val have = AzkarStore.guideFile(this, s).let { it.exists() && it.length() > 100_000 }
            val value = if (have) L.t("Downloaded · works offline", "تم التنزيل · يعمل دون إنترنت") else L.t("Download once · ${num(s.guideMb)} MB", "تنزيل مرة واحدة · ${num(s.guideMb)} ميغابايت")
            PrayerUi.row(this, th, s.title, value) { openGuide(s) }
        }.toTypedArray()))
        scroll.post { scroll.scrollTo(0, y) }
    }

    /** Morning before 3 pm, evening until late, then the azkar before sleep. */
    private fun timeSection(): String {
        val h = LocalTime.now().hour
        return when { h in 3..14 -> "morning"; h in 15..20 -> "evening"; else -> "sleep" }
    }

    private fun openGuide(s: AzkarSection) {
        val f = AzkarStore.guideFile(this, s)
        if (f.exists() && f.length() > 100_000) { openPdf(s, f); return }
        androidx.appcompat.app.com.pdfreader.app.ui.base.SheetDialog.Builder(this)
            .setTitle(s.title)
            .setMessage(L.t("This guide is a PDF of about ${s.guideMb} MB. It is downloaded once and then opens offline.", "هذا الدليل ملف PDF بحجم نحو ${QuranIndex.toArabicDigits(s.guideMb)} ميغابايت. يُنزَّل مرة واحدة ثم يُفتح دون إنترنت."))
            .setNegativeButton(L.t("Not now", "ليس الآن"), null)
            .setPositiveButton(L.t("Download", "تنزيل")) { _, _ -> download(s, f) }
            .show()
    }

    private fun download(s: AzkarSection, target: File) {
        val cancel = CancelToken()
        val msg = TextView(this).apply { text = L.t("Connecting…", "جارٍ الاتصال…"); setPadding(PrayerUi.dp(context, 24), PrayerUi.dp(context, 18), PrayerUi.dp(context, 24), PrayerUi.dp(context, 4)) }
        val dlg = androidx.appcompat.app.com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(s.title).setView(msg).setCancelable(false)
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
                runOnUiThread { msg.text = L.t("Downloading… $mb of ${s.guideMb} MB", "جارٍ التنزيل… ${QuranIndex.toArabicDigits(mb)} من ${QuranIndex.toArabicDigits(s.guideMb)} ميغابايت") }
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
        /** Opens the hub, or (with [morning] given) the morning / evening cards directly. */
        fun open(ctx: Context, morning: Boolean? = null) {
            if (morning != null) { AzkarReaderActivity.open(ctx, if (morning) "morning" else "evening"); return }
            ctx.startActivity(Intent(ctx, AzkarActivity::class.java))
        }
    }
}
