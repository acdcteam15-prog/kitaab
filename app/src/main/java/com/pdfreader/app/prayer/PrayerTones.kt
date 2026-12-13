package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import com.pdfreader.app.R

/**
 * Short alert tones, kept simple like a phone's message sounds. Seven are built in (original, made for this app, work offline),
 * and any notification sound of the phone itself can be chosen too (that is where a Samsung or other phone's own message tones are).
 * A tone is stored as a key: a built-in name, or "sys:" followed by the phone sound's address.
 */
object PrayerTones {
    class Tone(val key: String, val ar: String, val res: Int) {
        val name: String get() = if (com.pdfreader.app.ui.base.L.isAr()) ar else when (key) {
            "n1" -> "Notification 1"; "n2" -> "Notification 2"; "n3" -> "Notification 3"; "n4" -> "Notification 4"
            "n5" -> "Notification 5"; "n6" -> "Notification 6"; "n7" -> "Notification 7"; else -> ar
        }
    }

    const val SYS = "sys:"

    val all = listOf(
        Tone("n1", "إشعار ١", R.raw.notif_1),
        Tone("n2", "إشعار ٢", R.raw.notif_2),
        Tone("n3", "إشعار ٣", R.raw.notif_3),
        Tone("n4", "إشعار ٤", R.raw.notif_4),
        Tone("n5", "إشعار ٥", R.raw.notif_5),
        Tone("n6", "إشعار ٦", R.raw.notif_6),
        Tone("n7", "إشعار ٧", R.raw.notif_7)
    )

    private fun builtIn(key: String): Tone = all.firstOrNull { it.key == key } ?: all[0]

    /** A tone saved by an older version (the eleven first tones were removed) becomes Notification 1; phone sounds stay as they are. */
    fun normalize(key: String): String = if (key.isEmpty() || isSystem(key) || all.any { it.key == key }) key else all[0].key

    fun isSystem(key: String) = key.startsWith(SYS)

    fun uri(ctx: Context, key: String): Uri =
        if (isSystem(key)) Uri.parse(key.removePrefix(SYS))
        else Uri.parse("android.resource://${ctx.packageName}/${builtIn(key).res}")

    /** The name to show for a tone. */
    fun label(ctx: Context, key: String): String {
        if (!isSystem(key)) return builtIn(key).name
        return runCatching { RingtoneManager.getRingtone(ctx, Uri.parse(key.removePrefix(SYS)))?.getTitle(ctx) }.getOrNull()
            ?: L.t("Phone ringtone", "نغمة من الهاتف")
    }

    private const val PREFIX = "prayer_tone_"
    fun channelId(key: String) = PREFIX + Integer.toHexString(key.hashCode())

    /** The channel of alerts that the app plays itself on the alarm volume: it has no sound of its own, so nothing is heard twice. */
    const val ALARM_CH = "tone_on_alarm_volume"

