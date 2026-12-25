package com.pdfreader.app.quran

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.TextStyle
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The eight-pointed star of the mushaf margins, behind the number of a surah or a juz. */
internal class StarBadge(private val fill: Int, private val line: Int, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    private val star = Path()

    override fun onBoundsChange(b: android.graphics.Rect) {
        star.reset()
        val cx = b.exactCenterX(); val cy = b.exactCenterY()
        val out = min(b.width(), b.height()) / 2f - density
        val inner = out * 0.80f                                   // two squares, one turned by 45 degrees
        for (i in 0 until 16) {
            val r = if (i % 2 == 0) out else inner
            val a = Math.PI * i / 8 - Math.PI / 2
            val x = cx + (r * cos(a)).toFloat(); val y = cy + (r * sin(a)).toFloat()
            if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
        }
        star.close()
    }

    override fun draw(c: Canvas) {
        paint.style = Paint.Style.FILL; paint.color = fill; c.drawPath(star, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1.2f * density; paint.color = line; c.drawPath(star, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** The khatma as a ring that fills, with the percentage inside. */
internal class KhatmaRing(ctx: Context, private val th: QTheme) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = TextStyle.face(ctx, true); color = th.ink }
    private val oval = RectF()
    private var shown = 0f
    private var percent = -1
    private var move: ValueAnimator? = null

    fun set(p: Int) {
        if (p == percent) return
        percent = p
        contentDescription = L.t("Khatma $p%", "الختمة $p٪")
        move?.cancel()
        move = ValueAnimator.ofFloat(shown, p / 100f).apply {
            duration = 800; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { move?.end(); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val w = 7 * d
        oval.set(0f, 0f, width.toFloat(), height.toFloat()); oval.inset(w / 2, w / 2)
        paint.strokeWidth = w
        paint.color = (th.inkSoft and 0x00FFFFFF) or 0x33000000; c.drawOval(oval, paint)
        paint.color = th.accent
        // the Arabic page fills the other way round, like its text
        if (shown > 0.004f) c.drawArc(oval, -90f, (if (L.isAr()) -360f else 360f) * shown, false, paint)
        label.textSize = height * 0.25f
        c.drawText(L.t("${percent.coerceAtLeast(0)}%", "${percent.coerceAtLeast(0)}٪"), width / 2f, height / 2f - (label.ascent() + label.descent()) / 2, label)
    }
}

/** Seven bars, one for each of the last days, today at the end. A tap on a day calls [onDay] with its index (0..6). */
internal class WeekBars(ctx: Context, private val th: QTheme, private val onDay: (Int) -> Unit) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 11.5f * resources.displayMetrics.scaledDensity }
    private val plain = TextStyle.face(ctx, false)
    private val bold = TextStyle.face(ctx, true)
    private val box = RectF()
    private var days: List<QuranStats.Day> = emptyList()
    private var grow = 1f
    private var move: ValueAnimator? = null
    var picked = 6
        set(v) { field = v; invalidate() }

    init { isClickable = true; isFocusable = true }

    fun set(week: List<QuranStats.Day>) {
        val same = days.map { it.minutes } == week.map { it.minutes }
        days = week
        contentDescription = week.joinToString("، ") { "${dayName(it.day, false)} ${it.minutes}" }
        if (same) { invalidate(); return }
        move?.cancel()
        move = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 650; interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { move?.end(); super.onDetachedFromWindow() }

    private fun slot() = width / 7f
    /** Today is at the end of the line: on the left in Arabic, on the right in English. */
    private fun place(i: Int) = if (L.isAr()) 6 - i else i

    override fun onDraw(c: Canvas) {
        if (days.size != 7) return
        val foot = text.textSize * 1.7f
        val room = height - foot
        val top = days.maxOf { it.minutes }.coerceAtLeast(10)          // a short day still looks short in a quiet week
        val w = min(slot() * 0.46f, 22 * d)
        for (i in 0..6) {
            val cx = slot() * (place(i) + 0.5f)
            box.set(cx - w / 2, 0f, cx + w / 2, room)
            paint.color = (th.inkSoft and 0x00FFFFFF) or 0x1C000000
            c.drawRoundRect(box, w / 2, w / 2, paint)
            val m = days[i].minutes
            if (m > 0) {
                box.top = room - maxOf(w, room * m / top) * grow
                paint.color = if (i == picked) th.accent else (th.accent and 0x00FFFFFF) or 0x80000000.toInt()
                c.drawRoundRect(box, w / 2, w / 2, paint)
            }
            text.color = if (i == picked) th.accent else th.inkSoft
            text.typeface = if (i == picked) bold else plain
            c.drawText(dayName(days[i].day, true), cx, height - text.textSize * 0.35f, text)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && days.size == 7 && width > 0) {
            val i = place((e.x / slot()).toInt().coerceIn(0, 6))
            picked = i
            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            onDay(i)
        }
        return super.onTouchEvent(e)
    }

    companion object {
        private val shortAr = arrayOf("ن", "ث", "ر", "خ", "ج", "س", "ح")
        private val shortEn = arrayOf("M", "T", "W", "T", "F", "S", "S")
        private val longAr = arrayOf("الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")
        private val longEn = arrayOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

        fun dayName(epochDay: Long, short: Boolean): String {
            val i = java.time.LocalDate.ofEpochDay(epochDay).dayOfWeek.value - 1
            return if (short) L.t(shortEn[i], shortAr[i]) else L.t(longEn[i], longAr[i])
        }
    }
}
