package md.serghei.tripdiary

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException

/**
 * Downloads one big file into [part] and survives a lost connection: it asks the server only for the
 * missing end of the file. The server and the version of the file are kept next to it, so pieces of
 * two different versions are never glued together. Call [run] off the main thread.
 */
class Download(
    private val urls: List<String>, private val part: File,
    private val onProgress: (done: Long, total: Long, waiting: Boolean) -> Unit,
) {
    private class Meta(val url: String, val tag: String, val total: Long)
    /** The server has no such file or refuses it, so waiting will not help. */
    private class Refused(val code: Int) : IOException("ответ сервера $code")

    @Volatile private var stopped = false
    @Volatile private var conn: HttpURLConnection? = null

    fun stop() { stopped = true; runCatching { conn?.disconnect() } }

    private fun readMeta(): Meta? = runCatching {
        val l = metaFile(part).readLines(); Meta(l[0], l[1], l[2].toLong())
    }.getOrNull()

    /** Returns when the whole file is in [part]; throws when it gives up or is stopped. */
    fun run() {
        var site = 0; var refused = 0; var fails = 0
        while (true) {
            if (stopped) throw CancellationException()
            val before = part.length()
            try {
                if (attempt(urls[site])) return
                fails++
            } catch (e: Refused) {
                discard(part)
                if (++refused >= urls.size) throw e
                site = (site + 1) % urls.size
                continue
            } catch (e: IOException) {
                if (stopped) throw CancellationException()
                if (part.length() > before) fails = 0
                // Nothing has arrived yet, so another server costs nothing
                if (part.length() == 0L) site = (site + 1) % urls.size
                if (++fails > TRIES || part.parentFile!!.usableSpace < 1024 * 1024) throw e
            }
            val m = readMeta()
            onProgress(part.length(), m?.total ?: 0, true)
            // 2, 4, 8, 16 and then every 30 seconds
            val until = System.currentTimeMillis() + minOf(30_000L, 1000L shl minOf(fails, 5).coerceAtLeast(1))
            while (System.currentTimeMillis() < until) { if (stopped) throw CancellationException(); Thread.sleep(200) }
        }
    }

    /** One connection. True when the file is complete, false when it has to start over. */
    private fun attempt(site: String): Boolean {
        var have = part.length()
        val meta = if (have > 0) readMeta() else null
        if (have > 0 && (meta == null || have > meta.total)) { discard(part); have = 0 }
        if (meta != null && have == meta.total) return true
        val url = if (have > 0) meta!!.url else site
        val c = URL(url).openConnection() as HttpURLConnection
        conn = c
        try {
            c.connectTimeout = 20_000; c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Rucksaga")
            c.setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) {
                c.setRequestProperty("Range", "bytes=$have-")
                if (meta!!.tag.isNotEmpty()) c.setRequestProperty("If-Range", meta.tag)
            }
            val total: Long
            when (val code = c.responseCode) {
                206 -> {
                    val r = Regex("bytes (\\d+)-\\d+/(\\d+)").find(c.getHeaderField("Content-Range") ?: "")
                    if (r == null || r.groupValues[1].toLong() != have || r.groupValues[2].toLong() != meta!!.total) { discard(part); return false }
                    total = meta.total
                }
                200 -> {
                    have = 0
                    total = c.contentLengthLong
                    if (total <= 0) throw IOException("сервер не сообщил размер файла")
                    if (total > part.parentFile!!.usableSpace + part.length()) throw IOException("не хватает места")
                    part.delete()
                    // A weak tag (W/) can't be used to continue a file, the date can
                    val tag = c.getHeaderField("ETag")?.takeIf { !it.startsWith("W/") } ?: c.getHeaderField("Last-Modified") ?: ""
                    metaFile(part).writeText("$url\n$tag\n$total\n")
                }
                416 -> { discard(part); return false }
                in 400..499 -> throw Refused(code)
                else -> throw IOException("ответ сервера $code")
            }
            var done = have; var shown = 0L
            FileOutputStream(part, have > 0).use { out ->
                c.inputStream.use { input ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        if (stopped) throw CancellationException()
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        val t = System.currentTimeMillis()
                        if (t - shown > 300) { shown = t; onProgress(done, total, false) }
                    }
                }
            }
            if (done < total) throw IOException("связь оборвалась")
            if (done > total) { discard(part); return false }
            return true
        } finally { c.disconnect(); conn = null }
    }

    companion object {
        /** Failures in a row before giving up: about ten minutes without a connection. */
        private const val TRIES = 22
        private fun metaFile(part: File) = File(part.path + ".info")
        fun discard(part: File) { part.delete(); metaFile(part).delete() }
    }
}
