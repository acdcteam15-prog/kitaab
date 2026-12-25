package com.pdfreader.app.share

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.pdfreader.app.ui.base.L
import java.io.File

/** Hands files, pictures and text to Android's share sheet. */
internal object ShareFiles {

    /** cache/booky_share; what was shared more than an hour ago is removed (the other app has read it by then). */
    private fun dir(ctx: Context): File = File(ctx.cacheDir, "booky_share").apply {
        mkdirs()
        val old = System.currentTimeMillis() - 60 * 60_000L
        listFiles()?.forEach { if (it.lastModified() < old) it.delete() }
    }

    fun savePicture(ctx: Context, bmp: Bitmap): File =
        File(dir(ctx), "booky-${System.currentTimeMillis()}.png").also { f ->
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

    /** A copy of the installed app, to pass to a friend without internet. */
    fun copyApp(ctx: Context, name: String): File {
        val target = File(dir(ctx), name)
        File(ctx.applicationInfo.sourceDir).copyTo(target, overwrite = true)
        return target
    }

    /** [shownName] is the file name the other app sees. */
    fun send(activity: Activity, file: File, type: String, shownName: String, title: String) {
        try {
            val uri: Uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", file, shownName)
            val i = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
            i.clipData = ClipData.newRawUri(shownName, uri)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(Intent.createChooser(i, title))
        } catch (e: Exception) {
            Toast.makeText(activity, L.t("Could not share this file", "تعذّرت مشاركة هذا الملف"), Toast.LENGTH_LONG).show()
        }
    }

    fun sendText(activity: Activity, text: String, title: String) {
        activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title))
    }
}
