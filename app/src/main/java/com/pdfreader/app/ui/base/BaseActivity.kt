package com.pdfreader.app.ui.base

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.annotation.AttrRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.pdfreader.app.R

/**
 * Every screen extends this: it applies the chosen light/dark mode and colour theme, follows a theme change
 * made in Settings, and gives every screen the same motion (slide between screens, staggered entrance).
 */
abstract class BaseActivity : AppCompatActivity() {

    private var appliedTheme = ""
    private var appliedText = ""

    /** Screens that set their own system bars (the readers, the prayer screens) return false. */
    protected open val autoBars: Boolean get() = true

    override fun onCreate(savedInstanceState: Bundle?) {
        Themes.applyAppearance(this)           // light / dark / system, before the window is built
        appliedTheme = Themes.apply(this)      // before super.onCreate, so the window picks it up
        appliedText = TextStyle.currentKey(this)
        super.onCreate(savedInstanceState)
    }

    override fun setContentView(layoutResID: Int) {
        super.setContentView(layoutResID)
        TextStyle.apply(window.decorView, this)
    }

    override fun setContentView(view: View?) {
        super.setContentView(view)
        TextStyle.apply(view, this)
    }

    override fun setContentView(view: View?, params: ViewGroup.LayoutParams?) {
        super.setContentView(view, params)
        TextStyle.apply(view, this)
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        TextStyle.apply(window.decorView, this)   // toolbar titles exist only now
        if (autoBars) {
            // Dark icons on a light header and light icons on a dark one, in every palette
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            bars.isAppearanceLightStatusBars = ThemeColors.isLight(themeColor(R.attr.kPrimary))
            bars.isAppearanceLightNavigationBars = ThemeColors.isLight(themeColor(R.attr.kBackground))
        }
        if (autoBars) window.decorView.post { Gradients.apply(this) }   // gradient page, cards and filled buttons (Settings > Theme)
        ThemeFade.play(this)          // a new theme fades in
        AppearanceSheet.reopen(this)
        // Only on a fresh open, not when the screen is rebuilt for a theme change or rotation
        if (savedInstanceState == null) Motion.enter(this)
    }

    override fun onResume() {
        super.onResume()
        // The theme or text style was changed while this screen was waiting in the back stack
        if (appliedTheme != Themes.signature(this) || appliedText != TextStyle.currentKey(this)) recreate()
    }

    /** Next screen slides in from the right. Calls that bring their own transition (the book cover zoom) keep it. */
    override fun startActivity(intent: Intent?, options: Bundle?) {
        super.startActivity(intent, options)
        if (options == null) transition(R.anim.k_slide_in_right, R.anim.k_hold_fade)
    }

    /** Another app (or screen) will answer: the launcher icon must not change meanwhile, see [AppIcon]. */
    @Suppress("DEPRECATION")
    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        if (requestCode >= 0) AppIcon.waiting = true
        super.startActivityForResult(intent, requestCode, options)
    }

    /** Home, recent apps or another app: not called when the screen is only locked. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        AppIcon.leaving = true
    }

    override fun finish() {
        super.finish()
        transition(R.anim.k_hold_fade_in, R.anim.k_slide_out_right)
    }

    @Suppress("DEPRECATION")
    private fun transition(enter: Int, exit: Int) = overridePendingTransition(enter, exit)

    /** One colour of the chosen theme, for example themeColor(R.attr.kAccent). */
    fun themeColor(@AttrRes attr: Int): Int = ThemeColors.get(this, attr)
}
