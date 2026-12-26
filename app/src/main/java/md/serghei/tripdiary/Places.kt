package md.serghei.tripdiary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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

/** What to look for along a route, how far from it, and what of the found to take away. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AlongSheet(state: AppState, start: Long, onFound: (Int) -> Unit = {}, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var trackId by remember { mutableStateOf(start) }
    var kinds by remember { mutableStateOf(state.alongKinds) }
    var radius by remember { mutableStateOf(state.alongRadius) }
    var bikes by remember { mutableStateOf(state.alongBikes) }
    val busy = state.seeking
    var open by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { open = false } }
    // The sheet covers the strip of messages, so it tells and takes back by itself
    var told by remember { mutableStateOf("") }
    var undo by remember { mutableStateOf<Undo?>(null) }
    val have = remember(state.version, trackId) {
        state.entries.filter { it.fromOsm && it.trackId == trackId }.groupBy { PlaceKind.of(it) }
    }

    fun remove(name: String, list: List<Entry>) {
        state.background { undo = state.removePlaces(list); told = "🗑 ${Lang.tr(name)}: ${Lang.tr("убрал")} ${list.size}" }
    }
    fun find() {
        if (state.seeking) return
        state.seeking = true; told = ""; undo = null
        state.pickAlong(kinds, radius, bikes)
        state.background {
            runCatching { state.findPlaces(trackId, kinds, radius.toDouble(), bikes.toDouble()) }
                .onSuccess { (new, r) ->
                    val found = r.list.groupingBy { PlaceKind.ofSub(it.sub) }.eachCount()
                    val none = kinds.filter { it !in found }
                    val text = when {
                        r.list.isEmpty() -> "Ничего такого рядом с маршрутом нет (источник: ${r.source})"
                        else -> "Новых меток: ${new.values.sum()}" + new.entries.sortedBy { it.key }.joinToString("") { " · ${it.key.emoji} ${it.value}" } +
                            (if (none.isNotEmpty()) ". Нет рядом: " + none.joinToString(" ") { it.emoji } else "")
                    }
                    val whole = Lang.tr(text) + if (r.part) ". " + Lang.tr("Нашёл не всё: сервер карт не ответил") else ""
                    onFound(radius)
                    if (r.list.isNotEmpty() || !open) { state.say(whole); if (open) onClose() } else told = whole
                }
                .onFailure {
                    val why = Pois.why(it)
                    if (open) told = Lang.tr(why) else state.say(why)
                }
            state.seeking = false
        }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 16.dp)) {
            Text("Места вдоль маршрута", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (state.tracks.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    state.tracks.sortedBy { if (it.kind == TrackKind.PLAN) 0 else 1 }.forEach { t ->
                        FilterChip(selected = t.id == trackId, enabled = !busy, onClick = { trackId = t.id },
                            label = { androidx.compose.material3.Text(t.name, maxLines = 1) })
                    }
                }
                Text("Не дальше от маршрута", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(300, 1000, 2000, 5000).forEach { r ->
                        FilterChip(selected = radius == r, enabled = !busy, onClick = { radius = r }, label = { Text(Fmt.km(r.toDouble())) })
                    }
                }
                if (PlaceKind.BIKE in kinds) {
                    Text("🔧 Веломагазины редкие, для них отдельно", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5000, 15_000, 30_000, 50_000).forEach { r ->
                            FilterChip(selected = bikes == r, enabled = !busy, onClick = { bikes = r }, label = { Text(Fmt.km(r.toDouble())) })
                        }
                    }
                }
                Text("Что искать", fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                PlaceKind.entries.forEach { k ->
                    val on = k in kinds
                    val list = have[k].orEmpty()
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !busy) { kinds = if (on) kinds - k else kinds + k },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, enabled = !busy, onCheckedChange = { kinds = if (it) kinds + k else kinds - k })
                        androidx.compose.material3.Text(k.emoji, fontSize = 20.sp)
                        Text(k.title, fontSize = 16.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        if (list.isNotEmpty()) TextButton(enabled = !busy, onClick = { remove(k.title, list) }) { Text("Убрать ${list.size}") }
                    }
                }
                val all = have.values.flatten()
                if (all.isNotEmpty()) TextButton(enabled = !busy, onClick = { remove("Все найденные места", all) }) { Text("🗑 Убрать все найденные: ${all.size}") }
                if (state.gonePlaces.isNotEmpty()) TextButton(enabled = !busy, onClick = { state.forgive() }) { Text("↩️ Снова искать убранные по одной: ${state.gonePlaces.size}") }
                Text(
                    if (SearchIndex.files(ctx).isNotEmpty()) "Беру из файла поиска на телефоне. Для мест, которых в нём нет, нужен интернет."
                    else "Беру из интернета (OpenStreetMap). Чтобы работало без связи, скачай поиск: «Ещё» → «Карты без интернета».",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            if (told.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text(told, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                undo?.let { u -> TextButton(onClick = { undo = null; told = ""; state.background { state.undo(u) } }) { Text("Отменить") } }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
            Button(enabled = !busy && kinds.isNotEmpty(), onClick = { find() }, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Ищу…" else "🔎 Найти и поставить на карту")
            }
        }
    }
}

/** For the card of a place: pin it to the map or take it away. */
@Composable
fun PlaceActions(state: AppState, e: Entry, onDone: () -> Unit) {
    if (e.imported || e.placeKind() != null || e.pinned)
        TextButton(onClick = { onDone(); state.pin(listOf(e), !e.pinned) }) { Text(if (e.pinned) "📌 Открепить" else "📌 Закрепить") }
    if (e.imported) TextButton(onClick = { onDone(); state.erase(listOf(e), one = true) }) { Text("🗑 Убрать") }
}

/** Which of the diary's own entries are seen on the map. Only kinds that there are; hidden ones are kept, not removed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarksChooser(state: AppState) {
    class Group(val key: String, val label: String, val count: Int)
    val list = remember(state.version) {
        val routes = state.tracks.filter { it.visible }.map { it.id }.toSet()
        val (imported, mine) = state.entries.filter { it.hasLocation && it.onMap(routes) }.partition { it.imported }
        val m = mine.groupingBy { it.type }.eachCount()
        val points = imported.count { it.showKey() == GPX_KEY }
        EntryType.entries.mapNotNull { t -> m[t]?.let { Group("own:${t.name}", "${t.emoji} ${Lang.tr(t.label)}", it) } } +
            listOfNotNull(if (points > 0) Group(GPX_KEY, "📍 ${Lang.tr("Точки из файла маршрута")}", points) else null)
    }
    if (list.isEmpty()) return
    val keys = list.map { it.key }
    val all = keys.none { it in state.hidden }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Мои записи", fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (list.size > 1) TextButton(onClick = { state.hide(keys, all) }) { Text(if (all) "Скрыть все" else "Показать все") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach { g ->
            val on = g.key !in state.hidden
            FilterChip(selected = on, onClick = { state.hide(listOf(g.key), on) },
                label = { androidx.compose.material3.Text((if (on) "✓ " else "") + "${g.label} · ${g.count}") })
        }
    }
}
