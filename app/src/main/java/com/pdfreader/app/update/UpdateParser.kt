package com.pdfreader.app.update

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** One file attached to a GitHub release. */
data class ReleaseAsset(
    val name: String,
    val size: Long,
    /** https://api.github.com/repos/.../releases/assets/ID (works for private repositories with a token). */
    val apiUrl: String,
    /** The public browser_download_url. */
    val downloadUrl: String
)

/**
 * One small update file (a "patch"): turns the APK of build [from] into the APK of the version it is listed in.
 * Same fields as AIy's version.json. [baseSha256] / [baseSize] describe the APK the patch starts from: the phone only
 * uses the patch when its installed app is exactly that file.
 */
data class PatchInfo(
    val from: Long,
    val url: String,
    val sha256: String,
    val size: Long,
    val baseSha256: String,
    val baseSize: Long
)

/**
 * version.json, published as a file of every GitHub release (AIy's format):
 * {versionName, build, apk, sha256, size, minBuild, date, notes, patches: [{from, url, sha256, size, baseSha256, baseSize}]}
 * [build] is this app's versionCode.
 */
data class VersionMeta(
    val versionName: String,
    val build: Long,
    val apk: String,
    val sha256: String,
    val size: Long,
    val minBuild: Long,
    val date: String,
    val notes: String,
    val patches: List<PatchInfo>
) {
    /** The small update file that starts from build [installed], if there is one. */
    fun patchFor(installed: Long): PatchInfo? = patches.firstOrNull { it.from == installed }

    fun toJson(): String {
        val o = JsonObject()
        o.addProperty("versionName", versionName)
        o.addProperty("build", build)
        o.addProperty("apk", apk)
        o.addProperty("sha256", sha256)
        o.addProperty("size", size)
        o.addProperty("minBuild", minBuild)
        o.addProperty("date", date)
        o.addProperty("notes", notes)
        if (patches.isNotEmpty()) {
            val arr = com.google.gson.JsonArray()
            for (p in patches) {
                val po = JsonObject()
                po.addProperty("from", p.from)
                po.addProperty("url", p.url)
                po.addProperty("sha256", p.sha256)
                po.addProperty("size", p.size)
                po.addProperty("baseSha256", p.baseSha256)
                po.addProperty("baseSize", p.baseSize)
                arr.add(po)
            }
            o.add("patches", arr)
        }
        return o.toString()
    }
}

/** A release that holds a newer app, ready to show or install. */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Long,
    val required: Boolean,
    val notes: String,
    val tag: String,
    val pageUrl: String,
    val publishedAt: String,
    val apk: ReleaseAsset,
    val sha256Asset: ReleaseAsset?,
    /** The release's version.json file, when it has one (releases made before small updates do not). */
    val versionJsonAsset: ReleaseAsset? = null,
    /** Every file of the release (the small update files are found here by name). */
    val assets: List<ReleaseAsset> = emptyList(),
    /** The parsed version.json, attached by the repository after it was downloaded. */
    val meta: VersionMeta? = null
)

/** Parsed form of the file name `<App>-<version with underscores>-build<code>.apk`. */
data class ApkName(val app: String, val versionName: String, val versionCode: Long)

/**
 * Pure logic of the updater (no Android classes), so it is unit-tested on the JVM.
 * It reads the JSON that GitHub returns for `releases/latest`.
 */
object UpdateParser {

    /** Put this anywhere in the release notes to make the update required. */
    const val REQUIRED_MARKER = "[required]"

    private const val MAX_NOTES = 4000
    private val APK_NAME = Regex("""^(.+?)-([0-9][0-9A-Za-z_]*)-build([0-9]+)\.apk$""")
    private val SHA256 = Regex("""(?i)(?<![0-9a-f])[0-9a-f]{64}(?![0-9a-f])""")
    private val MARKER = Regex("""(?i)\[required]""")

    /** `Kitaab-1_2_0-build1007.apk` -> app Kitaab, version 1.2.0, code 1007. Null when the name does not fit. */
    fun parseApkName(fileName: String): ApkName? {
        val m = APK_NAME.matchEntire(fileName.trim()) ?: return null
        val code = m.groupValues[3].toLongOrNull() ?: return null
        return ApkName(m.groupValues[1], m.groupValues[2].replace('_', '.'), code)
    }

    fun isRequired(body: String?): Boolean = body != null && MARKER.containsMatchIn(body)

    /** Release notes without the "[required]" marker, trimmed and capped. */
    fun cleanNotes(body: String?): String {
        if (body == null) return ""
        val t = body.replace("\r\n", "\n").replace(MARKER, "").trim()
        return if (t.length > MAX_NOTES) t.substring(0, MAX_NOTES).trimEnd() + "\u2026" else t
    }

    /** First 64-hex-digit word in the text (the format of `sha256sum` and of a bare hash), lower case. */
    fun parseSha256(text: String?): String? =
        if (text == null) null else SHA256.find(text)?.value?.lowercase()

