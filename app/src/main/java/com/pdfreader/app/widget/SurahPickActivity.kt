package com.pdfreader.app.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.ArabicText
import com.pdfreader.app.quran.QRow
import com.pdfreader.app.quran.QRowAdapter
import com.pdfreader.app.quran.QuranData
import com.pdfreader.app.quran.QuranIndex
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The surah of one [SurahWidget]. The launcher opens it when the widget is added, and again from "change" (hold the widget);
 * a shortcut without a surah opens it with a tap.
 */
class SurahPickActivity : BaseActivity() {

    override val autoBars get() = false
    private var id = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        // leaving without a choice: the launcher then takes the new widget away again
        setResult(Activity.RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == 0 || AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className != SurahWidget::class.java.name) { finish(); return }

        val th = QuranThemes.current(this)
        PrayerUi.themeWindow(this, th)
        fun px(v: Int) = PrayerUi.dp(this, v)
        val root = PrayerUi.root(this, th)
        root.addView(PrayerUi.topBar(this, th, L.t("Choose a surah", "اختر السورة"), { finish() }))
        val find = EditText(this).apply {
            hint = L.t("Name or number", "الاسم أو الرقم")
            setHintTextColor((th.inkSoft and 0x00FFFFFF) or 0xAA000000.toInt()); setTextColor(th.ink); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isSingleLine = true; layoutDirection = View.LAYOUT_DIRECTION_RTL; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            background = rounded(th.surface, 24f, context, (th.inkSoft and 0x00FFFFFF) or 0x44000000, 1f)
            setPadding(px(18), px(12), px(18), px(12))
        }
        root.addView(find, LinearLayout.LayoutParams(-1, -2).apply { setMargins(px(14), px(4), px(14), px(8)) })
        val rows = QRowAdapter(th)
        root.addView(RecyclerView(this).apply { layoutManager = LinearLayoutManager(context); adapter = rows; clipToPadding = false; setPadding(0, 0, 0, px(20)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        lifecycleScope.launch {
            val idx = withContext(Dispatchers.IO) { QuranData.index(this@SurahPickActivity) }
            val chosen = SurahShortcuts.of(this@SurahPickActivity, id)
            // the surahs most people want near are first, the whole list follows
            val near = listOf(18, 36, 67, 2, 56, 32, 55, 44)
            fun row(s: QuranIndex.Surah) = QRow(L.t("Surah ${s.name}", "سورة ${s.name}"), L.t("${s.ayahCount} ayat", L.ayatAr(s.ayahCount)),
                badge = L.t("${s.number}", "${s.number}"), meccan = s.meccan, here = s.number == chosen) { take(s.number) }
            fun show(q: String) {
                val t = ArabicText.normalize(QuranIndex.toLatinDigits(q)).removePrefix("سوره ").trim()
                rows.rows = when {
                    t.isEmpty() -> near.map { row(idx.surahs[it - 1]) } + idx.surahs.filter { it.number !in near }.map { row(it) }
                    t.all { it.isDigit() } -> idx.surahs.filter { it.number.toString().startsWith(t) }.map { row(it) }
                    else -> idx.surahs.filter { ArabicText.normalize(it.name).contains(t) }.map { row(it) }
                }
            }
            show(find.text.toString())
            find.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(e: Editable?) = show(e?.toString().orEmpty())
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
    }

    private fun take(surah: Int) {
        SurahShortcuts.set(this, id, surah)
        SurahWidget.refresh(this)
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        finish()
    }

    companion object {
        fun intent(ctx: Context, id: Int): Intent = Intent(ctx, SurahPickActivity::class.java)
            .setData(Uri.parse("booky://widget/$id")).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
    }
}
