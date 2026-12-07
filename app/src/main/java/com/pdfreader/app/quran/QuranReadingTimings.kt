package com.pdfreader.app.quran

import com.google.gson.JsonParser

/**
 * A reciter of a non-Hafs reading. Their recordings are one MP3 per surah (mp3quran.net, quranicaudio.com, way2quran.com);
 * an ayah is played as a slice of its surah file, using the verse timings of QUD Technologies - Quranic Universal Audio
 * (the timings are downloaded from QUA's release, never bundled: its licence does not allow republishing them).
 */
class ReadingReciter(val id: String, val reading: String, val name: String, val slug: String, val urlPattern: String) {
    fun chapterUrl(surah: Int) = urlPattern.format(surah)
    val zipUrl get() = "https://github.com/QUD-Technologies/quranic-universal-audio/releases/download/${ReadingReciters.RELEASE}/$slug.zip"
    /** Id used in a [QuranAudio.Plan] so the player service knows this is a reading reciter. */
    val planId get() = ReadingReciters.PREFIX + id
}

object ReadingReciters {
    const val RELEASE = "v5.1.0"
    const val PREFIX = "rd:"
    val all = listOf(
        ReadingReciter("warsh_yassin", "warsh", "ياسين الجزائري", "yassin_al_jazaery_warsh_mp3quran", "https://cdn.mp3quran.net/audio/yassen-jazairi/r1/%03d.mp3"),
        ReadingReciter("warsh_qazabri", "warsh", "عمر القزابري", "omar_al_qazabri_warsh_mp3quran", "https://cdn.mp3quran.net/audio/omar-kazabri/r1/%03d.mp3"),
        ReadingReciter("warsh_abdulbasit", "warsh", "عبد الباسط عبد الصمد", "abdulbasit_abdulsamad_warsh_qdc", "https://download.quranicaudio.com/quran/abdulbaset_warsh/%03d.mp3"),
        ReadingReciter("warsh_saber", "warsh", "صابر عبد الحكم", "saber_abdulhakam_warsh_way2quran", "https://media.way2quran.com/saber-abdel-hakam/warsh-an-nafi/%03d.mp3"),
        ReadingReciter("qalun_walid", "qalun", "وليد النائحي", "walid_al_naihi_qalon_mp3quran", "https://cdn.mp3quran.net/audio/waleed-naehi/r1/%03d.mp3"),
        ReadingReciter("qalun_saber", "qalun", "صابر عبد الحكم", "saber_abdulhakam_qalon_way2quran", "https://media.way2quran.com/saber-abdel-hakam/qalun-an-nafi/%03d.mp3"),
        ReadingReciter("shubah_saber", "shubah", "صابر عبد الحكم", "saber_abdulhakam_shubah_way2quran", "https://media.way2quran.com/saber-abdel-hakam/shubah-an-asim/%03d.mp3")
    )
    fun forReading(reading: String) = all.filter { it.reading == reading }
    fun byId(id: String?) = all.firstOrNull { it.id == id?.removePrefix(PREFIX) }
}

/** Start/end (ms inside the surah file) of every ayah of one reciter, in the reading's own numbering, and of the basmala said before a surah. */
class VerseTimings(val verses: Map<Int, LongArray>, val basmala: Map<Int, LongArray>) {
    companion object { fun key(surah: Int, ayah: Int) = surah * 1000 + ayah }
}

/** Pure parsing of the two QUA files (kept apart from the network and from Android so it is unit-tested). */
object ReadingTimingsParser {
    fun parse(verseJson: String, specialsJson: String?): VerseTimings {
        val v = HashMap<Int, LongArray>()
        for (row in JsonParser.parseString(verseJson).asJsonObject.getAsJsonArray("rows")) {
            val a = row.asJsonArray
            if (a.size() > 3 && !a[3].asBoolean) continue                       // only the canonical take of each ayah
            val ref = a[0].asString.split(':')
            v.putIfAbsent(VerseTimings.key(ref[0].toInt(), ref[1].toInt()), longArrayOf(a[1].asLong, a[2].asLong))
        }
        val b = HashMap<Int, LongArray>()
        if (specialsJson != null) {
            val ch = JsonParser.parseString(specialsJson).asJsonObject.getAsJsonObject("chapters")
            if (ch != null) for ((k, e) in ch.entrySet()) {
                val bs = e.asJsonObject.getAsJsonObject("basmala") ?: continue
                if (bs.has("start_ms") && bs.has("end_ms") && (!bs.has("same_voice") || bs.get("same_voice").asBoolean))
                    b[k.toInt()] = longArrayOf(bs.get("start_ms").asLong, bs.get("end_ms").asLong)
            }
        }
        return VerseTimings(v, b)
    }
}
