package md.serghei.tripdiary

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-update from the releases of the app's GitHub repository. The repository is private, so a
 * token that can read it is needed; the system installer still asks the user to confirm.
 */
object Updater {
    const val REPO = "ssserghei/bike-trip-diary"
    /** The public download page: the newest build for those who have no token for the private repository. */
    const val PUBLIC = "https://raw.githubusercontent.com/ssserghei/velo-live/main/app/version.json"

    /** Looks at the public page. Returns true when a newer build lies there. */
    private fun checkPublic(ctx: Context): Boolean = try {
        val c = open(PUBLIC, null, "application/json")
        c.instanceFollowRedirects = true
        c.useCaches = false
        val ok = c.responseCode == 200
        val o = if (ok) JSONObject(c.inputStream.bufferedReader().use { it.readText() }) else JSONObject()
        c.disconnect()
        val build = o.optInt("build")
        val mine = current(ctx)
        if (ok && build > mine && o.optString("url").startsWith("https://")) {
            found = Found(build, o.getString("url"), o.optLong("size"), "")
            status = "Есть сборка $build (установлена $mine)"
            true
        } else {
            found = null
            status = if (ok) "Установлена последняя сборка: $mine" else "Нет связи для проверки обновлений"
            false
        }
    } catch (e: Exception) {
        status = "Нет связи для проверки обновлений"
        false
    }
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("update", Context.MODE_PRIVATE)

    /** A newer build found by the last check. */
    class Found(val build: Int, val assetUrl: String, val size: Long, val notes: String)
    var found by mutableStateOf<Found?>(null)
    var status by mutableStateOf("")
    /** The automatic check has run in this launch of the app. */
    var asked = false
    /** Download progress 0..1, or null when idle. */
    var progress by mutableStateOf<Float?>(null)

    fun auto(ctx: Context) = prefs(ctx).getBoolean("auto", true)
    fun setAuto(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("auto", v).apply()
    fun ownToken(ctx: Context) = prefs(ctx).getString("token", "") ?: ""
    fun setToken(ctx: Context, v: String) = prefs(ctx).edit().putString("token", v.trim()).apply()
    /** The update token, or the one of the page for friends if it happens to cover this repository too. */
    private fun token(ctx: Context) = ownToken(ctx).ifBlank { Publisher.settings(ctx).token }

    fun current(ctx: Context): Int = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toInt()
    } catch (_: Exception) { 0 }

    private fun open(url: String, token: String?, accept: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 60_000
        c.instanceFollowRedirects = false
        if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Accept", accept)
        return c
    }

