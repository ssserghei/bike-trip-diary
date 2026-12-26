package md.serghei.tripdiary

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@Composable
fun EntryEditor(state: AppState, initial: Entry) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isNew = initial.id == 0L

    var type by remember { mutableStateOf(initial.type) }
    var sub by remember { mutableStateOf(initial.sub) }
    var title by remember { mutableStateOf(initial.title) }
    var kcal by remember { mutableStateOf(initial.kcal?.toString() ?: "") }
    var water by remember { mutableStateOf(initial.waterMl?.toString() ?: "") }
    var place by remember { mutableStateOf(initial.place) }
    var note by remember { mutableStateOf(initial.note) }
    var time by remember { mutableStateOf(initial.time) }
    var lat by remember { mutableStateOf(initial.lat) }
    var lon by remember { mutableStateOf(initial.lon) }
    var qty by remember { mutableStateOf(initial.qty?.let { Money.fmt(it) } ?: if (initial.type == EntryType.SUPPLY && initial.id == 0L) "1" else "") }
    var price by remember { mutableStateOf(initial.price?.let { Money.fmt(it) } ?: "") }
    var currency by remember { mutableStateOf(if (initial.id == 0L) state.lastCurrency else initial.currency) }
    val photos = remember { mutableStateListOf<String>().apply { addAll(initial.photos) } }
    var locating by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun locate() {
        locating = true
        scope.launch {
            val loc = Locator.current(ctx)
            locating = false
            if (loc != null) { lat = loc.latitude; lon = loc.longitude }
            else state.message = "Не удалось определить место. Проверь GPS и разрешение."
        }
    }
    // New entries get the current position unless one was given (long tap on the map)
    LaunchedEffect(Unit) { if (isNew && lat == null) locate() }

    var pendingCamera by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCamera ?: return@rememberLauncherForActivityResult
        pendingCamera = null
        if (!ok) { Photos.deleteGalleryUri(ctx, uri); return@rememberLauncherForActivityResult }
        scope.launch { Photos.import(ctx, uri)?.let { photos += it.path } }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        scope.launch {
            for (u in uris) Photos.import(ctx, u)?.let { photos += it.path }
        }
    }

    fun build() = initial.copy(
        type = type, sub = sub, title = title.trim(),
        kcal = if (type == EntryType.FOOD) kcal.trim().toIntOrNull() else null,
        // A guess stays a guess only while nobody touched the number
        kcalEst = type == EntryType.FOOD && initial.kcalEst && kcal.trim().toIntOrNull() == initial.kcal,
        waterMl = if (type == EntryType.WATER || type == EntryType.FOOD) water.trim().toIntOrNull() else null,
        place = place.trim(), note = note.trim(), time = time,
        lat = lat, lon = lon, photos = photos.toList(),
        qty = if (type == EntryType.SUPPLY) qty.replace(',', '.').trim().toDoubleOrNull() else null,
        price = if (type in Money.priced) price.replace(',', '.').trim().toDoubleOrNull() else null,
        currency = currency,
    ).also { if (it.price != null) state.lastCurrency = currency }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "Новая запись" else "Запись") },
                navigationIcon = { TextButton(onClick = { state.editing = null }) { Text("Отмена") } },
                actions = {
                    TextButton(onClick = {
                        scope.launch { state.save(build()); state.editing = null }
                    }) { Text("Сохранить", fontWeight = FontWeight.Bold) }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EntryType.entries.forEach { t ->
                    FilterChip(
                        selected = type == t,
                        onClick = { type = t; if (sub !in t.subtypes) sub = "" },
                        label = { Text("${t.emoji} ${t.label}") },
                    )
                }
            }
            if (type.subtypes.isNotEmpty()) {
                Text("Вид", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    type.subtypes.forEach { s ->
                        FilterChip(selected = sub == s, onClick = { sub = if (sub == s) "" else s }, label = { Text(s) })
                    }
                }
            }

            if (type == EntryType.FOOD && isNew) {
                val recent = remember { state.recentFoods() }
                if (recent.isNotEmpty()) {
                    Text("Недавнее (тап заполнит форму)", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        recent.forEach { f ->
                            AssistChip(onClick = {
                                title = f.title
                                // A number the app guessed is not copied as if it were given: it is guessed again
                                kcal = f.kcal?.takeIf { !f.kcalEst }?.toString() ?: ""
                                if (place.isBlank()) place = f.place
                            }, label = { Text(f.title + (f.kcalText()?.let { " · $it" } ?: "")) })
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title, onValueChange = { title = it },
                label = {
                    Text(
                        when (type) {
                            EntryType.FOOD -> "Что съел"
                            EntryType.WATER -> "Что пил (вода, чай, кефир…)"
                            EntryType.STAGE -> "Название этапа"
                            EntryType.EXPENSE -> "На что потратил"
                            EntryType.BEAST -> "Имя зверя"
                            EntryType.SUPPLY -> "Что именно (название лекарства, геля…)"
                            else -> "Название / описание"
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )

            if (type == EntryType.FOOD) {
                OutlinedTextField(
                    value = kcal, onValueChange = { kcal = it.filter(Char::isDigit) },
                    label = { Text("Калории, ккал") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                // Food never stays without calories: the satiety bar would not notice it
                val hint = when {
                    kcal.isBlank() -> Kcal.helping(title).takeIf { it > 0 }?.let { "Пусто: посчитаю примерно $it ккал" }
                    initial.kcalEst && kcal.trim().toIntOrNull() == initial.kcal -> "Это примерная оценка. Знаешь точнее: поправь"
                    else -> null
                }
                if (hint != null) Text(hint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (type == EntryType.WATER || type == EntryType.FOOD) {
                OutlinedTextField(
                    value = water, onValueChange = { water = it.filter(Char::isDigit) },
                    label = { Text(if (type == EntryType.WATER) "Выпито, мл" else "Жидкость в этой еде, мл (если есть)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (type == EntryType.WATER) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(250, 500, 1000, 1500).forEach { ml ->
                            AssistChip(onClick = {
                                water = ((water.toIntOrNull() ?: 0) + ml).toString()
                            }, label = { Text("+$ml") })
                        }
                    }
                }
            }
            if (type in setOf(EntryType.FOOD, EntryType.WATER, EntryType.SHOP, EntryType.CAMP, EntryType.EXPENSE)) {
                OutlinedTextField(
                    value = place, onValueChange = { place = it },
                    label = {
                        Text(
                            when (type) {
                                EntryType.FOOD -> "Где купил"
                                EntryType.WATER -> "Откуда вода (родник, магазин…)"
                                EntryType.EXPENSE -> "Где / кому"
                                else -> "Адрес / контакт / цена"
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (type == EntryType.SUPPLY) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = qty, onValueChange = { v -> qty = v.filter { it.isDigit() || it == '.' || it == ',' } },
                        label = { Text("Сколько, шт") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    listOf(1, 2, 3).forEach { n -> AssistChip(onClick = { qty = n.toString() }, label = { Text("$n") }) }
                }
            }
            if (type in Money.priced) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = price, onValueChange = { v -> price = v.filter { it.isDigit() || it == '.' || it == ',' } },
                        label = { Text(if (type == EntryType.CAMP) "Цена ночлега" else "Потратил") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    Money.currencies.forEach { c ->
                        FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c) })
                    }
                }
            }
            OutlinedTextField(
                value = note, onValueChange = { note = it },
                label = { Text("Заметка") }, minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            // Time
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🕒 " + Fmt.dateTime(time), Modifier.weight(1f))
                TextButton(onClick = {
                    val z = ZoneId.systemDefault()
                    val dt = Instant.ofEpochMilli(time).atZone(z).toLocalDateTime()
                    DatePickerDialog(ctx, { _, y, m, d ->
                        TimePickerDialog(ctx, { _, h, min ->
                            time = LocalDateTime.of(y, m + 1, d, h, min).atZone(z).toInstant().toEpochMilli()
                        }, dt.hour, dt.minute, true).show()
                    }, dt.year, dt.monthValue - 1, dt.dayOfMonth).show()
                }) { Text("Изменить") }
            }

            // Location
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        locating -> "📡 Определяю место…"
                        lat != null && lon != null -> "📍 %.5f, %.5f".format(lat, lon)
                        else -> "📍 без места"
                    },
                    Modifier.weight(1f),
                )
                TextButton(onClick = { locate() }, enabled = !locating) { Text("GPS") }
                if (lat != null) TextButton(onClick = { lat = null; lon = null }) { Text("Убрать") }
            }

            // Photos
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val uri = Photos.newGalleryUri(ctx)
                    if (uri == null) state.message = "Не удалось создать файл для фото"
                    else { pendingCamera = uri; camera.launch(uri) }
                }) { Text("📷 Камера") }
                OutlinedButton(onClick = { gallery.launch("image/*") }) { Text("🖼 Из галереи") }
            }
            // A photo of an animal taken long ago goes into the bestiary from here
            if (!isNew && type == EntryType.NOTE && photos.isNotEmpty()) {
                OutlinedButton(onClick = { val e = build(); state.editing = null; Beasts.ask(e) }) { Text("🐾 Это зверь: в бестиарий") }
            }
            if (photos.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    photos.toList().forEach { p ->
                        Box {
                            Thumb(p, 96)
                            Text(
                                "✕",
                                Modifier.align(Alignment.TopEnd).clickable { photos.remove(p) }.padding(4.dp),
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Button(onClick = { scope.launch { state.save(build()); state.editing = null } }, Modifier.fillMaxWidth()) {
                Text("Сохранить")
            }
            if (!isNew) {
                OutlinedButton(onClick = { confirmDelete = true }, Modifier.fillMaxWidth()) { Text("Удалить запись") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить запись?") },
            text = { Text("Фото этой записи внутри приложения тоже удалятся (в галерее телефона останутся).") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { state.delete(initial); state.editing = null }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }
}

/** A square photo thumbnail loaded off the main thread. */
@Composable
fun Thumb(path: String, sizeDp: Int, onClick: (() -> Unit)? = null) {
    var bmp by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) {
        bmp = withContext(Dispatchers.IO) { Photos.loadScaled(path, sizeDp * 3)?.asImageBitmap() }
    }
    val m = Modifier.size(sizeDp.dp).let { if (onClick != null) it.clickable { onClick() } else it }
    val b = bmp
    if (b != null) Image(b, null, m, contentScale = ContentScale.Crop)
    else Box(m) { Text("…", Modifier.align(Alignment.Center)) }
}

@Composable
fun PhotoViewer(path: String, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        var bmp by remember(path) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(path) {
            bmp = withContext(Dispatchers.IO) { Photos.loadScaled(path, 1600)?.asImageBitmap() }
        }
        Box(Modifier.fillMaxSize().clickable { onClose() }) {
            bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
    }
}
