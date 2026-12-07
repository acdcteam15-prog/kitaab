package com.pdfreader.app.update

import com.pdfreader.app.ui.base.L

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** A plain-language reason why an update could not be fetched or checked. */
open class UpdateException(message: String) : IOException(message)

/** The update was paused or stopped by the person: the part file stays and the download continues later. */
class UpdateCancelled : IOException("Cancelled")

/** The server answered with an HTTP error (404, 403, ...). A broken line is a plain [IOException] instead. */
class HttpStatusException(val code: Int, message: String) : UpdateException(message)

/** Tells a blocking download to stop. [onCancel] lets the download close its connection at once. */
class CancelToken {
    @Volatile var isCancelled = false
        private set
    @Volatile private var hook: (() -> Unit)? = null

    fun cancel() {
        isCancelled = true
        runCatching { hook?.invoke() }
    }

    fun setHook(h: (() -> Unit)?) {
        hook = h
        if (isCancelled) runCatching { h?.invoke() }
    }

    fun check() {
        if (isCancelled) throw UpdateCancelled()
    }
}

/** The network part of an update, so the logic below can be tested without a network. */
interface UpdateNet {
    /**
     * Downloads [url] into [target]. A part of the file that is already on the phone is continued (HTTP Range) and the
     * file only gets its final name when it is complete. [onProgress] gets the bytes of the file that are there so far.
     * Throws [UpdateCancelled] when [cancel] is cancelled, [HttpStatusException] for an HTTP error and a plain
     * [IOException] when the line breaks (the part stays).
     */
    fun download(url: String, target: File, cancel: CancelToken, onProgress: (done: Long) -> Unit)
}

/** What to fetch for one update, worked out from the release (see UpdateRepository.buildPlan). */
data class FetchPlan(
    val apkUrl: String,
    val apkSha256: String,
    val apkSize: Long,
    /** The small update file to try first, or null (then the whole APK is downloaded). */
    val patch: PatchInfo? = null,
    /** Where the patch can be downloaded from (the release asset, with the token for a private repository). */
    val patchUrl: String = ""
)

enum class FetchStage { PATCH, APPLYING, WHOLE }

/** The finished, checked APK and how it was made. */
data class FetchResult(val file: File, val viaPatch: Boolean)

/**
 * Gets one verified APK: the small update file first (when there is one for the installed build and the installed APK is
 * exactly the file it starts from), the whole APK otherwise or when anything about the patch is wrong. A file is only
 * returned after its size and SHA-256 (and, through [checkPackage], its package and build) were checked: an unchecked
 * file is never handed out. This follows AIy's updater (lib/state/updater.dart, _viaPatch and startDownload).
 */
