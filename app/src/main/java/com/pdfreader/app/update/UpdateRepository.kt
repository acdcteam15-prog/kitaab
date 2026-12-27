package com.pdfreader.app.update

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import com.pdfreader.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

sealed class CheckResult {
    /** No GitHub repository is built into this app (a local build). */
    object NotConfigured : CheckResult()
    object UpToDate : CheckResult()
    data class Available(val info: UpdateInfo) : CheckResult()
    data class Failed(val message: String) : CheckResult()
}


/** Check, download and verify. Talks to the GitHub API with plain HttpURLConnection (no extra libraries). */
class UpdateRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = UpdatePrefs(appContext)

    /** The GitHub repository whose releases are read: the one the person set on the update page, else the build's own. */
    val repo: String get() = prefs.repoOverride.ifEmpty { BuildConfig.UPDATE_REPO }
    val isConfigured: Boolean get() = repo.contains('/')
    val releasesPageUrl: String get() = "https://github.com/$repo/releases"

    fun installedCode(): Long = try {
        PackageInfoCompat.getLongVersionCode(appContext.packageManager.getPackageInfo(appContext.packageName, 0))
    } catch (e: Exception) { 0L }

    fun installedName(): String = try {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: ""
    } catch (e: Exception) { "" }

    /** The release saved by the last successful check, if any. */
    fun cachedUpdate(): UpdateInfo? {
        val info = UpdateParser.parseRelease(prefs.cachedReleaseJson) ?: return null
        return UpdateParser.withMeta(info, UpdateParser.parseVersionJson(prefs.cachedVersionJson), installedCode())
    }

    /** What the Home banner and the notification should show right now (null = nothing). */
    fun pendingOffer(): UpdateInfo? {
        val info = cachedUpdate() ?: return null
        return if (UpdateParser.shouldOffer(info, installedCode(), prefs.skippedCode)) info else null
    }

    /** If the app was updated since it last ran, returns the new version name once. */
    fun consumeUpdatedVersionName(): String? {
        val now = installedCode()
        val before = prefs.lastRunCode
        prefs.lastRunCode = now
        // Just updated: the downloaded APK, its parts and the patch are not needed any more.
        if (before in 1 until now) runCatching { cleanup() }
        return if (before in 1 until now) installedName() else null
    }

    suspend fun check(): CheckResult = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext CheckResult.NotConfigured
        try {
            val json = readText("https://api.github.com/repos/$repo/releases/latest", json = true)
            prefs.lastCheckAt = System.currentTimeMillis()
            val info = UpdateParser.parseRelease(json)
            if (info == null) {
                // A release without a matching APK (or a pre-release) means "nothing new".
                prefs.cachedReleaseJson = ""
                return@withContext CheckResult.UpToDate
            }
            prefs.cachedReleaseJson = json
            // version.json (small update files, checksums). A release without it, or a failed download of it, simply
            // means "whole APK": the update still works the old way.
            var withMeta = info
            var versionText = ""
            val vAsset = info.versionJsonAsset
            if (vAsset != null) {
                try {
                    versionText = readText(assetUrl(vAsset), json = false)
                    withMeta = UpdateParser.withMeta(info, UpdateParser.parseVersionJson(versionText), installedCode())
                } catch (e: Exception) {
                    versionText = ""
                    Log.w("Booky-Updater", "version.json not used: ${e.message}")
                }
            }
            prefs.cachedVersionJson = versionText
            if (UpdateParser.isNewer(withMeta, installedCode())) CheckResult.Available(withMeta) else CheckResult.UpToDate
        } catch (e: UpdateException) {
            CheckResult.Failed(e.message ?: L.t("Update check failed", "فشل التحقق من التحديث"))
        } catch (e: Exception) {
            CheckResult.Failed(L.t("Could not reach GitHub (${e.javaClass.simpleName}). Check your internet connection.", "تعذّر الوصول إلى GitHub (${e.javaClass.simpleName}). تحقق من اتصال الإنترنت."))
        }
    }

    /**
     * What to fetch for [info]: checksum and size from version.json (or, for a release made before small updates, from
     * its .sha256 file), and the small update file when it can be used for the installed build.
     */
    fun buildPlan(info: UpdateInfo, patchAllowed: Boolean = true): FetchPlan {
        val meta = info.meta
        val sha = meta?.sha256?.takeIf { it.isNotEmpty() } ?: loadExpectedSha(info)
        val size = meta?.size?.takeIf { it > 0 } ?: info.apk.size
        val patch = if (patchAllowed) UpdateFlow.usablePatch(meta, installedCode()) else null
        val patchUrl = patch?.let { p ->
            val name = p.url.substringAfterLast('/').substringBefore('?')
            info.assets.firstOrNull { it.name == name }?.let { assetUrl(it) } ?: p.url
        } ?: ""
        return FetchPlan(assetUrl(info.apk), sha, size, patch, patchUrl)
    }

    /** What will be downloaded for [info]: the small update file when there is one, else the whole app (bytes). */
    fun downloadSize(info: UpdateInfo, patchAllowed: Boolean = true): Long =
        (if (patchAllowed) UpdateFlow.usablePatch(info.meta, installedCode())?.size else null)
            ?: info.meta?.size?.takeIf { it > 0 } ?: info.apk.size

    /** The APK of the running app (the base of a small update), or null when it is split or cannot be read. */
    fun installedApk(): File? {
        val ai = appContext.applicationInfo
        if (!ai.splitSourceDirs.isNullOrEmpty()) return null
        return File(ai.sourceDir).takeIf { it.isFile }
    }

    /** Link of a file attached to the "guides" release (the PDF guides of the azkar section), or null when it is not there. */
    suspend fun guideUrl(name: String): String? = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext null
        try {
            val json = readText("https://api.github.com/repos/$repo/releases/tags/guides", json = true)
            val arr = org.json.JSONObject(json).getJSONArray("assets")
            var found: String? = null
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                if (a.optString("name") == name) {
                    found = if (prefs.token.isNotEmpty()) a.optString("url") else a.optString("browser_download_url")
                    break
                }
            }
            found
        } catch (e: Exception) { null }
    }

    /** A downloader with resume, for the guides. */
    fun newNet(): UpdateNet = HttpUpdateNet({ prefs.token })

    /** Where finished and partial downloads live. Not the cache folder: Android may empty that during a download. */
    fun updatesDir(): File = File(appContext.filesDir, "updates").apply { mkdirs() }

    fun newFlow(info: UpdateInfo, log: (String) -> Unit): UpdateFlow = UpdateFlow(
        net = HttpUpdateNet({ prefs.token }),
        dir = updatesDir(),
        installedApk = installedApk(),
        checkPackage = { f -> verifyPackageFile(f, info.versionCode) },
        log = log
    )

    /** True when the verified APK of this exact build is already on the phone. */
    fun hasDownloaded(info: UpdateInfo): Boolean {
        val f = File(updatesDir(), UpdateFlow.APK_NAME)
        return f.isFile && f.length() > 0 && prefs.predownloadedCode == info.versionCode
    }

    /** Removes downloaded files that are not needed any more (an older APK, parts, patches). */
    fun cleanup() {
        updatesDir().listFiles()?.forEach { runCatching { it.delete() } }
        runCatching { File(appContext.cacheDir, "updates").deleteRecursively() } // where 1.4.0 and older kept it
    }

    // ---- verification ------------------------------------------------------------------------------
    private fun loadExpectedSha(info: UpdateInfo): String {
        val asset = info.sha256Asset
            ?: throw UpdateException(L.t("This release has no checksum file (.sha256), so the update was not installed.", "هذا الإصدار بلا ملف بصمة (.sha256) فلم يُثبَّت التحديث."))
        val text = readText(assetUrl(asset), json = false)
        return UpdateParser.parseSha256(text)
            ?: throw UpdateException(L.t("The checksum file of this release is not valid.", "ملف البصمة لهذا الإصدار غير صالح."))
    }

    /** Package name and build of a finished APK: it must be this app, and the build the release says. */
    fun verifyPackageFile(file: File, expected: Long) {
        val pm = appContext.packageManager
        @Suppress("DEPRECATION")
        val archive = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getPackageArchiveInfo(file.path, 0)
        }
        val pi = archive ?: throw UpdateException(L.t("The downloaded file is not a valid app package.", "الملف الذي تم تنزيله ليس حزمة تطبيق صالحة."))
        if (pi.packageName != appContext.packageName) {
            throw UpdateException(L.t("The downloaded file belongs to a different app (${pi.packageName}).", "الملف المنزَّل يخص تطبيقًا آخر (${pi.packageName})."))
        }
        val code = PackageInfoCompat.getLongVersionCode(pi)
        if (expected > 0 && code != expected) {
            throw UpdateException(L.t("The downloaded file has build $code but the release says $expected.", "الملف المنزَّل إصداره $code بينما المنشور $expected."))
        }
    }

    // ---- HTTP --------------------------------------------------------------------------------------
    /** A private repository needs the API asset URL plus the token; a public one can use the plain link. */
    private fun assetUrl(a: ReleaseAsset): String =
        if (prefs.token.isNotEmpty() && a.apiUrl.isNotEmpty()) a.apiUrl else a.downloadUrl

    private fun readText(url: String, json: Boolean): String {
        var text = ""
        openStream(url, json) { text = it.readBytes().toString(Charsets.UTF_8) }
        return text
    }

    /**
     * Opens [url] and hands the body to [consume]. Redirects are followed by hand so the GitHub token is never
     * sent to another host (GitHub redirects downloads to a signed storage URL that rejects it).
     */
    private fun openStream(url: String, json: Boolean = false, consume: (java.io.InputStream) -> Unit) {
        var current = url
        val startHost = URL(url).host
        var hops = 0
        while (true) {
            if (!current.startsWith("https://")) throw UpdateException(L.t("The update address is not https.", "عنوان التحديث ليس https."))
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("User-Agent", "Booky-Updater")
                conn.setRequestProperty("Accept", if (json) "application/vnd.github+json" else "application/octet-stream")
                if (json) conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                val sameHost = URL(current).host == startHost
                if (prefs.token.isNotEmpty() && sameHost) {
                    conn.setRequestProperty("Authorization", "Bearer ${prefs.token}")
                }
                val code = conn.responseCode
                when {
                    code in listOf(301, 302, 303, 307, 308) -> {
                        val loc = conn.getHeaderField("Location") ?: throw UpdateException(L.t("Bad redirect from GitHub.", "إعادة توجيه غير صالحة من GitHub."))
                        if (++hops > 6) throw UpdateException(L.t("Too many redirects.", "إعادة توجيه كثيرة جدًا."))
                        current = URL(URL(current), loc).toString()
                    }
                    code == 200 -> {
                        conn.inputStream.use { consume(it) }
                        return
                    }
                    code == 404 -> throw UpdateException(
                        if (prefs.token.isEmpty())
                            L.t("No release found. If the repository is private, add a GitHub token below.", "لم يتم العثور على إصدار. إذا كان المستودع خاصًا فأضف رمز GitHub بالأسفل.")
                        else L.t("No release found (or the token cannot read this repository).", "لم يتم العثور على إصدار (أو أن الرمز لا يستطيع قراءة المستودع).")
                    )
                    code == 401 -> throw UpdateException(L.t("GitHub refused the token. Check it and try again.", "رفض GitHub الرمز. تحقق منه وأعد المحاولة."))
                    code == 403 || code == 429 -> throw UpdateException(L.t("GitHub is limiting requests right now. Try again in a while.", "يحدّ GitHub الطلبات حاليًا. أعد المحاولة بعد قليل."))
                    else -> throw UpdateException(L.t("GitHub answered with error $code.", "ردّ GitHub بالخطأ $code."))
                }
            } finally {
                conn.disconnect()
            }
        }
    }
}
