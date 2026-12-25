package com.pdfreader.app.ui.base

import android.app.Activity
import android.content.Intent
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.pdfreader.app.R
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.rounded

/**
 * The bar at the foot of the four main pages: Home, Quran, Prayer, Library. The readers do not have it.
 * Home always stays at the bottom of the stack, so Back from any of the other three returns to Home.
 */
internal object MainBar {

    enum class Tab { HOME, QURAN, PRAYER, LIBRARY }

    /** [page] with the bar under it, ready for setContentView. */
    fun wrap(act: Activity, page: View, tab: Tab): View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(page, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(bar(act, tab), params(act))
    }

    fun params(act: Activity): LinearLayout.LayoutParams {
        val d = act.resources.displayMetrics.density
        return LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { setMargins((14 * d).toInt(), (4 * d).toInt(), (14 * d).toInt(), (10 * d).toInt()) }
    }

    fun bar(act: Activity, tab: Tab): View {
        val th = QuranThemes.current(act)
        val d = act.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = if (L.isAr()) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            background = rounded(th.surface, 26f, act)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        fun item(t: Tab, icon: Int, label: String) {
            val on = t == tab
            val tint = if (on) th.accent else th.inkSoft
            val cell = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                minimumHeight = dp(52)
                isClickable = true; isFocusable = true; isSelected = on; contentDescription = label
                setOnClickListener { if (!on) { performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); go(act, tab, t) } }
            }
            cell.addView(ImageView(act).apply {
                setImageResource(icon); setColorFilter(tint)
                setPadding(dp(14), dp(3), dp(14), dp(3))
                if (on) {
                    // the mark under the open page: a pill that springs in (a pill in every corner style)
                    background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 15 * d; setColor((th.accent and 0x00FFFFFF) or 0x2B000000) }
                    scaleX = 0.6f
                    animate().scaleX(1f).setStartDelay(60).setDuration(360).setInterpolator(android.view.animation.OvershootInterpolator(1.8f)).start()
                }
            }, LinearLayout.LayoutParams(dp(52), dp(30)))
            cell.addView(TextView(act).apply {
                text = label; setTextColor(tint); setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = TextStyle.face(act, on)
                gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
                setPadding(0, dp(2), 0, 0)
            })
            Motion.press(cell)
            bar.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        item(Tab.HOME, R.drawable.ic_s_house, L.t("Home", "الرئيسية"))
        item(Tab.QURAN, R.drawable.ic_h_quran, L.t("Quran", "القرآن"))
        item(Tab.PRAYER, R.drawable.ic_q_mosque, L.t("Prayer", "الصلاة"))
        item(Tab.LIBRARY, R.drawable.ic_q_library, L.t("Library", "المكتبة"))
        // out of the way while typing
        ViewCompat.setOnApplyWindowInsetsListener(bar) { v, insets ->
            v.visibility = if (insets.isVisible(WindowInsetsCompat.Type.ime())) View.GONE else View.VISIBLE
            insets
        }
        return bar
    }

    @Suppress("DEPRECATION")
    private fun go(act: Activity, from: Tab, to: Tab) {
        val target = when (to) {
            Tab.HOME -> com.pdfreader.app.ui.home.HomeActivity::class.java
            Tab.QURAN -> com.pdfreader.app.quran.QuranHomeActivity::class.java
            Tab.PRAYER -> com.pdfreader.app.prayer.PrayerActivity::class.java
            Tab.LIBRARY -> com.pdfreader.app.ui.home.LibraryActivity::class.java
        }
        val i = Intent(act, target)
        if (to == Tab.HOME) i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        act.startActivity(i)
        if (from != Tab.HOME) act.finish()
        act.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)   // tabs fade, they do not slide
    }
}
