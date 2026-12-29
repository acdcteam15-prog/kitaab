package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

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
import androidx.core.view.ViewCompat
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

    private var auto: QuranAutoScroll? = null
    private var barsBeforeAuto = true

    override val autoBars get() = false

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
    private var cutTop = 0                       // px of the top camera band, used by the page header in full screen
    private var cutRect: android.graphics.RectF? = null
    private var statusH = 0
    private val backWhenHidden = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {      // first Back ends the auto scroll or brings the bars back, the next one leaves
            if (auto?.active == true) { barsBeforeAuto = true; auto?.stop() } else setBars(true)
        }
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

    private val th by lazy { QuranThemes.reader(this) }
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
        // The page draws under the camera cutout and the bars: the window is ours, the system bars are padded in by hand
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val grad = com.pdfreader.app.ui.base.Gradients.on(this) && !th.custom       // the theme's gradient behind the mushaf page
        val stops = com.pdfreader.app.ui.base.Gradients.pageColors(th.bg, th.accent)
        window.setBackgroundDrawable(pageFill(th, this))
        window.statusBarColor = if (grad) stops.first() else th.bg
        window.navigationBarColor = if (grad) stops.last() else th.bg
        val frame = FrameLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL; background = pageFill(th, this@QuranReaderActivity) }
        val col = QuranUi.vertical(this)

        val top = QuranUi.horizontal(this).apply {
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            if (!grad) setBackgroundColor(th.bg)
        }
        top.addView(iconRes(this, R.drawable.ic_q_back, L.t("Back", "رجوع"), th.ink) { finish() })
        titleKey = -1L
        titleView = TextView(this).apply { setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); maxLines = 2; setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0) }
        top.addView(titleView, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(iconRes(this, R.drawable.ic_q_autoscroll, L.t("Auto scroll", "التمرير التلقائي"), th.ink) { toggleAutoScroll() })
        top.addView(iconRes(this, R.drawable.ic_q_search, L.t("Search and go to", "بحث وانتقال"), th.ink) { showGoTo() })
        top.addView(iconRes(this, R.drawable.ic_q_more, L.t("Menu", "القائمة"), th.ink) { showMenu() })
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
                if (auto?.active == true) return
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
        bar.addView(iconRes(this, R.drawable.ic_q_next, L.t("Previous ayah", "الآية السابقة"), th.ink, 40) { skip(-1) })
        playBtn = iconRes(this, R.drawable.ic_q_play, L.t("Play", "تشغيل"), th.onAccent, 48) { togglePlay() }.apply {
            background = accentFill(th.accent, 24f, this@QuranReaderActivity)
            val p = (12 * d).toInt(); setPadding(p, p, p, p)
            (layoutParams as LinearLayout.LayoutParams).setMargins((4 * d).toInt(), 0, (4 * d).toInt(), 0)
        }
        bar.addView(playBtn)
        bar.addView(iconRes(this, R.drawable.ic_q_prev, L.t("Next ayah", "الآية التالية"), th.ink, 40) { skip(+1) })
        nowText = TextView(this).apply {
            setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f); maxLines = 2
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            setOnClickListener { if (playingG >= 0) jumpTo(playingG) }
        }
        bar.addView(nowText, QuranUi.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconRes(this, R.drawable.ic_q_repeat, L.t("Play a passage with repeat", "تشغيل مقطع مع تكرار"), th.accent, 40) { showRangeDialog(currentTopG()) })
        bar.addView(iconRes(this, R.drawable.ic_q_stop, L.t("Stop", "إيقاف"), th.inkSoft, 40) { controller?.stop(); controller?.clearMediaItems() })
        frame.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            .apply { setMargins((14 * d).toInt(), 0, (14 * d).toInt(), (14 * d).toInt()) })
        playerBar = bar
        auto = QuranAutoScroll(autoHost, th).also { it.addBar(frame) }
        onBackPressedDispatcher.addCallback(this, backWhenHidden)
        pager.clipToPadding = true
        pager.setPadding(0, 0, 0, if (pageMode) QuranUi.dp(this, 82) else 0)
        applyKeepOn()

        WindowCompat.getInsetsController(window, window.decorView).apply { isAppearanceLightStatusBars = th.id != "night"; isAppearanceLightNavigationBars = th.id != "night" }
        // draw into the camera cutout, and keep its size so the page's top line can use that band in full screen
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        ViewCompat.setOnApplyWindowInsetsListener(frame) { _, ins ->
            val bars = ins.getInsets(WindowInsetsCompat.Type.statusBars())
            val sys = ins.getInsets(WindowInsetsCompat.Type.systemBars())
            frame.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            if (bars.top > 0) statusH = bars.top
            val cut = ins.displayCutout
            val r = cut?.boundingRects?.firstOrNull { it.top <= 0 && it.bottom > 0 }
            val newTop = maxOf(cut?.safeInsetTop ?: 0, statusH)
            val newRect = r?.let { android.graphics.RectF(it) }
            if (newTop != cutTop || newRect != cutRect) { cutTop = newTop; cutRect = newRect; if (!barsShown) pageAdapter.notifyDataSetChanged() }
            ins
        }
        setContentView(frame)
        connectPlayer()
    }

    private var titleKey = -1L

    private fun updateTitle() {
        val g = currentTopG()
        val s = idx.surahOf(g)
        val q = idx.quarterOf(g)
        val pageNo = if (pageMode) pageIndexNow() + 1 else idx.pageOf(g)
        // asked on every frame of a scroll: the line is written again only when something in it changed
        val key = ((s.number * 1000L + pageNo) * 1000L + q) * 100L + idx.juzOf(g)
        if (key == titleKey) return
        titleKey = key
        val ar = QuranIndex::toArabicDigits
        val sb = SpannableStringBuilder(L.t("Surah ${s.name}\n", "سورة ${s.name}\n"))
        sb.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, sb.length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(RelativeSizeSpan(1.12f), 0, sb.length - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val st = sb.length
        sb.append(L.t("Juz ${idx.juzOf(g)} · Hizb ${(q - 1) / 4 + 1} · page $pageNo", "الجزء ${ar(idx.juzOf(g))} · الحزب ${ar((q - 1) / 4 + 1)} · صفحة ${ar(pageNo)}"))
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

    /** Scrolling stopped: remember the place, and move the khatma on when you are reading on from it. */
    private fun onSettled() = saveProgress(currentTopG())

    private fun onPageSettled() {
        val p = pageIndexNow()
        saveProgress(hafsOf(layoutNow.startAyah[p]))
        if (autoHide && barsShown && pageMode && System.currentTimeMillis() - lastUserScroll < 4000) setBars(false)
    }

    private fun saveProgress(first: Int) {
        val now = System.currentTimeMillis()
        store.edit { st ->
            st.setLast(first, now)   // the khitma progress mark moves only when you set it (ayah actions → تقدم الختمة)
        }
    }

    private fun jumpTo(g: Int, flash: Boolean = false) {
        auto?.moved()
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

    // ── Auto scroll ───────────────────────────────────────────────────────────

    private fun toggleAutoScroll() {
        val a = auto ?: return
        if (a.active) a.stop() else a.start()
    }

    private val autoHost = object : QuranAutoScroll.Host {
        override val activity get() = this@QuranReaderActivity
        override val glidingPages get() = pageMode

        override fun beginGlide(): RecyclerView {
            barsBeforeAuto = barsShown
            if (!pageMode) { updatePlayerBar(); return list }
            // the pages stand one under the other, without snapping, so they can flow
            val p = pageIndexNow()
            snap?.attachToRecyclerView(null)
            pagerLm.orientation = LinearLayoutManager.VERTICAL
            pager.stopScroll()
            setBars(false)
            pagerLm.scrollToPositionWithOffset(p, 0)
            return pager
        }

        override fun endGlide() {
            if (pageMode) {
                val middle = pager.findChildViewUnder(pager.width / 2f, pager.height / 2f)
                val p = middle?.let { pager.getChildAdapterPosition(it) }?.takeIf { it >= 0 } ?: pageIndexNow()
                pagerLm.orientation = if (turnStyle == "v") LinearLayoutManager.VERTICAL else LinearLayoutManager.HORIZONTAL
                attachSnap()
                setBars(barsBeforeAuto)
                pager.scrollToPosition(p)
                pager.post { updateTitle(); onPageSettled() }
            } else {
                updatePlayerBar()
                onSettled()
            }
            applyKeepOn()
        }

        override fun rested() = applyKeepOn()

        override fun stopPosition(juz: Boolean): Int {
            fun endOf(g: Int): Int {
                if (!juz) return idx.surahOf(g).end
                var e = g
                while (e + 1 < QuranIndex.TOTAL && idx.juzOf(e + 1) == idx.juzOf(g)) e++
                return e
            }
            fun positionOf(g: Int) = if (pageMode) layoutNow.lastPageOfAyah(localOf(g)) else gToRow[g]
            val seen = if (pageMode) pageIndexNow() else lm.findLastCompletelyVisibleItemPosition()
            var end = endOf(currentTopG())
            // one that ends on what is already on the screen: go on to the next
            while (positionOf(end) <= seen && end + 1 < QuranIndex.TOTAL) end = endOf(end + 1)
            return positionOf(end)
        }

        override fun glided() { lastTouch = System.currentTimeMillis() }
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val a = auto
        if (a != null && a.active && a.volumeKeys && controller?.isPlaying != true && isVolume(keyCode)) {
            if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) a.faster() else a.slower()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val a = auto
        if (a != null && a.active && a.volumeKeys && controller?.isPlaying != true && isVolume(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun isVolume(k: Int) = k == android.view.KeyEvent.KEYCODE_VOLUME_UP || k == android.view.KeyEvent.KEYCODE_VOLUME_DOWN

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
                (box.getChildAt(0) as TextView).text = L.t("Surah ${s.name}", "سورة ${s.name}")
                (box.getChildAt(1) as TextView).text =
                    L.t("${QuranOrigin.name(s.meccan)} · ${s.ayahCount} ayat · number ${s.number}", "${QuranOrigin.name(s.meccan)} · آياتها ${QuranIndex.toArabicDigits(s.ayahCount)} · ترتيبها ${QuranIndex.toArabicDigits(s.number)}")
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
            val label = if ((q - 1) % 8 == 0) L.t("۞ Juz ${idx.juzOf(g)} ", "۞ الجزء ${QuranIndex.toArabicDigits(idx.juzOf(g))} ") else "۞ "
            sb.append(label, ForegroundColorSpan(accent), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val textStart = sb.length
        sb.append(QuranFonts.fix(this, ayat[g]))
        if (QuranWaqf.colored(this)) QuranWaqf.colorMarks(sb, textStart, accent)
        hlQuery?.let { q ->
            val hl = (accent and 0x00FFFFFF) or 0x66000000
            for (r in ArabicText.highlight(ayat[g], QuranData.searchLine(this, g), q, hlWhole))
                sb.setSpan(BackgroundColorSpan(hl), textStart + r.first, textStart + r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val markAt = sb.length
        sb.append("\u00A0" + QuranFonts.endMark(this, idx.ayahOf(g)), ForegroundColorSpan(accent), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        QuranFonts.markFace(this)?.let { sb.setSpan(QuranTypefaceSpan(it), markAt, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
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
        override val topBand get() = if (!barsShown && pageMode) (if (cutTop > 0) cutTop else QuranUi.dp(this@QuranReaderActivity, 24)) else 0
        override val notch get() = if (!barsShown && pageMode) cutRect else null
        override val theme get() = th
        override fun words(g: Int): List<String> = wordCache[g] ?: QuranFonts.fix(this@QuranReaderActivity, (reading?.ayat ?: ayat)[g]).split(' ').also { wordCache[g] = it }
        override fun ayahNumber(g: Int) = reading?.ayahNumber(g) ?: idx.ayahOf(g)
        override fun isSajda(g: Int) = reading == null && idx.isSajda(g)   // a reading's own text already carries its sajda sign
        override fun sajdaWords(g: Int) = if (reading == null) QuranSajda.words(g) else null
        override fun surahName(n: Int) = idx.surahs[(n - 1).coerceIn(0, 113)].name
        override fun surahOrigin(n: Int) = QuranOrigin.name(idx.surahs[(n - 1).coerceIn(0, 113)].meccan)
        override fun surahAyat(n: Int) = (reading?.ayahCount(n.coerceIn(1, 114)) ?: idx.surahs[(n - 1).coerceIn(0, 113)].ayahCount)
            .let { L.t("$it ayat", "آياتها $it") }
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
        override fun headerLeft(page: Int) = L.t("Juz ${reading?.pageJuz(page) ?: idx.juzOf(mushaf.startAyah[page])}", "الجزء ${QuranIndex.toArabicDigits(reading?.pageJuz(page) ?: idx.juzOf(mushaf.startAyah[page]))}")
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
                onWordLongPress = { g, w -> if (reading == null) showWordMeaning(g, w) }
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
        if (::pageAdapter.isInitialized) pageAdapter.notifyDataSetChanged()
        backWhenHidden.isEnabled = !show && pageMode
        val ic = WindowCompat.getInsetsController(window, window.decorView)
        ic.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (show) ic.show(WindowInsetsCompat.Type.systemBars()) else ic.hide(WindowInsetsCompat.Type.systemBars())
    }

    /**
     * The player shows with the bars, and also in full screen while a recitation is playing, then see-through so the text behind it
     * can be read. Full screen ends with a double tap or the Back button.
     */
    private fun updatePlayerBar() {
        if (auto?.active == true) {      // the auto scroll bar stands where the player stands
            playerBar?.visibility = View.GONE
            pager.setPadding(0, 0, 0, if (pageMode) QuranUi.dp(this, 70) else 0)
            return
        }
        val playing = controller?.isPlaying == true
        playerBar?.visibility = if (barsShown || !pageMode || playing) View.VISIBLE else View.GONE
        // Solid, and the page is lifted above it, so no text is ever hidden behind the player.
        playerBar?.alpha = 1f
        pager.setPadding(0, 0, 0, if (pageMode && playerBar?.visibility == View.VISIBLE) QuranUi.dp(this, 82) else 0)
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

    /** Hold a word on the mushaf page: its meaning (first time needs the internet, then it is kept on the phone). */
    private fun showWordMeaning(g: Int, word: Int) {
        val d = resources.displayMetrics.density
        val arabic = source.words(g).getOrNull(word) ?: return
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((24 * d).toInt(), (16 * d).toInt(), (24 * d).toInt(), (8 * d).toInt()); gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(TextView(this).apply {
            text = arabic; textSize = 34f; setTextColor(th.ink); typeface = QuranFonts.load(this@QuranReaderActivity); gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
        })
        val meaning = TextView(this).apply { text = "…"; textSize = 19f; setTextColor(th.accent); gravity = Gravity.CENTER; setPadding(0, (10 * d).toInt(), 0, 0) }
        val translit = TextView(this).apply { text = ""; textSize = 14f; setTextColor(th.inkSoft); gravity = Gravity.CENTER; setPadding(0, (4 * d).toInt(), 0, 0) }
        col.addView(meaning); col.addView(translit)
        col.alpha = 0f; col.scaleX = 0.94f; col.scaleY = 0.94f
        col.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
        val dlg = com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(idx.label(g)).setView(col)
            .setPositiveButton(L.t("Close", "إغلاق"), null)
            .setNeutralButton(L.t("Ayah options", "خيارات الآية")) { _, _ -> showAyahActions(g) }.create()
        dlg.show()
        lifecycleScope.launch {
            val words = WordMeaning.load(this@QuranReaderActivity, idx, g)
            val w = words?.getOrNull(word)
            if (w == null) { meaning.text = WordMeaning.offlineMessage(); meaning.textSize = 14f }
            else { meaning.text = w.meaning.ifBlank { "—" }; translit.text = w.transliteration }
        }
    }

    private fun showAyahActions(g: Int) {
        val st = store.state
        val items = mutableListOf(
            SheetItem(R.drawable.ic_q_play, L.t("Play from here", "تشغيل من هنا")) { play(QuranAudio.Plan(g, QuranIndex.TOTAL - 1, 1, 1, st.reciter)) },
            SheetItem(R.drawable.ic_q_range, L.t("Play a passage", "تشغيل مقطع")) { showRangeDialog(g) },
            SheetItem(R.drawable.ic_q_repeat_one, L.t("Repeat the ayah", "تكرار الآية")) { showRepeatOne(g) },
            SheetItem(R.drawable.ic_q_book, L.t("Tafsir and translation", "التفسير والترجمة")) { com.pdfreader.app.tafsir.TafsirActivity.open(this, g) },
            SheetItem(R.drawable.ic_q_repeat_one, L.t("Memorise", "الحفظ")) { MemorizeActivity.open(this, g) },
            SheetItem(R.drawable.ic_q_bookmark, if (g == st.progressG()) L.t("Khatma progress (here)", "تقدم الختمة (هنا)") else L.t("Khatma progress", "تقدم الختمة")) { setKhitmaProgress(g) },
            SheetItem(R.drawable.ic_q_note, if (st.noteOf(g) != null) L.t("Edit the note", "تعديل الملاحظة") else L.t("Note", "ملاحظة")) { editNote(g) },
            SheetItem(R.drawable.ic_q_copy, L.t("Copy the ayah", "نسخ الآية")) { copyAyah(g) },
            SheetItem(if (st.isBookmarked(g)) R.drawable.ic_q_star_fill else R.drawable.ic_q_star, if (st.isBookmarked(g)) L.t("In favourites", "في المفضلة") else L.t("Favourite", "المفضلة")) { toggleFavourite(g) }
        )
        val ar = QuranIndex::toArabicDigits
        showQuranSheet(this, th, idx.label(g), L.t("Page ${pageNoOf(g)} · Juz ${idx.juzOf(g)}", "صفحة ${ar(pageNoOf(g))} · الجزء ${ar(idx.juzOf(g))}"), items, grid = true)
    }

    /** The favourite ayahs are listed on the Quran page and in their home-screen widget. */
    private fun toggleFavourite(g: Int) {
        var on = false
        store.edit { on = it.toggleBookmark(g, System.currentTimeMillis()) }
        Toast.makeText(this, if (on) L.t("Added to favourites", "أُضيفت إلى المفضلة") else L.t("Removed from favourites", "أُزيلت من المفضلة"), Toast.LENGTH_SHORT).show()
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
        Toast.makeText(this, L.t("Khatma progress $pct% — ${idx.label(g)}", "تقدم الختمة ${QuranIndex.toArabicDigits(pct)}٪ — ${idx.label(g)}"), Toast.LENGTH_SHORT).show()
    }

    /** No khitma is being tracked yet: ask when it started, then put the mark. */
    private fun startKhitmaAt(g: Int) {
        val opts = arrayOf(L.t("Today", "اليوم"), L.t("Yesterday", "أمس"), L.t("A week ago", "قبل أسبوع"), L.t("Two weeks ago", "قبل أسبوعين"), L.t("A month ago", "قبل شهر"))
        val back = longArrayOf(0, 1, 7, 14, 30)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("When did you start this khatma?", "متى بدأت هذه الختمة؟"))
            .setItems(opts) { _, i ->
                store.edit { st -> st.startKhatma(QuranStore.today() - back[i], 0, 0, System.currentTimeMillis()) }
                applyProgress(g)
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun editNote(g: Int) {
        val input = EditText(this).apply {
            setText(store.state.noteOf(g) ?: ""); minLines = 3; gravity = Gravity.TOP or Gravity.START
            textDirection = View.TEXT_DIRECTION_ANY_RTL
        }
        val box = QuranUi.vertical(this, 16).apply { addView(input) }
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Note on ${idx.label(g)}", "ملاحظة على ${idx.label(g)}")).setView(box)
            .setPositiveButton(L.t("Save", "حفظ")) { _, _ -> store.edit { it.setNote(g, input.text.toString(), System.currentTimeMillis()) }; refreshAyah(g) }
            .setNeutralButton(L.t("Delete", "حذف")) { _, _ -> store.edit { it.setNote(g, "", System.currentTimeMillis()) }; refreshAyah(g) }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun copyAyah(g: Int) {
        val s = idx.surahOf(g)
        val text = "${ayat[g]} ﴿${s.name}: ${QuranIndex.toArabicDigits(idx.ayahOf(g))}﴾"
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("آية", text))
        Toast.makeText(this, L.t("Ayah copied", "نُسخت الآية"), Toast.LENGTH_SHORT).show()
    }

    private fun showTafsir(start: Int) {
        var g = start
        val ayahTv = QuranUi.quranText(this, 22f)
        val tafTv = QuranUi.text(this, "", 16f).apply { setLineSpacing(0f, 1.35f); setTextIsSelectable(true) }
        AyahCard.style(ayahTv, th)
        val box = QuranUi.vertical(this, 18).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(ayahTv, QuranUi.lp()); addView(View(context), QuranUi.lp(ViewGroup.LayoutParams.MATCH_PARENT, QuranUi.dp(context, 12))); addView(tafTv)
        }
        val dlg = com.pdfreader.app.ui.base.SheetDialog.Builder(this).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L.t("Close", "إغلاق"), null)
            .setNeutralButton(L.t("Next ayah", "الآية التالية"), null)
            .setNegativeButton(L.t("Previous", "السابقة"), null).create()
        fun show() {
            dlg.setTitle(L.t("Simplified tafsir · ${idx.label(g)}", "التفسير الميسر · ${idx.label(g)}"))
            ayahTv.text = QuranFonts.marks(this@QuranReaderActivity, QuranFonts.fix(this@QuranReaderActivity, ayat[g]) + "\u00A0" + QuranFonts.endMark(this@QuranReaderActivity, idx.ayahOf(g)))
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
            com.pdfreader.app.ui.base.SheetDialog.Builder(this@QuranReaderActivity).setTitle(L.t("Surah ${idx.surahs[surah - 1].name}", "سورة ${idx.surahs[surah - 1].name}"))
                .setView(ScrollView(this@QuranReaderActivity).apply { addView(QuranUi.vertical(context, 18).apply { addView(tv) }) })
                .setPositiveButton(L.t("Close", "إغلاق"), null).show()
        }
    }

    // ── Go to / menu ──────────────────────────────────────────────────────────

    /** One box: a reference (2:255, البقرة 255, يس, صفحة 50) jumps there; anything else is searched as words. */
    private fun showGoTo() {
        QuranSearchUi.showSearch(this, th, hlQuery ?: "", hlWhole,
            onGo = { q, whole ->
                val ref = idx.parseReference(q)
                if (ref != null) jumpTo(ref, flash = true) else runWordSearch(q, whole)
            },
            onSurahs = {
                com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Surahs", "السور"))
                    .setItems(idx.surahs.map { "${QuranIndex.toArabicDigits(it.number)}. ${it.name}" }.toTypedArray()) { _, i -> jumpTo(idx.surahs[i].start) }
                    .show()
            },
            onJuz = {
                com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Juz", "الأجزاء"))
                    .setItems(Array(30) { L.t("Juz ${it + 1} — ${idx.label(idx.juzStarts[it])}", "الجزء ${QuranIndex.toArabicDigits(it + 1)} — ${idx.label(idx.juzStarts[it])}") }) { _, i -> jumpTo(idx.juzStarts[i]) }
                    .show()
            })
    }

    private fun runWordSearch(q: String, whole: Boolean) {
        lifecycleScope.launch {
            val hits = withContext(Dispatchers.Default) { QuranData.search(this@QuranReaderActivity, q, whole) }
            if (hits.isEmpty()) {
                Toast.makeText(this@QuranReaderActivity, L.t("No results for “$q”", "لا توجد نتائج لـ «$q»"), Toast.LENGTH_LONG).show()
                showGoTo(); return@launch
            }
            val accent = QuranUi.color(this@QuranReaderActivity, R.attr.kAccent)
            val hl = (accent and 0x00FFFFFF) or 0x66000000
            val rows = hits.map { g ->
                val t = SpannableStringBuilder(QuranFonts.fix(this@QuranReaderActivity, ayat[g]))
                for (r in ArabicText.highlight(ayat[g], QuranData.searchLine(this@QuranReaderActivity, g), q, whole))
                    t.setSpan(BackgroundColorSpan(hl), r.first, r.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                SearchHit(idx.surahOf(g).name, idx.ayahOf(g), pageNoOf(g), t) {
                    hlQuery = q; hlWhole = whole
                    refreshAll()
                    jumpTo(g, flash = true)
                }
            }
            QuranSearchUi.showResults(this@QuranReaderActivity, th, q, rows, hits.size >= 500,
                onHighlight = { hlQuery = q; hlWhole = whole; refreshAll() },
                onNew = { showGoTo() })
        }
    }

    private fun switchPageMode(on: Boolean) {
        if (!on && reading != null) {
            Toast.makeText(this, L.t("The ${Readings.byId(readingId).short} reading is shown as printed pages only; choose Hafs to see the list", "قراءة ${Readings.byId(readingId).short} تُعرض بالصفحات المطبوعة فقط؛ اختر حفصًا لعرض القائمة"), Toast.LENGTH_LONG).show(); return
        }
        auto?.stop()
        val g = currentTopG()
        pageMode = on
        list.visibility = if (on) View.GONE else View.VISIBLE
        pager.visibility = if (on) View.VISIBLE else View.GONE
        if (!on && !barsShown) setBars(true)
        updatePlayerBar()
        refreshAll()
        jumpTo(g)
    }

    private fun applyTurnStyle(style: String) {
        auto?.stop()
        val g = currentTopG()
        turnStyle = style
        pagerLm.orientation = if (style == "v") LinearLayoutManager.VERTICAL else LinearLayoutManager.HORIZONTAL
        attachSnap()
        pageAdapter.notifyDataSetChanged()
        if (pageMode) jumpTo(g)
    }

    private fun chooseTurnStyle() {
        val names = arrayOf(L.t("Swipe left / right (like a book)", "سحب يمين / يسار (مثل الكتاب)"), L.t("Scroll up / down", "تمرير أعلى / أسفل"))
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("How to turn pages", "طريقة تقليب الصفحات"))
            .setSingleChoiceItems(names, if (turnStyle == "v") 1 else 0) { d, i -> d.dismiss(); applyTurnStyle(if (i == 1) "v" else "h") }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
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
            addView(slider(L.t("Font size", "حجم الخط"), L.t("Smaller", "أصغر"), L.t("Full width", "ملء العرض"), pageSizeStep) { pageSizeStep = it; pageAdapter.notifyDataSetChanged() })
            addView(slider(L.t("Line spacing", "المسافة بين الأسطر"), L.t("Tighter", "أضيق"), L.t("Full screen", "ملء الشاشة"), pageSpaceStep) { pageSpaceStep = it; pageAdapter.notifyDataSetChanged() })
        }
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Font size and line spacing", "حجم الخط وتباعد الأسطر")).setView(root)
            .setPositiveButton(L.t("Done", "تم"), null)
            .setNeutralButton(L.t("Default", "الافتراضي")) { _, _ -> pageSizeStep = 3; pageSpaceStep = 3; pageAdapter.notifyDataSetChanged() }
            .show()
    }

    private fun showMenu() {
        val g = currentTopG()
        val s = idx.surahOf(g)
        val r = Reciters.byId(store.state.reciter)
        val recName = readingReciter()?.name ?: if (reading != null) L.t("No audio for this reading yet", "لا يوجد صوت لهذه القراءة بعد") else r.name
        fun onOff(b: Boolean) = if (b) L.t("On", "مفعّل") else L.t("Off", "متوقف")
        val items = ArrayList<SheetItem>()
        items += SheetItem(R.drawable.ic_q_autoscroll, L.t("Auto scroll", "التمرير التلقائي")) { toggleAutoScroll() }
        if (pageMode) items += SheetItem(R.drawable.ic_q_fullscreen, L.t("Full screen", "ملء الشاشة")) { setBars(false) }
        items += SheetItem(R.drawable.ic_q_book, L.t("Reading", "القراءة"), Readings.byId(readingId).short) { chooseReading() }
        items += SheetItem(R.drawable.ic_q_check, L.t("Khatma", "الختمة")) { QuranKhatma.show(this, g) { refreshAll() } }
        items += SheetItem(R.drawable.ic_q_play, L.t("Reciter", "القارئ"), recName) { chooseReciter() }
        items += SheetItem(R.drawable.ic_q_book, L.t("Display", "طريقة العرض"), if (pageMode) L.t("Full page", "صفحة كاملة") else L.t("List", "قائمة")) { switchPageMode(!pageMode) }
        items += SheetItem(R.drawable.ic_q_book, L.t("Quran font", "خط المصحف"), QuranFonts.current(this).let { L.t(it.en, it.ar) }) {
            QuranFonts.pick(this, th.ink, th.inkSoft, th.accent, th.surface) { recreate() }   // the position is saved when the screen pauses
        }
        items += SheetItem(R.drawable.ic_q_sun, L.t("Appearance", "المظهر"), th.name) { com.pdfreader.app.ui.base.AppearanceSheet.show(this, true) }
        items += SheetItem(R.drawable.ic_q_sun, L.t("Quran background", "خلفية المصحف"), QuranBackground.summary(this)) { QuranBackground.show(this, th) { recreate() } }
        items += SheetItem(R.drawable.ic_q_book, L.t("Stop marks", "علامات الوقف"), if (QuranWaqf.enabled(this)) L.t("On", "مفعّل") else L.t("Off", "متوقف")) { QuranWaqf.show(this, th) { recreate() } }
        if (pageMode) {
            items += SheetItem(R.drawable.ic_q_range, L.t("Font size and spacing", "حجم الخط والتباعد")) { showPageLook() }
            items += SheetItem(R.drawable.ic_q_next, L.t("Page turning", "التقليب"), if (turnStyle == "v") L.t("Up / down", "أعلى / أسفل") else L.t("Left / right", "يمين / يسار")) { chooseTurnStyle() }
            items += SheetItem(R.drawable.ic_q_check, L.t("Hide bars by tapping the margin", "إخفاء الأشرطة بلمس الهامش"), onOff(autoHide)) {
                autoHide = !autoHide; if (!autoHide && !barsShown) setBars(true)
            }
        } else {
            items += SheetItem(R.drawable.ic_q_range, L.t("Bigger font", "تكبير الخط")) { fontSp += 2f; refreshAll() }
            items += SheetItem(R.drawable.ic_q_range, L.t("Smaller font", "تصغير الخط")) { fontSp -= 2f; refreshAll() }
        }
        items += SheetItem(R.drawable.ic_q_check, L.t("Keep the screen on", "إبقاء الشاشة مضاءة"), onOff(keepOn)) { keepOn = !keepOn; applyKeepOn() }
        if (hlQuery != null) items += SheetItem(R.drawable.ic_q_search, L.t("Clear search highlight", "إزالة تمييز البحث")) { hlQuery = null; refreshAll() }
        if (reading == null) items += SheetItem(R.drawable.ic_q_next, L.t("Download surah ${s.name}", "تنزيل سورة ${s.name}"), L.t("Offline", "بلا إنترنت")) { downloadSurah(s) }
        items += SheetItem(R.drawable.ic_q_book, L.t("About surah ${s.name}", "تعريف بسورة ${s.name}")) { showIntro(s.number) }
        items += SheetItem(R.drawable.ic_q_stop, L.t("Delete saved recitations", "حذف التلاوات المحفوظة"), L.t("${QuranAudio.cachedBytes(this) / (1024 * 1024)} MB", "${QuranAudio.cachedBytes(this) / (1024 * 1024)} م.ب")) {
            com.pdfreader.app.ui.base.SheetDialog.Builder(this).setMessage(L.t("Delete all recitations saved on the phone?", "حذف كل التلاوات المحفوظة على الهاتف؟"))
                .setPositiveButton(L.t("Delete", "حذف")) { _, _ -> controller?.stop(); lifecycleScope.launch(Dispatchers.IO) { QuranAudio.clear(this@QuranReaderActivity) } }
                .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
        }
        showQuranSheet(this, th, L.t("Menu", "القائمة"), L.t("${s.name} · ${pageNoOf(g)}", "${s.name} · ${QuranIndex.toArabicDigits(pageNoOf(g))}"), items, grid = false)
    }

    private fun showReadingCredits() {
        val text = runCatching { assets.open("quran/readings/NOTICE.txt").bufferedReader(Charsets.UTF_8).readText() }.getOrDefault("")
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Sources of the readings and recordings", "مصادر القراءات والتسجيلات"))
            .setView(ScrollView(this).apply { addView(QuranUi.text(this@QuranReaderActivity, text, 13f).apply { setPadding(QuranUi.dp(context, 20), QuranUi.dp(context, 12), QuranUi.dp(context, 20), QuranUi.dp(context, 12)); textDirection = View.TEXT_DIRECTION_LTR }) })
            .setPositiveButton(L.t("OK", "حسنًا"), null).show()
    }

    /** Pop-up to choose the reading (qira'a): Hafs is the app's own text, the others are printed pages with their own text and font. */
    private fun chooseReading() {
        val all = Readings.all
        val names = all.map { r ->
            r.name + if (r.id != Readings.HAFS && ReadingReciters.forReading(r.id).isEmpty()) L.t("  (text only, no audio)", "  (نص بلا صوت)") else ""
        }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Choose the reading", "اختر القراءة"))
            .setSingleChoiceItems(names, all.indexOfFirst { it.id == (if (reading == null) Readings.HAFS else readingId) }.coerceAtLeast(0)) { d, i -> d.dismiss(); applyReading(all[i].id) }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun applyReading(id: String) {
        auto?.stop()
        if (id == (reading?.info?.id ?: Readings.HAFS)) return
        val g = currentTopG()
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                if (Readings.isHafs(id)) null
                else runCatching { QuranData.reading(this@QuranReaderActivity, id) to QuranData.readingFont(this@QuranReaderActivity, id) }.getOrNull()
            }
            if (!Readings.isHafs(id) && loaded == null) { Toast.makeText(this@QuranReaderActivity, L.t("Could not load this reading", "تعذّر تحميل هذه القراءة"), Toast.LENGTH_LONG).show(); return@launch }
            controller?.let { it.stop(); it.clearMediaItems() }           // a recitation of another reading would not match the text
            readingId = id; reading = loaded?.first; readingFont = loaded?.second
            wordCache.fill(null)
            pageAdapter = PageAdapter(); pager.adapter = pageAdapter
            if (!pageMode && reading != null) switchPageMode(true) else jumpTo(g)
            updateTitle()
            Toast.makeText(this@QuranReaderActivity, L.t("Reading: ${Readings.byId(id).name}", "القراءة: ${Readings.byId(id).name}"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun chooseReciter(then: (() -> Unit)? = null) {
        if (reading != null) {
            val list = ReadingReciters.forReading(readingId)
            if (list.isEmpty()) { Toast.makeText(this, L.t("There is no ayah-by-ayah recording for the ${Readings.byId(readingId).short} reading yet; the text is available to read", "لا يوجد تسجيل آية بآية لقراءة ${Readings.byId(readingId).short} بعد؛ النص متاح للقراءة"), Toast.LENGTH_LONG).show(); return }
            com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Choose the reciter — ${Readings.byId(readingId).short}", "اختر القارئ — ${Readings.byId(readingId).short}"))
                .setSingleChoiceItems(list.map { it.name }.toTypedArray(), list.indexOf(readingReciter())) { d, i ->
                    ui.edit().putString("rr_$readingId", list[i].id).apply(); d.dismiss(); then?.invoke()
                }.show()
            return
        }
        val cur = Reciters.all.indexOf(Reciters.byId(store.state.reciter))
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Choose the reciter", "اختر القارئ"))
            .setSingleChoiceItems(Reciters.all.map { it.name }.toTypedArray(), cur) { d, i ->
                store.edit { it.reciter = Reciters.all[i].id; it.reciterAt = System.currentTimeMillis() }
                d.dismiss(); then?.invoke()
            }.show()
    }

    private fun downloadSurah(s: QuranIndex.Surah) {
        val r = Reciters.byId(store.state.reciter)
        val msg = QuranUi.text(this, L.t("Downloading…", "جارٍ التنزيل…"), 15f)
        val dlg = com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Downloading surah ${s.name} — ${r.name}", "تنزيل سورة ${s.name} — ${r.name}"))
            .setView(QuranUi.vertical(this, 20).apply { addView(msg) })
            .setNegativeButton(L.t("Stop", "إيقاف")) { _, _ -> downloadJob?.cancel() }
            .setCancelable(false).show()
        downloadJob = lifecycleScope.launch {
            val failed = withContext(Dispatchers.IO) {
                QuranAudio.downloadSurah(this@QuranReaderActivity, r, s.number, s.ayahCount, { !isActive }) { d, t ->
                    runOnUiThread { msg.text = L.t("$d of $t done", "تم ${QuranIndex.toArabicDigits(d)} من ${QuranIndex.toArabicDigits(t)}") }
                }
            }
            dlg.dismiss()
            Toast.makeText(this@QuranReaderActivity,
                if (failed == 0) L.t("Surah ${s.name} saved for offline listening", "حُفظت سورة ${s.name} للاستماع بلا إنترنت") else L.t("$failed files could not be downloaded — check the connection and try again", "تعذّر تنزيل $failed ملف — تحقق من الاتصال وأعد المحاولة"),
                Toast.LENGTH_LONG).show()
        }
    }

    // ── Range & repeat ────────────────────────────────────────────────────────

    private fun showRepeatOne(g: Int) {
        val opts = intArrayOf(3, 5, 7, 10, 20, 0)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Repeat ${idx.label(g)}", "تكرار ${idx.label(g)}"))
            .setItems(opts.map { if (it == 0) L.t("Without stopping", "بلا توقف") else L.t("$it times", L.timesAr(it)) }.toTypedArray()) { _, i ->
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
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, ayahReps.map { if (it == 1) L.t("Once", "مرة واحدة") else L.t("$it times", L.timesAr(it)) })
            setSelection(ayahReps.indexOf(ui.getInt("ayahRep", 1)).coerceAtLeast(0))
        }
        val rangeRep = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, rangeReps.map { if (it == 0) L.t("Without stopping", "بلا توقف") else if (it == 1) L.t("Once", "مرة واحدة") else L.t("$it times", L.timesAr(it)) })
            setSelection(rangeReps.indexOf(ui.getInt("rangeRep", 1)).coerceAtLeast(0))
        }
        val sleepOpts = intArrayOf(0, 15, 30, 45, 60, 90)
        val sleepSp = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, sleepOpts.map { if (it == 0) L.t("Off", "إيقاف") else L.t("$it min", L.minutesAr(it)) })
            setSelection(sleepOpts.indexOf(ui.getInt("sleepMin", 0)).coerceAtLeast(0))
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
            addView(row(L.t("From surah", "من سورة"), fromS, QuranUi.text(context, L.t(" ayah ", " آية "), 14f), fromA))
            addView(row(L.t("To surah", "إلى سورة"), toS, QuranUi.text(context, L.t(" ayah ", " آية "), 14f), toA))
            addView(row(L.t("Repeat each ayah", "كرر كل آية"), ayahRep))
            addView(row(L.t("Repeat the passage", "كرر المقطع"), rangeRep))
            addView(row(L.t("Reciter", "القارئ"), reciter))
            addView(row(L.t("Stop after", "إيقاف بعد"), sleepSp))
        }
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Play a passage", "تشغيل مقطع")).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L.t("Play", "تشغيل")) { _, _ ->
                val sFrom = fromS.selectedItemPosition + 1; val sTo = toS.selectedItemPosition + 1
                val a1 = fromA.text.toString().toIntOrNull() ?: 1; val a2 = toA.text.toString().toIntOrNull() ?: 1
                if (a1 !in 1..idx.surahs[sFrom - 1].ayahCount || a2 !in 1..idx.surahs[sTo - 1].ayahCount) {
                    Toast.makeText(this, L.t("The ayah number is outside the surah", "رقم الآية خارج السورة"), Toast.LENGTH_LONG).show(); return@setPositiveButton
                }
                var g1 = idx.global(sFrom, a1); var g2 = idx.global(sTo, a2)
                if (g2 < g1) { val t = g1; g1 = g2; g2 = t }
                val ar = ayahReps[ayahRep.selectedItemPosition]; val rr = rangeReps[rangeRep.selectedItemPosition]
                ui.edit().putInt("ayahRep", ar).putInt("rangeRep", rr).putInt("sleepMin", sleepOpts[sleepSp.selectedItemPosition]).apply()
                if (reading != null) {
                    ReadingReciters.forReading(readingId).getOrNull(reciter.selectedItemPosition)?.let { ui.edit().putString("rr_$readingId", it.id).apply() }
                    play(QuranAudio.Plan(g1, g2, ar, rr, ""))
                    return@setPositiveButton
                }
                val rec = Reciters.all[reciter.selectedItemPosition].id
                if (rec != store.state.reciter) store.edit { it.reciter = rec; it.reciterAt = System.currentTimeMillis() }
                play(QuranAudio.Plan(g1, g2, ar, rr, rec))
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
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
            syncFromPlayer(c.currentMediaItem, follow = false)   // the last-played ayah must not pull the page away from where you opened
            playBtn.setImageResource(if (c.isPlaying) R.drawable.ic_q_pause else R.drawable.ic_q_play)
            updatePlayerBar()
        }, ContextCompat.getMainExecutor(this))
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { playBtn.setImageResource(if (isPlaying) R.drawable.ic_q_pause else R.drawable.ic_q_play); updatePlayerBar() }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = syncFromPlayer(mediaItem)
        override fun onPlayerError(error: PlaybackException) {
            Toast.makeText(this@QuranReaderActivity,
                L.t("Could not play the recitation: no connection, and the ayah is not saved on the phone", "تعذّر تشغيل التلاوة: لا يوجد اتصال، والآية غير محفوظة على الهاتف"), Toast.LENGTH_LONG).show()
        }
    }

    private fun syncFromPlayer(item: MediaItem?, follow: Boolean = true) {
        val old = playingG
        playingG = QuranAudio.globalOf(item?.mediaId)
        if (old >= 0) refreshAyah(old)
        if (playingG >= 0) {
            refreshAyah(playingG)
            nowText.text = (item?.mediaMetadata?.title ?: idx.label(playingG)).toString() + "\n" + (item?.mediaMetadata?.artist ?: "")
            // Follow the reciter unless you scrolled yourself in the last 8 seconds.
            if (follow && auto?.active != true && System.currentTimeMillis() - lastUserScroll > 8000) {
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
        if (c == null) { Toast.makeText(this, L.t("The player is starting… try again", "المشغل يبدأ… أعد المحاولة"), Toast.LENGTH_SHORT).show(); return }
        val rr = readingReciter()
        if (reading != null) {
            if (rr == null) { Toast.makeText(this, L.t("There is no ayah-by-ayah recording for the ${Readings.byId(readingId).short} reading yet; the text is available to read", "لا يوجد تسجيل آية بآية لقراءة ${Readings.byId(readingId).short} بعد؛ النص متاح للقراءة"), Toast.LENGTH_LONG).show(); return }
            val rp = plan.copy(reciter = rr.planId)
            if (!ReadingAudio.hasTimings(this, rr)) {
                // The verse timings (about 0.6 MB) are fetched once, then work offline.
                Toast.makeText(this, L.t("Loading the ayah timings for ${rr.name} (about 600 KB, once)…", "جارٍ تحميل توقيت آيات ${rr.name} (نحو ٦٠٠ كيلوبايت، مرة واحدة)…"), Toast.LENGTH_LONG).show()
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) { ReadingAudio.downloadTimings(this@QuranReaderActivity, rr) }
                    if (ok) sendPlay(c, rp) else Toast.makeText(this@QuranReaderActivity, L.t("Could not load the timings — check the connection and try again", "تعذّر تحميل التوقيت — تحقق من الاتصال وأعد المحاولة"), Toast.LENGTH_LONG).show()
                }
                return
            }
            sendPlay(c, rp); return
        }
        sendPlay(c, plan)
    }

    private fun sendPlay(c: MediaController, plan: QuranAudio.Plan) {
        lastUserScroll = 0
        c.sendCustomCommand(SessionCommand(QuranPlaybackService.ACTION_PLAY, Bundle.EMPTY), QuranPlaybackService.args(plan).apply { putInt("sleepMin", ui.getInt("sleepMin", 0)) })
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
        QuranAudio.skip(c, dir)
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
            append(L.t("May God accept it from you. Khatmas: ${sum.count}\n", "تقبّل الله منك. عدد الختمات: ${ar(sum.count)}\n"))
            if (r != null) {
                append(L.t("You finished it in ${r.days} days", "أتممتها في ${L.daysAr(r.days, true)}"))
                if (r.readSecs >= 60) append(L.t(" · reading time ${QuranStats.duration(r.readSecs)}", " · وقت القراءة ${QuranStats.duration(r.readSecs)}"))
                append("\n")
                if (st.khitmas.size > 1 && r.days <= sum.fastestDays) append(L.t("🏆 This is your fastest khatma!\n", "🏆 هذه أسرع ختمة لك!\n"))
                else if (sum.averageDays > 0 && st.khitmas.size > 1) append(L.t("Your average: ${sum.averageDays} days\n", "متوسطك: ${L.daysAr(sum.averageDays)}\n"))
            }
            append(L.t("Start a new khatma?", "هل تبدأ ختمة جديدة؟"))
        }
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("🎉 You completed the Holy Quran", "🎉 ختمت القرآن الكريم")).setMessage(msg)
            .setPositiveButton(L.t("New khatma", "ختمة جديدة")) { _, _ ->
                store.edit { x -> x.startKhatma(QuranStore.today(), 0, 0, System.currentTimeMillis()) }
                refreshAll()
                Toast.makeText(this, L.t("A new khatma started", "بدأت ختمة جديدة"), Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(L.t("History", "السجل")) { _, _ -> QuranHomeActivity.openHistory(this) }
            .setNegativeButton(L.t("Later", "لاحقاً"), null).show()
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
            android.view.MotionEvent.ACTION_DOWN -> auto?.touch(true)
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> auto?.touch(false)
        }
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
        auto?.pause()
        tickHandler.removeCallbacks(ticker)
        flushReadTime()
        if (::lm.isInitialized) store.edit { it.setLast(currentTopG(), System.currentTimeMillis()) }
        QuranSync.stopListening()
        QuranSync.pushNow(this)
    }

    override fun onDestroy() {
        auto?.stop()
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
