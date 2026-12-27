package com.pdfreader.app.voice

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Small floating player shown while a book is read aloud: the sentence being spoken, previous / play-pause /
 * next, speed and close. Built in code so it needs no layout file.
 */
class VoicePlayerBar(
    context: Context,
    private val onPrevious: () -> Unit,
    private val onToggle: () -> Unit,
    private val onNext: () -> Unit,
    private val onSpeed: () -> Unit,
    private val onClose: () -> Unit
) : LinearLayout(context) {

    private val sentence = TextView(context)
    private val play = button("⏸")
    private val speed = button("1×")

    init {
        val d = resources.displayMetrics.density
        orientation = VERTICAL
        setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#EE1F1F1F"))
            cornerRadius = 18 * d
        }
        elevation = 10 * d

        sentence.apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 3
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            setLineSpacing(0f, 1.2f)
        }
        addView(sentence, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(button("⏮").apply { setOnClickListener { onPrevious() }; contentDescription = com.pdfreader.app.ui.base.L.t("Previous sentence", "الجملة السابقة") })
        row.addView(play.apply { setOnClickListener { onToggle() }; contentDescription = com.pdfreader.app.ui.base.L.t("Play or pause", "تشغيل أو إيقاف مؤقت") })
        row.addView(button("⏭").apply { setOnClickListener { onNext() }; contentDescription = com.pdfreader.app.ui.base.L.t("Next sentence", "الجملة التالية") })
        row.addView(speed.apply { setOnClickListener { onSpeed() }; contentDescription = com.pdfreader.app.ui.base.L.t("Speed", "السرعة") })
        row.addView(button("✕").apply { setOnClickListener { onClose() }; contentDescription = com.pdfreader.app.ui.base.L.t("Stop reading aloud", "إيقاف القراءة") })
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun button(label: String): TextView = TextView(context).apply {
        val d = resources.displayMetrics.density
        text = label
        textSize = 20f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        minimumWidth = (54 * d).toInt()
        minimumHeight = (44 * d).toInt()
        isClickable = true
        isFocusable = true
    }

    fun showSentence(text: String) { sentence.text = text }

    fun showPlaying(playing: Boolean) { play.text = if (playing) "⏸" else "▶" }

    fun showSpeed(rate: Float) {
        val shown = if (rate == rate.toInt().toFloat()) rate.toInt().toString() else rate.toString()
        speed.text = "$shown×"
    }
}
