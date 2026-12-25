package com.pdfreader.app.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.api.services.drive.model.Permission
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.http.InputStreamContent
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.model.File as DriveFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Low-level Drive file operations used by sync: find by name, download, upload
 * (create/update), and a modified-time cache so unchanged files are never re-downloaded.
 * No sync rules live here — see [SyncMerge] and ProgressRepository.
 */
class DriveStore(private val context: Context) {

    fun esc(s: String) = s.replace("\\", "\\\\").replace("'", "\\'")

    private val driveMeta get() = context.getSharedPreferences("drive_file_meta", Context.MODE_PRIVATE)

    fun listByName(drive: Drive, name: String): List<DriveFile> =
        drive.files().list()
            .setQ("name = '${esc(name)}' and trashed = false")
            .setFields("files(id, modifiedTime)").setSpaces("drive").execute().files ?: emptyList()

    fun download(drive: Drive, fileId: String): String {
        val out = ByteArrayOutputStream()
        drive.files().get(fileId).executeMediaAndDownloadTo(out)
        return out.toString(Charsets.UTF_8.name())
    }

    /** Upload (create or update). Returns the new modifiedTime (ms) or 0. */
    fun uploadJson(drive: Drive, fileName: String, json: String): Long {
        val content  = InputStreamContent("application/json", ByteArrayInputStream(json.toByteArray(Charsets.UTF_8)))
        val existing = listByName(drive, fileName)
        val result = if (existing.isNotEmpty())
            drive.files().update(existing[0].id, null, content).setFields("id, modifiedTime").execute()
        else
            drive.files().create(DriveFile().apply { name = fileName }, content).setFields("id, modifiedTime").execute()
        // Remove accidental duplicates created by older versions
        existing.drop(1).forEach { runCatching { drive.files().delete(it.id).execute() } }
        return result.modifiedTime?.value ?: 0L
    }

    // ---- books/<name>/progress.json -----------------------------------------------------------------------

    /** Folders directly inside [parentId] ("root" = My Drive), all pages. */
    private fun childFolders(drive: Drive, parentId: String): List<DriveFile> {
        val out = mutableListOf<DriveFile>()
        var token: String? = null
        do {
            val res = drive.files().list()
                .setQ("'$parentId' in parents and mimeType = '$FOLDER_MIME' and trashed = false")
                .setFields("nextPageToken, files(id, name)").setSpaces("drive").setPageSize(1000)
                .setPageToken(token).execute()
            res.files?.let { out.addAll(it) }
            token = res.nextPageToken
        } while (token != null)
        return out
    }

    /** Finds the folder (ignoring case) or creates it. Returns its id and its real name on Drive. */
    private fun findOrCreateFolder(drive: Drive, name: String, parentId: String): Pair<String, String> {
        // Match ignoring case, so an older "Books" folder is reused as "books"
        val existing = childFolders(drive, parentId).firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (existing != null) return existing.id to existing.name
        val id = drive.files().create(DriveFile().apply {
            this.name = name; mimeType = FOLDER_MIME; parents = listOf(parentId)
        }).setFields("id").execute().id
        return id to name
    }

    /**
     * My Drive / books / [userName]. Both folders are created when missing. Returns the id and the real
     * folder name (an existing "Bader" folder is reused when the user types "bader").
     * The result is remembered in memory so the folders are not looked up again on every sync.
     */
    fun resolveUserFolder(drive: Drive, userName: String, allowNew: Boolean = false): Pair<String, String> =
        userFolders(drive, userName, allowNew).first()

