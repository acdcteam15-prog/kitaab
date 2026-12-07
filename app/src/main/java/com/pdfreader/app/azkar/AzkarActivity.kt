package com.pdfreader.app.azkar

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime

/** Morning and evening azkar, offline. Tap a card to count it down; the counts are kept for the day. */
class AzkarActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var list: LinearLayout
    private lateinit var head: TextView
    private lateinit var tabAm: TextView
    private lateinit var tabPm: TextView
    private var morning = true
    private var items: List<AzkarData.Dhikr> = emptyList()
    private val sp by lazy { getSharedPreferences("azkar", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        PrayerUi.themeWindow(this, th)
        morning = savedInstanceState?.getBoolean("am") ?: intent.getBooleanExtra(EXTRA_MORNING, LocalTime.now().hour < 15)
        val root = PrayerUi.root(this, th)
        root.addView(PrayerUi.topBar(this, th, L.t("Azkar", "الأذكار"), { finish() }))
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(context, 14), PrayerUi.dp(context, 2), PrayerUi.dp(context, 14), PrayerUi.dp(context, 8)) }
        tabAm = PrayerUi.pill(this, th, L.t("Morning azkar", "أذكار الصباح"), true) { switchTo(true) }
        tabPm = PrayerUi.pill(this, th, L.t("Evening azkar", "أذكار المساء"), false) { switchTo(false) }
        tabs.addView(tabAm, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = PrayerUi.dp(this@AzkarActivity, 8) })
        tabs.addView(tabPm, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(tabs)
        head = PrayerUi.text(this, "", 13f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 20), 0, PrayerUi.dp(context, 20), PrayerUi.dp(context, 6)) }
        root.addView(head)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(context, 14), 0, PrayerUi.dp(context, 14), PrayerUi.dp(context, 24)) }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        switchTo(morning)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putBoolean("am", morning) }

    private fun key(i: Int) = "${LocalDate.now()}_${if (morning) "am" else "pm"}_${items[i].id}"

    private fun switchTo(am: Boolean) {
        morning = am
        val edge = (th.inkSoft and 0x00FFFFFF) or 0x44000000
        tabAm.background = if (am) rounded(th.accent, 22f, this) else rounded(th.bg, 22f, this, edge, 1f)
        tabPm.background = if (am) rounded(th.bg, 22f, this, edge, 1f) else rounded(th.accent, 22f, this)
        tabAm.setTextColor(if (am) th.onAccent else th.ink); tabPm.setTextColor(if (am) th.ink else th.onAccent)
        lifecycleScope.launch {
            items = withContext(Dispatchers.IO) { AzkarData.list(this@AzkarActivity, am) }
            render()
        }
    }

    /** The small title above a dhikr, in the app language (the dhikr text itself stays Arabic). */
    private fun noteLabel(n: String): String = if (L.isAr()) n else when (n) {
        "آية الكرسي" -> "Ayat al-Kursi"; "سورة الإخلاص" -> "Surat al-Ikhlas"; "سورة الفلق" -> "Surat al-Falaq"
        "سورة الناس" -> "Surat an-Nas"; "سيد الاستغفار" -> "Sayyid al-Istighfar"; else -> n
    }

    private fun left(i: Int) = (items[i].times - sp.getInt(key(i), 0)).coerceAtLeast(0)

    private fun render() {
        list.removeAllViews()
        val ar = QuranIndex::toArabicDigits
        items.forEachIndexed { i, d ->
            val card = PrayerUi.card(this, th, 16, 20f)
            if (d.note.isNotEmpty()) card.addView(PrayerUi.text(this, noteLabel(d.note), 13f, th.accent, true))
            card.addView(PrayerUi.text(this, d.text, 18f, th.ink).apply { setLineSpacing(0f, 1.45f); setPadding(0, PrayerUi.dp(context, 4), 0, PrayerUi.dp(context, 8)) })
            val count = PrayerUi.text(this, "", 15f, th.onAccent, true).apply { gravity = Gravity.CENTER }
            fun paint() {
                val l = left(i)
                count.text = if (l == 0) L.t("✓ Done", "✓ تمّ") else L.t("$l  of  ${d.times}", "${ar(l)}  من  ${ar(d.times)}")
                count.background = rounded(if (l == 0) (th.inkSoft and 0x00FFFFFF) or 0x55000000 else th.accent, 14f, this)
                count.setTextColor(if (l == 0) th.ink else th.onAccent)
                card.alpha = if (l == 0) 0.6f else 1f
            }
            count.setPadding(PrayerUi.dp(this, 14), PrayerUi.dp(this, 10), PrayerUi.dp(this, 14), PrayerUi.dp(this, 10))
            count.setOnClickListener {
                if (left(i) > 0) { sp.edit().putInt(key(i), sp.getInt(key(i), 0) + 1).apply(); paint(); summary() }
            }
            card.addView(count, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            paint()
            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = PrayerUi.dp(this@AzkarActivity, 10) })
        }
        summary()
    }

    private fun summary() {
        val done = items.indices.count { left(it) == 0 }
        head.text = L.t("Completed $done of ${items.size}", "أكملت ${QuranIndex.toArabicDigits(done)} من ${QuranIndex.toArabicDigits(items.size)}")
    }

    companion object {
        const val EXTRA_MORNING = "morning"
        fun open(ctx: Context, morning: Boolean? = null) {
            val i = Intent(ctx, AzkarActivity::class.java)
            if (morning != null) i.putExtra(EXTRA_MORNING, morning)
            ctx.startActivity(i)
        }
    }
}
