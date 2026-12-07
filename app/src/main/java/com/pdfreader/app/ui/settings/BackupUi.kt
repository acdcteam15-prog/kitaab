package com.pdfreader.app.ui.settings

import com.pdfreader.app.ui.base.L

import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.KitaabApplication
import com.pdfreader.app.data.backup.BackupManager
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The L.t("Backup & restore", "النسخ الاحتياطي والاستعادة") dialogs (they used to be in the Home menu). */
object BackupUi {

    fun show(activity: AppCompatActivity, prefs: PreferenceManager) {
        val backup = BackupManager(activity)
        val last = prefs.lastBackupAt
        val lastText = if (last > 0) L.t("Last backup: ", "آخر نسخة احتياطية: ") + SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(last))
                       else L.t("No backup yet", "لا توجد نسخة احتياطية بعد")
        AlertDialog.Builder(activity)
            .setTitle(L.t("Backup & restore", "النسخ الاحتياطي والاستعادة"))
            .setMessage(L.t("$lastText\n\nBacks up progress, markers, finished books, bookmarks, highlights & notes to your Google Drive. ", "$lastText\n\nيحفظ التقدم والعلامات والكتب المنتهية والإشارات والتظليلات والملاحظات في Google Drive. ") +
                L.t("A backup is also made automatically every week.\n\nRestoring merges - it never overwrites newer reading.", "تُؤخذ نسخة احتياطية تلقائيًا كل أسبوع.\n\nالاستعادة تدمج ولا تستبدل قراءة أحدث."))
            .setPositiveButton(L.t("Back up now", "نسخ احتياطي الآن")) { _, _ ->
                Toast.makeText(activity, L.t("Backing up...", "جارٍ النسخ الاحتياطي..."), Toast.LENGTH_SHORT).show()
                activity.lifecycleScope.launch {
                    backup.backupNow().fold(
                        onSuccess = { Toast.makeText(activity, L.t("Backup saved to Drive", "تم حفظ النسخة في Drive"), Toast.LENGTH_SHORT).show() },
                        onFailure = { Toast.makeText(activity, L.t("Backup failed: ${it.message}", "فشل النسخ الاحتياطي: ${it.message}"), Toast.LENGTH_LONG).show() }
                    )
                }
            }
            .setNeutralButton("Restore...") { _, _ -> showRestoreList(activity, backup) }
            .setNegativeButton(L.t("Close", "إغلاق"), null)
            .show()
    }

    private fun showRestoreList(activity: AppCompatActivity, backup: BackupManager) {
        activity.lifecycleScope.launch {
            val items = try { backup.list() } catch (e: Exception) { emptyList() }
            if (items.isEmpty()) {
                Toast.makeText(activity, L.t("No backups found on Drive", "لا توجد نسخ احتياطية في Drive"), Toast.LENGTH_SHORT).show()
                return@launch
            }
            val sdf = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())
            val labels = items.map { "${sdf.format(Date(it.time))}   -   ${it.sizeBytes / 1024} KB" }.toTypedArray()
            AlertDialog.Builder(activity)
                .setTitle(L.t("Restore from backup", "الاستعادة من نسخة احتياطية"))
                .setItems(labels) { _, i ->
                    AlertDialog.Builder(activity)
                        .setTitle("Restore ${labels[i].substringBefore("   ")}?")
                        .setMessage(L.t("Anything newer on this phone is kept. Restored items will sync to your other device.", "يبقى كل ما هو أحدث على هذا الهاتف. تُزامَن العناصر المستعادة مع جهازك الآخر."))
                        .setPositiveButton(L.t("Restore", "استعادة")) { _, _ ->
                            activity.lifecycleScope.launch {
                                backup.restore(items[i].fileId).fold(
                                    onSuccess = { r ->
                                        (activity.application as KitaabApplication).requestSync("restore")
                                        AlertDialog.Builder(activity).setTitle(L.t("Restore complete", "اكتملت الاستعادة"))
                                            .setMessage(L.t("Books: ${r.progress}\nBookmarks: ${r.bookmarks}\n", "الكتب: ${r.progress}\nالعلامات: ${r.bookmarks}\n") +
                                                L.t("Highlights & notes: ${r.highlights}\nCategories: ${r.categories}\n\n", "التظليلات والملاحظات: ${r.highlights}\nالتصنيفات: ${r.categories}\n\n") +
                                                L.t("(Items already up to date were left as they are.)", "(العناصر المحدّثة أصلًا تُركت كما هي.)"))
                                            .setPositiveButton("OK", null).show()
                                    },
                                    onFailure = { Toast.makeText(activity, L.t("Restore failed: ${it.message}", "فشلت الاستعادة: ${it.message}"), Toast.LENGTH_LONG).show() }
                                )
                            }
                        }
                        .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
                }
                .setNegativeButton(L.t("Close", "إغلاق"), null).show()
        }
    }
}
