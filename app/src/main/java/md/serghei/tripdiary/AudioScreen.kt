package md.serghei.tripdiary

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 3:05, 1:02:07 */
private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** «5 ч 20 мин» for a whole book. */
private fun span(ms: Long): String {
    val m = ((ms + 30_000) / 60_000).coerceAtLeast(1)
    return if (m >= 60) "${m / 60} ч ${m % 60} мин" else "$m мин"
}

/** 1.25, 1.5, 2 */
private fun times(v: Float) = v.toString().removeSuffix(".0")

/** Names of files are shown as they are, past the dictionary. */
@Composable
private fun Name(t: String, modifier: Modifier = Modifier, weight: FontWeight? = null, size: TextUnit = 16.sp, color: Color = Color.Unspecified, lines: Int = 2) =
    androidx.compose.material3.Text(t, modifier = modifier, fontWeight = weight, fontSize = size, lineHeight = size * 1.25f, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
private fun Small(t: String, modifier: Modifier = Modifier) = Text(t, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

@Composable
private fun Block(body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), content = body)

/** Play and pause are drawn: the emoji of a pause is an orange square, whatever colour is asked for. */
@Composable
private fun PlaySign(on: Boolean, size: Dp, color: Color, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) {
    val w = this.size.width; val h = this.size.height
    if (on) for (x in listOf(0.18f, 0.60f)) drawRoundRect(color, Offset(w * x, h * 0.1f), Size(w * 0.22f, h * 0.8f), CornerRadius(w * 0.05f))
    else drawPath(Path().apply { moveTo(w * 0.22f, h * 0.08f); lineTo(w * 0.92f, h * 0.5f); lineTo(w * 0.22f, h * 0.92f); close() }, color)
}

/** The big round key; [on]: playing now. */
@Composable
private fun PlayKey(on: Boolean, size: Dp, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val said = Lang.tr(if (on) "Пауза" else "Слушать")
    Box(Modifier.size(size).clip(CircleShape).background(scheme.primary).clickable { onClick() }.semantics { contentDescription = said }, contentAlignment = Alignment.Center) {
        PlaySign(on, size * 0.42f, scheme.onPrimary)
    }
}

@Composable
private fun Key(sign: String, says: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val said = Lang.tr(says)
    Box(Modifier.size(48.dp).clip(CircleShape).background(scheme.secondaryContainer).clickable { onClick() }.semantics { contentDescription = said },
        contentAlignment = Alignment.Center) {
        androidx.compose.material3.Text(sign, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = scheme.onSecondaryContainer, maxLines = 1)
    }
}

/** «Музыка и аудиокниги»: folders, files of a folder, and what plays now at the bottom. */
@Composable
fun AudioScreen(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) scope.launch { Audio.link(ctx, u) } }
    fun choose() { scope.launch { withContext(Dispatchers.IO) { Folder.make(ctx, Audio.DIR) }; picker.launch(Folder.start) } }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l -> Audio.add(ctx.applicationContext, open ?: "", l) }
    // Each time the page comes in sight: files may have been put there meanwhile
    LifecycleResumeEffect(Folder.linked) { scope.launch { Audio.scan(ctx) }; onPauseOrDispose { } }

    val shelves = Audio.shelves
    val shelf = open?.let { id -> shelves?.firstOrNull { it.id == id } }
    BackHandler { if (open != null) open = null else onClose() }
    Surface(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }, color = scheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(scheme.surfaceContainer).statusBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text("←", fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable { if (open != null) open = null else onClose() }.padding(horizontal = 14.dp, vertical = 8.dp))
                if (shelf != null) Name(shelf.name, weight = FontWeight.Bold, size = 18.sp, lines = 1) else Text("Музыка и аудиокниги", fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !Folder.linked || Audio.lost -> Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (Audio.lost) Block { Text("⚠️ Папка больше не открывается. Выбери её снова.", fontWeight = FontWeight.Bold) }
                        Block {
                            Text("🎧 Слушай в дороге свои файлы", fontWeight = FontWeight.Bold)
                            Text("Клади mp3 в папку «Документы / Rucksaga / Music». Книгу или альбом клади отдельной папкой внутри: приложение запомнит, где ты остановился.", fontSize = 15.sp)
                            Small("Играет без интернета, с выключенным экраном и во время записи трека.")
                        }
                        Block {
                            Text("📁 Папка", fontWeight = FontWeight.Bold)
                            Small("Сейчас Android откроет «Документы / Rucksaga». Нажми внизу «Использовать эту папку», потом «Разрешить». Остальные файлы телефона приложению не видны.")
                        }
                        Button(onClick = { choose() }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Выбрать папку", fontSize = 16.sp) }
                    }
                    shelves == null -> Text("Читаю папку…", modifier = Modifier.padding(20.dp))
                    shelf != null -> Tunes(shelf) { AddRow(onFiles = { files.launch(kinds) }) }
                    else -> Shelves(shelves, onOpen = { open = it }) { AddRow(onFiles = { files.launch(kinds) }, onFolder = { naming = true }) }
                }
            }
            if (Audio.nowId != null) Now()
        }
    }
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Новая папка") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Название книги или альбома") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { naming = false; Audio.newFolder(ctx.applicationContext, name) { open = it } }, enabled = name.isNotBlank()) { Text("Создать") } },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Отмена") } },
        )
    }
}