    /**
     * Every folder books/[userName] Booky can see, the one that holds the progress first. There is normally one; a second
     * appears when somebody who already had the folder in Drive starts with the small permission and allows full access later.
     */
    fun userFolders(drive: Drive, userName: String, allowNew: Boolean = false): List<Pair<String, String>> = synchronized(folderCache) {
        val account = GoogleSignIn.getLastSignedInAccount(context)
        val full = DriveAccess.hasFull(context)
        val key = (account?.email ?: account?.id ?: "") + "|" + full + "|" + userName.lowercase()
        folderCache[key]?.let { return it }

        val roots = childFolders(drive, "root").filter { it.name.equals(ROOT_FOLDER, ignoreCase = true) }
        val inside = roots.flatMap { childFolders(drive, it.id) }
        val mine = inside.filter { it.name.equals(userName, ignoreCase = true) }.map { it.id to it.name }
        val found = if (mine.size > 1) mine.sortedByDescending { hasProgress(drive, it.first) } else mine
        val result = found.ifEmpty {
            if (!full && !allowNew && hasHiddenLibrary(drive, inside.map { it.id }.toSet())) throw LibraryHiddenException()
            listOf(findOrCreateFolder(drive, userName, findOrCreateFolder(drive, ROOT_FOLDER, "root").first))
        }
        folderCache[key] = result
        result
    }

    private fun hasProgress(drive: Drive, folderId: String): Boolean = !drive.files().list()
        .setQ("name = '${ProgressDoc.FILE_NAME}' and '$folderId' in parents and trashed = false")
        .setFields("files(id)").setSpaces("drive").execute().files.isNullOrEmpty()

    /** A progress.json made by Booky in a folder Booky cannot see (the folder was made by hand in Drive). */
    private fun hasHiddenLibrary(drive: Drive, visible: Set<String>): Boolean = drive.files().list()
        .setQ("name = '${ProgressDoc.FILE_NAME}' and trashed = false")
        .setFields("files(id, parents)").setSpaces("drive").execute().files.orEmpty()
        .any { f -> f.parents.orEmpty().none { it in visible } }

    // ---- sending a book as a link --------------------------------------------------------------------------

    private val links get() = context.getSharedPreferences("shared_links", Context.MODE_PRIVATE)

    fun isLinkShared(fileId: String): Boolean = links.contains(fileId)

    /** Lets anyone who has the link read this one file, and returns the link. */
    fun shareLink(drive: Drive, fileId: String): String {
        if (!isLinkShared(fileId)) {
            val p = drive.permissions().create(fileId, Permission().setType("anyone").setRole("reader")).setFields("id").execute()
            links.edit().putString(fileId, p.id ?: "anyoneWithLink").apply()
        }
        return "https://drive.google.com/file/d/$fileId/view"
    }

    fun stopLink(drive: Drive, fileId: String) {
        val permission = links.getString(fileId, null) ?: return
        try { drive.permissions().delete(fileId, permission).execute() }
        catch (e: com.google.api.client.googleapis.json.GoogleJsonResponseException) { if (e.statusCode != 404) throw e }   // already removed in Drive
        links.edit().remove(fileId).apply()
    }

    fun ensureUserFolder(drive: Drive, userName: String): String = resolveUserFolder(drive, userName).first

    fun forgetFolders() { folderCache.clear(); cachedDrive = null }

    /** What was read from the user's folder. [fileId] is null when progress.json does not exist yet. */
    class DocFile(
        val folderId: String, val fileId: String?, val doc: ProgressDoc, val mtime: Long,
        /** True when the file is exactly the version already pulled before (the document was not downloaded). */
        val unchanged: Boolean = false
    )

    fun docMtimeKey(userName: String): String {
        val account = GoogleSignIn.getLastSignedInAccount(context)
        return "progress_doc|" + (account?.email ?: account?.id ?: "") + "|" + userName.lowercase()
    }

    fun readDoc(drive: Drive, userName: String, skipIfMtime: Long = -1L): DocFile {
        val folder = ensureUserFolder(drive, userName)
        val files = drive.files().list()
            .setQ("name = '${esc(ProgressDoc.FILE_NAME)}' and '$folder' in parents and trashed = false")
            .setFields("files(id, modifiedTime)").setSpaces("drive").execute().files ?: emptyList()
        val first = files.firstOrNull() ?: return DocFile(folder, null, ProgressDoc(userName), 0L)
        val mtime = first.modifiedTime?.value ?: 0L
        if (skipIfMtime > 0 && mtime == skipIfMtime) return DocFile(folder, first.id, ProgressDoc(userName), mtime, unchanged = true)
        val text = download(drive, first.id)
        // A damaged file must not be overwritten silently: stop and report.
        val doc = if (text.isBlank()) ProgressDoc(userName)
        else ProgressDoc.parse(text, userName) ?: throw IllegalStateException("progress.json in your books/$userName folder is damaged")
        return DocFile(folder, first.id, doc, mtime)
    }

