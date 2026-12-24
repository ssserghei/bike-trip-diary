package md.serghei.tripdiary

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Whole-country vector maps in the Mapsforge format (.map), drawn on the phone without any network.
 * Plain maps come from mapsforge.org, hiking ones (marked trails, contour lines) from OpenAndroMaps,
 * which are drawn with their own style, Elevate.
 */
object OfflineMaps {
    /** Outlives the settings page, so a download goes on when the page is closed. */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)

    /** Changes when the set of files changes, so screens redraw. */
    var version by mutableStateOf(0)
        private set
    /** Download progress 0..1, or null when idle. */
    var progress by mutableStateOf<Float?>(null)
        private set
    /** What is being downloaded now, and what is happening to it. */
    var current by mutableStateOf<MapOffer?>(null)
        private set
    var stage by mutableStateOf("")
        private set
    private var job: Job? = null
    private var download: Download? = null

    private fun root(ctx: Context) = File(ctx.filesDir, "maps").apply { mkdirs() }
    fun dir(ctx: Context, kind: MapKind) = if (kind == MapKind.PLAIN) root(ctx) else File(root(ctx), "hiking").apply { mkdirs() }

    fun files(ctx: Context, kind: MapKind): List<File> =
        dir(ctx, kind).listFiles { f -> f.isFile && f.name.endsWith(".map") }?.sortedBy { it.name } ?: emptyList()

    fun all(ctx: Context): List<File> = MapKind.entries.flatMap { files(ctx, it) }

    private fun themeDir(ctx: Context) = File(root(ctx), "elevate")

    /** The style file of the hiking maps, or null when it has not been downloaded. */
    fun theme(ctx: Context): File? = themeDir(ctx).walkTopDown().maxDepth(3)
        .filter { it.isFile && it.extension.equals("xml", true) }
        .firstOrNull { it.name.equals("Elevate.xml", true) }

    private fun part(ctx: Context, o: MapOffer) =
        File(dir(ctx, o.kind), o.file + (if (o.kind == MapKind.HIKING) ".zip" else ".map") + ".part")

    /** Megabytes already on the phone from a download that did not finish. */
    fun started(ctx: Context, o: MapOffer): Int = (part(ctx, o).length() / MB).toInt()

    fun hasFind(ctx: Context, o: MapOffer) = SearchIndex.file(ctx, o.kind, o.local).exists()

    private fun findPart(ctx: Context, o: MapOffer) =
        File(dir(ctx, o.kind), o.file + (if (o.kind == MapKind.HIKING) ".poi.zip" else ".poi") + ".part")

    fun metered(ctx: Context) = ctx.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true

    /** Downloads the map with its search, or only the search when [findOnly]. */
    fun start(ctx: Context, o: MapOffer, findOnly: Boolean = false, done: (String) -> Unit) {
        if (current != null) return
        current = o; progress = 0f; stage = "Соединяюсь"
        MapDownloadService.start(ctx)
        job = scope.launch {
            val text = try {
                if (findOnly) {
                    withContext(Dispatchers.IO) { fetchFind(ctx, o) }
                    "Поиск без интернета готов: ${o.title}. Кнопка 🔍 на карте"
                } else {
                    withContext(Dispatchers.IO) { fetch(ctx, o) }
                    version++
                    val find = when {
                        hasFind(ctx, o) || o.findMb > MapCatalog.FIND_WITH_MAP -> true
                        else -> try { withContext(Dispatchers.IO) { fetchFind(ctx, o) }; true } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                    }
                    if (find) "Карта «${o.title}» готова. Включи её на карте: кнопка 🗺"
                    else "Карта «${o.title}» готова, а файл поиска не скачался. Его можно добавить отдельно"
                }
            } catch (_: CancellationException) {
                null
            } catch (e: Exception) {
                if (findOnly) "Поиск не скачался: ${e.message ?: e.javaClass.simpleName}"
                else "Карта не скачалась: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                current = null; progress = null; download = null; version++
            }
            if (text != null) done(text)
        }
    }

    /** Stops the download; what has arrived stays and is used next time. */
    fun pause() {
        val d = download
        job?.cancel()
        if (d != null) scope.launch(Dispatchers.IO) { d.stop() }
    }

    fun dropPart(ctx: Context, o: MapOffer) { Download.discard(part(ctx, o)); version++ }

    private fun fetch(ctx: Context, o: MapOffer) {
        val zip = o.kind == MapKind.HIKING
        val part = part(ctx, o)
        // A hiking map needs room for the archive and for the map unpacked from it
        val need = (o.mb * MB - part.length()).coerceAtLeast(0) + if (zip) o.mb * MB * 3 / 2 else 0
        val free = root(ctx).usableSpace
        if (free < need) throw IOException("не хватает места, нужно ещё ${(need - free) / MB + 1} МБ")
        if (zip && theme(ctx) == null) loadTheme(ctx)
        run(MapCatalog.urls(o), part)
        val dst = File(dir(ctx, o.kind), o.local)
        if (!zip) {
            check(part)
            replace(part, dst)
            Download.discard(part)
        } else {
            stage = "Распаковываю"
            val tmp = File(dst.path + ".tmp")
            try {
                unpackMap(part, tmp)
                check(tmp)
                replace(tmp, dst)
            } catch (e: java.util.zip.ZipException) {
                Download.discard(part)
                throw IOException("архив пришёл повреждённым, скачай его ещё раз")
            } finally { tmp.delete() }
            Download.discard(part)
        }
    }

    /** Downloads the file with places and makes the search out of it. */
    private fun fetchFind(ctx: Context, o: MapOffer) {
        val zip = o.kind == MapKind.HIKING
        val part = findPart(ctx, o)
        // The places unpacked from an archive take three times its size, the search itself about as much as the archive
        val need = (o.findMb * MB - part.length()).coerceAtLeast(0) + o.findMb * MB * if (zip) 4 else 1
        val free = root(ctx).usableSpace
        if (free < need) throw IOException("не хватает места, нужно ещё ${(need - free) / MB + 1} МБ")
        progress = 0f; stage = "Скачиваю поиск"
        run(MapCatalog.findUrls(o), part)
        val poi = if (zip) File(part.path + ".tmp") else part
        try {
            stage = "Готовлю поиск"
            if (zip) unpack(part, poi, ".poi")
            SearchIndex.build(poi, SearchIndex.file(ctx, o.kind, o.local)) { p ->
                if (job?.isActive == false) throw CancellationException()
                progress = p
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (e is java.util.zip.ZipException) Download.discard(part)
            throw e
        } catch (_: android.database.SQLException) {
            Download.discard(part)
            throw IOException("файл поиска повреждён, скачай его ещё раз")
        } finally { if (zip) poi.delete() }
        Download.discard(part)
    }

    private fun replace(from: File, to: File) {
        to.delete()
        if (!from.renameTo(to)) throw IOException("не удалось сохранить файл")
    }

    private fun run(urls: List<String>, part: File) {
        val d = Download(urls, part) { done, total, waiting ->
            if (total > 0) progress = (done.toFloat() / total).coerceIn(0f, 1f)
            stage = if (waiting) "Жду связь, скачано ${done / MB} МБ" else "${done / MB} из ${total / MB} МБ"
        }
        download = d
        if (job?.isActive == false) d.stop()
        d.run()
    }

    /** Throws when the file is not a readable map; the file is then deleted. */
    private fun check(f: File) {
        try {
            org.mapsforge.map.reader.MapFile(f).close()
        } catch (_: Exception) {
            Download.discard(f)
            throw IOException("файл карты повреждён, скачай его ещё раз")
        }
    }

    private fun unpackMap(zip: File, to: File) = unpack(zip, to, ".map")

    private fun unpack(zip: File, to: File, ext: String) = ZipFile(zip).use { z ->
        val e = z.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(ext, true) }.maxByOrNull { it.size }
            ?: throw IOException("в архиве нет файла карты")
        if (e.size > to.parentFile!!.usableSpace) throw IOException("не хватает места, чтобы распаковать ${e.size / MB} МБ")
        z.getInputStream(e).use { i ->
            to.outputStream().use { o ->
                val buf = ByteArray(256 * 1024); var done = 0L
                while (true) {
                    if (job?.isActive == false) throw CancellationException()
                    val n = i.read(buf); if (n < 0) break
                    o.write(buf, 0, n); done += n
                    if (e.size > 0) progress = (done.toFloat() / e.size).coerceIn(0f, 1f)
                }
            }
        }
    }

    /** Downloads the Elevate style and unpacks it as it is. */
    private fun loadTheme(ctx: Context) {
        val part = File(root(ctx), "elevate.zip.part")
        run(MapCatalog.themeUrls, part)
        val tmp = File(root(ctx), "elevate.tmp").apply { deleteRecursively(); mkdirs() }
        try {
            ZipFile(part).use { z ->
                for (e in z.entries()) {
                    val f = File(tmp, e.name)
                    if (!f.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) continue
                    if (e.isDirectory) { f.mkdirs(); continue }
                    f.parentFile?.mkdirs()
                    z.getInputStream(e).use { i -> f.outputStream().use { i.copyTo(it) } }
                }
            }
            themeDir(ctx).deleteRecursively()
            if (!tmp.renameTo(themeDir(ctx)) || theme(ctx) == null) throw IOException("не удалось сохранить стиль походной карты")
        } finally {
            tmp.deleteRecursively()
            Download.discard(part)
        }
    }

    /** Deletes a map together with its search. */
    fun delete(f: File) {
        f.delete()
        File(f.path.removeSuffix(".map") + SearchIndex.EXT).delete()
        version++
    }

    /** Copies a .map file picked on the phone (or a .zip with one inside) into the app. */
    suspend fun import(ctx: Context, uri: Uri, kind: MapKind): String = withContext(Dispatchers.IO) {
        val tmp = File(dir(ctx, kind), "import.tmp")
        val raw = File(dir(ctx, kind), "import.zip.tmp")
        try {
            var name = "map-${System.currentTimeMillis()}.map"
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0)?.let { n -> name = File(n).name }
            }
            val zip = name.endsWith(".zip", true)
            if (!zip && !name.endsWith(".map", true)) return@withContext "Это не карта: нужен файл .map или .zip"
            ctx.contentResolver.openInputStream(uri)!!.use { input -> (if (zip) raw else tmp).outputStream().use { input.copyTo(it, 128 * 1024) } }
            if (zip) unpackMap(raw, tmp)
            check(tmp)
            val dst = File(dir(ctx, kind), name.substringBeforeLast('.') + ".map")
            replace(tmp, dst)
            "Карта ${dst.name} добавлена: ${dst.length() / MB} МБ"
        } catch (e: Exception) {
            "Не удалось добавить карту: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            tmp.delete(); raw.delete()
            progress = null; version++
        }
    }

    const val MB = 1024L * 1024
}

