package com.pdfreader.app.ui.base

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView

/** A new theme fades in over the old one instead of the screen going blank while it is rebuilt. */
internal object ThemeFade {
    private var shot: Bitmap? = null
    private var from: Class<*>? = null
    private var at = 0L

    /** Takes a picture of the screen, then rebuilds it. Without a picture it is rebuilt straight away. */
    fun recreate(act: Activity) {
        val v = act.window.decorView
        if (v.width == 0 || v.height == 0) { act.recreate(); return }
        val bmp = try { Bitmap.createBitmap(v.width / 2, v.height / 2, Bitmap.Config.ARGB_8888) } catch (e: OutOfMemoryError) { act.recreate(); return }
        try {
            PixelCopy.request(act.window, bmp, { result ->
                if (result == PixelCopy.SUCCESS) { shot = bmp; from = act.javaClass; at = SystemClock.uptimeMillis() }
                if (!act.isFinishing && !act.isDestroyed) act.recreate()
            }, Handler(Looper.getMainLooper()))
        } catch (e: IllegalArgumentException) { act.recreate() }      // the window has nothing drawn yet
    }

    /** Called by every screen when it is ready: shows the old picture on top and lets it fade away. */
    fun play(act: Activity) {
        val bmp = shot ?: return
        shot = null
        if (from != act.javaClass || SystemClock.uptimeMillis() - at > 3_000) return
        val root = act.window.decorView as? ViewGroup ?: return
        val cover = ImageView(act).apply {
            setImageBitmap(bmp); scaleType = ImageView.ScaleType.FIT_XY
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(cover, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cover.animate().alpha(0f).setStartDelay(60).setDuration(420).withEndAction { root.removeView(cover) }.start()
    }
}
