package com.pdfreader.app.update

import com.pdfreader.app.ui.base.L

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

enum class Phase { IDLE, WAITING, DOWNLOADING, APPLYING, PAUSED, READY, ERROR }

/** What the update page and the notification show. [waiting]: "offline" | "mobile" while [phase] is WAITING. */
data class UpdateUiState(
    val phase: Phase = Phase.IDLE,
    val done: Long = 0,
    val total: Long = 0,
    val viaPatch: Boolean = false,
    val waiting: String = "",
    val error: String = "",
    val versionCode: Long = 0
) {
    val percent: Int get() = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
}

/**
 * Runs the update download in the background: one job at a time, kept alive by [UpdateDownloadService] (a foreground
 * service with a notification showing the progress). It resumes where it stopped (HTTP Range) after a lost connection or
 * an app restart, never starts on mobile data unless the person agreed, and only hands out a file that was checked
 * (see [UpdateFlow]). The logic follows AIy's UpdateService (lib/state/updater.dart).
 */
object UpdateEngine {
    private const val TAG = "Booky-Updater"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Mutex() // one fetch at a time (the background check and the update page share the same files)

    private val _state = MutableStateFlow(UpdateUiState())
    val state: StateFlow<UpdateUiState> = _state

    @Volatile private var job: Job? = null
    @Volatile private var cancel: CancelToken? = null
    @Volatile private var mobileOk = false
    private val patchFailed = HashSet<Long>() // builds whose small update did not work this session
    @Volatile private var lastReport = 0L

    val isRunning: Boolean get() = job?.isActive == true

    /** False once the small update of this build did not work in this session (the whole app is used instead). */
    fun patchWorks(versionCode: Long): Boolean = !patchFailed.contains(versionCode)

    fun ui(): UpdateUiState = _state.value

