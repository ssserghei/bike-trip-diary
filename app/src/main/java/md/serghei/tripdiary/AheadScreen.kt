package md.serghei.tripdiary

import android.location.Location
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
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

private class AheadItem(val entry: Entry, val ahead: Double, val offset: Double, val left: Boolean)
private class AheadResult(
    val items: List<AheadItem>,
    val routeTotal: Double,
    val myAlong: Double?,
    val myOffset: Double?,
    /** Everything ahead, also what the choice of places leaves out: for the big tiles. */
    val all: List<AheadItem>,
)

/** A square button with one sign. */
@Composable
private fun Small(sign: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(sign, fontSize = 19.sp) }
}

@Composable
fun AheadScreen(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val routes = state.tracks.sortedBy { if (it.kind == TrackKind.PLAN) 0 else 1 }
    var routeId by remember { mutableStateOf(routes.firstOrNull()?.id) }
    var radius by remember { mutableDoubleStateOf(1000.0) }
    var me by remember { mutableStateOf<Location?>(null) }
    var locating by remember { mutableStateOf(false) }
    var along by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AheadResult?>(null) }
    var selected by remember { mutableStateOf<Entry?>(null) }
    var jump by remember { mutableStateOf<Long?>(null) }
    var viewPhoto by remember { mutableStateOf<String?>(null) }

    fun locate() {
        locating = true
        scope.launch { me = Locator.current(ctx); locating = false }
    }
    LaunchedEffect(Unit) { me = Recorder.lastLocation ?: Locator.lastKnown(ctx); locate() }

    LaunchedEffect(routeId, me, radius, state.version, state.hidden, state.focus) {
        val id = routeId ?: return@LaunchedEffect
        if (state.tracks.none { it.id == id }) { routeId = routes.firstOrNull()?.id; return@LaunchedEffect }
        val pts = state.points(id)
        val entries = state.entries
        val pos = me
        val hidden = state.hidden; val focus = state.focus
        result = withContext(Dispatchers.Default) {
            val idx = Geo.RouteIndex(pts)
            val my = pos?.let { idx.project(it.latitude, it.longitude) }
            val from = my?.along ?: 0.0
            val all = entries.placesOnce().asSequence()
                .filter { it.hasLocation && it.type in EntryType.routeTypes && it.type != EntryType.WATER }
                .mapNotNull { e ->
                    val pr = idx.project(e.lat!!, e.lon!!) ?: return@mapNotNull null
                    // A bicycle shop is worth a detour: it is listed however far it was looked for
                    if ((pr.offset > radius && PlaceKind.of(e) != PlaceKind.BIKE) || pr.along < from - 200) null
                    else AheadItem(e, pr.along - from, pr.offset, pr.left)
                }
                .sortedBy { it.ahead }
                .toList()
            // Pinned ones are always on the map, but here a list of repair shops is not mixed with springs
            val items = all.filter { it.entry.pinned && focus.kinds.isEmpty() || focus.takes(it.entry, hidden) }
            AheadResult(items, idx.total, my?.along, my?.offset, all)
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (routes.isEmpty()) {
            Text(
                "Сначала импортируй маршрут (GPX) на вкладке «Ещё» → «Маршруты и треки». " +
                    "Здесь будет список: сколько километров по маршруту до родника, ночлега, магазина, " +
                    "и что есть рядом в стороне от трассы.",
                Modifier.padding(24.dp),
            )
            return@Column
        }
        val res = result
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        Column(Modifier.padding(horizontal = 12.dp).padding(top = 6.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f)) {
                    var menu by remember { mutableStateOf(false) }
                    val name = routes.firstOrNull { it.id == routeId }?.name.orEmpty()
                    Text("$name ▾", fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clickable { menu = true }.padding(vertical = 10.dp))
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        routes.forEach { t ->
                            DropdownMenuItem(
                                text = { Text((if (routeId == t.id) "✓ " else "") + (if (t.kind == TrackKind.PLAN) "🗺 " else "🚴 ") + t.name) },
                                onClick = { menu = false; routeId = t.id },
                            )
                        }
                    }
                }
                // Places from OpenStreetMap along the route: which kinds and how far
                Small("🔎") { along = true }
                Box {
                    var menu by remember { mutableStateOf(false) }
                    Small("⚙️") { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(if (locating) "📡 Определяю место…" else "📡 Обновить положение") }, enabled = !locating,
                            onClick = { menu = false; locate() })
                        HorizontalDivider()
                        Text("Показывать места в стороне до:", fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                        listOf(300.0, 1000.0, 2000.0, 5000.0, 10000.0).forEach { r ->
                            DropdownMenuItem(text = { Text((if (radius == r) "✓ " else "") + Fmt.km(r)) }, onClick = { menu = false; radius = r })
                        }
                    }
                }
            }
            when {
                locating && me == null -> Text("📡 Определяю место…")
                me == null -> Text("Нет GPS — расстояния считаются от начала маршрута.")
                res?.myOffset != null && res.myOffset > 300 ->
                    Text("⚠️ Ты в ${Fmt.km(res.myOffset)} от маршрута. Расстояния — от ближайшей точки трассы.",
                        color = MaterialTheme.colorScheme.error)
            }
            if (res != null) {
                val gone = res.myAlong ?: 0.0
                val share = if (res.routeTotal > 0) (gone / res.routeTotal).toFloat().coerceIn(0f, 1f) else 0f
                Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.secondaryContainer)) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("позади ${Fmt.km(gone)}", fontSize = 13.sp)
                    Text("осталось ${Fmt.km(res.routeTotal - gone)}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                // The nearest of each kind, readable at a glance; a tap shows it in the list
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(EntryType.SPRING, "💧 Вода", Color(0xFF0277BD)),
                        Triple(EntryType.SHOP, "🛒 Магазин", Color(0xFF5D4037)),
                        Triple(EntryType.CAMP, "⛺ Ночлег", Color(0xFF2E7D32)),
                    ).forEach { (type, name, color) ->
                        val i = res.all.indexOfFirst { it.entry.type == type && it.ahead >= 0 }
                        val dist = res.all.getOrNull(i)?.ahead
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = if (dist == null) 0.55f else 1f))
                                .clickable(enabled = dist != null) {
                                    val e = res.all[i].entry
                                    // Left out of the list by the choice: the choice follows the touch
                                    if (res.items.none { it.entry.id == e.id }) state.pickFocus(e.placeKind()?.let { Focus.of(it) } ?: Focus.ALL)
                                    selected = e; jump = e.id
                                }
                                .padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            val parts = dist?.let { Fmt.km(it).split(' ') }
                            androidx.compose.material3.Text(parts?.get(0) ?: "–", color = Color.White, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(parts?.getOrNull(1) ?: "не отмечено", color = Color.White, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        LaunchedEffect(jump, res) {
            val i = res?.items?.indexOfFirst { it.entry.id == jump } ?: -1
            if (jump != null && i >= 0) { listState.animateScrollToItem(i); jump = null }
        }
        if (res != null && res.all.isNotEmpty()) FocusRow(state, res.all.mapNotNull { it.entry.placeKind() }.groupingBy { Focus.of(it) }.eachCount(), Modifier.padding(horizontal = 12.dp))
        HorizontalDivider()
        if (res != null && res.items.isEmpty()) {
            Text(
                "Впереди в пределах ${Fmt.km(radius)} от маршрута ничего не отмечено. " +
                    "Точки берутся из твоих меток, из файла маршрута и из поиска 🔎.",
                Modifier.padding(16.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(res?.items.orEmpty(), key = { it.entry.id }) { item ->
                val e = item.entry
                Column(Modifier.fillMaxWidth().clickable { selected = if (selected?.id == e.id) null else e }.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RoundIcon(e.markEmoji, Color(e.markColor))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(e.displayTitle(), fontWeight = FontWeight.Medium)
                            val side = when {
                                item.offset < 60 -> "на маршруте"
                                else -> "${Fmt.km(item.offset)} " + (if (item.left) "левее" else "правее")
                            }
                            Text(side, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            if (item.ahead < 0) "позади" else Fmt.km(item.ahead),
                            fontWeight = FontWeight.Bold, fontSize = 20.sp,
                        )
                    }
                    if (selected?.id == e.id) EntryDetails(e, onPhoto = { p -> viewPhoto = p }) { PlaceActions(state, e) { selected = null } }
                }
                HorizontalDivider()
            }
        }
    }
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
    val route = routeId
    // What was found further than the list looks would seem to be missing
    if (along && route != null) AlongSheet(state, route, onFound = { r -> if (r > radius) radius = r.toDouble() }) { along = false }
}
