package com.pdfreader.app.ui.auth

import com.pdfreader.app.ui.base.L

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.common.api.ApiException
import com.pdfreader.app.R
import com.pdfreader.app.data.repository.LocalBooks
import com.pdfreader.app.data.sync.DriveAccess
import com.pdfreader.app.data.sync.DriveStore
import com.pdfreader.app.data.sync.LibraryHiddenException
import com.pdfreader.app.databinding.ActivityLoginBinding
import com.pdfreader.app.ui.home.HomeActivity
import com.pdfreader.app.ui.setup.BookSetupActivity
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Step 1: sign in with your own Google account, or read without one (guest). Step 2: type a name; the app creates
 * My Drive / books / <name> in that account if it is missing. Then the Home screen opens.
 * A guest can come back here later ([connect]); everything read so far then moves to the account.
 */
class SignInActivity : com.pdfreader.app.ui.base.BaseActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var signInClient: GoogleSignInClient
    private lateinit var prefs: PreferenceManager
    private val RC_SIGN_IN = 1001

    private val RC_PERMISSION = 1003
    private val RC_FULL = 1004
    private var typedName = ""

    /** A guest who wants to connect Google Drive now. */
    private val connecting get() = intent.getBooleanExtra(EXTRA_CONNECT, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PreferenceManager(this)

        // Someone who already has a profile has used the app before: no intro for them
        if (prefs.currentUser.isNotEmpty()) {
            IntroActivity.markSeen(this)
            prefs.bookSetupSeen = true
        }
        if (prefs.isGuest && !connecting) { goHome(); return }
        // First time ever: show the short intro first (it comes back here when it is done)
        if (!IntroActivity.isSeen(this)) {
            startActivity(Intent(this, IntroActivity::class.java))
            finish()
            return
        }

        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupSignIn()
        typedName = savedInstanceState?.getString("typed").orEmpty()

        val account = GoogleSignIn.getLastSignedInAccount(this)
        val hasDriveScope = account != null && DriveAccess.isConnected(this)

        if (hasDriveScope && prefs.currentUser.isNotEmpty() && !prefs.isGuest) {
            goHome()
            return
        }
        // Signed in but without the Drive permission: sign out and ask again
        if (account != null && !hasDriveScope) signInClient.signOut()

        binding.btnSignIn.setOnClickListener {
            binding.btnSignIn.isEnabled = false
            binding.progressSignIn.visibility = View.VISIBLE
            startActivityForResult(signInClient.signInIntent, RC_SIGN_IN)
        }
        binding.btnContinue.setOnClickListener { submitName() }
        binding.btnGuest.visibility = if (prefs.isGuest) View.GONE else View.VISIBLE
        binding.btnGuest.setOnClickListener {
            prefs.currentUser = PreferenceManager.GUEST
            goHome()
        }
        binding.etName.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { submitName(); true } else false
        }

        if (hasDriveScope) showNameStep() else showSignInStep()
    }

    private fun setupSignIn() {
        signInClient = DriveAccess.client(this)
    }

    private fun showSignInStep() {
        binding.groupSignIn.visibility = View.VISIBLE
        binding.groupName.visibility = View.GONE
    }

    private fun showNameStep() {
        binding.groupSignIn.visibility = View.GONE
        binding.groupName.visibility = View.VISIBLE
        if (binding.etName.text.isNullOrEmpty()) binding.etName.setText(if (prefs.isGuest) "" else prefs.currentUser)
        val given = GoogleSignIn.getLastSignedInAccount(this)?.givenName
        if (!given.isNullOrBlank()) binding.etName.hint = given
    }

    /** What the user typed, trimmed. Null (with a message shown) when it cannot be a folder name. */
    private fun validName(): String? {
        val name = binding.etName.text?.toString().orEmpty().trim().replace(Regex("\\s+"), " ")
        val problem = when {
            name.isEmpty() -> getString(R.string.login_name_empty)
            name.length > 40 -> getString(R.string.login_name_long)
            name.startsWith(".") || name.startsWith("@") || name.any { it in "/\\:*?\"<>|" } -> getString(R.string.login_name_chars)
            else -> null
        }
        binding.tvNameHint.visibility = if (problem == null) View.GONE else View.VISIBLE
        binding.tvNameHint.text = problem.orEmpty()
        return if (problem == null) name else null
    }

    private fun submitName() {
        openLibrary(validName() ?: return, allowNew = false)
    }

    /** [allowNew]: make a new library even when this Drive seems to have one Booky cannot see. */
    private fun openLibrary(typed: String, allowNew: Boolean) {
        typedName = typed
        binding.btnContinue.isEnabled = false
        binding.progressName.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val store = DriveStore(applicationContext)
                    val drive = store.driveService() ?: throw IllegalStateException(L.t("Not signed in to Google", "لم تسجّل الدخول إلى Google"))
                    // Creates My Drive / books / <name> when missing; returns the real folder name
                    val folder = store.resolveUserFolder(drive, typed, allowNew).second
                    if (prefs.isGuest) {
                        LocalBooks.moveGuestTo(applicationContext, folder)
                        prefs.leaveGuest(folder)
                    }
                    com.pdfreader.app.quran.QuranStore.get(applicationContext).unpark(DriveAccess.person(applicationContext, folder))
                    folder
                }
            }
            binding.btnContinue.isEnabled = true
            binding.progressName.visibility = View.GONE
            result.fold(
                onSuccess = { folderName ->
                    prefs.currentUser = folderName
                    goHome()
                },
                onFailure = { e ->
                    if (e is LibraryHiddenException) { askFullAccess(typed); return@fold }
                    binding.tvNameHint.visibility = View.VISIBLE
                    binding.tvNameHint.text = getString(R.string.login_folder_failed, e.message ?: e.javaClass.simpleName)
                }
            )
        }
    }

    /** The person already has a Booky library whose folder was made by hand in Drive: open it, or start a new one. */
    private fun askFullAccess(typed: String) {
        com.pdfreader.app.ui.base.SheetDialog.Builder(this)
            .setTitle(L.t("You already have a Booky library", "لديك مكتبة Booky من قبل"))
            .setMessage(L.t("Its folder was made outside the app, so Google asks you to allow access to your Drive before Booky can open it. Google may show a warning that it has not checked this app.",
                "أُنشئ مجلدها خارج التطبيق، لذلك يطلب Google السماح بالوصول إلى Drive قبل أن يفتحها Booky. وقد يعرض Google تحذيرًا بأنه لم يتحقق من هذا التطبيق."))
            .setPositiveButton(L.t("Open my library", "فتح مكتبتي")) { _, _ -> DriveAccess.request(this, RC_FULL, DriveAccess.FULL) }
            .setNegativeButton(L.t("Start a new one", "البدء بمكتبة جديدة")) { _, _ -> openLibrary(typed, allowNew = true) }
            .show()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RC_SIGN_IN) {
            binding.btnSignIn.isEnabled = true
            binding.progressSignIn.visibility = View.GONE
            try {
                GoogleSignIn.getSignedInAccountFromIntent(data).getResult(ApiException::class.java)
                // Google lets people untick the Drive permission on its page: explain and ask once more
                if (DriveAccess.isConnected(this)) showNameStep() else {
                    Toast.makeText(this, L.t("Booky needs the Drive permission to keep your books", "يحتاج Booky إذن Drive ليحفظ كتبك"), Toast.LENGTH_LONG).show()
                    DriveAccess.request(this, RC_PERMISSION, DriveAccess.FILE)
                }
            } catch (e: ApiException) {
                Toast.makeText(this, L.t("Sign-in failed (code ${e.statusCode})", "فشل تسجيل الدخول (الرمز ${e.statusCode})"), Toast.LENGTH_LONG).show()
            }
        }
        if (requestCode == RC_PERMISSION && DriveAccess.isConnected(this)) showNameStep()
        if (requestCode == RC_FULL && DriveAccess.hasFull(this)) {
            DriveStore(this).forgetFolders()
            openLibrary(typedName, allowNew = false)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("typed", typedName)
    }

    private fun goHome() {
        // Restart Firebase listener now that we know the user
        (application as? com.pdfreader.app.KitaabApplication)?.restartFirebaseListener()
        val home = Intent(this, HomeActivity::class.java)
        if (connecting) home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)   // screens behind still show the guest
        val setup = when {
            connecting && intent.getBooleanExtra(EXTRA_THEN_SETUP, false) -> BookSetupActivity.intent(this)
            !prefs.bookSetupSeen -> BookSetupActivity.intent(this)
            else -> null
        }
        if (setup == null) startActivity(home) else startActivities(arrayOf(home, setup))
        finish()
    }

    companion object {
        private const val EXTRA_CONNECT = "connect"
        private const val EXTRA_THEN_SETUP = "then_setup"

        /** For a guest: sign in with Google and move everything there. */
        fun connect(ctx: android.content.Context, thenSetup: Boolean = false): Intent =
            Intent(ctx, SignInActivity::class.java).putExtra(EXTRA_CONNECT, true).putExtra(EXTRA_THEN_SETUP, thenSetup)
    }
}
