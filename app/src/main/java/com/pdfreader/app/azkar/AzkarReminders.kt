package com.pdfreader.app.azkar

import android.app.TimePickerDialog
import android.content.Context
import com.pdfreader.app.R
import com.pdfreader.app.prayer.Prayer
import com.pdfreader.app.prayer.PrayerEvent
import com.pdfreader.app.prayer.PrayerScheduler
import com.pdfreader.app.prayer.PrayerTones
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.SheetItem
import com.pdfreader.app.quran.showQuranSheet
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.SheetDialog

/**
 * The azkar reminders, controlled like the prayer alerts: for each one (morning, evening, before sleep, Friday) the person
 * sets on/off, the time (after a prayer or a fixed time), the days, quiet or tone, and the "remind me later" button.
 */
internal object AzkarReminders {
    /** Android 13+ shows no reminder until the notification permission is given: ask for it when a reminder is turned on. */
    private fun ensureNotify(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ctx is android.app.Activity &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            androidx.core.app.ActivityCompat.requestPermissions(ctx, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7301)
    }

    private fun on(b: Boolean) = if (b) L.t("On", "مفعّل") else L.t("Off", "متوقف")

    /** The list: one row per reminder with a one-line summary, and the Sunnah reminders. */
    fun show(ctx: Context, th: QTheme) {
        val az = AzkarAlertStore(ctx)
        val items = ArrayList<SheetItem>()
        for (a in AzkarAlertStore.ALERTS) items += SheetItem(a.icon, a.title, az.summary(a)) { alertSheet(ctx, th, a) }
        items += SheetItem(R.drawable.ic_q_star, L.t("Sunnah reminders", "تذكيرات السنن"), L.t("Sunnah of the day, Rawatib, chapters", "سنة اليوم والرواتب والأبواب")) { SunnahReminders.show(ctx, th) }
        showQuranSheet(ctx, th, L.t("Azkar reminders", "تذكيرات الأذكار"), L.t("Tap a reminder to set its time, days and sound", "اضغط على تذكير لضبط وقته وأيامه وصوته"), items, grid = false)
    }

    /** Everything for one reminder in one sheet; each row opens a short choice and the sheet comes back updated. */
    private fun alertSheet(ctx: Context, th: QTheme, a: AzkarAlert) {
        val az = AzkarAlertStore(ctx)
        fun again() { PrayerScheduler.schedule(ctx); alertSheet(ctx, th, a) }
        val items = ArrayList<SheetItem>()
        items += SheetItem(R.drawable.ic_q_bell, L.t("Reminder", "التذكير"), on(az.on(a))) { az.setOn(a, !az.on(a)); if (az.on(a)) ensureNotify(ctx); again() }
        items += SheetItem(R.drawable.ic_q_clock, L.t("Time", "الوقت"), az.timeText(a)) { chooseTime(ctx, th, a) { again() } }
        items += SheetItem(R.drawable.ic_q_history, L.t("Days", "الأيام"), az.daysText(a)) { chooseDays(ctx, a) { again() } }
        items += SheetItem(R.drawable.ic_q_volume, L.t("Sound", "الصوت"), if (az.quiet(a)) L.t("Quiet (no sound or vibration)", "هادئ (بلا صوت أو اهتزاز)") else L.t("With a tone", "بنغمة")) { az.setQuiet(a, !az.quiet(a)); again() }
        if (!az.quiet(a)) items += SheetItem(R.drawable.ic_q_play, L.t("Tone", "النغمة"),
            PrayerTones.label(ctx, az.tone(a).ifEmpty { com.pdfreader.app.prayer.PrayerStore(ctx).preTone })) { chooseTone(ctx, a) { again() } }
        items += SheetItem(R.drawable.ic_q_repeat, L.t("“Remind me later” button", "زر «ذكّرني لاحقًا»"), on(az.snooze(a)) + L.t(" · shows again after 10 min", " · يظهر بعد ١٠ دقائق")) { az.setSnooze(a, !az.snooze(a)); again() }
        items += SheetItem(R.drawable.ic_q_check, L.t("Send a test now", "إرسال تجربة الآن"), null) {
            ensureNotify(ctx)
            PrayerScheduler.fire(ctx, PrayerEvent(PrayerEvent.AZKAR_ALERT, Prayer.ISHA, System.currentTimeMillis(), a.id))
        }
        items += SheetItem(R.drawable.ic_q_back, L.t("Back to the list", "رجوع إلى القائمة"), null) { show(ctx, th) }
        showQuranSheet(ctx, th, a.title, az.summary(a), items, grid = false)
    }

