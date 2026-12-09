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
 * Short alert tones, kept simple like a phone's message sounds. Eighteen are built in (original, made for this app, work offline),
 * and any notification sound of the phone itself can be chosen too (that is where a Samsung or other phone's own message tones are).
 * A tone is stored as a key: a built-in name, or "sys:" followed by the phone sound's address.
 */
object PrayerTones {
    class Tone(val key: String, val ar: String, val res: Int) {
        val name: String get() = if (com.pdfreader.app.ui.base.L.isAr()) ar else when (key) {
            "chime" -> "Soft chime"; "glass" -> "Glass"; "bell" -> "Bell"; "crystal" -> "Crystal"; "harp" -> "Harp"; "marimba" -> "Marimba"
            "soft" -> "Gentle"; "triple" -> "Triple tone"; "echo" -> "Echo"; "drop" -> "Drop"; "pop" -> "Pop"
            "n1" -> "Notification 1"; "n2" -> "Notification 2"; "n3" -> "Notification 3"; "n4" -> "Notification 4"
            "n5" -> "Notification 5"; "n6" -> "Notification 6"; "n7" -> "Notification 7"; else -> ar
        }
    }

    const val SYS = "sys:"

    val all = listOf(
        Tone("chime", "رنين هادئ", R.raw.prayer_chime),
        Tone("glass", "زجاج", R.raw.tone_glass),
        Tone("bell", "جرس", R.raw.tone_bell),
        Tone("crystal", "كريستال", R.raw.tone_crystal),
        Tone("harp", "قيثارة", R.raw.tone_harp),
        Tone("marimba", "ماريمبا", R.raw.tone_marimba),
        Tone("soft", "ناعم", R.raw.tone_soft),
        Tone("triple", "ثلاث نغمات", R.raw.tone_triple),
        Tone("echo", "صدى", R.raw.tone_echo),
        Tone("drop", "قطرة", R.raw.tone_drop),
        Tone("pop", "نقرة", R.raw.tone_pop),
        Tone("n1", "إشعار ١", R.raw.notif_1),
        Tone("n2", "إشعار ٢", R.raw.notif_2),
        Tone("n3", "إشعار ٣", R.raw.notif_3),
        Tone("n4", "إشعار ٤", R.raw.notif_4),
        Tone("n5", "إشعار ٥", R.raw.notif_5),
        Tone("n6", "إشعار ٦", R.raw.notif_6),
        Tone("n7", "إشعار ٧", R.raw.notif_7)
    )

    private fun builtIn(key: String): Tone = all.firstOrNull { it.key == key } ?: all[0]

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

    /** A sound is fixed when its channel is created, so every tone gets its own channel. Returns the channel id. */
    fun ensureChannel(ctx: Context, key: String, title: String): String {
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

    /** Removes the channels of tones that are no longer chosen, so the phone's settings stay tidy. */
    fun cleanChannels(ctx: Context, keep: Set<String>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val keepIds = keep.map { channelId(it) }.toSet()
        for (c in nm.notificationChannels) if (c.id.startsWith(PREFIX) && c.id !in keepIds) nm.deleteNotificationChannel(c.id)
    }

    private var preview: MediaPlayer? = null

    /** Plays a tone once so it can be heard before it is chosen. */
    fun preview(ctx: Context, key: String) {
        stopPreview()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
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

    fun stopPreview() {
        runCatching { preview?.stop() }; runCatching { preview?.release() }; preview = null
    }
}
