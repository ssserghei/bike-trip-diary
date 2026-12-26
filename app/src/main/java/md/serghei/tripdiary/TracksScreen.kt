package md.serghei.tripdiary

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Pages of the «Ещё» tab, in the order of the list. */
private enum class More(val group: String, val emoji: String, val title: String) {
    KNOWLEDGE("В походе", "📚", "База знаний"),
    TRACKS("В походе", "🗺", "Маршруты и треки"),
    MAPS("В походе", "📴", "Карты без интернета"),
    AUDIO("В походе", "🎧", "Музыка и аудиокниги"),
    SENSOR("В походе", "❤️", "Датчик пульса"),
    PARTY("В походе", "👥", "Отряд"),
    FRIENDS("Дневник", "🌐", "Страница для друзей"),
    PHOTO("Дневник", "📷", "Фото из галереи на карту"),
    EXPORT("Дневник", "📊", "Выгрузить в Excel или GPX"),
    TABLE("Дневник", "📋", "Рюкзак в Excel, в обе стороны"),
    BACKUP("Дневник", "💾", "Резервная копия"),
    RATES("Дневник", "💶", "Курсы валют"),
    NIGHT("Приложение", "🌙", "День и ночь"),
    LANGUAGE("Приложение", "🔤", "Язык · Limba · Language"),
    UPDATE("Приложение", "⬆️", "Обновление"),
    TOUR("Приложение", "🎓", "Быстрый тур"),
}

