package md.serghei.tripdiary

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay

/** What is needed right now: one touch leaves on the map only these places. Pinned marks are seen with any choice. */
enum class Focus(val emoji: String, val title: String, val kinds: List<PlaceKind>, val short: String = title) {
    ALL("🗂", "Все", emptyList()),
    FOOD("🛒", "Еда", listOf(PlaceKind.FOOD, PlaceKind.CAFE)),
    WATER("🚰", "Вода", listOf(PlaceKind.WATER)),
    FIX("🔧", "Ремонт", listOf(PlaceKind.BIKE, PlaceKind.GEAR)),
    SLEEP("⛺", "Ночлег", listOf(PlaceKind.CAMP, PlaceKind.HUT, PlaceKind.HOTEL, PlaceKind.HOSTEL, PlaceKind.GUEST)),
    HEALTH("💊", "Аптека, врач", listOf(PlaceKind.PHARMACY, PlaceKind.DOCTOR), "Аптека"),
    PINNED("📌", "Мои и закреплённые", emptyList(), "Мои"),
    SIGHT("🏰", "Интересное", listOf(PlaceKind.SIGHT)),
    ATM("🏧", "Банкомат", listOf(PlaceKind.ATM)),
    FUEL("⛽", "Заправка", listOf(PlaceKind.FUEL)),
    TRAIN("🚉", "Вокзал", listOf(PlaceKind.TRAIN));

    /** Whether an entry belongs to this choice; [hidden] are the kinds switched off one by one. */
    fun takes(e: Entry, hidden: Set<String>): Boolean = when (this) {
        ALL -> e.showKey() !in hidden
        PINNED -> !e.imported && e.showKey() !in hidden
        else -> e.placeKind()?.let { it in kinds && it.key !in hidden } == true
    }

    companion object {
        fun of(k: PlaceKind) = entries.firstOrNull { k in it.kinds } ?: ALL
    }
}

/** The marks to draw: pinned ones first, then what the choice takes. Points of a route go away with the route, unless pinned. */
fun marksShown(entries: List<Entry>, routes: Set<Long>, focus: Focus, hidden: Set<String>, live: List<Entry> = emptyList()): List<Entry> =
    (entries + live).filter { it.hasLocation && (it.pinned || it.onMap(routes) && focus.takes(it, hidden)) }
        .sortedBy { if (it.pinned) 0 else if (!it.imported) 1 else 2 }.placesOnce()

/** A piece of the map: what is on the screen. */
class Area(val south: Double, val west: Double, val north: Double, val east: Double) {
    fun has(e: Entry) = e.lat!! in south..north && e.lon!! in west..east
    val lat get() = (south + north) / 2
    val lon get() = (west + east) / 2
    /** Metres from corner to corner. */
    val across get() = Geo.dist(south, west, north, east)
}

/**
 * All the marks in one layer. Where they would lie on each other, only the more important one keeps its icon (a pinned one,
 * then an own one) and the rest become small dots until the map is brought closer.
 */
class MarksOverlay(ctx: Context, private val icon: (Entry) -> Drawable, private val onTap: (Entry) -> Unit) : Overlay() {
    private class Mark(val e: Entry, val at: GeoPoint, val color: Int)
    private class Spot(val e: Entry, val x: Int, val y: Int)

    private var marks = emptyList<Mark>()
    private var big = emptyList<Spot>()
    private var small = emptyList<Spot>()
    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tmp = Point(); private val scr = Point()

    /** The more important ones first, as [marksShown] gives them. */
    fun show(list: List<Entry>) { marks = list.map { Mark(it, GeoPoint(it.lat!!, it.lon!!), it.markColor) } }

