package com.pdfreader.app.tafsir

import android.app.Activity
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.iconRes
import com.pdfreader.app.ui.base.L

/**
 * The listening bar of the tafsir page: previous sentence, pause, next sentence, speed, stop. The reading itself is [TafsirListen], which
 * goes on without this page. When the page shows another ayah than the one being read, a line over the buttons names it ([onReturn] goes there).
 */
internal class TafsirVoice(private val act: Activity, th: QTheme, private val onReturn: () -> Unit) {

    private val toggle: ImageView = iconRes(act, R.drawable.ic_q_pause, L.t("Play or pause", "تشغيل أو إيقاف مؤقت"), th.accent, 48) { TafsirListen.toggle() }
    private val speed: TextView = PrayerUi.text(act, "", 14f, th.ink, true).apply {
        gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; minWidth = PrayerUi.dp(act, 52); minHeight = PrayerUi.dp(act, 44)
        contentDescription = L.t("Speed", "السرعة")
        setOnClickListener { TafsirListen.nextRate() }
    }
    private val elsewhere: TextView = PrayerUi.text(act, "", 13f, th.accent, true).apply {
        gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        setPadding(PrayerUi.dp(act, 12), PrayerUi.dp(act, 10), PrayerUi.dp(act, 12), PrayerUi.dp(act, 4))
        setOnClickListener { onReturn() }
    }

    val bar: LinearLayout = PrayerUi.card(act, th, 4, 24f).apply {
        visibility = View.GONE
        addView(elsewhere, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun put(v: View) = row.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        put(iconRes(act, R.drawable.ic_q_prev, L.t("Previous sentence", "الجملة السابقة"), th.ink) { TafsirListen.previousSentence() })
        put(toggle)
        put(iconRes(act, R.drawable.ic_q_next, L.t("Next sentence", "الجملة التالية"), th.ink) { TafsirListen.nextSentence() })
        put(speed)
        put(iconRes(act, R.drawable.ic_q_stop, L.t("Stop listening", "إيقاف الاستماع"), th.inkSoft) { TafsirListen.stop() })
        addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** [here]: the page shows the ayah that is being read. */
    fun render(here: Boolean) {
        bar.visibility = if (TafsirListen.active) View.VISIBLE else View.GONE
        toggle.setImageResource(if (TafsirListen.playing) R.drawable.ic_q_pause else R.drawable.ic_q_play)
        val rate = TafsirListen.rate
        speed.text = PrayerUi.ar(if (rate == rate.toInt().toFloat()) "${rate.toInt()}×" else "$rate×")
        elsewhere.visibility = if (here) View.GONE else View.VISIBLE
        elsewhere.text = L.t("Reading: ${TafsirListen.label} ›", "يُقرأ الآن: ${TafsirListen.label} ›")
    }

    fun problem(needsInstall: Boolean) {
        if (!needsInstall) { Toast.makeText(act, L.t("The phone's voice did not start", "تعذّر تشغيل صوت القراءة في الهاتف"), Toast.LENGTH_LONG).show(); return }
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Voice not installed", "الصوت غير مثبّت"))
            .setMessage(L.t("The phone has no voice for this language yet. Install it?", "لا يوجد في الهاتف صوت لهذه اللغة. هل تريد تثبيته؟"))
            .setPositiveButton(L.t("Install", "تثبيت")) { _, _ -> runCatching { act.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) } }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }
}
