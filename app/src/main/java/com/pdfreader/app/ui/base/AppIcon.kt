package com.pdfreader.app.ui.base

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import com.pdfreader.app.utils.PreferenceManager

/**
 * The icon of the app in the launcher: the theme on screen (by day or by night) with the chosen accent. Each of them has an activity-alias
 * in the manifest with its own icon, and exactly one is enabled. The icons and the aliases are made by tools/make_icons.py from the
 * colours of the themes; run it again when a theme or an accent changes. Settings > Appearance switches the whole thing off.
 *
 * Android drops the app from the recent apps when the entry it was opened from goes away, so the change is made the moment the person
 * leaves the app, not when the screen is only locked, and never while a screen waits for another app (choosing a file, signing in).
 * When the phone turns dark or light with the app closed, the icon follows at once if the app is still in memory, else at the next prayer time.
 */
object AppIcon {
    private const val PKG = "com.pdfreader.app"

    /** The start screen's old name: the icon that stands on home screens since the first version. It is the Booky theme by day. */
    private const val FIRST = "$PKG.ui.auth.LoginActivity"
    private const val ORIGINAL = "$PKG.icon.original"

    /** The entry of a look; must match alias names in tools/make_icons.py. */
    fun alias(theme: String, night: Boolean, accent: String): String =
        if (theme == "booky" && !night && accent.isEmpty()) FIRST
        else "$PKG.icon.$theme" + (if (night) ".night" else "") + (if (accent.isEmpty()) "" else ".$accent")

    fun follows(ctx: Context): Boolean = PreferenceManager(ctx).iconFollowsTheme
    fun setFollows(ctx: Context, on: Boolean) { PreferenceManager(ctx).iconFollowsTheme = on }

    private fun wanted(ctx: Context): String {
        if (!follows(ctx)) return ORIGINAL
        val accent = PreferenceManager(ctx).accentColor
        return alias(Themes.currentKey(ctx), Themes.isNight(ctx), if (Themes.accents.any { it.key == accent }) accent else "")
    }

    /** Makes the icon the right one. Does nothing when it already is. */
    @Synchronized
    private fun apply(ctx: Context) {
        val pm = ctx.packageManager
        val want = wanted(ctx)
        // only entries that are switched on are found
        val on = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(ctx.packageName), 0).map { it.activityInfo.name }
        fun set(name: String, state: Int) = pm.setComponentEnabledSetting(ComponentName(ctx.packageName, name), state, PackageManager.DONT_KILL_APP)
        // the new one first, so there is never a moment without an icon
        if (want !in on) set(want, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        for (name in on) if (name != want && (name == FIRST || name.startsWith("$PKG.icon."))) set(name, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
    }

    /** True while a screen waits for the answer of another app. */
    @Volatile var waiting = false

    /** The person goes to the home screen or to another app (locking the phone is not leaving). */
    @Volatile var leaving = false

    @Volatile private var started = 0

    /** Checks the icon when no screen of the app is open. May be called from any thread and as often as needed. */
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        com.pdfreader.app.widget.WidgetKit.run {
            if (started == 0 && !waiting) runCatching { apply(app) }.onFailure { Log.e("AppIcon", "icon not changed", it) }
        }
    }

    /** Call once, when the app starts. */
    fun watch(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { started++ }
            override fun onActivityResumed(activity: Activity) { waiting = false; leaving = false }
            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                if (started > 0 || activity.isChangingConfigurations) return
                if (leaving || activity.isFinishing) sync(app)
                com.pdfreader.app.widget.WidgetKit.publishPreviews(app)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        app.registerComponentCallbacks(object : ComponentCallbacks {
            private var night = Themes.isNight(app)
            override fun onConfigurationChanged(newConfig: Configuration) {
                val now = Themes.isNight(app)
                if (now == night) return
                night = now
                sync(app)
                com.pdfreader.app.widget.WidgetTheme.refreshAll(app)
            }
            @Deprecated("Deprecated in Java") override fun onLowMemory() {}
        })
    }
}
