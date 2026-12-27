package com.pdfreader.app.quran

import android.content.Context
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.L

/**
 * Auto scroll of the mushaf: the pages (or the list) glide up by themselves at one of ten speeds. A finger on the screen holds it,
 * a dialog or leaving the screen pauses it. It can stop at the end of the surah, of the juz, or after some minutes.
 */
internal class QuranAutoScroll(private val host: Host, private val th: QTheme) {

    interface Host {
        val activity: android.app.Activity
        /** Makes the screen ready to glide and returns the list that will be moved. */
        fun beginGlide(): RecyclerView
        /** Puts the screen back as it was before [beginGlide]. */
        fun endGlide()
        /** The row or page where the end of the surah ([juz] false) or juz being read sits, past what is already on screen. */
        fun stopPosition(juz: Boolean): Int
        /** True when the glide runs over whole pages: it stops with the target page at the top, else with its row at the bottom. */
        val glidingPages: Boolean
        fun glided()
        /** The glide is paused: the screen may turn off again, unless the reader keeps it on. */
        fun rested()
    }

    private val ctx: Context get() = host.activity
    private val prefs by lazy { ctx.getSharedPreferences("quran_ui", Context.MODE_PRIVATE) }

    private var level: Int
        get() = prefs.getInt("auto_level", 4).coerceIn(1, SECONDS.size)
        set(v) = prefs.edit().putInt("auto_level", v.coerceIn(1, SECONDS.size)).apply()
    private var target: String
        get() = prefs.getString("auto_stop", OFF) ?: OFF
        set(v) = prefs.edit().putString("auto_stop", v).apply()
    var volumeKeys: Boolean
        get() = prefs.getBoolean("auto_volume", true)
        private set(v) = prefs.edit().putBoolean("auto_volume", v).apply()

    var active = false
        private set
    private var paused = false
    private var touching = false
    private var rv: RecyclerView? = null
    private var lastFrame = 0L
    private var carry = 0f
    private var ranMs = 0f
    private var stopAt = -1

    private var bar: LinearLayout? = null
    private lateinit var playBtn: ImageView
    private lateinit var label: TextView

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(now: Long) {
            if (!active) return
            val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1_000_000_000f).coerceAtMost(0.05f)
            lastFrame = now
            step(dt)
            if (active) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun step(dt: Float) {
        val list = rv ?: return
        if (paused || touching || !host.activity.hasWindowFocus() || list.scrollState != RecyclerView.SCROLL_STATE_IDLE || list.height == 0) return
        host.glided()
        ranMs += dt * 1000f
        val minutes = target.toIntOrNull()
        if (minutes != null && ranMs >= minutes * 60_000f) { finishAt(L.t("Time is up", "انتهى الوقت")); return }
        carry += (list.height - list.paddingTop - list.paddingBottom) * dt / SECONDS[level - 1]
        var dy = carry.toInt()
        if (dy <= 0) return
        carry -= dy
        if (stopAt >= 0) {
            val lm = list.layoutManager as LinearLayoutManager
            val view = lm.findViewByPosition(stopAt)
            val left = when {
                view == null -> if (lm.findFirstVisibleItemPosition() > stopAt) 0 else Int.MAX_VALUE
                host.glidingPages -> view.top - list.paddingTop
                else -> view.bottom - (list.height - list.paddingBottom)
            }
            if (left <= 0) { finishAt(if (target == JUZ) L.t("End of the juz", "نهاية الجزء") else L.t("End of the surah", "نهاية السورة")); return }
            dy = minOf(dy, left)
        }
        if (!list.canScrollVertically(1)) { finishAt(L.t("End of the mushaf", "نهاية المصحف")); return }
        list.scrollBy(0, dy)
    }

    private fun finishAt(why: String) {
        Toast.makeText(ctx, why, Toast.LENGTH_SHORT).show()
        setPaused(true)
        stopAt = -1
        ranMs = 0f
    }

    fun start() {
        if (active) return
        active = true
        paused = false; touching = false; carry = 0f; ranMs = 0f; lastFrame = 0L
        rv = host.beginGlide()
        bar?.visibility = View.VISIBLE
        host.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // wait for the layout of the glide before looking for the place to stop
        rv?.post { if (active) { aim(); Choreographer.getInstance().postFrameCallback(frame) } }
        refresh()
        fade()
    }

    fun stop() {
        if (!active) return
        active = false
        Choreographer.getInstance().removeFrameCallback(frame)
        bar?.visibility = View.GONE
        bar?.animate()?.cancel()
        rv = null
        host.endGlide()
    }

    fun pause() { if (active) setPaused(true) }

