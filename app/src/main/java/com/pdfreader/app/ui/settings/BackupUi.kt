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
        com.pdfreader.app.ui.base.SheetDialog.Builder(activity)
            .setTitle(L.t("Backup & restore", "النسخ الاحتياطي والاستعادة"))
            .setMessage(L.t("$lastText\n\nBacks up progress, markers, finished books, bookmarks, highlights & notes, shelves, the Quran position, azkar, Rawatib and prayer settings to your Google Drive. ", "$lastText\n\nيحفظ التقدم والعلامات والكتب المنتهية والإشارات والتظليلات والملاحظات وموضع القرآن والأذكار والرواتب وإعدادات الصلاة في Google Drive. ") +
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
            .setNeutralButton(L.t("Restore...", "استعادة...")) { _, _ -> showRestoreList(activity, backup) }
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
            com.pdfreader.app.ui.base.SheetDialog.Builder(activity)
                .setTitle(L.t("Restore from backup", "الاستعادة من نسخة احتياطية"))
                .setItems(labels) { _, i ->
                    activity.lifecycleScope.launch {
                        Toast.makeText(activity, L.t("Reading the backup...", "جارٍ قراءة النسخة..."), Toast.LENGTH_SHORT).show()
                        backup.preview(items[i].fileId).fold(
                            onSuccess = { pv -> confirmRestore(activity, backup, items[i].fileId, labels[i].substringBefore("   "), pv) },
                            onFailure = { Toast.makeText(activity, L.t("Could not read the backup: ${it.message}", "تعذّرت قراءة النسخة: ${it.message}"), Toast.LENGTH_LONG).show() }
                        )
                    }
                }
                .setNegativeButton(L.t("Close", "إغلاق"), null).show()
        }
    }

    private fun confirmRestore(activity: AppCompatActivity, backup: BackupManager, fileId: String, label: String, pv: BackupManager.Preview) {
        val what = L.t("This backup has:\n", "تحتوي هذه النسخة على:\n") +
            L.t("• ${pv.books} books with reading progress\n• ${pv.bookmarks} bookmarks\n• ${pv.highlights} highlights and notes\n• ${pv.shelves} shelf entries\n",
                "• ${pv.books} كتبًا مع تقدم القراءة\n• ${pv.bookmarks} إشارات\n• ${pv.highlights} تظليلات وملاحظات\n• ${pv.shelves} عناصر في الأرفف\n") +
            (if (pv.hasQuran) L.t("• Quran position, marks and notes\n", "• موضع القرآن وعلاماته وملاحظاته\n") else "") +
            (if (pv.hasWorship) L.t("• Azkar, Rawatib and prayer settings\n", "• الأذكار والرواتب وإعدادات الصلاة\n") else "") +
            (if (pv.device.isNotBlank()) L.t("\nFrom: ${pv.device}\n", "\nمن: ${pv.device}\n") else "") + "\n" +
            L.t("Anything newer on this phone is kept. Restored items will sync to your other device.", "يبقى كل ما هو أحدث على هذا الهاتف. تُزامَن العناصر المستعادة مع جهازك الآخر.")
        com.pdfreader.app.ui.base.SheetDialog.Builder(activity)
            .setTitle(L.t("Restore $label?", "استعادة $label؟"))
            .setMessage(what)
            .setPositiveButton(L.t("Restore", "استعادة")) { _, _ ->
                activity.lifecycleScope.launch {
                    backup.restore(fileId).fold(
                        onSuccess = { r ->
                            (activity.application as KitaabApplication).requestSync("restore")
                            com.pdfreader.app.ui.base.SheetDialog.Builder(activity).setTitle(L.t("Restore complete", "اكتملت الاستعادة"))
                                .setMessage(L.t("Books: ${r.progress}\nBookmarks: ${r.bookmarks}\n", "الكتب: ${r.progress}\nالإشارات: ${r.bookmarks}\n") +
                                    L.t("Highlights & notes: ${r.highlights}\nShelves: ${r.categories}\n", "التظليلات والملاحظات: ${r.highlights}\nالأرفف: ${r.categories}\n") +
                                    (if (r.quran) L.t("Quran: updated\n", "القرآن: تم التحديث\n") else "") +
                                    (if (r.worship > 0) L.t("Azkar, Rawatib and prayer: updated\n", "الأذكار والرواتب والصلاة: تم التحديث\n") else "") +
                                    L.t("\n(Items already up to date were left as they are.)", "\n(العناصر المحدّثة أصلًا تُركت كما هي.)"))
                                .setPositiveButton(L.t("OK", "حسنًا"), null).show()
                        },
                        onFailure = { Toast.makeText(activity, L.t("Restore failed: ${it.message}", "فشلت الاستعادة: ${it.message}"), Toast.LENGTH_LONG).show() }
                    )
                }
            }
            .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
    }
}
