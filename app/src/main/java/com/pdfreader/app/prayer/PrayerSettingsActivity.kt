package com.pdfreader.app.prayer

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
        root.addView(PrayerUi.topBar(this, th, "إعدادات الصلاة", { finish() }))
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(context, 14), 0, PrayerUi.dp(context, 14), PrayerUi.dp(context, 28)) }
        scroll = ScrollView(this).apply { addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); render() }

    private fun changed() { PrayerScheduler.schedule(this); render() }

    private fun modeName(m: Int) = when (m) { PrayerMode.ADHAN -> "الأذان"; PrayerMode.BEEP -> "نغمة قصيرة"; else -> "بدون" }
    private fun yes(b: Boolean) = if (b) "ممنوح ✓" else "غير ممنوح"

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
        content.addView(PrayerUi.section(this, th, "الموقع"))
        content.addView(group(
            row("المكان", store.placeName) { chooseLocation() },
            row("تحديد الموقع تلقائيًا عند فتح التطبيق", if (store.autoLocate) "مفعّل" else "متوقف") {
                store.autoLocate = !store.autoLocate
                if (store.autoLocate) detect() else render()
            }
        ))

        // ── Calculation
        content.addView(PrayerUi.section(this, th, "حساب الأوقات"))
        content.addView(group(
            row("طريقة الحساب", m.name) { chooseMethod() },
            row("العصر", if (store.hanafi) "ظل المثلين (حنفي)" else "ظل المثل (الجمهور)") { store.hanafi = !store.hanafi; changed() },
            row("تصحيح التاريخ الهجري", if (store.hijriShift == 0) "بدون" else PrayerUi.ar("%+d يوم".format(store.hijriShift))) { chooseHijriShift() },
            row("مطابقة جدول رسمي", "أدخل أوقات اليوم من جدولك") { calibrate() },
            row("تعديل دقائق كل وقت", adjustSummary()) { chooseAdjust() }
        ))

        // ── Ramadan
        content.addView(PrayerUi.section(this, th, "رمضان"))
        content.addView(group(
            row("وضع رمضان", when (store.ramadanMode) { Ramadan.ON -> "مفعّل"; Ramadan.OFF -> "متوقف"; else -> "تلقائي (من التاريخ الهجري)" }) { chooseRamadan() },
            row("الإمساك قبل الفجر", if (store.imsakMinutes == 0) "بدون" else PrayerUi.ar("${store.imsakMinutes} دقائق")) { chooseImsak() },
            row("تذكير السحور", if (store.suhoorMinutes == 0) "بدون" else PrayerUi.ar("قبل الإمساك بـ ${store.suhoorMinutes} دقيقة")) { chooseSuhoor() }
        ))
        content.addView(PrayerUi.text(this, "في رمضان يظهر عدّاد الإفطار والإمساك في شاشة الصلاة، وتُسمّى صلاة المغرب «الإفطار» في التنبيهات.", 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), 0) })

        // ── Alerts
        content.addView(PrayerUi.section(this, th, "التنبيهات"))
        val modeRows = Prayer.values().map { p -> row(p.ar, modeName(store.mode(p))) { chooseMode(p) } }
        content.addView(group(*modeRows.toTypedArray()))
        content.addView(PrayerUi.section(this, th, "قبل الصلاة وبعدها"))
        content.addView(group(
            row("تذكير قبل الصلاة", if (store.preMinutes == 0) "بدون" else PrayerUi.ar("${store.preMinutes} دقيقة")) { choosePre() },
            row("كتم الهاتف بعد الأذان", if (store.silentMinutes == 0) "بدون" else PrayerUi.ar("${store.silentMinutes} دقيقة")) { chooseSilent() }
        ))

        // ── Azkar
        content.addView(PrayerUi.section(this, th, "الأذكار"))
        content.addView(group(
            row("تذكير أذكار الصباح", if (store.azkarMorning) "مفعّل (بعد الفجر بـ ٤٠ دقيقة)" else "متوقف") { store.azkarMorning = !store.azkarMorning; changed() },
            row("تذكير أذكار المساء", if (store.azkarEvening) "مفعّل (بعد العصر بـ ٣٠ دقيقة)" else "متوقف") { store.azkarEvening = !store.azkarEvening; changed() },
            row("فتح الأذكار", null) { com.pdfreader.app.azkar.AzkarActivity.open(this) }
        ))

        // ── Tones
        content.addView(PrayerUi.section(this, th, "النغمات"))
        content.addView(group(
            row("نغمة التنبيه القصير", PrayerTones.label(this, store.alertTone)) { chooseTone(false) },
            row("نغمة التذكيرات (قبل الصلاة، السحور، الإمساك)", PrayerTones.label(this, store.preTone)) { chooseTone(true) }
        ))

        // ── Sounds
        content.addView(PrayerUi.section(this, th, "صوت الأذان"))
        content.addView(group(
            row("أذان الصلوات", if (store.adhanFile != null) "ملف مخصص" else "النغمة المختارة") { chooseSound(false) },
            row("أذان الفجر", if (store.fajrAdhanFile != null) "ملف مخصص" else "مثل بقية الصلوات") { chooseSound(true) },
            row("تجربة الأذان الآن", null) { PrayerScheduler.startAdhan(this, Prayer.DHUHR) }
        ))
        content.addView(PrayerUi.text(this, "اختر ملف الأذان من هاتفك (mp3 أو غيره)، فهو يُنسخ داخل التطبيق ويعمل بلا إنترنت.", 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), PrayerUi.dp(context, 6), 0) })

        // ── What the alarms need from the phone
        content.addView(PrayerUi.section(this, th, "ليعمل التنبيه في وقته"))
        val notifyOk = NotificationManagerCompat.from(this).areNotificationsEnabled()
        val battery = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName)
        val policy = PrayerScheduler.hasPolicyAccess(this)
        content.addView(group(
            row("الإشعارات", yes(notifyOk)) { askNotifications() },
            row("المنبّه الدقيق", yes(PrayerScheduler.canExact(this))) { openExactAlarm() },
            row("عدم تقييد البطارية", if (battery) "مسموح ✓" else "مقيّد") {
                runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            },
            row("الوصول إلى «عدم الإزعاج» (للكتم)", yes(policy)) {
                runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            }
        ))
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ── place
    private fun chooseLocation() {
        val names = arrayOf("تحديد موقعي (GPS)", "اختيار مدينة", "إدخال الإحداثيات")
        AlertDialog.Builder(this).setTitle("المكان").setItems(names) { _, i ->
            when (i) {
                0 -> detect()
                1 -> PrayerUi.citySheet(this, th) { c -> store.autoLocate = false; store.place(c); store.methodId = c.method; changed() }
                else -> manualCoords()
            }
        }.show()
    }

    private fun detect() {
        if (!PrayerLocation.has(this)) { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION); return }
        Toast.makeText(this, "جارٍ تحديد الموقع…", Toast.LENGTH_SHORT).show()
        PrayerLocation.locate(this) { loc ->
            if (loc == null) { Toast.makeText(this, "تعذّر تحديد الموقع، فعّل GPS أو اختر مدينة", Toast.LENGTH_LONG).show(); return@locate }
            PrayerLocation.apply(this, loc); changed()
        }
    }

    private fun manualCoords() {
        val lat = EditText(this).apply { hint = "خط العرض (مثال 24.4539)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(store.lat.toString()) }
        val lng = EditText(this).apply { hint = "خط الطول (مثال 54.3773)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(store.lng.toString()) }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0); addView(lat); addView(lng) }
        AlertDialog.Builder(this).setTitle("الإحداثيات").setView(box).setPositiveButton("حفظ") { _, _ ->
            val a = lat.text.toString().toDoubleOrNull(); val b = lng.text.toString().toDoubleOrNull()
            if (a == null || b == null || a !in -90.0..90.0 || b !in -180.0..180.0) { Toast.makeText(this, "إحداثيات غير صحيحة", Toast.LENGTH_LONG).show(); return@setPositiveButton }
            val c = PrayerCities.nearest(a, b)
            store.autoLocate = false; store.lat = a; store.lng = b; store.tzId = c.tz; store.placeName = "إحداثيات (${PrayerUi.ar("%.2f".format(a))}، ${PrayerUi.ar("%.2f".format(b))})"
            changed()
        }.setNegativeButton("إلغاء", null).show()
    }

    // ── calculation
    private fun chooseMethod() {
        val names = PrayerMethods.all.map { it.name }.toTypedArray()
        AlertDialog.Builder(this).setTitle("طريقة الحساب")
            .setSingleChoiceItems(names, PrayerMethods.all.indexOfFirst { it.id == store.methodId }.coerceAtLeast(0)) { d, i -> d.dismiss(); store.methodId = PrayerMethods.all[i].id; changed() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun chooseHijriShift() {
        val vals = intArrayOf(-2, -1, 0, 1, 2)
        AlertDialog.Builder(this).setTitle("تصحيح التاريخ الهجري")
            .setSingleChoiceItems(vals.map { if (it == 0) "بدون" else PrayerUi.ar("%+d يوم".format(it)) }.toTypedArray(), vals.indexOf(store.hijriShift)) { d, i -> d.dismiss(); store.hijriShift = vals[i]; changed() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun adjustSummary(): String {
        val a = store.adjust()
        return if (a.all { it == 0 }) "بدون" else "معدّل"
    }

    private fun chooseAdjust() {
        val a = store.adjust()
        val names = Prayer.values().map { "${it.ar}  ${PrayerUi.ar("%+d".format(a[it.ordinal]))} د" }.toMutableList()
        names += "إعادة الكل إلى صفر"
        AlertDialog.Builder(this).setTitle("إضافة أو إنقاص دقائق").setItems(names.toTypedArray()) { _, i ->
            if (i == 6) { store.setAllAdjust(IntArray(6)); changed(); return@setItems }
            val p = Prayer.values()[i]
            val input = EditText(this).apply { hint = "عدد الدقائق (مثل 2 أو -3)"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED; setText(a[i].toString()) }
            val box = LinearLayout(this).apply { setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            AlertDialog.Builder(this).setTitle(p.ar).setView(box).setPositiveButton("حفظ") { _, _ ->
                store.setAdjust(i, input.text.toString().trim().toIntOrNull() ?: 0); changed()
            }.setNegativeButton("إلغاء", null).show()
        }.setNegativeButton("إغلاق", null).show()
    }

    private fun latin(s: String) = s.map { if (it in '٠'..'٩') '0' + (it - '٠') else it }.joinToString("").trim()

    /** Type today's six times as printed in an official table; the app learns the minutes that make its result identical. */
    private fun calibrate() {
        val s = store.setup()
        val today = LocalDate.now(s.zone)
        val cur = PrayerCalc.day(today, s)
        val fields = Prayer.values().map { p ->
            EditText(this).apply { hint = "${p.ar} (HH:MM)"; inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME; setText(cur.clock(p)); textDirection = View.TEXT_DIRECTION_LTR }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(PrayerUi.dp(context, 20), PrayerUi.dp(context, 8), PrayerUi.dp(context, 20), 0)
            addView(PrayerUi.text(context, "أدخل أوقات اليوم (${PrayerUi.ar(today.toString())}) كما في جدولك الرسمي:", 13f, th.inkSoft))
            fields.forEachIndexed { i, f -> addView(PrayerUi.text(context, Prayer.values()[i].ar, 12f, th.inkSoft)); addView(f) }
        }
        AlertDialog.Builder(this).setTitle("مطابقة جدول").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("مطابقة") { _, _ ->
                val target = IntArray(6)
                for ((i, f) in fields.withIndex()) {
                    val parts = latin(f.text.toString()).split(":")
                    val h = parts.getOrNull(0)?.toIntOrNull(); val mi = parts.getOrNull(1)?.toIntOrNull()
                    if (h == null || mi == null || h !in 0..23 || mi !in 0..59) { Toast.makeText(this, "وقت غير صحيح: ${Prayer.values()[i].ar}", Toast.LENGTH_LONG).show(); return@setPositiveButton }
                    target[i] = h * 60 + mi
                }
                val method = PrayerMethods.byId(store.methodId)
                val total = PrayerCalc.calibrate(today, s, target)
                store.setAllAdjust(IntArray(6) { total[it] - method.offsets[it] })
                Toast.makeText(this, "تمت المطابقة مع جدولك", Toast.LENGTH_LONG).show()
                changed()
            }.setNegativeButton("إلغاء", null).show()
    }

    // ── Ramadan
    private fun chooseRamadan() {
        val vals = intArrayOf(Ramadan.AUTO, Ramadan.ON, Ramadan.OFF)
        AlertDialog.Builder(this).setTitle("وضع رمضان")
            .setSingleChoiceItems(arrayOf("تلقائي (من التاريخ الهجري)", "مفعّل دائمًا", "متوقف"), vals.indexOf(store.ramadanMode).coerceAtLeast(0)) { d, i -> d.dismiss(); store.ramadanMode = vals[i]; changed() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun chooseImsak() {
        val vals = intArrayOf(0, 5, 10, 15)
        AlertDialog.Builder(this).setTitle("الإمساك قبل الفجر")
            .setSingleChoiceItems(vals.map { if (it == 0) "بدون" else PrayerUi.ar("$it دقائق") }.toTypedArray(), vals.indexOf(store.imsakMinutes).coerceAtLeast(0)) { d, i -> d.dismiss(); store.imsakMinutes = vals[i]; changed() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun chooseSuhoor() {
        val vals = intArrayOf(0, 15, 30, 45, 60)
        AlertDialog.Builder(this).setTitle("تذكير السحور")
            .setSingleChoiceItems(vals.map { if (it == 0) "بدون" else PrayerUi.ar("قبل الإمساك بـ $it دقيقة") }.toTypedArray(), vals.indexOf(store.suhoorMinutes).coerceAtLeast(0)) { d, i -> d.dismiss(); store.suhoorMinutes = vals[i]; changed() }
            .setNegativeButton("إلغاء", null).show()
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
        val names = (PrayerTones.all.map { it.ar } + "نغمة من الهاتف…").toTypedArray()
        AlertDialog.Builder(this).setTitle(if (pre) "نغمة التذكيرات" else "نغمة التنبيه القصير")
            .setSingleChoiceItems(names, picked) { _, i ->
                picked = i
                if (i < keys.size) PrayerTones.preview(this, keys[i]) else PrayerTones.stopPreview()
            }
            .setPositiveButton("اختيار") { _, _ ->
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
            .setNegativeButton("إلغاء", null)
            .setOnDismissListener { PrayerTones.stopPreview() }
            .show()
    }

    // ── alerts
    private fun chooseMode(p: Prayer) {
        val modes = intArrayOf(PrayerMode.ADHAN, PrayerMode.BEEP, PrayerMode.OFF)
        AlertDialog.Builder(this).setTitle("تنبيه ${p.ar}")
            .setSingleChoiceItems(arrayOf("الأذان", "نغمة قصيرة (${PrayerTones.label(this, store.alertTone)})", "بدون تنبيه"), modes.indexOf(store.mode(p)).coerceAtLeast(0)) { d, i -> d.dismiss(); store.setMode(p, modes[i]); changed() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun choosePre() {
        val vals = intArrayOf(0, 5, 10, 15, 20, 30)
        AlertDialog.Builder(this).setTitle("تذكير قبل الصلاة")
            .setSingleChoiceItems(vals.map { if (it == 0) "بدون" else PrayerUi.ar("قبل $it دقيقة") }.toTypedArray(), vals.indexOf(store.preMinutes).coerceAtLeast(0)) { d, i -> d.dismiss(); store.preMinutes = vals[i]; changed() }
            .setNegativeButton("إلغاء", null).show()
    }

    private fun chooseSilent() {
        val vals = intArrayOf(0, 10, 15, 20, 30, 45, 60)
        AlertDialog.Builder(this).setTitle("كتم الهاتف بعد الأذان")
            .setSingleChoiceItems(vals.map { if (it == 0) "بدون" else PrayerUi.ar("$it دقيقة") }.toTypedArray(), vals.indexOf(store.silentMinutes).coerceAtLeast(0)) { d, i ->
                d.dismiss(); store.silentMinutes = vals[i]; changed()
                if (vals[i] > 0 && !PrayerScheduler.hasPolicyAccess(this)) {
                    AlertDialog.Builder(this).setMessage("الكتم يحتاج السماح للتطبيق بالوصول إلى «عدم الإزعاج». افتح الإعداد الآن؟")
                        .setPositiveButton("فتح") { _, _ -> runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } }
                        .setNegativeButton("لاحقًا", null).show()
                }
            }.setNegativeButton("إلغاء", null).show()
    }

    // ── sounds
    private fun chooseSound(fajr: Boolean) {
        val has = (if (fajr) store.fajrAdhanFile else store.adhanFile) != null
        val names = if (has) arrayOf("اختيار ملف صوتي من الهاتف", "العودة إلى الافتراضي") else arrayOf("اختيار ملف صوتي من الهاتف")
        AlertDialog.Builder(this).setTitle(if (fajr) "أذان الفجر" else "أذان الصلوات").setItems(names) { _, i ->
            if (i == 0) { pickForFajr = fajr; pickFile.launch(arrayOf("audio/*")) }
            else {
                (if (fajr) store.fajrAdhanFile else store.adhanFile)?.let { File(it).delete() }
                if (fajr) store.fajrAdhanFile = null else store.adhanFile = null
                render()
            }
        }.show()
    }

    private fun importAdhan(uri: Uri, fajr: Boolean) {
        Toast.makeText(this, "جارٍ نسخ الملف…", Toast.LENGTH_SHORT).show()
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
                if (path == null) Toast.makeText(this, "تعذّر فتح هذا الملف الصوتي", Toast.LENGTH_LONG).show()
                else { if (fajr) store.fajrAdhanFile = path else store.adhanFile = path; Toast.makeText(this, "تم اختيار الأذان", Toast.LENGTH_SHORT).show(); render() }
            }
        }
    }

    // ── permissions
    private fun askNotifications() {
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) { Toast.makeText(this, "الإشعارات مفعّلة", Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
        }
    }

    private fun openExactAlarm() {
        if (PrayerScheduler.canExact(this)) { Toast.makeText(this, "المنبّه الدقيق ممنوح", Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT >= 31) runCatching { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }
    }
}
