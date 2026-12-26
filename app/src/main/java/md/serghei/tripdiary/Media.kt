package md.serghei.tripdiary

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

/**
 * Photos and voice of the party chat. A message carries only a small card: what it is, its size, a tiny
 * preview and the key of the file. The file itself, encrypted with that key, travels apart from the messages
 * and only once: in pieces straight from phone to phone when near (the receiver asks for every piece, so a
 * broken link goes on from the same place), or as a file next to data.json on the sender's page.
 */
object Media {
    const val PHOTO = "p"
    const val VOICE = "v"
    private const val PIECE = 64 * 1024
    /** Nothing larger is taken from a companion or put on the page. */
    private const val MAX = 4 * 1024 * 1024
    private const val WEEK = 7L * 24 * 3600 * 1000
    private val idForm = Regex("[0-9A-Za-z-]{1,40}")

    /** Files that are whole on this phone, by the id of their message. */
    var ready by mutableStateOf<Set<String>>(emptySet())
        private set
    /** How much of a file has come, 0..1. */
    var progress by mutableStateOf<Map<String, Float>>(emptyMap())
        private set
    /** Files that came broken again and again: not asked for until the app starts anew. */
    private val bad = java.util.concurrent.ConcurrentHashMap<String, Int>()
    /** Files the sender's phone no longer has to give directly. */
    private val none = HashSet<String>()

    private fun dir(ctx: Context) = File(ctx.filesDir, "chat").apply { mkdirs() }
    /** The photo or the voice itself, as this phone keeps it. */
    fun file(ctx: Context, id: String) = File(dir(ctx), "$id.bin")
    /** My own file as it travels. The same bytes for everybody, or a broken transfer could not go on. */
    private fun sealedFile(ctx: Context, id: String) = File(dir(ctx), "$id.enc")
    private fun part(ctx: Context, id: String) = File(dir(ctx), "$id.part")

    /** What came from another phone is let in only when it looks as it should: the id becomes a file name here. */
    fun valid(id: String, m: JSONObject): Boolean = idForm.matches(id) && (m.optString("k") == PHOTO || m.optString("k") == VOICE) &&
        m.optInt("b") in 29..MAX && key(m) != null

    private fun key(m: JSONObject): ByteArray? = runCatching { Base64.decode(m.optString("key"), Base64.NO_WRAP) }.getOrNull()?.takeIf { it.size == 32 }
    /** The name on the page says nothing about who wrote to whom. */
    private fun pageName(m: JSONObject): String? = key(m)?.let {
        val md = java.security.MessageDigest.getInstance("SHA-256"); md.update("file:".toByteArray()); md.digest(it)
    }?.take(12)?.joinToString("") { "%02x".format(it) }?.let { "chat/$it.bin" }

    /** For the mailbox: the name and the encrypted bytes of my file, the files we lack, and a file that has come. */
    fun nameOf(m: Msg): String? = m.media?.let { pageName(it) }?.removePrefix("chat/")?.removeSuffix(".bin")
    fun sealedOf(ctx: Context, m: Msg): Pair<String, ByteArray>? {
        val f = sealedFile(ctx, m.id)
        if (!f.exists() || f.length() > MAX) return null
        return nameOf(m)?.let { it to f.readBytes() }
    }
    fun lacking(pid: String) = missing(pid)
    fun arrived(ctx: Context, m: Msg, sealed: ByteArray) = take(ctx, m, sealed)

    /** Keeps only the files of the messages that are still in the chat. */
    fun load(ctx: Context, chat: List<Msg>) {
        val ids = chat.filter { it.media != null }.associateBy { it.id }
        val now = System.currentTimeMillis()
        val whole = HashSet<String>()
        dir(ctx).listFiles()?.forEach { f ->
            val m = ids[f.nameWithoutExtension]
            when {
                m == null -> f.delete()
                f.extension == "enc" && now - m.time > WEEK -> f.delete()
                f.extension == "bin" -> whole += m.id
            }
        }
        ready = whole
    }

    fun forget(ctx: Context, id: String) {
        if (!idForm.matches(id)) return
        file(ctx, id).delete(); sealedFile(ctx, id).delete(); part(ctx, id).delete()
        ready = ready - id; progress = progress - id
    }

    /** Takes a file made on this phone into the chat's folder. [card] gets the size and the key. */
    fun adopt(ctx: Context, id: String, from: File, card: JSONObject): JSONObject {
        val plain = from.readBytes()
        val k = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val sealed = Party.encrypt(k, plain)
        sealedFile(ctx, id).writeBytes(sealed)
        file(ctx, id).writeBytes(plain)
        from.delete()
        synchronized(this) { ready = ready + id }
        return card.put("b", sealed.size).put("key", Base64.encodeToString(k, Base64.NO_WRAP))
    }