// Some file managers do not know that .m4b or .opus is sound
private val kinds = arrayOf("audio/*", "application/ogg", "application/octet-stream")

@Composable
private fun AddRow(onFiles: () -> Unit, onFolder: (() -> Unit)? = null) {
    val busy = Audio.copying
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (busy != null) Text("⏳ Копирую файлы: $busy", fontWeight = FontWeight.Bold)
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onFiles, modifier = Modifier.weight(1f)) { Text("＋ Файлы", maxLines = 1) }
            if (onFolder != null) OutlinedButton(onClick = onFolder, modifier = Modifier.weight(1f)) { Text("＋ Папка", maxLines = 1) }
        }
    }
}

@Composable
private fun Shelves(all: List<Shelf>, onOpen: (String) -> Unit, foot: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val dirs = all.filter { it.id.isNotEmpty() }
    val loose = all.first { it.id.isEmpty() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item { Box(Modifier.height(10.dp)) }
        if (dirs.isEmpty() && loose.tunes.isEmpty()) item {
            Block {
                Text("Здесь пока пусто", fontWeight = FontWeight.Bold)
                Text("Добавь файлы с телефона кнопкой ниже или скопируй по кабелю с компьютера.", fontSize = 15.sp)
                Small("Книгу или альбом удобнее держать в своей папке: приложение запомнит, где ты остановился.")
            }
        }
        items(dirs, key = { it.id }) { s ->
            val left = remember(s, Audio.version) { Audio.leftAt(ctx, s.id) }
            val i = s.tunes.indexOfFirst { it.id == left?.first }
            val sum = s.tunes.mapNotNull { Audio.lengthOf(it) }.takeIf { it.size == s.tunes.size }?.sum()
            val here = Audio.nowId != null && Audio.shelfId == s.id
            Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (here) scheme.primaryContainer else scheme.surfaceContainer)
                .clickable { onOpen(s.id) }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text("📁", fontSize = 24.sp, modifier = Modifier.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    Name(s.name, weight = FontWeight.Bold)
                    Small(if (s.tunes.isEmpty()) "пусто" else "Файлов: ${s.tunes.size}" + (sum?.takeIf { it > 0 }?.let { " · " + span(it) } ?: ""))
                    if (i >= 0 && !(here && Audio.playing)) Small("Остановился: файл ${i + 1}, ${clock(left!!.second)}")
                }
                if (s.tunes.isNotEmpty()) {
                    PlayKey(here && Audio.playing, 48.dp) { if (here) Audio.toggle(ctx) else Audio.play(ctx, s) }
                }
            }
        }
        if (loose.tunes.isNotEmpty() && dirs.isNotEmpty()) item { Text("Без папки", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = scheme.primary, modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp)) }
        items(loose.tunes, key = { it.id }) { TuneRow(loose, it) }
        item { foot() }
        item { Small(Folder.place + if (Folder.place.endsWith(Audio.DIR)) "" else " / " + Audio.DIR, Modifier.padding(top = 4.dp, bottom = 16.dp)) }
    }
}

@Composable
private fun Tunes(s: Shelf, foot: @Composable () -> Unit) {
    val list = rememberLazyListState()
    val ctx = LocalContext.current
    // A long book opens where it was left, not at its first chapter
    LaunchedEffect(s.id) {
        val at = if (Audio.shelfId == s.id && Audio.nowId != null) Audio.nowId else Audio.leftAt(ctx, s.id)?.first
        val i = s.tunes.indexOfFirst { it.id == at }
        if (i > 3) list.scrollToItem(i - 2)
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), state = list) {
        if (s.tunes.isEmpty()) item { Text("В этой папке пока нет файлов.", modifier = Modifier.padding(vertical = 14.dp)) }
        items(s.tunes.size, key = { s.tunes[it].id }) { i ->
            val t = s.tunes[i]
            Column {
                if (t.sub.isNotEmpty() && t.sub != s.tunes.getOrNull(i - 1)?.sub) Name("📁 " + t.sub, Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp), FontWeight.Bold, 13.sp, MaterialTheme.colorScheme.primary)
                TuneRow(s, t)
            }
        }
        item { foot(); Box(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TuneRow(s: Shelf, t: Tune) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val here = Audio.nowId == t.id
    val place = remember(t.id, Audio.version) { Audio.placeOf(ctx, t.id) }
    Column {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (here) scheme.primaryContainer else Color.Transparent)
            .clickable { if (here) Audio.toggle(ctx) else Audio.play(ctx, s, t.id) }.heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            PlaySign(here && Audio.playing, 16.dp, if (here) scheme.primary else scheme.outline)
            Box(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Name(t.name, weight = if (here) FontWeight.Bold else null)
                if (!here && place > 0) Small("продолжить с ${clock(place)}")
            }
            Audio.lengthOf(t)?.let { androidx.compose.material3.Text(clock(it), fontSize = 13.sp, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp)) }
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))
    }
}

