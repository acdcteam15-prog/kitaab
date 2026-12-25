package com.pdfreader.app.ui.home

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.app.Activity
import com.pdfreader.app.data.sync.DriveAccess
import com.pdfreader.app.ui.auth.SignInActivity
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
        val user = PreferenceManager(this)
        val signedIn = user.isGuest || (user.currentUser.isNotEmpty() && DriveAccess.isConnected(this))

        when {
            uri == null -> Toast.makeText(this, L.t("No PDF file was shared", "لم تتم مشاركة ملف PDF"), Toast.LENGTH_LONG).show()
            !signedIn -> {
                Toast.makeText(this, L.t("Set up Booky first, then share the file again", "أكمل إعداد Booky أولًا ثم شارك الملف مرة أخرى"), Toast.LENGTH_LONG).show()
                startActivity(Intent(this, SignInActivity::class.java))
            }
            else -> {
                if (intent.action == Intent.ACTION_SEND_MULTIPLE)
                    Toast.makeText(this, L.t("Adding the first file; share the others one by one", "تتم إضافة الملف الأول؛ شارك البقية واحداً تلو الآخر"), Toast.LENGTH_LONG).show()
                val go = Intent(this, LibraryActivity::class.java).setAction(LibraryActivity.ACTION_ADD_SHARED).setData(uri)
                go.clipData = ClipData.newRawUri("pdf", uri)
                go.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                startActivity(go)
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
