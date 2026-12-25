package com.pdfreader.app.ui.setup

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.pdfreader.app.R
import com.pdfreader.app.data.pdf.BookImport
import com.pdfreader.app.data.repository.LocalBooks
import com.pdfreader.app.data.sync.DriveAccess
import com.pdfreader.app.data.sync.DriveStore
import com.pdfreader.app.databinding.ActivitySettingsBinding
import com.pdfreader.app.quran.QTheme
import com.pdfreader.app.quran.QuranThemes
import com.pdfreader.app.quran.accentFill
import com.pdfreader.app.quran.rounded
import com.pdfreader.app.ui.auth.SignInActivity
import com.pdfreader.app.ui.base.BaseActivity
import com.pdfreader.app.ui.base.L
import com.pdfreader.app.ui.base.SheetDialog
import com.pdfreader.app.ui.base.TextStyle
import com.pdfreader.app.ui.home.LibraryActivity
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Set up my books": four short steps for somebody new. 1 where the books are kept, 2 add the first books,
 * 3 how pages turn, 4 done. Shown once after the first start, and always in Settings and on an empty Library.
 */
class BookSetupActivity : BaseActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PreferenceManager
    private lateinit var th: QTheme
    private var step = 0
    private val added = ArrayList<String>()
    private var busy = false

    private val d get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private val line get() = (th.inkSoft and 0x00FFFFFF) or 0x33000000

    private val pick = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) addPicked(uris) }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() { step--; render() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = PreferenceManager(this)
        prefs.bookSetupSeen = true
        step = savedInstanceState?.getInt("step") ?: intent.getIntExtra(EXTRA_STEP, 0)
        savedInstanceState?.getStringArrayList("added")?.let { added.addAll(it) }
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        th = QuranThemes.current(this)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply { setDisplayHomeAsUpEnabled(true); title = L.t("Set up my books", "إعداد كتبي") }
        onBackPressedDispatcher.addCallback(this, back)
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("step", step); outState.putStringArrayList("added", added)
    }

    // ── Page ─────────────────────────────────────────────────────────────────

    private fun render() {
        back.isEnabled = step > 0
        val root = binding.settingsRoot
        root.removeAllViews()
        root.addView(dots())
        when (step) { 0 -> where(root); 1 -> books(root); 2 -> pages(root); else -> done(root) }
        TextStyle.apply(root, this)
        for (i in 1 until root.childCount) root.getChildAt(i).apply {
            alpha = 0f; translationY = 14 * d
            animate().alpha(1f).translationY(0f).setStartDelay(i * 30L).setDuration(240).start()
        }
        (root.parent as? android.widget.ScrollView)?.scrollTo(0, 0)
    }

    private fun dots(): View = LinearLayout(this).apply {
        contentDescription = L.t("Step ${step + 1} of $STEPS", "الخطوة ${step + 1} من $STEPS")
        for (i in 0 until STEPS) addView(View(this@BookSetupActivity).apply {
            background = rounded(if (i <= step) th.accent else line, 3f, this@BookSetupActivity)
        }, LinearLayout.LayoutParams(0, dp(5), 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
    }

    private fun where(root: LinearLayout) {
        title(root, L.t("Where your books are kept", "أين تُحفظ كتبك"))
        if (prefs.isGuest) {
            body(root, L.t("Now: on this phone only. You can read straight away without an account. If you remove Booky or change your phone, these books and your progress are lost.",
                "الآن: على هذا الهاتف فقط. يمكنك القراءة فورًا بلا حساب. إذا حذفت Booky أو غيّرت هاتفك فستفقد هذه الكتب وتقدّمك."))
            card(root, R.drawable.ic_q_cloud, L.t("Connect my Google Drive", "ربط Google Drive الخاص بي"),
                L.t("Your books are saved in your own Drive, and you can continue on another phone from the same page.", "تُحفظ كتبك في Drive الخاص بك، وتتابع على هاتف آخر من الصفحة نفسها.")) {
                startActivity(SignInActivity.connect(this, thenSetup = true))
            }
            next(root, L.t("Keep them on this phone", "إبقاؤها على هذا الهاتف"))
        } else {
            body(root, L.t("In your own Google Drive. Nobody else can see them.", "في Google Drive الخاص بك. لا يراها أحد غيرك."))
            path(root)
            body(root, L.t("Booky made this folder for you. It also keeps your page, bookmarks and highlights there, so another phone with the same Google account continues where you stopped.",
                "أنشأ Booky هذا المجلد لك، ويحفظ فيه أيضًا صفحتك وإشاراتك وتظليلاتك، فيتابع أي هاتف آخر بالحساب نفسه من حيث توقفت."))
            next(root)
        }
    }

    private fun books(root: LinearLayout) {
        title(root, L.t("Add your books", "أضف كتبك"))
        body(root, L.t("Booky reads PDF files. Choose a way:", "يقرأ Booky ملفات PDF. اختر طريقة:"))
        card(root, R.drawable.ic_q_library, L.t("From this phone", "من هذا الهاتف"), L.t("Pick one or more PDF files.", "اختر ملف PDF أو أكثر.")) {
            if (!busy) runCatching { pick.launch(arrayOf("application/pdf")) }
                .onFailure { Toast.makeText(this, L.t("This phone has no file picker", "لا يوجد منتقي ملفات في هذا الهاتف"), Toast.LENGTH_LONG).show() }
        }
        card(root, R.drawable.ic_q_download, L.t("From a Google Drive link", "من رابط Google Drive"), L.t("Paste the link a friend sent you.", "الصق الرابط الذي أرسله لك صديقك.")) {
            if (!busy) AddFromLink.ask(this) { staged -> addStaged(listOf(staged), 0) }
        }
        if (!prefs.isGuest) card(root, R.drawable.ic_q_cloud, L.t("My PDFs are already in Google Drive", "ملفاتي موجودة في Google Drive"),
            L.t("Copy them into your Booky folder.", "انسخها إلى مجلد Booky الخاص بك.")) { alreadyInDrive() }
        if (added.isNotEmpty()) {
            body(root, L.t("Added:", "أُضيف:"))
            added.forEach { body(root, "✓  $it", small = true) }
        }
        next(root, if (added.isEmpty()) L.t("Later", "لاحقًا") else null)
    }

    private fun pages(root: LinearLayout) {
        title(root, L.t("How do your books open?", "كيف تُفتح كتبك؟"))
        body(root, L.t("You can change this inside any book, from the menu.", "يمكنك تغيير ذلك داخل أي كتاب من القائمة."))
        for ((rtl, name, sub) in listOf(
            Triple(true, L.t("Arabic books", "كتب عربية"), L.t("Pages go from right to left", "الصفحات من اليمين إلى اليسار")),
            Triple(false, L.t("English and other books", "كتب إنجليزية وغيرها"), L.t("Pages go from left to right", "الصفحات من اليسار إلى اليمين"))))
            card(root, if (prefs.rtlPageOrder == rtl) R.drawable.ic_q_check else R.drawable.ic_q_book, name, sub, prefs.rtlPageOrder == rtl) { prefs.rtlPageOrder = rtl; render() }
        next(root)
    }

    private fun done(root: LinearLayout) {
        title(root, L.t("You're ready", "أنت جاهز"))
        val tips = ArrayList<String>()
        if (!prefs.isGuest) tips += L.t("Tap ⬇ on a book to download it, then tap its cover to read.", "اضغط ⬇ على الكتاب لتنزيله، ثم اضغط غلافه للقراءة.")
        tips += L.t("Tap + in the Library to add more books.", "اضغط + في المكتبة لإضافة المزيد.")
        tips += L.t("Hold a line in a book to leave your marker there.", "اضغط مطولًا على سطر في الكتاب لوضع علامتك.")
        tips += L.t("Hold a book's cover to share it.", "اضغط مطولًا على غلاف الكتاب لمشاركته.")
        tips.forEach { body(root, "•  $it") }
        button(root, L.t("Open my library", "افتح مكتبتي"), true) { startActivity(Intent(this, LibraryActivity::class.java)); finish() }
        if (added.isEmpty()) button(root, L.t("Add a book first", "أضف كتابًا أولًا"), false) { step = 1; render() }
    }

    // ── Building blocks ──────────────────────────────────────────────────────

    private fun LinearLayout.put(v: View, top: Int) =
        addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })

    private fun title(root: LinearLayout, s: String) = root.put(TextView(this).apply {
        text = s; textSize = 23f; setTextColor(th.ink); typeface = TextStyle.face(this@BookSetupActivity, true)
    }, 26)

    private fun body(root: LinearLayout, s: String, small: Boolean = false) = root.put(TextView(this).apply {
        text = s; textSize = if (small) 14f else 15.5f; setTextColor(if (small) th.inkSoft else th.ink); setLineSpacing(0f, 1.2f)
    }, if (small) 4 else 12)

    private fun path(root: LinearLayout) = root.put(TextView(this).apply {
        text = "My Drive / books / ${prefs.currentUser}"
        textSize = 15f; setTextColor(th.accent); textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.CENTER
        background = rounded(th.surface, 14f, this@BookSetupActivity, line, 1f); setPadding(dp(14), dp(14), dp(14), dp(14))
    }, 14)

    private fun card(root: LinearLayout, icon: Int, name: String, sub: String, selected: Boolean = false, click: () -> Unit) {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(68); isClickable = true; isFocusable = true; isSelected = selected
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(th.surface, 18f, this@BookSetupActivity, if (selected) th.accent else line, if (selected) 2f else 1f)
            setOnClickListener { click() }
        }
        row.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(th.accent) }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(16) })
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@BookSetupActivity).apply { text = name; textSize = 16f; setTextColor(th.ink); typeface = TextStyle.face(this@BookSetupActivity, true) })
            addView(TextView(this@BookSetupActivity).apply { text = sub; textSize = 13f; setTextColor(th.inkSoft) })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.put(row, 12)
    }

    private fun button(root: LinearLayout, label: String, main: Boolean, click: () -> Unit) = root.put(TextView(this).apply {
        text = label; textSize = 16f; gravity = Gravity.CENTER; minHeight = dp(52); typeface = TextStyle.face(this@BookSetupActivity, true)
        setTextColor(if (main) th.onAccent else th.ink)
        background = if (main) accentFill(th.accent, 26f, this@BookSetupActivity) else rounded(th.surface, 26f, this@BookSetupActivity, line, 1f)
        setOnClickListener { click() }
    }, if (main) 28 else 12)

    private fun next(root: LinearLayout, label: String? = null) =
        button(root, label ?: L.t("Next", "التالي"), true) { if (!busy) { step++; render() } }

    // ── Adding ───────────────────────────────────────────────────────────────

    private fun addPicked(uris: List<Uri>) {
        busy = true
        val wait = SheetDialog.Builder(this).setCancelable(false).setMessage(L.t("Adding ${uris.size} file(s)…", "جارٍ إضافة ${uris.size} ملف…")).show()
        lifecycleScope.launch {
            try {
                val (ok, bad) = withContext(Dispatchers.IO) {
                    uris.map { u -> runCatching { BookImport.fromUri(applicationContext, u) }.getOrNull() }.partition { it != null }
                }
                addStaged(ok.filterNotNull(), bad.size)
            } finally { busy = false; if (wait.isShowing) wait.dismiss() }
        }
    }

    private fun addStaged(list: List<BookImport.Staged>, failed: Int) {
        val owner = prefs.currentUser
        lifecycleScope.launch {
            val done = withContext(Dispatchers.IO) {
                list.filter { s -> runCatching { LocalBooks.add(applicationContext, s.file, s.name, owner) }.onFailure { s.file.delete() }.isSuccess }
            }
            added += done.map { it.name }
            val lost = failed + list.size - done.size
            if (lost > 0) Toast.makeText(this@BookSetupActivity, L.t("$lost file(s) could not be added", "تعذّرت إضافة $lost ملف"), Toast.LENGTH_LONG).show()
            render()
        }
    }

    // ── PDFs that are already in Drive ───────────────────────────────────────

    private fun alreadyInDrive() {
        if (!DriveAccess.hasFull(this)) {
            SheetDialog.Builder(this).setTitle(L.t("Let Booky see those files?", "السماح لـ Booky برؤية هذه الملفات؟"))
                .setMessage(L.t("Booky can now see only the books you add in the app. To find PDFs that you put in the folder yourself, Google asks you to allow access to all of your Drive. Google may show a warning that it has not checked this app.\n\nThe simpler way is \"From this phone\": the file picker there can open Google Drive too.",
                    "يرى Booky الآن الكتب التي تضيفها من التطبيق فقط. ليجد ملفات PDF التي وضعتها بنفسك في المجلد، يطلب Google السماح بالوصول إلى كل ملفات Drive. وقد يعرض Google تحذيرًا بأنه لم يتحقق من هذا التطبيق.\n\nالأسهل هو «من هذا الهاتف»: منتقي الملفات هناك يفتح Google Drive أيضًا."))
                .setPositiveButton(L.t("Continue to Google", "المتابعة إلى Google")) { _, _ -> DriveAccess.request(this, RC_FULL, DriveAccess.FULL) }
                .setNegativeButton(L.t("Not now", "ليس الآن"), null).show()
            return
        }
        SheetDialog.Builder(this).setTitle(L.t("Copy your PDFs into the folder", "انسخ ملفاتك إلى المجلد"))
            .setMessage(L.t("1. Open Google Drive.\n2. Move or upload your PDFs into books / ${prefs.currentUser}.\n3. Come back and pull the Library down to refresh.",
                "١. افتح Google Drive.\n٢. انقل ملفات PDF أو ارفعها إلى books / ${prefs.currentUser}.\n٣. ارجع واسحب المكتبة إلى الأسفل للتحديث."))
            .setPositiveButton(L.t("Open my folder", "افتح مجلدي")) { _, _ -> openFolder() }
            .setNegativeButton(L.t("Close", "إغلاق"), null).show()
    }

    private fun openFolder() {
        lifecycleScope.launch {
            val id = withContext(Dispatchers.IO) {
                runCatching { DriveStore(applicationContext).let { s -> s.driveService()?.let { s.ensureUserFolder(it, prefs.currentUser) } } }.getOrNull()
            }
            if (id == null) Toast.makeText(this@BookSetupActivity, L.t("Could not reach Google Drive", "تعذّر الوصول إلى Google Drive"), Toast.LENGTH_LONG).show()
            else runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://drive.google.com/drive/folders/$id"))) }
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != RC_FULL) return
        DriveStore(this).forgetFolders()
        if (resultCode == Activity.RESULT_OK && DriveAccess.hasFull(this)) alreadyInDrive()
        else Toast.makeText(this, L.t("Not allowed. Nothing changed.", "لم يُسمح بذلك. لم يتغير شيء."), Toast.LENGTH_LONG).show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    companion object {
        private const val STEPS = 4
        private const val RC_FULL = 1002
        private const val EXTRA_STEP = "step"
        fun intent(ctx: Context, step: Int = 0): Intent = Intent(ctx, BookSetupActivity::class.java).putExtra(EXTRA_STEP, step)
    }
}
