package md.serghei.tripdiary

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaButtonReceiver
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One file. [sub] is the folder inside the book it lies in («CD1»), empty for most. */
class Tune(val id: String, val name: String, val sub: String, val size: Long)

/** A folder in «Music»: a book or an album, played in the order of its file names. The files lying in «Music» itself have [id] "". */
class Shelf(val id: String, val name: String, val tunes: List<Tune>)

/**
 * Music and audiobooks from the folder «Music» in the owner's folder. Every folder remembers where it was left; a long
 * file remembers its own place as well, so a book in one file goes on from there too. Playing is done by [AudioService],
 * here are the list, the places and what the screens show.
 */
object Audio {
    const val DIR = "Music"
    private val dirNames = listOf(DIR, "Музыка", "Audio", "Аудио", "Muzică", "Muzica")
    private val exts = setOf("mp3", "m4a", "m4b", "aac", "ogg", "oga", "opus", "flac", "wav", "amr", "mka")
    /** A file this long is a chapter or a book: its place is kept. A song always starts from the beginning. */
    private const val LONG = 10 * 60_000L
    val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** The page of the player is open. */
    var page by mutableStateOf(false)
    var shelves by mutableStateOf<List<Shelf>?>(null)
        private set
    /** The folder cannot be read any more: removed, or the permission was taken back. */
    var lost by mutableStateOf(false)
        private set
    var copying by mutableStateOf<String?>(null)
        private set
    /** Length of files by «id|size», milliseconds. */
    private val lengths = mutableStateMapOf<String, Long>()
    /** Grows when a place or a setting of a folder changes. */
    var version by mutableIntStateOf(0)
        private set

    // What plays now; stays in sight on pause until the owner closes it
    var nowId by mutableStateOf<String?>(null)
        private set
    var nowName by mutableStateOf("")
        private set
    var shelfId by mutableStateOf("")
        private set
    var shelfName by mutableStateOf("")
        private set
    var playing by mutableStateOf(false)
        private set
    var pos by mutableLongStateOf(0L)
        private set
    var length by mutableLongStateOf(0L)
        private set

    private var dirId: String? = null
    private var measuring: Job? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("audio", Context.MODE_PRIVATE)
    private fun lengthsFile(ctx: Context) = File(ctx.filesDir, "audio-lengths.json")
    private fun queueFile(ctx: Context) = File(ctx.filesDir, "audio-queue.json")
    private fun tell(text: String) { AppState.live?.message = text }

    // ---------- the folder ----------

    suspend fun link(ctx: Context, u: Uri) {
        val ok = runCatching { Folder.link(ctx, u) }.isSuccess
        if (!ok) { tell("Папка недоступна. Выбери её снова."); return }
        lost = false; shelves = null
        scan(ctx)
    }

    private fun findDir(ctx: Context): String {
        val root = Folder.rootId
        // «Music» itself was picked instead of the folder around it
        if (dirNames.any { it.equals(root.substringAfterLast('/').substringAfterLast(':'), true) }) return root
        val kids = Folder.list(ctx, root).filter { it.dir }
        return dirNames.firstNotNullOfOrNull { n -> kids.firstOrNull { it.name.equals(n, true) } }?.id ?: Folder.makeDir(ctx, root, DIR)
    }

    private fun isAudio(d: Folder.Doc) = !d.dir && !d.name.startsWith(".") && (d.mime.startsWith("audio/") && !d.mime.contains("mpegurl") || d.name.substringAfterLast('.', "").lowercase() in exts)

    private fun collect(ctx: Context, dir: String, sub: String, depth: Int, out: MutableList<Tune>) {
        val all = Folder.list(ctx, dir)
        all.filter { isAudio(it) }.sortedWith { a, b -> natural(a.name, b.name) }.mapTo(out) { Tune(it.id, it.name.substringBeforeLast('.'), sub, it.size) }
        if (depth < 4) all.filter { it.dir && !it.name.startsWith(".") }.sortedWith { a, b -> natural(a.name, b.name) }
            .forEach { collect(ctx, it.id, if (sub.isEmpty()) it.name else "$sub / ${it.name}", depth + 1, out) }
    }

