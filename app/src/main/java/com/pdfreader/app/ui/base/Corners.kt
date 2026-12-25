package com.pdfreader.app.ui.base

import android.content.Context
import com.pdfreader.app.utils.ReaderPrefs

/**
 * Sharp, soft or round cards (Appearance > Style). Cards made in XML read ?attr/kRadiusCard and ?attr/kRadiusHero, which an
 * overlay changes; cards made in code go through [of].
 */
internal object Corners {
    const val SQUARE = "square"; const val SOFT = "soft"; const val ROUND = "round"

    fun scale(ctx: Context): Float = when (ReaderPrefs(ctx).corners) { SQUARE -> 0.35f; ROUND -> 1.45f; else -> 1f }

    fun overlay(ctx: Context): Int = when (ReaderPrefs(ctx).corners) {
        SQUARE -> com.pdfreader.app.R.style.ThemeOverlay_Booky_Corners_Square
        ROUND -> com.pdfreader.app.R.style.ThemeOverlay_Booky_Corners_Round
        else -> 0
    }

    /** Only the sizes that cards use: thin lines (under 8) and pills or circles (over 20) keep their shape. */
    fun of(ctx: Context, radiusDp: Float): Float = if (radiusDp < 8f || radiusDp > 20f) radiusDp else radiusDp * scale(ctx)
}