/** What plays now: big keys that can be hit on the move. */
@Composable
private fun Now() {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var drag by remember(Audio.nowId) { mutableStateOf<Float?>(null) }
    val len = Audio.length
    HorizontalDivider(color = scheme.outlineVariant)
    Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Name(Audio.nowName, weight = FontWeight.Bold)
                if (Audio.shelfName.isNotEmpty()) Name(Audio.shelfName, size = 13.sp, color = scheme.onSurfaceVariant, lines = 1)
            }
            val said = Lang.tr("Закрыть плеер")
            androidx.compose.material3.Text("✕", fontSize = 18.sp, modifier = Modifier.clip(CircleShape).clickable { Audio.close(ctx) }.semantics { contentDescription = said }.padding(10.dp))
        }
        Slider(value = drag ?: if (len > 0) (Audio.pos.toFloat() / len).coerceIn(0f, 1f) else 0f, onValueChange = { drag = it },
            onValueChangeFinished = { drag?.let { Audio.seek(ctx, (it * len).toLong()) }; drag = null }, enabled = len > 0, modifier = Modifier.height(32.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            androidx.compose.material3.Text(clock(drag?.let { (it * len).toLong() } ?: Audio.pos), fontSize = 13.sp)
            androidx.compose.material3.Text(if (len > 0) clock(len) else "", fontSize = 13.sp)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Key("⏮", "Предыдущий файл") { Audio.previous(ctx) }
            Key("−15", "Назад на 15 секунд") { Audio.back(ctx) }
            PlayKey(Audio.playing, 64.dp) { Audio.toggle(ctx) }
            Key("+30", "Вперёд на 30 секунд") { Audio.forward(ctx) }
            Key("⏭", "Следующий файл") { Audio.next(ctx) }
        }
        val id = Audio.shelfId
        val (speed, mix, again) = remember(id, Audio.version) { Triple(Audio.speed(ctx, id), Audio.shuffle(ctx, id), Audio.repeat(ctx, id)) }
        var menu by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                FilterChip(selected = speed != 1f, onClick = { menu = true }, label = { Text("Скорость ${times(speed)}×", maxLines = 1) })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Audio.speeds.forEach { v ->
                        DropdownMenuItem(text = { androidx.compose.material3.Text("${times(v)}×", fontWeight = if (v == speed) FontWeight.Bold else null) }, onClick = { menu = false; Audio.setSpeed(ctx, v) })
                    }
                }
            }
            FilterChip(selected = mix, onClick = { Audio.setShuffle(ctx, !mix) }, label = { Text("Вперемешку", maxLines = 1) })
            FilterChip(selected = again, onClick = { Audio.setRepeat(ctx, !again) }, label = { Text("По кругу", maxLines = 1) })
        }
    }
}

/** A thin line above the tabs while something is on: pause without leaving the map. A touch opens the player. */
@Composable
fun PlayerStrip() {
    if (Audio.nowId == null) return
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(48.dp).background(scheme.primaryContainer).clickable { Audio.page = true }, verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun Tap(sign: String?, says: String, act: () -> Unit) {
            val said = Lang.tr(says)
            Box(Modifier.size(52.dp, 48.dp).clickable { act() }.semantics { contentDescription = said }, contentAlignment = Alignment.Center) {
                if (sign == null) PlaySign(Audio.playing, 20.dp, scheme.onPrimaryContainer)
                else androidx.compose.material3.Text(sign, fontSize = 18.sp, color = scheme.onPrimaryContainer)
            }
        }
        Tap(null, if (Audio.playing) "Пауза" else "Слушать") { Audio.toggle(ctx) }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Name(Audio.nowName, weight = FontWeight.Medium, size = 14.sp, color = scheme.onPrimaryContainer, lines = 1)
            androidx.compose.material3.Text(clock(Audio.pos) + (if (Audio.length > 0) " / " + clock(Audio.length) else ""), fontSize = 12.sp, lineHeight = 15.sp, color = scheme.onPrimaryContainer)
        }
        Tap("✕", "Закрыть плеер") { Audio.close(ctx) }
    }
}
