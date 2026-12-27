package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pdfreader.app.R
import java.time.LocalDate

/** One moment the alarm machinery must act on. */
class PrayerEvent(val kind: Int, val prayer: Prayer, val at: Long, val tag: String = "") {
    companion object { const val TIME = 0; const val PRE = 1; const val SILENT_START = 2; const val SILENT_END = 3; const val SUHOOR = 4; const val IMSAK = 5; const val AZKAR_AM = 6; const val AZKAR_PM = 7; const val AZKAR_SLEEP = 8; const val SUNNAH_DAY = 9; const val SUNNAH_CH = 10; const val RAWATIB = 11; const val AZKAR_ALERT = 12; const val IQAMA = 13; const val KAHF = 14; const val DUHA_START = 15; const val DUHA_SOON = 16; const val DUHA_END = 17; const val NEW_DAY = 18; const val THEME_NOTE = 19; const val READ_GOAL = 20 }
}

/**
 * Arms ONE exact alarm for the next event; when it fires [PrayerReceiver] handles everything that is due, then arms the next.
 * Re-armed after a restart, an app update, a clock or time-zone change, and every few hours, so it never goes quiet.
 */
object PrayerScheduler {
    const val CH_ADHAN = "prayer_adhan"
    const val CH_BEEP = "prayer_beep_v1"
    const val CH_PRE = "prayer_pre"
    const val EXTRA_KIND = "kind"
    const val EXTRA_PRAYER = "prayer"
    const val ACTION_FIRE = "com.pdfreader.app.prayer.FIRE"
    private const val MINUTE = 60_000L

    /** Events between [from] and two days ahead, soonest first. */
    fun events(ctx: Context, from: Long): List<PrayerEvent> {
        val st = PrayerStore(ctx)
        val s = st.setup()
        val out = ArrayList<PrayerEvent>()
        val maySilence = Silence.allowed(ctx, st)
        val first = LocalDate.now(s.zone).minusDays(1)
        // the daily reading reminder, at the phone's own clock time
        val reading = com.pdfreader.app.utils.PreferenceManager(ctx)
        if (reading.goalReminderEnabled) {
            val here = java.time.ZoneId.systemDefault()
            for (k in -1..2) out += PrayerEvent(PrayerEvent.READ_GOAL, Prayer.FAJR,
                LocalDate.now(here).plusDays(k.toLong()).atTime(java.time.LocalTime.ofSecondOfDay(reading.goalReminderMinutes.coerceIn(0, 1439) * 60L)).atZone(here).toInstant().toEpochMilli())
        }
        for (k in 0..3) {
            val date = first.plusDays(k.toLong())
            val day = PrayerCalc.day(date, s)
            // a new day: the ticks and the dates on the widgets start again at midnight, not at Fajr
            out += PrayerEvent(PrayerEvent.NEW_DAY, Prayer.FAJR, date.atStartOfDay(s.zone).toInstant().toEpochMilli() + 2_000L)
            if (st.ramadanActive(date)) {
                // Ramadan: suhoor reminder, then imsak, whatever the Fajr alert is set to
                val imsak = Ramadan.imsakMillis(day, st.imsakMinutes)
                if (st.suhoorMinutes > 0) out += PrayerEvent(PrayerEvent.SUHOOR, Prayer.FAJR, imsak - st.suhoorMinutes * MINUTE)
                if (st.imsakMinutes > 0) out += PrayerEvent(PrayerEvent.IMSAK, Prayer.FAJR, imsak)
            }
            com.pdfreader.app.azkar.AzkarAlertStore(ctx).addEvents(date, day, s.zone, out)
            com.pdfreader.app.azkar.SunnahStore(ctx).addEvents(date, day, s.zone, out)
            if (st.isFriday(date) && st.kahfMinute >= 0)
                out += PrayerEvent(PrayerEvent.KAHF, Prayer.DHUHR, date.atStartOfDay(s.zone).plusMinutes(st.kahfMinute.toLong()).toInstant().toEpochMilli())
            if (st.isFriday(date) && st.kahfAgain)
                out += PrayerEvent(PrayerEvent.KAHF, Prayer.ASR, day.millis(Prayer.ASR) + 30 * MINUTE, "again")
            // Duha: always scheduled, so the widgets change at its start and end; the notifications are a choice
            val duha = Duha.window(st, day)
            out += PrayerEvent(PrayerEvent.DUHA_START, Prayer.SUNRISE, duha.start)
            out += PrayerEvent(PrayerEvent.DUHA_END, Prayer.SUNRISE, duha.end)
            // the theme of the day is named at sunrise, after the Fajr alerts
            if (com.pdfreader.app.ui.base.DailyTheme.enabled(ctx) && com.pdfreader.app.ui.base.DailyTheme.morningNote(ctx))
                out += PrayerEvent(PrayerEvent.THEME_NOTE, Prayer.SUNRISE, day.millis(Prayer.SUNRISE))
            if (st.duhaBefore > 0) out += PrayerEvent(PrayerEvent.DUHA_SOON, Prayer.SUNRISE, duha.end - st.duhaBefore * MINUTE)
            for (p in Prayer.values()) {
                val t = day.millis(p)
                out += PrayerEvent(PrayerEvent.TIME, p, t)                       // always: the widget and the screen follow it
                val wait = st.wait(day, p)
                if (wait > 0) out += PrayerEvent(PrayerEvent.IQAMA, p, t + wait * MINUTE)     // always: the widgets go back to the next prayer
                val mode = st.mode(p)
                if (mode != PrayerMode.OFF && p.isPrayer) {
                    if (st.pre(p) > 0) out += PrayerEvent(PrayerEvent.PRE, p, t - st.pre(p) * MINUTE)
                    // silent only after the adhan and the alert have been heard; see [Silence]
                    val quiet = if (maySilence) Silence.window(st, date, day, p) else null
                    if (quiet != null) {
                        out += PrayerEvent(PrayerEvent.SILENT_START, p, quiet.start)
                        out += PrayerEvent(PrayerEvent.SILENT_END, p, quiet.end)
                    }
                }
            }
        }
        return out.filter { it.at >= from }.sortedBy { it.at }
    }

