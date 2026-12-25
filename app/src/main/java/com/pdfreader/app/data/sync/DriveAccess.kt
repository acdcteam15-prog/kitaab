package com.pdfreader.app.data.sync

import android.app.Activity
import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope

/**
 * How much of a person's own Google Drive Booky may see.
 *
 * [FILE] is what everybody is asked for: only the files Booky made itself. Google puts no user limit and no warning
 * page on it, so the app can be given to anyone.
 * [FULL] is optional (Set up my books): it is needed only to see PDFs that were copied into the Drive folder by hand.
 * Phones that signed in before 1.56 already have it and keep it.
 */
object DriveAccess {
    const val FULL = "https://www.googleapis.com/auth/drive"
    const val FILE = "https://www.googleapis.com/auth/drive.file"

    fun hasFull(ctx: Context): Boolean =
        GoogleSignIn.getLastSignedInAccount(ctx)?.let { GoogleSignIn.hasPermissions(it, Scope(FULL)) } ?: false

    /** The signed-in account, only when it gave Booky one of the two permissions. */
    fun account(ctx: Context): GoogleSignInAccount? = GoogleSignIn.getLastSignedInAccount(ctx)?.takeIf {
        GoogleSignIn.hasPermissions(it, Scope(FULL)) || GoogleSignIn.hasPermissions(it, Scope(FILE))
    }

    fun isConnected(ctx: Context): Boolean = account(ctx) != null

    /** Names a person on this phone: the Google account and the folder name. */
    fun person(ctx: Context, name: String): String = (GoogleSignIn.getLastSignedInAccount(ctx)?.email ?: "") + "|" + name

    /** The permission to ask a token for. */
    fun scope(ctx: Context): String = if (hasFull(ctx)) FULL else FILE

    fun client(ctx: Context): GoogleSignInClient = GoogleSignIn.getClient(ctx,
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail().requestScopes(Scope(FILE)).build())

    /** Shows Google's own permission page; the answer arrives in the activity's onActivityResult. */
    fun request(activity: Activity, requestCode: Int, scope: String) {
        val account = GoogleSignIn.getLastSignedInAccount(activity) ?: return
        GoogleSignIn.requestPermissions(activity, requestCode, account, Scope(scope))
    }
}

/**
 * This Google account already has a Booky library, but its folder was made outside the app, so it cannot be seen with
 * [DriveAccess.FILE]. Without this check a second, empty library would be created next to the real one.
 */
class LibraryHiddenException : IllegalStateException("A Booky library already exists in this Drive; full access is needed to open it")