    /** «Глава 2» before «Глава 10». */
    fun natural(a: String, b: String): Int {
        val x = pieces.findAll(a.lowercase()).map { it.value }.toList(); val y = pieces.findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i].toBigIntegerOrNull(); val q = y[i].toBigIntegerOrNull()
            val c = if (p != null && q != null) p.compareTo(q) else x[i].compareTo(y[i])
            if (c != 0) return c
        }
        return x.size.compareTo(y.size).let { if (it != 0) it else a.compareTo(b) }
    }
    private val pieces = Regex("\\d+|\\D+")

    /** Reads the folder anew: files may have been put there from a computer a minute ago. */
    suspend fun scan(ctx: Context) {
        if (!Folder.linked) return
        val r = withContext(Dispatchers.IO) {
            runCatching {
                if (lengths.isEmpty()) loadLengths(ctx)
                val dir = findDir(ctx)
                val all = Folder.list(ctx, dir)
                val loose = all.filter { isAudio(it) }.sortedWith { a, b -> natural(a.name, b.name) }.map { Tune(it.id, it.name.substringBeforeLast('.'), "", it.size) }
                val dirs = all.filter { it.dir && !it.name.startsWith(".") }.sortedWith { a, b -> natural(a.name, b.name) }
                    .map { d -> Shelf(d.id, d.name, buildList { collect(ctx, d.id, "", 1, this) }) }
                dir to dirs + Shelf("", "", loose)
            }.getOrNull()
        }
        if (r == null) { lost = true; return }
        lost = false; dirId = r.first; shelves = r.second
        measure(ctx.applicationContext, r.second)
    }

    private fun lengthKey(t: Tune) = t.id + "|" + t.size
    fun lengthOf(t: Tune): Long? = lengths[lengthKey(t)]?.takeIf { it > 0 }

    private fun loadLengths(ctx: Context) {
        runCatching { val o = JSONObject(lengthsFile(ctx).readText()); lengths.putAll(o.keys().asSequence().associateWith { o.getLong(it) }) }
    }

    /** Lengths come one by one after the list is shown; each file is opened only once in its life. */
    private fun measure(ctx: Context, list: List<Shelf>) {
        measuring?.cancel()
        measuring = scope.launch(Dispatchers.IO) {
            val fresh = list.flatMap { it.tunes }.filter { lengthKey(it) !in lengths }
            if (fresh.isEmpty()) return@launch
            for (part in fresh.chunked(8)) {
                val got = HashMap<String, Long>()
                for (t in part) {
                    if (!isActive) return@launch
                    val m = MediaMetadataRetriever()
                    // 0: not known, and not worth trying again
                    got[lengthKey(t)] = runCatching { m.setDataSource(ctx, Folder.uri(t.id)); m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() }.getOrNull() ?: 0L
                    runCatching { m.release() }
                }
                withContext(Dispatchers.Main) { lengths.putAll(got) }
            }
            val live = list.flatMap { it.tunes }.map { lengthKey(it) }.toSet()
            runCatching { lengthsFile(ctx).writeText(JSONObject(lengths.toMap().filterKeys { it in live }).toString()) }
        }
    }

    fun newFolder(ctx: Context, name: String, done: (String) -> Unit) = scope.launch {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().trimStart('.')
        val dir = dirId
        if (clean.isEmpty() || dir == null) return@launch
        shelves?.firstOrNull { it.id.isNotEmpty() && it.name.equals(clean, true) }?.let { done(it.id); return@launch }
        val id = withContext(Dispatchers.IO) { runCatching { Folder.makeDir(ctx, dir, clean) }.getOrNull() }
        if (id == null) tell("Не получилось создать папку") else { scan(ctx); done(id) }
    }

    /** Files picked elsewhere on the phone are copied into a folder of ours; what is there already is skipped. */
    fun add(ctx: Context, shelf: String, uris: List<Uri>) {
        val dir = shelf.ifEmpty { dirId ?: return }
        if (uris.isEmpty() || copying != null) return
        copying = "0 / ${uris.size}"
        scope.launch {
            var done = 0; var same = 0; var bad = 0
            withContext(Dispatchers.IO) {
                val there = runCatching { Folder.list(ctx, dir) }.getOrDefault(emptyList()).map { it.name.lowercase() to it.size }.toMutableSet()
                uris.forEachIndexed { i, u ->
                    withContext(Dispatchers.Main) { copying = "${i + 1} / ${uris.size}" }
                    var name = "audio-${i + 1}.mp3"; var size = -1L
                    runCatching {
                        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                            if (c.moveToFirst()) { c.getString(0)?.let { name = it }; if (!c.isNull(1)) size = c.getLong(1) }
                        }
                    }
                    val sound = name.substringAfterLast('.', "").lowercase() in exts || ctx.contentResolver.getType(u)?.startsWith("audio/") == true
                    if (!sound) bad++
                    else if (!there.add(name.lowercase() to size)) same++
                    else if (runCatching { Folder.copyIn(ctx, u, dir, name) }.isSuccess) done++ else bad++
                }
            }
            copying = null
            tell(when {
                bad > 0 -> "Скопировано файлов: $done, не получилось: $bad. Это должны быть звуковые файлы, и на телефоне должно хватать места."
                done == 0 -> "Эти файлы уже лежат в папке"
                else -> "🎧 Добавлено файлов: $done"
            })
            scan(ctx)
        }
    }

    // ---------- places and settings ----------

    /** Where a folder was left: the file and the milliseconds in it. */
    fun leftAt(ctx: Context, shelf: String): Pair<String, Long>? =
        prefs(ctx).getString("at:$shelf", null)?.split('\n')?.let { p -> p.getOrNull(1)?.toLongOrNull()?.let { p[0] to it } }

    /** Where a long file was left. */
    fun placeOf(ctx: Context, id: String): Long = prefs(ctx).getLong("pos:$id", 0L)

    private fun keepPlace(ctx: Context, id: String, at: Long, len: Long) {
        val e = prefs(ctx).edit()
        if (len >= LONG && at > 15_000 && at < len - 15_000) e.putLong("pos:$id", at) else e.remove("pos:$id")
        e.apply()
    }

    fun speed(ctx: Context, shelf: String) = prefs(ctx).getFloat("speed:$shelf", 1f)
    fun shuffle(ctx: Context, shelf: String) = prefs(ctx).getBoolean("shuffle:$shelf", false)
    fun repeat(ctx: Context, shelf: String) = prefs(ctx).getBoolean("repeat:$shelf", false)

    private fun tune(ctx: Context, p: Player, shelf: String) {
        p.setPlaybackSpeed(speed(ctx, shelf))
        p.shuffleModeEnabled = shuffle(ctx, shelf)
        p.repeatMode = if (repeat(ctx, shelf)) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
    }

    fun setSpeed(ctx: Context, v: Float) { prefs(ctx).edit().putFloat("speed:$shelfId", v).apply(); retune(ctx) }
    fun setShuffle(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("shuffle:$shelfId", v).apply(); retune(ctx) }
    fun setRepeat(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("repeat:$shelfId", v).apply(); retune(ctx) }
    private fun retune(ctx: Context) { version++; use(ctx) { tune(ctx.applicationContext, it, shelfId) } }

    // ---------- the buttons ----------

    private var link: ListenableFuture<MediaController>? = null

    private fun use(ctx: Context, act: (MediaController) -> Unit) {
        val app = ctx.applicationContext
        val old = link?.takeIf { f -> !f.isDone || runCatching { f.get().isConnected }.getOrDefault(false) }
        val f = old ?: MediaController.Builder(app, SessionToken(app, ComponentName(app, AudioService::class.java))).buildAsync().also { link = it }
        f.addListener({ runCatching { f.get() }.getOrNull()?.let(act) }, ContextCompat.getMainExecutor(app))
    }

    /** The screen goes away; the service plays on by itself. */
    fun release() { link?.let { MediaController.releaseFuture(it) }; link = null }

    private fun item(id: String, name: String, shelf: String, shelfName: String): MediaItem = MediaItem.Builder().setMediaId(Folder.uri(id).toString())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(name).setArtist(shelfName.ifEmpty { "Rucksaga" }).setAlbumTitle(shelfName.ifEmpty { null })
            .setExtras(android.os.Bundle().apply { putString("id", id); putString("shelf", shelf) }).build()).build()

    /** Starts a folder. [id]: the file that was touched; without it the folder goes on from where it was left. */
    fun play(ctx: Context, shelf: Shelf, id: String? = null) {
        if (shelf.tunes.isEmpty()) return
        val left = leftAt(ctx, shelf.id)
        val want = id ?: left?.first
        val i = shelf.tunes.indexOfFirst { it.id == want }
        val at = when { i < 0 -> 0L; id == null -> left?.second ?: 0L; else -> placeOf(ctx, id) }
        val app = ctx.applicationContext
        // Kept for the headset button: it may come when neither the list nor the app is there
        val o = JSONObject().put("shelf", shelf.id).put("name", shelf.name)
            .put("tunes", JSONArray(shelf.tunes.map { JSONArray(listOf(it.id, it.name)) }))
        scope.launch(Dispatchers.IO) { runCatching { val t = File(queueFile(app).path + ".tmp"); t.writeText(o.toString()); t.renameTo(queueFile(app)) } }
        val items = shelf.tunes.map { item(it.id, it.name, shelf.id, shelf.name) }
        use(ctx) { c -> tune(app, c, shelf.id); c.setMediaItems(items, i.coerceAtLeast(0), at); c.prepare(); c.play() }
    }

    fun hasLast(ctx: Context) = queueFile(ctx).exists()

    /** The folder that played last, from where it was left. */
    fun last(ctx: Context): MediaSession.MediaItemsWithStartPosition? = runCatching {
        Folder.load(ctx)
        val o = JSONObject(queueFile(ctx).readText())
        val shelf = o.getString("shelf"); val name = o.getString("name"); val a = o.getJSONArray("tunes")
        val ids = (0 until a.length()).map { a.getJSONArray(it).getString(0) }
        val left = leftAt(ctx, shelf); val i = ids.indexOf(left?.first)
        MediaSession.MediaItemsWithStartPosition(ids.mapIndexed { n, id -> item(id, a.getJSONArray(n).getString(1), shelf, name) }, i.coerceAtLeast(0), if (i < 0) 0L else left!!.second)
    }.getOrNull()

    /** Settings of the folder in the player that was started by the headset button. */
    fun tuneLast(ctx: Context, p: Player) { runCatching { tune(ctx, p, JSONObject(queueFile(ctx).readText()).getString("shelf")) } }

    fun toggle(ctx: Context) = use(ctx) { c ->
        when {
            c.isPlaying || c.playWhenReady && c.playbackState == Player.STATE_BUFFERING -> c.pause()
            // The service was gone after a long pause
            c.mediaItemCount == 0 -> last(ctx.applicationContext)?.let { l -> tuneLast(ctx.applicationContext, c); c.setMediaItems(l.mediaItems, l.startIndex, l.startPositionMs); c.prepare(); c.play() }
            else -> {
                if (c.playbackState == Player.STATE_ENDED) c.seekTo(0, 0)
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                c.play()
            }
        }
    }

    fun next(ctx: Context) = use(ctx) { it.seekToNextMediaItem() }
    /** In the middle of a file: to its beginning. */
    fun previous(ctx: Context) = use(ctx) { it.seekToPrevious() }
    fun back(ctx: Context) = use(ctx) { it.seekBack() }
    fun forward(ctx: Context) = use(ctx) { it.seekForward() }
    fun seek(ctx: Context, ms: Long) { pos = ms; use(ctx) { it.seekTo(ms) } }

    fun close(ctx: Context) {
        use(ctx) { it.pause(); it.stop(); it.clearMediaItems() }
        nowId = null; playing = false
    }

    // ---------- told by the service ----------

    internal fun idOf(m: MediaItem?): String? = m?.mediaMetadata?.extras?.getString("id")
    private fun shelfOf(m: MediaItem?): String = m?.mediaMetadata?.extras?.getString("shelf") ?: ""

    internal fun show(p: Player) {
        val m = p.currentMediaItem
        playing = p.playWhenReady && (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING)
        nowId = idOf(m)
        if (nowId == null) return
        nowName = m?.mediaMetadata?.title?.toString() ?: ""
        shelfId = shelfOf(m); shelfName = m?.mediaMetadata?.albumTitle?.toString() ?: ""
        pos = p.currentPosition.coerceAtLeast(0); length = p.duration.let { if (it == C.TIME_UNSET) 0L else it }
    }

    internal fun asleep() { playing = false }

    /** Writes down where the player is. */
    internal fun store(ctx: Context, p: Player) {
        val m = p.currentMediaItem; val id = idOf(m) ?: return
        // Not opened yet: nothing is known, and the old place must not be spoilt
        if (p.duration == C.TIME_UNSET) return
        val shelf = shelfOf(m)
        if (p.playbackState == Player.STATE_ENDED) prefs(ctx).edit().remove("at:$shelf").remove("pos:$id").apply()
        else {
            prefs(ctx).edit().putString("at:$shelf", "$id\n${p.currentPosition}").apply()
            keepPlace(ctx, id, p.currentPosition, p.duration)
        }
        version++
    }

    /** The player went over to another file. */
    internal fun moved(ctx: Context, p: Player, old: Player.PositionInfo, new: Player.PositionInfo, itself: Boolean) {
        val was = idOf(old.mediaItem)
        if (was != null) {
            if (itself) prefs(ctx).edit().remove("pos:$was").apply()
            else if (oldId == was) keepPlace(ctx, was, old.positionMs, oldLength)
        }
        // Files lying by themselves are separate books: each goes on from its own place. Chapters of a folder start from the beginning
        val id = idOf(new.mediaItem) ?: return
        if (shelfOf(new.mediaItem).isEmpty() && new.positionMs == 0L) placeOf(ctx, id).takeIf { it > 0 }?.let { p.seekTo(it) }
    }
    private var oldId: String? = null
    private var oldLength = 0L
    /** The length of the file that plays, kept for the moment when the player has already left it. */
    internal fun remember(p: Player) { if (p.duration != C.TIME_UNSET) { oldId = idOf(p.currentMediaItem); oldLength = p.duration } }

    internal fun failed(name: String) = tell("Не получилось воспроизвести: $name")
}

