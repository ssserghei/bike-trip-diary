package md.serghei.tripdiary

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Whole-country vector maps in the Mapsforge format (.map), drawn on the phone without any network.
 * The files are made from OpenStreetMap data for offline use and are free to download and keep.
 */
object OfflineMaps {
    const val SITE = "https://download.mapsforge.org/maps/v5/europe/"
    val presets = listOf("Молдова" to "moldova", "Румыния" to "romania", "Украина" to "ukraine", "Болгария" to "bulgaria", "Венгрия" to "hungary")

    /** Outlives the settings page, so a download goes on when the page is closed. */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)

    /** Changes when the set of files changes, so screens redraw. */
    var version by mutableStateOf(0)
    /** Download progress 0..1, or null when idle. */
    var progress by mutableStateOf<Float?>(null)

    fun dir(ctx: Context) = File(ctx.filesDir, "maps").apply { mkdirs() }
    fun files(ctx: Context): List<File> = dir(ctx).listFiles { f -> f.name.endsWith(".map") }?.sortedBy { it.name } ?: emptyList()

    suspend fun download(ctx: Context, url: String): String = withContext(Dispatchers.IO) {
        val name = url.substringAfterLast('/').substringBefore('?').ifBlank { "map.map" }.let { if (it.endsWith(".map")) it else "$it.map" }
        val tmp = File(dir(ctx), "$name.part")
        try {
            progress = 0f
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "Rucksaga (${ctx.packageName})")
            if (c.responseCode != 200) { val code = c.responseCode; c.disconnect(); return@withContext "Не удалось скачать карту: ответ $code. Проверь адрес или скачай файл браузером." }
            val total = c.contentLengthLong
            c.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(128 * 1024); var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        if (total > 0) progress = (done.toFloat() / total).coerceIn(0f, 1f)
                    }
                }
            }
            c.disconnect()
            val dst = File(dir(ctx), name); dst.delete(); tmp.renameTo(dst)
            version++
            "Карта $name скачана: ${dst.length() / 1_000_000} МБ"
        } catch (e: Exception) {
            tmp.delete()
            "Не удалось скачать карту: ${e.message ?: e.javaClass.simpleName}"
        } finally { progress = null }
    }

    /** Copies a .map file picked on the phone into the app. */
    suspend fun import(ctx: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        try {
            var name = "map-${System.currentTimeMillis()}.map"
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0)?.let { n -> name = n }
            }
            if (!name.endsWith(".map")) return@withContext "Это не файл карты .map"
            val dst = File(dir(ctx), name)
            ctx.contentResolver.openInputStream(uri)!!.use { input -> dst.outputStream().use { input.copyTo(it, 128 * 1024) } }
            version++
            "Карта $name добавлена: ${dst.length() / 1_000_000} МБ"
        } catch (e: Exception) {
            "Не удалось добавить карту: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}

@Composable
fun OfflineMapsSection(state: AppState) {
    val ctx = LocalContext.current
    val scope = OfflineMaps.scope
    var url by remember { mutableStateOf(OfflineMaps.SITE + "moldova.map") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { state.message = OfflineMaps.import(ctx.applicationContext, uri) }
    }
    val files = remember(OfflineMaps.version) { OfflineMaps.files(ctx) }
    Text("Офлайн-карты", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text("Карта целой страны одним файлом, рисуется на телефоне без интернета. После скачивания включи на карте слой «📴 Офлайн-карта» (кнопка слоёв).", fontSize = 13.sp)
    if (files.isEmpty()) Text("Карт пока нет.", fontSize = 13.sp)
    files.forEach { f ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("📴 ${f.name} · ${f.length() / 1_000_000} МБ", modifier = Modifier.weight(1f), fontSize = 14.sp)
            TextButton(onClick = { f.delete(); OfflineMaps.version++ }) { Text("Удалить") }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OfflineMaps.presets.forEach { (title, file) ->
            AssistChip(onClick = { url = OfflineMaps.SITE + "$file.map" }, label = { Text(title) })
        }
    }
    OutlinedTextField(value = url, onValueChange = { url = it.trim() }, label = { Text("Адрес файла .map") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = OfflineMaps.progress == null && url.startsWith("http"), onClick = {
            scope.launch { state.message = OfflineMaps.download(ctx.applicationContext, url) }
        }) { Text("Скачать") }
        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Добавить файл с телефона") }
    }
    OfflineMaps.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) }
    TextButton(onClick = {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(OfflineMaps.SITE))) } catch (_: Exception) { }
    }) { Text("Список всех карт на сайте Mapsforge") }
    Text("Качай по Wi-Fi: Молдова около 50 МБ, Румыния несколько сотен. Данные © участники OpenStreetMap.", fontSize = 12.sp)
}