    fun hasPolicyAccess(ctx: Context): Boolean =
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()

    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(ctx, 7100, Intent(ctx, PrayerReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** The clock was moved back: what was "handled" in a future that did not come must not keep the alarms quiet until then. */
    fun trustClock(st: PrayerStore) {
        val now = System.currentTimeMillis()
        if (st.lastHandled > now + 2 * MINUTE) st.lastHandled = now
    }

    /** Arm the alarm for the next event after what was already handled. Safe to call any time, as often as needed. */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        ensureChannels(app)
        Silence.reconcile(app)   // never left silent outside a prayer
        val st = PrayerStore(app)
        trustClock(st)
        val next = events(app, maxOf(st.lastHandled + 1, System.currentTimeMillis() - 2 * MINUTE)).firstOrNull() ?: return
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(app)
        try {
            if (canExact(app)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.at, pi)
        }
        com.pdfreader.app.widget.WidgetKit.refreshTimed(app)
        PrayerCountdown.update(app)
        PrayerCountdown.refreshIqama(app)   // still there after a restart, and follows changed settings
    }

    fun cancel(ctx: Context) {
        (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(ctx))
    }

    fun chimeUri(ctx: Context): Uri = Uri.parse("android.resource://${ctx.packageName}/${R.raw.notif_1}")

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val alarmAttrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        nm.createNotificationChannel(NotificationChannel(CH_ADHAN, L.t("Adhan", "الأذان"), NotificationManager.IMPORTANCE_LOW).apply {
            description = L.t("Shown while the adhan plays, with a stop button", "إشعار أثناء تشغيل الأذان مع زر إيقاف"); setSound(null, null)
        })
        // channels of earlier versions, replaced by one channel per tone
        nm.deleteNotificationChannel(CH_BEEP); nm.deleteNotificationChannel(CH_PRE)
        // Each chosen tone has its own channel (a channel's sound cannot be changed later)
        val st = PrayerStore(ctx)
        alertChannel(ctx, st); reminderChannel(ctx, st); preChannel(ctx, st)
        PrayerTones.cleanChannels(ctx, setOf(st.alertTone, st.preTone))
    }

