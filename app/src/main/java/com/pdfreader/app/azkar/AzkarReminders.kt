package com.pdfreader.app.azkar

import android.app.TimePickerDialog
import android.content.Context
import com.pdfreader.app.R
import com.pdfreader.app.prayer.PrayerScheduler
import com.pdfreader.app.prayer.PrayerStore
import com.pdfreader.app.prayer.PrayerUi
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.SheetItem
import com.pdfreader.app.quran.showQuranSheet
import com.pdfreader.app.ui.base.L

/** The reminders of the azkar: morning and evening follow the prayer times, the sleep one has a time of its own. */
internal object AzkarReminders {
    /** Android 13+ shows no reminder until the notification permission is given: ask for it when a reminder is turned on. */
    private fun ensureNotify(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ctx is android.app.Activity &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            androidx.core.app.ActivityCompat.requestPermissions(ctx, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7301)
    }

    fun show(ctx: Context, th: QTheme) {
        val st = PrayerStore(ctx)
        fun on(b: Boolean) = if (b) L.t("On", "مفعّل") else L.t("Off", "متوقف")
        val m = st.azkarSleepMinute
        val clock = PrayerUi.ar("%02d:%02d".format(m / 60, m % 60))
        showQuranSheet(ctx, th, L.t("Azkar reminders", "تذكيرات الأذكار"), L.t("A notification that opens the azkar", "إشعار يفتح الأذكار مباشرة"), listOf(
            SheetItem(R.drawable.ic_q_sun, L.t("Morning azkar", "أذكار الصباح"),
                on(st.azkarMorning) + L.t(" · 40 min after Fajr", " · بعد الفجر بـ ${PrayerUi.ar("40")} دقيقة")) { st.azkarMorning = !st.azkarMorning; if (st.azkarMorning) ensureNotify(ctx); PrayerScheduler.schedule(ctx); show(ctx, th) },
            SheetItem(R.drawable.ic_q_sun, L.t("Evening azkar", "أذكار المساء"),
                on(st.azkarEvening) + L.t(" · 30 min after Asr", " · بعد العصر بـ ${PrayerUi.ar("30")} دقيقة")) { st.azkarEvening = !st.azkarEvening; if (st.azkarEvening) ensureNotify(ctx); PrayerScheduler.schedule(ctx); show(ctx, th) },
            SheetItem(R.drawable.ic_q_clock, L.t("Azkar before sleep", "أذكار النوم"),
                on(st.azkarSleep) + " · " + clock) { st.azkarSleep = !st.azkarSleep; if (st.azkarSleep) ensureNotify(ctx); PrayerScheduler.schedule(ctx); show(ctx, th) },
            SheetItem(R.drawable.ic_q_clock, L.t("Time of the sleep reminder", "وقت تذكير النوم"), clock) {
                TimePickerDialog(ctx, { _, h, mi ->
                    st.azkarSleepMinute = h * 60 + mi; st.azkarSleep = true; ensureNotify(ctx)
                    PrayerScheduler.schedule(ctx); show(ctx, th)
                }, m / 60, m % 60, false).show()
            }
        ), grid = false)
    }
}