    /** Looks at the latest release. Returns true when a newer build exists. */
    suspend fun check(ctx: Context): Boolean = withContext(Dispatchers.IO) {
        val token = token(ctx)
        if (token.isBlank()) return@withContext checkPublic(ctx)
        try {
            val c = open("https://api.github.com/repos/$REPO/releases/latest", token, "application/vnd.github+json")
            val code = c.responseCode
            if (code != 200) {
                status = if (code == 404 || code == 401 || code == 403) "Токен не видит репозиторий приложения (ответ $code)" else "Ошибка проверки: $code"
                c.disconnect()
                // The token does not cover the app's repository (the one of the friends' page, say): the public page will do
                if (code == 404 || code == 401 || code == 403) return@withContext checkPublic(ctx)
                return@withContext false
            }
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            c.disconnect()
            val build = o.optString("tag_name").removePrefix("build-").toIntOrNull() ?: 0
            val assets = o.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }.firstOrNull { it.optString("name").endsWith(".apk") }
            val mine = current(ctx)
            if (apk != null && build > mine) {
                found = Found(build, apk.getString("url"), apk.optLong("size"), o.optString("body").take(600))
                status = "Есть сборка $build (установлена $mine)"
                true
            } else {
                found = null
                status = "Установлена последняя сборка: $mine"
                false
            }
        } catch (e: Exception) {
            status = "Нет связи для проверки обновлений"
            false
        }
    }

    /** Downloads the APK of [f] and opens the system installer. */
    suspend fun install(ctx: Context, f: Found): String? = withContext(Dispatchers.IO) {
        try {
            progress = 0f
            val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "Rucksaga-${f.build}.apk")
            // The API answers with a redirect to a signed address, which must be fetched without the token
            var c = open(f.assetUrl, token(ctx).takeIf { f.assetUrl.startsWith("https://api.github.com/") }, "application/octet-stream")
            if (c.responseCode in 300..399) {
                val next = c.getHeaderField("Location"); c.disconnect()
                c = open(next, null, "application/octet-stream")
                c.instanceFollowRedirects = true
            }
            if (c.responseCode != 200) { val code = c.responseCode; c.disconnect(); progress = null; return@withContext "Не удалось скачать: $code" }
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024); var done = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        if (f.size > 0) progress = (done.toFloat() / f.size).coerceIn(0f, 1f)
                    }
                }
            }
            c.disconnect()
            progress = null
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
            ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            null
        } catch (e: Exception) {
            progress = null
            "Не удалось скачать: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}

/** Ten seconds after the app opens: look for a newer build and offer it. */
@Composable
fun UpdatePrompt(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (Updater.asked) return@LaunchedEffect
        delay(10_000)
        Updater.asked = true
        if (Updater.auto(ctx) && !Recorder.active && Updater.check(ctx.applicationContext)) show = true
    }
    val f = Updater.found
    if (show && f != null) {
        AlertDialog(
            onDismissRequest = { if (Updater.progress == null) show = false },
            title = { Text("⬆️ Есть новая сборка ${f.build}") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text("У тебя сборка ${Updater.current(ctx)}. Скачать (${f.size / 1_000_000} МБ) и установить? Дневник и рюкзак сохранятся.")
                    Updater.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) }
                }
            },
            confirmButton = {
                TextButton(enabled = Updater.progress == null, onClick = {
                    scope.launch {
                        val err = Updater.install(ctx.applicationContext, f)
                        if (err != null) state.message = err
                        show = false
                    }
                }) { Text("Обновить", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(enabled = Updater.progress == null, onClick = { show = false }) { Text("Позже") } },
        )
    }
}

/** Settings block on the «Ещё» tab. */
@Composable
fun UpdateSection(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var auto by remember { mutableStateOf(Updater.auto(ctx)) }
    var token by remember { mutableStateOf(Updater.ownToken(ctx)) }
    Text("Обновление приложения", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text("Установлена сборка ${Updater.current(ctx)}. " + Updater.status, fontSize = 13.sp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = auto, onCheckedChange = { auto = it; Updater.setAuto(ctx, it) })
        Text("Проверять при открытии (через 10 секунд)", fontSize = 14.sp)
    }
    OutlinedTextField(
        value = token, onValueChange = { token = it; Updater.setToken(ctx, it) }, singleLine = true,
        label = { Text("Токен для обновлений (Contents: read)") }, modifier = Modifier.fillMaxWidth(),
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
    )
    Text("Репозиторий приложения закрытый, поэтому нужен токен GitHub с правом «Contents: Read-only» на ${Updater.REPO}. " +
        "Если поле пустое, берётся токен страницы для друзей.", fontSize = 12.sp)
    Row {
        OutlinedButton(enabled = Updater.progress == null, onClick = {
            scope.launch { Updater.check(ctx.applicationContext) }
        }) { Text("Проверить сейчас") }
        Updater.found?.let { f ->
            OutlinedButton(enabled = Updater.progress == null, modifier = Modifier.padding(start = 8.dp), onClick = {
                scope.launch { Updater.install(ctx.applicationContext, f)?.let { state.message = it } }
            }) { Text("Установить сборку ${f.build}") }
        }
    }
    Updater.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) }
}
