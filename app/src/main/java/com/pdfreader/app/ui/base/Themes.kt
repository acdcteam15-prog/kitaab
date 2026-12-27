package com.pdfreader.app.ui.base

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.ContextThemeWrapper
import androidx.annotation.StyleRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.pdfreader.app.R
import com.pdfreader.app.utils.PreferenceManager
import com.pdfreader.app.utils.ReaderPrefs

/**
 * The colour themes that can be chosen in Settings. "Classic" is the base theme (no overlay); the others are
 * overlays that only replace the palette attributes (see themes_palettes.xml, which has a light and a dark
 * variant of every theme).
 */
object Themes {
    data class Entry(val key: String, val name: String, @StyleRes val overlay: Int)

    val all: List<Entry> = listOf(
        Entry("booky", "Booky", R.style.ThemeOverlay_Kitaab_Booky),
        Entry("classic", "Classic", 0),
        Entry("paper", "Paper", R.style.ThemeOverlay_Kitaab_Paper),
        Entry("sky", "Sky", R.style.ThemeOverlay_Kitaab_Sky),
        Entry("mint", "Mint", R.style.ThemeOverlay_Kitaab_Mint),
        Entry("ocean", "Ocean", R.style.ThemeOverlay_Kitaab_Ocean),
        Entry("forest", "Forest", R.style.ThemeOverlay_Kitaab_Forest),
        Entry("rose", "Rose", R.style.ThemeOverlay_Kitaab_Rose),
        Entry("graphite", "Graphite", R.style.ThemeOverlay_Kitaab_Graphite),
        Entry("black", "Black", R.style.ThemeOverlay_Kitaab_Black),
        Entry("emerald", "Emerald", R.style.ThemeOverlay_Kitaab_Emerald),
        Entry("midnight", "Midnight", R.style.ThemeOverlay_Kitaab_Midnight),
        Entry("lavender", "Lavender", R.style.ThemeOverlay_Kitaab_Lavender),
        Entry("sunset", "Sunset", R.style.ThemeOverlay_Kitaab_Sunset),
        Entry("coffee", "Coffee", R.style.ThemeOverlay_Kitaab_Coffee),
        Entry("olive", "Olive", R.style.ThemeOverlay_Kitaab_Olive),
        Entry("cherry", "Cherry", R.style.ThemeOverlay_Kitaab_Cherry),
        Entry("arctic", "Arctic", R.style.ThemeOverlay_Kitaab_Arctic),
        Entry("turquoise", "Turquoise", R.style.ThemeOverlay_Kitaab_Turquoise),
        Entry("coral", "Coral", R.style.ThemeOverlay_Kitaab_Coral)
    )

    /** An accent colour laid over any theme. An empty key means the theme's own. */
    class Accent(val key: String, private val en: String, private val ar: String, @StyleRes val overlay: Int) {
        fun label(): String = L.t(en, ar)
    }

    val accents: List<Accent> = listOf(
        Accent("gold", "Gold", "ذهبي", R.style.ThemeOverlay_Booky_Accent_Gold),
        Accent("amber", "Amber", "كهرماني", R.style.ThemeOverlay_Booky_Accent_Amber),
        Accent("red", "Red", "أحمر", R.style.ThemeOverlay_Booky_Accent_Red),
        Accent("pink", "Pink", "وردي", R.style.ThemeOverlay_Booky_Accent_Pink),
        Accent("purple", "Purple", "بنفسجي", R.style.ThemeOverlay_Booky_Accent_Purple),
        Accent("blue", "Blue", "أزرق", R.style.ThemeOverlay_Booky_Accent_Blue),
        Accent("cyan", "Cyan", "سماوي", R.style.ThemeOverlay_Booky_Accent_Cyan),
        Accent("teal", "Teal", "فيروزي", R.style.ThemeOverlay_Booky_Accent_Teal),
        Accent("green", "Green", "أخضر", R.style.ThemeOverlay_Booky_Accent_Green),
        Accent("grey", "Grey", "رمادي", R.style.ThemeOverlay_Booky_Accent_Grey)
    )

    private val arabicNames = mapOf(
        "booky" to "بوكي", "classic" to "كلاسيكي", "paper" to "ورقي", "sky" to "سماوي", "mint" to "نعناعي",
        "ocean" to "محيطي", "forest" to "غابي", "rose" to "وردي", "graphite" to "رمادي", "black" to "أسود",
        "emerald" to "زمردي", "midnight" to "ليلي", "lavender" to "خزامى", "sunset" to "غروب", "coffee" to "قهوة", "olive" to "زيتوني", "cherry" to "كرزي", "arctic" to "قطبي", "turquoise" to "فيروزي", "coral" to "مرجاني"
    )

