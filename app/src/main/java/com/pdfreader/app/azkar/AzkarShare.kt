package com.pdfreader.app.azkar

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.core.content.FileProvider
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.ui.base.L
import java.io.File

/** One card of a list the reader shows (a section, or the favourites from several sections). */
internal class AzkarEntry(val section: String, val index: Int, val card: ACard, val main: String, val source: String?)

/** Draws a card to a picture in the chosen theme (with its hadith and source) and hands it to the share sheet. */
internal object AzkarShare {
    fun share(ctx: Context, th: QTheme, e: AzkarEntry) {
        try {
            val w = 1080; val h = 1920
            val handle = AzkarPage.build(ctx, th, e.card, e.main, e.source, 0.62f, onTap = null)
            val v = handle.root
            handle.refresh(0)
            v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(th.bg)
            v.draw(c)
            val dir = File(ctx.cacheDir, "azkar_share").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val f = File(dir, "azkar-${System.currentTimeMillis()}.png")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", f)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, AzkarNotes.strip(e.main).replace("﴿", "").replace("﴾", ""))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(send, L.t("Share this card", "مشاركة البطاقة")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (ex: Exception) {
            android.widget.Toast.makeText(ctx, L.t("Could not make the picture", "تعذّر إنشاء الصورة"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
