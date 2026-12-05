package com.pdfreader.app.quran

import android.app.Activity
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/** Start, view, change or stop the khatma plan. [changed] runs after any change. */
internal object QuranKhatma {

    private val choices = intArrayOf(3, 7, 10, 15, 20, 30, 40, 60, 90)

    fun show(a: Activity, currentG: Int, changed: () -> Unit) {
        val store = QuranStore.get(a)
        val idx = QuranData.index(a)
        val k = store.state.khatma
        if (k == null || k.finished) { start(a, currentG, changed); return }

        val today = QuranStore.today()
        val ar = QuranIndex::toArabicDigits
        val dayNo = (today - k.startDay + 1).coerceAtLeast(1)
        val msg = buildString {
            append("التقدم: ${ar(k.percent())}٪ — وصلت إلى ${idx.label(k.pos.coerceAtMost(QuranIndex.TOTAL - 1))}\n")
            append("اليوم ${ar(dayNo.toInt())} من ${ar(k.days)}\n")
            val left = k.remainingToday(today)
            if (left == 0) append("✅ أتممت ورد اليوم\n")
            else append("ورد اليوم: بقي ${ar(left)} آية حتى ${idx.label((k.targetEnd(today) - 1).coerceIn(0, QuranIndex.TOTAL - 1))}\n")
            append("لتختم في موعدك: ${ar(k.neededPerDay(today))} آية يومياً\n")
            append("قرأت اليوم: ${ar(store.state.readToday(today))} آية · الختمات السابقة: ${ar(store.state.khatmasDone)}")
        }
        AlertDialog.Builder(a).setTitle("🎯 الختمة")
            .setMessage(msg)
            .setPositiveButton("اقرأ الورد") { _, _ -> QuranReaderActivity.open(a, k.pos.coerceAtMost(QuranIndex.TOTAL - 1)) }
            .setNeutralButton("تغيير المدة") { _, _ -> pickDays(a) { d ->
                store.edit { it.khatma?.days = d; it.khatmaAt = System.currentTimeMillis() }; changed()
            } }
            .setNegativeButton("إنهاء الخطة") { _, _ ->
                AlertDialog.Builder(a).setMessage("إنهاء خطة الختمة الحالية؟ (العلامات والملاحظات تبقى)")
                    .setPositiveButton("إنهاء") { _, _ -> store.edit { it.stopKhatma(System.currentTimeMillis()) }; changed() }
                    .setNegativeButton("إلغاء", null).show()
            }.show()
    }

    private fun start(a: Activity, currentG: Int, changed: () -> Unit) {
        val store = QuranStore.get(a)
        val idx = QuranData.index(a)
        pickDays(a) { days ->
            val opts = mutableListOf("من أول المصحف (الفاتحة)")
            if (currentG > 0) opts += "من موضعي الحالي (${idx.label(currentG)})"
            AlertDialog.Builder(a).setTitle("من أين تبدأ؟")
                .setItems(opts.toTypedArray()) { _, i ->
                    val from = if (i == 0) 0 else currentG
                    store.edit { it.startKhatma(QuranStore.today(), days, from, System.currentTimeMillis()) }
                    val per = (QuranIndex.TOTAL - from + days - 1) / days
                    Toast.makeText(a, "بدأت الختمة: ${QuranIndex.toArabicDigits(per)} آية يومياً تقريباً", Toast.LENGTH_LONG).show()
                    changed()
                }.show()
        }
    }

    private fun pickDays(a: Activity, done: (Int) -> Unit) {
        val labels = choices.map { d ->
            when (d) {
                30 -> "٣٠ يوماً (جزء كل يوم)"
                60 -> "٦٠ يوماً (نصف جزء كل يوم)"
                else -> "${QuranIndex.toArabicDigits(d)} أيام"
            }
        } + "مدة أخرى…"
        AlertDialog.Builder(a).setTitle("اختم القرآن في")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i < choices.size) done(choices[i]) else {
                    val f = QuranUi.numberField(a, 45)
                    AlertDialog.Builder(a).setTitle("عدد الأيام").setView(QuranUi.vertical(a, 20).apply { addView(f) })
                        .setPositiveButton("حسناً") { _, _ -> f.text.toString().toIntOrNull()?.takeIf { it in 1..3650 }?.let(done) }
                        .setNegativeButton("إلغاء", null).show()
                }
            }.show()
    }
}