    /** A blurred stamp of the photo, under a kilobyte: it comes with the message, before the photo itself. */
    fun stamp(path: String): JSONObject {
        val o = JSONObject()
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, b)
        o.put("w", b.outWidth).put("h", b.outHeight)
        Photos.loadScaled(path, 64)?.let { s ->
            val k = 28f / max(s.width, s.height)
            val small = Bitmap.createScaledBitmap(s, max(1, (s.width * k).toInt()), max(1, (s.height * k).toInt()), true)
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 40, out)
            o.put("pv", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
        }
        return o
    }

    fun preview(m: JSONObject): Bitmap? = runCatching {
        val b = Base64.decode(m.optString("pv"), Base64.NO_WRAP)
        if (b.isEmpty() || b.size > 8000) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth !in 1..200 || o.outHeight !in 1..200) null else BitmapFactory.decodeByteArray(b, 0, b.size)
    }.getOrNull()

    /** "240 КБ": a size for people. */
    fun size(bytes: Int) = if (bytes >= 1024 * 1024) "%.1f МБ".format(Lang.locale, bytes / 1048576.0) else "${max(1, bytes / 1024)} КБ"
    fun clock(sec: Int) = "%d:%02d".format(sec / 60, sec % 60)
    /** What stands for the file in a notice, in a quote and in an app that does not know files yet. */
    fun words(m: JSONObject) = if (m.optString("k") == VOICE) "🎤 Голосовое ${clock(m.optInt("s"))}" else "📷 Фото"

    // ---------- straight from phone to phone ----------

    /** Files this companion sent and we do not have, the newest first. */
    private fun missing(pid: String): List<Msg> {
        val old = System.currentTimeMillis() - WEEK
        return Squad.chat.filter { it.from == pid && it.media != null && it.id !in ready && it.time > old && (bad[it.id] ?: 0) < 3 }.asReversed()
    }

    /** A frame of the direct link: a mark that no old message begins with, a short header, then the bytes. */
    private fun frame(head: JSONObject, data: ByteArray = ByteArray(0), n: Int = data.size): ByteArray {
        val h = head.toString().toByteArray(Charsets.UTF_8)
        val out = ByteArray(3 + h.size + n)
        out[0] = 1; out[1] = (h.size shr 8).toByte(); out[2] = h.size.toByte()
        h.copyInto(out, 3); data.copyInto(out, 3 + h.size, 0, n)
        return out
    }
    fun isFrame(b: ByteArray) = b.size > 3 && b[0].toInt() == 1

    /** Asks for the next piece of the first missing file. Null when everything is here. */
    fun ask(ctx: Context, pid: String): ByteArray? {
        val m = missing(pid).firstOrNull { it.id !in none } ?: return null
        return frame(JSONObject().put("w", m.id).put("o", part(ctx, m.id).length()))
    }

    /** A frame from a companion: their request gets a piece of my file, their piece is kept and the next one asked for. */
    fun answer(ctx: Context, mate: Mate, b: ByteArray): ByteArray? {
        val hn = ((b[1].toInt() and 255) shl 8) or (b[2].toInt() and 255)
        if (3 + hn > b.size) return null
        val h = runCatching { JSONObject(String(b, 3, hn, Charsets.UTF_8)) }.getOrNull() ?: return null
        val me = Party.myPid(ctx)
        if (h.has("w")) {
            val id = h.optString("w")
            // Only my own file, and only to those the message was for
            val m = Squad.chat.firstOrNull { it.id == id && it.from == me && it.media != null } ?: return null
            if (m.to.isNotEmpty() && m.to != mate.pid) return null
            val f = sealedFile(ctx, id)
            val off = h.optLong("o")
            if (!f.exists()) return frame(JSONObject().put("p", id).put("none", 1))
            if (off < 0 || off >= f.length()) return null
            val buf = ByteArray(PIECE)
            val n = java.io.RandomAccessFile(f, "r").use { it.seek(off); it.read(buf) }
            return if (n <= 0) null else frame(JSONObject().put("p", id).put("o", off), buf, n)
        }
        val id = h.optString("p")
        val m = Squad.chat.firstOrNull { it.id == id && it.from == mate.pid && it.media != null } ?: return null
        if (h.has("none")) none += id
        if (id in ready || id in none) return ask(ctx, mate.pid)
        val total = m.media!!.optInt("b")
        val f = part(ctx, id)
        val data = 3 + hn
        val n = b.size - data
        // A piece asked for twice comes twice: the second one is not from this place any more
        if (h.optLong("o") != f.length() || n <= 0 || f.length() + n > total) {
            if (f.length() > total) f.delete()
            return null
        }
        java.io.FileOutputStream(f, true).use { it.write(b, data, n) }
        if (f.length() < total) synchronized(this) { progress = progress + (id to f.length().toFloat() / total) }
        else {
            val whole = f.readBytes(); f.delete()
            take(ctx, m, whole)
        }
        return ask(ctx, mate.pid)
    }

    /** The whole encrypted file is here: opens it and keeps it. */
    private fun take(ctx: Context, m: Msg, sealed: ByteArray): Boolean {
        val plain = key(m.media!!)?.let { Party.decrypt(it, sealed) }
        synchronized(this) {
            progress = progress - m.id
            if (plain == null) { bad[m.id] = (bad[m.id] ?: 0) + 1; return false }
            if (Squad.chat.none { it.id == m.id }) return false
            val tmp = File(dir(ctx), "${m.id}.tmp${Thread.currentThread().id}")
            tmp.writeBytes(plain)
            if (!tmp.renameTo(file(ctx, m.id))) return false
            part(ctx, m.id).delete()
            ready = ready + m.id
        }
        // The sender's mark «дошло» waits for this word
        Near.flush()
        return true
    }

    // ---------- through the page ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("squad", Context.MODE_PRIVATE)
    /** May my photos and voice go through the internet (encrypted, but they stay in the history of the page). */
    fun far(ctx: Context) = prefs(ctx).getBoolean("media_far", true)
    fun setFar(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("media_far", on).apply() }
    /** Is there a way through the internet at all: my own page and my consent. */
    fun canFar(ctx: Context) = far(ctx) && (Box.active || Publisher.settings(ctx).let { it.enabled && it.token.isNotBlank() })

    /**
     * Puts on the page what somebody still waits for. What is being handed over directly right now gets
     * a little time first, so that it does not have to go to the internet at all.
     */
    fun upload(ctx: Context, put: (String, ByteArray) -> Unit) {
        if (!far(ctx)) return
        val now = System.currentTimeMillis()
        for (m in Squad.waiting(ctx)) {
            if (now - m.time > WEEK || m.id in Squad.onPage) continue
            if (now - m.time < GRACE && Squad.receivers(m).any { it in Near.reach }) continue
            val f = sealedFile(ctx, m.id)
            val name = pageName(m.media!!) ?: continue
            if (!f.exists() || f.length() > MAX) continue
            // One file that does not go must not hold back the page itself
            runCatching { put(name, f.readBytes()) }.onSuccess { Squad.uploaded(ctx, m.id) }
        }
    }

    const val GRACE = 40_000L
    private val later = Handler(Looper.getMainLooper())
    /** After [GRACE] whatever has not gone directly goes through the page. */
    fun publishLater(ctx: Context) {
        val app = ctx.applicationContext
        if (!canFar(app)) return
        later.removeCallbacksAndMessages(null)
        later.postDelayed({
            if (Squad.waiting(app).any { it.id !in Squad.onPage }) Thread { Publisher.publish(app) }.start()
        }, GRACE + 2000)
    }

    /** Takes from a companion's page the files their packet says are there. On a background thread. */
    fun fetch(ctx: Context, mate: Mate) {
        if (mate.repo.isBlank() || mate.pid.isBlank()) return
        for (m in missing(mate.pid).filter { it.id in Squad.theirPage }) {
            val name = pageName(m.media!!) ?: continue
            val total = m.media.optInt("b")
            runCatching {
                val c = URL("https://raw.githubusercontent.com/${mate.repo}/main/$name").openConnection() as HttpURLConnection
                c.connectTimeout = 15_000; c.readTimeout = 30_000
                try {
                    if (c.responseCode != 200) return@runCatching
                    val out = ByteArrayOutputStream(total)
                    val buf = ByteArray(16 * 1024)
                    c.inputStream.use { s ->
                        while (true) {
                            val n = s.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > total) return@runCatching
                            synchronized(this) { progress = progress + (m.id to out.size().toFloat() / total) }
                        }
                    }
                    if (out.size() == total) take(ctx, m, out.toByteArray())
                } finally { c.disconnect() }
            }
            synchronized(this) { progress = progress - m.id }
        }
    }
}

