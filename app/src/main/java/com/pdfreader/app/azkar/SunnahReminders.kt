package com.pdfreader.app.azkar

import android.app.TimePickerDialog
import android.content.Context
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerScheduler
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.SheetItem
import com.pdfreader.app.quran.showQuranSheet
import com.pdfreader.app.ui.base.L

/**
 * Reminders of the Sunnah page: one sunnah a day, the twelve Rawatib rak'ahs, and a reminder for each chapter
 * (every day, Monday to Friday or Fridays) at the time of day the book links it to.
 */
internal object SunnahReminders {
    private fun ensureNotify(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ctx is android.app.Activity &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            androidx.core.app.ActivityCompat.requestPermissions(ctx, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7301)
    }

    private fun on(b: Boolean) = if (b) L.t("On", "مفعّل") else L.t("Off", "متوقف")
    private fun clock(m: Int) = PrayerUi.ar("%02d:%02d".format(m / 60, m % 60))

    fun show(ctx: Context, th: QTheme, onChanged: () -> Unit = {}) {
        val sn = SunnahStore(ctx)
        val n = sn.chapterRemindersOn()
        fun changed() { PrayerScheduler.schedule(ctx); onChanged() }
        showQuranSheet(ctx, th, L.t("Sunnah reminders", "تذكيرات السنن"), L.t("Notifications that open the sunnah", "إشعارات تفتح السنة مباشرة"), listOf(
            SheetItem(R.drawable.ic_q_star, L.t("Sunnah of the day", "سنة اليوم"),
                on(sn.dailyOn) + " · " + clock(sn.dailyMinute) + L.t(" · one new card every day", " · بطاقة جديدة كل يوم")) {
                sn.dailyOn = !sn.dailyOn; if (sn.dailyOn) ensureNotify(ctx); changed(); show(ctx, th, onChanged)
            },
            SheetItem(R.drawable.ic_q_clock, L.t("Time of the sunnah of the day", "وقت سنة اليوم"), clock(sn.dailyMinute)) {
                TimePickerDialog(ctx, { _, h, mi ->
                    sn.dailyMinute = h * 60 + mi; sn.dailyOn = true; ensureNotify(ctx); changed(); show(ctx, th, onChanged)
                }, sn.dailyMinute / 60, sn.dailyMinute % 60, false).show()
            },
            SheetItem(R.drawable.ic_q_mosque, L.t("Rawatib prayers (12 rak'ahs)", "السنن الرواتب (١٢ ركعة)"),
                on(sn.rawatibOn) + L.t(" · after each prayer, only if not ticked yet", " · بعد كل صلاة، إن لم تسجّلها بعد")) {
                sn.rawatibOn = !sn.rawatibOn; if (sn.rawatibOn) ensureNotify(ctx); changed(); show(ctx, th, onChanged)
            },
            SheetItem(R.drawable.ic_q_bell, L.t("Reminders for each chapter", "تذكير لكل باب"),
                if (n == 0) L.t("None turned on", "لا يوجد تذكير مفعّل") else L.t("$n chapters turned on", "${PrayerUi.ar(n.toString())} أبواب مفعّلة")) {
                chapters(ctx, th, onChanged)
            }
        ), grid = false)
    }

    private fun modeText(m: Int) = when (m) {
        1 -> L.t("Every day", "كل يوم")
        2 -> L.t("Monday to Friday", "من الإثنين إلى الجمعة")
        3 -> L.t("Fridays", "أيام الجمعة")
        else -> L.t("Off", "متوقف")
    }

    /** Tap a chapter to go round: off, every day, Monday to Friday, Fridays, off … */
    private fun next(id: String, m: Int): Int =
        if (id in SunnahStore.FRIDAY_ONLY) (if (m == 0) 3 else 0) else (m + 1) % 4

    private fun chapters(ctx: Context, th: QTheme, onChanged: () -> Unit) {
        val sn = SunnahStore(ctx)
        val items = ArrayList<SheetItem>()
        items += SheetItem(R.drawable.ic_q_back, L.t("Back to reminders", "رجوع إلى التذكيرات"), null) { show(ctx, th, onChanged) }
        for (s in SunnahStore.remindable()) {
            val m = sn.chMode(s.id)
            items += SheetItem(if (m == 0) R.drawable.ic_q_bell_off else R.drawable.ic_q_bell, s.title,
                modeText(m) + " · " + SunnahStore.triggerText(s.id)) {
                val to = next(s.id, m)
                sn.setChMode(s.id, to)
                if (to != 0) ensureNotify(ctx)
                PrayerScheduler.schedule(ctx); onChanged()
                chapters(ctx, th, onChanged)
            }
        }
        showQuranSheet(ctx, th, L.t("Reminders for each chapter", "تذكير لكل باب"), L.t("Tap a chapter to change how often it reminds you", "اضغط على الباب لتغيير عدد مرات التذكير"), items, grid = false)
    }
}
