package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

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
            com.pdfreader.app.ui.base.SheetDialog.Builder(a).setTitle(L.t("🎯 Khatma", "🎯 الختمة"))
                .setMessage(QuranStats.motivation(st, today) + if (sum.count > 0) L.t("\nKhatmas: ${sum.count}", "\nالختمات: ${ar(sum.count)}") else "")
                .setPositiveButton(L.t("Start a khatma", "ابدأ ختمة")) { _, _ -> start(a, changed) }
                .setNeutralButton(L.t("History", "السجل")) { _, _ -> QuranHomeActivity.openHistory(a) }
                .setNegativeButton(L.t("Close", "إغلاق"), null).show()
            return
        }
        val g = st.progressG()
        val dayNo = (today - k.startDay + 1).coerceAtLeast(1)
        val msg = buildString {
            append(L.t("Progress: ${k.percent()}% — ", "التقدم: ${ar(k.percent())}٪ — "))
            append(if (g >= 0) L.t("You reached ${idx.label(g)}", "وصلت إلى ${idx.label(g)}") else L.t("No progress mark yet", "لم تضع علامة التقدم بعد"))
            if (g >= 0) append(L.t("\nPage ${idx.pageOf(g)} of 604 · ${k.pagesLeft()} pages left", "\nالصفحة ${ar(idx.pageOf(g))} من ٦٠٤ · بقي ${ar(k.pagesLeft())} صفحة"))
            append(L.t("\nDay ${dayNo.toInt()}", "\nاليوم ${ar(dayNo.toInt())}"))
            if (k.days > 0) {
                append(L.t(" of ${k.days}\n", " من ${ar(k.days)}\n"))
                val left = k.remainingToday(today, st.readToday(today))
                if (left == 0) append(L.t("✅ Today's wird is done\n", "✅ أتممت ورد اليوم\n"))
                else append(L.t("Today's wird: $left ayat left\n", "ورد اليوم: بقي ${ar(left)} آية\n"))
                append(L.t("To finish on time: ${k.neededPerDay(today)} ayat a day\n", "لتختم في موعدك: ${ar(k.neededPerDay(today))} آية يومياً\n"))
            } else append(L.t(" · no set duration\n", " · بلا مدة محددة\n"))
            append(L.t("Read today: ${st.readToday(today)} ayat", "قرأت اليوم: ${ar(st.readToday(today))} آية"))
            if (k.readSecs >= 60) append(L.t(" · time on this khatma: ${QuranStats.duration(k.readSecs)}", " · وقت هذه الختمة: ${QuranStats.duration(k.readSecs)}"))
            QuranStats.forecast(st, today)?.let { append("\n$it") }
            append("\n${QuranStats.motivation(st, today)}")
        }
        com.pdfreader.app.ui.base.SheetDialog.Builder(a).setTitle(L.t("🎯 Khatma", "🎯 الختمة"))
            .setMessage(msg)
            .setPositiveButton(L.t("Continue from the mark", "تابع من العلامة")) { _, _ -> QuranReaderActivity.open(a, if (g >= 0) g else k.startG) }
            .setNeutralButton(L.t("History and statistics", "السجل والإحصاءات")) { _, _ -> QuranHomeActivity.openHistory(a) }
            .setNegativeButton(L.t("Options", "خيارات")) { _, _ ->
                val opts = arrayOf(if (k.days > 0) L.t("Change the target duration", "تغيير المدة المستهدفة") else L.t("Set a target duration", "تحديد مدة مستهدفة"), L.t("Remove the progress mark", "حذف علامة التقدم"), L.t("End the khatma without recording it", "إنهاء الختمة دون تسجيلها"))
                com.pdfreader.app.ui.base.SheetDialog.Builder(a).setItems(opts) { _, i ->
                    when (i) {
                        0 -> pickDays(a) { d -> store.edit { it.khatma?.days = d; it.khatmaAt = System.currentTimeMillis() }; changed() }
                        1 -> { store.edit { it.clearProgress(System.currentTimeMillis()) }; changed() }
                        else -> com.pdfreader.app.ui.base.SheetDialog.Builder(a).setMessage(L.t("End the current khatma without recording it in the history?", "إنهاء الختمة الحالية دون تسجيلها في السجل؟"))
                            .setPositiveButton(L.t("End", "إنهاء")) { _, _ -> store.edit { it.stopKhatma(System.currentTimeMillis()) }; changed() }
                            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
                    }
                }.show()
            }.show()
    }

    private fun start(a: Activity, changed: () -> Unit) {
        val store = QuranStore.get(a)
        val opts = arrayOf(L.t("Today", "اليوم"), L.t("Yesterday", "أمس"), L.t("A week ago", "قبل أسبوع"), L.t("Two weeks ago", "قبل أسبوعين"), L.t("A month ago", "قبل شهر"))
        val back = longArrayOf(0, 1, 7, 14, 30)
        com.pdfreader.app.ui.base.SheetDialog.Builder(a).setTitle(L.t("When did you start the khatma?", "متى بدأت الختمة؟"))
            .setItems(opts) { _, i ->
                pickDays(a) { days ->
                    store.edit { it.startKhatma(QuranStore.today() - back[i], days, 0, System.currentTimeMillis()) }
                    Toast.makeText(a, L.t("Khatma tracking started. Set the progress mark from any ayah", "بدأت تتبع الختمة. ضع علامة التقدم من أي آية"), Toast.LENGTH_LONG).show()
                    changed()
                }
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun pickDays(a: Activity, done: (Int) -> Unit) {
        val labels = listOf(L.t("No set duration", "بدون مدة محددة")) + choices.map { d ->
            when (d) {
                30 -> L.t("30 days (one juz a day)", "٣٠ يوماً (جزء كل يوم)")
                60 -> L.t("60 days (half a juz a day)", "٦٠ يوماً (نصف جزء كل يوم)")
                else -> L.t("$d days", "${QuranIndex.toArabicDigits(d)} أيام")
            }
        } + L.t("Another duration…", "مدة أخرى…")
        com.pdfreader.app.ui.base.SheetDialog.Builder(a).setTitle(L.t("Khatma target", "هدف الختمة"))
            .setItems(labels.toTypedArray()) { _, i ->
                when {
                    i == 0 -> done(0)
                    i <= choices.size -> done(choices[i - 1])
                    else -> {
                        val f = QuranUi.numberField(a, 45)
                        com.pdfreader.app.ui.base.SheetDialog.Builder(a).setTitle(L.t("Number of days", "عدد الأيام")).setView(QuranUi.vertical(a, 20).apply { addView(f) })
                            .setPositiveButton(L.t("OK", "حسناً")) { _, _ -> f.text.toString().toIntOrNull()?.takeIf { it in 1..3650 }?.let(done) }
                            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
                    }
                }
            }.show()
    }
}
