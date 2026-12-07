package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.google.gson.JsonParser
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

object ReadingAudio {

    private val cache = HashMap<String, VerseTimings>()

    private fun dir(ctx: Context) = File(ctx.filesDir, "quran_timings").also { it.mkdirs() }
    private fun file(ctx: Context, r: ReadingReciter) = File(dir(ctx), "${r.slug}.json")

    fun hasTimings(ctx: Context, r: ReadingReciter) = file(ctx, r).let { it.exists() && it.length() > 1000 }

    /**
     * Downloads the verse timings of [r] (about 0.6 MB zip) and keeps the small part the app needs. Blocking: call off the main thread.
     * Returns true when the timings are on the phone afterwards.
     */
    fun downloadTimings(ctx: Context, r: ReadingReciter): Boolean {
        try {
            val con = (URL(r.zipUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Booky")
            }
            if (con.responseCode != 200) return false
            var verses: String? = null
            var specials: String? = null
            ZipInputStream(con.inputStream.buffered()).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    when (e.name.substringAfterLast('/')) {
                        "verse_timestamps.json.gz" -> verses = GZIPInputStream(zin.readBytes().inputStream()).readBytes().toString(Charsets.UTF_8)
                        "specials.json" -> specials = zin.readBytes().toString(Charsets.UTF_8)
                    }
                }
            }
            val v = verses ?: return false
            val t = ReadingTimingsParser.parse(v, specials)
            if (t.verses.size < 6000) return false
            write(ctx, r, t)
            synchronized(cache) { cache[r.slug] = t }
            return true
        } catch (e: Exception) {
            return false
        }
    }

    fun load(ctx: Context, r: ReadingReciter): VerseTimings? = synchronized(cache) {
        cache[r.slug] ?: runCatching {
            val o = JsonParser.parseString(file(ctx, r).readText(Charsets.UTF_8)).asJsonObject
            val v = HashMap<Int, LongArray>(); val b = HashMap<Int, LongArray>()
            for ((k, a) in o.getAsJsonObject("v").entrySet()) { val ar = a.asJsonArray; v[k.toInt()] = longArrayOf(ar[0].asLong, ar[1].asLong) }
            for ((k, a) in o.getAsJsonObject("b").entrySet()) { val ar = a.asJsonArray; b[k.toInt()] = longArrayOf(ar[0].asLong, ar[1].asLong) }
            VerseTimings(v, b)
        }.getOrNull()?.also { cache[r.slug] = it }
    }

    fun delete(ctx: Context) { dir(ctx).listFiles()?.forEach { it.delete() }; synchronized(cache) { cache.clear() } }

    private fun write(ctx: Context, r: ReadingReciter, t: VerseTimings) {
        val sb = StringBuilder(t.verses.size * 24)
        sb.append("{\"v\":{")
        var first = true
        for ((k, a) in t.verses) { if (!first) sb.append(','); first = false; sb.append('"').append(k).append("\":[").append(a[0]).append(',').append(a[1]).append(']') }
        sb.append("},\"b\":{")
        first = true
        for ((k, a) in t.basmala) { if (!first) sb.append(','); first = false; sb.append('"').append(k).append("\":[").append(a[0]).append(',').append(a[1]).append(']') }
        sb.append("}}")
        val tmp = File(dir(ctx), "${r.slug}.tmp")
        tmp.writeText(sb.toString(), Charsets.UTF_8)
        tmp.renameTo(file(ctx, r))
    }

    /**
     * Media items for a plan in Hafs numbering (the reader's own), played as slices of the reciter's surah files.
     * mediaId stays "g:<hafs ayah>" (and "b:" for a basmala), so the reader and the player service work as for Hafs.
     */
    fun items(ctx: Context, plan: QuranAudio.Plan): List<MediaItem> {
        val rr = ReadingReciters.byId(plan.reciter) ?: return emptyList()
        val rd = QuranData.reading(ctx, rr.reading)
        val t = load(ctx, rr) ?: return emptyList()
        val idx = QuranData.index(ctx)
        val out = ArrayList<MediaItem>()
        val e0 = rd.fromHafs(plan.from); val e1 = rd.lastEntryOfHafs(plan.to).coerceAtLeast(e0)
        for (e in e0..e1) {
            val s = rd.surahOf(e); val a = rd.ayahNumber(e)
            val g = rd.toHafs(e)
            val name = idx.surahs[s - 1].name
            val url = rr.chapterUrl(s)
            if (a == 0) {                                   // the unnumbered basmala of Al-Fatiha
                t.basmala[1]?.let { out += clip(url, "g:$g", L.t("$name — Basmala", "$name — البسملة"), rr, it) }
                continue
            }
            if (a == 1 && QuranData.hasBasmalaHeader(s)) t.basmala[s]?.let { out += clip(url, "b:$g", L.t("$name — Basmala", "$name — البسملة"), rr, it) }
            val span = t.verses[VerseTimings.key(s, a)] ?: continue
            val title = L.t("$name — Ayah $a", "$name — آية ${QuranIndex.toArabicDigits(a)}")
            repeat(plan.ayahRepeat.coerceIn(1, 50)) { out += clip(url, "g:$g", title, rr, span) }
        }
        return out
    }

    private fun clip(url: String, id: String, title: String, r: ReadingReciter, span: LongArray) = MediaItem.Builder()
        .setUri(url).setMediaId(id).setCustomCacheKey(url)
        .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(span[0]).setEndPositionMs(span[1]).build())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(r.name).setAlbumTitle(L.t("The Holy Quran", "القرآن الكريم")).build())
        .build()
}