    // ---- network ---------------------------------------------------------------------------------------
    /** "wifi" (not metered), "mobile" (metered) or "none". */
    fun networkKind(context: Context): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val n = cm.activeNetwork ?: return "none"
        val caps = cm.getNetworkCapabilities(n) ?: return "none"
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return "none"
        return if (cm.isActiveNetworkMetered) "mobile" else "wifi"
    }

    // ---- starting, pausing -----------------------------------------------------------------------------
    /**
     * Starts (or continues) the download of [info]. [allowMobile]: the person agreed to use mobile data.
     * [auto]: started by the app itself (never on mobile data, never after the person paused).
     */
    fun start(context: Context, info: UpdateInfo, allowMobile: Boolean = false, auto: Boolean = false) {
        val app = context.applicationContext
        if (isRunning) return
        if (auto && UpdatePrefs(app).userPaused) return
        if (allowMobile) mobileOk = true
        val repo = UpdateRepository(app)
        val net = networkKind(app)
        // A file that is already on the phone only needs its local check: no network rule applies to that.
        val local = repo.hasDownloaded(info)
        if (!local && (net == "none" || (net == "mobile" && !allowMobile))) {
            _state.value = _state.value.copy(
                phase = Phase.WAITING, waiting = if (net == "none") "offline" else "mobile",
                total = repo.downloadSize(info, !patchFailed.contains(info.versionCode)), versionCode = info.versionCode
            )
            if (net == "none") scheduleRetry(app, info)
            return
        }
        val prefs = UpdatePrefs(app)
        prefs.userPaused = false
        val token = CancelToken()
        cancel = token
        _state.value = UpdateUiState(
            Phase.DOWNLOADING, total = repo.downloadSize(info, !patchFailed.contains(info.versionCode)),
            versionCode = info.versionCode
        )
        UpdateDownloadService.begin(app, "update")
        job = scope.launch {
            try {
                gate.withLock { runFetch(app, repo, prefs, info, token) }
            } finally {
                UpdateDownloadService.end(app, "update")
            }
        }
    }

    /** The person tapped Pause (it stays paused until Resume), or the system asked to stop ([user] = false). */
    fun pause(context: Context, user: Boolean = true) {
        if (user) UpdatePrefs(context.applicationContext).userPaused = true
        cancel?.cancel()
    }

    fun resume(context: Context, info: UpdateInfo) {
        UpdatePrefs(context.applicationContext).userPaused = false
        start(context, info, allowMobile = mobileOk)
    }

    /** The app came on screen: pick up a waiting or interrupted download (never on mobile data, never after Pause). */
    fun resumeIfNeeded(context: Context) {
        val app = context.applicationContext
        if (isRunning) return
        val repo = UpdateRepository(app)
        val info = repo.pendingOffer() ?: return
        val st = _state.value
        if (st.phase == Phase.READY && st.versionCode == info.versionCode) return
        // A failure (404, damaged file) is shown on the update page and retried by the person, not on every screen visit.
        if (st.phase == Phase.ERROR && st.versionCode == info.versionCode) return
        if (UpdatePrefs(app).userPaused) {
            if (st.phase != Phase.PAUSED) _state.value = _state.value.copy(phase = Phase.PAUSED, versionCode = info.versionCode)
            return
        }
        start(app, info, auto = true)
    }

    /** Forget everything about a download (a newer version came, or the person skipped this one). */
    fun reset(context: Context) {
        cancel?.cancel()
        _state.value = UpdateUiState()
        if (!isRunning) UpdateRepository(context.applicationContext).cleanup()
    }

    private fun scheduleRetry(app: Context, info: UpdateInfo) {
        // While it waits for the internet: look again every 45 seconds, quietly (while the app process lives).
        scope.launch {
            delay(45_000)
            val st = _state.value
            if (st.phase == Phase.WAITING && st.waiting == "offline" && !isRunning && !UpdatePrefs(app).userPaused) {
                // The person already agreed to mobile data for this download: a broken line continues on it.
                start(app, info, allowMobile = mobileOk, auto = true)
            }
        }
    }

    // ---- the work --------------------------------------------------------------------------------------
    private fun runFetch(app: Context, repo: UpdateRepository, prefs: UpdatePrefs, info: UpdateInfo, token: CancelToken) {
        val code = info.versionCode
        try {
            val allowPatch = !patchFailed.contains(code)
            prefs.lastPatchNote = ""
            val plan = repo.buildPlan(info, allowPatch)
            val flow = repo.newFlow(info) { Log.i(TAG, it); if (it.startsWith("update patch")) prefs.lastPatchNote = it.removePrefix("update patch: ") }
            val result = flow.fetch(
                plan, token,
                onStage = { stage ->
                    when (stage) {
                        FetchStage.PATCH -> push(UpdateUiState(Phase.DOWNLOADING, 0, plan.patch?.size ?: 0, true, versionCode = code), force = true)
                        FetchStage.APPLYING -> push(UpdateUiState(Phase.APPLYING, plan.patch?.size ?: 0, plan.patch?.size ?: 0, true, versionCode = code), force = true)
                        FetchStage.WHOLE -> {
                            if (plan.patch != null) patchFailed.add(code) // the small update did not work: whole app from now on
                            push(UpdateUiState(Phase.DOWNLOADING, 0, plan.apkSize, false, versionCode = code), force = true)
                        }
                    }
                },
                onProgress = { done, total ->
                    val st = _state.value
                    push(st.copy(phase = Phase.DOWNLOADING, done = done, total = total, versionCode = code))
                }
            )
            prefs.predownloadedCode = code
            _state.value = UpdateUiState(Phase.READY, result.file.length(), result.file.length(), result.viaPatch, versionCode = code)
            Log.i(TAG, "update ${info.versionName} ($code) downloaded and checked, via patch: ${result.viaPatch}")
            if (UpdateParser.shouldOffer(info, repo.installedCode(), prefs.skippedCode) && prefs.notifiedCode != code) {
                UpdateNotifier.show(app, info, ready = true)
                prefs.notifiedCode = code
            }
        } catch (e: UpdateCancelled) {
            _state.value = _state.value.copy(phase = Phase.PAUSED, versionCode = code)
            Log.i(TAG, "update paused at ${_state.value.percent}%")
        } catch (e: UpdateException) {
            _state.value = UpdateUiState(Phase.ERROR, error = e.message ?: L.t("The update failed.", "فشل التحديث."), versionCode = code)
            Log.w(TAG, "update failed: ${e.message}")
        } catch (e: IOException) {
            // The line broke: the part stays and the download continues by itself when the connection is back.
            _state.value = _state.value.copy(phase = Phase.WAITING, waiting = "offline", versionCode = code)
            Log.i(TAG, "connection lost at ${_state.value.percent}%: ${e.message}")
            scheduleRetry(app, info)
        } catch (e: Exception) {
            _state.value = UpdateUiState(Phase.ERROR, error = e.message ?: L.t("The update failed.", "فشل التحديث."), versionCode = code)
            Log.w(TAG, "update failed", e)
        }
    }

    private fun push(s: UpdateUiState, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastReport < 250) return
        lastReport = now
        _state.value = s
        UpdateDownloadService.show(s)
    }

    /**
     * For the 12-hour background check: fetches the update without the service (a worker may not start one from the
     * background). Same files, same checks and same resume as the update page; returns true when the APK is ready.
     */
    suspend fun fetchQuietly(app: Context, info: UpdateInfo): Boolean = kotlinx.coroutines.coroutineScope {
        if (isRunning) return@coroutineScope false
        val prefs = UpdatePrefs(app)
        if (prefs.userPaused) return@coroutineScope false
        val token = CancelToken()
        cancel = token
        val work = async(Dispatchers.IO) {
            gate.withLock { runFetch(app, UpdateRepository(app), prefs, info, token) }
        }
        try {
            work.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            token.cancel() // the worker was stopped: close the connection, the part stays
            throw e
        }
        _state.value.phase == Phase.READY
    }

    /** Checks the finished file once more right before it goes to the installer. Returns it, or null if it is not good. */
    fun verifiedApk(context: Context, info: UpdateInfo): java.io.File? {
        val repo = UpdateRepository(context.applicationContext)
        val plan = repo.buildPlanOrNull(info) ?: return null
        val flow = repo.newFlow(info) { Log.i(TAG, it) }
        val f = flow.finalApk
        return if (flow.isGood(f, plan)) f else null
    }
}

/** A plan for checking a file already on the phone (no patch needed); null when the checksum cannot be found. */
fun UpdateRepository.buildPlanOrNull(info: UpdateInfo): FetchPlan? = try {
    buildPlan(info, patchAllowed = false)
} catch (e: Exception) {
    null
}
