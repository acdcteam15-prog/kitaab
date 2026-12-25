package com.pdfreader.app.share

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.pdfreader.app.BuildConfig
import com.pdfreader.app.databinding.ActivitySettingsBinding
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.TextStyle
import com.pdfreader.app.update.UpdateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings → Invite a friend: a QR code and a link to download Booky, or the app file itself. */
class InviteActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply { setDisplayHomeAsUpEnabled(true); title = L.t("Invite a friend", "دعوة صديق") }
        val th = QuranThemes.current(this)
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val root = binding.settingsRoot

        fun text(s: String, size: Float, color: Int, bold: Boolean = false, top: Int = 0) = root.addView(TextView(this).apply {
            text = s; textSize = size; setTextColor(color); gravity = Gravity.CENTER; typeface = TextStyle.face(this@InviteActivity, bold)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })

        fun button(label: String, main: Boolean, click: () -> Unit) = root.addView(TextView(this).apply {
            text = label; textSize = 15.5f; gravity = Gravity.CENTER; minHeight = dp(50)
            typeface = TextStyle.face(this@InviteActivity, true)
            setTextColor(if (main) th.onAccent else th.ink)
            background = if (main) accentFill(th.accent, 25f, this@InviteActivity)
                else rounded(th.surface, 25f, this@InviteActivity, (th.inkSoft and 0x00FFFFFF) or 0x33000000, 1f)
            setOnClickListener { click() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        val updates = UpdateRepository(this)
        val link = if (updates.repo.isEmpty()) null else updates.releasesPageUrl + "/latest"
        if (link != null) {
            text(L.t("Scan with a phone camera", "امسح الرمز بكاميرا الهاتف"), 20f, th.ink, true, 8)
            root.addView(ImageView(this).apply {
                setImageBitmap(qr(link)); contentDescription = L.t("QR code to download Booky", "رمز QR لتنزيل Booky")
                background = rounded(Color.WHITE, 24f, this@InviteActivity); setPadding(dp(18), dp(18), dp(18), dp(18))
            }, LinearLayout.LayoutParams(dp(250), dp(250)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(18) })
            text(L.t("Then tap the file that ends in .apk and install it.", "ثم اضغط الملف الذي ينتهي بـ .apk وثبّته."), 14f, th.inkSoft, top = 16)
            button(L.t("Send the link", "إرسال الرابط"), true) { ShareFiles.sendText(this, message(link), L.t("Invite a friend", "دعوة صديق")) }
            button(L.t("Copy the link", "نسخ الرابط"), false) {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Booky", link))
                Toast.makeText(this, L.t("Copied", "تم النسخ"), Toast.LENGTH_SHORT).show()
            }
        }
        var copying = false
        button(L.t("Send the app file", "إرسال ملف التطبيق"), link == null) {
            if (copying) return@button
            copying = true
            Toast.makeText(this, L.t("Preparing the file…", "جارٍ تجهيز الملف…"), Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val name = "Booky-${BuildConfig.VERSION_NAME}.apk"
                val file = withContext(Dispatchers.IO) { runCatching { ShareFiles.copyApp(this@InviteActivity, name) }.getOrNull() }
                copying = false
                if (file == null) Toast.makeText(this@InviteActivity, L.t("Could not prepare the file", "تعذّر تجهيز الملف"), Toast.LENGTH_LONG).show()
                else ShareFiles.send(this@InviteActivity, file, "application/vnd.android.package-archive", name, L.t("Send Booky", "إرسال Booky"))
            }
        }
        text(L.t("Works on 64-bit phones with Android 8 or newer. Your friend's books and progress are their own: they stay on their phone, or in their own Google Drive.",
            "يعمل على هواتف ٦٤ بت بنظام Android 8 أو أحدث. كتب صديقك وتقدّمه له وحده: تبقى على هاتفه أو في Google Drive الخاص به."), 13f, th.inkSoft, top = 22)
        TextStyle.apply(root, this)
    }

    private fun message(link: String) = L.t(
        "I read my books with Booky: PDF books, Quran, prayer times and azkar. Download it here:\n$link",
        "أقرأ كتبي مع Booky: كتب PDF والقرآن ومواقيت الصلاة والأذكار. حمّله من هنا:") + if (L.isAr()) "\n$link" else ""

    private fun qr(link: String): Bitmap {
        val size = 640
        val m = QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size) { if (m.get(it % size, it / size)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
