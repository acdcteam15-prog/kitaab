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
import com.pdfreader.app.quran.showQuranChoices
import com.pdfreader.app.quran.showQuranSheet
import com.pdfreader.app.ui.base.L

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

    /** Everything for one reminder in one sheet. Time, days and tone open as pages inside the same sheet, so nothing closes and re-opens. */
    private fun alertSheet(ctx: Context, th: QTheme, a: AzkarAlert) {
        val az = AzkarAlertStore(ctx)
        fun again() { PrayerScheduler.schedule(ctx); alertSheet(ctx, th, a) }
        val items = ArrayList<SheetItem>()
        items += SheetItem(R.drawable.ic_q_bell, L.t("Reminder", "التذكير"), on(az.on(a))) { az.setOn(a, !az.on(a)); if (az.on(a)) ensureNotify(ctx); again() }.keep()
        items += SheetItem(R.drawable.ic_q_clock, L.t("Time", "الوقت"), az.timeText(a)) { timePage(ctx, th, a) }.keep()
        items += SheetItem(R.drawable.ic_q_history, L.t("Days", "الأيام"), az.daysText(a)) { daysPage(ctx, th, a) }.keep()
        items += SheetItem(R.drawable.ic_q_volume, L.t("Sound", "الصوت"), if (az.quiet(a)) L.t("Quiet (no sound or vibration)", "هادئ (بلا صوت أو اهتزاز)") else L.t("With a tone", "بنغمة")) { az.setQuiet(a, !az.quiet(a)); again() }.keep()
        if (!az.quiet(a)) items += SheetItem(R.drawable.ic_q_play, L.t("Tone", "النغمة"),
            PrayerTones.label(ctx, az.tone(a).ifEmpty { com.pdfreader.app.prayer.PrayerStore(ctx).preTone })) { tonePage(ctx, th, a) }.keep()
        items += SheetItem(R.drawable.ic_q_repeat, L.t("“Remind me later” button", "زر «ذكّرني لاحقًا»"), on(az.snooze(a)) + L.t(" · shows again after 10 min", " · يظهر بعد ١٠ دقائق")) { az.setSnooze(a, !az.snooze(a)); again() }.keep()
        items += SheetItem(R.drawable.ic_q_check, L.t("Send a test now", "إرسال تجربة الآن"), null) {
            ensureNotify(ctx)
            PrayerScheduler.fire(ctx, PrayerEvent(PrayerEvent.AZKAR_ALERT, Prayer.ISHA, System.currentTimeMillis(), a.id))
        }.keep()
        items += SheetItem(R.drawable.ic_q_back, L.t("Back to the list", "رجوع إلى القائمة"), null) { show(ctx, th) }.keep()
        showQuranSheet(ctx, th, a.title, az.summary(a), items, grid = false)
    }

    private fun timePage(ctx: Context, th: QTheme, a: AzkarAlert) {
        val az = AzkarAlertStore(ctx)
        val names = listOf(L.t("After a prayer", "بعد صلاة"), L.t("At a fixed time", "في وقت ثابت"))
        showQuranChoices(ctx, th, L.t("Time", "الوقت"), a.title, names, if (az.prayer(a) == null) 1 else 0, { i ->
            if (i == 1) {
                // the clock is a small dialog over the sheet; the sheet stays where it is
                val m = if (az.prayer(a) == null) az.minute(a) else 8 * 60
                TimePickerDialog(ctx, { _, h, mi ->
                    az.setTime(a, null, h * 60 + mi); az.setOn(a, true); ensureNotify(ctx); PrayerScheduler.schedule(ctx); alertSheet(ctx, th, a)
                }, m / 60, m % 60, false).show()
            } else prayerPage(ctx, th, a)
        }, { alertSheet(ctx, th, a) })
    }

    private fun prayerPage(ctx: Context, th: QTheme, a: AzkarAlert) {
        val az = AzkarAlertStore(ctx)
        val prayers = listOf(Prayer.FAJR, Prayer.DHUHR, Prayer.ASR, Prayer.MAGHRIB, Prayer.ISHA)
        showQuranChoices(ctx, th, L.t("After which prayer?", "بعد أي صلاة؟"), a.title, prayers.map { it.label }, prayers.indexOf(az.prayer(a)),
            { k -> minutesPage(ctx, th, a, prayers[k]) }, { timePage(ctx, th, a) })
    }

    private fun minutesPage(ctx: Context, th: QTheme, a: AzkarAlert, prayer: Prayer) {
        val az = AzkarAlertStore(ctx)
        val mins = intArrayOf(0, 5, 10, 15, 20, 30, 40, 60, 90, 120)
        val cur = if (az.prayer(a) == prayer) mins.indexOf(az.minute(a)) else -1
        showQuranChoices(ctx, th, L.t("How long after ${prayer.label}?", "بعد ${prayer.label} بكم؟"), a.title,
            mins.map { if (it == 0) L.t("Right at the prayer", "عند الصلاة مباشرة") else PrayerUi.ar(L.t("$it min", L.minutesAr(it))) }, cur,
            { j -> az.setTime(a, prayer, mins[j]); az.setOn(a, true); ensureNotify(ctx); PrayerScheduler.schedule(ctx); alertSheet(ctx, th, a) },
            { prayerPage(ctx, th, a) })
    }

    /** Each day is a row that ticks on tap and saves at once; no Save button, no second pop-up. */
    private fun daysPage(ctx: Context, th: QTheme, a: AzkarAlert) {
        val az = AzkarAlertStore(ctx)
        val cur = az.days(a)
        val items = ArrayList<SheetItem>()
        for (i in 0 until 7) {
            val isOn = cur and (1 shl i) != 0
            items += SheetItem(0, AzkarAlertStore.dayName(i + 1), null) { az.setDays(a, cur xor (1 shl i)); daysPage(ctx, th, a) }.sel(isOn).keep()
        }
        items += SheetItem(R.drawable.ic_q_back, L.t("Back", "رجوع"), null) { PrayerScheduler.schedule(ctx); alertSheet(ctx, th, a) }.keep()
        showQuranSheet(ctx, th, L.t("Days", "الأيام"), a.title, items, grid = false)
    }

    /** Tap a tone to hear it and choose it; Back returns to the reminder. */
    private fun tonePage(ctx: Context, th: QTheme, a: AzkarAlert) {
        val az = AzkarAlertStore(ctx)
        val keys = PrayerTones.all.map { it.key }
        val cur = keys.indexOf(az.tone(a).ifEmpty { com.pdfreader.app.prayer.PrayerStore(ctx).preTone })
        showQuranChoices(ctx, th, L.t("Tone", "النغمة"), a.title, PrayerTones.all.map { it.name }, cur,
            { i -> az.setTone(a, keys[i]); PrayerTones.preview(ctx, keys[i]); tonePage(ctx, th, a) },
            { PrayerTones.stopPreview(); PrayerScheduler.schedule(ctx); alertSheet(ctx, th, a) })
    }
}
