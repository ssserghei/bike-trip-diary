package md.serghei.tripdiary

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipInputStream

/**
 * Backups survive reinstalling the app: they go to Downloads/Velodnevnik on the
 * phone, one ZIP per day (database + photos + CSV + GPX).
 */
object Backup {
    private const val FOLDER = "Download/Velodnevnik"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("backup", Context.MODE_PRIVATE)

    fun lastAutoBackup(ctx: Context): Long = prefs(ctx).getLong("last", 0L)

    /** Makes today's backup if there is none yet. Returns the file name or null. */
    suspend fun autoBackup(ctx: Context, state: AppState, force: Boolean = false): String? = withContext(Dispatchers.IO) {
        val today = LocalDate.now().toString()
        if (!force && prefs(ctx).getString("day", null) == today) return@withContext null
        if (state.entries.isEmpty() && state.tracks.isEmpty()) return@withContext null
        val name = "velodnevnik-$today-${System.currentTimeMillis() % 100000}.zip"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, FOLDER)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val cr = ctx.contentResolver
        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            cr.openOutputStream(uri)!!.use { writeBackup(ctx, state, it) }
            cr.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            prefs(ctx).edit().putString("day", today).putLong("last", System.currentTimeMillis()).apply()
            deleteOld(ctx)
            name
        } catch (e: Exception) {
            cr.delete(uri, null, null)
            throw e
        }
    }

    /** Keeps the 14 newest automatic backups this install made. */
    private fun deleteOld(ctx: Context) {
        val cr = ctx.contentResolver
        val rows = ArrayList<Uri>()
        cr.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.RELATIVE_PATH} LIKE ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE 'velodnevnik-%'",
            arrayOf("$FOLDER%"),
            "${MediaStore.Downloads.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                rows += Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0).toString())
            }
        }
        rows.drop(14).forEach { runCatching { cr.delete(it, null, null) } }
    }

    /**
     * Replaces the diary with the one in a backup ZIP. The current data is first
     * saved as a backup too, so a wrong file can be undone.
     */
    suspend fun restore(ctx: Context, state: AppState, zip: Uri): String = withContext(Dispatchers.IO) {
        if (Recorder.active) return@withContext "Сначала останови запись трека"
        val tmp = File(ctx.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        var hasDb = false
        var photos = 0
        ctx.contentResolver.openInputStream(zip)!!.use { input ->
            ZipInputStream(input).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val name = e.name
                    // Only take the files we know; never write outside the temp folder
                    val target = when {
                        name == "diary.db" -> File(tmp, "diary.db").also { hasDb = true }
                        name.startsWith("photos/") && !name.contains("..") && name.count { it == '/' } == 1 ->
                            File(tmp, name).also { it.parentFile?.mkdirs(); photos++ }
                        else -> null
                    }
                    if (target != null && !e.isDirectory) target.outputStream().use { z.copyTo(it) }
                }
            }
        }
        if (!hasDb) return@withContext "В этом ZIP нет базы дневника (diary.db)"
        val newDb = File(tmp, "diary.db")
        val ok = runCatching {
            SQLiteDatabase.openDatabase(newDb.path, null, SQLiteDatabase.OPEN_READONLY).use { d ->
                d.rawQuery("SELECT count(*) FROM entries", null).use { it.moveToFirst() }
                d.rawQuery("SELECT count(*) FROM tracks", null).use { it.moveToFirst() }
            }
        }.isSuccess
        if (!ok) return@withContext "Файл повреждён или это не копия Велодневника"

        // Safety copy of what is there now
        runCatching { autoBackup(ctx, state, force = true) }

        Db.closeShared()
        val dbFile = ctx.getDatabasePath("diary.db")
        listOf("", "-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
        newDb.copyTo(dbFile, overwrite = true)
        val photoDir = Photos.dir(ctx)
        File(tmp, "photos").listFiles()?.forEach { it.copyTo(File(photoDir, it.name), overwrite = true) }
        tmp.deleteRecursively()
        state.clearCache()
        withContext(Dispatchers.Main) { state.reload() }
        "Восстановлено: ${state.entries.count { !it.imported }} записей, ${state.tracks.size} треков, $photos фото"
    }
}
