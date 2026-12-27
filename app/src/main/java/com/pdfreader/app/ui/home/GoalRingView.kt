package com.pdfreader.app.ui.home

import com.pdfreader.app.ui.base.L

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.pdfreader.app.R
import com.pdfreader.app.ui.base.ThemeColors

/** Circular daily-goal progress: pages today / goal, with the count in the middle. */
class GoalRingView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {

    private val d = resources.displayMetrics.density
    // The ring sits on the header, so its text and track follow the header colours of the chosen theme
    private val onHeader = ThemeColors.get(ctx, R.attr.kOnPrimary)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 6 * d; color = ThemeColors.get(ctx, R.attr.kOnPrimaryFaint)
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 6 * d; strokeCap = Paint.Cap.ROUND; color = Color.parseColor("#F5A623")
    }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = onHeader; textAlign = Paint.Align.CENTER; textSize = 17 * d; typeface = com.pdfreader.app.ui.base.TextStyle.face(context, true)
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeColors.get(ctx, R.attr.kOnPrimarySoft); textAlign = Paint.Align.CENTER; textSize = 9 * d
    }
    private val oval = RectF()
    private var shown = 0f      // animated fraction
    private var pages = 0
    private var goal = 20

    fun set(pagesToday: Int, dailyGoal: Int, animate: Boolean = true) {
        pages = pagesToday; goal = dailyGoal.coerceAtLeast(1)
        val target = (pages.toFloat() / goal).coerceIn(0f, 1f)
        contentDescription = L.t("$pages of $goal pages today", "$pages من ${L.pagesAr(goal, true)} اليوم")
        if (!animate) { shown = target; invalidate(); return }
        ValueAnimator.ofFloat(shown, target).apply {
            duration = 700; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val pad = arc.strokeWidth / 2 + d
        oval.set(pad, pad, width - pad, height - pad)
        c.drawOval(oval, track)
        arc.color = if (pages >= goal) Color.parseColor("#5BCB8A") else Color.parseColor("#F5A623")
        c.drawArc(oval, -90f, 360f * shown, false, arc)
        val cy = height / 2f
        c.drawText(if (pages >= goal) "✓" else "$pages", width / 2f, cy + 2 * d, big)
        c.drawText("/ $goal", width / 2f, cy + 13 * d, small)
    }
}
