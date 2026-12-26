package md.serghei.tripdiary

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What was looked for last: kept while the app is open, so that the next shop of the list is one touch away. */
object SearchMemory {
    var text by mutableStateOf("")
    /** The place the search opened over; the distances are counted from it or from me. */
    var lat by mutableStateOf(47.01)
    var lon by mutableStateOf(28.86)
    private var nextLat = 47.01
    private var nextLon = 28.86
    /** Where the map stands now. The old list keeps its order; the next question is asked about here, see [move]. */
    fun over(la: Double, lo: Double) { nextLat = la; nextLon = lo }
    fun move() { lat = nextLat; lon = nextLon }
    /** What the internet answered, and to which question. */
    var online by mutableStateOf<List<Found>?>(null)
    var asked by mutableStateOf("")
}

/** The name of a found place as the user reads it: the local one, and the Russian one beside it for a Russian reader. */
fun Found.title(): String {
    val own = name.ifBlank { ru }
    if (own.isBlank()) return Lang.tr(sub)
    return if (Lang.code == "ru" && ru.isNotBlank() && ru.length < 40 && !ru.equals(own, true)) "$own · $ru" else own
}

/**
 * Settlements and places by name, on top of the map: the field and a short list above, the found places on the map below
 * while it is typed. Answers from the files on the phone. Kinds of places are chosen in [MarksPanel].
 */