    /** Writes the document (create or update) and returns the file as it now exists (with its id and time). */
    fun writeDoc(drive: Drive, userName: String, file: DocFile): DocFile {
        val content = InputStreamContent("application/json", ByteArrayInputStream(file.doc.toJson().toByteArray(Charsets.UTF_8)))
        val result = if (file.fileId != null)
            drive.files().update(file.fileId, null, content).setFields("id, modifiedTime").execute()
        else
            drive.files().create(DriveFile().apply {
                name = ProgressDoc.FILE_NAME; parents = listOf(file.folderId); mimeType = "application/json"
            }, content).setFields("id, modifiedTime").execute()
        return DocFile(file.folderId, result.id, file.doc, result.modifiedTime?.value ?: 0L)
    }

    /** Old per-book files (progress_/bookmarks_/highlights_ and the weekly snapshot) of [userName]. */
    fun listLegacyFiles(drive: Drive, userName: String): List<DriveFile> {
        val out = mutableListOf<DriveFile>()
        for (prefix in listOf("progress_${userName}_", "bookmarks_${userName}_", "highlights_${userName}_", "weekly_snapshot_${userName}.json")) {
            var token: String? = null
            do {
                val res = drive.files().list()
                    .setQ("name contains '${esc(prefix)}' and trashed = false")
                    .setFields("nextPageToken, files(id, name)").setSpaces("drive").setPageSize(1000)
                    .setPageToken(token).execute()
                res.files?.let { f -> out.addAll(f.filter { it.name.startsWith(prefix) && it.name.endsWith(".json") }) }
                token = res.nextPageToken
            } while (token != null)
        }
        return out
    }

    fun trash(drive: Drive, fileId: String) {
        drive.files().update(fileId, DriveFile().apply { trashed = true }).setFields("id").execute()
    }

    fun isMigrated(userName: String): Boolean = driveMeta.getBoolean(migrationKey(userName), false)
    fun markMigrated(userName: String) { driveMeta.edit().putBoolean(migrationKey(userName), true).apply() }
    private fun migrationKey(userName: String): String {
        val account = GoogleSignIn.getLastSignedInAccount(context)
        return "migrated_v5|" + (account?.email ?: account?.id ?: "") + "|" + userName.lowercase()
    }

    fun knownMtime(name: String) = driveMeta.getLong(name, -1L)
    fun forgetMtime(name: String) { driveMeta.edit().remove(name).apply() }
    fun rememberMtime(name: String, mtime: Long) {
        if (mtime > 0) driveMeta.edit().putLong(name, mtime).apply()
    }

    fun driveService(): Drive? {
        val account = GoogleSignIn.getLastSignedInAccount(context) ?: return null
        val scope = DriveAccess.scope(context)
        val key = (account.email ?: account.id ?: return null) + "|" + scope
        cachedDrive?.let { (k, d) -> if (k == key) return d }
        val cred = GoogleAccountCredential.usingOAuth2(context, listOf(scope))
            .apply { selectedAccount = account.account }
        // patient timeouts: a slow mobile connection used to give "SocketTimeoutException: timeout" on a large pull
        val init = com.google.api.client.http.HttpRequestInitializer { req ->
            cred.initialize(req)
            req.setConnectTimeout(30_000)
            req.setReadTimeout(90_000)
        }
        val drive = Drive.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance(), init)
            .setApplicationName("PDFReader").build()
        cachedDrive = key to drive
        return drive
    }

    fun isOnline(): Boolean {
        val cm   = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
               caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    companion object {
        @Volatile private var cachedDrive: Pair<String, Drive>? = null
        private val folderCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<String, String>>>()
        const val ROOT_FOLDER = "books"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
    }
}
