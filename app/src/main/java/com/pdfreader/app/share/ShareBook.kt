package com.pdfreader.app.share

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.data.model.Highlight
import com.pdfreader.app.data.model.prettyTitle
import com.pdfreader.app.data.pdf.cleanBookName
import com.pdfreader.app.data.repository.LocalBooks
import com.pdfreader.app.data.repository.ProgressRepository
import com.pdfreader.app.data.sync.DriveStore
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.SheetDialog
import com.pdfreader.app.update.UpdateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Everything that can be sent from a book: the PDF, a Google Drive link, a progress picture, a highlighted passage. */
internal object ShareBook {

    fun show(act: AppCompatActivity, bookId: String, bookName: String, localPath: String?, owner: String) {
        val file = localPath?.let { File(it) }?.takeIf { it.exists() }
        val store = DriveStore(act)
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (file != null) actions += L.t("📄 Send the PDF", "📄 إرسال ملف PDF") to {
            ShareFiles.send(act, file, "application/pdf", cleanBookName(prettyTitle(bookName)) + ".pdf", L.t("Send the book", "إرسال الكتاب"))
        }
        if (!LocalBooks.isLocal(bookId)) {
            actions += L.t("🔗 Send a Google Drive link", "🔗 إرسال رابط Google Drive") to { confirmLink(act, store, bookId, bookName) }
            if (store.isLinkShared(bookId)) actions += L.t("⛔ Turn off the link", "⛔ إيقاف الرابط") to { stopLink(act, store, bookId) }
        }
        actions += L.t("🖼 Share my progress", "🖼 مشاركة تقدّمي") to { progress(act, bookId, bookName, owner) }
        SheetDialog.Builder(act).setTitle(L.t("Share this book", "مشاركة هذا الكتاب"))
            .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun toast(act: AppCompatActivity, text: String) = Toast.makeText(act, text, Toast.LENGTH_LONG).show()

    private fun confirmLink(act: AppCompatActivity, store: DriveStore, bookId: String, bookName: String) {
        if (store.isLinkShared(bookId)) { sendLink(act, store, bookId, bookName); return }
        SheetDialog.Builder(act).setTitle(L.t("Create a link to this book?", "إنشاء رابط لهذا الكتاب؟"))
            .setMessage(L.t("Anyone who has the link will be able to open and download this one PDF from your Google Drive. The rest of your Drive stays private, and you can turn the link off here at any time.",
                "كل من لديه الرابط سيتمكن من فتح ملف PDF هذا وحده وتنزيله من Google Drive الخاص بك. يبقى باقي ملفاتك خاصًا، ويمكنك إيقاف الرابط من هنا في أي وقت."))
            .setPositiveButton(L.t("Create the link", "إنشاء الرابط")) { _, _ -> sendLink(act, store, bookId, bookName) }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun sendLink(act: AppCompatActivity, store: DriveStore, bookId: String, bookName: String) = online(act, store) { drive ->
        val link = withContext(Dispatchers.IO) { store.shareLink(drive, bookId) }
        val get = UpdateRepository(act).let { if (it.repo.isEmpty()) "" else "\n" + L.t("Get Booky: ", "تنزيل Booky: ") + it.releasesPageUrl + "/latest" }
        ShareFiles.sendText(act, "📖 " + prettyTitle(bookName) + "\n" + link + "\n\n" +
            L.t("In Booky: copy this message, then Library › + › From a Google Drive link.", "في Booky: انسخ هذه الرسالة، ثم المكتبة ‹ + ‹ من رابط Google Drive.") + get,
            L.t("Send the link", "إرسال الرابط"))
    }

    private fun stopLink(act: AppCompatActivity, store: DriveStore, bookId: String) = online(act, store) { drive ->
        withContext(Dispatchers.IO) { store.stopLink(drive, bookId) }
        toast(act, L.t("The link no longer works", "لم يعد الرابط يعمل"))
    }

    private fun online(act: AppCompatActivity, store: DriveStore, work: suspend (com.google.api.services.drive.Drive) -> Unit) {
        val drive = store.driveService()
        if (drive == null || !store.isOnline()) { toast(act, L.t("This needs internet and your Google Drive", "يتطلب ذلك اتصالًا بالإنترنت وGoogle Drive")); return }
        act.lifecycleScope.launch {
            try { work(drive) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                toast(act, L.t("Google Drive refused: ${e.message?.take(120)}", "رفض Google Drive الطلب: ${e.message?.take(120)}"))
            }
        }
    }

    private fun progress(act: AppCompatActivity, bookId: String, bookName: String, owner: String) = picture(act) {
        val repo = ProgressRepository(act)
        val p = repo.getProgressLocal(bookId, owner) ?: com.pdfreader.app.data.model.ReadingProgress(bookId = bookId, ownerName = owner)
        val cover = File(File(act.getExternalFilesDir(null), "thumbs"), "$bookId.png").takeIf { it.exists() } ?: repo.archivedCoverFile(bookId)
        ShareCards.progress(act, bookName, cover, p)
    }

    /** The highlighted passage as a picture. */
    fun quote(act: AppCompatActivity, bookName: String, localPath: String, h: Highlight) = picture(act) { ShareCards.quote(act, File(localPath), h, bookName) }

    private fun picture(act: AppCompatActivity, draw: suspend () -> android.graphics.Bitmap) {
        act.lifecycleScope.launch {
            val file = try {
                withContext(Dispatchers.Default) { val b = draw(); ShareFiles.savePicture(act, b).also { b.recycle() } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { null } catch (e: OutOfMemoryError) { null }
            if (file == null) toast(act, L.t("Could not make the picture", "تعذّر إنشاء الصورة"))
            else ShareFiles.send(act, file, "image/png", "Booky.png", L.t("Share the picture", "مشاركة الصورة"))
        }
    }
}
