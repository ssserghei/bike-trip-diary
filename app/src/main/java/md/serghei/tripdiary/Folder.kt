package md.serghei.tripdiary

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException

/**
 * The owner's folder on the phone, «Документы/Rucksaga» unless another one was picked: files that are put there by
 * hand or from a computer. It is chosen once in the system's window; the rest of the phone's files stay out of sight.
 */
object Folder {
    class Doc(val id: String, val name: String, val dir: Boolean, val size: Long, val mime: String, val modified: Long)

    var linked by mutableStateOf(false)
        private set
    private var tree: Uri? = null
    private const val RW = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("folder", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        val u = prefs(ctx).getString("tree", null)?.let { Uri.parse(it) }
        // Settings copied to a new phone come without the permission: the folder has to be picked again there
        tree = u?.takeIf { ctx.contentResolver.persistedUriPermissions.any { p -> p.uri == it && p.isReadPermission } }
        linked = tree != null
    }

    /** Where the system's window opens. */
    val start: Uri get() = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents/Rucksaga")

    /** Makes «Документы/Rucksaga/[sub]», so that the system's window opens right in it. Call off the main thread. */
    fun make(ctx: Context, sub: String) {
        runCatching {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "rucksaga-${System.currentTimeMillis()}.txt")
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Documents/Rucksaga/$sub")
            }
            // The folder stays when the file that made it is gone
            ctx.contentResolver.insert(MediaStore.Files.getContentUri("external"), v)?.let { u ->
                ctx.contentResolver.openOutputStream(u)?.use { it.write(32) }
                ctx.contentResolver.delete(u, null, null)
            }
        }
    }

    fun link(ctx: Context, u: Uri) {
        ctx.contentResolver.takePersistableUriPermission(u, RW)
        prefs(ctx).edit().putString("tree", u.toString()).apply()
        tree = u; linked = true
    }

    private fun need() = tree ?: throw IOException("no folder")

    val rootId: String get() = DocumentsContract.getTreeDocumentId(need())

    /** «Documents/Rucksaga» → «Документы / Rucksaga», as the owner sees it. */
    val place: String get() = runCatching { rootId.substringAfter(':') }.getOrDefault("").split('/').filter { it.isNotEmpty() }
        .joinToString(" / ") { if (it == "Documents") Lang.tr("Документы") else it }

    fun uri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(need(), id)

    /** Whether a file is one of this folder: nothing else is ever opened on somebody's word. */
    fun owns(u: Uri): Boolean = tree?.let { u.toString().startsWith("$it/document/") } == true

    fun list(ctx: Context, dirId: String): List<Doc> {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(need(), dirId)
        val c = ctx.contentResolver.query(kids, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED), null, null, null) ?: throw IOException("no folder")
        return c.use {
            buildList {
                while (it.moveToNext()) {
                    val mime = it.getString(2) ?: ""
                    add(Doc(it.getString(0), it.getString(1) ?: "", mime == Document.MIME_TYPE_DIR, it.getLong(3), mime, it.getLong(4)))
                }
            }
        }
    }

    fun makeDir(ctx: Context, parentId: String, name: String): String =
        DocumentsContract.getDocumentId(DocumentsContract.createDocument(ctx.contentResolver, uri(parentId), Document.MIME_TYPE_DIR, name) ?: throw IOException("cannot create"))

    /** An empty file of the given type in a folder of ours. */
    fun makeFile(ctx: Context, parentId: String, mime: String, name: String): Uri =
        DocumentsContract.createDocument(ctx.contentResolver, uri(parentId), mime, name) ?: throw IOException("cannot create")

    /** Copies a file picked elsewhere into a folder of ours; a copy that broke off is not left behind. */
    fun copyIn(ctx: Context, from: Uri, dirId: String, name: String) {
        // The type goes by the name: with another one the system would add a second extension
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
        val to = DocumentsContract.createDocument(ctx.contentResolver, uri(dirId), mime, name) ?: throw IOException("cannot create")
        try {
            val src = ctx.contentResolver.openInputStream(from) ?: throw IOException("cannot read")
            src.use { i -> (ctx.contentResolver.openOutputStream(to, "w") ?: throw IOException("cannot write")).use { o -> i.copyTo(o, 256 * 1024) } }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, to) }
            throw e
        }
    }
}