    /** The name shown to the person: Arabic in the Arabic app, English otherwise. */
    fun label(e: Entry): String = if (L.isAr()) arabicNames[e.key] ?: e.name else e.name

    fun entry(key: String): Entry = all.firstOrNull { it.key == key } ?: all[0]

    /** True when the app is dark now: the choice in Appearance, or the phone's own setting. */
    fun isNight(context: Context): Boolean = when (PreferenceManager(context).appearance) {
        "dark" -> true
        "light" -> false
        else -> (context.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    /** The theme on screen now: the day's one, else the chosen one (at night the night theme, when one was chosen). */
    fun active(context: Context): Entry {
        DailyTheme.today(context)?.let { return entry(it.key) }
        val p = PreferenceManager(context)
        return entry(if (p.nightTheme.isNotEmpty() && isNight(context)) p.nightTheme else p.colorTheme)
    }

    fun currentKey(context: Context): String = active(context).key

    /** The accent on screen now: a special day brings its own, else the chosen one. */
    fun accent(context: Context): String = DailyTheme.today(context)?.occasion?.accent ?: PreferenceManager(context).accentColor

    /** The background pattern on screen now. */
    fun pattern(context: Context): String = DailyTheme.today(context)?.occasion?.pattern ?: ReaderPrefs(context).pattern

    /** The colour of the app in a notification. A notification follows the phone's light or dark, not the app's. */
    fun notifyColor(context: Context): Int {
        val night = (context.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return ThemeColors.get(themed(context, active(context), night), R.attr.kAccentDark)
    }

    private class Badge(val color: Int, val bitmap: Bitmap)
    @Volatile private var badge: Badge? = null

    /**
     * Booky's mihrab on a circle of the theme's colour, for the large icon of a notification. The small app icon that Android
     * draws is fixed when the app is installed, so this is what follows the theme.
     */
    fun badge(context: Context): Bitmap {
        val color = notifyColor(context)
        badge?.let { if (it.color == color) return it.bitmap }
        val size = (64 * context.resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color })
        ContextCompat.getDrawable(context, R.drawable.ic_launcher_monochrome)?.mutate()?.let {
            // the drawing keeps the wide margins of a launcher icon, so it is drawn larger than the circle
            val out = size / 5
            it.setBounds(-out, -out, size + out, size + out)
            it.setTint(if (ColorUtils.calculateLuminance(color) > 0.4) 0xFF17130C.toInt() else 0xFFFFFFFF.toInt())
            it.draw(canvas)
        }
        badge = Badge(color, bitmap)
        return bitmap
    }

    /** Everything a screen was built with. When it differs, the screen has to be rebuilt. */
    fun signature(context: Context): String {
        val look = ReaderPrefs(context)
        return listOf(currentKey(context), accent(context), look.corners, pattern(context), look.gradients).joinToString("|")
    }

    private fun accentOverlay(key: String): Int = accents.firstOrNull { it.key == key }?.overlay ?: 0

    /** A context that carries the colours of [e] by day or by night (theme previews and widgets). */
    fun themed(context: Context, e: Entry, night: Boolean, accent: String = accent(context)): Context {
        val cfg = Configuration(context.resources.configuration)
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        val tc = ContextThemeWrapper(context.applicationContext.createConfigurationContext(cfg), R.style.Theme_PDFReader)
        if (e.overlay != 0) tc.theme.applyStyle(e.overlay, true)
        accentOverlay(accent).let { if (it != 0) tc.theme.applyStyle(it, true) }
        return tc
    }

    /** Light / dark choice from Settings ("system", "light", "dark"). Changing it recreates the open screens. */
    fun applyAppearance(context: Context) {
        val mode = when (PreferenceManager(context).appearance) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        if (AppCompatDelegate.getDefaultNightMode() != mode) AppCompatDelegate.setDefaultNightMode(mode)
    }

    /** Puts the chosen look on the activity. Must run BEFORE super.onCreate. Returns the [signature] that was applied. */
    fun apply(activity: Activity): String {
        val e = active(activity)
        if (e.overlay != 0) activity.theme.applyStyle(e.overlay, true)
        accentOverlay(accent(activity)).let { if (it != 0) activity.theme.applyStyle(it, true) }
        Corners.overlay(activity).let { if (it != 0) activity.theme.applyStyle(it, true) }
        activity.theme.applyStyle(if (L.isAr()) R.style.ThemeOverlay_Booky_Font_Ar else R.style.ThemeOverlay_Booky_Font, true)
        return signature(activity)
    }
}