    private fun setPaused(p: Boolean) {
        paused = p
        if (!p) {
            lastFrame = 0L
            if (stopAt < 0) aim()
            host.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else host.rested()
        refresh()
        fade()
    }

    private fun aim() {
        stopAt = when (target) { SURAH -> host.stopPosition(false); JUZ -> host.stopPosition(true); else -> -1 }
    }

    /** The reader jumped somewhere else: the place to stop is looked for again from there. */
    fun moved() { if (active) rv?.post { if (active) aim() } }

    /** A finger on the screen holds the glide. */
    fun touch(down: Boolean) {
        if (!active) return
        touching = down
        if (!down) lastFrame = 0L
        fade()
    }

    fun faster() = speed(+1)
    fun slower() = speed(-1)
    private fun speed(by: Int) { level += by; refresh(); fade() }

    /** The bar gets faint while the text glides, so it does not cover the reading. */
    private fun fade() {
        val b = bar ?: return
        b.animate().cancel()
        b.alpha = 1f
        if (active && !paused && !touching) b.animate().alpha(0.3f).setStartDelay(3000).setDuration(400).start()
    }

    private fun refresh() {
        if (bar == null) return
        playBtn.setImageResource(if (paused) R.drawable.ic_q_play else R.drawable.ic_q_pause)
        playBtn.contentDescription = if (paused) L.t("Continue", "متابعة") else L.t("Pause", "إيقاف مؤقت")
        label.text = L.t("Speed $level of ${SECONDS.size}", "السرعة $level من ${SECONDS.size}") + "\n" + targetName(target)
    }

    private fun targetName(t: String): String = when (t) {
        SURAH -> L.t("Stops: end of surah", "يتوقف: نهاية السورة")
        JUZ -> L.t("Stops: end of juz", "يتوقف: نهاية الجزء")
        OFF -> L.t("No stop", "بلا توقف")
        else -> L.t("Stops after $t min", "يتوقف بعد ${L.minutesAr(t.toIntOrNull() ?: 0)}")
    }

    /** The bar at the bottom of the reader; hidden until [start]. */
    fun addBar(parent: FrameLayout) {
        val d = ctx.resources.displayMetrics.density
        val row = QuranUi.horizontal(ctx).apply {
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            background = rounded(th.surface, 30f, ctx, th.accent and 0x00FFFFFF or 0x88000000.toInt())
            elevation = 12 * d
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        fun sign(s: String, desc: String, onClick: () -> Unit) = TextView(ctx).apply {
            text = s; contentDescription = desc; gravity = Gravity.CENTER
            setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            layoutParams = LinearLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt())
            setOnClickListener { onClick() }
        }
        row.addView(iconRes(ctx, R.drawable.ic_q_stop, L.t("Stop auto scroll", "إيقاف التمرير التلقائي"), th.inkSoft, 40) { stop() })
        row.addView(sign("−", L.t("Slower", "أبطأ")) { slower() })
        playBtn = iconRes(ctx, R.drawable.ic_q_pause, L.t("Pause", "إيقاف مؤقت"), th.onAccent, 48) { setPaused(!paused) }.apply {
            background = accentFill(th.accent, 24f, ctx)
            val p = (12 * d).toInt(); setPadding(p, p, p, p)
        }
        row.addView(playBtn)
        row.addView(sign("+", L.t("Faster", "أسرع")) { faster() })
        label = TextView(ctx).apply {
            setTextColor(th.inkSoft); setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f); maxLines = 2
            setPadding((10 * d).toInt(), 0, (10 * d).toInt(), 0)
            setOnClickListener { options() }
        }
        row.addView(label, QuranUi.lp(0, FrameLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(iconRes(ctx, R.drawable.ic_q_more, L.t("Auto scroll options", "خيارات التمرير"), th.accent, 40) { options() })
        parent.addView(row, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            .apply { setMargins((14 * d).toInt(), 0, (14 * d).toInt(), (14 * d).toInt()) })
        bar = row
    }

    private fun options() {
        val items = ArrayList<SheetItem>()
        for (t in listOf(OFF, SURAH, JUZ, "5", "10", "20", "30")) {
            items += SheetItem(R.drawable.ic_q_stop, targetName(t), if (t == target) "✓" else null) {
                target = t; ranMs = 0f; aim(); refresh(); fade()
            }
        }
        items += SheetItem(R.drawable.ic_q_volume, L.t("Volume buttons change the speed", "أزرار الصوت تغيّر السرعة"),
            if (volumeKeys) L.t("On", "مفعّل") else L.t("Off", "متوقف")) { volumeKeys = !volumeKeys }
        showQuranSheet(ctx, th, L.t("Auto scroll", "التمرير التلقائي"), L.t("Hold the screen to pause", "ضع إصبعك على الشاشة للتوقف المؤقت"), items, grid = false)
    }

    private companion object {
        const val OFF = "off"; const val SURAH = "surah"; const val JUZ = "juz"
        /** Seconds to glide over one screen, from the slowest speed to the fastest. */
        val SECONDS = floatArrayOf(150f, 115f, 90f, 72f, 58f, 46f, 37f, 29f, 22f, 16f)
    }
}