    private fun chooseTime(ctx: Context, th: QTheme, a: AzkarAlert, done: () -> Unit) {
        val az = AzkarAlertStore(ctx)
        val names = arrayOf(L.t("After a prayer", "بعد صلاة"), L.t("At a fixed time", "في وقت ثابت"))
        SheetDialog.Builder(ctx).setTitle(L.t("Time", "الوقت")).setItems(names) { _, i ->
            if (i == 1) {
                val m = if (az.prayer(a) == null) az.minute(a) else 8 * 60
                TimePickerDialog(ctx, { _, h, mi -> az.setTime(a, null, h * 60 + mi); az.setOn(a, true); ensureNotify(ctx); done() }, m / 60, m % 60, false).show()
            } else {
                val prayers = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
                SheetDialog.Builder(ctx).setTitle(L.t("After which prayer?", "بعد أي صلاة؟"))
                    .setSingleChoiceItems(prayers.map { it.label }.toTypedArray(), prayers.indexOf(az.prayer(a)).coerceAtLeast(0)) { d, k ->
                        d.dismiss()
                        val mins = intArrayOf(0, 5, 10, 15, 20, 30, 40, 60, 90, 120)
                        SheetDialog.Builder(ctx).setTitle(L.t("How long after ${prayers[k].label}?", "بعد ${prayers[k].label} بكم؟"))
                            .setSingleChoiceItems(mins.map { if (it == 0) L.t("Right at the prayer", "عند الصلاة مباشرة") else PrayerUi.ar(L.t("$it min", "$it دقيقة")) }.toTypedArray(),
                                mins.indexOf(az.minute(a)).let { if (it < 0) 3 else it }) { d2, j ->
                                d2.dismiss(); az.setTime(a, prayers[k], mins[j]); az.setOn(a, true); ensureNotify(ctx); done()
                            }.setNegativeButton(L.t("Cancel", "إلغاء")) { _, _ -> done() }.show()
                    }.setNegativeButton(L.t("Cancel", "إلغاء")) { _, _ -> done() }.show()
            }
        }.setNegativeButton(L.t("Cancel", "إلغاء")) { _, _ -> done() }.show()
    }

    private fun chooseDays(ctx: Context, a: AzkarAlert, done: () -> Unit) {
        val az = AzkarAlertStore(ctx)
        val cur = az.days(a)
        val checked = BooleanArray(7) { cur and (1 shl it) != 0 }
        SheetDialog.Builder(ctx).setTitle(L.t("Days", "الأيام"))
            .setMultiChoiceItems(Array(7) { AzkarAlertStore.dayName(it + 1) }, checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
                var v = 0; for (i in 0 until 7) if (checked[i]) v = v or (1 shl i)
                az.setDays(a, v); done()
            }.setNegativeButton(L.t("Cancel", "إلغاء")) { _, _ -> done() }.show()
    }

    private fun chooseTone(ctx: Context, a: AzkarAlert, done: () -> Unit) {
        val az = AzkarAlertStore(ctx)
        val keys = PrayerTones.all.map { it.key }
        var picked = keys.indexOf(az.tone(a).ifEmpty { com.pdfreader.app.prayer.PrayerStore(ctx).preTone }).coerceAtLeast(0)
        SheetDialog.Builder(ctx).setTitle(L.t("Tone", "النغمة"))
            .setSingleChoiceItems(PrayerTones.all.map { it.name }.toTypedArray(), picked) { _, i -> picked = i; PrayerTones.preview(ctx, keys[i]) }
            .setPositiveButton(L.t("Select", "اختيار")) { _, _ -> PrayerTones.stopPreview(); az.setTone(a, keys[picked]); done() }
            .setNegativeButton(L.t("Cancel", "إلغاء")) { _, _ -> PrayerTones.stopPreview(); done() }.show()
    }
}
