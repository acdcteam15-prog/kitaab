package com.pdfreader.app.quran

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** One reciter on everyayah.com (one mp3 per ayah: <folder>/SSSAAA.mp3). */
data class Reciter(val id: String, val name: String, val folder: String)

object Reciters {
    val all = listOf(
        Reciter("alafasy", "مشاري العفاسي", "Alafasy_128kbps"),
        Reciter("husary", "محمود خليل الحصري", "Husary_128kbps"),
        Reciter("husary_m", "الحصري (المعلم)", "Husary_Muallim_128kbps"),
        Reciter("minshawi", "محمد صديق المنشاوي (مرتل)", "Minshawy_Murattal_128kbps"),
        Reciter("abdulbasit", "عبد الباسط عبد الصمد (مرتل)", "Abdul_Basit_Murattal_192kbps"),
        Reciter("sudais", "عبد الرحمن السديس", "Abdurrahmaan_As-Sudais_192kbps"),
        Reciter("shuraim", "سعود الشريم", "Saood_ash-Shuraym_128kbps"),
        Reciter("maher", "ماهر المعيقلي", "Maher_AlMuaiqly_64kbps"),
        Reciter("dossary", "ياسر الدوسري", "Yasser_Ad-Dussary_128kbps"),
        Reciter("ghamadi", "سعد الغامدي", "Ghamadi_40kbps")
    )
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: all.first()

    fun url(r: Reciter, surah: Int, ayah: Int) =
        "https://everyayah.com/data/${r.folder}/%03d%03d.mp3".format(java.util.Locale.ROOT, surah, ayah)
}

/**
 * Everything played is kept in a private cache (filesDir/quran_audio), so an ayah heard once — or a surah
 * downloaded with [downloadSurah] — plays again without internet. Nothing is ever evicted automatically;
 * the user can clear it from the Quran menu. One cache per process (SimpleCache allows only one).
 */
@OptIn(UnstableApi::class)
object QuranAudio {

    @Volatile private var cache: SimpleCache? = null

    fun cache(ctx: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(File(ctx.applicationContext.filesDir, "quran_audio"), NoOpCacheEvictor(),
            StandaloneDatabaseProvider(ctx.applicationContext)).also { cache = it }
    }

    fun dataSourceFactory(ctx: Context): CacheDataSource.Factory {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Booky")
            .setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
            .setAllowCrossProtocolRedirects(true)
        return CacheDataSource.Factory()
            .setCache(cache(ctx))
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(ctx.applicationContext, http))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun cachedBytes(ctx: Context): Long = runCatching { cache(ctx).cacheSpace }.getOrDefault(0L)

    fun isCached(ctx: Context, url: String): Boolean = runCatching {
        val c = cache(ctx)
        // the whole ayah, not only its beginning: one that was cut off is downloaded to its end
        val length = androidx.media3.datasource.cache.ContentMetadata.getContentLength(c.getContentMetadata(url))
        if (length > 0) c.isCached(url, 0, length) else c.isCached(url, 0, 1)
    }.getOrDefault(false)

    /** Downloads every ayah of [surah] (blocking; call off the main thread). Reports (done, total). */
    fun downloadSurah(ctx: Context, reciter: Reciter, surah: Int, ayahCount: Int, cancelled: () -> Boolean,
                      progress: (Int, Int) -> Unit): Int {
        val src = dataSourceFactory(ctx).createDataSource()
        var failed = 0
        val urls = buildList {
            if (QuranData.hasBasmalaHeader(surah)) add(Reciters.url(reciter, 1, 1))
            for (a in 1..ayahCount) add(Reciters.url(reciter, surah, a))
        }
        for ((i, u) in urls.withIndex()) {
            if (cancelled()) break
            if (!isCached(ctx, u)) runCatching {
                CacheWriter(src, DataSpec.Builder().setUri(Uri.parse(u)).setKey(u).build(), null, null).cache()
            }.onFailure { failed++ }
            progress(i + 1, urls.size)
        }
        return failed
    }

    fun clear(ctx: Context) = runCatching {
        val c = cache(ctx); for (k in c.keys.toList()) c.removeResource(k)
    }

    // ── Playlists ──────────────────────────────────────────────────────────────

    /** What to play: ayat [from]..[to] (global, inclusive), each ayah [ayahRepeat] times, the whole range [rangeRepeat] times (0 = forever). */
    data class Plan(val from: Int, val to: Int, val ayahRepeat: Int = 1, val rangeRepeat: Int = 1, val reciter: String = "")

    /**
     * Builds the media items. mediaId = "g:<global>" for an ayah, "b:<global>" for the basmala said before
     * the first ayah of a surah (taken from Al-Fatiha 1 of the same reciter, as the reciters themselves do).
     */
    fun items(ctx: Context, plan: Plan): List<MediaItem> {
        if (plan.reciter.startsWith(ReadingReciters.PREFIX)) return ReadingAudio.items(ctx, plan)
        val idx = QuranData.index(ctx)
        val r = Reciters.byId(plan.reciter)
        val out = ArrayList<MediaItem>()
        for (g in plan.from..plan.to) {
            val s = idx.surahOf(g); val a = g - s.start + 1
            if (a == 1 && QuranData.hasBasmalaHeader(s.number)) out += item(Reciters.url(r, 1, 1), "b:$g", L.t("${s.name} — Basmala", "${s.name} — البسملة"), r)
            val title = L.t("${s.name} — Ayah $a", "${s.name} — آية ${QuranIndex.toArabicDigits(a)}")
            repeat(plan.ayahRepeat.coerceIn(1, 50)) { out += item(Reciters.url(r, s.number, a), "g:$g", title, r) }
        }
        return out
    }

    private fun item(url: String, id: String, title: String, r: Reciter) = MediaItem.Builder()
        .setUri(url).setMediaId(id).setCustomCacheKey(url)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(r.name).setAlbumTitle(L.t("The Holy Quran", "القرآن الكريم")).build())
        .build()

    /** Global ayah index from a mediaId ("g:12" or "b:12"), or -1. */
    fun globalOf(mediaId: String?): Int = mediaId?.substringAfter(':', "")?.toIntOrNull() ?: -1

    /** Next (1) or previous (-1) ayah, jumping over repeats of the same ayah. */
    fun skip(c: androidx.media3.common.Player, dir: Int) {
        val cur = c.currentMediaItem?.mediaId
        var i = c.currentMediaItemIndex
        if (dir > 0) { while (i < c.mediaItemCount - 1 && c.getMediaItemAt(i).mediaId == cur) i++ }
        else {
            while (i > 0 && c.getMediaItemAt(i).mediaId == cur) i--
            val prev = c.getMediaItemAt(i).mediaId
            while (i > 0 && c.getMediaItemAt(i - 1).mediaId == prev) i--
        }
        if (c.playbackState == androidx.media3.common.Player.STATE_IDLE) c.prepare()
        c.seekTo(i, 0); c.play()
    }
}
