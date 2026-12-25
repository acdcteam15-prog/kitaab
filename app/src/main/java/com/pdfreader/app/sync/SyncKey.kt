package com.pdfreader.app.sync

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.api.client.http.ByteArrayContent
import com.google.api.services.drive.Drive
import com.google.api.services.drive.model.File as DriveFile
import com.pdfreader.app.data.sync.DriveStore
import com.pdfreader.app.utils.PreferenceManager
import java.security.SecureRandom

/**
 * The private address of one person's live sync in Firebase: booky/<64 random hex digits>.
 *
 * It used to be kitaab/<the name the person typed>, so two people called Ahmed would have shared (and mixed) their
 * Quran position and notes. The random key is kept in the person's own Drive folder (sync.key), so only phones signed
 * in to that Google account can find it. Never log it.
 */
object SyncKey {
    const val FILE_NAME = "sync.key"
    const val ROOT = "booky"
    private val FORMAT = Regex("[0-9a-f]{64}")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sync_key", Context.MODE_PRIVATE)

    private fun slot(ctx: Context, user: String): String {
        val account = GoogleSignIn.getLastSignedInAccount(ctx)
        return (account?.email ?: account?.id ?: "") + "|" + user.lowercase()
    }

    fun isValid(key: String?): Boolean = key != null && FORMAT.matches(key)

    /** The key saved on this phone, or null when nobody is signed in or it was not fetched yet. */
    fun cached(ctx: Context): String? {
        val user = PreferenceManager(ctx)
        if (user.currentUser.isEmpty() || user.isGuest) return null
        return prefs(ctx).getString(slot(ctx, user.currentUser), null)?.takeIf { isValid(it) }
    }

    /** Reads the key from Drive, or makes it the first time. Network call. Returns true when this phone just learned it. */
    fun ensure(ctx: Context, drive: Drive, user: String): Boolean {
        if (isValid(prefs(ctx).getString(slot(ctx, user), null))) return false
        val store = DriveStore(ctx)
        val folder = store.ensureUserFolder(drive, user)
        var key = read(store, drive, folder)
        if (key == null) {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val fresh = bytes.joinToString("") { "%02x".format(java.util.Locale.ROOT, it.toInt() and 0xFF) }
            drive.files().create(DriveFile().apply {
                name = FILE_NAME; parents = listOf(folder); mimeType = "text/plain"
            }, ByteArrayContent("text/plain", fresh.toByteArray(Charsets.US_ASCII))).setFields("id").execute()
            // two phones may do this at the same moment: both then take the oldest file
            key = read(store, drive, folder) ?: fresh
        }
        prefs(ctx).edit().putString(slot(ctx, user), key).apply()
        return true
    }

    private fun read(store: DriveStore, drive: Drive, folder: String): String? =
        drive.files().list()
            .setQ("name = '$FILE_NAME' and '$folder' in parents and trashed = false")
            .setFields("files(id, createdTime)").setOrderBy("createdTime").setSpaces("drive").execute().files.orEmpty()
            .firstNotNullOfOrNull { f -> store.download(drive, f.id).trim().takeIf { isValid(it) } }
}
