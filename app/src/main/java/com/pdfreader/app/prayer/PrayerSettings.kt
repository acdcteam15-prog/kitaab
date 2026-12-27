package com.pdfreader.app.prayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pdfreader.app.R
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.settings.SetHead
import com.pdfreader.app.ui.settings.SetItem
import com.pdfreader.app.ui.settings.SetNote
import com.pdfreader.app.ui.settings.SetRow
import java.io.File
import java.time.LocalDate
import kotlin.concurrent.thread

/**
 * Everything about prayer times that can be set: place and calculation, alerts and sounds, iqama, Duha, Friday and Ramadan,
 * and the permissions the alarms need. It gives the rows; SettingsActivity shows them in its sections.
 * Create it in onCreate of [act] (it registers for results); [render] redraws the rows after a change.
 */
internal class PrayerSettings(private val act: BaseActivity, private val th: QTheme, private val render: () -> Unit) {

    private val store = PrayerStore(act)
    private var pickForFajr = false
    private var toneForPre = false

    private val askLocation = act.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) detect() }
    private val askNotify = act.registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }
    private val pickSystemTone = act.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val u: Uri? = if (Build.VERSION.SDK_INT >= 33) r.data?.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                      else @Suppress("DEPRECATION") r.data?.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (u != null) setTone(toneForPre, PrayerTones.SYS + u)
    }
    private val pickFile = act.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) importAdhan(uri, pickForFajr) }

    // ── One line for each closed section ────────────────────────────────────────

    fun timesSummary(): String = store.placeLabel + " · " + PrayerMethods.byId(store.methodId).name

    fun alertsSummary(): String {
        val on = Prayer.values().filter { it.isPrayer && store.mode(it) != PrayerMode.OFF }
        return when (on.size) {
            0 -> L.t("All alerts are off", "كل التنبيهات متوقفة")
            5 -> L.t("On for the five prayers", "مفعّلة للصلوات الخمس")
            else -> on.joinToString(" · ") { it.label }
        }
    }

    /** What the alarms need and do not have yet. Do Not Disturb counts only when a prayer silences the phone. */
    fun missing(): Int = listOf(notifyOk(), PrayerScheduler.canExact(act), batteryOk(),
        !volumeZero(), Silence.allowed(act, store) || Prayer.values().none { it.isPrayer && store.silent(it) > 0 }).count { !it }

    /** Tones that must be heard on a silent phone play on the alarm volume, which is at zero. */
    private fun volumeZero() = store.loudLevel != PrayerStore.LOUD_OFF && PrayerScheduler.alarmMuted(act)

    fun phoneSummary(): String = when (val n = missing()) {
        0 -> L.t("Everything is allowed ✓", "كل شيء مسموح ✓")
        1 -> L.t("One thing needs your attention", "أمر واحد يحتاج انتباهك")
        2 -> L.t("Two things need your attention", "أمران يحتاجان انتباهك")
        else -> L.t("$n things need your attention", "$n أمور تحتاج انتباهك")
    }

    // ── Rows ────────────────────────────────────────────────────────────────────

    fun times(): List<SetItem> {
        val m = PrayerMethods.byId(store.methodId)
        return listOf(
            SetHead(L.t("Location", "الموقع")),
            SetRow(R.drawable.ic_q_compass, L.t("Place", "المكان"), store.placeLabel) { chooseLocation() },
            SetRow(R.drawable.ic_q_sync, L.t("Detect location when the app opens", "تحديد الموقع تلقائيًا عند فتح التطبيق"), on = store.autoLocate) {
                store.autoLocate = !store.autoLocate
                if (store.autoLocate) detect()
            },
            SetHead(L.t("Calculation", "حساب الأوقات")),
            SetRow(R.drawable.ic_q_clock, L.t("Method", "طريقة الحساب"), m.name) { chooseMethod() },
            if (m.id == "uae") SetRow(R.drawable.ic_q_mosque, L.t("Official reference point (UAE)", "النقطة المرجعية الرسمية (الإمارات)"), refSummary(m), on = store.officialRef) { store.officialRef = !store.officialRef; changed() } else null,
            SetRow(R.drawable.ic_q_sun, L.t("Asr", "العصر"), if (store.hanafi) L.t("Two shadows (Hanafi)", "ظل المثلين (حنفي)") else L.t("One shadow (majority)", "ظل المثل (الجمهور)")) { store.hanafi = !store.hanafi; changed() },
            SetRow(R.drawable.ic_q_moon, L.t("Hijri date correction", "تصحيح التاريخ الهجري"), if (store.hijriShift == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("%+d days", "%+d يوم").format(store.hijriShift))) { chooseHijriShift() },
            SetHead(L.t("Adjust the times", "ضبط الأوقات")),
            SetRow(R.drawable.ic_q_check, L.t("Match an official timetable", "مطابقة جدول رسمي"), L.t("Enter today's times from your timetable", "أدخل أوقات اليوم من جدولك")) { calibrate() },
            SetRow(R.drawable.ic_tune, L.t("Adjust minutes per prayer", "تعديل دقائق كل وقت"), adjustSummary()) { chooseAdjust() }
        ).filterNotNull()
    }

    fun alerts(): List<SetItem> {
        val muted = PrayerScheduler.alarmMuted(act)
        return listOf(SetHead(L.t("Each prayer", "كل صلاة"))) +
            Prayer.values().map { p -> SetRow(if (store.mode(p) == PrayerMode.OFF) R.drawable.ic_q_bell_off else R.drawable.ic_q_bell, p.label, prayerSummary(p)) { prayerSheet(p) } } +
            listOf(
                SetNote(L.t("Tap a prayer to set its alert, the reminder before it, and when the phone goes silent after it.", "اضغط على الصلاة لضبط تنبيهها والتذكير قبلها ووقت كتم الهاتف بعدها.")),
                SetRow(R.drawable.ic_q_moon, L.t("During prayer the phone", "أثناء الصلاة يكون الهاتف"), quietName(store.silentVibrate)) { chooseQuiet() },
                SetHead(L.t("Adhan sound", "صوت الأذان")),
                SetRow(R.drawable.ic_q_mosque, L.t("Adhan for prayers", "أذان الصلوات"), PrayerAdhans.label(store.adhanFile) ?: PrayerAdhans.all[0].name) { chooseSound(false) },
                SetRow(R.drawable.ic_s_dawn, L.t("Fajr adhan", "أذان الفجر"), PrayerAdhans.label(store.fajrAdhanFile) ?: L.t("Same as the other prayers", "مثل بقية الصلوات")) { chooseSound(true) },
                SetRow(R.drawable.ic_q_volume, L.t("Adhan volume", "مستوى صوت الأذان"), if (store.adhanVolume == 0) L.t("Phone's alarm volume", "صوت المنبّه في الهاتف") else PrayerUi.ar("${store.adhanVolume}%")) { chooseAdhanVolume() },
                SetRow(R.drawable.ic_q_play, L.t("Test the adhan now", "تجربة الأذان الآن"), chevron = false) { PrayerScheduler.startAdhan(act, Prayer.DHUHR) },
                SetHead(L.t("Tones", "النغمات")),
                SetRow(R.drawable.ic_q_bell, L.t("Short alert tone", "نغمة التنبيه القصير"), PrayerTones.label(act, store.alertTone)) { chooseTone(false) },
                SetRow(R.drawable.ic_q_clock, L.t("Reminder tone (before prayer, suhoor, imsak)", "نغمة التذكيرات (قبل الصلاة، السحور، الإمساك)"), PrayerTones.label(act, store.preTone)) { chooseTone(true) },
                SetHead(L.t("Sound on a silent phone", "الصوت والهاتف صامت")),
                SetRow(R.drawable.ic_q_moon, L.t("Alerts when the phone is silent", "التنبيهات عندما يكون الهاتف صامتًا"), loudName(store.loudLevel)) { chooseLoud() },
                SetRow(R.drawable.ic_q_volume, L.t("Alarm volume", "صوت المنبّه"), if (muted) L.t("Zero: nothing will be heard · tap to raise", "صفر: لن يُسمع شيء · اضغط لرفعه") else L.t("Tap to change", "اضغط للتعديل"), warn = muted) { PrayerScheduler.showAlarmVolume(act) },
                SetRow(R.drawable.ic_q_play, L.t("Test the short tone now", "تجربة النغمة القصيرة الآن"), L.t("Put the phone on silent first", "اجعل الهاتف صامتًا أولًا"), chevron = false) { PrayerScheduler.testAlert(act) },
                SetNote(L.t("Tones and reminders then play on the alarm volume, like an alarm clock, so they are heard on silent and vibrate. The adhan always does. Raise the alarm volume once; the phone's ringer volume is not used.", "تُشغَّل النغمات والتذكيرات حينها على صوت المنبّه كالمنبّه تمامًا، فتُسمع والهاتف صامت أو على الاهتزاز. أما الأذان فهكذا دائمًا. ارفع صوت المنبّه مرة واحدة؛ ولا يُستخدم صوت الرنين."))
            )
    }

    fun occasions(): List<SetItem> = listOf(
        SetHead(L.t("Iqama", "الإقامة")),
        SetRow(R.drawable.ic_q_clock, L.t("Iqama minutes", "دقائق الإقامة"), iqamaSummary()) { chooseIqama() },
        SetRow(R.drawable.ic_s_hourglass, L.t("Iqama countdown after the adhan", "عدّاد الإقامة بعد الأذان"), L.t("Notification, Home, prayer page and widgets", "في الإشعار والرئيسية وصفحة الصلاة وأدوات الشاشة"), on = store.iqamaCountdown) {
            store.iqamaCountdown = !store.iqamaCountdown
            store.iqamaHidden = 0L
            changed()
        },
        if (store.iqamaCountdown) SetRow(R.drawable.ic_q_screen, L.t("Look of the iqama countdown", "شكل عدّاد الإقامة"), if (store.iqamaStyle == PrayerStore.IQAMA_LIVE) L.t("System live update (status bar too)", "تحديث مباشر من النظام (وفي شريط الحالة)") else L.t("Big card with a progress bar", "بطاقة كبيرة مع شريط تقدّم")) {
            store.iqamaStyle = if (store.iqamaStyle == PrayerStore.IQAMA_LIVE) PrayerStore.IQAMA_CARD else PrayerStore.IQAMA_LIVE
            store.iqamaHidden = 0L
            changed()
        } else null,
        SetRow(R.drawable.ic_q_bell, L.t("When the iqama comes", "عند وقت الإقامة"), L.t("Soft vibration and “Iqama now”", "اهتزاز خفيف وإشعار «الإقامة الآن»"), on = store.iqamaAlert) {
            store.iqamaAlert = !store.iqamaAlert
            changed()
        },
        SetRow(R.drawable.ic_q_lock, L.t("Always-on next-prayer countdown", "عدّاد الصلاة القادمة الدائم"), L.t("In the notifications and on the lock screen", "في الإشعارات وعلى شاشة القفل"), on = store.lockCountdown) {
            store.lockCountdown = !store.lockCountdown
            if (!store.lockCountdown) NotificationManagerCompat.from(act).cancel(PrayerCountdown.ID) else needNotifications()
            changed()
        },
        SetHead(L.t("Duha", "الضحى")),
        SetRow(R.drawable.ic_s_sunrise, L.t("Starts after sunrise", "يبدأ بعد الشروق"), mins(store.duhaStart)) { chooseDuha(L.t("Starts after sunrise", "يبدأ بعد الشروق"), intArrayOf(10, 15, 20, 25, 30)) { store.duhaStart = it } },
        SetRow(R.drawable.ic_q_sun, L.t("Ends before Dhuhr", "ينتهي قبل الظهر"), mins(store.duhaEnd)) { chooseDuha(L.t("Ends before Dhuhr", "ينتهي قبل الظهر"), intArrayOf(5, 10, 15, 20, 30)) { store.duhaEnd = it } },
        SetRow(R.drawable.ic_q_bell, L.t("Notify when it starts", "تنبيه عند دخول وقته"), on = store.duhaNotify) { store.duhaNotify = !store.duhaNotify; changed() },
        SetRow(R.drawable.ic_q_clock, L.t("Notify before it ends", "تنبيه قبل خروج وقته"), if (store.duhaBefore == 0) L.t("Off", "متوقف") else mins(store.duhaBefore)) { chooseDuha(L.t("Notify before it ends", "تنبيه قبل خروج وقته"), intArrayOf(0, 15, 30, 45)) { store.duhaBefore = it } },
        SetHead(L.t("Sunnah fasts", "صيام السنة")),
        SetRow(R.drawable.ic_stat_moon, L.t("Show on Home", "إظهاره في الرئيسية"), L.t("Mondays, Thursdays, white days, Arafah and Ashura, from Asr of the day before", "الاثنين والخميس والأيام البيض وعرفة وعاشوراء، من عصر اليوم السابق"), on = store.fastCard) {
            store.fastCard = !store.fastCard; changed()
        },
        SetHead(L.t("Friday", "الجمعة")),
        SetRow(R.drawable.ic_s_mimbar, L.t("Friday mode", "وضع الجمعة"), L.t("Jumu'ah instead of Dhuhr on Fridays", "الجمعة بدل الظهر يوم الجمعة"), on = store.fridayMode) { store.fridayMode = !store.fridayMode; changed() },
        SetRow(R.drawable.ic_q_clock, L.t("Khutbah time", "وقت الخطبة"), khutbahSummary()) { chooseKhutbah() },
        SetRow(R.drawable.ic_q_book, L.t("Surat Al-Kahf reminder", "تذكير سورة الكهف"), if (store.kahfMinute < 0) L.t("Off", "متوقف") else L.t("Fridays at ", "كل جمعة الساعة ") + PrayerUi.ar(PrayerCalc.clock(store.kahfMinute))) { chooseKahf() },
        SetRow(R.drawable.ic_q_repeat, L.t("Remind me again after Asr", "ذكّرني مرة أخرى بعد العصر"), L.t("Only if Al-Kahf is not marked as read yet", "إن لم تسجّل قراءة الكهف بعد"), on = store.kahfAgain) {
            store.kahfAgain = !store.kahfAgain
            if (store.kahfAgain) needNotifications()
            changed()
        },
        SetRow(R.drawable.ic_q_moon, L.t("Silent until, after the khutbah begins", "الصمت حتى، بعد بدء الخطبة"), mins(store.fridaySilentAfter)) { chooseFridaySilent() },
        SetNote(L.t("On Fridays the iqama countdown (when it is on) runs to the khutbah. The silent time above is used when silence is set for Dhuhr.", "يوم الجمعة يعدّ عدّاد الإقامة (إن كان مفعّلًا) إلى الخطبة. ويُعمل بمدة الصمت أعلاه إذا كان كتم الهاتف مفعّلًا للظهر.")),
        SetHead(L.t("Ramadan", "رمضان")),
        SetRow(R.drawable.ic_q_moon, L.t("Ramadan mode", "وضع رمضان"), when (store.ramadanMode) { Ramadan.ON -> L.t("On", "مفعّل"); Ramadan.OFF -> L.t("Off", "متوقف"); else -> L.t("Automatic (from the Hijri date)", "تلقائي (من التاريخ الهجري)") }) { chooseRamadan() },
        SetRow(R.drawable.ic_s_dawn, L.t("Imsak before Fajr", "الإمساك قبل الفجر"), if (store.imsakMinutes == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("${store.imsakMinutes} minutes", "${store.imsakMinutes} دقائق"))) { chooseImsak() },
        SetRow(R.drawable.ic_s_fork, L.t("Suhoor reminder", "تذكير السحور"), if (store.suhoorMinutes == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("${store.suhoorMinutes} min before imsak", "قبل الإمساك بـ ${L.minutesAr(store.suhoorMinutes)}"))) { chooseSuhoor() },
        SetNote(L.t("In Ramadan the prayer screen shows an iftar and imsak countdown, and Maghrib is called “Iftar” in alerts.", "في رمضان يظهر عدّاد الإفطار والإمساك في شاشة الصلاة، وتُسمّى صلاة المغرب «الإفطار» في التنبيهات."))
    ).filterNotNull()

    fun phone(): List<SetItem> {
        val exact = PrayerScheduler.canExact(act)
        val policy = PrayerScheduler.hasPolicyAccess(act)
        return listOfNotNull(
            if (volumeZero()) SetRow(R.drawable.ic_q_volume, L.t("Alarm volume", "صوت المنبّه"), L.t("Zero: nothing will be heard · tap to raise", "صفر: لن يُسمع شيء · اضغط لرفعه"), warn = true) { PrayerScheduler.showAlarmVolume(act) } else null,
            SetRow(R.drawable.ic_q_bell, L.t("Notifications", "الإشعارات"), yes(notifyOk()), warn = !notifyOk()) { askNotifications() },
            SetRow(R.drawable.ic_s_alarm, L.t("Exact alarm", "المنبّه الدقيق"), yes(exact), warn = !exact) { openExactAlarm() },
            SetRow(R.drawable.ic_s_infinity, L.t("No battery restriction", "عدم تقييد البطارية"), if (batteryOk()) L.t("Allowed ✓", "مسموح ✓") else L.t("Restricted", "مقيّد"), warn = !batteryOk()) {
                runCatching { act.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            },
            SetRow(R.drawable.ic_q_moon, L.t("Do Not Disturb access (for silencing)", "الوصول إلى «عدم الإزعاج» (للكتم)"), yes(policy)) {
                runCatching { act.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            },
            SetNote(L.t("The adhan and the reminders arrive on time only when these are allowed.", "لا يصل الأذان والتذكيرات في وقتها إلا بالسماح بهذه."))
        )
    }

    /** For anything in Settings that sends a notification: asks for the permission when it is missing. */
    fun needNotifications() { if (!notifyOk()) askNotifications() }

    private fun notifyOk() = NotificationManagerCompat.from(act).areNotificationsEnabled()
    private fun batteryOk() = (act.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(act.packageName)
    private fun yes(b: Boolean) = if (b) L.t("Granted ✓", "ممنوح ✓") else L.t("Not granted", "غير ممنوح")

    private fun changed() { PrayerScheduler.schedule(act); render() }

    private fun modeName(m: Int) = when (m) { PrayerMode.ADHAN -> L.t("Adhan", "الأذان"); PrayerMode.BEEP -> L.t("Short tone", "نغمة قصيرة"); else -> L.t("None", "بدون") }
    private fun mins(n: Int) = PrayerUi.ar(L.t("$n min", L.minutesAr(n)))

    /** "Adhan · reminder 10 min before · silent 15 min after 3 min" */
    private fun prayerSummary(p: Prayer): String {
        val parts = ArrayList<String>()
        parts += modeName(store.mode(p))
        if (store.mode(p) != PrayerMode.OFF && p.isPrayer) {
            if (store.pre(p) > 0) parts += L.t("reminder ${mins(store.pre(p))} before", "تذكير قبلها بـ ${mins(store.pre(p))}")
            if (store.silent(p) > 0) parts += L.t("silent ${mins(store.silent(p))} from ${mins(store.silentDelay(p))} after", "كتم ${mins(store.silent(p))} بعد ${mins(store.silentDelay(p))}")
        }
        return parts.joinToString(" · ")
    }

    /** Everything for one prayer in one sheet; each row opens a short choice and the sheet comes back updated. */
    private fun prayerSheet(p: Prayer) {
        fun back() { PrayerScheduler.schedule(act); render(); prayerSheet(p) }
        fun pick(title: String, labels: List<String>, current: Int, onPick: (Int) -> Unit) {
            // the choices open inside the same sheet, so it does not close and re-open
            com.pdfreader.app.quran.showQuranChoices(act, th, title, p.label, labels, current, { i -> onPick(i); back() }, { prayerSheet(p) })
        }
        val none = L.t("None", "بدون")
        val items = ArrayList<com.pdfreader.app.quran.SheetItem>()
        val modes = intArrayOf(PrayerMode.OFF, PrayerMode.BEEP, PrayerMode.ADHAN)
        items += com.pdfreader.app.quran.SheetItem(com.pdfreader.app.R.drawable.ic_q_bell, L.t("Alert at prayer time", "التنبيه عند وقت الصلاة"), modeName(store.mode(p))) {
            pick(L.t("Alert at prayer time", "التنبيه عند وقت الصلاة"), modes.map { modeName(it) }, modes.indexOf(store.mode(p)).coerceAtLeast(0)) { i -> store.setMode(p, modes[i]) }
        }
        if (p.isPrayer) {
            val pres = intArrayOf(0, 5, 10, 15, 20, 30)
            items += com.pdfreader.app.quran.SheetItem(com.pdfreader.app.R.drawable.ic_q_clock, L.t("Reminder before", "تذكير قبل الصلاة"), if (store.pre(p) == 0) none else mins(store.pre(p))) {
                pick(L.t("Reminder before", "تذكير قبل الصلاة"), pres.map { if (it == 0) none else mins(it) }, pres.indexOf(store.pre(p)).coerceAtLeast(0)) { i -> store.setPre(p, pres[i]) }
            }
            val sil = intArrayOf(0, 5, 10, 15, 20, 30, 45, 60)
            items += com.pdfreader.app.quran.SheetItem(com.pdfreader.app.R.drawable.ic_q_moon, L.t("Silence the phone for", "كتم الهاتف لمدة"),
                (if (store.silent(p) == 0) none else mins(store.silent(p))) + if (store.silent(p) > 0 && !Silence.allowed(act, store)) L.t(" · needs Do Not Disturb access", " · يحتاج إذن عدم الإزعاج") else "") {
                pick(L.t("Silence the phone for", "كتم الهاتف لمدة"), sil.map { if (it == 0) none else mins(it) }, sil.indexOf(store.silent(p)).coerceAtLeast(0)) { i ->
                    store.setSilent(p, sil[i])
                    if (sil[i] > 0 && !Silence.allowed(act, store)) {
                        Toast.makeText(act, L.t("Allow Do Not Disturb access for Booky, then come back", "اسمح لـ Booky بالوصول إلى «عدم الإزعاج» ثم ارجع"), Toast.LENGTH_LONG).show()
                        runCatching { act.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                    }
                }
            }
            val delays = intArrayOf(2, 3, 5, 10, 15)
            items += com.pdfreader.app.quran.SheetItem(com.pdfreader.app.R.drawable.ic_q_history, L.t("Silence starts after", "يبدأ الكتم بعد"), L.t("${mins(store.silentDelay(p))} (so the adhan is heard first)", "${mins(store.silentDelay(p))} (ليُسمع الأذان أولًا)")) {
                pick(L.t("Silence starts after", "يبدأ الكتم بعد"), delays.map { mins(it) }, delays.indexOf(store.silentDelay(p)).let { if (it < 0) 1 else it }) { i -> store.setSilentDelay(p, delays[i]) }
            }
            items += com.pdfreader.app.quran.SheetItem(com.pdfreader.app.R.drawable.ic_q_copy, L.t("Use these settings for all prayers", "تطبيق هذه الإعدادات على كل الصلوات"), null) {
                for (q in Prayer.values()) if (q.isPrayer && q != p) {
                    store.setMode(q, store.mode(p)); store.setPre(q, store.pre(p)); store.setSilent(q, store.silent(p)); store.setSilentDelay(q, store.silentDelay(p))
                }
                back()
            }
        }
        com.pdfreader.app.quran.showQuranSheet(act, th, p.label, prayerSummary(p), items, grid = false)
    }

    // ── place
    private fun chooseLocation() {
        val names = arrayOf(L.t("Detect my location (GPS)", "تحديد موقعي (GPS)"), L.t("Choose a city", "اختيار مدينة"), L.t("Enter coordinates", "إدخال الإحداثيات"))
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Place", "المكان")).setItems(names) { _, i ->
            when (i) {
                0 -> detect()
                1 -> PrayerUi.citySheet(act, th) { c -> store.autoLocate = false; store.place(c); store.methodId = c.method; changed() }
                else -> manualCoords()
            }
        }.show()
    }

    private fun detect() {
        if (!PrayerLocation.has(act)) { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION); return }
        Toast.makeText(act, L.t("Finding your location…", "جارٍ تحديد الموقع…"), Toast.LENGTH_SHORT).show()
        PrayerLocation.locate(act) { loc ->
            if (loc == null) { Toast.makeText(act, L.t("Could not find your location. Turn on GPS or choose a city", "تعذّر تحديد الموقع، فعّل GPS أو اختر مدينة"), Toast.LENGTH_LONG).show(); return@locate }
            PrayerLocation.apply(act, loc); changed()
        }
    }

    private fun manualCoords() {
        val lat = EditText(act).apply { hint = L.t("Latitude (e.g. 24.4539)", "خط العرض (مثال 24.4539)"); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(store.lat.toString()) }
        val lng = EditText(act).apply { hint = L.t("Longitude (e.g. 54.3773)", "خط الطول (مثال 54.3773)"); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(store.lng.toString()) }
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0); addView(lat); addView(lng) }
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Coordinates", "الإحداثيات")).setView(box).setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
            val a = lat.text.toString().toDoubleOrNull(); val b = lng.text.toString().toDoubleOrNull()
            if (a == null || b == null || a !in -90.0..90.0 || b !in -180.0..180.0) { Toast.makeText(act, L.t("Invalid coordinates", "إحداثيات غير صحيحة"), Toast.LENGTH_LONG).show(); return@setPositiveButton }
            val c = PrayerCities.nearest(a, b)
            store.autoLocate = false; store.lat = a; store.lng = b; store.tzId = c.tz; store.placeName = "إحداثيات (${PrayerUi.ar("%.2f".format(a))}، ${PrayerUi.ar("%.2f".format(b))})"
            changed()
        }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── calculation
    private fun chooseMethod() {
        val names = PrayerMethods.all.map { it.name }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Method", "طريقة الحساب"))
            .setSingleChoiceItems(names, PrayerMethods.all.indexOfFirst { it.id == store.methodId }.coerceAtLeast(0)) { d, i -> d.dismiss(); store.methodId = PrayerMethods.all[i].id; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseHijriShift() {
        val vals = intArrayOf(-2, -1, 0, 1, 2)
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Hijri date correction", "تصحيح التاريخ الهجري"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("%+d days", "%+d يوم").format(it)) }.toTypedArray(), vals.indexOf(store.hijriShift)) { d, i -> d.dismiss(); store.hijriShift = vals[i]; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun adjustSummary(): String {
        val a = store.adjust()
        return if (a.all { it == 0 }) L.t("None", "بدون") else L.t("Adjusted", "معدّل")
    }

    private fun iqamaSummary(): String =
        if (store.iqamaIsDefault()) L.t("Default (Fajr 25 · Dhuhr 20 · Asr 20 · Maghrib 8 · Isha 20)", "الافتراضي (الفجر ٢٥ · الظهر ٢٠ · العصر ٢٠ · المغرب ٨ · العشاء ٢٠)")
        else Prayer.values().filter { it != Prayer.SUNRISE }.joinToString(" · ") { "${it.label} ${PrayerUi.ar(store.iqama(it).toString())}" }

    /** Choose how many minutes after the call to prayer the iqama is, per prayer. */
    private fun khutbahSummary(): String = when {
        store.jumuahMinute >= 0 -> PrayerUi.ar(PrayerCalc.clock(store.jumuahMinute))
        store.khutbah() != null -> PrayerUi.ar(PrayerCalc.clock(store.khutbah()!!)) + L.t(" · official UAE time", " · التوقيت الرسمي في الإمارات")
        else -> L.t("Same as the Dhuhr iqama", "مثل إقامة الظهر")
    }

    private fun pickMinute(start: Int, onPick: (Int) -> Unit) =
        android.app.TimePickerDialog(act, { _, h, m -> onPick(h * 60 + m); changed() }, start / 60, start % 60, android.text.format.DateFormat.is24HourFormat(act)).show()

    private fun chooseKhutbah() {
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Khutbah time", "وقت الخطبة")).setItems(arrayOf(L.t("Automatic", "تلقائي"), L.t("Choose a time", "اختيار وقت"))) { _, i ->
            if (i == 0) { store.jumuahMinute = -1; changed() } else pickMinute(store.khutbah() ?: PrayerStore.UAE_KHUTBAH) { store.jumuahMinute = it }
        }.show()
    }

    private fun chooseDuha(title: String, values: IntArray, onPick: (Int) -> Unit) {
        val labels = values.map { if (it == 0) L.t("Off", "متوقف") else mins(it) }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(title).setItems(labels) { _, i -> onPick(values[i]); changed() }.show()
    }

    private fun quietName(vibrate: Boolean) = if (vibrate) L.t("Vibrates", "على الاهتزاز") else L.t("Is on Do Not Disturb (alarms only)", "في «عدم الإزعاج» (المنبّهات فقط)")

    private fun chooseQuiet() {
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("During prayer the phone", "أثناء الصلاة يكون الهاتف"))
            .setSingleChoiceItems(arrayOf(quietName(false), quietName(true)), if (store.silentVibrate) 1 else 0) { d, i ->
                d.dismiss()
                Silence.release(act)      // a silent time running now ends in the way it began
                store.silentVibrate = i == 1
                if (i == 0 && !PrayerScheduler.hasPolicyAccess(act) && Prayer.values().any { it.isPrayer && store.silent(it) > 0 }) {
                    Toast.makeText(act, L.t("Allow Do Not Disturb access for Booky, then come back", "اسمح لـ Booky بالوصول إلى «عدم الإزعاج» ثم ارجع"), Toast.LENGTH_LONG).show()
                    runCatching { act.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                }
                changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseFridaySilent() {
        val vals = intArrayOf(20, 30, 45, 60, 75)
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Silent until, after the khutbah begins", "الصمت حتى، بعد بدء الخطبة"))
            .setItems(vals.map { mins(it) }.toTypedArray()) { _, i -> store.fridaySilentAfter = vals[i]; changed() }.show()
    }

    private fun chooseKahf() {
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Surat Al-Kahf reminder", "تذكير سورة الكهف")).setItems(arrayOf(L.t("Choose a time", "اختيار وقت"), L.t("Off", "متوقف"))) { _, i ->
            if (i == 1) { store.kahfMinute = -1; changed() } else pickMinute(store.kahfMinute.takeIf { it >= 0 } ?: (9 * 60)) { store.kahfMinute = it }
        }.show()
    }

    private fun chooseIqama() {
        val list = Prayer.values().filter { it != Prayer.SUNRISE }
        val names = list.map { "${it.label}  ${PrayerUi.ar(store.iqama(it).toString())}" + L.t(" min", " د") }.toMutableList()
        names += L.t("Back to the defaults", "العودة إلى الافتراضي")
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Minutes from the call to the iqama", "الدقائق بين الأذان والإقامة")).setItems(names.toTypedArray()) { _, i ->
            if (i == list.size) { store.resetIqama(); changed(); return@setItems }
            val p = list[i]
            val input = EditText(act).apply { hint = L.t("Minutes (0 - 90)", "عدد الدقائق (٠ - ٩٠)"); inputType = InputType.TYPE_CLASS_NUMBER; setText(store.iqama(p).toString()) }
            val box = LinearLayout(act).apply { setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(p.label).setView(box).setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
                store.setIqama(p, input.text.toString().trim().toIntOrNull() ?: store.iqama(p)); changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
        }.setNegativeButton(L.t("Close", "إغلاق"), null).show()
    }

    /** One tap: back to the printed official minutes (no extra minutes) when the official table covers this place. */
    private fun matchOfficial() {
        val s = store.setup()
        if (!PrayerCalc.isOfficial(LocalDate.now(s.zone), s)) {
            Toast.makeText(act, L.t("The official table covers the Abu Dhabi area with the UAE method (Asr: majority)", "الجدول الرسمي يخص منطقة أبوظبي بالطريقة الإماراتية (العصر: الجمهور)"), Toast.LENGTH_LONG).show()
            return
        }
        store.setAllAdjust(IntArray(6)); changed()
        val end = UaeOfficialTable.range().second
        Toast.makeText(act, L.t("Matched: the official table is used until ${end}", "تمت المطابقة: الجدول الرسمي مستخدم حتى ${PrayerUi.ar(end.toString())}"), Toast.LENGTH_LONG).show()
    }

    private fun chooseAdjust() {
        val a = store.adjust()
        val names = Prayer.values().map { "${it.label}  ${PrayerUi.ar("%+d".format(a[it.ordinal]))}" + L.t(" min", " د") }.toMutableList()
        names += L.t("Reset all to zero", "إعادة الكل إلى صفر")
        names += L.t("Match the official table", "مطابقة الجدول الرسمي")
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Add or subtract minutes", "إضافة أو إنقاص دقائق")).setItems(names.toTypedArray()) { _, i ->
            if (i == 6) { store.setAllAdjust(IntArray(6)); changed(); return@setItems }
            if (i == 7) { matchOfficial(); return@setItems }
            val p = Prayer.values()[i]
            val input = EditText(act).apply { hint = L.t("Minutes (e.g. 2 or -3)", "عدد الدقائق (مثل 2 أو -3)"); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(a[i].toString()) }
            val box = LinearLayout(act).apply { setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(p.label).setView(box).setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
                store.setAdjust(i, input.text.toString().trim().toIntOrNull() ?: 0); changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
        }.setNegativeButton(L.t("Close", "إغلاق"), null).show()
    }

    private fun latin(s: String) = s.map { if (it in '٠'..'٩') '0' + (it - '٠') else it }.joinToString("").trim()

    /** Type today's six times as printed in an official table; the app learns the minutes that make its result identical. */
    private fun calibrate() {
        val s = store.setup()
        val today = LocalDate.now(s.zone)
        val cur = PrayerCalc.day(today, s)
        val fields = Prayer.values().map { p ->
            EditText(act).apply { hint = "${p.label} (HH:MM)"; inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME; setText(cur.clock(p)); textDirection = View.TEXT_DIRECTION_LTR }
        }
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0)
            addView(PrayerUi.text(context, L.t("Enter today's times (${today}) as in your official timetable:", "أدخل أوقات اليوم (${PrayerUi.ar(today.toString())}) كما في جدولك الرسمي:"), 13f, th.inkSoft))
            fields.forEachIndexed { i, f -> addView(PrayerUi.text(context, Prayer.values()[i].label, 12f, th.inkSoft)); addView(f) }
        }
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Match a timetable", "مطابقة جدول")).setView(ScrollView(act).apply { addView(box) })
            .setPositiveButton(L.t("Match", "مطابقة")) { _, _ ->
                val target = IntArray(6)
                for ((i, f) in fields.withIndex()) {
                    val parts = latin(f.text.toString()).split(":")
                    val h = parts.getOrNull(0)?.toIntOrNull(); val mi = parts.getOrNull(1)?.toIntOrNull()
                    if (h == null || mi == null || h !in 0..23 || mi !in 0..59) { Toast.makeText(act, L.t("Invalid time: ${Prayer.values()[i].label}", "وقت غير صحيح: ${Prayer.values()[i].label}"), Toast.LENGTH_LONG).show(); return@setPositiveButton }
                    target[i] = h * 60 + mi
                }
                val method = PrayerMethods.byId(store.methodId)
                val total = PrayerCalc.calibrate(today, s, target)
                store.setAllAdjust(IntArray(6) { total[it] - method.offsets[it] })
                Toast.makeText(act, L.t("Matched to your timetable", "تمت المطابقة مع جدولك"), Toast.LENGTH_LONG).show()
                changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── Ramadan
    private fun chooseRamadan() {
        val vals = intArrayOf(Ramadan.AUTO, Ramadan.ON, Ramadan.OFF)
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Ramadan mode", "وضع رمضان"))
            .setSingleChoiceItems(arrayOf(L.t("Automatic (from the Hijri date)", "تلقائي (من التاريخ الهجري)"), L.t("Always on", "مفعّل دائمًا"), L.t("Off", "متوقف")), vals.indexOf(store.ramadanMode).coerceAtLeast(0)) { d, i -> d.dismiss(); store.ramadanMode = vals[i]; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseImsak() {
        val vals = intArrayOf(0, 5, 10, 15)
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Imsak before Fajr", "الإمساك قبل الفجر"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("$it minutes", "$it دقائق")) }.toTypedArray(), vals.indexOf(store.imsakMinutes).coerceAtLeast(0)) { d, i -> d.dismiss(); store.imsakMinutes = vals[i]; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseSuhoor() {
        val vals = intArrayOf(0, 15, 30, 45, 60)
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Suhoor reminder", "تذكير السحور"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("$it min before imsak", "قبل الإمساك بـ ${L.minutesAr(it)}")) }.toTypedArray(), vals.indexOf(store.suhoorMinutes).coerceAtLeast(0)) { d, i -> d.dismiss(); store.suhoorMinutes = vals[i]; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun refSummary(m: PrayerMethod): String = when {
        m.id != "uae" -> L.t("UAE method only", "للطريقة الإماراتية فقط")
        !store.officialRef -> L.t("Off · exact GPS position", "متوقف · موقعك الدقيق")
        else -> store.officialCity()?.let { L.t("On · times for ${it.label}, as the printed table", "مفعّل · أوقات ${it.label} كالجدول المطبوع") } ?: L.t("On · no UAE city near you", "مفعّل · لا توجد مدينة إماراتية قريبة")
    }

    // ── sound on a silent phone
    private fun loudName(l: Int) = when (l) {
        PrayerStore.LOUD_OFF -> L.t("Follow the phone's silent mode", "حسب وضع الصمت في الهاتف")
        PrayerStore.LOUD_ALL -> L.t("Prayer alerts and azkar reminders", "تنبيهات الصلاة وتذكيرات الأذكار")
        else -> L.t("Prayer alerts and reminders", "تنبيهات الصلاة وتذكيراتها")
    }

    private fun chooseLoud() {
        val vals = intArrayOf(PrayerStore.LOUD_PRAYER, PrayerStore.LOUD_ALL, PrayerStore.LOUD_OFF)
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Alerts when the phone is silent", "التنبيهات عندما يكون الهاتف صامتًا"))
            .setSingleChoiceItems(vals.map { loudName(it) }.toTypedArray(), vals.indexOf(store.loudLevel).coerceAtLeast(0)) { d, i ->
                d.dismiss(); store.loudLevel = vals[i]
                PrayerScheduler.ensureChannels(act); changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseAdhanVolume() {
        val vals = intArrayOf(0, 40, 60, 80, 100)
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(L.t("Adhan volume", "مستوى صوت الأذان"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("Phone's alarm volume (raised if it is zero)", "صوت المنبّه في الهاتف (يُرفع إن كان صفرًا)") else PrayerUi.ar("$it%") }.toTypedArray(), vals.indexOf(store.adhanVolume).coerceAtLeast(0)) { d, i ->
                d.dismiss(); store.adhanVolume = vals[i]; render()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── tones
    private fun setTone(pre: Boolean, key: String) {
        if (pre) store.preTone = key else store.alertTone = key
        PrayerScheduler.ensureChannels(act)
        changed()
    }

    /** Tap a tone to hear it, then choose. The last entry opens the phone's own notification sounds. */
    private fun chooseTone(pre: Boolean) {
        val cur = if (pre) store.preTone else store.alertTone
        val keys = PrayerTones.all.map { it.key }
        var picked = keys.indexOf(cur)
        val names = (PrayerTones.all.map { it.name } + L.t("Phone ringtone…", "نغمة من الهاتف…")).toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(if (pre) L.t("Reminder tone", "نغمة التذكيرات") else L.t("Short alert tone", "نغمة التنبيه القصير"))
            .setSingleChoiceItems(names, picked) { _, i ->
                picked = i
                if (i < keys.size) PrayerTones.preview(act, keys[i]) else PrayerTones.stopPreview()
            }
            .setPositiveButton(L.t("Select", "اختيار")) { _, _ ->
                PrayerTones.stopPreview()
                if (picked in keys.indices) setTone(pre, keys[picked])
                else {
                    toneForPre = pre
                    val it = Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_NOTIFICATION)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    if (PrayerTones.isSystem(cur)) it.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(cur.removePrefix(PrayerTones.SYS)))
                    runCatching { pickSystemTone.launch(it) }
                }
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null)
            .setOnDismissListener { PrayerTones.stopPreview() }
            .show()
    }

    // ── sounds
    private fun chooseSound(fajr: Boolean) {
        val cur = if (fajr) store.fajrAdhanFile else store.adhanFile
        val adhans = PrayerAdhans.all
        var picked = adhans.indexOfFirst { it.key == PrayerAdhans.key(cur) }.let { if (it >= 0) it else if (cur != null) adhans.size else if (fajr) -1 else 0 }
        val names = (adhans.map { it.name } + L.t("Choose a sound file from the phone", "اختيار ملف صوتي من الهاتف")).toTypedArray()
        val b = com.pdfreader.app.ui.base.SheetDialog.Builder(act).setTitle(if (fajr) L.t("Fajr adhan", "أذان الفجر") else L.t("Adhan for prayers", "أذان الصلوات"))
            .setSingleChoiceItems(names, picked) { _, i ->
                picked = i
                if (i < adhans.size) PrayerAdhans.preview(act, adhans[i]) else PrayerAdhans.stopPreview()
            }
            .setPositiveButton(L.t("Select", "اختيار")) { _, _ ->
                PrayerAdhans.stopPreview()
                when {
                    picked in adhans.indices -> {
                        // a copied file is no longer needed once a built-in adhan is chosen
                        if (cur != null && PrayerAdhans.builtIn(cur) == null) File(cur).delete()
                        val v = PrayerAdhans.RAW + adhans[picked].key
                        if (fajr) store.fajrAdhanFile = v else store.adhanFile = v
                        render()
                    }
                    picked == adhans.size -> { pickForFajr = fajr; pickFile.launch(arrayOf("audio/*")) }
                }
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null)
            .setOnDismissListener { PrayerAdhans.stopPreview() }
        // Fajr can go back to "same as the other prayers"; the other prayers go back to Adhan 1
        if (cur != null) b.setNeutralButton(L.t("Default", "الافتراضي")) { _, _ ->
            PrayerAdhans.stopPreview()
            if (PrayerAdhans.builtIn(cur) == null) File(cur).delete()
            if (fajr) store.fajrAdhanFile = null else store.adhanFile = null
            render()
        }
        b.show()
    }

    private fun importAdhan(uri: Uri, fajr: Boolean) {
        Toast.makeText(act, L.t("Copying the file…", "جارٍ نسخ الملف…"), Toast.LENGTH_SHORT).show()
        thread {
            val ok = runCatching {
                val dir = File(act.filesDir, "prayer").apply { mkdirs() }
                val out = File(dir, if (fajr) "adhan_fajr" else "adhan")
                act.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                // reject a file the player cannot open
                val mp = android.media.MediaPlayer()
                try { mp.setDataSource(out.absolutePath); mp.prepare() } finally { mp.release() }
                out.absolutePath
            }
            act.runOnUiThread {
                val path = ok.getOrNull()
                if (path == null) Toast.makeText(act, L.t("Could not open this sound file", "تعذّر فتح هذا الملف الصوتي"), Toast.LENGTH_LONG).show()
                else { if (fajr) store.fajrAdhanFile = path else store.adhanFile = path; Toast.makeText(act, L.t("Adhan selected", "تم اختيار الأذان"), Toast.LENGTH_SHORT).show(); render() }
            }
        }
    }

    // ── permissions
    private fun askNotifications() {
        if (NotificationManagerCompat.from(act).areNotificationsEnabled()) { Toast.makeText(act, L.t("Notifications are on", "الإشعارات مفعّلة"), Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(act, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching { act.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, act.packageName)) }
        }
    }

    private fun openExactAlarm() {
        if (PrayerScheduler.canExact(act)) { Toast.makeText(act, L.t("Exact alarm is granted", "المنبّه الدقيق ممنوح"), Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT >= 31) runCatching { act.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${act.packageName}"))) }
    }
}