@Composable
fun OfflineMapsSection(state: AppState) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    var kind by remember { mutableStateOf(if (state.mapBase == MapBase.HIKING) MapKind.HIKING else MapKind.PLAIN) }
    var whole by remember { mutableStateOf(false) }
    // What waits for a yes on a paid connection: the map and whether only its search is wanted
    var ask by remember { mutableStateOf<Pair<MapOffer, Boolean>?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) OfflineMaps.scope.launch { state.message = OfflineMaps.import(app, uri, kind) }
    }
    val files = remember(OfflineMaps.version, kind) { OfflineMaps.files(ctx, kind) }
    val now = OfflineMaps.current

    fun go(o: MapOffer, find: Boolean) = OfflineMaps.start(app, o, find) { state.message = it }
    fun want(o: MapOffer, find: Boolean) { if (OfflineMaps.metered(ctx)) ask = o to find else go(o, find) }

    Text("Карты без интернета", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text("Работают без интернета. Скачай карту дома, потом включи её на карте кнопкой 🗺. Вместе с картой приходит поиск посёлков, веломагазинов и других мест: кнопка 🔍.", fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MapKind.entries.forEach { k -> FilterChip(selected = kind == k, onClick = { kind = k; whole = false }, label = { Text(k.title) }) }
    }
    Text(kind.about, fontSize = 13.sp)

    val offers = MapCatalog.of(kind)
    val shown = if (whole) offers else offers.take(MapCatalog.NEAR)
    // The download goes on in its own row; when that row is not on this list, above it
    if (now != null && shown.none { it === now }) Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(now.title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        DownloadLine()
    }
    shown.forEach { o ->
        if (o === now) {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(o.title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                DownloadLine()
            }
            return@forEach
        }
        val have = files.firstOrNull { it.name == o.local }
        val find = remember(OfflineMaps.version, o) { OfflineMaps.hasFind(ctx, o) }
        val part = if (have == null) remember(OfflineMaps.version, o, now) { OfflineMaps.started(ctx, o) } else 0
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(o.title, fontSize = 15.sp)
                Text(
                    when {
                        have != null -> "✓ на телефоне, ${have.length() / OfflineMaps.MB} МБ"
                        part > 0 -> "скачано $part из ${o.mb} МБ"
                        else -> "${o.mb} МБ"
                    }, fontSize = 12.sp,
                )
                if (o.note != null) Text(o.note, fontSize = 12.sp)
                if (find) Text("🔍 поиск на телефоне", fontSize = 12.sp)
                else if (have != null) TextButton(enabled = now == null, onClick = { want(o, true) }) { Text("🔍 Добавить поиск, ${o.findMb} МБ") }
            }
            when {
                have != null -> TextButton(onClick = { OfflineMaps.delete(have) }) { Text("Удалить") }
                else -> {
                    if (part > 0) TextButton(enabled = now == null, onClick = { OfflineMaps.dropPart(ctx, o) }) { Text("✕") }
                    if (find) TextButton(onClick = { OfflineMaps.delete(File(OfflineMaps.dir(ctx, kind), o.local)) }) { Text("Убрать поиск") }
                    Button(enabled = now == null, onClick = { want(o, false) }) {
                        Text(if (part > 0) "Продолжить" else "Скачать")
                    }
                }
            }
        }
    }
    TextButton(onClick = { whole = !whole }) { Text(if (whole) "Свернуть список" else "Вся Европа: ещё ${offers.size - MapCatalog.NEAR}") }

    // Files added by hand or left from an older list
    files.filter { f -> offers.none { it.local == f.name } }.forEach { f ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${f.name} · ${f.length() / OfflineMaps.MB} МБ", modifier = Modifier.weight(1f), fontSize = 14.sp)
            TextButton(onClick = { OfflineMaps.delete(f) }) { Text("Удалить") }
        }
    }
    OutlinedButton(enabled = now == null, onClick = { picker.launch(arrayOf("*/*")) }) { Text("Добавить файл с телефона") }
    Text(
        if (kind == MapKind.HIKING) "Карты: OpenAndroMaps.org (CC BY-NC-ND 4.0). Стиль: Elevate, Tobias Kuehn (CC BY-NC-SA 4.0). Данные © участники OpenStreetMap."
        else "Карты: mapsforge.org. Данные © участники OpenStreetMap.",
        fontSize = 12.sp,
    )

    ask?.let { (o, find) ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text("Сейчас мобильный интернет") },
            text = { Text(if (find) "Поиск «${o.title}» весит ${o.findMb} МБ. Лучше скачать его по Wi-Fi." else "Карта «${o.title}» весит ${o.mb} МБ. Лучше скачать её по Wi-Fi.") },
            confirmButton = { TextButton(onClick = { ask = null; go(o, find) }) { Text("Всё равно скачать") } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun DownloadLine() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(OfflineMaps.stage, fontSize = 13.sp)
            LinearProgressIndicator(progress = { OfflineMaps.progress ?: 0f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        OutlinedButton(onClick = { OfflineMaps.pause() }) { Text("Пауза") }
    }
}
