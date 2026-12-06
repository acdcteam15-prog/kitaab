package com.pdfreader.app.quran

import android.app.Activity
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/** The khitma: progress, your numbers, optional daily target. [changed] runs after any change. */
internal object QuranKhatma {

    private val choices = intArrayOf(3, 7, 10, 15, 20, 30, 40, 60, 90)

    fun show(a: Activity, currentG: Int, changed: () -> Unit) {
        val store = QuranStore.get(a)
        val idx = QuranData.index(a)
        val st = store.state
        val k = st.khatma
        val today = QuranStore.today()
        val ar = QuranIndex::toArabicDigits
        if (k == null || k.finished) {
            val sum = QuranStats.summary(st)
            AlertDialog.Builder(a).setTitle("🎯 الختمة")
                .setMessage(QuranStats.motivation(st, today) + if (sum.count > 0) "\nالختمات: ${ar(sum.count)}" else "")
                .setPositiveButton("ابدأ ختمة") { _, _ -> start(a, changed) }
                .setNeutralButton("السجل") { _, _ -> QuranHomeActivity.openHistory(a) }
                .setNegativeButton("إغلاق", null).show()
            return
        }
        val g = st.progressG()
        val dayNo = (today - k.startDay + 1).coerceAtLeast(1)
        val msg = buildString {
            append("التقدم: ${ar(k.percent())}٪ — ")
            append(if (g >= 0) "وصلت إلى ${idx.label(g)}" else "لم تضع علامة التقدم بعد")
            append("\nاليوم ${ar(dayNo.toInt())}")
            if (k.days > 0) {
                append(" من ${ar(k.days)}\n")
                val left = k.remainingToday(today)
                if (left == 0) append("✅ أتممت ورد اليوم\n")
                else append("ورد اليوم: بقي ${ar(left)} آية\n")
                append("لتختم في موعدك: ${ar(k.neededPerDay(today))} آية يومياً\n")
            } else append(" · بلا مدة محددة\n")
            append("قرأت اليوم: ${ar(st.readToday(today))} آية")
            if (k.readSecs >= 60) append(" · وقت هذه الختمة: ${QuranStats.duration(k.readSecs)}")
            append("\n${QuranStats.motivation(st, today)}")
        }
        AlertDialog.Builder(a).setTitle("🎯 الختمة")
            .setMessage(msg)
            .setPositiveButton("تابع من العلامة") { _, _ -> QuranReaderActivity.open(a, if (g >= 0) g else k.startG) }
            .setNeutralButton("السجل والإحصاءات") { _, _ -> QuranHomeActivity.openHistory(a) }
            .setNegativeButton("خيارات") { _, _ ->
                val opts = arrayOf(if (k.days > 0) "تغيير المدة المستهدفة" else "تحديد مدة مستهدفة", "حذف علامة التقدم", "إنهاء الختمة دون تسجيلها")
                AlertDialog.Builder(a).setItems(opts) { _, i ->
                    when (i) {
                        0 -> pickDays(a) { d -> store.edit { it.khatma?.days = d; it.khatmaAt = System.currentTimeMillis() }; changed() }
                        1 -> { store.edit { it.clearProgress(System.currentTimeMillis()) }; changed() }
                        else -> AlertDialog.Builder(a).setMessage("إنهاء الختمة الحالية دون تسجيلها في السجل؟")
                            .setPositiveButton("إنهاء") { _, _ -> store.edit { it.stopKhatma(System.currentTimeMillis()) }; changed() }
                            .setNegativeButton("إلغاء", null).show()
                    }
                }.show()
            }.show()
    }

    private fun start(a: Activity, changed: () -> Unit) {
        val store = QuranStore.get(a)
        val opts = arrayOf("اليوم", "أمس", "قبل أسبوع", "قبل أسبوعين", "قبل شهر")
        val back = longArrayOf(0, 1, 7, 14, 30)
        AlertDialog.Builder(a).setTitle("متى بدأت الختمة؟")
            .setItems(opts) { _, i ->
                pickDays(a) { days ->
                    store.edit { it.startKhatma(QuranStore.today() - back[i], days, 0, System.currentTimeMillis()) }
                    Toast.makeText(a, "بدأت تتبع الختمة. ضع علامة التقدم من أي آية", Toast.LENGTH_LONG).show()
                    changed()
                }
            }.setNegativeButton("إلغاء", null).show()
    }

    private fun pickDays(a: Activity, done: (Int) -> Unit) {
        val labels = listOf("بدون مدة محددة") + choices.map { d ->
            when (d) {
                30 -> "٣٠ يوماً (جزء كل يوم)"
                60 -> "٦٠ يوماً (نصف جزء كل يوم)"
                else -> "${QuranIndex.toArabicDigits(d)} أيام"
            }
        } + "مدة أخرى…"
        AlertDialog.Builder(a).setTitle("هدف الختمة")
            .setItems(labels.toTypedArray()) { _, i ->
                when {
                    i == 0 -> done(0)
                    i <= choices.size -> done(choices[i - 1])
                    else -> {
                        val f = QuranUi.numberField(a, 45)
                        AlertDialog.Builder(a).setTitle("عدد الأيام").setView(QuranUi.vertical(a, 20).apply { addView(f) })
                            .setPositiveButton("حسناً") { _, _ -> f.text.toString().toIntOrNull()?.takeIf { it in 1..3650 }?.let(done) }
                            .setNegativeButton("إلغاء", null).show()
                    }
                }
            }.show()
    }
}