    override fun draw(c: Canvas, pj: Projection) {
        val icons = ArrayList<Spot>(); val dots = ArrayList<Spot>(); val colors = ArrayList<Int>()
        val edge = (24 * d).toInt(); val apart = 22 * d
        val taken = HashMap<Long, ArrayList<Spot>>()
        fun cell(x: Int, y: Int) = x.toLong() shl 32 or (y.toLong() and 0xFFFFFFFFL)
        for (m in marks) {
            pj.toPixels(m.at, tmp); pj.rotateAndScalePoint(tmp.x, tmp.y, scr)
            val x = scr.x; val y = scr.y
            if (x < -edge || y < -edge || x > c.width + edge || y > c.height + edge) continue
            val cx = Math.floor((x / apart).toDouble()).toInt(); val cy = Math.floor((y / apart).toDouble()).toInt()
            val crowded = (-1..1).any { i -> (-1..1).any { j -> taken[cell(cx + i, cy + j)]?.any { Math.hypot((it.x - x).toDouble(), (it.y - y).toDouble()) < apart } == true } }
            val s = Spot(m.e, x, y)
            if (crowded) { dots += s; colors += m.color } else { icons += s; taken.getOrPut(cell(cx, cy)) { ArrayList(2) } += s }
        }
        pj.save(c, false, false)
        dots.forEachIndexed { i, s ->
            fill.color = android.graphics.Color.WHITE; c.drawCircle(s.x.toFloat(), s.y.toFloat(), 4.5f * d, fill)
            fill.color = colors[i]; c.drawCircle(s.x.toFloat(), s.y.toFloat(), 3.2f * d, fill)
        }
        // The most important one is drawn last, on top
        for (s in icons.asReversed()) {
            val b = icon(s.e); val w = b.intrinsicWidth / 2; val h = b.intrinsicHeight / 2
            b.setBounds(s.x - w, s.y - h, s.x + w, s.y + h); b.draw(c)
        }
        pj.restore(c, false)
        big = icons; small = dots
    }

    override fun onSingleTapConfirmed(ev: MotionEvent, map: MapView): Boolean {
        fun best(l: List<Spot>, reach: Float) = l.map { it to Math.hypot((it.x - ev.x).toDouble(), (it.y - ev.y).toDouble()) }.filter { it.second < reach }.minByOrNull { it.second }?.first
        val s = best(big, 20 * d) ?: best(small, 16 * d) ?: return false
        onTap(s.e)
        return true
    }
}

/** What a touch on a mark does while the panel asks for it. */
enum class TouchMode { OPEN, PIN, ERASE }

/** The row of choices in «Впереди». [count] = how many places of each are known. */
@Composable
fun FocusRow(state: AppState, count: Map<Focus, Int>, modifier: Modifier = Modifier, onPick: (Focus) -> Unit = {}) {
    val scroll = rememberScrollState()
    // The chosen one is in sight from the start
    LaunchedEffect(scroll.maxValue) { if (scroll.maxValue in 1 until Int.MAX_VALUE) scroll.scrollTo(scroll.maxValue * state.focus.ordinal / Focus.entries.lastIndex) }
    Row(modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Focus.entries.forEach { f ->
            FilterChip(selected = state.focus == f, onClick = { state.pickFocus(f); onPick(f) }, label = {
                androidx.compose.material3.Text("${f.emoji} ${Lang.tr(f.title)}" + (count[f]?.takeIf { it > 0 && f.kinds.isNotEmpty() }?.let { " · $it" } ?: ""), maxLines = 1)
            })
        }
    }
}