@Composable
fun SearchScreen(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val keys = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val mem = SearchMemory
    val me = remember { Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 600_000 } ?: Locator.lastKnown(ctx) }
    // The map moved away from me: the places near what is on the screen are wanted, but me stays a touch away
    val apart = me != null && SearchText.near(me.latitude, me.longitude, mem.lat, mem.lon) > 5000
    var byMap by remember { mutableStateOf(me == null || apart) }
    val lat = if (byMap || me == null) mem.lat else me.latitude
    val lon = if (byMap || me == null) mem.lon else me.longitude

    val packs = remember(OfflineMaps.version) { SearchIndex.files(ctx).isNotEmpty() }
    var list by remember { mutableStateOf<List<Found>>(emptyList()) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<Job?>(null) }
    // One kind of lodging named by hand: only it is shown
    val one = remember(mem.text) { PlaceKind.typed(mem.text) }
    val question = "${mem.text.trim()}|$lat|$lon"
    BackHandler { onClose() }
    LaunchedEffect(Unit) { if (mem.text.isEmpty()) focus.requestFocus() }

    LaunchedEffect(question, OfflineMaps.version) {
        ready = false
        val t = mem.text.trim()
        if (t.length < 2) { list = emptyList(); return@LaunchedEffect }
        delay(200)
        list = withContext(Dispatchers.IO) {
            // «веломагазин» typed by hand means the shops around, not only the ones called so
            val near = one.let { o -> (o?.find ?: SearchText.kindBy(t))?.let { k -> SearchIndex.byKind(app, k, lat, lon).filter { o == null || it.sub in o.subs }.take(12) } }.orEmpty()
            val named = SearchIndex.byName(app, t, lat, lon)
            near + named.filter { n -> near.none { it.lat == n.lat && it.lon == n.lon } }
        }
        ready = true
    }

    fun ask() {
        if (busy != null) return
        val k = SearchText.kindBy(mem.text); val t = mem.text.trim(); val q = question
        if (k == null && t.length < 2) return
        keys?.hide()
        busy = scope.launch {
            try {
                val got = withContext(Dispatchers.IO) { if (k != null) SearchOnline.byKind(k, lat, lon) else SearchOnline.byName(t, lat, lon) }
                mem.online = got; mem.asked = q
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: java.net.UnknownHostException) {
                state.say("Нет интернета")
            } catch (e: Exception) {
                state.say("Поиск в интернете не удался: ${e.message ?: e.javaClass.simpleName}")
            } finally { busy = null }
        }
    }
    fun open(f: Found) { keys?.hide(); state.show(f); onClose() }

    val online = mem.online.takeIf { mem.asked == question }
    val asking = mem.text.trim().length >= 2
    val shown = online ?: list
    LaunchedEffect(shown, asking) { state.typed = if (asking) shown.take(100) else emptyList() }
    DisposableEffect(Unit) { onDispose { state.typed = emptyList() } }
    // Above the keyboard there is room for a few lines only: the rest of it belongs to the map
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Box(Modifier.fillMaxSize().statusBarsPadding().testTag("search")) {
        Card(Modifier.fillMaxWidth().padding(8.dp), elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)) {
            Row(Modifier.fillMaxWidth().padding(end = 8.dp, top = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { keys?.hide(); onClose() }) { androidx.compose.material3.Text("←", fontSize = 22.sp) }
                OutlinedTextField(
                    value = mem.text, onValueChange = { if (it.trim() != mem.text.trim()) mem.move(); mem.text = it }, singleLine = true,
                    placeholder = { Text("Посёлок, веломагазин, вода…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = if (mem.text.isEmpty()) null else ({ TextButton(onClick = { mem.text = ""; focus.requestFocus() }) { androidx.compose.material3.Text("✕") } }),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { keys?.hide() }),
                    modifier = Modifier.weight(1f).focusRequester(focus).testTag("search-field"),
                )
            }
            if (asking) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // A kind was typed: all such places, on the map
                (one?.let { Focus.of(it) } ?: SearchText.kindBy(mem.text)?.let { k -> Focus.entries.firstOrNull { f -> f.kinds.any { it.find == k } } })?.let { f ->
                    Button(onClick = { keys?.hide(); state.pickArea(false, state.alongTrack); state.pickFocus(f)
                        if (one != null) { state.hide(f.kinds.filter { it != one }.map { it.key }, true); state.hide(listOf(one.key), false) }
                        state.marksOpen = true; state.liveWanted = true; onClose() }) {
                        androidx.compose.material3.Text("${one?.emoji ?: f.emoji} ${Lang.tr("Все на карте")}")
                    }
                }
                if (apart) {
                    FilterChip(selected = byMap, onClick = { byMap = true }, label = { Text("Где карта") })
                    FilterChip(selected = !byMap, onClick = { byMap = false }, label = { Text("Рядом со мной") })
                }
                FilterChip(selected = online != null, enabled = busy == null, label = { Text("🌐 В интернете") },
                    onClick = { if (online != null) mem.online = null else ask() })
            }
            if (busy != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = if (typing) 190.dp else 300.dp), contentPadding = PaddingValues(bottom = 6.dp)) {
                if (!packs) item { FindOffer(state) }
                items(shown) { f -> FoundRow(f, SearchText.near(lat, lon, f.lat, f.lon)) { open(f) } }
                if (asking && shown.isEmpty() && busy == null && (ready || online != null)) item {
                    Text(
                        if (online != null) "В интернете ничего не нашлось" else if (packs) "В скачанных картах ничего не нашлось" else "Без файла поиска ищу только в интернете",
                        fontSize = 15.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                if (asking && shown.isEmpty() && online == null) item {
                    OutlinedButton(onClick = { ask() }, enabled = busy == null, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(if (busy != null) "Ищу…" else "🌐 Искать в интернете")
                    }
                }
                if (shown.isNotEmpty()) item {
                    Text(
                        (if (byMap) "Расстояние по прямой от середины карты." else "Расстояние по прямой от тебя.") + " Данные © участники OpenStreetMap",
                        fontSize = 12.sp, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FoundRow(f: Found, dist: Double, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        androidx.compose.material3.Text(f.kind.emoji, fontSize = 22.sp)
        Column(Modifier.weight(1f)) {
            // Names are shown as they are, never translated
            androidx.compose.material3.Text(f.title(), fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            androidx.compose.material3.Text(f.about(), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(Fmt.km(dist), fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** «Село · Suceava»: the kind of place in the user's language, the district or town as it is written there. */
private fun Found.about(): String {
    val unnamed = name.isBlank() && ru.isBlank()
    return listOf(if (unnamed) "" else Lang.tr(sub), area).filter { it.isNotBlank() }.joinToString(" · ")
}

/** No search on the phone yet: offers it for the maps that are here, or for the first countries of the list. */
@Composable
private fun FindOffer(state: AppState) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val now = OfflineMaps.current
    val offers = remember(OfflineMaps.version) {
        val here = (MapCatalog.hiking + MapCatalog.plain).filter { o -> OfflineMaps.files(ctx, o.kind).any { it.name == o.local } }
        here.ifEmpty { MapCatalog.hiking.take(1) }
    }
    Card(Modifier.fillMaxWidth().padding(12.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Поиск без интернета", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (now != null) {
                Text(now.title + ": " + OfflineMaps.stage, fontSize = 14.sp)
                LinearProgressIndicator(progress = { OfflineMaps.progress ?: 0f }, modifier = Modifier.fillMaxWidth())
            } else {
                Text("Скачай файл с посёлками, магазинами, водой и ночлегом, и поиск будет работать без связи.", fontSize = 14.sp)
                offers.forEach { o ->
                    Button(onClick = { OfflineMaps.start(app, o, findOnly = true) { state.say(it) } }) { Text("${o.title}: ${o.findMb} МБ") }
                }
                Text("Другие страны: «Ещё» → «Карты без интернета»", fontSize = 13.sp)
            }
        }
    }
}

/** The found place at the bottom of the map: what it is, how far, and what to do with it. */
@Composable
fun FoundCard(state: AppState, f: Found, dist: Double?, onMore: () -> Unit, onList: () -> Unit, modifier: Modifier = Modifier, onClose: () -> Unit) {
    val ctx = LocalContext.current
    Card(modifier.fillMaxWidth().padding(10.dp).testTag("found")) {
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text(f.kind.emoji + " " + f.title(), fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose, modifier = Modifier.size(48.dp)) { androidx.compose.material3.Text("✕", fontSize = 18.sp) }
            }
            val about = f.about()
            if (about.isNotEmpty()) androidx.compose.material3.Text(about, fontSize = 14.sp)
            if (dist != null) Text("${Fmt.km(dist)} от тебя по прямой", fontSize = 14.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = onMore) { Text("📍 Отметить") }
                if (Party.mates.isNotEmpty()) OutlinedButton(onClick = {
                    Squad.send(ctx, "", f.title() + "\n📍 %.5f, %.5f".format(java.util.Locale.US, f.lat, f.lon)); Near.flush()
                    state.say("Место отправлено в чат отряда")
                }) { Text("💬 В чат") }
                OutlinedButton(onClick = { onList() }) { Text("🔍 К списку") }
            }
        }
    }
}
