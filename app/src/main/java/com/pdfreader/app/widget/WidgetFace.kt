package com.pdfreader.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.RemoteViews
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.Themes
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/** The room one widget has on the home screen, in dp. [zoom] is how much bigger or smaller that is than the size it was designed for. */
internal class WidgetBox(val id: Int, val w: Int, val h: Int, designW: Int, designH: Int) {
    val zoom: Float = minOf(w.toFloat() / designW, h.toFloat() / designH).coerceIn(0.74f, 1.7f)
}

/**
 * What a widget shows. Each widget on the home screen is drawn by itself, for its own size, so two of the same kind can have
 * different sizes. Drawing happens away from the main thread, one widget at a time, and several requests in a row are drawn once.
 * [w] x [h]: the size in dp the widget was designed for.
 */
internal abstract class WidgetFace(val cls: Class<out AppWidgetProvider>, val w: Int, val h: Int) {

    abstract suspend fun draw(ctx: Context, box: WidgetBox): RemoteViews

    private val asked = AtomicBoolean(false)

    /** Draws this widget again wherever it stands. Call it as often as needed, from any thread. */
    open fun refresh(context: Context) {
        val app = context.applicationContext
        if (!asked.compareAndSet(false, true)) return
        WidgetKit.run { asked.set(false); drawAll(app) }
    }

    protected suspend fun drawAll(app: Context) {
        val manager = AppWidgetManager.getInstance(app)
        for (id in WidgetKit.ids(app, cls)) drawOne(app, manager, id)
    }

    suspend fun drawOne(app: Context, manager: AppWidgetManager, id: Int) {
        val (bw, bh) = WidgetPictures.size(app, manager, id, w, h)
        val v = picture(app, WidgetBox(id, bw, bh, w, h)) ?: return      // on an error the last good picture stays
        runCatching { manager.updateAppWidget(id, v) }.onFailure { Log.e("BookyWidget", "${cls.simpleName}: ${it.message}") }
    }

    private suspend fun picture(app: Context, box: WidgetBox): RemoteViews? = WidgetKit.lock.withLock {
        WidgetText.zoom = box.zoom
        try { draw(app, box) }
        catch (e: java.util.concurrent.CancellationException) { throw e }
        catch (e: Exception) { Log.e("BookyWidget", "${cls.simpleName} could not be drawn", e); null }
    }

    /** Android 15 and later: the list of widgets shows this widget as it looks with the person's own theme and data. */
    suspend fun publishPreview(app: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val sp = WidgetPrefs.file(app)
        val key = "preview_${cls.simpleName}"
        val look = listOf(2, Themes.signature(app), Themes.isNight(app), L.isAr(), WidgetPrefs.opacity(app), WidgetPrefs.ink(app), WidgetPrefs.art(app)).joinToString("|")
        if (sp.getString(key, "") == look) return
        val v = picture(app, WidgetBox(0, w, h, w, h)) ?: return
        // Android takes only a few of these an hour; what it refuses is tried again the next time the app is left
        val ok = runCatching {
            AppWidgetManager.getInstance(app).setWidgetPreview(ComponentName(app, cls), android.appwidget.AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, v)
        }.getOrDefault(false)
        if (ok) sp.edit().putString(key, look).apply()
    }
}

/** Every Booky widget: drawn when Android asks, and as soon as its size on the home screen changes. */
abstract class BookyWidget : AppWidgetProvider() {
    internal abstract val face: WidgetFace

    /** A widget with prayer times makes sure that the alarm that redraws it is set. */
    internal open val armsAlarm: Boolean get() = false

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext
        val f = face
        val pending = goAsync()
        WidgetKit.run {
            for (id in ids) f.drawOne(app, manager, id)
            if (armsAlarm) com.pdfreader.app.prayer.PrayerScheduler.schedule(app)
        }
        WidgetKit.whenDrawn { pending.finish() }
    }

    /** While a widget is being resized its size changes many times a second: only the last one is drawn. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) {
        val app = context.applicationContext
        val f = face
        val pending = goAsync()
        val turn = turns.merge(id, 1) { a, b -> a + b }
        WidgetKit.run { delay(150); if (turns[id] == turn) f.drawOne(app, manager, id) }
        WidgetKit.whenDrawn { pending.finish() }
    }

    private companion object { val turns = java.util.concurrent.ConcurrentHashMap<Int, Int>() }
}

/** Settings > Widgets: how much of the background is seen, and the colour of the text on a see-through one. */
internal object WidgetPrefs {
    const val THEME = "theme"; const val WHITE = "white"; const val DARK = "dark"

    fun file(ctx: Context) = ctx.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    /** 100 = the full card of the theme, 0 = only the text over the wallpaper. */
    fun opacity(ctx: Context): Int = file(ctx).getInt("opacity", 100).coerceIn(0, 100)
    fun setOpacity(ctx: Context, v: Int) = file(ctx).edit().putInt("opacity", v.coerceIn(0, 100)).apply()

    fun ink(ctx: Context): String = file(ctx).getString("ink", THEME) ?: THEME
    fun setInk(ctx: Context, v: String) = file(ctx).edit().putString("ink", v).apply()

    /** The light and the star behind the texts; off = the plain card. */
    fun art(ctx: Context): Boolean = file(ctx).getBoolean("art", true)
    fun setArt(ctx: Context, v: Boolean) = file(ctx).edit().putBoolean("art", v).apply()
}
