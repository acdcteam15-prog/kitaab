package com.pdfreader.app.update

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.R
import com.pdfreader.app.databinding.ActivityUpdateBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Updates screen (Settings > App updates), linked to the GitHub releases of the update repository: versions, notes,
 * the size that will be downloaded (the small update file when there is one), progress with Pause / Resume, and install.
 * The download itself runs in [UpdateEngine] / [UpdateDownloadService], so it goes on when this screen is closed.
 */
class UpdateActivity : com.pdfreader.app.ui.base.BaseActivity() {

    private lateinit var b: ActivityUpdateBinding
    private lateinit var repo: UpdateRepository
    private lateinit var prefs: UpdatePrefs

    /** The newest release we know about (may be the one that is already installed). */
    private var info: UpdateInfo? = null
    private var checking = false
    private var errorText = ""
    private var waitingForPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityUpdateBinding.inflate(layoutInflater)
        setContentView(b.root)
        repo = UpdateRepository(this)
        prefs = UpdatePrefs(this)

        setSupportActionBar(b.toolbar)
        supportActionBar?.apply { setDisplayHomeAsUpEnabled(true); title = getString(R.string.upd_title) }

        b.switchAutoCheck.isChecked = prefs.autoCheck
        b.switchAutoCheck.setOnCheckedChangeListener { _, on -> prefs.autoCheck = on }
        b.editToken.setText(prefs.token)
        b.btnSaveToken.setOnClickListener {
            prefs.token = b.editToken.text?.toString().orEmpty()
            Toast.makeText(this, R.string.upd_token_saved, Toast.LENGTH_SHORT).show()
            checkNow()
        }
        b.editRepo.setText(prefs.repoOverride)
        b.btnSaveRepo.setOnClickListener {
            prefs.repoOverride = b.editRepo.text?.toString().orEmpty()
            b.editRepo.setText(prefs.repoOverride)
            // Another repository means another release: forget the saved one and look again.
            prefs.cachedReleaseJson = ""
            prefs.cachedVersionJson = ""
            info = null
            UpdateEngine.reset(this)
            Toast.makeText(this, R.string.upd_repo_saved, Toast.LENGTH_SHORT).show()
            checkNow()
        }
        b.btnCheck.setOnClickListener { checkNow() }
        b.btnReleases.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(repo.releasesPageUrl)))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, repo.releasesPageUrl, Toast.LENGTH_LONG).show()
            }
        }
        b.btnInstall.setOnClickListener {
            if (isReady()) startInstall() else startDownload()
        }
        b.btnPause.setOnClickListener {
            val i = info ?: return@setOnClickListener
            if (UpdateEngine.ui().phase == Phase.PAUSED) {
                if (UpdateEngine.networkKind(this) == "mobile") askMobile(i) else UpdateEngine.resume(this, i)
            } else {
                UpdateEngine.pause(this, user = true)
            }
        }
        b.btnSkip.setOnClickListener {
            info?.let {
                prefs.skippedCode = it.versionCode
                UpdateEngine.reset(this)
            }
            render()
        }
        b.btnAllow.setOnClickListener {
            waitingForPermission = true
            try {
                startActivity(UpdateInstaller.allowInstallIntent(this))
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, R.string.upd_no_settings, Toast.LENGTH_LONG).show()
            }
        }

        info = repo.cachedUpdate()
        // Whatever the engine is doing (it keeps running when this screen is closed) is shown live.
        lifecycleScope.launch { UpdateEngine.state.collect { render() } }
        render()
        if (repo.isConfigured) checkNow()
    }

    override fun onResume() {
        super.onResume()
        val saved = prefs.lastInstallError
        if (saved.isNotEmpty()) {
            errorText = saved
            prefs.lastInstallError = ""
            render()
        }
        // Back from Android's "allow installing" page: carry on where the user stopped.
        if (waitingForPermission && UpdateInstaller.canInstall(this)) {
            waitingForPermission = false
            b.cardAllow.visibility = View.GONE
            if (isReady()) startInstall()
        }
        UpdateEngine.resumeIfNeeded(this)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun isReady(): Boolean {
        val i = info ?: return false
        val st = UpdateEngine.ui()
        return st.phase == Phase.READY && st.versionCode == i.versionCode
    }

    private fun checkNow() {
        if (checking) return
        checking = true
        errorText = ""
        render()
        lifecycleScope.launch {
            val before = info?.versionCode
            when (val r = repo.check()) {
                is CheckResult.Available -> info = r.info
                is CheckResult.UpToDate -> info = repo.cachedUpdate()
                is CheckResult.Failed -> errorText = r.message
                is CheckResult.NotConfigured -> {}
            }
            // A newer version than the one that was being downloaded: start over with the new one.
            val now = info?.versionCode
            if (before != null && now != null && before != now) UpdateEngine.reset(this@UpdateActivity)
            checking = false
            render()
            // The first look found an update: the background download starts by itself (Wi-Fi only).
            UpdateEngine.resumeIfNeeded(this@UpdateActivity)
        }
    }

    /** "Download": asks first when the phone is on mobile data. */
    private fun startDownload() {
        val i = info ?: return
        errorText = ""
        if (UpdateEngine.networkKind(this) == "mobile") askMobile(i) else UpdateEngine.resume(this, i)
        render()
    }

    private fun askMobile(i: UpdateInfo) {
        val size = UpdateParser.formatSize(repo.downloadSize(i))
        AlertDialog.Builder(this)
            .setTitle(R.string.upd_mobile_title)
            .setMessage(getString(R.string.upd_mobile_body, size.ifEmpty { "?" }))
            .setPositiveButton(R.string.upd_mobile_yes) { _, _ ->
                UpdatePrefs(this).userPaused = false
                UpdateEngine.start(this, i, allowMobile = true)
            }
            .setNegativeButton(R.string.upd_mobile_no, null)
            .show()
    }

    private fun startInstall() {
        val i = info ?: return
        if (!UpdateInstaller.canInstall(this)) {
            // The one-time "Allow installing from Booky" step.
            waitingForPermission = true
            b.cardAllow.visibility = View.VISIBLE
            return
        }
        errorText = ""
        lifecycleScope.launch {
            // Checked once more right before Android gets it: an unchecked file is never installed.
            val file = withContext(Dispatchers.IO) { UpdateEngine.verifiedApk(this@UpdateActivity, i) }
            if (file == null) {
                errorText = getString(R.string.upd_failed)
                UpdateEngine.reset(this@UpdateActivity)
                render()
                UpdateEngine.start(this@UpdateActivity, i)
                return@launch
            }
            try {
                b.tvProgress.text = getString(R.string.upd_installing)
                b.progress.isIndeterminate = true
                b.progress.visibility = View.VISIBLE
                b.tvProgress.visibility = View.VISIBLE
                prefs.lastInstallError = ""
                UpdateNotifier.cancel(this@UpdateActivity)
                val started = withContext(Dispatchers.IO) { UpdateInstaller.install(this@UpdateActivity, file) }
                if (!started) {
                    // The session install could not start: use the plain system installer screen.
                    startActivity(UpdateInstaller.fallbackIntent(this@UpdateActivity, file))
                }
            } catch (e: ActivityNotFoundException) {
                errorText = getString(R.string.upd_no_installer)
                render()
            } catch (e: Exception) {
                errorText = e.message ?: getString(R.string.upd_failed)
                render()
            }
        }
    }

    private fun render() {
        val installed = repo.installedCode()
        val i = info
        val st = UpdateEngine.ui()
        val mine = i != null && st.versionCode == i.versionCode
        val phase = if (mine) st.phase else Phase.IDLE
        val newer = i != null && UpdateParser.isNewer(i, installed)
        val skipped = i != null && !i.required && i.versionCode == prefs.skippedCode
        val working = phase == Phase.DOWNLOADING || phase == Phase.APPLYING

        b.tvInstalled.text = getString(R.string.upd_installed, repo.installedName(), installed)

        // Headline
        b.tvHeadline.text = when {
            !repo.isConfigured -> getString(R.string.upd_not_configured)
            checking && i == null -> getString(R.string.upd_checking)
            newer -> getString(R.string.upd_available, i!!.versionName)
            else -> getString(R.string.upd_up_to_date)
        }
        b.tvRequired.visibility = if (newer && i!!.required) View.VISIBLE else View.GONE
        b.tvSkipped.visibility = if (newer && skipped) View.VISIBLE else View.GONE

        // Size to download: the small update file when it will be used, else the whole app
        if (newer && phase != Phase.READY) {
            val whole = i!!.meta?.size?.takeIf { it > 0 } ?: i.apk.size
            val small = UpdateFlow.usablePatch(i.meta, installed) != null && UpdateEngine.patchWorks(i.versionCode)
            val dl = repo.downloadSize(i, small)
            b.tvSize.text = if (small && dl < whole) {
                getString(R.string.upd_size_patch, UpdateParser.formatSize(dl), UpdateParser.formatSize(whole))
            } else {
                getString(R.string.upd_size_whole, UpdateParser.formatSize(dl))
            }
            b.tvSize.visibility = if (dl > 0) View.VISIBLE else View.GONE
        } else {
            b.tvSize.visibility = View.GONE
        }

        // Release notes: of the new version, or of the version that was just installed
        val showNotes = i != null && (newer || i.versionCode == installed) && i.notes.isNotEmpty()
        b.cardNotes.visibility = if (showNotes) View.VISIBLE else View.GONE
        if (showNotes && i != null) {
            b.tvNotesTitle.text = getString(if (newer) R.string.upd_whats_new else R.string.upd_whats_in_this)
            b.tvNotesMeta.text = listOf(
                i.versionName,
                i.publishedAt.take(10),
                UpdateParser.formatSize(i.meta?.size?.takeIf { it > 0 } ?: i.apk.size)
            ).filter { it.isNotEmpty() }.joinToString("  ·  ")
            b.tvNotes.text = i.notes
        }

        // Buttons
        val ready = phase == Phase.READY
        b.btnInstall.text = getString(if (ready) R.string.upd_install_now else R.string.upd_download)
        b.btnInstall.visibility = if (newer && !working && phase != Phase.PAUSED) View.VISIBLE else View.GONE
        b.btnInstall.isEnabled = !checking
        b.btnPause.visibility = if (newer && (working || phase == Phase.PAUSED)) View.VISIBLE else View.GONE
        b.btnPause.text = getString(if (phase == Phase.PAUSED) R.string.upd_resume else R.string.upd_pause)
        b.btnPause.isEnabled = phase != Phase.APPLYING
        b.btnSkip.visibility = if (newer && !i!!.required && !skipped && !working) View.VISIBLE else View.GONE
        b.btnCheck.visibility = if (repo.isConfigured) View.VISIBLE else View.GONE
        b.btnCheck.isEnabled = !checking && !working
        b.btnReleases.visibility = if (repo.isConfigured) View.VISIBLE else View.GONE

        // Progress and status line
        val showBar = checking || working
        b.progress.visibility = if (showBar) View.VISIBLE else View.GONE
        b.progress.isIndeterminate = checking || phase == Phase.APPLYING || (working && st.total <= 0)
        if (!b.progress.isIndeterminate) b.progress.progress = st.percent
        val status = when {
            checking -> getString(R.string.upd_checking)
            phase == Phase.DOWNLOADING -> getString(R.string.upd_downloading, st.percent) +
                (if (st.total > 0) "  (${UpdateParser.formatSize(st.done).ifEmpty { "0 MB" }} / ${UpdateParser.formatSize(st.total)})" else "")
            phase == Phase.APPLYING -> getString(R.string.upd_building)
            phase == Phase.PAUSED -> getString(R.string.upd_paused, st.percent)
            phase == Phase.WAITING -> getString(if (st.waiting == "mobile") R.string.upd_wait_wifi else R.string.upd_wait_net)
            phase == Phase.READY -> getString(if (st.viaPatch) R.string.upd_ready_patch else R.string.upd_ready)
            else -> ""
        }
        b.tvProgress.text = status
        b.tvProgress.visibility = if (status.isNotEmpty()) View.VISIBLE else View.GONE

        // Error (an install error, or why the download failed), plus why a small update was not used
        val engineError = if (phase == Phase.ERROR) st.error else ""
        val note = prefs.lastPatchNote.takeIf { it.isNotEmpty() && newer && phase != Phase.IDLE }
            ?.let { getString(R.string.upd_patch_note, it.trim()) }.orEmpty()
        val err = listOf(errorText, engineError).firstOrNull { it.isNotEmpty() }.orEmpty()
        val shown = listOf(err, note).filter { it.isNotEmpty() }.joinToString("\n\n")
        b.tvError.visibility = if (shown.isNotEmpty()) View.VISIBLE else View.GONE
        b.tvError.text = shown
    }
}
