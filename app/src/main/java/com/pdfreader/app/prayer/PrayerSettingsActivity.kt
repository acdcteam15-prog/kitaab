package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.ui.base.BaseActivity
import java.io.File
import java.time.LocalDate
import kotlin.concurrent.thread

/** Everything about prayer times in one scrolling page: place, calculation, alerts, sounds, and the permissions the alarms need. */
class PrayerSettingsActivity : BaseActivity() {

    override val autoBars get() = false
    private lateinit var th: QTheme
    private lateinit var store: PrayerStore
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private var pickForFajr = false

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) detect() }
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { render() }
    private var toneForPre = false
    private val pickSystemTone = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val u: Uri? = if (Build.VERSION.SDK_INT >= 33) r.data?.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                      else @Suppress("DEPRECATION") r.data?.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (u != null) { setTone(toneForPre, PrayerTones.SYS + u) }
    }
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) importAdhan(uri, pickForFajr) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        store = PrayerStore(this)
        PrayerUi.themeWindow(this, th)
        val root = PrayerUi.root(this, th)
        root.addView(PrayerUi.topBar(this, th, L.t("Prayer settings", "إعدادات الصلاة"), { finish() }))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(context, 14), 0, PrayerUi.dp(context, 14), PrayerUi.dp(context, 28)) }
        scroll = ScrollView(this).apply { addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); render() }

    private fun changed() { PrayerScheduler.schedule(this); render() }

    private fun modeName(m: Int) = when (m) { PrayerMode.ADHAN -> L.t("Adhan", "الأذان"); PrayerMode.BEEP -> L.t("Short tone", "نغمة قصيرة"); else -> L.t("None", "بدون") }
    private fun mins(n: Int) = PrayerUi.ar(L.t("$n min", "$n دقيقة"))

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
        fun back() { PrayerScheduler.schedule(this); render(); prayerSheet(p) }
        fun pick(title: String, labels: List<String>, current: Int, onPick: (Int) -> Unit) {
            // the choices open inside the same sheet, so it does not close and re-open
            com.pdfreader.app.quran.showQuranChoices(this, th, title, p.label, labels, current, { i -> onPick(i); back() }, { prayerSheet(p) })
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
                (if (store.silent(p) == 0) none else mins(store.silent(p))) + if (store.silent(p) > 0 && !PrayerScheduler.hasPolicyAccess(this)) L.t(" · needs Do Not Disturb access", " · يحتاج إذن عدم الإزعاج") else "") {
                pick(L.t("Silence the phone for", "كتم الهاتف لمدة"), sil.map { if (it == 0) none else mins(it) }, sil.indexOf(store.silent(p)).coerceAtLeast(0)) { i ->
                    store.setSilent(p, sil[i])
                    if (sil[i] > 0 && !PrayerScheduler.hasPolicyAccess(this)) {
                        Toast.makeText(this, L.t("Allow Do Not Disturb access for Booky, then come back", "اسمح لـ Booky بالوصول إلى «عدم الإزعاج» ثم ارجع"), Toast.LENGTH_LONG).show()
                        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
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
        com.pdfreader.app.quran.showQuranSheet(this, th, p.label, prayerSummary(p), items, grid = false)
    }

    private fun yes(b: Boolean) = if (b) L.t("Granted ✓", "ممنوح ✓") else L.t("Not granted", "غير ممنوح")

    private fun group(vararg views: View): LinearLayout {
        val c = PrayerUi.card(this, th, 8, 20f)
        views.forEachIndexed { i, v ->
            c.addView(v)
            if (i < views.size - 1) c.addView(PrayerUi.divider(this, th), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        }
        return c
    }

    private fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        fun row(t: String, v: String?, f: () -> Unit) = PrayerUi.row(this, th, t, v, f)
        val m = PrayerMethods.byId(store.methodId)

        // ── Place
        content.addView(PrayerUi.section(this, th, L.t("Location", "الموقع")))
        content.addView(group(
            row(L.t("Place", "المكان"), store.placeLabel) { chooseLocation() },
            row(L.t("Detect location when the app opens", "تحديد الموقع تلقائيًا عند فتح التطبيق"), if (store.autoLocate) L.t("On", "مفعّل") else L.t("Off", "متوقف")) {
                store.autoLocate = !store.autoLocate
                if (store.autoLocate) detect() else render()
            }
        ))

        // ── Calculation
        content.addView(PrayerUi.section(this, th, L.t("Calculation", "حساب الأوقات")))
        content.addView(group(
            row(L.t("Method", "طريقة الحساب"), m.name) { chooseMethod() },
            row(L.t("Official reference point (UAE)", "النقطة المرجعية الرسمية (الإمارات)"), refSummary(m)) {
                if (m.id != "uae") Toast.makeText(this, L.t("This applies to the UAE method only", "هذا الخيار للطريقة الإماراتية فقط"), Toast.LENGTH_SHORT).show()
                else { store.officialRef = !store.officialRef; changed() }
            },
            row(L.t("Asr", "العصر"), if (store.hanafi) L.t("Two shadows (Hanafi)", "ظل المثلين (حنفي)") else L.t("One shadow (majority)", "ظل المثل (الجمهور)")) { store.hanafi = !store.hanafi; changed() },
            row(L.t("Hijri date correction", "تصحيح التاريخ الهجري"), if (store.hijriShift == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("%+d days", "%+d يوم").format(store.hijriShift))) { chooseHijriShift() },
            row(L.t("Match an official timetable", "مطابقة جدول رسمي"), L.t("Enter today's times from your timetable", "أدخل أوقات اليوم من جدولك")) { calibrate() },
            row(L.t("Adjust minutes per prayer", "تعديل دقائق كل وقت"), adjustSummary()) { chooseAdjust() },
            row(L.t("Iqama minutes", "دقائق الإقامة"), iqamaSummary()) { chooseIqama() },
            row(L.t("Iqama countdown after the adhan", "عدّاد الإقامة بعد الأذان"), if (store.iqamaCountdown) L.t("On: notification, Home, prayer page and widgets", "مفعّل: في الإشعار والرئيسية وصفحة الصلاة وأدوات الشاشة") else L.t("Off", "متوقف")) {
                store.iqamaCountdown = !store.iqamaCountdown
                store.iqamaHidden = 0L
                changed()
            },
            row(L.t("Look of the iqama countdown", "شكل عدّاد الإقامة"), if (store.iqamaStyle == PrayerStore.IQAMA_LIVE) L.t("System live update (status bar too)", "تحديث مباشر من النظام (وفي شريط الحالة)") else L.t("Big card with a progress bar", "بطاقة كبيرة مع شريط تقدّم")) {
                store.iqamaStyle = if (store.iqamaStyle == PrayerStore.IQAMA_LIVE) PrayerStore.IQAMA_CARD else PrayerStore.IQAMA_LIVE
                store.iqamaHidden = 0L
                changed()
            },
            row(L.t("When the iqama comes", "عند وقت الإقامة"), if (store.iqamaAlert) L.t("Soft vibration and “Iqama now”", "اهتزاز خفيف وإشعار «الإقامة الآن»") else L.t("Nothing", "بدون")) {
                store.iqamaAlert = !store.iqamaAlert
                changed()
            },
            row(L.t("Always-on next-prayer countdown", "عدّاد الصلاة القادمة الدائم"), if (store.lockCountdown) L.t("On", "مفعّل") else L.t("Off", "متوقف")) {
                store.lockCountdown = !store.lockCountdown
                if (!store.lockCountdown) androidx.core.app.NotificationManagerCompat.from(this).cancel(PrayerCountdown.ID)
                else if (!androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled())
                    Toast.makeText(this, L.t("Allow notifications for Booky first", "اسمح بإشعارات Booky أولًا"), Toast.LENGTH_LONG).show()
                changed()
            }
        ))

        // ── Duha
        content.addView(PrayerUi.section(this, th, L.t("Duha", "الضحى")))
        content.addView(group(
            row(L.t("Starts after sunrise", "يبدأ بعد الشروق"), mins(store.duhaStart)) { chooseDuha(L.t("Starts after sunrise", "يبدأ بعد الشروق"), intArrayOf(10, 15, 20, 25, 30)) { store.duhaStart = it } },
            row(L.t("Ends before Dhuhr", "ينتهي قبل الظهر"), mins(store.duhaEnd)) { chooseDuha(L.t("Ends before Dhuhr", "ينتهي قبل الظهر"), intArrayOf(5, 10, 15, 20, 30)) { store.duhaEnd = it } },
            row(L.t("Notify when it starts", "تنبيه عند دخول وقته"), if (store.duhaNotify) L.t("On", "مفعّل") else L.t("Off", "متوقف")) { store.duhaNotify = !store.duhaNotify; changed() },
            row(L.t("Notify before it ends", "تنبيه قبل خروج وقته"), if (store.duhaBefore == 0) L.t("Off", "متوقف") else mins(store.duhaBefore)) { chooseDuha(L.t("Notify before it ends", "تنبيه قبل خروج وقته"), intArrayOf(0, 15, 30, 45)) { store.duhaBefore = it } }
        ))

        // ── Friday
        content.addView(PrayerUi.section(this, th, L.t("Friday", "الجمعة")))
        content.addView(group(
            row(L.t("Friday mode", "وضع الجمعة"), if (store.fridayMode) L.t("On: Jumu'ah instead of Dhuhr on Fridays", "مفعّل: الجمعة بدل الظهر يوم الجمعة") else L.t("Off", "متوقف")) { store.fridayMode = !store.fridayMode; changed() },
            row(L.t("Khutbah time", "وقت الخطبة"), khutbahSummary()) { chooseKhutbah() },
            row(L.t("Surat Al-Kahf reminder", "تذكير سورة الكهف"), if (store.kahfMinute < 0) L.t("Off", "متوقف") else L.t("Fridays at ", "كل جمعة الساعة ") + PrayerUi.ar(PrayerCalc.clock(store.kahfMinute))) { chooseKahf() }
        ))
        content.addView(PrayerUi.text(this, L.t("On Fridays the iqama countdown (when it is on) runs to the khutbah, and a phone set to go silent after Dhuhr stays silent until 30 minutes after the khutbah begins.", "يوم الجمعة يعدّ عدّاد الإقامة (إن كان مفعّلًا) إلى الخطبة، وإذا كان كتم الهاتف بعد الظهر مفعّلًا فيبقى صامتًا حتى ٣٠ دقيقة بعد بدء الخطبة."), 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), 0) })

        // ── Ramadan
        content.addView(PrayerUi.section(this, th, L.t("Ramadan", "رمضان")))
        content.addView(group(
            row(L.t("Ramadan mode", "وضع رمضان"), when (store.ramadanMode) { Ramadan.ON -> L.t("On", "مفعّل"); Ramadan.OFF -> L.t("Off", "متوقف"); else -> L.t("Automatic (from the Hijri date)", "تلقائي (من التاريخ الهجري)") }) { chooseRamadan() },
            row(L.t("Imsak before Fajr", "الإمساك قبل الفجر"), if (store.imsakMinutes == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("${store.imsakMinutes} minutes", "${store.imsakMinutes} دقائق"))) { chooseImsak() },
            row(L.t("Suhoor reminder", "تذكير السحور"), if (store.suhoorMinutes == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("${store.suhoorMinutes} min before imsak", "قبل الإمساك بـ ${store.suhoorMinutes} دقيقة"))) { chooseSuhoor() }
        ))
        content.addView(PrayerUi.text(this, L.t("In Ramadan the prayer screen shows an iftar and imsak countdown, and Maghrib is called “Iftar” in alerts.", "في رمضان يظهر عدّاد الإفطار والإمساك في شاشة الصلاة، وتُسمّى صلاة المغرب «الإفطار» في التنبيهات."), 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), 0) })

        // ── Each prayer: alert, reminder and silence in one place
        content.addView(PrayerUi.section(this, th, L.t("Each prayer", "كل صلاة")))
        content.addView(group(*Prayer.values().map { p -> row(p.label, prayerSummary(p)) { prayerSheet(p) } }.toTypedArray()))
        content.addView(PrayerUi.text(this, L.t("Tap a prayer to set its alert, the reminder before it, and when the phone goes silent (Do Not Disturb) after it.", "اضغط على الصلاة لضبط تنبيهها والتذكير قبلها ووقت كتم الهاتف («عدم الإزعاج») بعدها."), 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), 0) })

        // ── Azkar
        content.addView(PrayerUi.section(this, th, L.t("Azkar", "الأذكار")))
        content.addView(group(
            row(L.t("Azkar reminders", "تذكيرات الأذكار"), com.pdfreader.app.azkar.AzkarAlertStore.ALERTS.joinToString(" · ") { it.title.substringBefore(" (") + (if (com.pdfreader.app.azkar.AzkarAlertStore(this).on(it)) " ✓" else "") }) {
                com.pdfreader.app.azkar.AzkarReminders.show(this, th)
            },
            row(L.t("Open the azkar", "فتح الأذكار"), null) { com.pdfreader.app.azkar.AzkarActivity.open(this) }
        ))

        // ── Tones
        content.addView(PrayerUi.section(this, th, L.t("Tones", "النغمات")))
        content.addView(group(
            row(L.t("Short alert tone", "نغمة التنبيه القصير"), PrayerTones.label(this, store.alertTone)) { chooseTone(false) },
            row(L.t("Reminder tone (before prayer, suhoor, imsak)", "نغمة التذكيرات (قبل الصلاة، السحور، الإمساك)"), PrayerTones.label(this, store.preTone)) { chooseTone(true) }
        ))

        // ── Silent phone
        content.addView(PrayerUi.section(this, th, L.t("Sound on a silent phone", "الصوت والهاتف صامت")))
        val muted = PrayerScheduler.alarmMuted(this)
        content.addView(group(
            row(L.t("Alerts when the phone is silent", "التنبيهات عندما يكون الهاتف صامتًا"), loudName(store.loudLevel)) { chooseLoud() },
            row(L.t("Adhan volume", "مستوى صوت الأذان"), if (store.adhanVolume == 0) L.t("Phone's alarm volume", "صوت المنبّه في الهاتف") else PrayerUi.ar("${store.adhanVolume}%")) { chooseAdhanVolume() },
            row(L.t("Alarm volume", "صوت المنبّه"), if (muted) L.t("Zero: nothing will be heard · tap to raise", "صفر: لن يُسمع شيء · اضغط لرفعه") else L.t("Tap to change", "اضغط للتعديل")) { PrayerScheduler.showAlarmVolume(this) },
            row(L.t("Test the short tone now", "تجربة النغمة القصيرة الآن"), L.t("Put the phone on silent first", "اجعل الهاتف صامتًا أولًا")) { PrayerScheduler.testAlert(this) }
        ))
        content.addView(PrayerUi.text(this, L.t("Tones and reminders then play on the alarm volume, like an alarm clock, so they are heard on silent and vibrate. The adhan always does. Raise the alarm volume once; the phone's ringer volume is not used.", "تُشغَّل النغمات والتذكيرات حينها على صوت المنبّه كالمنبّه تمامًا، فتُسمع والهاتف صامت أو على الاهتزاز. أما الأذان فهكذا دائمًا. ارفع صوت المنبّه مرة واحدة؛ ولا يُستخدم صوت الرنين."), 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), 0) })

        // ── Sounds
        content.addView(PrayerUi.section(this, th, L.t("Adhan sound", "صوت الأذان")))
        content.addView(group(
            row(L.t("Adhan for prayers", "أذان الصلوات"), PrayerAdhans.label(store.adhanFile) ?: PrayerAdhans.all[0].name) { chooseSound(false) },
            row(L.t("Fajr adhan", "أذان الفجر"), PrayerAdhans.label(store.fajrAdhanFile) ?: L.t("Same as the other prayers", "مثل بقية الصلوات")) { chooseSound(true) },
            row(L.t("Test the adhan now", "تجربة الأذان الآن"), null) { PrayerScheduler.startAdhan(this, Prayer.DHUHR) }
        ))
        content.addView(PrayerUi.text(this, L.t("Choose one of the adhans in the app, or pick a file from your phone (mp3 or other). Both work offline.", "اختر أحد الأذانات المرفقة بالتطبيق، أو ملفًا من هاتفك (mp3 أو غيره). كلاهما يعمل بلا إنترنت."), 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), 0) })

        // ── What the alarms need from the phone
        content.addView(PrayerUi.section(this, th, L.t("So alerts arrive on time", "ليعمل التنبيه في وقته")))
        val notifyOk = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val battery = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)
        val policy = PrayerScheduler.hasPolicyAccess(this)
        content.addView(group(
            row(L.t("Notifications", "الإشعارات"), yes(notifyOk)) { askNotifications() },
            row(L.t("Exact alarm", "المنبّه الدقيق"), yes(PrayerScheduler.canExact(this))) { openExactAlarm() },
            row(L.t("No battery restriction", "عدم تقييد البطارية"), if (battery) L.t("Allowed ✓", "مسموح ✓") else L.t("Restricted", "مقيّد")) {
                runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            },
            row(L.t("Do Not Disturb access (for silencing)", "الوصول إلى «عدم الإزعاج» (للكتم)"), yes(policy)) {
                runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            }
        ))
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ── place
    private fun chooseLocation() {
        val names = arrayOf(L.t("Detect my location (GPS)", "تحديد موقعي (GPS)"), L.t("Choose a city", "اختيار مدينة"), L.t("Enter coordinates", "إدخال الإحداثيات"))
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Place", "المكان")).setItems(names) { _, i ->
            when (i) {
                0 -> detect()
                1 -> PrayerUi.citySheet(this, th) { c -> store.autoLocate = false; store.place(c); store.methodId = c.method; changed() }
                else -> manualCoords()
            }
        }.show()
    }

    private fun detect() {
        if (!PrayerLocation.has(this)) { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION); return }
        Toast.makeText(this, L.t("Finding your location…", "جارٍ تحديد الموقع…"), Toast.LENGTH_SHORT).show()
        PrayerLocation.locate(this) { loc ->
            if (loc == null) { Toast.makeText(this, L.t("Could not find your location. Turn on GPS or choose a city", "تعذّر تحديد الموقع، فعّل GPS أو اختر مدينة"), Toast.LENGTH_LONG).show(); return@locate }
            PrayerLocation.apply(this, loc); changed()
        }
    }

    private fun manualCoords() {
        val lat = EditText(this).apply { hint = L.t("Latitude (e.g. 24.4539)", "خط العرض (مثال 24.4539)"); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(store.lat.toString()) }
        val lng = EditText(this).apply { hint = L.t("Longitude (e.g. 54.3773)", "خط الطول (مثال 54.3773)"); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(store.lng.toString()) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0); addView(lat); addView(lng) }
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Coordinates", "الإحداثيات")).setView(box).setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
            val a = lat.text.toString().toDoubleOrNull(); val b = lng.text.toString().toDoubleOrNull()
            if (a == null || b == null || a !in -90.0..90.0 || b !in -180.0..180.0) { Toast.makeText(this, L.t("Invalid coordinates", "إحداثيات غير صحيحة"), Toast.LENGTH_LONG).show(); return@setPositiveButton }
            val c = PrayerCities.nearest(a, b)
            store.autoLocate = false; store.lat = a; store.lng = b; store.tzId = c.tz; store.placeName = "إحداثيات (${PrayerUi.ar("%.2f".format(a))}، ${PrayerUi.ar("%.2f".format(b))})"
            changed()
        }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── calculation
    private fun chooseMethod() {
        val names = PrayerMethods.all.map { it.name }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Method", "طريقة الحساب"))
            .setSingleChoiceItems(names, PrayerMethods.all.indexOfFirst { it.id == store.methodId }.coerceAtLeast(0)) { d, i -> d.dismiss(); store.methodId = PrayerMethods.all[i].id; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseHijriShift() {
        val vals = intArrayOf(-2, -1, 0, 1, 2)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Hijri date correction", "تصحيح التاريخ الهجري"))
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
        android.app.TimePickerDialog(this, { _, h, m -> onPick(h * 60 + m); changed() }, start / 60, start % 60, android.text.format.DateFormat.is24HourFormat(this)).show()

    private fun chooseKhutbah() {
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Khutbah time", "وقت الخطبة")).setItems(arrayOf(L.t("Automatic", "تلقائي"), L.t("Choose a time", "اختيار وقت"))) { _, i ->
            if (i == 0) { store.jumuahMinute = -1; changed() } else pickMinute(store.khutbah() ?: PrayerStore.UAE_KHUTBAH) { store.jumuahMinute = it }
        }.show()
    }

    private fun chooseDuha(title: String, values: IntArray, onPick: (Int) -> Unit) {
        val labels = values.map { if (it == 0) L.t("Off", "متوقف") else mins(it) }.toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(title).setItems(labels) { _, i -> onPick(values[i]); changed() }.show()
    }

    private fun chooseKahf() {
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Surat Al-Kahf reminder", "تذكير سورة الكهف")).setItems(arrayOf(L.t("Choose a time", "اختيار وقت"), L.t("Off", "متوقف"))) { _, i ->
            if (i == 1) { store.kahfMinute = -1; changed() } else pickMinute(store.kahfMinute.takeIf { it >= 0 } ?: (9 * 60)) { store.kahfMinute = it }
        }.show()
    }

    private fun chooseIqama() {
        val list = Prayer.values().filter { it != Prayer.SUNRISE }
        val names = list.map { "${it.label}  ${PrayerUi.ar(store.iqama(it).toString())}" + L.t(" min", " د") }.toMutableList()
        names += L.t("Back to the defaults", "العودة إلى الافتراضي")
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Minutes from the call to the iqama", "الدقائق بين الأذان والإقامة")).setItems(names.toTypedArray()) { _, i ->
            if (i == list.size) { store.resetIqama(); changed(); return@setItems }
            val p = list[i]
            val input = EditText(this).apply { hint = L.t("Minutes (0 - 90)", "عدد الدقائق (٠ - ٩٠)"); inputType = InputType.TYPE_CLASS_NUMBER; setText(store.iqama(p).toString()) }
            val box = LinearLayout(this).apply { setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(p.label).setView(box).setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
                store.setIqama(p, input.text.toString().trim().toIntOrNull() ?: store.iqama(p)); changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
        }.setNegativeButton(L.t("Close", "إغلاق"), null).show()
    }

    /** One tap: back to the printed official minutes (no extra minutes) when the official table covers this place. */
    private fun matchOfficial() {
        val s = store.setup()
        if (!PrayerCalc.isOfficial(LocalDate.now(s.zone), s)) {
            Toast.makeText(this, L.t("The official table covers the Abu Dhabi area with the UAE method (Asr: majority)", "الجدول الرسمي يخص منطقة أبوظبي بالطريقة الإماراتية (العصر: الجمهور)"), Toast.LENGTH_LONG).show()
            return
        }
        store.setAllAdjust(IntArray(6)); changed()
        val end = UaeOfficialTable.range().second
        Toast.makeText(this, L.t("Matched: the official table is used until ${end}", "تمت المطابقة: الجدول الرسمي مستخدم حتى ${PrayerUi.ar(end.toString())}"), Toast.LENGTH_LONG).show()
    }

    private fun chooseAdjust() {
        val a = store.adjust()
        val names = Prayer.values().map { "${it.label}  ${PrayerUi.ar("%+d".format(a[it.ordinal]))}" + L.t(" min", " د") }.toMutableList()
        names += L.t("Reset all to zero", "إعادة الكل إلى صفر")
        names += L.t("Match the official table", "مطابقة الجدول الرسمي")
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Add or subtract minutes", "إضافة أو إنقاص دقائق")).setItems(names.toTypedArray()) { _, i ->
            if (i == 6) { store.setAllAdjust(IntArray(6)); changed(); return@setItems }
            if (i == 7) { matchOfficial(); return@setItems }
            val p = Prayer.values()[i]
            val input = EditText(this).apply { hint = L.t("Minutes (e.g. 2 or -3)", "عدد الدقائق (مثل 2 أو -3)"); inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(a[i].toString()) }
            val box = LinearLayout(this).apply { setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(p.label).setView(box).setPositiveButton(L.t("Save", "حفظ")) { _, _ ->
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
            EditText(this).apply { hint = "${p.label} (HH:MM)"; inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME; setText(cur.clock(p)); textDirection = View.TEXT_DIRECTION_LTR }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0)
            addView(PrayerUi.text(context, L.t("Enter today's times (${today}) as in your official timetable:", "أدخل أوقات اليوم (${PrayerUi.ar(today.toString())}) كما في جدولك الرسمي:"), 13f, th.inkSoft))
            fields.forEachIndexed { i, f -> addView(PrayerUi.text(context, Prayer.values()[i].label, 12f, th.inkSoft)); addView(f) }
        }
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Match a timetable", "مطابقة جدول")).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(L.t("Match", "مطابقة")) { _, _ ->
                val target = IntArray(6)
                for ((i, f) in fields.withIndex()) {
                    val parts = latin(f.text.toString()).split(":")
                    val h = parts.getOrNull(0)?.toIntOrNull(); val mi = parts.getOrNull(1)?.toIntOrNull()
                    if (h == null || mi == null || h !in 0..23 || mi !in 0..59) { Toast.makeText(this, L.t("Invalid time: ${Prayer.values()[i].label}", "وقت غير صحيح: ${Prayer.values()[i].label}"), Toast.LENGTH_LONG).show(); return@setPositiveButton }
                    target[i] = h * 60 + mi
                }
                val method = PrayerMethods.byId(store.methodId)
                val total = PrayerCalc.calibrate(today, s, target)
                store.setAllAdjust(IntArray(6) { total[it] - method.offsets[it] })
                Toast.makeText(this, L.t("Matched to your timetable", "تمت المطابقة مع جدولك"), Toast.LENGTH_LONG).show()
                changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── Ramadan
    private fun chooseRamadan() {
        val vals = intArrayOf(Ramadan.AUTO, Ramadan.ON, Ramadan.OFF)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Ramadan mode", "وضع رمضان"))
            .setSingleChoiceItems(arrayOf(L.t("Automatic (from the Hijri date)", "تلقائي (من التاريخ الهجري)"), L.t("Always on", "مفعّل دائمًا"), L.t("Off", "متوقف")), vals.indexOf(store.ramadanMode).coerceAtLeast(0)) { d, i -> d.dismiss(); store.ramadanMode = vals[i]; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseImsak() {
        val vals = intArrayOf(0, 5, 10, 15)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Imsak before Fajr", "الإمساك قبل الفجر"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("$it minutes", "$it دقائق")) }.toTypedArray(), vals.indexOf(store.imsakMinutes).coerceAtLeast(0)) { d, i -> d.dismiss(); store.imsakMinutes = vals[i]; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseSuhoor() {
        val vals = intArrayOf(0, 15, 30, 45, 60)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Suhoor reminder", "تذكير السحور"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("$it min before imsak", "قبل الإمساك بـ $it دقيقة")) }.toTypedArray(), vals.indexOf(store.suhoorMinutes).coerceAtLeast(0)) { d, i -> d.dismiss(); store.suhoorMinutes = vals[i]; changed() }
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
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Alerts when the phone is silent", "التنبيهات عندما يكون الهاتف صامتًا"))
            .setSingleChoiceItems(vals.map { loudName(it) }.toTypedArray(), vals.indexOf(store.loudLevel).coerceAtLeast(0)) { d, i ->
                d.dismiss(); store.loudLevel = vals[i]
                PrayerScheduler.ensureChannels(this); changed()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseAdhanVolume() {
        val vals = intArrayOf(0, 40, 60, 80, 100)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Adhan volume", "مستوى صوت الأذان"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("Phone's alarm volume (raised if it is zero)", "صوت المنبّه في الهاتف (يُرفع إن كان صفرًا)") else PrayerUi.ar("$it%") }.toTypedArray(), vals.indexOf(store.adhanVolume).coerceAtLeast(0)) { d, i ->
                d.dismiss(); store.adhanVolume = vals[i]; render()
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── tones
    private fun setTone(pre: Boolean, key: String) {
        if (pre) store.preTone = key else store.alertTone = key
        PrayerScheduler.ensureChannels(this)
        changed()
    }

    /** Tap a tone to hear it, then choose. The last entry opens the phone's own notification sounds. */
    private fun chooseTone(pre: Boolean) {
        val cur = if (pre) store.preTone else store.alertTone
        val keys = PrayerTones.all.map { it.key }
        var picked = keys.indexOf(cur)
        val names = (PrayerTones.all.map { it.name } + L.t("Phone ringtone…", "نغمة من الهاتف…")).toTypedArray()
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(if (pre) L.t("Reminder tone", "نغمة التذكيرات") else L.t("Short alert tone", "نغمة التنبيه القصير"))
            .setSingleChoiceItems(names, picked) { _, i ->
                picked = i
                if (i < keys.size) PrayerTones.preview(this, keys[i]) else PrayerTones.stopPreview()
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

    // ── alerts
    private fun chooseMode(p: Prayer) {
        val modes = intArrayOf(PrayerMode.ADHAN, PrayerMode.BEEP, PrayerMode.OFF)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Alert: ${p.label}", "تنبيه ${p.label}"))
            .setSingleChoiceItems(arrayOf(L.t("Adhan", "الأذان"), L.t("Short tone (${PrayerTones.label(this, store.alertTone)})", "نغمة قصيرة (${PrayerTones.label(this, store.alertTone)})"), L.t("No alert", "بدون تنبيه")), modes.indexOf(store.mode(p)).coerceAtLeast(0)) { d, i ->
                d.dismiss(); store.setMode(p, modes[i]); changed()
                // hear the choice at once
                when (modes[i]) { PrayerMode.ADHAN -> PrayerAdhans.previewChosen(this, p, store); PrayerMode.BEEP -> PrayerTones.preview(this, store.alertTone) }
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun choosePre() {
        val vals = intArrayOf(0, 5, 10, 15, 20, 30)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Reminder before prayer", "تذكير قبل الصلاة"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("$it min before", "قبل $it دقيقة")) }.toTypedArray(), vals.indexOf(store.preMinutes).coerceAtLeast(0)) { d, i -> d.dismiss(); store.preMinutes = vals[i]; changed() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun chooseSilent() {
        val vals = intArrayOf(0, 10, 15, 20, 30, 45, 60)
        com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Silence the phone after adhan", "كتم الهاتف بعد الأذان"))
            .setSingleChoiceItems(vals.map { if (it == 0) L.t("None", "بدون") else PrayerUi.ar(L.t("$it min", "$it دقيقة")) }.toTypedArray(), vals.indexOf(store.silentMinutes).coerceAtLeast(0)) { d, i ->
                d.dismiss(); store.silentMinutes = vals[i]; changed()
                if (vals[i] > 0 && !PrayerScheduler.hasPolicyAccess(this)) {
                    com.pdfreader.app.ui.base.SheetDialog.Builder(this).setMessage(L.t("Silencing needs Do Not Disturb access for the app. Open the setting now?", "الكتم يحتاج السماح للتطبيق بالوصول إلى «عدم الإزعاج». افتح الإعداد الآن؟"))
                        .setPositiveButton(L.t("Open", "فتح")) { _, _ -> runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } }
                        .setNegativeButton(L.t("Later", "لاحقًا"), null).show()
                }
            }.setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    // ── sounds
    private fun chooseSound(fajr: Boolean) {
        val cur = if (fajr) store.fajrAdhanFile else store.adhanFile
        val adhans = PrayerAdhans.all
        var picked = adhans.indexOfFirst { it.key == PrayerAdhans.key(cur) }.let { if (it >= 0) it else if (cur != null) adhans.size else if (fajr) -1 else 0 }
        val names = (adhans.map { it.name } + L.t("Choose a sound file from the phone", "اختيار ملف صوتي من الهاتف")).toTypedArray()
        val b = com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(if (fajr) L.t("Fajr adhan", "أذان الفجر") else L.t("Adhan for prayers", "أذان الصلوات"))
            .setSingleChoiceItems(names, picked) { _, i ->
                picked = i
                if (i < adhans.size) PrayerAdhans.preview(this, adhans[i]) else PrayerAdhans.stopPreview()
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
        Toast.makeText(this, L.t("Copying the file…", "جارٍ نسخ الملف…"), Toast.LENGTH_SHORT).show()
        thread {
            val ok = runCatching {
                val dir = File(filesDir, "prayer").apply { mkdirs() }
                val out = File(dir, if (fajr) "adhan_fajr" else "adhan")
                contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                // reject a file the player cannot open
                val mp = android.media.MediaPlayer()
                try { mp.setDataSource(out.absolutePath); mp.prepare() } finally { mp.release() }
                out.absolutePath
            }
            runOnUiThread {
                val path = ok.getOrNull()
                if (path == null) Toast.makeText(this, L.t("Could not open this sound file", "تعذّر فتح هذا الملف الصوتي"), Toast.LENGTH_LONG).show()
                else { if (fajr) store.fajrAdhanFile = path else store.adhanFile = path; Toast.makeText(this, L.t("Adhan selected", "تم اختيار الأذان"), Toast.LENGTH_SHORT).show(); render() }
            }
        }
    }

    // ── permissions
    private fun askNotifications() {
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) { Toast.makeText(this, L.t("Notifications are on", "الإشعارات مفعّلة"), Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
        }
    }

    private fun openExactAlarm() {
        if (PrayerScheduler.canExact(this)) { Toast.makeText(this, L.t("Exact alarm is granted", "المنبّه الدقيق ممنوح"), Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT >= 31) runCatching { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }
    }
}