    /**
     * Reads the JSON of one release. Returns null for drafts, pre-releases, broken JSON, or a release that
     * has no `<App>-<version>-build<code>.apk` file. With several APKs the highest build code wins.
     */
    fun parseRelease(json: String?): UpdateInfo? {
        if (json.isNullOrBlank()) return null
        val root = try {
            JsonParser.parseString(json)
        } catch (e: Exception) {
            return null
        }
        if (!root.isJsonObject) return null
        val o = root.asJsonObject
        if (o.bool("draft") || o.bool("prerelease")) return null

        val assets = mutableListOf<ReleaseAsset>()
        val arr = o.get("assets")
        if (arr != null && arr.isJsonArray) {
            for (el in arr.asJsonArray) {
                if (!el.isJsonObject) continue
                val a = el.asJsonObject
                val name = a.str("name")
                if (name.isEmpty()) continue
                assets += ReleaseAsset(name, a.long("size"), a.str("url"), a.str("browser_download_url"))
            }
        }
        var best: Pair<ReleaseAsset, ApkName>? = null
        for (a in assets) {
            if (!a.name.endsWith(".apk")) continue
            val parsed = parseApkName(a.name) ?: continue
            if (best == null || parsed.versionCode > best.second.versionCode) best = a to parsed
        }
        val (apk, apkName) = best ?: return null
        val sha = assets.firstOrNull { it.name == apk.name + ".sha256" }
        val body = o.str("body")
        return UpdateInfo(
            versionName = apkName.versionName,
            versionCode = apkName.versionCode,
            required = isRequired(body),
            notes = cleanNotes(body),
            tag = o.str("tag_name"),
            pageUrl = o.str("html_url"),
            publishedAt = o.str("published_at"),
            apk = apk,
            sha256Asset = sha,
            versionJsonAsset = assets.firstOrNull { it.name == VERSION_JSON },
            assets = assets
        )
    }

    const val VERSION_JSON = "version.json"

    /**
     * Reads version.json. Missing keys fall back to empty values (an older file without "patches" still works);
     * text that is not a JSON object gives null.
     */
    fun parseVersionJson(text: String?): VersionMeta? {
        if (text.isNullOrBlank()) return null
        val root = try {
            JsonParser.parseString(text)
        } catch (e: Exception) {
            return null
        }
        if (!root.isJsonObject) return null
        val o = root.asJsonObject
        val patches = mutableListOf<PatchInfo>()
        val arr = o.get("patches").usable()
        if (arr != null && arr.isJsonArray) {
            for (el in arr.asJsonArray) {
                if (!el.isJsonObject) continue
                val p = el.asJsonObject
                patches += PatchInfo(
                    from = p.long("from"), url = p.str("url"), sha256 = p.str("sha256"), size = p.long("size"),
                    baseSha256 = p.str("baseSha256"), baseSize = p.long("baseSize")
                )
            }
        }
        return VersionMeta(
            versionName = o.str("versionName"), build = o.long("build"), apk = o.str("apk"),
            sha256 = o.str("sha256").lowercase(), size = o.long("size"), minBuild = o.long("minBuild"),
            date = o.str("date"), notes = o.str("notes"), patches = patches
        )
    }

    /**
     * Puts version.json next to the release it belongs to. It is ignored (null meta) when it is for another build,
     * so a wrong file can never steer the update.
     */
    fun withMeta(info: UpdateInfo, meta: VersionMeta?, installedCode: Long): UpdateInfo {
        if (meta == null || meta.build != info.versionCode) return info
        val forced = meta.minBuild > installedCode
        return info.copy(meta = meta, required = info.required || forced)
    }

    /** True when [info] is newer than the installed build. */
    fun isNewer(info: UpdateInfo, installedCode: Long): Boolean = info.versionCode > installedCode

    /**
     * Should the user be told about [info]? A required update is always offered. Otherwise the version the
     * user chose to skip stays hidden; the next newer version is offered again.
     */
    fun shouldOffer(info: UpdateInfo, installedCode: Long, skippedCode: Long): Boolean {
        if (!isNewer(info, installedCode)) return false
        if (info.required) return true
        return info.versionCode != skippedCode
    }

    /** "12.3 MB"-style size text. */
    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 10) "${Math.round(mb)} MB" else String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    // ---- small JSON helpers: missing keys and JSON null never throw ------------------------------------
    private fun JsonElement?.usable(): JsonElement? = if (this == null || this.isJsonNull) null else this

    private fun JsonObject.str(key: String): String {
        val e = get(key).usable() ?: return ""
        return if (e.isJsonPrimitive) e.asString else ""
    }

    private fun JsonObject.bool(key: String): Boolean {
        val e = get(key).usable() ?: return false
        return e.isJsonPrimitive && e.asJsonPrimitive.isBoolean && e.asBoolean
    }

    private fun JsonObject.long(key: String): Long {
        val e = get(key).usable() ?: return 0L
        return if (e.isJsonPrimitive && e.asJsonPrimitive.isNumber) e.asLong else 0L
    }
}
