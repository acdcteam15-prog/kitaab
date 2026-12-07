package com.pdfreader.app.quran

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.GradientDrawable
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
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.view.WindowManager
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
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
        get() = ui.getBoolean("page_mode", true)
        set(v) = ui.edit().putBoolean("page_mode", v).apply()
    private lateinit var mushaf: MushafLayout
    /** The non-Hafs reading shown in the page view (null = Hafs, the app's own text). All saved state stays in Hafs numbering. */
    private var reading: ReadingData? = null
    private var readingFont: android.graphics.Typeface? = null
    private var readingId: String
        get() = ui.getString("reading", Readings.HAFS) ?: Readings.HAFS
        set(v) = ui.edit().putString("reading", v).apply()
    private val layoutNow: MushafLayout get() = reading?.layout ?: mushaf
    private fun localOf(g: Int): Int = reading?.fromHafs(g) ?: g          // entry of the shown reading holding Hafs ayah g
    private fun hafsOf(e: Int): Int = reading?.toHafs(e) ?: e             // Hafs ayah of a page-view entry
    private fun readingReciter(): ReadingReciter? {
        reading ?: return null
        val list = ReadingReciters.forReading(readingId)
        return list.firstOrNull { it.id == ui.getString("rr_$readingId", null) } ?: list.firstOrNull()
    }
    private var snap: PagerSnapHelper? = null
    private var topBar: View? = null
    private var topLineView: View? = null
    private var playerBar: View? = null
    private var barsShown = true
    private var floatBtns: View? = null
    private val backWhenHidden = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { setBars(true) }   // first Back brings the bars back, the next one leaves
    }
    /** How pages turn: swipe left/right ("h") or scroll up/down ("v"). */
    private var turnStyle: String
        get() = ui.getString("turn_style", "h") ?: "h"
        set(v) = ui.edit().putString("turn_style", v).apply()
    private var pageSizeStep: Int                 // 0..3, 3 = text fills the width
        get() = ui.getInt("page_size", 3).coerceIn(0, 3)
        set(v) = ui.edit().putInt("page_size", v.coerceIn(0, 3)).apply()
    private var pageSpaceStep: Int                // 0..3, 3 = lines spread over the whole screen
        get() = ui.getInt("page_space", 3).coerceIn(0, 3)
        set(v) = ui.edit().putInt("page_space", v.coerceIn(0, 3)).apply()
    private var keepOn: Boolean
        get() = ui.getBoolean("keep_on", false)
        set(v) = ui.edit().putBoolean("keep_on", v).apply()
    private var autoHide: Boolean
        get() = ui.getBoolean("auto_hide", false)
        set(v) = ui.edit().putBoolean("auto_hide", v).apply()
    private val sizeScales = floatArrayOf(0.78f, 0.86f, 0.93f, 1f)
    private val spaceScales = floatArrayOf(0.78f, 0.86f, 0.93f, 1f)
    private val wordCache = arrayOfNulls<List<String>>(QuranIndex.TOTAL)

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
            withContext(Dispatchers.IO) { idx = QuranData.index(this@QuranReaderActivity); ayat = QuranData.ayat(this@QuranReaderActivity); mushaf = QuranData.mushaf(this@QuranReaderActivity)
                if (!Readings.isHafs(readingId)) runCatching {
                    reading = QuranData.reading(this@QuranReaderActivity, readingId); readingFont = QuranData.readingFont(this@QuranReaderActivity, readingId)
                }.onFailure { readingId = Readings.HAFS; reading = null }
            }
            if (reading != null && !pageMode) pageMode = true       // other readings are shown as printed pages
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
        if (::adapter.isInitialized && (reading?.info?.id ?: Readings.HAFS) != readingId) applyReading(readingId)   // chosen on the Quran home screen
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
        val topLine = View(this).apply { setBackgroundColor(th.inkSoft and 0x00FFFFFF or 0x22000000) }
        col.addView(topLine, QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        topBar = top; topLineView = topLine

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

        pagerLm = LinearLayoutManager(this, if (turnStyle == "v") LinearLayoutManager.VERTICAL else LinearLayoutManager.HORIZONTAL, false)
        pager = RecyclerView(this)
        pager.layoutManager = pagerLm
        pager.itemAnimator = null
        pageAdapter = PageAdapter()
        pager.adapter = pageAdapter
        attachSnap()
        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) lastUserScroll = System.currentTimeMillis()
                if (state == RecyclerView.SCROLL_STATE_IDLE) onPageSettled()
            }
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                updateTitle()
                // Page-turn feel: the page leaving fades a little while the next one comes in.
                val vertical = pagerLm.orientation == LinearLayoutManager.VERTICAL
                for (i in 0 until rv.childCount) {
                    val c = rv.getChildAt(i)
                    val off = if (vertical) ((c.top + c.height / 2f) - rv.height / 2f) / rv.height
                              else ((c.left + c.width / 2f) - rv.width / 2f) / rv.width
                    val a = Math.abs(off).coerceAtMost(1f)
                    c.alpha = 1f - 0.4f * a
                    c.scaleX = 1f - 0.06f * a; c.scaleY = c.scaleX
                    c.cameraDistance = 12000f
                    if (vertical) { c.rotationX = off * 10f; c.rotationY = 0f } else { c.rotationY = -off * 14f; c.rotationX = 0f }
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
        playerBar = bar
        onBackPressedDispatcher.addCallback(this, backWhenHidden)
        val dens = resources.displayMetrics.density
        fun round(icon: Int, desc: String, onClick: () -> Unit) = android.widget.ImageView(this).apply {
            setImageResource(icon); setColorFilter(th.accent); contentDescription = desc
            val pad = (7 * dens).toInt(); setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor((th.surface and 0x00FFFFFF) or 0xE6000000.toInt()); setStroke((1 * dens).toInt(), (th.accent and 0x00FFFFFF) or 0x66000000) }
            elevation = 3 * dens
            setOnClickListener { onClick() }
        }
        val floats = FrameLayout(this)
        // bottom corners, inside the page footer, so they never cover a line of text
        floats.addView(round(R.drawable.ic_q_fullscreen_exit, "إظهار الأشرطة") { setBars(true) },
            FrameLayout.LayoutParams((34 * dens).toInt(), (34 * dens).toInt(), Gravity.BOTTOM or Gravity.START).apply { setMargins((8 * dens).toInt(), 0, 0, (3 * dens).toInt()) })
        floats.visibility = View.GONE
        frame.addView(floats, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        floats.isClickable = false
        floatBtns = floats
        pager.clipToPadding = true
        pager.setPadding(0, 0, 0, if (pageMode) QuranUi.dp(this, 82) else 0)
        applyKeepOn()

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
        val pageNo = if (pageMode) pageIndexNow() + 1 else idx.pageOf(g)
        sb.append("الجزء ${ar(idx.juzOf(g))} · الحزب ${ar((q - 1) / 4 + 1)} · صفحة ${ar(pageNo)}")
        sb.setSpan(ForegroundColorSpan(th.inkSoft), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(0.8f), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        titleView.text = sb
    }

    /** Printed page number of ayah [g] (1..604), as the page view numbers it. */
    private fun pageNoOf(g: Int): Int = if (::mushaf.isInitialized) layoutNow.pageOfAyah(localOf(g)) + 1 else idx.pageOf(g)

    private fun pageIndexNow(): Int =
        (pagerLm.findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: pagerLm.findFirstVisibleItemPosition()).coerceIn(0, 603)

    private fun currentTopG(): Int {
        if (!::lm.isInitialized) return store.state.lastG
        if (pageMode) return hafsOf(layoutNow.startAyah[pageIndexNow()])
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
        saveProgress(hafsOf(layoutNow.startAyah[p]), hafsOf(layoutNow.lastAyah[p]))
        if (autoHide && barsShown && pageMode && System.currentTimeMillis() - lastUserScroll < 4000) setBars(false)
    }

    private fun saveProgress(first: Int, last: Int) {
        val now = System.currentTimeMillis()
        store.edit { st ->
            st.setLast(first, now)   // the khitma progress mark moves only when you set it (ayah actions → تقدم الختمة)
        }
    }

    private fun jumpTo(g: Int, flash: Boolean = false) {
        if (flash) { flashG = g; refreshAyah(g) }
        if (pageMode) {
            pager.scrollToPosition(layoutNow.pageOfAyah(localOf(g)))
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
        val marks = (if (g == st.progressG()) " 🔖" else "") + (if (st.noteOf(g) != null) " 📝" else "")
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

    private val source = object : MushafSource {
        override val layout get() = layoutNow
        override val typeface get() = readingFont
        override val basmala get() = reading?.basmala ?: QuranData.BASMALA
        override val theme get() = th
        override fun words(g: Int): List<String> = wordCache[g] ?: (reading?.ayat ?: ayat)[g].split(' ').also { wordCache[g] = it }
        override fun ayahNumber(g: Int) = reading?.ayahNumber(g) ?: idx.ayahOf(g)
        override fun isSajda(g: Int) = reading == null && idx.isSajda(g)   // a reading's own text already carries its sajda sign
        override fun surahName(n: Int) = idx.surahs[(n - 1).coerceIn(0, 113)].name
        override fun marks(g: Int): Int {
            val st = store.state
            val rd = reading ?: return (if (g == st.progressG()) 1 else 0) or (if (st.noteOf(g) != null) 2 else 0)
            val h = rd.toHafs(g)
            return (if (rd.fromHafs(st.progressG()) == g) 1 else 0) or (if (st.noteOf(h) != null && rd.fromHafs(h) == g) 2 else 0)
        }
        override val playingG get() = this@QuranReaderActivity.playingG.let { if (it < 0) it else localOf(it) }
        override val flashG get() = this@QuranReaderActivity.flashG.let { if (it < 0) it else localOf(it) }
        override fun hlWords(g: Int): BooleanArray? {
            val q = hlQuery ?: return null
            val rd = reading
            val ranges = if (rd != null) ArabicText.highlight(rd.ayat[g], ArabicText.normalize(rd.ayat[g]), q, hlWhole)
                else ArabicText.highlight(ayat[g], QuranData.searchLine(this@QuranReaderActivity, g), q, hlWhole)
            if (ranges.isEmpty()) return null
            val ws = words(g)
            val out = BooleanArray(ws.size)
            var at = 0
            for ((i, w) in ws.withIndex()) {
                val end = at + w.length - 1
                out[i] = ranges.any { it.first <= end && it.last >= at }
                at = end + 2
            }
            return out
        }
        override fun headerLeft(page: Int) = "الجزء ${QuranIndex.toArabicDigits(reading?.pageJuz(page) ?: idx.juzOf(mushaf.startAyah[page]))}"
        override fun headerRight(page: Int) = reading?.let { idx.surahs[it.pageSurah(page) - 1].name } ?: idx.surahOf(mushaf.startAyah[page]).name
    }

    private fun attachSnap() {
        snap?.attachToRecyclerView(null)
        snap = PagerSnapHelper().also { it.attachToRecyclerView(pager) }
    }

    private inner class PageAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = MushafLayout.PAGES
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = MushafPageView(parent.context, source).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                onAyahTap = { showAyahActions(hafsOf(it)) }
                onHeaderTap = { showIntro(it) }
            }
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val v = h.itemView as MushafPageView
            v.sizeScale = sizeScales[pageSizeStep]
            v.spaceScale = spaceScales[pageSpaceStep]
            v.setPage(position)
            v.alpha = 1f; v.scaleX = 1f; v.scaleY = 1f; v.rotationY = 0f; v.rotationX = 0f
        }
    }

    /** Show or hide the header, the player and the system bars, so the page gets the whole screen. */
    private fun setBars(show: Boolean) {
        barsShown = show
        val v = if (show) View.VISIBLE else View.GONE
        topBar?.visibility = v; topLineView?.visibility = v
        updatePlayerBar()
        backWhenHidden.isEnabled = !show && pageMode
        pager.setPadding(0, 0, 0, if (show && pageMode) QuranUi.dp(this, 82) else 0)
        val ic = WindowCompat.getInsetsController(window, window.decorView)
        ic.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (show) ic.show(WindowInsetsCompat.Type.systemBars()) else ic.hide(WindowInsetsCompat.Type.systemBars())
    }

    /**
     * The player shows with the bars, and also in full screen while a recitation is playing, then see-through so the text behind it
     * can be read. The "show bars" corner button appears in full screen only when the player is not there.
     */
    private fun updatePlayerBar() {
        val playing = controller?.isPlaying == true
        val full = !barsShown && pageMode
        playerBar?.visibility = if (barsShown || !pageMode || playing) View.VISIBLE else View.GONE
        playerBar?.alpha = if (full) 0.78f else 1f
        floatBtns?.visibility = if (full && !playing) View.VISIBLE else View.GONE
    }

    private fun applyKeepOn() {
        if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun refreshAyah(g: Int) {
        if (g !in gToRow.indices) return
        if (pageMode) {
            val e = localOf(g); val lay = layoutNow
            val p = lay.pageOfAyah(e)
            pageAdapter.notifyItemRangeChanged(p, lay.lastPageOfAyah(e) - p + 1)
        } else adapter.notifyItemChanged(gToRow[g])
    }

    private fun refreshAll() { adapter.notifyDataSetChanged(); pageAdapter.notifyDataSetChanged() }

    // ── Ayah actions ──────────────────────────────────────────────────────────

    private fun showAyahActions(g: Int) {
        val st = store.state
        val items = mutableListOf(
            SheetItem(R.drawable.ic_q_play, "تشغيل من هنا") { play(QuranAudio.Plan(g, QuranIndex.TOTAL - 1, 1, 1, st.reciter)) },
            SheetItem(R.drawable.ic_q_range, "تشغيل مقطع") { showRangeDialog(g) },
            SheetItem(R.drawable.ic_q_repeat_one, "تكرار الآية") { showRepeatOne(g) },
            SheetItem(R.drawable.ic_q_book, "التفسير الميسر") { showTafsir(g) },
            SheetItem(R.drawable.ic_q_bookmark, if (g == st.progressG()) "تقدم الختمة (هنا)" else "تقدم الختمة") { setKhitmaProgress(g) },
            SheetItem(R.drawable.ic_q_note, if (st.noteOf(g) != null) "تعديل الملاحظة" else "ملاحظة") { editNote(g) },
            SheetItem(R.drawable.ic_q_copy, "نسخ الآية") { copyAyah(g) }
        )
        val ar = QuranIndex::toArabicDigits
        showQuranSheet(this, th, idx.label(g), "صفحة ${ar(pageNoOf(g))} · الجزء ${ar(idx.juzOf(g))}", items, grid = true)
    }

    // ── Khitma progress: the one mark through the Quran ───────────────────────

    /** Puts the single khitma-progress mark on ayah [g] (replacing the old one). Starts a khitma first if none is running. */
    private fun setKhitmaProgress(g: Int) {
        val k = store.state.khatma
        if (k == null || k.finished) { startKhitmaAt(g); return }
        applyProgress(g)
    }

    private fun applyProgress(g: Int) {
        val old = store.state.progressG()
        var done = false
        store.edit { st -> done = st.setProgress(g, QuranStore.today(), System.currentTimeMillis()) }
        if (old >= 0) refreshAyah(old)
        refreshAyah(g)
        if (done) { refreshAll(); khitmaFinished(); return }
        val pct = store.state.khatma?.percent() ?: 0
        Toast.makeText(this, "تقدم الختمة ${QuranIndex.toArabicDigits(pct)}٪ — ${idx.label(g)}", Toast.LENGTH_SHORT).show()
    }

    /** No khitma is being tracked yet: ask when it started, then put the mark. */
    private fun startKhitmaAt(g: Int) {
        val opts = arrayOf("اليوم", "أمس", "قبل أسبوع", "قبل أسبوعين", "قبل شهر")
        val back = longArrayOf(0, 1, 7, 14, 30)
        AlertDialog.Builder(this).setTitle("متى بدأت هذه الختمة؟")
            .setItems(opts) { _, i ->
                store.edit { st -> st.startKhatma(QuranStore.today() - back[i], 0, 0, System.currentTimeMillis()) }
                applyProgress(g)
            }
            .setNegativeButton("إلغاء", null).show()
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
                QRow(idx.label(g), t, "ص ${ar(pageNoOf(g))}", quranSubtitle = true) {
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
        if (!on && reading != null) {
            Toast.makeText(this, "قراءة ${Readings.byId(readingId).short} تُعرض بالصفحات المطبوعة فقط؛ اختر حفصًا لعرض القائمة", Toast.LENGTH_LONG).show(); return
        }
        val g = currentTopG()
        pageMode = on
        list.visibility = if (on) View.GONE else View.VISIBLE
        pager.visibility = if (on) View.VISIBLE else View.GONE
        if (!on && !barsShown) setBars(true)
        updatePlayerBar()
        pager.setPadding(0, 0, 0, if (on && barsShown) QuranUi.dp(this, 82) else 0)
        refreshAll()
        jumpTo(g)
    }

    private fun applyTurnStyle(style: String) {
        val g = currentTopG()
        turnStyle = style
        pagerLm.orientation = if (style == "v") LinearLayoutManager.VERTICAL else LinearLayoutManager.HORIZONTAL
        attachSnap()
        pageAdapter.notifyDataSetChanged()
        if (pageMode) jumpTo(g)
    }

    private fun chooseTurnStyle() {
        val names = arrayOf("سحب يمين / يسار (مثل الكتاب)", "تمرير أعلى / أسفل")
        AlertDialog.Builder(this).setTitle("طريقة تقليب الصفحات")
            .setSingleChoiceItems(names, if (turnStyle == "v") 1 else 0) { d, i -> d.dismiss(); applyTurnStyle(if (i == 1) "v" else "h") }
            .setNegativeButton("إلغاء", null).show()
    }

    /** Text size and line spacing of the printed page; the page always stays on one screen. */
    private fun showPageLook() {
        val d = resources.displayMetrics.density
        fun slider(title: String, low: String, high: String, step: Int, onChange: (Int) -> Unit): View {
            val box = QuranUi.vertical(this)
            box.addView(QuranUi.text(this, title, 14f, bold = true))
            box.addView(SeekBar(this).apply {
                max = 3; progress = step
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) onChange(p) }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            })
            val ends = QuranUi.horizontal(this)
            ends.addView(QuranUi.text(this, low, 12f, secondary = true), QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            ends.addView(QuranUi.text(this, high, 12f, secondary = true))
            box.addView(ends)
            box.setPadding(0, 0, 0, (14 * d).toInt())
            return box
        }
        val root = QuranUi.vertical(this, 20).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(slider("حجم الخط", "أصغر", "ملء العرض", pageSizeStep) { pageSizeStep = it; pageAdapter.notifyDataSetChanged() })
            addView(slider("المسافة بين الأسطر", "أضيق", "ملء الشاشة", pageSpaceStep) { pageSpaceStep = it; pageAdapter.notifyDataSetChanged() })
        }
        AlertDialog.Builder(this).setTitle("حجم الخط وتباعد الأسطر").setView(root)
            .setPositiveButton("تم", null)
            .setNeutralButton("الافتراضي") { _, _ -> pageSizeStep = 3; pageSpaceStep = 3; pageAdapter.notifyDataSetChanged() }
            .show()
    }

    private fun showMenu() {
        val g = currentTopG()
        val s = idx.surahOf(g)
        val r = Reciters.byId(store.state.reciter)
        val recName = readingReciter()?.name ?: if (reading != null) "لا يوجد صوت لهذه القراءة بعد" else r.name
        val items = (if (pageMode) listOf(SheetItem(R.drawable.ic_q_fullscreen, "ملء الشاشة (إخفاء الأشرطة)") { setBars(false) }) else emptyList()) + listOf(
            SheetItem(R.drawable.ic_q_book, "القراءة: ${Readings.byId(readingId).name}") { chooseReading() },
            SheetItem(R.drawable.ic_q_check, "الختمة: التقدم والسجل") { QuranKhatma.show(this, g) { refreshAll() } },
            SheetItem(R.drawable.ic_q_book, if (pageMode) "عرض القائمة (تمرير)" else "عرض المصحف (صفحة كاملة)") { switchPageMode(!pageMode) },
            SheetItem(R.drawable.ic_q_note, "المظهر: ${th.name} (اضغط للتغيير)") { QuranThemes.save(this, QuranThemes.next(th)); recreate() },
        ) + (if (pageMode) listOf(
            SheetItem(R.drawable.ic_q_range, "حجم الخط وتباعد الأسطر") { showPageLook() },
            SheetItem(R.drawable.ic_q_next, "طريقة التقليب: ${if (turnStyle == "v") "تمرير أعلى / أسفل" else "سحب يمين / يسار"}") { chooseTurnStyle() },
            SheetItem(R.drawable.ic_q_check, "إخفاء الأشرطة أثناء القراءة: ${if (autoHide) "مفعّل" else "متوقف"} (اضغط هامش الصفحة لإخفائها أو إظهارها)") {
                autoHide = !autoHide; if (!autoHide && !barsShown) setBars(true)
            },
        ) else listOf(
            SheetItem(R.drawable.ic_q_range, "تكبير الخط") { fontSp += 2f; refreshAll() },
            SheetItem(R.drawable.ic_q_range, "تصغير الخط") { fontSp -= 2f; refreshAll() },
        )) + listOf(
            SheetItem(R.drawable.ic_q_check, "إبقاء الشاشة مضاءة أثناء القراءة: ${if (keepOn) "مفعّل" else "متوقف"}") { keepOn = !keepOn; applyKeepOn() },
            SheetItem(R.drawable.ic_q_play, "القارئ: $recName") { chooseReciter() },
            SheetItem(R.drawable.ic_q_search, "إزالة تمييز كلمات البحث") { hlQuery = null; refreshAll() },
        ) + (if (reading == null) listOf(
            SheetItem(R.drawable.ic_q_next, "تنزيل سورة ${s.name} للاستماع بلا إنترنت") { downloadSurah(s) },
        ) else emptyList()) + listOf(
            SheetItem(R.drawable.ic_q_book, "تعريف بسورة ${s.name}") { showIntro(s.number) },
            SheetItem(R.drawable.ic_q_note, "مصادر القراءات والتسجيلات") { showReadingCredits() },
            SheetItem(R.drawable.ic_q_stop, "حذف التلاوات المحفوظة (${QuranAudio.cachedBytes(this) / (1024 * 1024)} م.ب)") {
                AlertDialog.Builder(this).setMessage("حذف كل التلاوات المحفوظة على الهاتف؟")
                    .setPositiveButton("حذف") { _, _ -> controller?.stop(); lifecycleScope.launch(Dispatchers.IO) { QuranAudio.clear(this@QuranReaderActivity) } }
                    .setNegativeButton("إلغاء", null).show()
            }
        )
        showQuranSheet(this, th, "القائمة", "${s.name} · ${QuranIndex.toArabicDigits(pageNoOf(g))}", items, grid = false)
    }

    private fun showReadingCredits() {
        val text = runCatching { assets.open("quran/readings/NOTICE.txt").bufferedReader(Charsets.UTF_8).readText() }.getOrDefault("")
        AlertDialog.Builder(this).setTitle("مصادر القراءات والتسجيلات")
            .setView(ScrollView(this).apply { addView(QuranUi.text(this@QuranReaderActivity, text, 13f).apply { setPadding(QuranUi.dp(context, 20), QuranUi.dp(context, 12), QuranUi.dp(context, 20), QuranUi.dp(context, 12)); textDirection = View.TEXT_DIRECTION_LTR }) })
            .setPositiveButton("حسنًا", null).show()
    }

    /** Pop-up to choose the reading (qira'a): Hafs is the app's own text, the others are printed pages with their own text and font. */
    private fun chooseReading() {
        val all = Readings.all
        val names = all.map { r ->
            r.name + if (r.id != Readings.HAFS && ReadingReciters.forReading(r.id).isEmpty()) "  (نص بلا صوت)" else ""
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("اختر القراءة")
            .setSingleChoiceItems(names, all.indexOfFirst { it.id == (if (reading == null) Readings.HAFS else readingId) }.coerceAtLeast(0)) { d, i -> d.dismiss(); applyReading(all[i].id) }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun applyReading(id: String) {
        if (id == (reading?.info?.id ?: Readings.HAFS)) return
        val g = currentTopG()
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                if (Readings.isHafs(id)) null
                else runCatching { QuranData.reading(this@QuranReaderActivity, id) to QuranData.readingFont(this@QuranReaderActivity, id) }.getOrNull()
            }
            if (!Readings.isHafs(id) && loaded == null) { Toast.makeText(this@QuranReaderActivity, "تعذّر تحميل هذه القراءة", Toast.LENGTH_LONG).show(); return@launch }
            controller?.let { it.stop(); it.clearMediaItems() }           // a recitation of another reading would not match the text
            readingId = id; reading = loaded?.first; readingFont = loaded?.second
            wordCache.fill(null)
            pageAdapter = PageAdapter(); pager.adapter = pageAdapter
            if (!pageMode && reading != null) switchPageMode(true) else jumpTo(g)
            updateTitle()
            Toast.makeText(this@QuranReaderActivity, "القراءة: ${Readings.byId(id).name}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun chooseReciter(then: (() -> Unit)? = null) {
        if (reading != null) {
            val list = ReadingReciters.forReading(readingId)
            if (list.isEmpty()) { Toast.makeText(this, "لا يوجد تسجيل آية بآية لقراءة ${Readings.byId(readingId).short} بعد؛ النص متاح للقراءة", Toast.LENGTH_LONG).show(); return }
            AlertDialog.Builder(this).setTitle("اختر القارئ — ${Readings.byId(readingId).short}")
                .setSingleChoiceItems(list.map { it.name }.toTypedArray(), list.indexOf(readingReciter())) { d, i ->
                    ui.edit().putString("rr_$readingId", list[i].id).apply(); d.dismiss(); then?.invoke()
                }.show()
            return
        }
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
            val rl = if (reading != null) ReadingReciters.forReading(readingId).map { it.name } else Reciters.all.map { it.name }
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, rl)
            setSelection(if (reading != null) ReadingReciters.forReading(readingId).indexOf(readingReciter()).coerceAtLeast(0)
                else Reciters.all.indexOf(Reciters.byId(store.state.reciter)))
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
                if (reading != null) {
                    ReadingReciters.forReading(readingId).getOrNull(reciter.selectedItemPosition)?.let { ui.edit().putString("rr_$readingId", it.id).apply() }
                    play(QuranAudio.Plan(g1, g2, ar, rr, ""))
                    return@setPositiveButton
                }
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
            updatePlayerBar()
        }, ContextCompat.getMainExecutor(this))
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { playBtn.setImageResource(if (isPlaying) R.drawable.ic_q_pause else R.drawable.ic_q_play); updatePlayerBar() }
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
                    val e = localOf(playingG)
                    val pg = layoutNow.pageOfAyah(e)
                    if (pageIndexNow() !in pg..layoutNow.lastPageOfAyah(e)) pager.smoothScrollToPosition(pg)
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
        val rr = readingReciter()
        if (reading != null) {
            if (rr == null) { Toast.makeText(this, "لا يوجد تسجيل آية بآية لقراءة ${Readings.byId(readingId).short} بعد؛ النص متاح للقراءة", Toast.LENGTH_LONG).show(); return }
            val rp = plan.copy(reciter = rr.planId)
            if (!ReadingAudio.hasTimings(this, rr)) {
                // The verse timings (about 0.6 MB) are fetched once, then work offline.
                Toast.makeText(this, "جارٍ تحميل توقيت آيات ${rr.name} (نحو ٦٠٠ كيلوبايت، مرة واحدة)…", Toast.LENGTH_LONG).show()
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) { ReadingAudio.downloadTimings(this@QuranReaderActivity, rr) }
                    if (ok) sendPlay(c, rp) else Toast.makeText(this@QuranReaderActivity, "تعذّر تحميل التوقيت — تحقق من الاتصال وأعد المحاولة", Toast.LENGTH_LONG).show()
                }
                return
            }
            sendPlay(c, rp); return
        }
        sendPlay(c, plan)
    }

    private fun sendPlay(c: MediaController, plan: QuranAudio.Plan) {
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

    private fun khitmaFinished() {
        val st = store.state
        val r = st.khitmas.lastOrNull()
        val sum = QuranStats.summary(st)
        val ar = QuranIndex::toArabicDigits
        val msg = buildString {
            append("تقبّل الله منك. عدد الختمات: ${ar(sum.count)}\n")
            if (r != null) {
                append("أتممتها في ${ar(r.days)} يوماً")
                if (r.readSecs >= 60) append(" · وقت القراءة ${QuranStats.duration(r.readSecs)}")
                append("\n")
                if (st.khitmas.size > 1 && r.days <= sum.fastestDays) append("🏆 هذه أسرع ختمة لك!\n")
                else if (sum.averageDays > 0 && st.khitmas.size > 1) append("متوسطك: ${ar(sum.averageDays)} يوماً\n")
            }
            append("هل تبدأ ختمة جديدة؟")
        }
        AlertDialog.Builder(this).setTitle("🎉 ختمت القرآن الكريم").setMessage(msg)
            .setPositiveButton("ختمة جديدة") { _, _ ->
                store.edit { x -> x.startKhatma(QuranStore.today(), 0, 0, System.currentTimeMillis()) }
                refreshAll()
                Toast.makeText(this, "بدأت ختمة جديدة", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("السجل") { _, _ -> QuranHomeActivity.openHistory(this) }
            .setNegativeButton("لاحقاً", null).show()
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    // Reading time: counted while the reader is open AND you touch the screen (or a recitation is playing); 15-second ticks,
    // saved every minute and when you leave. A phone left on the table with "keep screen on" does not add time.
    private val tickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var lastTouch = 0L
    private var pendingSecs = 0L
    private val ticker = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val listening = controller?.isPlaying == true
            if (listening || now - lastTouch < 90_000) pendingSecs += 15
            if (pendingSecs >= 60) flushReadTime()
            tickHandler.postDelayed(this, 15_000)
        }
    }

    private fun flushReadTime() {
        val secs = pendingSecs
        if (secs <= 0) return
        pendingSecs = 0
        store.edit(push = false) { st -> st.addReadTime(QuranStore.today(), secs, System.currentTimeMillis()) }
    }

    // Double tap ANYWHERE on the reader screen (text, margins, player) turns full screen on / off. It is watched here, not in one view,
    // so it works wherever the finger lands; the page view holds back its single tap for the same time (MushafPageView.DOUBLE_TAP_MS).
    private var dtDownX = 0f; private var dtDownY = 0f; private var dtDownT = 0L; private var dtMoved = false
    private var dtLastUpT = 0L; private var dtLastX = 0f; private var dtLastY = 0f

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        lastTouch = System.currentTimeMillis()
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { dtDownX = ev.rawX; dtDownY = ev.rawY; dtDownT = ev.eventTime; dtMoved = false }
            android.view.MotionEvent.ACTION_MOVE -> if (Math.hypot((ev.rawX - dtDownX).toDouble(), (ev.rawY - dtDownY).toDouble()) > ViewConfiguration.get(this).scaledTouchSlop) dtMoved = true
            android.view.MotionEvent.ACTION_POINTER_DOWN -> dtMoved = true
            android.view.MotionEvent.ACTION_UP -> {
                val tap = !dtMoved && ev.eventTime - dtDownT < 300
                val near = Math.hypot((ev.rawX - dtLastX).toDouble(), (ev.rawY - dtLastY).toDouble()) < 100 * resources.displayMetrics.density
                if (tap && pageMode && ::pager.isInitialized && dtLastUpT > 0 && ev.eventTime - dtLastUpT < MushafPageView.DOUBLE_TAP_MS && near) {
                    dtLastUpT = 0
                    setBars(!barsShown)
                } else if (tap) { dtLastUpT = ev.eventTime; dtLastX = ev.rawX; dtLastY = ev.rawY } else dtLastUpT = 0
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        QuranSync.listen(this) { if (::adapter.isInitialized) refreshAll() }
        lastTouch = System.currentTimeMillis()
        tickHandler.removeCallbacks(ticker)
        tickHandler.postDelayed(ticker, 15_000)
    }

    override fun onPause() {
        super.onPause()
        tickHandler.removeCallbacks(ticker)
        flushReadTime()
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

        /** Opens the mushaf at the khitma-progress mark (or where you stopped when there is none). */
        fun openMark(ctx: Context) = open(ctx, QuranStore.get(ctx).state.progressG().takeIf { it >= 0 })

        fun open(ctx: Context, g: Int? = null) = ctx.startActivity(
            Intent(ctx, QuranReaderActivity::class.java).apply { if (g != null) putExtra(EXTRA_G, g) }
        )
    }
}
