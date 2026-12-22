package md.serghei.tripdiary

import android.location.Location
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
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
)

@Composable
fun AheadScreen(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val routes = state.tracks.sortedBy { if (it.kind == TrackKind.PLAN) 0 else 1 }
    var routeId by remember { mutableStateOf(routes.firstOrNull()?.id) }
    var radius by remember { mutableDoubleStateOf(1000.0) }
    var me by remember { mutableStateOf<Location?>(null) }
    var locating by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AheadResult?>(null) }
    var selected by remember { mutableStateOf<Entry?>(null) }
    var viewPhoto by remember { mutableStateOf<String?>(null) }

    fun locate() {
        locating = true
        scope.launch { me = Locator.current(ctx); locating = false }
    }
    LaunchedEffect(Unit) { me = Recorder.lastLocation ?: Locator.lastKnown(ctx); locate() }

    LaunchedEffect(routeId, me, radius, state.version) {
        val id = routeId ?: return@LaunchedEffect
        if (state.tracks.none { it.id == id }) { routeId = routes.firstOrNull()?.id; return@LaunchedEffect }
        val pts = state.points(id)
        val entries = state.entries
        val pos = me
        result = withContext(Dispatchers.Default) {
            val idx = Geo.RouteIndex(pts)
            val my = pos?.let { idx.project(it.latitude, it.longitude) }
            val from = my?.along ?: 0.0
            val items = entries.asSequence()
                .filter { it.hasLocation && it.type in EntryType.routeTypes && it.type != EntryType.WATER }

                .mapNotNull { e ->
                    val pr = idx.project(e.lat!!, e.lon!!) ?: return@mapNotNull null
                    if (pr.offset > radius || pr.along < from - 200) null
                    else AheadItem(e, pr.along - from, pr.offset, pr.left)
                }
                .sortedBy { it.ahead }
                .toList()
            AheadResult(items, idx.total, my?.along, my?.offset)
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (routes.isEmpty()) {
            Text(
                "Сначала импортируй маршрут (GPX) на вкладке «Ещё». " +
                    "Здесь будет список: сколько километров по маршруту до родника, ночлега, магазина, " +
                    "и что есть рядом в стороне от трассы.",
                Modifier.padding(24.dp),
            )
            return@Column
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            routes.forEach { t ->
                FilterChip(selected = routeId == t.id, onClick = { routeId = t.id }, label = {
                    Text((if (t.kind == TrackKind.PLAN) "🗺 " else "🚴 ") + t.name, maxLines = 1)
                })
            }
        }
        Row(
            Modifier.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("В стороне до:")
            listOf(300.0, 1000.0, 3000.0, 10000.0).forEach { r ->
                FilterChip(selected = radius == r, onClick = { radius = r }, label = { Text(Fmt.km(r)) })
            }
        }
        val res = result
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            when {
                locating && me == null -> Text("📡 Определяю место…")
                me == null -> Text("Нет GPS — расстояния считаются от начала маршрута.")
                res?.myOffset != null && res.myOffset > 300 ->
                    Text("⚠️ Ты в ${Fmt.km(res.myOffset)} от маршрута. Расстояния — от ближайшей точки трассы.",
                        color = MaterialTheme.colorScheme.error)
            }
            if (res != null) {
                val left = res.routeTotal - (res.myAlong ?: 0.0)
                Text("До конца маршрута: ${Fmt.km(left)} из ${Fmt.km(res.routeTotal)}", fontWeight = FontWeight.Bold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState())) {
                Button(onClick = { locate() }, enabled = !locating) {
                    Text(if (locating) "Определяю…" else "Обновить положение")
                }
                // Springs, shops and lodging from OpenStreetMap, up to 2 km from the route
                androidx.compose.material3.OutlinedButton(enabled = !finding, onClick = {
                    val id = routeId ?: return@OutlinedButton
                    finding = true
                    scope.launch {
                        runCatching { state.findPois(id) }
                            .onSuccess { (n, src) -> state.message = "💧🛒 Добавил точек: $n (источник: $src)" }
                            .onFailure { state.message = "Не нашёл: нет офлайн-карты этого места и нет интернета" }
                        finding = false
                    }
                }) { Text(if (finding) "Ищу…" else "💧🛒 Найти воду и магазины") }
            }
        }
        HorizontalDivider()
        if (res != null && res.items.isEmpty()) {
            Text(
                "Впереди в пределах ${Fmt.km(radius)} от маршрута ничего не отмечено. " +
                    "Точки берутся из твоих меток и из точек (wpt) в импортированных GPX.",
                Modifier.padding(16.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(res?.items.orEmpty(), key = { it.entry.id }) { item ->
                val e = item.entry
                Column(Modifier.fillMaxWidth().clickable { selected = if (selected?.id == e.id) null else e }.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(e.type.emoji, fontSize = 22.sp, modifier = Modifier.padding(end = 10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.displayTitle(), fontWeight = FontWeight.Medium)
                            val side = when {
                                item.offset < 60 -> "на маршруте"
                                else -> "${Fmt.km(item.offset)} " + (if (item.left) "левее" else "правее")
                            }
                            Text("$side · ${e.type.label}", fontSize = 13.sp)
                        }
                        Text(
                            if (item.ahead < 0) "позади" else Fmt.km(item.ahead),
                            fontWeight = FontWeight.Bold, fontSize = 18.sp,
                        )
                    }
                    if (selected?.id == e.id) EntryDetails(e, onPhoto = { p -> viewPhoto = p })
                }
                HorizontalDivider()
            }
        }
    }
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
}