class UpdateFlow(
    private val net: UpdateNet,
    private val dir: File,
    /** The APK of the running app, or null when it cannot be read (then no patch is used). */
    private val installedApk: File?,
    /** Extra check of a finished APK (package name and build number); throws when it is wrong. */
    private val checkPackage: (File) -> Unit = {},
    private val log: (String) -> Unit = {}
) {
    companion object {
        const val APK_NAME = "Booky.apk"

        /** A patch only pays off when it is clearly smaller than the whole APK (AIy: under 80%). */
        const val MAX_PATCH_SHARE = 0.8

        fun sha256Of(file: File): String {
            val d = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    d.update(buf, 0, n)
                }
            }
            return d.digest().joinToString("") { "%02x".format(it) }
        }

        /** The patch of [meta] for the installed build, only when it can be used (AIy: _usablePatch). */
        fun usablePatch(meta: VersionMeta?, installedBuild: Long): PatchInfo? {
            if (meta == null || meta.sha256.isEmpty()) return null
            val p = meta.patchFor(installedBuild) ?: return null
            if (p.size <= 0 || p.sha256.isEmpty() || p.baseSha256.isEmpty() || !p.url.startsWith("https://")) return null
            if (meta.size > 0 && p.size >= meta.size * MAX_PATCH_SHARE) return null
            return p
        }
    }

    val finalApk: File get() = File(dir, APK_NAME)

    /** The file is there with the right size and SHA-256 (and the right package, build). */
    fun isGood(f: File, plan: FetchPlan, withPackage: Boolean = true): Boolean = try {
        if (!f.isFile) false
        else if (plan.apkSize > 0 && f.length() != plan.apkSize) false
        else if (plan.apkSha256.isNotEmpty() && !sha256Of(f).equals(plan.apkSha256, ignoreCase = true)) false
        else {
            if (withPackage) checkPackage(f)
            true
        }
    } catch (e: Exception) {
        log("check failed: ${e.message}")
        false
    }

    fun fetch(
        plan: FetchPlan,
        cancel: CancelToken,
        onStage: (FetchStage) -> Unit = {},
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ): FetchResult {
        dir.mkdirs()
        val out = finalApk
        // Finished earlier (for example before the app was closed)?
        if (out.exists()) {
            if (isGood(out, plan)) return FetchResult(out, false)
            out.delete()
        }
        if (plan.patch != null) {
            try {
                if (viaPatch(plan, plan.patch, out, cancel, onStage, onProgress)) return FetchResult(out, true)
            } catch (e: UpdateCancelled) {
                throw e
            } catch (e: HttpStatusException) {
                log("update patch: ${e.message}; downloading the whole app instead")
            } catch (e: DeltaException) {
                log("update patch: ${e.message}; downloading the whole app instead")
            }
            // A line that broke (plain IOException) is not caught: the part stays and the download continues later.
        }
        onStage(FetchStage.WHOLE)
        net.download(plan.apkUrl, out, cancel) { done -> onProgress(done, plan.apkSize) }
        if (!isGood(out, plan)) {
            out.delete()
            throw UpdateException(L.t("The downloaded file is damaged (checksum mismatch). Try again.", "الملف الذي تم تنزيله تالف (اختلاف في البصمة). أعد المحاولة."))
        }
        return FetchResult(out, false)
    }

    /** False = not possible (the caller downloads the whole app). Never leaves an unchecked file behind. */
    private fun viaPatch(
        plan: FetchPlan, p: PatchInfo, out: File, cancel: CancelToken,
        onStage: (FetchStage) -> Unit, onProgress: (Long, Long) -> Unit
    ): Boolean {
        val base = installedApk
        if (base == null || !base.isFile ||
            (p.baseSize > 0 && base.length() != p.baseSize) ||
            !sha256Of(base).equals(p.baseSha256, ignoreCase = true)
        ) {
            log("update patch: the installed app is not the file the patch starts from (build ${p.from})")
            return false
        }
        onStage(FetchStage.PATCH)
        val pf = File(dir, APK_NAME + ".patch")
        if (pf.exists() && !patchIsGood(pf, p)) pf.delete()
        if (!pf.exists()) {
            net.download(plan.patchUrl.ifEmpty { p.url }, pf, cancel) { done -> onProgress(done, p.size) }
            if (!patchIsGood(pf, p)) {
                log("update patch: the downloaded patch does not match its checksum")
                pf.delete()
                return false
            }
        }
        cancel.check()
        onStage(FetchStage.APPLYING)
        val tmp = File(dir, APK_NAME + ".new")
        tmp.delete()
        try {
            Delta.apply(base, pf, tmp)
        } catch (e: Exception) {
            tmp.delete()
            if (e is DeltaException) {
                log("update patch: ${e.message}")
                pf.delete()
                return false
            }
            throw e
        }
        if (!isGood(tmp, plan)) {
            log("update patch: the rebuilt app does not match version.json (size or SHA-256)")
            tmp.delete()
            pf.delete()
            return false
        }
        out.delete()
        if (!tmp.renameTo(out)) {
            tmp.delete()
            return false
        }
        pf.delete()
        log("update: built from a ${p.size} byte patch instead of ${plan.apkSize}")
        return true
    }

    private fun patchIsGood(f: File, p: PatchInfo): Boolean =
        f.isFile && (p.size <= 0 || f.length() == p.size) && sha256Of(f).equals(p.sha256, ignoreCase = true)
}
