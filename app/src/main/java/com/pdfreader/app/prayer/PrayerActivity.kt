package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pdfreader.app.R
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.SheetItem
import com.pdfreader.app.quran.iconRes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.quran.showQuranSheet
import com.pdfreader.app.ui.base.BaseActivity
import java.time.LocalDate

/** Prayer times: the next prayer with a live countdown, the day's six times with an alert choice for each, day by day. */
class PrayerActivity : BaseActivity() {

    override val autoBars get() = false

    private lateinit var th: QTheme
    private lateinit var store: PrayerStore
    private var day: LocalDate = LocalDate.now()
    /** The table shows today, and follows it past midnight; false after the arrows moved to another day. */
    private var onToday = true
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var placeTv: TextView
    private lateinit var duhaTitle: TextView
    private lateinit var duhaLeft: TextView
    private lateinit var duhaTimes: TextView
    private lateinit var ring: PrayerRing
    /** Which wait the ring and the rows show ("" = the next prayer), to redraw the rows when it changes. */
    private var shownWait: String? = null
    private lateinit var ramadanCard: LinearLayout
    private lateinit var ramadanTitle: TextView
    private lateinit var ramadanLeft: TextView
    private lateinit var hijriTv: TextView
    private lateinit var gregTv: TextView
    private lateinit var rows: LinearLayout
    private lateinit var warning: TextView
    private lateinit var methodTv: TextView

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) detect() else Toast.makeText(this, L.t("Location permission was not granted", "لم يُمنح إذن الموقع"), Toast.LENGTH_LONG).show()
    }
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    private val tick = object : Runnable {
        override fun run() { updateHero(); handler.postDelayed(this, 1000L) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        th = QuranThemes.current(this)
        store = PrayerStore(this)
        PrayerUi.themeWindow(this, th)
        build()
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (store.autoLocate && PrayerLocation.has(this)) detect(quiet = true)
        PrayerScheduler.schedule(this)
    }

    override fun onResume() {
        super.onResume()
        store = PrayerStore(this)
        refresh()
        handler.post(tick)
    }

    override fun onPause() { handler.removeCallbacks(tick); PrayerAdhans.stopPreview(); PrayerTones.stopPreview(); super.onPause() }

    private fun build() {
        val ctx = this
        val root = PrayerUi.root(ctx, th)
        root.addView(PrayerUi.topBar(ctx, th, L.t("Prayer times", "مواقيت الصلاة"), null,
            iconRes(ctx, R.drawable.ic_q_sun, L.t("Azkar", "الأذكار"), th.ink) { com.pdfreader.app.azkar.AzkarActivity.open(ctx) },
            iconRes(ctx, R.drawable.ic_q_compass, L.t("Qibla", "القبلة"), th.ink) { startActivity(Intent(ctx, PrayerQiblaActivity::class.java)) },
            iconRes(ctx, R.drawable.ic_q_range, L.t("Month", "الشهر"), th.ink) { startActivity(Intent(ctx, PrayerMonthActivity::class.java)) },
            iconRes(ctx, R.drawable.ic_tune, L.t("Settings", "الإعدادات"), th.ink) { com.pdfreader.app.ui.settings.SettingsActivity.open(ctx, com.pdfreader.app.ui.settings.SettingsActivity.TIMES) }))

        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL; setPadding(PrayerUi.dp(ctx, 14), 0, PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 24)) }

        warning = PrayerUi.text(ctx, "", 13f, th.onAccent, true).apply {
            background = accentFill(th.accent, 14f, ctx); setPadding(PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 10), PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 10))
            visibility = View.GONE
            setOnClickListener { com.pdfreader.app.ui.settings.SettingsActivity.open(ctx, com.pdfreader.app.ui.settings.SettingsActivity.PHONE) }
        }
        body.addView(warning, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = PrayerUi.dp(ctx, 10) })

        // Ramadan: day of the month, then the time left to iftar (while fasting) or to imsak
        ramadanCard = PrayerUi.card(ctx, th, 14, 20f).apply { visibility = View.GONE }
        ramadanTitle = PrayerUi.text(ctx, "", 14f, th.inkSoft)
        ramadanLeft = PrayerUi.text(ctx, "", 24f, th.accent, true)
        ramadanCard.addView(ramadanTitle); ramadanCard.addView(ramadanLeft)
        body.addView(ramadanCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = PrayerUi.dp(ctx, 10) })

        // Hero: where we are, and one circle: the next prayer, or the iqama in the minutes after an adhan
        val hero = PrayerUi.card(ctx, th, 18, 28f).apply { gravity = Gravity.CENTER_HORIZONTAL }
        placeTv = PrayerUi.text(ctx, "", 13.5f, th.inkSoft).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            background = rounded((th.inkSoft and 0x00FFFFFF) or 0x1A000000, 18f, ctx)
            setPadding(PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 7), PrayerUi.dp(ctx, 14), PrayerUi.dp(ctx, 7))
            setOnClickListener { chooseLocation() }
        }
        hero.addView(placeTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        ring = PrayerRing(ctx, th.ink, th.inkSoft, th.accent)
        hero.addView(ring, LinearLayout.LayoutParams(PrayerUi.dp(ctx, 248), ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = PrayerUi.dp(ctx, 14) })
        body.addView(hero)

        // Duha: its window and the time left to its start or end; a tap opens its settings
        val duhaCard = PrayerUi.card(ctx, th, 14, 20f).apply { setOnClickListener { com.pdfreader.app.ui.settings.SettingsActivity.open(ctx, com.pdfreader.app.ui.settings.SettingsActivity.OCCASIONS) } }
        duhaTitle = PrayerUi.text(ctx, "", 14f, th.inkSoft)
        duhaLeft = PrayerUi.text(ctx, "", 24f, th.accent, true)
        duhaTimes = PrayerUi.text(ctx, "", 13f, th.inkSoft)
        duhaCard.addView(duhaTitle); duhaCard.addView(duhaLeft); duhaCard.addView(duhaTimes)
        body.addView(duhaCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = PrayerUi.dp(ctx, 10) })

        // Date with day navigation: right = earlier day, left = later day
        fun arrow(label: String, desc: String, onClick: () -> Unit) = PrayerUi.text(ctx, label, 30f, th.ink).apply {
            gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER; contentDescription = desc
            minWidth = PrayerUi.dp(ctx, 48); minHeight = PrayerUi.dp(ctx, 48); setOnClickListener { onClick() }
        }
        val dateRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        dateRow.addView(arrow("›", L.t("Previous day", "اليوم السابق")) { show(day.minusDays(1)) })
        val mid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        hijriTv = PrayerUi.text(ctx, "", 16f, th.ink, true).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }
        gregTv = PrayerUi.text(ctx, "", 13f, th.inkSoft).apply { gravity = Gravity.CENTER; textAlignment = View.TEXT_ALIGNMENT_CENTER }
        mid.addView(hijriTv); mid.addView(gregTv)
        mid.setOnClickListener { show(LocalDate.now(store.setup().zone)) }
        dateRow.addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        dateRow.addView(arrow("‹", L.t("Next day", "اليوم التالي")) { show(day.plusDays(1)) })
        body.addView(dateRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = PrayerUi.dp(ctx, 8); bottomMargin = PrayerUi.dp(ctx, 4) })

        rows = PrayerUi.card(ctx, th, 6, 22f)
        body.addView(rows)
        methodTv = PrayerUi.text(ctx, "", 12f, th.inkSoft).apply { setPadding(PrayerUi.dp(ctx, 6), PrayerUi.dp(ctx, 12), PrayerUi.dp(ctx, 6), 0); setOnClickListener { com.pdfreader.app.ui.settings.SettingsActivity.open(ctx, com.pdfreader.app.ui.settings.SettingsActivity.TIMES) } }
        body.addView(methodTv)

        root.addView(ScrollView(ctx).apply { addView(body); isFillViewport = true }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(com.pdfreader.app.ui.base.MainBar.bar(ctx, com.pdfreader.app.ui.base.MainBar.Tab.PRAYER), com.pdfreader.app.ui.base.MainBar.params(ctx))
        setContentView(root)
    }

    private fun show(d: LocalDate) { day = d; onToday = d == LocalDate.now(store.setup().zone); refresh() }

    private fun refresh() {
        val s = store.setup()
        val today = LocalDate.now(s.zone)
        if (onToday) day = today
        val times = PrayerCalc.day(day, s)
        val tomorrow = PrayerCalc.day(day.plusDays(1), s)
        placeTv.text = "📍 ${store.placeLabel}"
        hijriTv.text = PrayerUi.ar(PrayerHijri.hijriText(day, store.hijriShift))
        gregTv.text = PrayerUi.ar(PrayerHijri.gregorianText(day)) + if (day == today) L.t("  ·  Today", "  ·  اليوم") else ""
        val ref = store.officialCity()
        methodTv.text = L.t("Method: ${PrayerMethods.byId(store.methodId).name}  ·  tap to change", "طريقة الحساب: ${PrayerMethods.byId(store.methodId).name}  ·  اضغط للتعديل") +
            (if (ref != null) L.t("\nTimes for ${ref.label}, the official reference point, same as the printed timetable", "\nالأوقات لـ ${ref.label} (النقطة المرجعية الرسمية)، مطابقة للجدول المطبوع") else "")
        val nextP = PrayerWidget.next(this).first
        rows.removeAllViews()
        val now = System.currentTimeMillis()
        for ((i, p) in Prayer.values().withIndex()) {
            val isNext = day == today && p == nextP && times.millis(p) > now
            val passed = times.millis(p) <= now
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPaddingRelative(PrayerUi.dp(context, 22), PrayerUi.dp(context, 4), PrayerUi.dp(context, 8), PrayerUi.dp(context, 4))   // start = right side: the name needs room from the card edge
                if (isNext) background = rounded((th.accent and 0x00FFFFFF) or 0x26000000, 16f, context, th.accent, 1.2f)
                alpha = if (passed && day == today && !isNext) 0.55f else 1f
            }
            val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
            names.addView(PrayerUi.text(this, store.name(p, day), 18f, if (isNext) th.accent else th.ink, isNext))
            val gap = store.wait(times, p)
            if (gap > 0) {
                val word = if (p == Prayer.DHUHR && store.isFriday(day)) L.t("Khutbah ", "الخطبة ") else L.t("Iqama ", "الإقامة ")
                val waiting = store.iqamaCountdown && day == today && now >= times.millis(p) && now < times.millis(p) + gap * 60_000L
                names.addView(PrayerUi.text(this, word + PrayerUi.ar(PrayerCalc.clock((times.minute(p) + gap) % 1440)), 12f, if (waiting) th.accent else th.inkSoft, waiting))
                if (waiting) r.alpha = 1f
            }
            r.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(PrayerUi.text(this, PrayerUi.ar(times.clock(p)), 22f, th.ink, true).apply { textDirection = View.TEXT_DIRECTION_LTR })
            val mode = store.mode(p)
            val icon = when (mode) { PrayerMode.ADHAN -> R.drawable.ic_q_bell; PrayerMode.BEEP -> R.drawable.ic_q_volume; else -> R.drawable.ic_q_bell_off }
            r.addView(iconRes(this, icon, L.t("Alert", "التنبيه"), if (mode == PrayerMode.OFF) th.inkSoft else th.accent) { chooseMode(p) })
            rows.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PrayerUi.dp(this, 60)))
            if (i < 5) rows.addView(PrayerUi.divider(this, th), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = PrayerUi.dp(this@PrayerActivity, 22); marginEnd = PrayerUi.dp(this@PrayerActivity, 22) })
        }
        val (mid, third) = PrayerCalc.night(times, tomorrow)
        rows.addView(PrayerUi.divider(this, th), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { topMargin = PrayerUi.dp(this@PrayerActivity, 6) })
        fun extra(label: String, m: Int) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPaddingRelative(PrayerUi.dp(context, 22), PrayerUi.dp(context, 10), PrayerUi.dp(context, 22), PrayerUi.dp(context, 4))
            addView(PrayerUi.text(context, label, 14f, th.inkSoft), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(PrayerUi.text(context, PrayerUi.ar(PrayerCalc.clock(m)), 15f, th.inkSoft).apply { textDirection = View.TEXT_DIRECTION_LTR })
        }
        rows.addView(extra(L.t("Midnight", "منتصف الليل"), mid)); rows.addView(extra(L.t("Last third of the night", "الثلث الأخير من الليل"), third))
        updateHero()
        updateWarning()
    }

    private fun updateHero() {
        val s = store.setup()
        val now = System.currentTimeMillis()
        val today = PrayerCalc.day(LocalDate.now(s.zone), s)
        if (onToday && day != today.date) { refresh(); return }      // midnight passed with the page open
        val (p, at) = PrayerWidget.next(this, now)
        updateRamadan(s, now)
        val duha = Duha.next(store, now)
        duhaTitle.text = if (duha.running) L.t("Duha time now · ends in", "وقت الضحى الآن · ينتهي بعد") else L.t("Duha starts in", "يبدأ وقت الضحى بعد")
        duhaLeft.text = PrayerCountdown.digits(duha.target - now)
        duhaTimes.text = PrayerUi.ar(L.t("From ${duha.window.startClock} to ${duha.window.endClock}", "من ${duha.window.startClock} إلى ${duha.window.endClock}"))
        val iq = PrayerCountdown.waiting(store, now)
        // a prayer or an iqama has just come: the marked row moves on too
        val wait = (iq?.prayer?.name ?: "") + p.name
        if (shownWait != null && shownWait != wait) { shownWait = wait; refresh(); return }
        shownWait = wait
        if (iq != null) {
            val soon = iq.soon(now)
            ring.set(if (soon) L.t("Get ready", "استعد للصلاة") else L.t("${iq.word} in", "${iq.word} بعد"), iq.name, PrayerCountdown.digits(iq.left(now)),
                iq.word + " " + PrayerUi.ar(clockOf(iq.iqamaAt, s)), iq.passed(now), if (soon) SOON_COLOR else th.accent)
            return
        }
        // how far between the previous time and the next one
        val prev = (listOf(PrayerCalc.day(LocalDate.now(s.zone).minusDays(1), s), today).flatMap { d -> Prayer.values().map { d.millis(it) } }).filter { it <= now }.maxOrNull() ?: (at - 6 * 3600_000L)
        ring.set(L.t("Next", "القادمة"), store.name(p, java.time.Instant.ofEpochMilli(at).atZone(s.zone).toLocalDate()), PrayerCountdown.digits(at - now), PrayerUi.ar(clockOf(at, s)),
            ((now - prev).toDouble() / (at - prev).coerceAtLeast(1L)).toFloat(), th.accent)
    }

    private fun clockOf(at: Long, s: PrayerSetup): String = java.time.Instant.ofEpochMilli(at).atZone(s.zone).let { PrayerCalc.clock(it.hour * 60 + it.minute) }

    private fun updateRamadan(s: PrayerSetup, now: Long) {
        val date = LocalDate.now(s.zone)
        if (!store.ramadanActive(date)) { ramadanCard.visibility = View.GONE; return }
        val ph = Ramadan.phase(s, store.imsakMinutes, now)
        val d = Ramadan.dayOfRamadan(date, store.hijriShift)
        val left = ((ph.target - now) / 1000L).coerceAtLeast(0)
        ramadanCard.visibility = View.VISIBLE
        ramadanTitle.text = L.t("Ramadan", "رمضان") + (if (d != null) PrayerUi.ar(L.t("  ·  Day $d", "  ·  اليوم $d")) else "") + "  ·  " + (if (ph.fasting) L.t("Iftar", "الإفطار") else L.t("Imsak", "الإمساك")) + " " + PrayerUi.ar(PrayerCalc.clock(((ph.target - date.atStartOfDay(s.zone).toInstant().toEpochMilli()) / 60_000L).toInt()))
        ramadanLeft.text = (if (ph.fasting) L.t("To iftar  ", "للإفطار  ") else L.t("To imsak  ", "للإمساك  ")) + PrayerUi.ar("%02d:%02d:%02d".format(left / 3600, left % 3600 / 60, left % 60))
    }

    private fun updateWarning() {
        val problems = ArrayList<String>()
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) problems += L.t("Notifications are off", "الإشعارات مغلقة")
        if (!PrayerScheduler.canExact(this)) problems += L.t("Exact alarm permission not granted", "إذن المنبّه الدقيق غير ممنوح")
        // tones and reminders set to sound on silent use the alarm volume: at zero they cannot be heard
        if (store.loudLevel != PrayerStore.LOUD_OFF && PrayerScheduler.alarmMuted(this)) problems += L.t("Alarm volume is zero, so tones will not be heard", "صوت المنبّه صفر فلن تُسمع النغمات")
        warning.visibility = if (problems.isEmpty()) View.GONE else View.VISIBLE
        warning.text = "⚠ " + problems.joinToString(" · ") + L.t(" — tap to fix alerts", " — اضغط لإصلاح التنبيهات")
    }

    private fun chooseMode(p: Prayer) {
        showQuranSheet(this, th, L.t("Alert: ${p.label}", "تنبيه ${p.label}"), null, listOf(
            SheetItem(R.drawable.ic_q_bell, L.t("Adhan", "الأذان")) { store.setMode(p, PrayerMode.ADHAN); PrayerAdhans.previewChosen(this, p, store); changed() },
            SheetItem(R.drawable.ic_q_volume, L.t("Short tone", "نغمة قصيرة"), PrayerTones.label(this, store.alertTone)) { store.setMode(p, PrayerMode.BEEP); PrayerTones.preview(this, store.alertTone); changed() },
            SheetItem(R.drawable.ic_q_bell_off, L.t("No alert", "بدون تنبيه")) { store.setMode(p, PrayerMode.OFF); changed() },
            SheetItem(R.drawable.ic_q_play, L.t("Test the sound now", "تجربة الصوت الآن")) { PrayerScheduler.startAdhan(this, p) }
        ), grid = false)
    }

    private fun changed() { PrayerScheduler.schedule(this); refresh() }

    private fun chooseLocation() {
        showQuranSheet(this, th, L.t("Location", "الموقع"), store.placeLabel, listOf(
            SheetItem(R.drawable.ic_q_search, L.t("Detect my location", "تحديد موقعي تلقائيًا")) { detect() },
            SheetItem(R.drawable.ic_q_book, L.t("Choose a city", "اختيار مدينة")) { PrayerUi.citySheet(this, th) { c -> pick(c) } }
        ), grid = false)
    }

    private fun pick(c: PrayerCity) {
        store.autoLocate = false
        store.place(c)
        store.methodId = c.method
        onToday = true
        changed()
    }

    private fun detect(quiet: Boolean = false) {
        if (!PrayerLocation.has(this)) { askLocation.launch(Manifest.permission.ACCESS_FINE_LOCATION); return }
        if (!quiet) Toast.makeText(this, L.t("Finding your location…", "جارٍ تحديد الموقع…"), Toast.LENGTH_SHORT).show()
        PrayerLocation.locate(this) { loc ->
            if (loc == null) { if (!quiet) Toast.makeText(this, L.t("Could not find your location. Turn on GPS or choose a city", "تعذّر تحديد الموقع، فعّل GPS أو اختر مدينة"), Toast.LENGTH_LONG).show(); return@locate }
            PrayerLocation.apply(this, loc)
            store.autoLocate = true
            onToday = true
            changed()
        }
    }

    private companion object { const val SOON_COLOR = 0xFFE2675A.toInt() }
}
