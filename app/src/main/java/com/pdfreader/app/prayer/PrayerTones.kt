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
 * Short alert tones, kept simple like a phone's message sounds. Ten are built in (original, made for this app, work offline),
 * and any notification sound of the phone itself can be chosen too (that is where a Samsung or other phone's own message tones are).
 * A tone is stored as a key: a built-in name, or "sys:" followed by the phone sound's address.
 */
object PrayerTones {
    class Tone(val key: String, val ar: String, val res: Int) {
        val name: String get() = if (com.pdfreader.app.ui.base.L.isAr()) ar else when (key) {
            "chime" -> "Soft chime"; "glass" -> "Glass"; "bell" -> "Bell"; "crystal" -> "Crystal"; "harp" -> "Harp"; "marimba" -> "Marimba"
            "soft" -> "Gentle"; "triple" -> "Triple tone"; "echo" -> "Echo"; "drop" -> "Drop"; "pop" -> "Pop"; else -> ar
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
        Tone("pop", "نقرة", R.raw.tone_pop)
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
