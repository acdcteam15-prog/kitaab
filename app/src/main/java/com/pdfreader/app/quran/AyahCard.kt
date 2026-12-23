package com.pdfreader.app.quran

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/** The one frame an ayah is shown in, everywhere in the app: rounded, a soft accent outline and a light shadow. */
internal object AyahCard {
    private fun background(ctx: Context, th: QTheme) = GradientDrawable().apply {
        cornerRadius = QuranUi.dp(ctx, 18).toFloat()
        setColor(th.surface)
        setStroke(QuranUi.dp(ctx, 1), (th.accent and 0x00FFFFFF) or 0x66000000)
    }

    /** Dresses a text view (or a box around one) as an ayah card. */
    fun style(v: View, th: QTheme) {
        val c = v.context
        v.background = background(c, th)
        v.elevation = QuranUi.dp(c, 3).toFloat()
        v.setPadding(QuranUi.dp(c, 16), QuranUi.dp(c, 12), QuranUi.dp(c, 16), QuranUi.dp(c, 12))
        if (v is TextView) { v.gravity = Gravity.CENTER; v.textAlignment = View.TEXT_ALIGNMENT_CENTER }
    }

    /** [inner] inside a card. */
    fun wrap(inner: View, th: QTheme, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT): FrameLayout = FrameLayout(inner.context).apply {
        style(this, th)
        addView(inner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
    }
}
