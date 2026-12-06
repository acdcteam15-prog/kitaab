package com.pdfreader.app.quran

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.AlignmentSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.Layout
import android.text.TextPaint
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.common.util.concurrent.ListenableFuture
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The mushaf: the whole Quran in one list (surah headers + ayat), Uthmani text in the Amiri Quran font.
 * Tap an ayah for its actions (play from here, play a range with repeats, tafsir, bookmark, note, copy,
 * mark the khatma read up to here). The player bar follows the reciter and highlights the ayah being recited.
 * Your position is saved as you read and as you listen; the khatma moves forward as you read on from it.
 */
class QuranReaderActivity : BaseActivity() {

    private lateinit var idx: QuranIndex
    private lateinit var ayat: List<String>
    private val store by lazy { QuranStore.get(this) }
    private val ui by lazy { getSharedPreferences("quran_ui", Context.MODE_PRIVATE) }

    private lateinit var list: RecyclerView
    private lateinit var lm: LinearLayoutManager
    private lateinit var adapter: AyahAdapter
    private lateinit var titleView: TextView
    private lateinit var playBtn: android.widget.ImageView
    private lateinit var nowText: TextView

    private lateinit var pager: RecyclerView            // mushaf page view: 604 pages, swipe like the printed mushaf
    private lateinit var pagerLm: LinearLayoutManager
    private lateinit var pageAdapter: PageAdapter
    private var pageMode: Boolean
        get() = ui.getBoolean("page_mode", false)
        set(v) = ui.edit().putBoolean("page_mode", v).apply()

    private var hlQuery: String? = null                 // words of the last search, coloured in the text
    private var hlWhole = false

    private val th by lazy { QuranThemes.current(this) }
    private var rowToG = IntArray(0)         // >= 0: first ayah of a flowing block of ayat; < 0: header of surah -value
    private var rowEnd = IntArray(0)         // last ayah of that block
    private var gToRow = IntArray(0)
    private var playingG = -1
    private var flashG = -1
    private var lastUserScroll = 0L

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var downloadJob: Job? = null