/** The same choices on the map, all of them in sight: six in a row, a sign and a word. */
@Composable
private fun FocusGrid(state: AppState, count: Map<Focus, Int>, onPick: (Focus) -> Unit) {
    Focus.entries.chunked(6).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { f ->
                val on = state.focus == f
                Column(
                    Modifier.weight(1f).padding(1.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .selectable(on) { state.pickFocus(f); onPick(f) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    androidx.compose.material3.Text(f.emoji, fontSize = 21.sp)
                    // What is not found yet is paler
                    val pale = f.kinds.isNotEmpty() && f !in count && !on
                    Text(f.short, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = (if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface).copy(alpha = if (pale) 0.55f else 1f))
                }
            }
            repeat(6 - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** How many known places every choice has. */
fun focusCounts(entries: List<Entry>, routes: Set<Long>): Map<Focus, Int> =
    entries.filter { it.hasLocation && (it.pinned || it.onMap(routes)) }.placesOnce().mapNotNull { it.placeKind() }.groupingBy { Focus.of(it) }.eachCount()

/**
 * The search and the marks of the map under the thumb, with the map in sight above it: what to show, where to look, what to
 * pin and what to throw away. Every touch is seen on the map at once. [area] tells what is on the screen now, [here] where
 * the owner is, [onType] opens the search by name.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarksPanel(
    state: AppState, mode: TouchMode, onMode: (TouchMode) -> Unit, area: () -> Area, here: () -> android.location.Location?,
    onGo: (Entry) -> Unit, onMany: () -> Unit, onType: () -> Unit, modifier: Modifier = Modifier, onClose: () -> Unit,
) {
    val focus = state.focus
    val routes = remember(state.version) { state.tracks.filter { it.visible }.map { it.id }.toSet() }
    val shown = remember(state.version, focus, state.hidden, state.nearby) { marksShown(state.entries, routes, focus, state.hidden, state.nearby) }
    val counts = remember(state.version, state.nearby) { focusCounts(state.entries + state.nearby, routes) }
    val group = focus.kinds.isNotEmpty()
    val track = state.tracks.firstOrNull { it.id == state.alongTrack && it.visible }
        ?: state.tracks.filter { it.visible }.let { l -> l.firstOrNull { it.kind == TrackKind.PLAN } ?: l.lastOrNull() }
    val route = state.alongRoute && track != null
    // The route that was searched along is gone: back to the screen
    LaunchedEffect(state.alongRoute, track == null) { if (state.alongRoute && track == null) state.pickArea(false, 0) }

    Card(modifier.fillMaxWidth().padding(8.dp)) {
        if (mode != TouchMode.OPEN) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (mode == TouchMode.PIN) "📌 Касайся меток: закреплю или откреплю" else "🗑 Касайся лишних меток: уберу", fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Button(onClick = { onMode(TouchMode.OPEN) }) { Text("Готово") }
            }
            return@Card
        }
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surface)
                        .clickable { onType() }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Text("🔍 ", fontSize = 16.sp)
                    Text("Найти посёлок или место по названию", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onClose, modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) { androidx.compose.material3.Text("✕", fontSize = 18.sp) }
            }
            FocusGrid(state, counts) { state.lookHere(area(), ask = true) }
            // Kinds inside the choice, switched on and off one by one: hotels away, campsites left
            val kinds = remember(state.version, focus, state.nearby) {
                val n = (state.entries + state.nearby).filter { it.hasLocation && it.onMap(routes) }.placesOnce().mapNotNull { if (group || it.imported) it.placeKind() else null }.groupingBy { it }.eachCount()
                PlaceKind.entries.filter { it in focus.kinds || focus == Focus.ALL && it in n }.map { it to (n[it] ?: 0) }
            }
            // All of them in sight, nothing to scroll sideways; under «Все» there are many, so a sign and a number are enough
            if (kinds.size > 1) CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 38.dp) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    kinds.forEach { (k, n) ->
                        val on = k.key !in state.hidden
                        FilterChip(selected = on, onClick = { state.hide(listOf(k.key), on); state.lookHere(area(), ask = !on) }, label = {
                            androidx.compose.material3.Text(
                                if (group) "${k.emoji} ${Lang.tr(k.title)}" + (if (n > 0) " · $n" else "") else "${k.emoji} $n", fontSize = 13.sp, letterSpacing = 0.sp, maxLines = 1,
                                modifier = Modifier.alpha(if (on) 1f else 0.6f),
                            )
                        })
                    }
                }
            }
            if (group) {
                val near = remember(shown, focus) {
                    val me = here()
                    // For a repair a bicycle shop is meant first, and only without one a shop with tools
                    if (me == null) null else shown.filter { focus.takes(it, state.hidden) }.let { l -> l.filter { it.placeKind() == PlaceKind.BIKE }.ifEmpty { l } }.map { it to Geo.dist(me.latitude, me.longitude, it.lat!!, it.lon!!) }.minByOrNull { it.second }
                }
                if (near != null) Row(Modifier.fillMaxWidth().clickable { onGo(near.first) }.padding(vertical = 7.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ближе всего:", fontSize = 14.sp)
                    androidx.compose.material3.Text(" ${near.first.markEmoji} ${near.first.displayTitle()}", fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("${Fmt.km(near.second)} ›", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
                }
                if (state.liveCut && !route) Text("Мест очень много, показал 300 у середины карты", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
            if (state.seeking) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp, horizontal = 4.dp))
            // Along a route the places are written down for the way; on the screen the button is only for the internet
            if (group && (route || state.liveAsk) || focus == Focus.ALL) Button(enabled = !state.seeking, onClick = {
                if (!group) onMany() else if (route) state.lookAlong(focus, track!!.id) else state.lookHere(area(), ask = true)
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.seeking) "Ищу…" else if (!group) "🔎 Собрать места вдоль маршрута" else if (route) "🔎 Найти вдоль маршрута" else "🌐 Искать на этом куске карты", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (group && track != null) {
                        Choice(Lang.tr(if (route) "Вдоль маршрута" else "На экране"),
                            listOf<Pair<String, () -> Unit>>(Lang.tr("На экране") to { state.pickArea(false, state.alongTrack); state.lookHere(area(), ask = true) }) +
                                state.tracks.filter { it.visible }.map { t -> "${Lang.tr("Вдоль маршрута")}: ${t.name}" to { state.pickArea(true, t.id) } })
                        if (route) {
                            val fix = focus == Focus.FIX
                            val far = if (fix) state.alongBikes else state.alongRadius
                            Choice(Lang.tr("до ${Fmt.km(far.toDouble())}"), (if (fix) listOf(5000, 15_000, 30_000, 50_000) else listOf(300, 1000, 2000, 5000)).map { r ->
                                Lang.tr("до ${Fmt.km(r.toDouble())}") to { if (fix) state.pickAlong(state.alongKinds, state.alongRadius, r) else state.pickAlong(state.alongKinds, r, state.alongBikes) }
                            })
                        }
                    }
                }
                Menu("📌") { close ->
                    val a = area()
                    val free = shown.filter { !it.pinned && (it.imported || group) }
                    val seen = free.filter { a.has(it) }
                    val held = shown.filter { it.pinned && (!group || focus.takes(it, state.hidden)) }
                    Line("Закрепить все на экране: ${seen.size}", seen.isNotEmpty()) { close(); state.pin(seen, true) }
                    Line("Закрепить все показанные: ${free.size}", free.isNotEmpty()) { close(); state.pin(free, true) }
                    Line("Закреплять касанием", true) { close(); onMode(TouchMode.PIN) }
                    Line("Открепить все показанные: ${held.size}", held.isNotEmpty()) { close(); state.pin(held, false) }
                }
                Menu("🗑") { close ->
                    val a = area()
                    val free = shown.filter { it.fromOsm && !it.pinned }
                    val seen = free.filter { a.has(it) }
                    val whole = shown.filter { it.fromOsm && (!it.pinned || !group || focus.takes(it, state.hidden)) }
                    Line("Убирать касанием", true) { close(); onMode(TouchMode.ERASE) }
                    Line("Убрать все на экране: ${seen.size}", seen.isNotEmpty()) { close(); state.erase(seen) }
                    Line("Убрать все показанные: ${free.size}", free.isNotEmpty()) { close(); state.erase(free) }
                    if (whole.size > free.size) Line("Убрать вместе с закреплёнными: ${whole.size}", true) { close(); state.erase(whole) }
                }
            }
        }
    }
}

@Composable
private fun Line(text: String, on: Boolean, onClick: () -> Unit) =
    DropdownMenuItem(text = { Text(text, fontSize = 16.sp) }, enabled = on, onClick = onClick)

@Composable
private fun Menu(sign: String, content: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { androidx.compose.material3.Text("$sign ▾", fontSize = 16.sp) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { content { open = false } }
    }
}

/** A chip that opens a short list. The words come translated: names of routes among them are shown as they are. */
@Composable
private fun Choice(now: String, list: List<Pair<String, () -> Unit>>) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = false, onClick = { open = true }, label = { androidx.compose.material3.Text("$now ▾", maxLines = 1) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            list.forEach { (s, act) -> DropdownMenuItem(text = { androidx.compose.material3.Text(s, maxLines = 1) }, onClick = { open = false; act() }) }
        }
    }
}
