package md.serghei.tripdiary

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Page(title: String, onBack: () -> Unit, bottom: (@Composable ColumnScope.() -> Unit)? = null, body: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    BackHandler { onBack() }
    Surface(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }, color = scheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(scheme.surfaceContainer).statusBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text("←", fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable { onBack() }.padding(horizontal = 14.dp, vertical = 8.dp))
                Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp).then(if (bottom == null) Modifier.navigationBarsPadding() else Modifier),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = body)
            if (bottom != null) {
                HorizontalDivider(color = scheme.outlineVariant)
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = bottom)
            }
        }
    }
}

@Composable
private fun Block(color: Color = MaterialTheme.colorScheme.surfaceContainer, body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(color).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = body)

@Composable
private fun Small(t: String, modifier: Modifier = Modifier) = Text(t, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

/** «Таблица Excel»: the folder, both ways by hand, and the switch that does it by itself. */
@Composable
fun ExcelScreen(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var busy by remember { mutableStateOf(false) }
    fun run(block: suspend () -> Unit) { if (!busy) { busy = true; scope.launch { try { block() } finally { busy = false } } } }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) run {
            if (runCatching { Folder.link(ctx, u) }.isFailure) state.message = "Папка с файлом недоступна. Выбери её снова."
            else { ExcelSync.turnOn(ctx); ExcelSync.byHand(ctx.applicationContext, state, import = false) }
        }
    }
    val other = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) run { ExcelSync.fromOther(ctx.applicationContext, state, u) } }
    fun choose() = run { withContext(Dispatchers.IO) { Folder.make(ctx, "") }; folder.launch(Folder.start) }

    Page("Таблица Excel", onClose) {
        if (!ExcelSync.on) {
            Block {
                Text("Рюкзак и файл Excel будут одинаковыми", fontWeight = FontWeight.Bold)
                Text("Поменял в приложении: файл обновится сам. Поменял в Excel: при открытии приложение спросит, импортировать или нет.", fontSize = 15.sp)
                Small("В файле все раскладки сразу: вещь это строка, раскладка это колонка. Вес и калории считаются сами.")
            }
            if (Folder.linked) {
                // Already picked for the player: no window of the system is needed
                Block {
                    Text("📁 Папка", fontWeight = FontWeight.Bold)
                    Small(Folder.place)
                }
                Button(onClick = { run { ExcelSync.turnOn(ctx); ExcelSync.byHand(ctx.applicationContext, state, import = false) } }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Включить", fontSize = 16.sp) }
            } else {
                Block {
                    Text("📁 Папка", fontWeight = FontWeight.Bold)
                    Small("Сейчас Android откроет «Документы / Rucksaga». Нажми внизу «Использовать эту папку», потом «Разрешить». Можно выбрать и другую. Остальные файлы телефона приложению не видны.")
                }
                Button(onClick = { choose() }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Выбрать папку и включить", fontSize = 16.sp) }
            }
        } else {
            val wait = ExcelSync.waiting
            val bad = ExcelSync.trouble
            Block(if (bad != null) scheme.errorContainer else if (wait != null || !ExcelSync.auto) scheme.secondaryContainer else scheme.primaryContainer) {
                when {
                    bad != null -> { Text("⚠️ $bad", fontWeight = FontWeight.Bold); OutlinedButton(onClick = { choose() }, enabled = !busy) { Text("Выбрать папку") } }
                    wait != null -> {
                        Text("📊 В файле есть правки, которых нет в рюкзаке", fontWeight = FontWeight.Bold)
                        Small("Пока ты не решишь, что с ними делать, приложение в файл ничего не пишет.")
                        Button(onClick = { ExcelSync.ask = wait }) { Text("Посмотреть правки") }
                    }
                    // Nobody looks at the file by itself: whether it still matches is not known
                    !ExcelSync.auto -> { Text("Синхронизация выключена", fontWeight = FontWeight.Bold); if (ExcelSync.lastOk > 0) Small("Проверено: ${Fmt.dateTime(ExcelSync.lastOk)}") }
                    else -> { Text("✓ Рюкзак и файл совпадают", fontWeight = FontWeight.Bold); if (ExcelSync.lastOk > 0) Small("Проверено: ${Fmt.dateTime(ExcelSync.lastOk)}") }
                }
            }
            Block {
                androidx.compose.material3.Text("📊 " + ExcelSync.NAME, fontWeight = FontWeight.Bold)
                Small(Folder.place)
                Button(onClick = { run { open(ctx, state) } }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Открыть в Excel") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { run { ExcelSync.byHand(ctx.applicationContext, state, import = true) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("⬇️ Импорт", maxLines = 1) }
                    OutlinedButton(onClick = { run { ExcelSync.byHand(ctx.applicationContext, state, import = false) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("⬆️ Экспорт", maxLines = 1) }
                }
                Small("Импорт: из файла в рюкзак. Экспорт: из рюкзака в файл.")
            }
            Block {
                Toggle("Двусторонняя синхронизация", "Файл обновляется сам, про правки в Excel спрошу при открытии. Выключено: только кнопками.", ExcelSync.auto) {
                    ExcelSync.setAuto(ctx, it); if (it) run { ExcelSync.follow(ctx.applicationContext, state) }
                }
                HorizontalDivider(color = scheme.outlineVariant)
                Toggle("Писать в файл раздел «Документы»", "Паспорт, карты, деньги. Файл в папке могут прочитать и другие программы.", ExcelSync.docs) {
                    ExcelSync.setDocs(ctx, it); if (ExcelSync.auto) run { ExcelSync.follow(ctx.applicationContext, state) }
                }
            }
            Block {
                Text("Файл на компьютере", fontWeight = FontWeight.Bold)
                Small("Отправь файл себе, поправь и верни кнопкой ниже. Или скопируй его по кабелю в ту же папку. Старая копия не страшна: возьму только то, что ты в ней поправил.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { run { send(ctx, state) } }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Отправить", maxLines = 1) }
                    OutlinedButton(onClick = { other.launch(arrayOf(ExcelSync.MIME, "application/octet-stream", "*/*")) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Другой файл", maxLines = 1) }
                }
            }
            Small("Музыка и аудиокниги берут файлы из этой же папки.")
            Row {
                TextButton(onClick = { choose() }, enabled = !busy) { Text("Сменить папку") }
                TextButton(onClick = { ExcelSync.turnOff(ctx) }, enabled = !busy) { Text("Отключить", color = scheme.error) }
            }
        }
    }
}

@Composable
private fun Toggle(title: String, hint: String, on: Boolean, set: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().clickable { set(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) { Text(title, fontWeight = FontWeight.Medium); Small(hint) }
        Switch(checked = on, onCheckedChange = set)
    }

private suspend fun open(ctx: Context, state: AppState) {
    ExcelSync.follow(ctx.applicationContext, state)
    val u = ExcelSync.fileUri(ctx) ?: run { state.message = "Файла в папке нет. Нажми «Экспорт», и он появится."; return }
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(u, ExcelSync.MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    if (runCatching { ctx.startActivity(i) }.isFailure) state.message = "На телефоне нет программы для таблиц. Подойдёт Microsoft Excel или Google Таблицы."
}

private suspend fun send(ctx: Context, state: AppState) {
    ExcelSync.follow(ctx.applicationContext, state)
    val u = ExcelSync.fileUri(ctx) ?: run { state.message = "Файла в папке нет. Нажми «Экспорт», и он появится."; return }
    runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(ExcelSync.MIME).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
}

// ---------- «Импортировать из Excel?» ----------

private fun fieldName(field: String, t: BagTable): String =
    if (field.startsWith("@")) t.layouts.firstOrNull { it.first == field.drop(1) }?.second ?: "" else TableFile.titleOf(field)

/** A value of a cell in words. */
private fun shown(field: String, v: Any?, unit: String): String = when {
    v == null -> if (field.startsWith("@")) "не беру" else "пусто"
    v is Double -> if (field == "stock" || field.startsWith("@")) qtyText(v, unit) else Money.fmt(v)
    field == "cat" -> ItemCat.of(v as String).label
    else -> v.toString()
}

/** What the owner changed in Excel, line by line, and the question whether to take it. */
@Composable
fun ExcelAsk(state: AppState, a: ExcelSync.Ask) {
    val ctx = LocalContext.current.applicationContext
    val scheme = MaterialTheme.colorScheme
    // Where both sides changed one number: the file is taken unless the owner touches the other one
    var app by remember(a) { mutableStateOf(emptySet<String>()) }
    var stay by remember(a) { mutableStateOf(emptySet<String>()) }
    val plan = a.plan
    if (plan == null) {
        Page("Файл Excel не читается", { ExcelSync.postpone() }, bottom = {
            Button(onClick = { ExcelSync.refuse(ctx, state, a) }, modifier = Modifier.fillMaxWidth()) { Text("Записать файл заново") }
            TextButton(onClick = { ExcelSync.postpone() }, modifier = Modifier.fillMaxWidth()) { Text("Потом") }
        }) {
            Block(scheme.errorContainer) {
                Text("Рюкзак не тронут.", fontWeight = FontWeight.Bold)
                Text("Файл ${ExcelSync.NAME} повреждён, или на его месте лежит другая таблица. Если записать заново, нынешний файл останется рядом под другим именем.", fontSize = 15.sp)
            }
        }
        return
    }
    val edits = plan.changes.filterIsInstance<TableChange.Edit>()
    val clash = edits.filter { it.clash }
    val news = plan.changes.filterIsInstance<TableChange.New>()
    val gone = plan.changes.filterIsInstance<TableChange.Gone>()
    Page("Импортировать из Excel?", { ExcelSync.postpone() }, bottom = {
        if (plan.changes.isNotEmpty()) Button(onClick = { ExcelSync.accept(ctx, state, a, app, stay) },
            modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Импортировать в рюкзак", fontSize = 16.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { ExcelSync.refuse(ctx, state, a) }, modifier = Modifier.weight(1f)) { Text("Не импортировать", maxLines = 1) }
            TextButton(onClick = { ExcelSync.postpone() }) { Text("Потом") }
        }
        if (a.own) Small("«Не импортировать»: в файл запишется то, что в рюкзаке, а твой вариант останется рядом копией.")
    }) {
        if (plan.tooFew) Block(scheme.errorContainer) {
            Text("⚠️ В файле пропало больше половины вещей", fontWeight = FontWeight.Bold)
            Small("Похоже на ошибку, поэтому из рюкзака ничего не уберу.")
        }
        if (clash.isNotEmpty()) Block(scheme.secondaryContainer) {
            Text("Изменилось и в рюкзаке, и в Excel", fontWeight = FontWeight.Bold)
            Small("Выбери, что оставить.")
            clash.forEach { e ->
                val l = a.app.byId.getValue(e.id); val k = "${e.id}|${e.field}"
                Text(l.name + " · " + Lang.tr(fieldName(e.field, a.app)) + (if (e.was != null) ", " + Lang.tr("было") + " " + Lang.tr(shown(e.field, e.was, l.unit)) else ""), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(true to e.app, false to e.file).forEach { (bag, v) ->
                        val on = (k in app) == bag
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) scheme.primaryContainer else scheme.surface)
                            .border(if (on) 2.dp else 1.dp, if (on) scheme.primary else scheme.outlineVariant, RoundedCornerShape(12.dp))
                            .clickable { app = if (bag) app + k else app - k }.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(shown(e.field, v, l.unit), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Small(if (bag) "📱 в рюкзаке" else "📊 в Excel")
                        }
                    }
                }
            }
        }
        if (news.isNotEmpty()) Block {
            Text("Новые вещи: ${news.size}", fontWeight = FontWeight.Bold)
            news.forEach { n ->
                val where = n.carry.entries.joinToString { (k, q) -> fieldName("@$k", a.app) + " " + Money.fmt(q) }.ifEmpty { Lang.tr("дома, ни в одной раскладке") }
                Row { androidx.compose.material3.Text("＋ ", color = scheme.primary, fontWeight = FontWeight.Bold)
                    Column { androidx.compose.material3.Text(n.name); Small(Lang.tr((n.cat?.let { ItemCat.of(it) } ?: state.draftOf(n).cat).label) + " · " + where) } }
            }
        }
        val plain = edits.filter { !it.clash }.groupBy { it.id }
        if (plain.isNotEmpty()) Block {
            Text("Изменено вещей: ${plain.size}", fontWeight = FontWeight.Bold)
            plain.forEach { (id, list) ->
                val l = a.app.byId.getValue(id)
                Column {
                    androidx.compose.material3.Text(l.name)
                    list.forEach { e -> Small(Lang.tr(fieldName(e.field, a.app)) + ": " + Lang.tr(shown(e.field, e.app, l.unit)) + " → " + Lang.tr(shown(e.field, e.file, l.unit))) }
                }
            }
        }
        if (gone.isNotEmpty()) Block {
            Text("Строк удалено: ${gone.size}", fontWeight = FontWeight.Bold)
            Small("Отмеченные вещи уйдут из всех раскладок. История в дневнике останется.")
            gone.forEach { g ->
                val l = a.app.byId.getValue(g.id)
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { stay = if (g.id in stay) stay - g.id else stay + g.id }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = g.id !in stay, onCheckedChange = null, modifier = Modifier.width(36.dp))
                    androidx.compose.material3.Text(l.name)
                }
            }
        }
        if (plan.issues.isNotEmpty()) Block(scheme.errorContainer) {
            Text("Не понял ячеек: ${plan.issues.size}", fontWeight = FontWeight.Bold)
            Small("В рюкзаке по ним ничего не поменяется. Можно нажать «Потом» и исправить в Excel.")
            plan.issues.forEach { i ->
                Text(when (i.kind) {
                    TableIssue.Kind.NUMBER -> "Строка ${i.row}, ${i.name}, ${Lang.tr(fieldName(i.field, a.app))}: нужно число, а написано «${i.text}»"
                    TableIssue.Kind.SECTION -> "Строка ${i.row}, ${i.name}: нет категории «${i.text}»"
                    TableIssue.Kind.NO_NAME -> "Строка ${i.row}: нет названия вещи"
                    TableIssue.Kind.TWIN -> "Строка ${i.row}: «${i.name}» в таблице уже есть, вторую строку не возьму"
                    TableIssue.Kind.LEFT -> "Строка ${i.row}: «${i.name}» уже убрана в приложении"
                }, fontSize = 14.sp)
            }
        }
    }
}