/** Plays in the background, with the buttons in the notification, on the locked screen and on a headset. */
@OptIn(UnstableApi::class)
class AudioService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val handler = Handler(Looper.getMainLooper())
    private var ticks = 0
    private var errors = 0

    private val tick = object : Runnable {
        override fun run() {
            Audio.show(player); Audio.remember(player)
            // The phone may switch off at any moment: no more than ten seconds of a book are lost
            if (++ticks % 10 == 0) Audio.store(applicationContext, player)
            if (player.isPlaying) handler.postDelayed(this, 1000)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(p: Player, events: Player.Events) { Audio.show(p) }

        override fun onIsPlayingChanged(on: Boolean) {
            handler.removeCallbacks(tick)
            if (on) { errors = 0; handler.post(tick) } else Audio.store(applicationContext, player)
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_REMOVE) return
            if (old.mediaItemIndex == new.mediaItemIndex) Audio.store(applicationContext, player)
            else Audio.moved(applicationContext, player, old, new, reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
        }

        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) Audio.store(applicationContext, player) }

        override fun onPlayerError(error: PlaybackException) {
            Audio.failed(player.mediaMetadata.title?.toString() ?: "")
            // One broken file does not stop a book; a folder that has gone does
            if (++errors < 3 && player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare() } else player.pause()
        }
    }

    private val callback = object : MediaSession.Callback {
        /** The file is opened by its name in the owner's folder; other programs cannot make the app open anything else. */
        override fun onAddMediaItems(s: MediaSession, c: MediaSession.ControllerInfo, items: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> {
            // Another folder is about to take the place of this one
            Audio.store(applicationContext, player)
            return Futures.immediateFuture(items.mapNotNull { m -> open(m) }.toMutableList())
        }

        @Deprecated("Deprecated in Java")
        override fun onPlaybackResumption(s: MediaSession, c: MediaSession.ControllerInfo): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val l = Audio.last(applicationContext) ?: return Futures.immediateFailedFuture(IllegalStateException("nothing played yet"))
            Audio.tuneLast(applicationContext, player)
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(l.mediaItems.mapNotNull { open(it) }, l.startIndex, l.startPositionMs))
        }
    }

    private fun open(m: MediaItem): MediaItem? = Uri.parse(m.mediaId).takeIf { Folder.owns(it) }?.let { m.buildUpon().setUri(it).build() }

    override fun onCreate() {
        super.onCreate()
        Lang.load(this)
        Folder.load(this)
        player = ExoPlayer.Builder(this)
            // Falls silent for a call or a voice message and goes on after it
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            // The headphones came off: do not go on aloud
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(15_000).setSeekForwardIncrementMs(30_000)
            .build()
        player.addListener(listener)
        val open = PendingIntent.getActivity(this, 7, Intent(this, MainActivity::class.java).putExtra("player", true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(callback)
            .setMediaButtonPreferences(listOf(
                CommandButton.Builder(CommandButton.ICON_SKIP_BACK_15).setDisplayName(Lang.tr("Назад на 15 секунд")).setPlayerCommand(Player.COMMAND_SEEK_BACK)
                    .setSlots(CommandButton.SLOT_OVERFLOW).build(),
                CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_30).setDisplayName(Lang.tr("Вперёд на 30 секунд")).setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                    .setSlots(CommandButton.SLOT_OVERFLOW).build(),
            )).build()
    }

    override fun onGetSession(info: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        Audio.store(applicationContext, player)
        player.removeListener(listener)
        Audio.asleep()
        session?.release(); session = null
        player.release()
        super.onDestroy()
    }
}

/** The button of a headset when the app is not running: goes on with the last folder. Nothing was ever played: does nothing. */
@OptIn(UnstableApi::class)
class HeadsetReceiver : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean = Audio.hasLast(context) && Audio.last(context) != null
}
