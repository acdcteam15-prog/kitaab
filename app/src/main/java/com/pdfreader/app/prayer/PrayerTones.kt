package com.pdfreader.app.prayer

import com.pdfreader.app.ui.base.L

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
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
    /** A "loud" channel (suffix _a) plays on the alarm volume, so it is heard on silent and vibrate; the usage of a channel cannot change later. */
    fun channelId(key: String, loud: Boolean = false) = PREFIX + Integer.toHexString(key.hashCode()) + if (loud) "_a" else ""

    /** A sound is fixed when its channel is created, so every tone gets its own channel (and its own loud twin). Returns the channel id. */
    fun ensureChannel(ctx: Context, key: String, title: String, loud: Boolean = false): String {
        val id = channelId(key, loud)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return id
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(id) == null) {
            val attrs = AudioAttributes.Builder().setUsage(if (loud) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            nm.createNotificationChannel(NotificationChannel(id, "$title · ${label(ctx, key)}" + if (loud) L.t(" (also on silent)", " (حتى في الصامت)") else "", NotificationManager.IMPORTANCE_HIGH).apply {
                description = L.t("Short tone", "نغمة قصيرة"); setSound(uri(ctx, key), attrs); enableVibration(true)
                vibrationPattern = longArrayOf(0, 300, 200, 300)
            })
        }
        return id
    }

    /** Removes the channels of tones that are no longer chosen, so the phone's settings stay tidy. */
    fun cleanChannels(ctx: Context, keep: Set<String>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val keepIds = keep.flatMap { listOf(channelId(it), channelId(it, true)) }.toSet()
        for (c in nm.notificationChannels) if (c.id.startsWith(PREFIX) && c.id !in keepIds) nm.deleteNotificationChannel(c.id)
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
