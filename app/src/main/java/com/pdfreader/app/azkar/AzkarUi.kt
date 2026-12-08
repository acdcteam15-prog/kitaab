package com.pdfreader.app.azkar

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded

/** The tiles shared by the azkar hub and the Sunnah page. */
internal object AzkarUi {
    /** One tile: icon in a soft circle, title, a small line under it and (daily azkar) a thin progress bar. Presses softly and fades in. */
    fun tile(ctx: Context, th: QTheme, s: AzkarSection, sub: String, frac: Float?, delay: Long, onClick: () -> Unit): View {
        val d = PrayerUi.dp(ctx, 1)
        val c = PrayerUi.card(ctx, th, 14, 22f).apply { isClickable = true; isFocusable = true; minimumHeight = 132 * d }
        val ic = android.widget.ImageView(ctx).apply {
            setImageResource(s.icon); setColorFilter(th.accent); setPadding(9 * d, 9 * d, 9 * d, 9 * d)
            background = rounded(th.banner, 22f, ctx)
        }
        c.addView(ic, LinearLayout.LayoutParams(40 * d, 40 * d))
        c.addView(PrayerUi.text(ctx, s.title, 15.5f, th.ink, true).apply { setPadding(0, 10 * d, 0, 0); maxLines = 2 })
        c.addView(PrayerUi.text(ctx, sub, 12f, th.inkSoft).apply { setPadding(0, 3 * d, 0, 0); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        if (frac != null) {
            val bar = android.widget.ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000; progress = 0
                progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                    rounded((th.inkSoft and 0x00FFFFFF) or 0x33000000, 3f, ctx),
                    android.graphics.drawable.ClipDrawable(accentFill(th.accent, 3f, ctx), Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL))).apply {
                    setId(0, android.R.id.background); setId(1, android.R.id.progress)
                }
            }
            c.addView(bar, LinearLayout.LayoutParams(-1, 5 * d).apply { topMargin = 10 * d })
            android.animation.ObjectAnimator.ofInt(bar, "progress", 0, (frac * 1000).toInt()).apply { duration = 600; startDelay = delay + 150; interpolator = android.view.animation.DecelerateInterpolator() }.start()
        }
        c.setOnClickListener { onClick() }
        c.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
        c.alpha = 0f; c.translationY = 10f * d
        c.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(260).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        return c
    }

    /** Tiles two to a row (right to left), a gap of 12dp between them; an odd last tile takes the whole row. */
    fun grid(ctx: Context, tiles: List<View>, firstDelay: Long = 0): LinearLayout {
        val gap = PrayerUi.dp(ctx, 12)
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        tiles.chunked(2).forEachIndexed { r, pair ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; isBaselineAligned = false }
            pair.forEachIndexed { i, t ->
                row.addView(t, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i == 1) marginStart = gap })
            }
            box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = gap })
        }
        return box
    }
}
