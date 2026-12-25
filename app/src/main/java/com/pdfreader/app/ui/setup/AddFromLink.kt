package com.pdfreader.app.ui.setup

import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.data.pdf.BookImport
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.SheetDialog
import com.pdfreader.app.ui.base.ThemeColors
import com.pdfreader.app.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "From a Google Drive link": paste the message a friend sent, and the PDF is fetched. */
internal object AddFromLink {

    fun ask(act: AppCompatActivity, onReady: (BookImport.Staged) -> Unit) {
        val p = (24 * act.resources.displayMetrics.density).toInt()
        // Only read after the person asked for this page, and only used when it really holds a Drive link
        val copied = runCatching {
            (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(act)?.toString()
        }.getOrNull()?.let { BookImport.driveId(it) }
        val input = EditText(act).apply {
            hint = "https://drive.google.com/file/d/…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_VARIATION_URI
            maxLines = 4; textDirection = View.TEXT_DIRECTION_LTR
            if (copied != null) setText("https://drive.google.com/file/d/$copied/view")
        }
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(p, p / 3, p, 0); addView(input) }
        SheetDialog.Builder(act).setTitle(L.t("Paste the Google Drive link", "الصق رابط Google Drive"))
            .setView(box)
            .setPositiveButton(L.t("Get the book", "جلب الكتاب")) { _, _ ->
                val id = BookImport.driveId(input.text.toString())
                if (id == null) message(act, L.t("That is not a link to a Google Drive file.", "هذا ليس رابطًا لملف في Google Drive.")) else fetch(act, id, onReady)
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }

    private fun message(act: AppCompatActivity, text: String) {
        if (act.isFinishing) return
        SheetDialog.Builder(act).setMessage(text).setPositiveButton(L.t("OK", "حسنًا"), null).show()
    }

    private fun fetch(act: AppCompatActivity, id: String, onReady: (BookImport.Staged) -> Unit) {
        val p = (24 * act.resources.displayMetrics.density).toInt()
        val label = TextView(act).apply { textSize = 15f; setTextColor(ThemeColors.get(act, R.attr.kTextPrimary)); text = L.t("Fetching the book…", "جارٍ جلب الكتاب…") }
        val bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true; max = 100 }
        val busy = SheetDialog.Builder(act).setCancelable(false)
            .setView(LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(p, p, p, p); addView(label); addView(bar) }).show()
        act.lifecycleScope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    runCatching {
                        BookImport.fromDriveLink(act.applicationContext, id) { pct ->
                            act.runOnUiThread { if (pct >= 0) { bar.isIndeterminate = false; bar.progress = pct } }
                        }
                    }
                }
            } finally { if (busy.isShowing) busy.dismiss() }
            result.fold(onSuccess = onReady, onFailure = { e ->
                if (e is CancellationException) throw e
                message(act, if (e is java.net.UnknownHostException || e is java.net.SocketTimeoutException) L.t("No internet connection", "لا يوجد اتصال بالإنترنت") else e.message ?: e.javaClass.simpleName)
            })
        }
    }
}
