package com.pdfreader.app

import android.app.Application
import android.util.Log
import com.pdfreader.app.data.repository.ProgressRepository
import com.pdfreader.app.sync.FirebaseSyncManager
import com.pdfreader.app.sync.NetworkMonitor
import com.pdfreader.app.utils.PreferenceManager
import com.pdfreader.app.worker.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class KitaabApplication : Application() {

    val appScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var pendingSync: Job? = null

    override fun onCreate() {
        super.onCreate()
        com.pdfreader.app.utils.ErrorLog.install(this)
        com.pdfreader.app.ui.base.L.init(this)   // app language (follows the phone unless changed in Settings)
        com.pdfreader.app.utils.ReaderPrefs(this).moveToCalmLook()
        // App-wide connectivity: every offline→online transition pushes local work FIRST
        NetworkMonitor.start(this) { requestSync("back-online") }
        FirebaseSyncManager.init(this)
        startFirebaseListener()
        requestSync("startup")
        uploadLocalBooks()
        // prayer alarms and the reading reminder: re-armed at every app start (also after a restart or update, see PrayerReceiver)
        runCatching { com.pdfreader.app.worker.GoalReminderWorker.schedule(this) }
        runCatching { com.pdfreader.app.prayer.PrayerRearmWorker.schedule(this) }
        maybeAutoBackup()
        com.pdfreader.app.update.UpdateWorker.schedule(this)
        maybeQuietUpdateCheck()
        com.pdfreader.app.ui.base.AppIcon.watch(this)      // the launcher icon follows the theme
    }

    private var lookOf = 0

    /** Light or dark, the language or the text size changed: the widgets are redrawn. Turning the phone changes nothing in them. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        val look = java.util.Objects.hash(newConfig.uiMode, newConfig.locales, newConfig.fontScale, newConfig.densityDpi)
        if (look == lookOf) return
        lookOf = look
        runCatching { com.pdfreader.app.widget.WidgetTheme.refreshAll(this) }
    }

    /** Looks for a new release at most every 6 hours when the app starts (no message when nothing is new). */
    private fun maybeQuietUpdateCheck() {
        val prefs = com.pdfreader.app.update.UpdatePrefs(this)
        if (!prefs.autoCheck) return
        if (System.currentTimeMillis() - prefs.lastCheckAt < 6 * 60 * 60 * 1000L) return
        appScope.launch {
            delay(8_000)
            val result = com.pdfreader.app.update.UpdateRepository(this@KitaabApplication).check()
            // Found something new: the small update (or the whole app) starts downloading by itself on Wi-Fi.
            if (result is com.pdfreader.app.update.CheckResult.Available) {
                com.pdfreader.app.update.UpdateEngine.resumeIfNeeded(this@KitaabApplication)
            }
        }
    }

    /**
     * Debounced full sync (push → pull). Multiple triggers within 800 ms collapse into one.
     * All syncs are serialized by the repository's mutex, so this can never race.
     */
    fun requestSync(reason: String) {
        val owner = PreferenceManager(this).currentUser
        if (owner.isEmpty() || owner == PreferenceManager.GUEST) return
        pendingSync?.cancel()   // only cancels the waiting phase, never a running sync
        pendingSync = appScope.launch {
            delay(800)
            // Separate job: a later requestSync() must not cancel an upload in progress
            appScope.launch {
                try {
                    ProgressRepository(this@KitaabApplication).syncNow(owner, reason)
                } catch (e: java.util.concurrent.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Sync ($reason) failed: ${e.message} — scheduling worker")
                    SyncWorker.schedule(this@KitaabApplication)
                }
            }
        }
    }

    /** Weekly automatic backup to Drive (runs after the startup sync, only when online). */
    private fun maybeAutoBackup() {
        val prefs = PreferenceManager(this)
        if (prefs.currentUser.isEmpty() || prefs.isGuest) return
        if (System.currentTimeMillis() - prefs.lastBackupAt < com.pdfreader.app.data.backup.BackupManager.AUTO_INTERVAL_MS) return
        appScope.launch {
            delay(20_000)   // let the startup sync finish first
            com.pdfreader.app.data.backup.BackupManager(this@KitaabApplication).backupNow()
                .onFailure { Log.d(TAG, "Auto backup skipped: ${it.message}") }
        }
    }

    /**
     * Firebase listener lives at application level and is NEVER stopped by an Activity.
     * When another device pushes, this device syncs within ~1-2 s.
     */
    private fun startFirebaseListener() {
        val ownerName = PreferenceManager(this).currentUser
        if (ownerName.isEmpty() || ownerName == PreferenceManager.GUEST) {
            Log.d(TAG, "No user yet — Firebase listener skipped")
            return
        }
        FirebaseSyncManager.startListeningWithDirectPull(
            context       = this,
            ownerName     = ownerName,
            lastKnownPush = FirebaseSyncManager.getLastKnownPush(this, ownerName),
            onPullNeeded  = { requestSync("firebase") }
        )
    }

    /** Called from SignInActivity after sign-in to (re)start the listener with the new user. */
    fun restartFirebaseListener() {
        FirebaseSyncManager.stopListening()
        startFirebaseListener()
        requestSync("login")
        uploadLocalBooks()
    }

    /** The private sync address was just learned from Drive: listen there, and put this phone's Quran data in it. */
    fun onSyncKeyReady() {
        android.os.Handler(mainLooper).post {
            startFirebaseListener()
            com.pdfreader.app.quran.QuranSync.pull(this) { com.pdfreader.app.quran.QuranSync.schedulePush(this) }
        }
    }

    /** Books that were added before signing in go to the person's own Drive. */
    private fun uploadLocalBooks() {
        appScope.launch {
            runCatching {
                com.pdfreader.app.data.repository.LocalBooks.uploadPending(this@KitaabApplication, PreferenceManager(this@KitaabApplication).currentUser)
            }.onFailure { Log.e(TAG, "Local books: ${it.message}") }
        }
    }

    companion object { private const val TAG = "KitaabApp" }
}