/** Records one voice message: Opus, about two kilobytes a second; AAC where a phone has no Opus encoder. */
class VoiceNote(private val ctx: Context) {
    companion object { const val LIMIT = 120 }
    private var rec: MediaRecorder? = null
    private var out: File? = null
    private var from = 0L
    private val loud = ArrayList<Int>()
    /** Seconds recorded so far. */
    var seconds by mutableStateOf(0)
        private set
    /** The last bars of the wave while it is being recorded, 0..9. */
    var bars by mutableStateOf<List<Int>>(emptyList())
        private set
    val running get() = rec != null
    private var focus: AudioFocusRequest? = null
    private val manager get() = ctx.getSystemService(AudioManager::class.java)

    fun start(): Boolean = (open(true) || open(false)).also { if (it) hush() }

    /** Music, ours or of another app, must not get into the message: it falls silent and then goes on. */
    private fun hush() {
        if (focus != null) return
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .build().also { manager?.requestAudioFocus(it) }
    }
    private fun unhush() { focus?.let { manager?.abandonAudioFocusRequest(it) }; focus = null }

    private fun open(opus: Boolean): Boolean {
        val f = File(ctx.cacheDir, "voice.tmp")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(if (opus) MediaRecorder.OutputFormat.OGG else MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(if (opus) MediaRecorder.AudioEncoder.OPUS else MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(if (opus) 16_000 else 24_000)
            r.setOutputFile(f.path)
            r.prepare(); r.start()
            rec = r; out = f; from = SystemClock.elapsedRealtime(); loud.clear(); seconds = 0; bars = emptyList()
            true
        } catch (_: Exception) {
            r.release(); f.delete(); false
        }
    }

    /** Called ten times a second while recording. */
    fun tick() {
        val r = rec ?: return
        val a = runCatching { r.maxAmplitude }.getOrDefault(0)
        // The ear hears loudness by its logarithm: quiet speech must be seen too
        loud += if (a < 200) 0 else (kotlin.math.log10(a / 200.0) / kotlin.math.log10(32767 / 200.0) * 9).toInt().coerceIn(0, 9)
        bars = loud.takeLast(24)
        seconds = ((SystemClock.elapsedRealtime() - from) / 1000).toInt()
    }

    /** Stops. The file, or null when nothing worth sending was said (under a second) or it failed. */
    fun stop(): File? {
        val r = rec ?: return out?.takeIf { it.exists() }
        rec = null; unhush()
        val long = SystemClock.elapsedRealtime() - from
        val ok = runCatching { r.stop() }.isSuccess
        r.release()
        seconds = max(1, ((long + 500) / 1000).toInt())
        val f = out
        if (!ok || long < 900 || f == null || f.length() < 100) { drop(); return null }
        return f
    }

    fun drop() {
        rec?.let { r -> runCatching { r.stop() }; r.release() }
        unhush()
        rec = null; out?.delete(); out = null; bars = emptyList(); seconds = 0
    }

    /** The whole message as 28 bars, a digit each. */
    fun wave(): String {
        if (loud.isEmpty()) return ""
        val n = 28
        return (0 until n).joinToString("") { i ->
            val a = i * loud.size / n; val b = max(a + 1, (i + 1) * loud.size / n)
            loud.subList(a, b.coerceAtMost(loud.size)).max().toString()
        }
    }
}

/** Plays voice messages, one at a time. Music of other apps falls silent for that time. */
object VoicePlayer {
    var id by mutableStateOf("")
        private set
    var at by mutableStateOf(0f)
        private set
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private val handler = Handler(Looper.getMainLooper())

    fun toggle(ctx: Context, msg: String) {
        if (id == msg) { stop(); return }
        stop()
        val am = ctx.applicationContext.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val p = MediaPlayer()
        val ok = runCatching {
            p.setAudioAttributes(attrs); p.setDataSource(Media.file(ctx, msg).path); p.prepare()
        }.isSuccess
        if (!ok) { p.release(); return }
        val fr = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { if (it < 0) handler.post { stop() } }.build()
        am?.requestAudioFocus(fr)
        focus = fr
        manager = am
        p.setOnCompletionListener { stop() }
        p.start()
        player = p; id = msg; at = 0f
        handler.post(tick)
    }

    private var manager: AudioManager? = null
    private val tick = object : Runnable {
        override fun run() {
            val p = player ?: return
            at = runCatching { p.currentPosition.toFloat() / max(1, p.duration) }.getOrDefault(0f)
            handler.postDelayed(this, 100)
        }
    }

    fun stop() {
        handler.removeCallbacks(tick)
        player?.let { p -> runCatching { p.stop() }; p.release() }
        player = null; id = ""; at = 0f
        focus?.let { manager?.abandonAudioFocusRequest(it) }
        focus = null
    }
}
