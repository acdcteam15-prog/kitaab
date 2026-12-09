package com.pdfreader.app.azkar

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.iconRes
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L

/**
 * The Duaa page, opened from its own card on Home: Dua from the Sunnah, Dua from the Quran and Ruqya.
 * Each tile opens the same card reader as the azkar (swipe, tap to count, favourites, copy, share).
 */
class DuaaActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        PrayerUi.themeWindow(this, th)
        val root = PrayerUi.root(this, th)
        val fav = iconRes(this, R.drawable.ic_q_star, L.t("Favourites", "المفضلة"), th.ink) { AzkarReaderActivity.open(this, AzkarReaderActivity.FAVS) }
        root.addView(PrayerUi.topBar(this, th, L.t("Duaa", "الدعاء"), { finish() }, fav))
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(PrayerUi.dp(context, 14), 0, PrayerUi.dp(context, 14), PrayerUi.dp(context, 28))
        }
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); render() }

    private fun render() {
        content.removeAllViews()
        fun num(n: Int) = if (L.isAr()) QuranIndex.toArabicDigits(n) else n.toString()
        content.addView(PrayerUi.section(this, th, L.t("Supplications", "الأدعية")))
        val order = listOf("dua_sunnah", "dua_quran", "ruqya")
        content.addView(AzkarUi.grid(this, order.mapNotNull { AzkarSections.get(it) }.mapIndexed { i, s ->
            val n = AzkarCards.load(this, s.id).size
            AzkarUi.tile(this, th, s, L.t("${num(n)} cards", "${num(n)} بطاقة"), null, 60L * i) { AzkarReaderActivity.open(this, s.id) }
        }))
    }

    companion object {
        fun open(ctx: Context) { ctx.startActivity(Intent(ctx, DuaaActivity::class.java)) }
    }
}