    private var fontSp: Float
        get() = ui.getFloat("font", 24f)
        set(v) = ui.edit().putFloat("font", v.coerceIn(16f, 44f)).apply()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loading = QuranUi.text(this, "…", 18f).apply { gravity = Gravity.CENTER }
        setContentView(loading)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { idx = QuranData.index(this@QuranReaderActivity); ayat = QuranData.ayat(this@QuranReaderActivity) }
            buildRows()
            buildUi()
            val start = intent.getIntExtra(EXTRA_G, -1).takeIf { it in 0 until QuranIndex.TOTAL } ?: store.state.lastG
            if (intent.hasExtra(EXTRA_G)) flashG = start
            jumpTo(start, flash = intent.hasExtra(EXTRA_G))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val g = intent.getIntExtra(EXTRA_G, -1)
        if (g >= 0 && ::adapter.isInitialized) jumpTo(g, flash = true)
    }

    /** Rows: a header per surah, then blocks of consecutive ayat (~700 letters) that flow like a mushaf page. */
    private fun buildRows() {
        val from = ArrayList<Int>(900); val to = ArrayList<Int>(900)
        val back = IntArray(QuranIndex.TOTAL)
        for (sur in idx.surahs) {
            from += -sur.number; to += -sur.number
            var start = sur.start; var chars = 0
            for (g in sur.start..sur.end) {
                chars += ayat[g].length + 6
                if (chars >= 700 || g == sur.end) {
                    for (x in start..g) back[x] = from.size
                    from += start; to += g
                    start = g + 1; chars = 0
                }
            }
        }
        rowToG = from.toIntArray(); rowEnd = to.toIntArray(); gToRow = back
    }

    // ── Layout ────────────────────────────────────────────────────────────────

    private fun buildUi() {
        val d = resources.displayMetrics.density
        val frame = FrameLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL; setBackgroundColor(th.bg) }
        val col = QuranUi.vertical(this)

        val top = QuranUi.horizontal(this).apply {
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            setBackgroundColor(th.bg)
        }
        top.addView(iconRes(this, R.drawable.ic_q_back, "رجوع", th.ink) { finish() })
        titleView = TextView(this).apply { setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); maxLines = 2; setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0) }
        top.addView(titleView, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(iconRes(this, R.drawable.ic_q_search, "بحث وانتقال", th.ink) { showGoTo() })
        top.addView(iconRes(this, R.drawable.ic_q_more, "القائمة", th.ink) { showMenu() })
        col.addView(top)
        col.addView(View(this).apply { setBackgroundColor(th.inkSoft and 0x00FFFFFF or 0x22000000) }, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, 1))

        list = RecyclerView(this)
        lm = LinearLayoutManager(this)
        list.layoutManager = lm
        list.clipToPadding = false
        list.setPadding(0, 0, 0, (100 * d).toInt())
        adapter = AyahAdapter()
        list.adapter = adapter
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) lastUserScroll = System.currentTimeMillis()
                if (state == RecyclerView.SCROLL_STATE_IDLE) onSettled()
            }
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = updateTitle()
        })

        pagerLm = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        pager = RecyclerView(this)
        pager.layoutManager = pagerLm
        pageAdapter = PageAdapter()
        pager.adapter = pageAdapter
        PagerSnapHelper().attachToRecyclerView(pager)
        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) lastUserScroll = System.currentTimeMillis()
                if (state == RecyclerView.SCROLL_STATE_IDLE) onPageSettled()
            }
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                updateTitle()
                // Page-turn feel: the page leaving fades and shrinks a little while the next one comes in.
                for (i in 0 until rv.childCount) {
                    val c = rv.getChildAt(i)
                    val off = ((c.left + c.width / 2f) - rv.width / 2f) / rv.width
                    val a = Math.abs(off).coerceAtMost(1f)
                    c.alpha = 1f - 0.45f * a
                    c.scaleX = 1f - 0.07f * a; c.scaleY = c.scaleX
                    c.rotationY = -off * 14f
                    c.cameraDistance = 12000f
                }
            }
        })
        val content = FrameLayout(this)
        content.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(pager, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        list.visibility = if (pageMode) View.GONE else View.VISIBLE
        pager.visibility = if (pageMode) View.VISIBLE else View.GONE
        col.addView(content, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        frame.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Floating rounded player
        val bar = QuranUi.horizontal(this).apply {
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            background = rounded(th.surface, 30f, this@QuranReaderActivity, th.accent and 0x00FFFFFF or 0x88000000.toInt())
            elevation = 12 * d
        }
        // RTL: the first view is on the right. "Next" points left, so it uses the ⏮-shaped icon.
        bar.addView(iconRes(this, R.drawable.ic_q_next, "الآية السابقة", th.ink, 40) { skip(-1) })
        playBtn = iconRes(this, R.drawable.ic_q_play, "تشغيل", th.onAccent, 48) { togglePlay() }.apply {
            background = rounded(th.accent, 24f, this@QuranReaderActivity)
            val p = (12 * d).toInt(); setPadding(p, p, p, p)
            (layoutParams as LinearLayout.LayoutParams).setMargins((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        }
        bar.addView(playBtn)
        bar.addView(iconRes(this, R.drawable.ic_q_prev, "الآية التالية", th.ink, 40) { skip(+1) })
        nowText = TextView(this).apply {
            setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f); maxLines = 2
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            setOnClickListener { if (playingG >= 0) jumpTo(playingG) }
        }
        bar.addView(nowText, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconRes(this, R.drawable.ic_q_repeat, "تشغيل مقطع مع تكرار", th.accent, 40) { showRangeDialog(currentTopG()) })
        bar.addView(iconRes(this, R.drawable.ic_q_stop, "إيقاف", th.inkSoft, 40) { controller?.stop(); controller?.clearMediaItems() })
        frame.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            .apply { setMargins((14 * d).toInt(), 0, (14 * d).toInt(), (14 * d).toInt()) })

        setContentView(frame)
        connectPlayer()
    }

    private fun updateTitle() {
        val g = currentTopG()
        val s = idx.surahOf(g)
        val q = idx.quarterOf(g)
        val ar = QuranIndex::toArabicDigits
        val sb = SpannableStringBuilder("سورة ${s.name}\n")
        sb.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, sb.length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(1.12f), 0, sb.length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val st = sb.length
        sb.append("الجزء ${ar(idx.juzOf(g))} · الحزب ${ar((q - 1) / 4 + 1)} · صفحة ${ar(idx.pageOf(g))}")
        sb.setSpan(ForegroundColorSpan(th.inkSoft), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(0.8f), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        titleView.text = sb
    }

    private fun pageIndexNow(): Int =
        (pagerLm.findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: pagerLm.findFirstVisibleItemPosition()).coerceIn(0, 603)

    private fun currentTopG(): Int {
        if (!::lm.isInitialized) return store.state.lastG
        if (pageMode) return idx.pageStarts[pageIndexNow()]
        var r = lm.findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: lm.findFirstVisibleItemPosition()
        if (r < 0) return store.state.lastG
        while (r < rowToG.size && rowToG[r] < 0) r++
        return rowToG.getOrElse(r) { 0 }.coerceAtLeast(0)
    }

    private fun lastVisibleG(): Int {
        var r = lm.findLastCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: lm.findLastVisibleItemPosition()
        while (r > 0 && rowToG[r] < 0) r--
        return rowEnd.getOrElse(r) { 0 }.coerceAtLeast(0)
    }

    /** Scrolling stopped: remember the place, and move the khatma on when you are reading on from it. */
    private fun onSettled() = saveProgress(currentTopG(), lastVisibleG())

    private fun onPageSettled() {
        val p = pageIndexNow()
        val first = idx.pageStarts[p]
        saveProgress(first, if (p < 603) idx.pageStarts[p + 1] - 1 else QuranIndex.TOTAL - 1)
    }

    private fun saveProgress(first: Int, last: Int) {
        val now = System.currentTimeMillis()
        store.edit { st ->
            st.setLast(first, now)
            val k = st.khatma
            if (k != null && !k.finished && first <= k.pos && last + 1 > k.pos && last - k.pos < 120) {
                if (st.advanceKhatma(last + 1, QuranStore.today(), now)) khatmaFinished()
            }
        }
    }

    private fun jumpTo(g: Int, flash: Boolean = false) {
        if (flash) { flashG = g; refreshAyah(g) }
        if (pageMode) {
            pager.scrollToPosition(idx.pageOf(g.coerceIn(0, QuranIndex.TOTAL - 1)) - 1)
            pager.post { updateTitle() }
            if (flash) pager.postDelayed({ val o = flashG; flashG = -1; if (o >= 0) refreshAyah(o) }, 2500)
            return
        }
        val row = gToRow[g.coerceIn(0, QuranIndex.TOTAL - 1)]
        // Show the surah header above the first ayah
        val target = if (rowToG.getOrElse(row - 1) { 0 } < 0) row - 1 else row
        lm.scrollToPositionWithOffset(target, QuranUi.dp(this, 8))
        list.post { updateTitle() }
        if (flash) list.postDelayed({ val o = flashG; flashG = -1; if (o >= 0) refreshAyah(o) }, 2500)
    }

    // ── Ayah rows ─────────────────────────────────────────────────────────────

    private inner class AyahAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rowToG.size
        override fun getItemViewType(position: Int) = if (rowToG[position] < 0) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = parent.context
            val d = ctx.resources.displayMetrics.density
            return if (viewType == 0) {
                val box = QuranUi.vertical(ctx).apply {
                    setPadding((18 * d).toInt(), (22 * d).toInt(), (18 * d).toInt(), (6 * d).toInt())
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                val name = QuranUi.quranText(ctx, 28f).apply {
                    setTextColor(th.accent)
                    gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER
                    background = rounded(th.banner, 16f, ctx, th.accent and 0x00FFFFFF or 0xAA000000.toInt(), 1.5f)
                    setPadding(0, (10 * d).toInt(), 0, (12 * d).toInt())
                }
                val info = TextView(ctx).apply { setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); gravity = Gravity.CENTER; setPadding(0, (6 * d).toInt(), 0, 0) }
                val bsm = QuranUi.quranText(ctx, 26f).apply { setTextColor(th.ink); gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; setPadding(0, (10 * d).toInt(), 0, 0) }
                box.addView(name, QuranUi.lp()); box.addView(info, QuranUi.lp()); box.addView(bsm, QuranUi.lp())
                object : RecyclerView.ViewHolder(box) {}
            } else {
                val tv = QuranUi.quranText(ctx, fontSp).apply {
                    setTextColor(th.ink)
                    layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setPadding((20 * d).toInt(), (4 * d).toInt(), (20 * d).toInt(), (4 * d).toInt())
                    setLineSpacing(0f, 1.75f)
                    movementMethod = LinkMovementMethod.getInstance()
                    highlightColor = 0
                    if (android.os.Build.VERSION.SDK_INT >= 26) justificationMode = android.text.Layout.JUSTIFICATION_MODE_INTER_WORD
                }
                object : RecyclerView.ViewHolder(tv) {}
            }
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val v = rowToG[position]
            if (v < 0) {
                val s = idx.surahs[-v - 1]
                val box = h.itemView as LinearLayout
                (box.getChildAt(0) as TextView).text = "سورة ${s.name}"
                (box.getChildAt(1) as TextView).text =
                    "${if (s.meccan) "مكية" else "مدنية"} · آياتها ${QuranIndex.toArabicDigits(s.ayahCount)} · ترتيبها ${QuranIndex.toArabicDigits(s.number)}"
                val b = box.getChildAt(2) as TextView
                b.visibility = if (QuranData.hasBasmalaHeader(s.number)) View.VISIBLE else View.GONE
                b.text = QuranData.BASMALA
                box.setOnClickListener { showIntro(s.number) }
                return
            }
            val tv = h.itemView as TextView
            tv.textSize = fontSp
            val sb = SpannableStringBuilder()
            for (g in v..rowEnd[position]) { appendAyah(sb, g, true); sb.append(' ') }
            tv.text = sb
        }
    }

    private fun ayahSpan(g: Int): CharSequence = SpannableStringBuilder().also { appendAyah(it, g, false) }

    /** Adds ayah [g] (text, number, markers, search highlight) to [sb]; clickable when shown inside a page. */
    private fun appendAyah(sb: SpannableStringBuilder, g: Int, clickable: Boolean) {
        val st = store.state
        val accent = th.accent
        val begin = sb.length
        if (idx.quarterStarts.binarySearch(g) >= 0 && g != 0) {
            val q = idx.quarterOf(g)
            val label = if ((q - 1) % 8 == 0) "۞ الجزء ${QuranIndex.toArabicDigits(idx.juzOf(g))} " else "۞ "
            sb.append(label, ForegroundColorSpan(accent), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val textStart = sb.length
        sb.append(ayat[g])
        hlQuery?.let { q ->
            val hl = (accent and 0x00FFFFFF) or 0x66000000
            for (r in ArabicText.highlight(ayat[g], QuranData.searchLine(this, g), q, hlWhole))
                sb.setSpan(BackgroundColorSpan(hl), textStart + r.first, textStart + r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        sb.append(" \u06DD" + QuranIndex.toArabicDigits(idx.ayahOf(g)), ForegroundColorSpan(accent), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (idx.isSajda(g)) sb.append(" ۩", ForegroundColorSpan(accent), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val marks = (if (st.isBookmarked(g)) " 🔖" else "") + (if (st.noteOf(g) != null) " 📝" else "")
        if (marks.isNotEmpty()) sb.append(marks, RelativeSizeSpan(0.6f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (clickable) {
            val end = sb.length
            if (g == playingG) sb.setSpan(BackgroundColorSpan((accent and 0x00FFFFFF) or 0x33000000), begin, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            else if (g == flashG) sb.setSpan(BackgroundColorSpan((accent and 0x00FFFFFF) or 0x22000000), begin, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) = showAyahActions(g)
                override fun updateDrawState(ds: TextPaint) { ds.isUnderlineText = false }
            }, begin, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun centered(sb: SpannableStringBuilder, text: String, scale: Float, color: Int?) {
        val st = sb.length
        sb.append(text).append('\n')
        sb.setSpan(AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(scale), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (color != null) sb.setSpan(ForegroundColorSpan(color), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun pageSpan(p: Int): CharSequence {
        val sb = SpannableStringBuilder()
        val from = idx.pageStarts[p]
        val to = if (p < 603) idx.pageStarts[p + 1] - 1 else QuranIndex.TOTAL - 1
        val accent = th.accent
        for (g in from..to) {
            if (idx.ayahOf(g) == 1) {
                val s = idx.surahOf(g)
                centered(sb, "﴿ سورة ${s.name} ﴾", 1.15f, accent)
                if (QuranData.hasBasmalaHeader(s.number)) centered(sb, QuranData.BASMALA, 1f, null)
            }
            appendAyah(sb, g, true)
            sb.append(' ')
        }
        centered(sb, "\n— ${QuranIndex.toArabicDigits(p + 1)} —", 0.7f, th.inkSoft)
        return sb
    }

    private inner class PageAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = 604
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = parent.context
            val tv = QuranUi.quranText(ctx, fontSp).apply {
                setTextColor(th.ink)
                movementMethod = LinkMovementMethod.getInstance()
                highlightColor = 0
                setPadding(QuranUi.dp(ctx, 22), QuranUi.dp(ctx, 16), QuranUi.dp(ctx, 22), QuranUi.dp(ctx, 110))
                setLineSpacing(0f, 1.75f)
                if (android.os.Build.VERSION.SDK_INT >= 26) justificationMode = android.text.Layout.JUSTIFICATION_MODE_INTER_WORD
            }
            val sv = NestedScrollView(ctx).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                addView(tv, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            return object : RecyclerView.ViewHolder(sv) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val sv = h.itemView as NestedScrollView
            val tv = sv.getChildAt(0) as TextView
            tv.textSize = fontSp
            tv.text = pageSpan(position)
            sv.scrollTo(0, 0)
            sv.alpha = 1f; sv.scaleX = 1f; sv.scaleY = 1f; sv.rotationY = 0f
        }
    }

    private fun refreshAyah(g: Int) {
        if (g !in gToRow.indices) return
        if (pageMode) pageAdapter.notifyItemChanged(idx.pageOf(g) - 1) else adapter.notifyItemChanged(gToRow[g])
    }

    private fun refreshAll() { adapter.notifyDataSetChanged(); pageAdapter.notifyDataSetChanged() }

    // ── Ayah actions ──────────────────────────────────────────────────────────

    private fun showAyahActions(g: Int) {
        val st = store.state
        val k = st.khatma
        val items = mutableListOf(
            SheetItem(R.drawable.ic_q_play, "تشغيل من هنا") { play(QuranAudio.Plan(g, QuranIndex.TOTAL - 1, 1, 1, st.reciter)) },
            SheetItem(R.drawable.ic_q_range, "تشغيل مقطع") { showRangeDialog(g) },
            SheetItem(R.drawable.ic_q_repeat_one, "تكرار الآية") { showRepeatOne(g) },
            SheetItem(R.drawable.ic_q_book, "التفسير الميسر") { showTafsir(g) },
            SheetItem(R.drawable.ic_q_bookmark, if (st.isBookmarked(g)) "إزالة العلامة" else "إضافة علامة") { toggleBookmark(g) },
            SheetItem(R.drawable.ic_q_note, if (st.noteOf(g) != null) "تعديل الملاحظة" else "ملاحظة") { editNote(g) },
            SheetItem(R.drawable.ic_q_copy, "نسخ الآية") { copyAyah(g) }
        )
        if (k != null && !k.finished && g >= k.pos) items += SheetItem(R.drawable.ic_q_check, "قرأت إلى هنا") {
            var done = false
            store.edit { done = it.advanceKhatma(g + 1, QuranStore.today(), System.currentTimeMillis()) }
            refreshAll()
            if (done) khatmaFinished() else Toast.makeText(this, "تم تحديث الختمة", Toast.LENGTH_SHORT).show()
        }
        val ar = QuranIndex::toArabicDigits
        showQuranSheet(this, th, idx.label(g), "صفحة ${ar(idx.pageOf(g))} · الجزء ${ar(idx.juzOf(g))}", items, grid = true)
    }

    private fun toggleBookmark(g: Int) {
        var on = false
        store.edit { on = it.toggleBookmark(g, System.currentTimeMillis()) }
        refreshAyah(g)
        Toast.makeText(this, if (on) "أضيفت العلامة: ${idx.label(g)}" else "أزيلت العلامة", Toast.LENGTH_SHORT).show()
    }

    private fun editNote(g: Int) {
        val input = EditText(this).apply {
            setText(store.state.noteOf(g) ?: ""); minLines = 3; gravity = Gravity.TOP or Gravity.START
            textDirection = View.TEXT_DIRECTION_ANY_RTL
        }
        val box = QuranUi.vertical(this, 16).apply { addView(input) }
        AlertDialog.Builder(this).setTitle("ملاحظة على ${idx.label(g)}").setView(box)
            .setPositiveButton("حفظ") { _, _ -> store.edit { it.setNote(g, input.text.toString(), System.currentTimeMillis()) }; refreshAyah(g) }
            .setNeutralButton("حذف") { _, _ -> store.edit { it.setNote(g, "", System.currentTimeMillis()) }; refreshAyah(g) }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun copyAyah(g: Int) {
        val s = idx.surahOf(g)
        val text = "${ayat[g]} ﴿${s.name}: ${QuranIndex.toArabicDigits(idx.ayahOf(g))}﴾"
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("آية", text))
        Toast.makeText(this, "نُسخت الآية", Toast.LENGTH_SHORT).show()
    }

    private fun showTafsir(start: Int) {
        var g = start
        val ayahTv = QuranUi.quranText(this, 22f)
        val tafTv = QuranUi.text(this, "", 16f).apply { setLineSpacing(0f, 1.35f); setTextIsSelectable(true) }
        val box = QuranUi.vertical(this, 18).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(ayahTv); addView(View(context), QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, QuranUi.dp(context, 12))); addView(tafTv)
        }
        val dlg = AlertDialog.Builder(this).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("إغلاق", null)
            .setNeutralButton("الآية التالية", null)
            .setNegativeButton("السابقة", null).create()
        fun show() {
            dlg.setTitle("التفسير الميسر · ${idx.label(g)}")
            ayahTv.text = ayat[g] + " ۝" + QuranIndex.toArabicDigits(idx.ayahOf(g))
            tafTv.text = "…"
            lifecycleScope.launch {
                val t = withContext(Dispatchers.IO) { QuranData.tafsir(this@QuranReaderActivity, g) }
                tafTv.text = t
            }
        }
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { if (g < QuranIndex.TOTAL - 1) { g++; show() } }
            dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { if (g > 0) { g--; show() } }
        }
        show(); dlg.show()
    }

    private fun showIntro(surah: Int) {
        lifecycleScope.launch {
            val t = withContext(Dispatchers.IO) { QuranData.intro(this@QuranReaderActivity, surah) }
            val tv = QuranUi.text(this@QuranReaderActivity, t, 16f).apply { setLineSpacing(0f, 1.35f); setTextIsSelectable(true) }
            AlertDialog.Builder(this@QuranReaderActivity).setTitle("سورة ${idx.surahs[surah - 1].name}")
                .setView(ScrollView(this@QuranReaderActivity).apply { addView(QuranUi.vertical(context, 18).apply { addView(tv) }) })
                .setPositiveButton("إغلاق", null).show()
        }
    }

    // ── Go to / menu ──────────────────────────────────────────────────────────

    /** One box: a reference (2:255, البقرة 255, يس, صفحة 50) jumps there; anything else is searched as words. */
    private fun showGoTo() {
        val input = EditText(this).apply {
            hint = "كلمة للبحث، أو مرجع: البقرة 255 ، 2:255 ، يس ، صفحة 50"
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setText(hlQuery ?: "")
            setSelectAllOnFocus(true)
        }
        val whole = CheckBox(this).apply { text = "كلمة كاملة"; isChecked = hlWhole }
        val box = QuranUi.vertical(this, 16).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(input); addView(whole)
        }
        val dlg = AlertDialog.Builder(this).setTitle("بحث / انتقال").setView(box)
            .setPositiveButton("بحث", null)
            .setNeutralButton("السور") { _, _ ->
                AlertDialog.Builder(this).setTitle("السور")
                    .setItems(idx.surahs.map { "${QuranIndex.toArabicDigits(it.number)}. ${it.name}" }.toTypedArray()) { _, i -> jumpTo(idx.surahs[i].start) }
                    .show()
            }
            .setNegativeButton("الأجزاء") { _, _ ->
                AlertDialog.Builder(this).setTitle("الأجزاء")
                    .setItems(Array(30) { "الجزء ${QuranIndex.toArabicDigits(it + 1)} — ${idx.label(idx.juzStarts[it])}" }) { _, i -> jumpTo(idx.juzStarts[i]) }
                    .show()
            }.create()
        fun go() {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return
            val ref = idx.parseReference(q)
            if (ref != null) { dlg.dismiss(); jumpTo(ref, flash = true); return }
            dlg.dismiss()
            runWordSearch(q, whole.isChecked)
        }
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { go() }
            input.setOnEditorActionListener { _, _, _ -> go(); true }
            input.requestFocus()
            dlg.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
        dlg.show()
    }

    private fun runWordSearch(q: String, whole: Boolean) {
        lifecycleScope.launch {
            val hits = withContext(Dispatchers.Default) { QuranData.search(this@QuranReaderActivity, q, whole) }
            val ar = QuranIndex::toArabicDigits
            if (hits.isEmpty()) {
                Toast.makeText(this@QuranReaderActivity, "لا توجد نتائج لـ «$q»", Toast.LENGTH_LONG).show()
                showGoTo(); return@launch
            }
            val accent = QuranUi.color(this@QuranReaderActivity, R.attr.kAccent)
            val hl = (accent and 0x00FFFFFF) or 0x66000000
            val adapter = QRowAdapter()
            var dlg: AlertDialog? = null
            adapter.rows = hits.map { g ->
                val t = SpannableStringBuilder(ayat[g])
                for (r in ArabicText.highlight(ayat[g], QuranData.searchLine(this@QuranReaderActivity, g), q, whole))
                    t.setSpan(BackgroundColorSpan(hl), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                QRow(idx.label(g), t, "ص ${ar(idx.pageOf(g))}", quranSubtitle = true) {
                    hlQuery = q; hlWhole = whole
                    dlg?.dismiss()
                    refreshAll()
                    jumpTo(g, flash = true)
                }
            }
            val rv = RecyclerView(this@QuranReaderActivity).apply {
                layoutManager = LinearLayoutManager(context)
                this.adapter = adapter
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            dlg = AlertDialog.Builder(this@QuranReaderActivity)
                .setTitle("«$q»: ${ar(hits.size)}${if (hits.size >= 500) "+" else ""} آية")
                .setView(rv)
                .setPositiveButton("تمييز الكلمات في المصحف") { _, _ -> hlQuery = q; hlWhole = whole; refreshAll() }
                .setNegativeButton("بحث جديد") { _, _ -> showGoTo() }
                .show()
        }
    }

    private fun switchPageMode(on: Boolean) {
        val g = currentTopG()
        pageMode = on
        list.visibility = if (on) View.GONE else View.VISIBLE
        pager.visibility = if (on) View.VISIBLE else View.GONE
        refreshAll()
        jumpTo(g)
    }

    private fun showMenu() {
        val g = currentTopG()
        val s = idx.surahOf(g)
        val r = Reciters.byId(store.state.reciter)
        val items = listOf(
            SheetItem(R.drawable.ic_q_book, if (pageMode) "عرض القائمة (تمرير)" else "عرض المصحف (صفحات)") { switchPageMode(!pageMode) },
            SheetItem(R.drawable.ic_q_note, "المظهر: ${th.name} (اضغط للتغيير)") { QuranThemes.save(this, QuranThemes.next(th)); recreate() },
            SheetItem(R.drawable.ic_q_range, "تكبير الخط") { fontSp += 2f; refreshAll() },
            SheetItem(R.drawable.ic_q_range, "تصغير الخط") { fontSp -= 2f; refreshAll() },
            SheetItem(R.drawable.ic_q_play, "القارئ: ${r.name}") { chooseReciter() },
            SheetItem(R.drawable.ic_q_search, "إزالة تمييز كلمات البحث") { hlQuery = null; refreshAll() },
            SheetItem(R.drawable.ic_q_next, "تنزيل سورة ${s.name} للاستماع بلا إنترنت") { downloadSurah(s) },
            SheetItem(R.drawable.ic_q_book, "تعريف بسورة ${s.name}") { showIntro(s.number) },
            SheetItem(R.drawable.ic_q_check, "خطة الختمة") { QuranKhatma.show(this, g) { refreshAll() } },
            SheetItem(R.drawable.ic_q_stop, "حذف التلاوات المحفوظة (${QuranAudio.cachedBytes(this) / (1024 * 1024)} م.ب)") {
                AlertDialog.Builder(this).setMessage("حذف كل التلاوات المحفوظة على الهاتف؟")
                    .setPositiveButton("حذف") { _, _ -> controller?.stop(); lifecycleScope.launch(Dispatchers.IO) { QuranAudio.clear(this@QuranReaderActivity) } }
                    .setNegativeButton("إلغاء", null).show()
            }
        )
        showQuranSheet(this, th, "القائمة", "${s.name} · ${QuranIndex.toArabicDigits(idx.pageOf(g))}", items, grid = false)
    }

    private fun chooseReciter(then: (() -> Unit)? = null) {
        val cur = Reciters.all.indexOf(Reciters.byId(store.state.reciter))
        AlertDialog.Builder(this).setTitle("اختر القارئ")
            .setSingleChoiceItems(Reciters.all.map { it.name }.toTypedArray(), cur) { d, i ->
                store.edit { it.reciter = Reciters.all[i].id; it.reciterAt = System.currentTimeMillis() }
                d.dismiss(); then?.invoke()
            }.show()
    }

    private fun downloadSurah(s: QuranIndex.Surah) {
        val r = Reciters.byId(store.state.reciter)
        val msg = QuranUi.text(this, "جارٍ التنزيل…", 15f)
        val dlg = AlertDialog.Builder(this).setTitle("تنزيل سورة ${s.name} — ${r.name}")
            .setView(QuranUi.vertical(this, 20).apply { addView(msg) })
            .setNegativeButton("إيقاف") { _, _ -> downloadJob?.cancel() }
            .setCancelable(false).show()
        downloadJob = lifecycleScope.launch {
            val failed = withContext(Dispatchers.IO) {
                QuranAudio.downloadSurah(this@QuranReaderActivity, r, s.number, s.ayahCount, { !isActive }) { d, t ->
                    runOnUiThread { msg.text = "تم ${QuranIndex.toArabicDigits(d)} من ${QuranIndex.toArabicDigits(t)}" }
                }
            }
            dlg.dismiss()
            Toast.makeText(this@QuranReaderActivity,
                if (failed == 0) "حُفظت سورة ${s.name} للاستماع بلا إنترنت" else "تعذّر تنزيل $failed ملف — تحقق من الاتصال وأعد المحاولة",
                Toast.LENGTH_LONG).show()
        }
    }

    // ── Range & repeat ────────────────────────────────────────────────────────

    private fun showRepeatOne(g: Int) {
        val opts = intArrayOf(3, 5, 7, 10, 20, 0)
        AlertDialog.Builder(this).setTitle("تكرار ${idx.label(g)}")
            .setItems(opts.map { if (it == 0) "بلا توقف" else "${QuranIndex.toArabicDigits(it)} مرات" }.toTypedArray()) { _, i ->
                val n = opts[i]
                play(if (n == 0) QuranAudio.Plan(g, g, 1, 0, store.state.reciter) else QuranAudio.Plan(g, g, n, 1, store.state.reciter))
            }.show()
    }

    private fun showRangeDialog(fromG: Int) {
        val names = idx.surahs.map { "${QuranIndex.toArabicDigits(it.number)}. ${it.name}" }
        fun spinner(sel: Int) = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, names); setSelection(sel)
        }
        val fs = idx.surahOf(fromG)
        val fromS = spinner(fs.number - 1); val fromA = QuranUi.numberField(this, idx.ayahOf(fromG))
        val toS = spinner(fs.number - 1); val toA = QuranUi.numberField(this, fs.ayahCount)
        val ayahReps = intArrayOf(1, 2, 3, 5, 7, 10, 15, 20)
        val rangeReps = intArrayOf(1, 2, 3, 5, 7, 10, 0)
        val ayahRep = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, ayahReps.map { if (it == 1) "مرة واحدة" else "${QuranIndex.toArabicDigits(it)} مرات" })
            setSelection(ayahReps.indexOf(ui.getInt("ayahRep", 1)).coerceAtLeast(0))
        }
        val rangeRep = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, rangeReps.map { if (it == 0) "بلا توقف" else if (it == 1) "مرة واحدة" else "${QuranIndex.toArabicDigits(it)} مرات" })
            setSelection(rangeReps.indexOf(ui.getInt("rangeRep", 1)).coerceAtLeast(0))
        }
        val reciter = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, Reciters.all.map { it.name })
            setSelection(Reciters.all.indexOf(Reciters.byId(store.state.reciter)))
        }
        // Changing the "to" surah sets its last ayah, so a whole surah is one tap.
        toS.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            var first = true
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (first) { first = false; return }
                toA.setText(idx.surahs[pos].ayahCount.toString())
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
        fun row(label: String, vararg views: View) = QuranUi.horizontal(this).apply {
            addView(QuranUi.text(context, label, 14f, bold = true), QuranUi.lp(QuranUi.dp(context, 92), ViewGroup.LayoutParams.WRAP_CONTENT))
            views.forEachIndexed { i, v -> addView(v, if (i == 0) QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) else QuranUi.lp(ViewGroup.LayoutParams.WRAP_CONTENT)) }
        }
        val box = QuranUi.vertical(this, 16).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(row("من سورة", fromS, QuranUi.text(context, " آية ", 14f), fromA))
            addView(row("إلى سورة", toS, QuranUi.text(context, " آية ", 14f), toA))
            addView(row("كرر كل آية", ayahRep))
            addView(row("كرر المقطع", rangeRep))
            addView(row("القارئ", reciter))
        }
        AlertDialog.Builder(this).setTitle("تشغيل مقطع").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("تشغيل") { _, _ ->
                val sFrom = fromS.selectedItemPosition + 1; val sTo = toS.selectedItemPosition + 1
                val a1 = fromA.text.toString().toIntOrNull() ?: 1; val a2 = toA.text.toString().toIntOrNull() ?: 1
                if (a1 !in 1..idx.surahs[sFrom - 1].ayahCount || a2 !in 1..idx.surahs[sTo - 1].ayahCount) {
                    Toast.makeText(this, "رقم الآية خارج السورة", Toast.LENGTH_LONG).show(); return@setPositiveButton
                }
                var g1 = idx.global(sFrom, a1); var g2 = idx.global(sTo, a2)
                if (g2 < g1) { val t = g1; g1 = g2; g2 = t }
                val ar = ayahReps[ayahRep.selectedItemPosition]; val rr = rangeReps[rangeRep.selectedItemPosition]
                ui.edit().putInt("ayahRep", ar).putInt("rangeRep", rr).apply()
                val rec = Reciters.all[reciter.selectedItemPosition].id
                if (rec != store.state.reciter) store.edit { it.reciter = rec; it.reciterAt = System.currentTimeMillis() }
                play(QuranAudio.Plan(g1, g2, ar, rr, rec))
            }.setNegativeButton("إلغاء", null).show()
    }

    // ── Player ────────────────────────────────────────────────────────────────

    private fun connectPlayer() {
        val token = SessionToken(this, ComponentName(this, QuranPlaybackService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        controllerFuture = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(playerListener)
            syncFromPlayer(c.currentMediaItem)
            playBtn.setImageResource(if (c.isPlaying) R.drawable.ic_q_pause else R.drawable.ic_q_play)
        }, ContextCompat.getMainExecutor(this))
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { playBtn.setImageResource(if (isPlaying) R.drawable.ic_q_pause else R.drawable.ic_q_play) }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = syncFromPlayer(mediaItem)
        override fun onPlayerError(error: PlaybackException) {
            Toast.makeText(this@QuranReaderActivity,
                "تعذّر تشغيل التلاوة: لا يوجد اتصال، والآية غير محفوظة على الهاتف", Toast.LENGTH_LONG).show()
        }
    }

    private fun syncFromPlayer(item: MediaItem?) {
        val old = playingG
        playingG = QuranAudio.globalOf(item?.mediaId)
        if (old >= 0) refreshAyah(old)
        if (playingG >= 0) {
            refreshAyah(playingG)
            nowText.text = (item?.mediaMetadata?.title ?: idx.label(playingG)).toString() + "\n" + (item?.mediaMetadata?.artist ?: "")
            // Follow the reciter unless you scrolled yourself in the last 8 seconds.
            if (System.currentTimeMillis() - lastUserScroll > 8000) {
                if (pageMode) {
                    val pg = idx.pageOf(playingG) - 1
                    if (pg != pageIndexNow()) pager.smoothScrollToPosition(pg)
                } else {
                    val row = gToRow[playingG]
                    if (row < lm.findFirstCompletelyVisibleItemPosition() || row > lm.findLastCompletelyVisibleItemPosition())
                        lm.scrollToPositionWithOffset(row, list.height / 4)
                }
            }
        } else nowText.text = ""
    }

    private fun play(plan: QuranAudio.Plan) {
        askNotificationPermission()
        val c = controller
        if (c == null) { Toast.makeText(this, "المشغل يبدأ… أعد المحاولة", Toast.LENGTH_SHORT).show(); return }
        lastUserScroll = 0
        c.sendCustomCommand(SessionCommand(QuranPlaybackService.ACTION_PLAY, Bundle.EMPTY), QuranPlaybackService.args(plan))
    }

    private fun togglePlay() {
        val c = controller ?: return
        when {
            c.isPlaying -> c.pause()
            c.mediaItemCount > 0 -> { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() }
            else -> play(QuranAudio.Plan(currentTopG(), QuranIndex.TOTAL - 1, 1, 1, store.state.reciter))
        }
    }

    /** Next/previous ayah, jumping over repeats of the same ayah. */
    private fun skip(dir: Int) {
        val c = controller
        if (c == null || c.mediaItemCount == 0) {
            val g = (currentTopG() + dir).coerceIn(0, QuranIndex.TOTAL - 1); jumpTo(g); return
        }
        val cur = c.currentMediaItem?.mediaId
        var i = c.currentMediaItemIndex
        if (dir > 0) { while (i < c.mediaItemCount - 1 && c.getMediaItemAt(i).mediaId == cur) i++ }
        else {
            while (i > 0 && c.getMediaItemAt(i).mediaId == cur) i--
            val prev = c.getMediaItemAt(i).mediaId
            while (i > 0 && c.getMediaItemAt(i - 1).mediaId == prev) i--
        }
        c.seekTo(i, 0); c.play()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !ui.getBoolean("asked_notif", false)) {
            ui.edit().putBoolean("asked_notif", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 41)
        }
    }

    private fun khatmaFinished() {
        AlertDialog.Builder(this).setTitle("🎉 ختمت القرآن الكريم")
            .setMessage("تقبّل الله منك. عدد الختمات: ${QuranIndex.toArabicDigits(store.state.khatmasDone)}\nهل تبدأ ختمة جديدة؟")
            .setPositiveButton("ختمة جديدة") { _, _ -> QuranKhatma.show(this, 0) { refreshAll() } }
            .setNegativeButton("لاحقاً", null).show()
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onResume() {
        super.onResume()
        QuranSync.listen(this) { if (::adapter.isInitialized) refreshAll() }
    }

    override fun onPause() {
        super.onPause()
        if (::lm.isInitialized) store.edit { it.setLast(currentTopG(), System.currentTimeMillis()) }
        QuranSync.stopListening()
        QuranSync.pushNow(this)
    }

    override fun onDestroy() {
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }   // playback continues in the service
        super.onDestroy()
    }

    companion object {
        const val EXTRA_G = "g"
        fun open(ctx: Context, g: Int? = null) = ctx.startActivity(
            Intent(ctx, QuranReaderActivity::class.java).apply { if (g != null) putExtra(EXTRA_G, g) }
        )
    }
}