    /** Azkar reminders set to "quiet": no sound and no vibration. */
    private fun quietChannel(ctx: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel("azkar_quiet", L.t("Azkar reminders (quiet)", "تذكيرات الأذكار (هادئة)"), NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null); enableVibration(false) })
        }
        return "azkar_quiet"
    }

    /** Prayer-time short tone: on the alarm volume (heard on silent) unless the person turned that off. */
    private fun alertChannel(ctx: Context, st: PrayerStore) = PrayerTones.ensureChannel(ctx, st.alertTone, L.t("Prayer time alert", "تنبيه وقت الصلاة"), loud(st))
    /** Reminders tied to prayer time (before a prayer, suhoor, imsak): same rule as [alertChannel]. */
    private fun reminderChannel(ctx: Context, st: PrayerStore) = PrayerTones.ensureChannel(ctx, st.preTone, L.t("Reminders", "التذكيرات"), loud(st))
    /** Azkar and Sunnah reminders: on silent only when the person chose "all reminders". */
    private fun preChannel(ctx: Context, st: PrayerStore) = PrayerTones.ensureChannel(ctx, st.preTone, L.t("Reminders", "التذكيرات"), st.loudLevel == PrayerStore.LOUD_ALL)

    private fun loud(st: PrayerStore) = st.loudLevel != PrayerStore.LOUD_OFF

    /** True when the alarm volume is zero: then nothing set to "also on silent" can be heard. */
    fun alarmMuted(ctx: Context): Boolean =
        (ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).getStreamVolume(android.media.AudioManager.STREAM_ALARM) == 0

    /** Shows the system's own alarm volume slider. */
    fun showAlarmVolume(ctx: Context) {
        (ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager)
            .adjustStreamVolume(android.media.AudioManager.STREAM_ALARM, android.media.AudioManager.ADJUST_SAME, android.media.AudioManager.FLAG_SHOW_UI)
    }

    /** Posts the short tone now, exactly as a prayer alert (same channel, same volume rule), to check it is heard with the phone on silent. */
    fun testAlert(ctx: Context) {
        val st = PrayerStore(ctx)
        ensureChannels(ctx)
        notify(ctx, Prayer.DHUHR, alertChannel(ctx, st), L.t("Test alert", "تجربة التنبيه"), L.t("If you hear this on silent, alerts will sound at prayer time", "إن سمعته والهاتف صامت فالتنبيهات ستُسمَع عند الصلاة"), 7299, loud = loud(st))
    }

    fun open(ctx: Context): PendingIntent =
        PendingIntent.getActivity(ctx, 7101, Intent(ctx, PrayerActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun canNotify(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    /** Do what an event asks. */
    fun fire(ctx: Context, e: PrayerEvent) {
        val st = PrayerStore(ctx)
        if (e.kind == PrayerEvent.TIME) PrayerCountdown.update(ctx)
        when (e.kind) {
            PrayerEvent.TIME -> {
                if (!e.prayer.isPrayer && st.mode(e.prayer) == PrayerMode.OFF) return
                // with an iqama countdown there is one notification only: the countdown, which also makes the prayer sound
                val q = PrayerCountdown.iqamaFor(ctx, e.prayer, e.at)
                when (st.mode(e.prayer)) {
                    PrayerMode.ADHAN -> startAdhan(ctx, e.prayer, q)
                    PrayerMode.BEEP -> if (q != null) countdownAlert(ctx, st, q) else notify(ctx, e.prayer, alertChannel(ctx, st), timeTitle(ctx, e.prayer), PrayerUi.ar(st.today().clock(e.prayer)), azkarButton = e.prayer.isPrayer, loud = loud(st))
                    else -> if (q != null) PrayerCountdown.iqama(ctx, q, null)
                }
            }
            PrayerEvent.PRE -> {
                notify(ctx, e.prayer, reminderChannel(ctx, st), L.t("In ${st.pre(e.prayer)} min: ", "بعد ${PrayerUi.ar(com.pdfreader.app.ui.base.L.minutesAr(st.pre(e.prayer)))}: ") + (if (e.prayer == Prayer.MAGHRIB && st.ramadanActive(java.time.LocalDate.now(st.setup().zone))) L.t("Iftar", "الإفطار") else st.name(e.prayer, java.time.LocalDate.now(st.setup().zone))), PrayerUi.ar(st.today().clock(e.prayer)), icon = R.drawable.ic_stat_clock, loud = loud(st), tone = st.preTone)
            }
            PrayerEvent.SUHOOR -> {
                val t = st.today()
                notify(ctx, e.prayer, reminderChannel(ctx, st), L.t("Suhoor time", "وقت السحور"), L.t("Imsak in ${st.suhoorMinutes} min · ${PrayerCalc.clock(t.minute(Prayer.FAJR) - st.imsakMinutes)}", "الإمساك بعد ${PrayerUi.ar(com.pdfreader.app.ui.base.L.minutesAr(st.suhoorMinutes))} · ${PrayerUi.ar(PrayerCalc.clock(t.minute(Prayer.FAJR) - st.imsakMinutes))}"), 7210, icon = R.drawable.ic_stat_moon, loud = loud(st), tone = st.preTone)
            }
            PrayerEvent.IMSAK -> {
                val t = st.today()
                notify(ctx, e.prayer, reminderChannel(ctx, st), L.t("Imsak", "الإمساك"), L.t("Fajr adhan ${t.clock(Prayer.FAJR)}", "أذان الفجر ${PrayerUi.ar(t.clock(Prayer.FAJR))}"), 7211, icon = R.drawable.ic_stat_moon, loud = loud(st), tone = st.preTone)
            }
            PrayerEvent.AZKAR_AM -> notify(ctx, e.prayer, preChannel(ctx, st), L.t("Morning azkar", "أذكار الصباح"), L.t("Tap to open the azkar", "اضغط لفتح الأذكار"), 7212,
                azkarIntent(ctx, "morning"), icon = R.drawable.ic_stat_azkar, tone = st.preTone)
            PrayerEvent.AZKAR_PM -> notify(ctx, e.prayer, preChannel(ctx, st), L.t("Evening azkar", "أذكار المساء"), L.t("Tap to open the azkar", "اضغط لفتح الأذكار"), 7213,
                azkarIntent(ctx, "evening"), icon = R.drawable.ic_stat_azkar, tone = st.preTone)
            PrayerEvent.AZKAR_SLEEP -> notify(ctx, e.prayer, preChannel(ctx, st), L.t("Azkar before sleep", "أذكار النوم"), L.t("Tap to open the azkar", "اضغط لفتح الأذكار"), 7214,
                azkarIntent(ctx, "sleep"), icon = R.drawable.ic_stat_azkar, tone = st.preTone)
            PrayerEvent.AZKAR_ALERT -> {
                val al = com.pdfreader.app.azkar.AzkarAlertStore.byId(e.tag) ?: return
                val az = com.pdfreader.app.azkar.AzkarAlertStore(ctx)
                val channel = if (az.quiet(al)) quietChannel(ctx)
                else PrayerTones.ensureChannel(ctx, az.tone(al).ifEmpty { st.preTone }, L.t("Azkar reminders", "تذكيرات الأذكار"), st.loudLevel == PrayerStore.LOUD_ALL)
                val text = if (al.id == "friday") L.t("Surat Al-Kahf, salawat and the sunnahs of Friday", "سورة الكهف والصلاة على النبي وسنن الجمعة") else L.t("Tap to open the azkar", "اضغط لفتح الأذكار")
                notify(ctx, e.prayer, channel, al.title, text, al.notifId, readerIntent(ctx, al.section, -1, al.notifId),
                    icon = R.drawable.ic_stat_azkar, snoozeId = if (az.snooze(al)) al.id else null, loud = st.loudLevel == PrayerStore.LOUD_ALL && !az.quiet(al), tone = az.tone(al).ifEmpty { st.preTone })
            }
            PrayerEvent.SUNNAH_DAY -> {
                val sn = com.pdfreader.app.azkar.SunnahStore(ctx)
                val pick = sn.pick(java.time.LocalDate.now(st.setup().zone))
                if (pick != null) notify(ctx, e.prayer, preChannel(ctx, st), L.t("Sunnah of the day: ", "سنة اليوم: ") + pick.title, pick.snippet, 7220, readerIntent(ctx, pick.section, pick.index, 7220), icon = R.drawable.ic_stat_sunnah, tone = st.preTone)
            }
            PrayerEvent.SUNNAH_CH -> {
                val sec = com.pdfreader.app.azkar.AzkarSections.get(e.tag)
                if (sec != null) {
                    val sn = com.pdfreader.app.azkar.SunnahStore(ctx)
                    val code = 7400 + sn.chapterIndex(e.tag)
                    notify(ctx, e.prayer, preChannel(ctx, st), L.t("Sunnah: ", "سنة: ") + sec.title, sn.firstLine(e.tag), code, readerIntent(ctx, e.tag, -1, code), icon = R.drawable.ic_stat_sunnah, tone = st.preTone)
                }
            }
            PrayerEvent.RAWATIB -> {
                val sn = com.pdfreader.app.azkar.SunnahStore(ctx)
                val unit = sn.units(java.time.LocalDate.now(st.setup().zone)).firstOrNull { it.id == e.tag }
                // only when that group is not ticked yet
                if (unit != null && !sn.ticked(java.time.LocalDate.now(st.setup().zone), unit.id)) {
                    val code = 7390 + com.pdfreader.app.azkar.SunnahStore.RAWATIB.indexOfFirst { it.id == unit.id }
                    notify(ctx, e.prayer, preChannel(ctx, st), L.t("Rawatib sunnah", "السنن الرواتب"), unit.label, code,
                        PendingIntent.getActivity(ctx, code, Intent(ctx, com.pdfreader.app.azkar.SunnahActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE), icon = R.drawable.ic_stat_rawatib, tone = st.preTone)
                }
            }
            PrayerEvent.IQAMA -> PrayerCountdown.iqamaCame(ctx, e.prayer, e.at)
            // nothing to remind of once it is marked as read
            PrayerEvent.KAHF -> if (!com.pdfreader.app.quran.KahfProgress.done(ctx)) {
                val id = com.pdfreader.app.quran.KahfProgress.NOTIFICATION
                notify(ctx, e.prayer, preChannel(ctx, st), L.t("Surat Al-Kahf", "سورة الكهف"),
                    if (e.tag == "again") L.t("Not marked yet, there is still time before Maghrib", "لم تسجّل قراءتها بعد، وما زال في الوقت سعة قبل المغرب")
                    else L.t("It is Friday. Read it, then tap “I read it”", "اليوم الجمعة. اقرأها ثم اضغط «قرأتها»"), id,
                    PendingIntent.getActivity(ctx, id, Intent(ctx, com.pdfreader.app.quran.QuranReaderActivity::class.java).putExtra(com.pdfreader.app.quran.QuranReaderActivity.EXTRA_G, com.pdfreader.app.quran.KahfProgress.FIRST), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
                    icon = R.drawable.ic_stat_azkar, tone = st.preTone,
                    button = L.t("I read it ✓", "قرأتها ✓") to com.pdfreader.app.widget.KahfTickReceiver.readIntent(ctx))
            }
            PrayerEvent.DUHA_START -> if (st.duhaNotify) notify(ctx, e.prayer, preChannel(ctx, st), L.t("Duha time", "وقت صلاة الضحى"),
                L.t("Until ${Duha.window(st, st.today()).endClock}", "حتى ${PrayerUi.ar(Duha.window(st, st.today()).endClock)}"), 7230, tone = st.preTone)
            PrayerEvent.DUHA_SOON -> notify(ctx, e.prayer, preChannel(ctx, st), L.t("Duha ends soon", "قرب انتهاء وقت الضحى"),
                L.t("${st.duhaBefore} minutes left", "بقي ${PrayerUi.ar(com.pdfreader.app.ui.base.L.minutesAr(st.duhaBefore))}"), 7230, icon = R.drawable.ic_stat_clock, tone = st.preTone)
            PrayerEvent.DUHA_END -> NotificationManagerCompat.from(ctx).cancel(7230)
            PrayerEvent.NEW_DAY -> {}      // the redraw comes with the next schedule()
            PrayerEvent.READ_GOAL -> com.pdfreader.app.worker.GoalReminderWorker.remind(ctx)
            PrayerEvent.THEME_NOTE -> com.pdfreader.app.ui.base.DailyTheme.notifyToday(ctx)
            PrayerEvent.SILENT_START -> Silence.begin(ctx)
            PrayerEvent.SILENT_END -> Silence.reconcile(ctx)
        }
    }

    /** "حان الآن وقت المغرب", or the iftar wording in Ramadan. */
    fun timeTitle(ctx: Context, p: Prayer): String {
        val st = PrayerStore(ctx)
        val iftar = p == Prayer.MAGHRIB && st.ramadanActive(java.time.LocalDate.now(st.setup().zone))
        return if (iftar) L.t("It is time for iftar", "حان وقت الإفطار") else st.name(p, java.time.LocalDate.now(st.setup().zone)).let { L.t("It is time for $it", if (it != p.label) "حان الآن وقت صلاة $it" else "حان الآن وقت $it") }
    }

    private fun azkarIntent(ctx: Context, section: String): PendingIntent =
        PendingIntent.getActivity(ctx, when (section) { "morning" -> 7102; "evening" -> 7103; else -> 7104 },
            Intent(ctx, com.pdfreader.app.azkar.AzkarReaderActivity::class.java).putExtra(com.pdfreader.app.azkar.AzkarReaderActivity.EXTRA_SECTION, section),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Opens one card of the Sunnah chapters ([pos] -1 = where the person stopped). */
    private fun readerIntent(ctx: Context, section: String, pos: Int, code: Int): PendingIntent =
        PendingIntent.getActivity(ctx, code,
            Intent(ctx, com.pdfreader.app.azkar.AzkarReaderActivity::class.java)
                .putExtra(com.pdfreader.app.azkar.AzkarReaderActivity.EXTRA_SECTION, section)
                .putExtra(com.pdfreader.app.azkar.AzkarReaderActivity.EXTRA_POS, pos),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Opens an azkar or Sunnah section from a notification button. */
    fun sectionIntent(ctx: Context, section: String, code: Int): PendingIntent = readerIntent(ctx, section, -1, code)

    /** "Azkar" button on prayer-time notifications: opens the azkar list for the dhikr after prayer. */
    fun azkarAfterPrayer(ctx: Context): PendingIntent =
        PendingIntent.getActivity(ctx, 7105, Intent(ctx, com.pdfreader.app.azkar.AzkarActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun notify(ctx: Context, p: Prayer, channel: String, title: String, text: String, id: Int = 7200 + p.ordinal, tap: PendingIntent? = null, azkarButton: Boolean = false, icon: Int = R.drawable.ic_stat_prayer, snoozeId: String? = null, loud: Boolean = false, tone: String? = null, button: Pair<String, PendingIntent>? = null) {
        // the channel decides: the "alarm volume" channel has no sound of its own, the app plays the tone instead
        val onAlarm = loud || channel == PrayerTones.ALARM_CH
        if (onAlarm) PrayerTones.playAlarm(ctx, tone ?: PrayerStore(ctx).alertTone)
        if (!canNotify(ctx)) return
        val n = NotificationCompat.Builder(ctx, channel).apply {
            if (azkarButton) addAction(0, L.t("Azkar after prayer", "أذكار بعد الصلاة"), azkarAfterPrayer(ctx))
            if (button != null) addAction(0, button.first, button.second)
            if (snoozeId != null) addAction(0, L.t("Remind me in 10 min", "ذكّرني بعد ١٠ دقائق"), com.pdfreader.app.azkar.AzkarSnoozeReceiver.snoozeIntent(ctx, snoozeId))
        }
            .setSmallIcon(icon).setColor(com.pdfreader.app.ui.base.Themes.notifyColor(ctx)).setLargeIcon(com.pdfreader.app.ui.base.Themes.badge(ctx))
            .setContentTitle(title).setContentText(text)
            // an alarm-category notification on an alarm-volume channel is also let through "alarms only" Do Not Disturb
            .setCategory(if (onAlarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true).setContentIntent(tap ?: open(ctx)).build()
        try { NotificationManagerCompat.from(ctx).notify(id, n) } catch (_: SecurityException) {}
    }

    /** The countdown to the iqama as the prayer alert: the chosen tone, one notification. */
    private fun countdownAlert(ctx: Context, st: PrayerStore, q: PrayerCountdown.Iqama) {
        val channel = alertChannel(ctx, st)
        val onAlarm = loud(st) || channel == PrayerTones.ALARM_CH
        if (onAlarm) PrayerTones.playAlarm(ctx, st.alertTone)
        PrayerCountdown.iqama(ctx, q, channel)
    }

    /** Id of the notification of a prayer (its reminder and its time). */
    fun alertId(p: Prayer) = 7200 + p.ordinal

    /** [q]: the iqama countdown that the adhan notification should carry; null for a test, or when there is none. */
    fun startAdhan(ctx: Context, p: Prayer, q: PrayerCountdown.Iqama? = null) {
        val i = Intent(ctx, PrayerAdhanService::class.java).putExtra(EXTRA_PRAYER, p.ordinal).putExtra(PrayerAdhanService.EXTRA_ADHAN_AT, q?.adhanAt ?: 0L)
        try { ContextCompat.startForegroundService(ctx, i) } catch (e: Exception) {
            // The system refused a background start: fall back to the notification with the chime
            val st = PrayerStore(ctx)
            if (q != null) countdownAlert(ctx, st, q) else notify(ctx, p, alertChannel(ctx, st), timeTitle(ctx, p), PrayerUi.ar(st.today().clock(p)), azkarButton = p.isPrayer, loud = loud(st))
        }
    }
}

/** Fires when the alarm goes off, and after a restart, update, clock or zone change. */
class PrayerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        val pending = goAsync()
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        val finish = { if (finished.compareAndSet(false, true)) com.pdfreader.app.widget.WidgetKit.whenDrawn { pending.finish() } }
        var waiting = false
        try {
            if (intent.action == PrayerScheduler.ACTION_FIRE) {
                val st = PrayerStore(app)
                PrayerScheduler.trustClock(st)
                val now = System.currentTimeMillis()
                // everything that is due now (a minute of grace for an alarm that came a little early), once
                val due = PrayerScheduler.events(app, st.lastHandled + 1).filter { it.at <= now + 60_000L }
                for (e in due) {
                    // a prayer that passed while the phone was off is not announced late (more than 5 minutes); silence checks its own window
                    if (now - e.at <= 5 * 60_000L || e.kind == PrayerEvent.SILENT_END || e.kind == PrayerEvent.SILENT_START) PrayerScheduler.fire(app, e)
                }
                if (due.isNotEmpty()) st.lastHandled = due.last().at
            }
            PrayerScheduler.schedule(app)
            com.pdfreader.app.ui.base.DailyTheme.onTick(app)   // a new look at Fajr
            com.pdfreader.app.ui.base.AppIcon.sync(app)      // the phone may have turned dark or light since the app was closed
            // a short tone is played by the app itself: the receiver stays alive until it ends
            waiting = PrayerTones.whenIdle(finish)
        } finally { if (!waiting) finish() }
    }
}