    /**
     * A sound is fixed when its channel is created, so every tone gets its own channel. Returns the channel id.
     * With [loud] the id of the silent "played on the alarm volume" channel comes back instead: the phone's own notification sound is
     * muted by the ringer switch even for alarm-type sounds, so [playAlarm] plays the tone itself.
     */
    fun ensureChannel(ctx: Context, key: String, title: String, loud: Boolean = false): String {
        if (loud) return alarmChannel(ctx)
        val id = channelId(key)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return id
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(id) == null) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            nm.createNotificationChannel(NotificationChannel(id, "$title · ${label(ctx, key)}", NotificationManager.IMPORTANCE_HIGH).apply {
                description = L.t("Short tone", "نغمة قصيرة"); setSound(uri(ctx, key), attrs); enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 200, 300)
            })
        }
        return id
    }

    private fun alarmChannel(ctx: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(ALARM_CH) == null) {
                nm.createNotificationChannel(NotificationChannel(ALARM_CH, L.t("Alerts on the alarm volume (heard on silent)", "تنبيهات بصوت المنبّه (تُسمَع في الصامت)"), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = L.t("The app plays the tone itself on the alarm volume", "التطبيق يشغّل النغمة بنفسه على صوت المنبّه")
                    setSound(null, null); enableVibration(true); vibrationPattern = longArrayOf(0, 300, 200, 300)
                })
            }
        }
        return ALARM_CH
    }

    /** Removes the channels of tones that are no longer chosen, so the phone's settings stay tidy. */
    fun cleanChannels(ctx: Context, keep: Set<String>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val keepIds = keep.map { channelId(it) }.toSet()
        for (c in nm.notificationChannels) if (c.id.startsWith(PREFIX) && c.id !in keepIds) nm.deleteNotificationChannel(c.id)
    }


    // ---- a tone played on the alarm volume, so it is heard with the phone on silent or vibrate ----
    private val main = Handler(Looper.getMainLooper())
    private var alarmPlayer: MediaPlayer? = null
    private var alarmFocus: AudioFocusRequest? = null
    private var alarmWake: PowerManager.WakeLock? = null
    private var alarmSaved = -1
    private var appCtx: Context? = null
    private val whenDone = mutableListOf<() -> Unit>()
    private val cutOff = Runnable { stopAlarm() }

    /** Plays [key] on the alarm stream. A zero alarm volume is lifted to half for the length of the tone and put back after. */
    fun playAlarm(ctx: Context, key: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { playAlarm(ctx, key) }; return }
        stopAlarm()
        val app = ctx.applicationContext
        appCtx = app
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val mp = MediaPlayer()
        try {
            runCatching {
                if (am.getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
                    alarmSaved = 0
                    am.setStreamVolume(AudioManager.STREAM_ALARM, Math.round(am.getStreamMaxVolume(AudioManager.STREAM_ALARM) / 2f).coerceAtLeast(1), 0)
                }
            }
            runCatching {
                val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).setAcceptsDelayedFocusGain(false).build()
                am.requestAudioFocus(r); alarmFocus = r
            }
            runCatching { alarmWake = (app.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "booky:tone").apply { acquire(12_000L) } }
            mp.setAudioAttributes(attrs)
            mp.setDataSource(app, uri(app, key))
            mp.setOnCompletionListener { stopAlarm() }
            mp.setOnErrorListener { _, _, _ -> stopAlarm(); true }
            mp.prepare(); mp.start()
            alarmPlayer = mp
            main.postDelayed(cutOff, 8_000L)
        } catch (e: Exception) { runCatching { mp.release() }; stopAlarm() }
    }

    private fun stopAlarm() {
        main.removeCallbacks(cutOff)
        val mp = alarmPlayer; alarmPlayer = null
        runCatching { mp?.stop() }; runCatching { mp?.release() }
        runCatching { if (alarmWake?.isHeld == true) alarmWake?.release() }; alarmWake = null
        val ctx = appCtx
        if (ctx != null) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            runCatching { alarmFocus?.let { am.abandonAudioFocusRequest(it) } }
            runCatching { if (alarmSaved >= 0) am.setStreamVolume(AudioManager.STREAM_ALARM, alarmSaved, 0) }
        }
        alarmFocus = null; alarmSaved = -1
        val cbs = whenDone.toList(); whenDone.clear()
        cbs.forEach { runCatching { it() } }
    }

    /** True if a tone is playing now; [done] then runs when it ends (a broadcast receiver stays alive until then). */
    fun whenIdle(done: () -> Unit): Boolean {
        if (alarmPlayer == null) return false
        whenDone.add(done); return true
    }

    private var preview: MediaPlayer? = null

    /** Plays a tone once so it can be heard before it is chosen. */
    fun preview(ctx: Context, key: String) {
        stopPreview()
        val mp = MediaPlayer()
        try {
            // a preview uses the media volume, so it is heard even when the phone's notification sounds are muted
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            mp.setDataSource(ctx.applicationContext, uri(ctx, key))
            mp.setOnCompletionListener { it.release(); if (preview === it) preview = null }
            mp.setOnErrorListener { p, _, _ -> p.release(); if (preview === p) preview = null; true }
            mp.prepare(); mp.start()
            preview = mp
        } catch (e: Exception) { runCatching { mp.release() } }
    }

    fun stopPreview() {
        runCatching { preview?.stop() }; runCatching { preview?.release() }; preview = null
    }

    /** Points [mp] at a tone (used by the adhan service when no adhan file was chosen). */
    fun load(ctx: Context, mp: MediaPlayer, key: String) = mp.setDataSource(ctx.applicationContext, uri(ctx, key))
}

