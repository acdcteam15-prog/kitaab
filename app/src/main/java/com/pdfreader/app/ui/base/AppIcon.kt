package com.pdfreader.app.ui.base

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.pdfreader.app.utils.PreferenceManager

/**
 * The icon of the app in the launcher, in the colours of the chosen (day) theme. Each theme has an activity-alias in the manifest with
 * its own icon, and exactly one of them is enabled. Settings > Appearance > "App icon follows the theme" switches it off.
 *
 * Android closes the screens of the app that were opened from an icon that goes away, so the change waits until the person has left
 * the app, and never happens while a screen waits for another app (choosing a file, signing in).
 * A new theme needs: ic_app_<key> in mipmap-anydpi-v26, ic_app_bg_/ic_app_fg_ in drawable, and its alias.
 */
object AppIcon {
    private const val PKG = "com.pdfreader.app"

    /** The start screen's old name: the icon that stands on home screens since the first version. It carries the Booky theme. */
    private const val FIRST = "$PKG.ui.auth.LoginActivity"
    private const val ORIGINAL = "$PKG.icon.original"

    private fun alias(key: String) = if (key == "booky") FIRST else "$PKG.icon.$key"

    fun follows(ctx: Context): Boolean = PreferenceManager(ctx).iconFollowsTheme
    fun setFollows(ctx: Context, on: Boolean) { PreferenceManager(ctx).iconFollowsTheme = on }

    /** Makes the icon the right one. Does nothing when it already is. */
    private fun apply(ctx: Context) {
        val pm = ctx.packageManager
        val wanted = if (follows(ctx)) alias(Themes.entry(PreferenceManager(ctx).colorTheme).key) else ORIGINAL
        fun isOn(name: String) = when (pm.getComponentEnabledSetting(ComponentName(ctx.packageName, name))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> name == FIRST        // as in the manifest
            else -> false
        }
        fun set(name: String, on: Boolean) = pm.setComponentEnabledSetting(ComponentName(ctx.packageName, name),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        // the new one first, so there is never a moment without an icon
        if (!isOn(wanted)) set(wanted, true)
        for (name in Themes.all.map { alias(it.key) } + ORIGINAL) if (name != wanted && isOn(name)) set(name, false)
    }

    /** True while a screen waits for the answer of another app. */
    @Volatile var waiting = false

    /** Call once, when the app starts. */
    fun watch(app: Application) {
        val main = Handler(Looper.getMainLooper())
        val left = Runnable {
            if (waiting) return@Runnable
            runCatching { apply(app) }.onFailure { Log.e("AppIcon", "icon not changed", it) }
            com.pdfreader.app.widget.WidgetKit.publishPreviews(app)
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: Activity) { started++; main.removeCallbacks(left) }
            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                if (started == 0 && !activity.isChangingConfigurations) { main.removeCallbacks(left); main.postDelayed(left, 1_500) }
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) { waiting = false }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
