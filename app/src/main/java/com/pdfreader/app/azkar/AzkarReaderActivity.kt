package com.pdfreader.app.azkar

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.SheetItem
import com.pdfreader.app.quran.iconRes
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.quran.showQuranChoices
import com.pdfreader.app.quran.showQuranSheet
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The azkar cards, one page each, like the guide: swipe or use the arrows, tap anywhere (or the counter) to count.
 * Counts of the day, where you stopped, favourites and the little settings are kept by [AzkarStore].
 */
class AzkarReaderActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var store: AzkarStore
    private lateinit var rv: RecyclerView
    private lateinit var sub: TextView
    private lateinit var counter: TextView
    private lateinit var pageNo: TextView
    private lateinit var star: ImageView
    private lateinit var title: TextView
    private var entries: List<AzkarEntry> = emptyList()
    private val handles = HashMap<Int, PageHandle>()
    private var sectionId = ""
    private var pos = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        store = AzkarStore(this)
        PrayerUi.themeWindow(this, th)
        if (store.keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sectionId = intent.getStringExtra(EXTRA_SECTION) ?: when (intent.getBooleanExtra(EXTRA_MORNING, java.time.LocalTime.now().hour < 15)) { true -> "morning"; else -> "evening" }
        val root = PrayerUi.root(this, th)
        val secTitle = if (sectionId == FAVS) L.t("Favourites", "المفضلة") else (AzkarSections.get(sectionId)?.title ?: L.t("Azkar", "الأذكار"))
        star = iconRes(this, R.drawable.ic_q_star, L.t("Favourite", "مفضلة"), th.ink) { toggleFav() }
        val share = iconRes(this, R.drawable.ic_q_share, L.t("Share", "مشاركة"), th.ink) { entries.getOrNull(pos)?.let { AzkarShare.share(this, th, it) } }
        val more = iconRes(this, R.drawable.ic_q_more, L.t("More", "المزيد"), th.ink) { menu() }
        val bar = PrayerUi.topBar(this, th, secTitle, { finish() }, star, share, more)
        title = bar.getChildAt(1) as TextView
        root.addView(bar)
        sub = PrayerUi.text(this, "", 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 20), 0, PrayerUi.dp(context, 20), PrayerUi.dp(context, 4)) }
        root.addView(sub)

        rv = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            overScrollMode = View.OVER_SCROLL_NEVER
            itemAnimator = null
            setHasFixedSize(true)
        }
        PagerSnapHelper().attachToRecyclerView(rv)
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(r: RecyclerView, state: Int) { if (state == RecyclerView.SCROLL_STATE_IDLE) syncPos() }
        })
        root.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(PrayerUi.dp(context, 10), PrayerUi.dp(context, 4), PrayerUi.dp(context, 10), PrayerUi.dp(context, 10))
        }
        // In a right-to-left book the earlier card is on the right, the next one on the left
        val prev = iconRes(this, R.drawable.ic_q_chevron, L.t("Previous", "السابق"), th.ink) { goTo(pos - 1) }
        val next = iconRes(this, R.drawable.ic_q_chevron, L.t("Next", "التالي"), th.ink) { goTo(pos + 1) }.apply { rotation = 180f }
        counter = PrayerUi.text(this, "", 15f, th.onAccent, true).apply {
            gravity = Gravity.CENTER; setOnClickListener { tap(pos) }
            setPadding(PrayerUi.dp(context, 14), PrayerUi.dp(context, 12), PrayerUi.dp(context, 14), PrayerUi.dp(context, 12))
        }
        pageNo = PrayerUi.text(this, "", 12f, th.inkSoft).apply { gravity = Gravity.CENTER; minWidth = PrayerUi.dp(context, 64) }
        bottom.addView(prev)
        bottom.addView(pageNo)
        bottom.addView(counter, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = PrayerUi.dp(this@AzkarReaderActivity, 6); marginEnd = PrayerUi.dp(this@AzkarReaderActivity, 6) })
        bottom.addView(next)
        root.addView(bottom)
        setContentView(root)

        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { buildEntries() }
            entries = list
            if (list.isEmpty()) {
                Toast.makeText(this@AzkarReaderActivity, if (sectionId == FAVS) L.t("No favourites yet: tap the star on a card", "لا توجد مفضلة بعد: اضغط النجمة في أي بطاقة") else L.t("Nothing to show", "لا شيء للعرض"), Toast.LENGTH_LONG).show()
                finish(); return@launch
            }
            rv.adapter = Adapter()
            pos = savedInstanceState?.getInt("pos") ?: startPos()
            rv.scrollToPosition(pos)
            rv.post { syncPos(); refreshAll() }
        }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("pos", pos) }

    private fun buildEntries(): List<AzkarEntry> {
        fun make(sec: String, i: Int, c: ACard) = AzkarEntry(sec, i, c, AzkarCards.mainText(this, c), AzkarCards.sourceLine(this, c))
        if (sectionId == FAVS) {
            return store.favs().mapNotNull { k ->
                val sec = k.substringBefore(':'); val i = k.substringAfter(':').toIntOrNull() ?: return@mapNotNull null
                AzkarCards.load(this, sec).getOrNull(i)?.let { make(sec, i, it) }
            }.sortedWith(compareBy({ AzkarSections.ALL.indexOfFirst { s -> s.id == it.section } }, { it.index }))
        }
        return AzkarCards.load(this, sectionId).mapIndexed { i, c -> make(sectionId, i, c) }
    }

    /** Where to start: the card named by the caller, else where you stopped (or the first one not done yet today). */
    private fun startPos(): Int {
        val given = intent.getIntExtra(EXTRA_POS, -1)
        if (given in entries.indices) return given
        if (sectionId == FAVS) return 0
        // Reached the last card before? Then the next visit starts again from the first one.
        if (store.resume(sectionId) >= entries.size - 1) return 0
        var p = store.resume(sectionId).coerceIn(0, entries.size - 1)
        if (store.count(sectionId, p) >= entries[p].card.need) {
            p = entries.indices.firstOrNull { store.count(sectionId, it) < entries[it].card.need } ?: 0
        }
        return p
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = entries.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val box = FrameLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(-1, -1)
                setPadding(PrayerUi.dp(context, 8), PrayerUi.dp(context, 2), PrayerUi.dp(context, 8), PrayerUi.dp(context, 4))
            }
            return object : RecyclerView.ViewHolder(box) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val e = entries[position]
            val box = h.itemView as FrameLayout
            box.removeAllViews()
            val hd = AzkarPage.build(this@AzkarReaderActivity, th, e.card, e.main, e.source, 0.36f, onLongPress = { copySheet(e) }) { tap(position) }
            box.addView(hd.root, FrameLayout.LayoutParams(-1, -1))
            handles[position] = hd
            hd.refresh(store.count(e.section, e.index))
        }
        override fun onViewRecycled(h: RecyclerView.ViewHolder) { handles.entries.removeAll { it.value.root.parent === h.itemView } }
    }

    private fun syncPos() {
        val lm = rv.layoutManager as LinearLayoutManager
        val p = lm.findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: lm.findFirstVisibleItemPosition()
        if (p in entries.indices) { pos = p; if (sectionId != FAVS) store.setResume(sectionId, p) }
        paint()
    }

    private fun goTo(p: Int) { if (p in entries.indices) { rv.smoothScrollToPosition(p); pos = p; paint() } }

    private fun refreshAll() { handles.forEach { (p, h) -> entries.getOrNull(p)?.let { h.refresh(store.count(it.section, it.index)) } }; paint() }

    private fun paint() {
        val e = entries.getOrNull(pos) ?: return
        val ar = QuranIndex::toArabicDigits
        val need = e.card.need
        val c = store.count(e.section, e.index).coerceAtMost(need)
        val done = c >= need
        counter.text = when {
            done -> L.t("✓ Done · tap for next", "✓ تمّ · اضغط للتالي")
            need == 1 -> L.t("Tap when you have read it", "اضغط بعد القراءة")
            else -> L.t("${need - c} left of $need · tap", "باقي ${ar(need - c)} من ${ar(need)} · اضغط")
        }
        counter.background = rounded(if (done) (th.inkSoft and 0x00FFFFFF) or 0x55000000 else th.accent, 24f, this)
        counter.setTextColor(if (done) th.ink else th.onAccent)
        pageNo.text = if (L.isAr()) "${ar(pos + 1)} / ${ar(entries.size)}" else "${pos + 1} / ${entries.size}"
        star.setImageResource(if (store.isFav(e.section, e.index)) R.drawable.ic_q_star_fill else R.drawable.ic_q_star)
        star.setColorFilter(if (store.isFav(e.section, e.index)) th.accent else th.ink)
        val doneCards = entries.count { store.count(it.section, it.index) >= it.card.need }
        sub.text = L.t("Completed $doneCards of ${entries.size} today", "أكملت ${ar(doneCards)} من ${ar(entries.size)} اليوم")
    }

    private fun tap(p: Int) {
        val e = entries.getOrNull(p) ?: return
        val need = e.card.need
        var c = store.count(e.section, e.index)
        if (c >= need) { if (store.autoNext) goTo(p + 1) else buzz(false); return }
        c++
        store.setCount(e.section, e.index, c)
        val finished = c >= need
        buzz(finished)
        handles[p]?.refresh(c)
        paint()
        if (finished) {
            val all = entries.indices.all { store.count(entries[it].section, entries[it].index) >= entries[it].card.need }
            if (all) Toast.makeText(this, L.t("All done, may Allah accept it", "تمّت كلها، تقبّل الله منك"), Toast.LENGTH_LONG).show()
            else if (store.autoNext && p < entries.size - 1) rv.postDelayed({ if (pos == p) goTo(p + 1) }, 450)
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrator(): Vibrator =
        if (android.os.Build.VERSION.SDK_INT >= 31) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        else getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

    private fun buzz(done: Boolean) {
        if (!store.vibrate) return
        try {
            val v = vibrator()
            if (!v.hasVibrator()) return
            v.vibrate(if (done) VibrationEffect.createWaveform(longArrayOf(0, 45, 60, 80), -1) else VibrationEffect.createOneShot(16, 110))
        } catch (_: Exception) {}
    }

    private fun toggleFav() {
        val e = entries.getOrNull(pos) ?: return
        val on = store.toggleFav(e.section, e.index)
        Toast.makeText(this, if (on) L.t("Added to favourites", "أُضيفت إلى المفضلة") else L.t("Removed from favourites", "أُزيلت من المفضلة"), Toast.LENGTH_SHORT).show()
        paint()
    }

    private fun onOff(b: Boolean) = if (b) L.t("On", "مفعّل") else L.t("Off", "متوقف")

    private fun menu() {
        showQuranSheet(this, th, L.t("Azkar", "الأذكار"), null, listOf(
            SheetItem(R.drawable.ic_q_volume, L.t("Vibrate when counting", "الاهتزاز عند العدّ"), onOff(store.vibrate)) { store.vibrate = !store.vibrate },
            SheetItem(R.drawable.ic_q_next, L.t("Go to the next card automatically", "الانتقال التلقائي للبطاقة التالية"), onOff(store.autoNext)) { store.autoNext = !store.autoNext },
            SheetItem(R.drawable.ic_q_sun, L.t("Keep the screen on", "إبقاء الشاشة مضاءة"), onOff(store.keepAwake)) {
                store.keepAwake = !store.keepAwake
                if (store.keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            },
            SheetItem(R.drawable.ic_q_font, L.t("Text font", "خط النصوص"), AzkarFonts.current(this).name) { fontPage() }.keep(),
            SheetItem(R.drawable.ic_q_range, L.t("Text size", "حجم النص"), AzkarFonts.sizes[AzkarFonts.sizeIndex(this)].name) { sizePage() }.keep(),
            SheetItem(R.drawable.ic_q_bell, L.t("Reminders", "التذكيرات")) { AzkarReminders.show(this, th) },
            SheetItem(R.drawable.ic_q_repeat, L.t("Start today's count again", "إعادة عدّ اليوم من البداية")) {
                entries.forEach { store.setCount(it.section, it.index, 0) }
                refreshAll(); goTo(0)
            }
        ), grid = false)
    }

    /** The cards are drawn again with the new font or size, on the same card. */
    private fun restyle() { rv.adapter?.notifyDataSetChanged(); rv.post { refreshAll() } }

    /** Each font is shown in itself; tapping one applies it at once and the sheet stays open. */
    private fun fontPage() {
        val cur = AzkarFonts.current(this).id
        val items = ArrayList<SheetItem>()
        for (o in AzkarFonts.all) items += SheetItem(0, o.name, o.desc) { AzkarFonts.set(this, o.id); restyle(); fontPage() }
            .sel(o.id == cur).font(AzkarFonts.typeface(this, o, true)).keep()
        items += SheetItem(R.drawable.ic_q_back, L.t("Back", "رجوع"), null) { menu() }.keep()
        showQuranSheet(this, th, L.t("Text font", "خط النصوص"), L.t("For the azkar and duaa cards. Verses keep the Quran font.", "لبطاقات الأذكار والأدعية. تبقى الآيات بخط المصحف."), items, grid = false)
    }

    private fun sizePage() {
        showQuranChoices(this, th, L.t("Text size", "حجم النص"), null, AzkarFonts.sizes.map { it.name }, AzkarFonts.sizeIndex(this),
            { i -> AzkarFonts.setSize(this, i); restyle(); sizePage() }, { menu() })
    }

    /** Hold the text of a card: a small sheet to copy the dua alone or the whole card with its hadith and source. */
    private fun copySheet(e: AzkarEntry) {
        fun copy(full: Boolean) {
            val text = AzkarCards.copyText(this, e.card, full)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("azkar", text))
            Toast.makeText(this, L.t("Copied", "تم النسخ"), Toast.LENGTH_SHORT).show()
        }
        showQuranSheet(this, th, L.t("Copy", "نسخ"), null, listOf(
            SheetItem(R.drawable.ic_q_copy, L.t("Copy the text", "نسخ النص"), L.t("The dua or dhikr only", "الدعاء أو الذكر فقط")) { copy(false) },
            SheetItem(R.drawable.ic_q_copy, L.t("Copy the whole card", "نسخ البطاقة كاملة"), L.t("With the hadith and the source", "مع الحديث والمصدر")) { copy(true) }
        ), grid = false)
    }

    override fun onPause() {
        super.onPause()
        // leaving on the last card: the next visit starts from the first one
        if (sectionId != FAVS && entries.isNotEmpty() && pos >= entries.size - 1) store.setResume(sectionId, 0)
        com.pdfreader.app.widget.AzkarWidget.refresh(this)
    }

    override fun onDestroy() { handles.clear(); super.onDestroy() }

    companion object {
        const val EXTRA_MORNING = "morning"
        const val EXTRA_SECTION = "section"
        const val EXTRA_POS = "pos"
        const val FAVS = "favs"
        fun open(ctx: Context, section: String, pos: Int = -1) {
            val i = Intent(ctx, AzkarReaderActivity::class.java).putExtra(EXTRA_SECTION, section)
            if (pos >= 0) i.putExtra(EXTRA_POS, pos)
            ctx.startActivity(i)
        }
    }
}