/**
 * The adhans that come with the app (original recordings, play offline). A choice is stored in the same place as a copied file
 * ([PrayerStore.adhanFile]) as "raw:" followed by the key, so older settings keep working.
 */
object PrayerAdhans {
    class Adhan(val key: String, val ar: String, val en: String, val res: Int) {
        val name: String get() = if (L.isAr()) ar else en
    }

    const val RAW = "raw:"
    const val DEFAULT = "adhan_1"

    val all = listOf(
        Adhan("adhan_1", "الأذان ١", "Adhan 1", R.raw.adhan_1),
        Adhan("adhan_2", "الأذان ٢", "Adhan 2", R.raw.adhan_2),
        Adhan("adhan_3", "الأذان ٣", "Adhan 3", R.raw.adhan_3),
        Adhan("adhan_4", "الأذان ٤", "Adhan 4", R.raw.adhan_4)
    )

    fun key(path: String?): String? = path?.takeIf { it.startsWith(RAW) }?.removePrefix(RAW)
    fun builtIn(path: String?): Adhan? = key(path)?.let { k -> all.firstOrNull { it.key == k } }
    fun uri(ctx: Context, a: Adhan): Uri = Uri.parse("android.resource://${ctx.packageName}/${a.res}")

    /** What to show for a stored choice. */
    fun label(path: String?): String? = when {
        path == null -> null
        builtIn(path) != null -> builtIn(path)!!.name
        else -> L.t("Custom file", "ملف مخصص")
    }

    /** Points [mp] at the built-in adhan or the copied file; false if [path] is neither (the caller then falls back). */
    fun load(ctx: Context, mp: MediaPlayer, path: String?): Boolean {
        builtIn(path)?.let { mp.setDataSource(ctx.applicationContext, uri(ctx, it)); return true }
        val f = path?.takeIf { !it.startsWith(RAW) }?.let { java.io.File(it) }?.takeIf { it.exists() } ?: return false
        mp.setDataSource(f.absolutePath); return true
    }

    private var preview: MediaPlayer? = null

    /** Plays an adhan so it can be heard before it is chosen (it is long, so it is stopped when the sheet closes). */
    fun preview(ctx: Context, a: Adhan) {
        stopPreview()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            mp.setDataSource(ctx.applicationContext, uri(ctx, a))
            mp.setOnCompletionListener { it.release(); if (preview === it) preview = null }
            mp.setOnErrorListener { p, _, _ -> p.release(); if (preview === p) preview = null; true }
            mp.prepare(); mp.start()
            preview = mp
        } catch (e: Exception) { runCatching { mp.release() } }
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val autoStop = Runnable { stopPreview() }

    /** The first seconds of the adhan chosen for [p] (its own file, the Fajr one, or the default), so choosing "Adhan" is heard right away. */
    fun previewChosen(ctx: Context, p: Prayer, st: PrayerStore, ms: Long = 9000L) {
        stopPreview()
        val path = (if (p == Prayer.FAJR) st.fajrAdhanFile else null) ?: st.adhanFile ?: (RAW + DEFAULT)
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            if (!load(ctx, mp, path)) load(ctx, mp, RAW + DEFAULT)
            mp.setOnCompletionListener { it.release(); if (preview === it) preview = null }
            mp.setOnErrorListener { q, _, _ -> q.release(); if (preview === q) preview = null; true }
            mp.prepare(); mp.start()
            preview = mp
            handler.postDelayed(autoStop, ms)
        } catch (e: Exception) { runCatching { mp.release() } }
    }

    fun stopPreview() {
        handler.removeCallbacks(autoStop)
        runCatching { preview?.stop() }; runCatching { preview?.release() }; preview = null
    }
}