/** The whole tab on one screen: a line per page with its present state on the right. */
@Composable
private fun MoreList(state: AppState, busy: String?, onOpen: (More) -> Unit) {
    val ctx = LocalContext.current
    val published = remember { Publisher.settings(ctx).enabled }
    val copied = remember(state.version) { Backup.lastAutoBackup(ctx) }
    val maps = remember(OfflineMaps.version) { OfflineMaps.all(ctx).size }
    // Somebody waits for an answer: the line turns red
    val waits = Party.joiners.isNotEmpty() || Squad.requests.isNotEmpty()
    fun status(m: More): String = when (m) {
        More.KNOWLEDGE -> "звери, узлы, ремонт, помощь"
        More.TRACKS -> if (state.tracks.isEmpty()) "пока нет" else "${state.tracks.size} шт."
        More.MAPS -> OfflineMaps.progress?.let { "скачиваю ${(it * 100).toInt()} %" } ?: if (maps == 0) "не скачаны" else "$maps шт."
        More.AUDIO -> if (Audio.playing) "играет" else ""
        More.SENSOR -> HeartRate.bpm?.let { "$it уд/мин" } ?: if (HeartRate.savedName(ctx) == null) "не выбран" else HeartRate.status
        More.PARTY -> when {
            waits -> "ждут ответа"
            Squad.unread > 0 -> "💬 ${Squad.unread}"
            Party.mates.isEmpty() -> "идёшь один"
            else -> "в отряде ${Party.mates.size + 1}"
        }
        More.FRIENDS -> if (published) "включена" else "выключена"
        More.BACKUP -> if (copied > 0) Fmt.dateTime(copied) else "ещё не было"
        More.RATES -> Money.currencies.filter { it != "EUR" }.joinToString()
        More.NIGHT -> Night.mode.title.substringAfter(' ')
        More.LANGUAGE -> when (Lang.code) { "ro" -> "Română"; "en" -> "English"; else -> "Русский" }
        More.UPDATE -> Updater.found?.let { "есть сборка ${it.build}" } ?: "сборка ${Updater.current(ctx)}"
        More.TABLE -> if (!ExcelSync.on) "выключено" else if (ExcelSync.trouble != null) "ошибка" else if (ExcelSync.waiting != null) "есть правки" else "включено"
        More.PHOTO, More.EXPORT, More.TOUR -> ""
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
        busy?.let { Text("⏳ $it", fontWeight = FontWeight.Bold) }
        More.entries.groupBy { it.group }.forEach { (group, list) ->
            Text(group, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp, top = 7.dp, bottom = 3.dp))
            Card {
                list.forEachIndexed { i, m ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(m) }.heightIn(min = 42.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val hot = m == More.PARTY && waits || m == More.UPDATE && Updater.found != null
                        androidx.compose.material3.Text(m.emoji, fontSize = 19.sp, modifier = Modifier.width(34.dp))
                        Text(m.title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(status(m), fontSize = 13.sp, maxLines = 1, fontWeight = if (hot) FontWeight.Bold else null,
                            color = if (hot) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        androidx.compose.material3.Text("›", fontSize = 18.sp, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun TracksScreen(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var toDelete by remember { mutableStateOf<Track?>(null) }

    fun run(label: String, block: suspend () -> String) {
        busy = label
        scope.launch {
            val msg = runCatching { block() }.getOrElse { "Ошибка: ${it.message}" }
            busy = null
            state.message = msg
        }
    }

    val gpxPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        run("Импорт GPX…") {
            var n = 0
            for (u in uris) {
                val name = displayName(ctx, u)?.substringBeforeLast('.') ?: "Трек"
                val r = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(u)!!.use { Gpx.parse(it) }
                }
                if (r.points.size == 0 && r.waypoints.isEmpty()) continue
                state.importGpx(r, name)
                n++
            }
            if (n == 0) "В файле не нашлось ни трека, ни точек" else "Импортировано файлов: $n"
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        run("Импорт фото…") {
            val done = state.donePoints()
            var onTrack = 0; var byGps = 0; var none = 0
            for (u in uris) {
                val ph = Photos.import(ctx, u) ?: continue
                var lat = ph.lat; var lon = ph.lon
                if (lat != null) byGps++
                else {
                    val p = ph.timeMs?.let { Geo.positionAt(done, it) }
                    if (p != null) { lat = p.first; lon = p.second; onTrack++ } else none++
                }
                state.save(
                    Entry(
                        type = EntryType.NOTE, time = ph.timeMs ?: System.currentTimeMillis(),
                        lat = lat, lon = lon, photos = listOf(ph.path),
                    )
                )
            }
            "Фото: $byGps по GPS из снимка, $onTrack привязано к треку по времени, $none без места"
        }
    }

    val csvSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) run("Экспорт…") {
            withContext(Dispatchers.IO) {
                ctx.contentResolver.openOutputStream(uri)!!.use { writeCsv(state.entries.filter { !it.imported }, it) }
            }
            "Дневник сохранён в CSV"
        }
    }
    val gpxSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        if (uri != null) run("Экспорт…") {
            withContext(Dispatchers.IO) {
                ctx.contentResolver.openOutputStream(uri)!!.use { os ->
                    OutputStreamWriter(os, Charsets.UTF_8).use { w ->
                        Gpx.writeWaypoints(state.entries.filter { !it.imported && it.type != EntryType.FOOD && it.type != EntryType.WATER }, w)
                    }
                }
            }
            "Метки сохранены в GPX — их можно открыть в OsmAnd"
        }
    }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restoreUri = uri }
    val zipSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) run("Резервная копия…") {
            withContext(Dispatchers.IO) {
                ctx.contentResolver.openOutputStream(uri)!!.use { os -> writeBackup(ctx, state, os) }
            }
            "Резервная копия сохранена"
        }
    }

    var page by rememberSaveable { mutableStateOf<More?>(null) }
    val open = page
    if (open == null) {
        MoreList(state, busy) { m ->
            when (m) {
                More.KNOWLEDGE -> Knowledge.open = true
                More.TOUR -> Tour.open = true
                More.TABLE -> ExcelSync.page = true
                More.AUDIO -> Audio.page = true
                else -> page = m
            }
        }
    } else {
        androidx.activity.compose.BackHandler { page = null }
        // Each page keeps its own scroll position from the top
        androidx.compose.runtime.key(open) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(onClick = { page = null }) { Text("← Назад", fontSize = 16.sp) }
                busy?.let { Text("⏳ $it", fontWeight = FontWeight.Bold) }
                when (open) {
                    More.TRACKS -> {
                        Text("Треки и маршруты", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Свой трек пишется кнопкой «⏺ Записать трек» на карте. Готовый маршрут (GPX) можно открыть кнопкой ниже " +
                                "или через «Поделиться» → «Rucksaga» из любого приложения. " +
                                "Трек со временем считается пройденным (красится по скорости), без времени — планом.",
                            fontSize = 13.sp,
                        )
                        Button(onClick = { gpxPicker.launch(arrayOf("*/*")) }, enabled = busy == null) { Text("Импорт GPX") }

                        if (state.tracks.isEmpty()) Text("Треков пока нет.")
                        state.tracks.forEach { t ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked = t.visible, onCheckedChange = { v -> scope.launch { state.updateTrack(t.id, visible = v) } })
                                        Column(Modifier.weight(1f)) {
                                            Text(t.name, fontWeight = FontWeight.Medium)
                                            val wpts = state.entries.count { it.imported && it.trackId == t.id }
                                            Text("${Fmt.km(t.lengthM)} · ${t.pointCount} точек" + (if (wpts > 0) " · $wpts меток" else ""), fontSize = 13.sp)
                                        }
                                        TextButton(onClick = { toDelete = t }) { Text("Удалить") }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TrackKind.entries.forEach { k ->
                                            FilterChip(selected = t.kind == k, onClick = { scope.launch { state.updateTrack(t.id, kind = k) } }, label = { Text(k.label) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                    More.PHOTO -> {
                        Text("Фото", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        Text(
                            "Выбери фото из галереи — приложение поставит их на карту: по GPS из снимка, а если его нет — " +
                                "по времени съёмки на пройденный трек (нужен импортированный трек со временем).",
                            fontSize = 13.sp,
                        )
                        OutlinedButton(onClick = { photoPicker.launch("image/*") }, enabled = busy == null) { Text("Импорт фото на трек") }
                    }
                    More.MAPS -> {
                        OfflineMapsSection(state)
                        Text(
                            "Карта берётся из OpenStreetMap и кэшируется: просмотри район маршрута дома через Wi-Fi " +
                                "на нужных масштабах, и он будет виден без интернета.",
                            fontSize = 13.sp,
                        )
                    }
                    More.SENSOR -> SensorSection()
                    More.PARTY -> PartySection(state) { Hero.editing = true }
                    More.FRIENDS -> LiveSection(busy == null) { label, block -> run(label, block) }
                    More.EXPORT -> {
                        Text("Экспорт", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        OutlinedButton(onClick = { csvSaver.launch("velodnevnik.csv") }, enabled = busy == null) { Text("Дневник в CSV (для Excel)") }
                        OutlinedButton(onClick = { gpxSaver.launch("metki.gpx") }, enabled = busy == null) { Text("Метки в GPX (для OsmAnd)") }
                    }
                    More.BACKUP -> {
                        Text("Резервная копия", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        Text(
                            "Новая версия приложения ставится поверх старой, и дневник сохраняется. На всякий случай приложение " +
                                "раз в день и после каждой записи трека само кладёт копию (база + фото) в «Загрузки/Velodnevnik» " +
                                "(хранятся 14 последних). Эта папка переживает удаление приложения и смену телефона, " +
                                "если её скопировать.",
                            fontSize = 13.sp,
                        )
                        val last = Backup.lastAutoBackup(ctx)
                        Text(if (last > 0) "Последняя копия: ${Fmt.dateTime(last)}" else "Копий ещё не было", fontSize = 13.sp)
                        Button(onClick = {
                            run("Сохраняю копию…") { Backup.autoBackup(ctx, state, force = true)?.let { "Сохранено в Загрузки/Velodnevnik: $it" } ?: "Нечего сохранять — дневник пуст" }
                        }, enabled = busy == null) { Text("Сохранить копию сейчас") }
                        OutlinedButton(onClick = { zipSaver.launch("velodnevnik-backup.zip") }, enabled = busy == null) { Text("Сохранить копию в другое место…") }
                        OutlinedButton(onClick = { restorePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, enabled = busy == null) {
                            Text("Восстановить из копии…")
                        }
                    }
                    More.RATES -> {
                        Text("Курсы валют", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        Text("Траты пишутся в той валюте, в которой платил; в итогах всё пересчитывается в евро по этим курсам.", fontSize = 13.sp)
                        Money.currencies.filter { it != "EUR" }.forEach { c ->
                            var text by remember(c) { mutableStateOf(Money.fmt(Math.round(100 / (state.rates[c] ?: 1.0)) / 100.0)) }
                            OutlinedTextField(
                                value = text,
                                onValueChange = { v ->
                                    text = v.filter { it.isDigit() || it == '.' || it == ',' }
                                    text.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let { state.setRate(c, 1 / it) }
                                },
                                label = { Text("1 € = … $c") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                            )
                        }
                    }
                    More.NIGHT -> NightPicker()
                    More.LANGUAGE -> LanguagePicker()
                    More.UPDATE -> UpdateSection(state)
                    More.KNOWLEDGE, More.TOUR, More.TABLE, More.AUDIO -> {}
                }
            }
        }
    }

    restoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreUri = null },
            title = { Text("Восстановить дневник из копии?") },
            text = { Text("Текущие записи и треки заменятся данными из файла. Перед этим текущее состояние тоже сохранится копией в «Загрузки/Velodnevnik».") },
            confirmButton = {
                TextButton(onClick = { restoreUri = null; run("Восстанавливаю…") { Backup.restore(ctx, state, uri) } }) { Text("Восстановить") }
            },
            dismissButton = { TextButton(onClick = { restoreUri = null }) { Text("Отмена") } },
        )
    }

    toDelete?.let { t ->
        var withEntries by remember(t.id) { mutableStateOf(t.kind == TrackKind.DONE) }
        var span by remember(t.id) { mutableStateOf<Pair<Long, Long>?>(null) }
        LaunchedEffect(t.id) {
            val p = state.points(t.id)
            if (p.hasTime && p.size > 0) span = p.time[0] - 10 * 60_000L to p.time[p.size - 1] + 10 * 60_000L
        }
        val inSpan = span?.let { (a, b) -> state.entries.filter { !it.imported && it.time in a..b } } ?: emptyList()
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Удалить «${t.name}»?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Удалится трек и метки, пришедшие из этого GPX.")
                    if (inSpan.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = withEntries, onCheckedChange = { withEntries = it })
                            Text("И записи дневника за время трека: ${inSpan.size} (еда, траты, метки, фото)", fontSize = 14.sp)
                        }
                    }
                    if (Publisher.settings(ctx).enabled) Text("Страница для друзей обновится сразу.", fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    toDelete = null
                    val drop = if (withEntries) inSpan else emptyList()
                    scope.launch {
                        state.deleteTrack(t.id)
                        drop.forEach { state.delete(it) }
                        if (Publisher.settings(ctx).enabled) {
                            state.message = withContext(Dispatchers.IO) { Publisher.publish(ctx.applicationContext) }
                        } else state.message = "Трек удалён" + if (drop.isNotEmpty()) ", записей: ${drop.size}" else ""
                    }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Отмена") } },
        )
    }
}

private fun displayName(ctx: Context, uri: Uri): String? =
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

private fun csvCell(s: String) = "\"" + s.replace("\"", "\"\"") + "\""

private fun writeCsv(entries: List<Entry>, os: java.io.OutputStream) {
    val w = OutputStreamWriter(os, Charsets.UTF_8)
    w.write("\uFEFF") // so Excel reads Cyrillic correctly
    w.write("Дата;Время;Тип;Вид;Что;Ккал;Вода мл;Цена;Валюта;Где;Заметка;Широта;Долгота;Фото\n")
    for (e in entries.sortedBy { it.time }) {
        w.write(
            listOf(
                Fmt.day(e.time).toString(), Fmt.time(e.time), e.type.label, e.sub, e.title,
                e.kcal?.toString() ?: "", e.waterMl?.toString() ?: "",
                e.price?.toString()?.replace('.', ',') ?: "", if (e.price != null) e.currency else "", e.place, e.note,
                e.lat?.toString() ?: "", e.lon?.toString() ?: "", e.photos.size.toString(),
            ).joinToString(";") { csvCell(it) } + "\n"
        )
    }
    w.flush()
}

suspend fun writeBackup(ctx: Context, state: AppState, os: java.io.OutputStream) {
    val zip = ZipOutputStream(os)
    zip.putNextEntry(ZipEntry("velodnevnik.csv"))
    writeCsv(state.entries.filter { !it.imported }, NonClosing(zip))
    zip.closeEntry()
    zip.putNextEntry(ZipEntry("metki.gpx"))
    OutputStreamWriter(NonClosing(zip), Charsets.UTF_8).let { w ->
        Gpx.writeWaypoints(state.entries.filter { !it.imported }, w); w.flush()
    }
    zip.closeEntry()
    // The database itself, so everything can be restored later
    val dbFile = ctx.getDatabasePath("diary.db")
    state.db.writableDatabase.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { it.moveToFirst() }
    if (dbFile.exists()) {
        zip.putNextEntry(ZipEntry("diary.db"))
        dbFile.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }
    for (t in state.tracks) {
        val p = state.points(t.id)
        zip.putNextEntry(ZipEntry("tracks/${t.id}_${t.name.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")}.gpx"))
        val w = OutputStreamWriter(NonClosing(zip), Charsets.UTF_8)
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Rucksaga\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n<trk><name>")
        w.write(t.name.replace("&", "&amp;").replace("<", "&lt;"))
        w.write("</name><trkseg>\n")
        for (i in 0 until p.size) {
            if (i > 0 && p.seg[i] != p.seg[i - 1]) w.write("</trkseg><trkseg>\n")
            w.write("<trkpt lat=\"${p.lat[i]}\" lon=\"${p.lon[i]}\"><ele>${p.ele[i]}</ele>")
            if (p.time[i] > 0) w.write("<time>${java.time.Instant.ofEpochMilli(p.time[i])}</time>")
            w.write("</trkpt>\n")
        }
        w.write("</trkseg></trk>\n</gpx>\n")
        w.flush()
        zip.closeEntry()
    }
    for (f in Photos.dir(ctx).listFiles().orEmpty()) {
        zip.putNextEntry(ZipEntry("photos/" + f.name))
        f.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }
    zip.finish()
}

/** Lets writers flush into a zip entry without closing the whole zip. */
private class NonClosing(private val out: java.io.OutputStream) : java.io.FilterOutputStream(out) {
    override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
    override fun close() = flush()
}

/** Settings of the public page that friends can follow. */
@Composable
private fun LiveSection(enabledButtons: Boolean, run: (String, suspend () -> String) -> Unit) {
    val ctx = LocalContext.current
    val initial = remember { Publisher.settings(ctx) }
    var repo by remember { mutableStateOf(initial.repo) }
    var token by remember { mutableStateOf(initial.token) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var delay by remember { mutableStateOf(initial.delayMin) }
    var status by remember { mutableStateOf(Publisher.status(ctx)) }
    fun store() = Publisher.save(ctx, Publisher.Settings(repo, token, enabled, delay))

    Text("Страница для друзей", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text(
        "Приложение выкладывает трек, метки, фото, еду и траты на страницу GitHub Pages: при открытии приложения, " +
            "каждые 30 минут во время записи трека и после её остановки (когда есть интернет). " +
            "Страница публичная: кто знает ссылку, тот видит. Задержка прячет самые свежие точки, чтобы не было видно, где ты сейчас ночуешь.",
        fontSize = 13.sp,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = enabled, onCheckedChange = { enabled = it; store() })
        Text("Публиковать")
    }
    OutlinedTextField(
        value = repo, onValueChange = { repo = it.trim(); store() },
        label = { Text("Репозиторий (владелец/имя)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = token, onValueChange = { token = it.trim(); store() },
        label = { Text("Токен GitHub (Contents: read and write)") }, singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
    Text("Задержка показа:", fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0 to "нет", 60 to "1 ч", 180 to "3 ч", 720 to "12 ч").forEach { (m, l) ->
            FilterChip(selected = delay == m, onClick = { delay = m; store() }, label = { Text(l) })
        }
    }
    // Privacy: home zone and markers only along the route
    val p0 = remember { Publisher.privacy(ctx) }
    var home by remember { mutableStateOf(if (p0.lat != null && p0.lon != null) p0.lat to p0.lon else null) }
    var radius by remember { mutableStateOf(p0.radiusM) }
    var nearTrack by remember { mutableStateOf(p0.onlyNearTrack) }
    fun storePrivacy() = Publisher.savePrivacy(ctx, Publisher.Privacy(home?.first, home?.second, radius, nearTrack))
    Text("🔒 Приватность", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = nearTrack, onCheckedChange = { nearTrack = it; storePrivacy() })
        Text("Метки и фото на карте — только рядом с опубликованным треком (300 м). Остальные записи видны в списках без места.", fontSize = 13.sp)
    }
    Text(
        if (home == null) "Зона «дом» не задана." else "Зона «дом»: радиус ${radius} м — ничего внутри неё не публикуется (трек, метки, фото).",
        fontSize = 13.sp,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = {
            val loc = Recorder.lastLocation ?: Locator.lastKnown(ctx)
            if (loc != null) { home = loc.latitude to loc.longitude; storePrivacy() }
        }) { Text(if (home == null) "🏠 Я сейчас дома" else "🏠 Обновить") }
        if (home != null) TextButton(onClick = { home = null; storePrivacy() }) { Text("Убрать") }
    }
    if (home != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(500, 1000, 2000, 5000).forEach { r ->
            FilterChip(selected = radius == r, onClick = { radius = r; storePrivacy() }, label = { Text(if (r < 1000) "$r м" else "${r / 1000} км") })
        }
    }
    if (repo.contains('/')) Text("Ссылка для друзей: " + Publisher.pageUrl(repo), fontWeight = FontWeight.Medium)
    Text(status, fontSize = 13.sp)
    Button(onClick = {
        store()
        run("Публикую…") {
            val r = withContext(Dispatchers.IO) { Publisher.publish(ctx.applicationContext) }
            status = Publisher.status(ctx)
            r
        }
    }, enabled = enabledButtons && token.isNotBlank()) { Text("Опубликовать сейчас") }
}

/** Chest heart-rate strap and air temperature. */
@Composable
private fun SensorSection() {
    val ctx = LocalContext.current
    var saved by remember { mutableStateOf(HeartRate.savedName(ctx)) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) HeartRate.scan(ctx) else HeartRate.status = "нет разрешения Bluetooth"
    }

    Text("Датчики", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    Text(
        "Нагрудный датчик пульса по Bluetooth: подходят почти все, включая китайские (Coospo, Magene, iGPSport и т. п.), " +
            "если они умеют Bluetooth, а не только ANT+. Надень датчик и смочи контакты, иначе он не включится. " +
            "Пульс пишется на графики, пока идёт запись трека.",
        fontSize = 13.sp,
    )
    Text(
        "❤️ " + (saved ?: "датчик не выбран") + " — " + HeartRate.status +
            (HeartRate.bpm?.let { " · $it уд/мин" } ?: ""),
        fontWeight = FontWeight.Medium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = {
            if (HeartRate.hasPermission(ctx)) HeartRate.scan(ctx) else perm.launch(HeartRate.permissions())
        }, enabled = !HeartRate.scanning) { Text(if (HeartRate.scanning) "Ищу…" else "Найти датчик") }
        if (saved != null) {
            OutlinedButton(onClick = { HeartRate.connect(ctx) }) { Text("Проверить") }
            TextButton(onClick = { HeartRate.forget(ctx); saved = null }) { Text("Забыть") }
        }
    }
    HeartRate.found.forEach { f ->
        TextButton(onClick = { HeartRate.choose(ctx, f); saved = f.name }) { Text("➕ ${f.name}  (${f.address})") }
    }
    // The limits are also reached from the pulse row on the map, but that row is there only while the strap sends beats
    var limits by remember { mutableStateOf(false) }
    if (saved != null) OutlinedButton(onClick = { limits = true }) { Text("❤️ Пороги пульса") }
    if (limits) HrLimitsDialog { limits = false }
    if (HeartRate.scanning.not() && HeartRate.found.isEmpty() && HeartRate.status == "не подключён" && saved == null) {
        Text("Если датчик не находится: он должен быть на теле и не подключён к другому телефону или часам.", fontSize = 12.sp)
    }

    Text(
        "🌡 Температура: " + if (Temperature.phoneHasSensor(ctx)) "в телефоне есть термометр, пишу с него."
        else "в этом телефоне термометра нет (как почти во всех). Во время записи раз в 30 минут беру температуру воздуха " +
            "для твоей точки из погоды Open-Meteo, если есть интернет. Без интернета точек на графике не будет.",
        fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
    )
}
