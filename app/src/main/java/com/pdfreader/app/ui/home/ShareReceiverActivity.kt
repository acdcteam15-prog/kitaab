package com.pdfreader.app.ui.home

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.app.Activity
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.Scope
import com.pdfreader.app.ui.auth.LoginActivity
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.utils.PreferenceManager

/**
 * "Share → Booky" from a file manager, a browser or a chat. It has no screen: it hands the PDF to the Library, which
 * then shows the same "add book" dialog as the + button (name, preview, upload to Google Drive).
 */
class ShareReceiverActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = sharedUri(intent)
        val account = GoogleSignIn.getLastSignedInAccount(this)
        val signedIn = account != null && GoogleSignIn.hasPermissions(account, Scope("https://www.googleapis.com/auth/drive")) &&
            PreferenceManager(this).currentUser.isNotEmpty()

        when {
            uri == null -> Toast.makeText(this, L.t("No PDF file was shared", "لم تتم مشاركة ملف PDF"), Toast.LENGTH_LONG).show()
            !signedIn -> {
                Toast.makeText(this, L.t("Sign in to Booky first, then share the file again", "سجّل الدخول إلى Booky أولاً ثم شارك الملف مرة أخرى"), Toast.LENGTH_LONG).show()
                startActivity(Intent(this, LoginActivity::class.java))
            }
            else -> {
                if (intent.action == Intent.ACTION_SEND_MULTIPLE)
                    Toast.makeText(this, L.t("Adding the first file; share the others one by one", "تتم إضافة الملف الأول؛ شارك البقية واحداً تلو الآخر"), Toast.LENGTH_LONG).show()
                startActivity(Intent(this, LibraryActivity::class.java)
                    .setAction(LibraryActivity.ACTION_ADD_SHARED)
                    .setData(uri)
                    .setClipData(ClipData.newRawUri("pdf", uri))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }
        finish()
    }

    @Suppress("DEPRECATION")
    private fun sharedUri(i: Intent): Uri? = when (i.action) {
        Intent.ACTION_SEND ->
            if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)
        Intent.ACTION_SEND_MULTIPLE ->
            (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM))?.firstOrNull()
        else -> null
    } ?: i.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
}
