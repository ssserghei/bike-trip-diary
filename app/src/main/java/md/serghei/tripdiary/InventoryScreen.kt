package md.serghei.tripdiary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.launch

internal fun qtyText(q: Double, unit: String) = Money.fmt(Math.round(q * 100) / 100.0) + " " + unit

/** The narrow cut of the system font, for a long word in a narrow cell. */
private val narrowLetters = androidx.compose.ui.text.font.FontFamily(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL))

/** Full is green, empty is red, with yellow and orange on the way. */
internal fun conditionColor(c: Int) = Color.hsv(120f * c.coerceIn(0, 100) / 100f, 0.85f, 0.72f)

/** State bar: bright part is the state now, the pale part up to [cap] comes back after care (a wash). */
@Composable
internal fun StateBar(cond: Int, cap: Int, modifier: Modifier) {
    Box(modifier.height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x22000000))) {
        if (cap > cond) Box(Modifier.fillMaxWidth(cap / 100f).fillMaxHeight().background(conditionColor(cap).copy(alpha = 0.3f)))
        Box(Modifier.fillMaxWidth(cond / 100f).fillMaxHeight().background(conditionColor(cond)))
    }
}

/** Grams of one stock line, if the weight is known. Water in ml/l weighs by volume. */
private fun weightOf(i: Item, q: Double): Double? = when {
    // Counted in grams or millilitres: the amount is the weight, whatever is typed as "weight of one"
    i.unit == "мл" || i.unit == "г" -> q
    i.unit == "л" || i.unit == "кг" -> q * 1000
    i.weightG != null -> i.weightG * q
    else -> null
}

/** Where the finger is while an item is dragged, and where the drop zones are. */
private class DragCtl {
    /** Visible part of the scrolling list, for auto-scroll near its edges. */
    var listRect by mutableStateOf(Rect.Zero)
    var item by mutableStateOf<Item?>(null)
    var pos by mutableStateOf(Offset.Zero)
    var loseZone by mutableStateOf(Rect.Zero)
    var giveZone by mutableStateOf(Rect.Zero)
    var dropZone by mutableStateOf(Rect.Zero)
    /** The strip with the targets. It covers the top of the bag: what lies under it takes nothing while a thing is held. */
    var strip by mutableStateOf(Rect.Zero)
    /** The whole hero card: a thing dropped anywhere on it goes to its own slot. */
    var doll by mutableStateOf(Rect.Zero)
    /** The hero's bar among the targets. It is there while a thing that can be worn is held: the hero's own card may be screens away, at the top of a long bag. */
    var wearZone by mutableStateOf(Rect.Zero)
    /** A thing dragged out of the kit panel, and the panel itself. */
    var kit by mutableStateOf<Preset?>(null)
    var kitRect by mutableStateOf(Rect.Zero)
    /** The second layout shown above the bag: a thing dragged out of it, the panel itself and its bag key. */
    var other by mutableStateOf<Item?>(null)
    var otherRect by mutableStateOf(Rect.Zero)
    var otherBag by mutableStateOf<String?>(null)
    /** Whether a target suits the thing held now. One that does not is drawn dim and takes nothing. */
    var fits: (Item, BagMode) -> Boolean = { _, _ -> true }
    // The drop zones lie over the top of the bag, so they win over what is under them.
    // The hero takes only what can be worn: a spoon held over him changes nothing
    fun overStrip() = item != null && strip.contains(pos)
    fun wearable() = item?.let { wearKind(it).isNotEmpty() } == true
    fun overWear() = wearable() && wearZone.contains(pos)
    fun overDoll() = wearable() && (wearZone.contains(pos) || !overStrip() && doll.contains(pos))
    val cells = HashMap<Long, Rect>()
    fun overItem(): Long? = item?.let { d -> if (overStrip()) null else cells.entries.firstOrNull { it.key != d.id && it.value.contains(pos) }?.key }
    fun overSlot(): EquipSlot? = item?.let { if (overDoll()) wearSlot(it) else null }
    var origin by mutableStateOf(Offset.Zero)
    /** The target under the finger, whether it suits the thing held or not. */
    fun zone(): BagMode? = if (item == null) null else when {
        loseZone.contains(pos) -> BagMode.LOSE
        Party.mates.isNotEmpty() && giveZone.contains(pos) -> BagMode.GIVE
        dropZone.contains(pos) -> BagMode.DROP
        else -> null
    }
    fun over(): BagMode? {
        val held = item ?: return null
        return zone()?.takeIf { fits(held, it) }
    }
}

@Composable
fun InventoryScreen(state: AppState) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Item?>(null) }
    var editing by remember { mutableStateOf<Item?>(null) }
    var action by remember { mutableStateOf<Pair<Item, BagMode>?>(null) }
    // The stop being marked: what was eaten, drunk and put in since the last write
    val stop = remember { Stop() }
    // The bag has changed under the marks (the card of a thing, a gift, «Отменить»): those that no longer fit are dropped
    LaunchedEffect(state.version) { stop.prune(state) }
    var panelH by remember { mutableStateOf(0) }
    var boxH by remember { mutableStateOf(0) }
    var sipSet by remember { mutableStateOf(false) }
    var crafting by remember { mutableStateOf<Triple<Recipe, Item, Item>?>(null) }
    var book by remember { mutableStateOf(false) }
    var kits by remember { mutableStateOf(false) }
    var twin by remember { mutableStateOf(false) }
    // Layout dialogs: "new", "rename", "delete"
    var layoutEdit by remember { mutableStateOf<String?>(null) }
    var layoutName by remember { mutableStateOf("") }
    // Clean-up mode: a tap marks a thing to be taken out of the bag
    var cleaning by remember { mutableStateOf(false) }
    var marked by remember(state.bag) { mutableStateOf(setOf<Long>()) }
    var confirmAll by remember { mutableStateOf(false) }
    var care by remember { mutableStateOf(false) }
    var careDue by remember { mutableStateOf<List<Care.Due>>(emptyList()) }
    // Packing mode: a tap ticks a thing as already in the bags
    var packing by remember { mutableStateOf(false) }
    val ctxPack = androidx.compose.ui.platform.LocalContext.current
    var packed by remember(state.kind) { mutableStateOf(Packing.packed(ctxPack, state.kind)) }
    // The «＋» sheet and what it leads to
    var adding by remember { mutableStateOf(false) }
    // Things the update moved into the new sections, until the owner has read about it
    var moved by remember { mutableStateOf(Sections.moved(ctxPack)) }
    var layoutCopy by remember { mutableStateOf(false) }
    var layoutNow by remember { mutableStateOf("") }
    // Categories the owner folded away
    val viewPrefs = remember { ctxPack.getSharedPreferences("bag_view", android.content.Context.MODE_PRIVATE) }
    var folded by remember { mutableStateOf(viewPrefs.getStringSet("folded", emptySet())!!.toSet()) }
    val drag = remember { DragCtl() }
    var today by remember { mutableStateOf<Period?>(null) }
    var bars by remember { mutableStateOf<Bars?>(null) }
    val tick by androidx.compose.runtime.produceState(0) { while (true) { kotlinx.coroutines.delay(300_000); value++ } }
    LaunchedEffect(state.version, tick) {
        Recorder.trackId?.let { state.forget(it) }
        val done = state.donePoints()
        val own = state.entries.filter { !it.imported }
        val from = java.time.LocalDate.now().atStartOfDay(Fmt.zone).toInstant().toEpochMilli()
        val rates = state.rates
        val p = withContext(Dispatchers.Default) { segmentPeriod(own, done, from, System.currentTimeMillis(), rates) }
        today = p
        careDue = Care.state(ctxPack, state).filter { it.over }
        state.spoilTick()
        bars = withContext(Dispatchers.Default) { Game.bars(own, done, (p.temp?.second ?: 20.0) > 25) }
    }
    val stock = state.stock()

    /** Things of one category as the bag shows them: the owner's order first, the rest by name; what has run out goes last. */
    fun shown(cat: ItemCat): List<List<Item>> =
        state.items.filter { it.cat == cat }
            .groupBy { if (it.consumable) "#${it.id}" else "${it.unit}|${it.name.lowercase()}" }.values
            .sortedWith(compareBy<List<Item>>(
                { g -> if (state.carried(g) <= 0.0001) 1 else 0 },
                { g -> g.minOf { state.order[it.id] ?: Int.MAX_VALUE } },
                { g -> g.first().name.lowercase() },
            ))

    /** Writes the stop that is being marked, if there is one. */
    suspend fun settle(auto: Boolean = false) {
        val lines = stop.lines(state)
        stop.clear(); stop.picked = null
        writeStop(state, lines, auto)
    }
    // Leaving the bag or the app writes the stop by itself: nothing marked is lost, and «Отменить» is offered at the top
    fun flush() {
        val lines = stop.lines(state)
        stop.clear(); stop.picked = null
        if (lines.isNotEmpty()) kotlinx.coroutines.CoroutineScope(Dispatchers.Main).launch { runCatching { writeStop(state, lines, auto = true) } }
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) flush() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); flush() }
    }
    androidx.activity.compose.BackHandler(enabled = stop.picked != null) {
        // First the change of the open thing goes, then the panel itself
        val id = stop.picked
        if (id != null && id in stop.left) stop.reset(id) else stop.picked = null
    }
    // A target takes only what there is something to do with: an empty cell cannot be handed over or left on the ground
    drag.fits = { item, mode -> mode == BagMode.LOSE || state.inBag(item) > 0.0001 }

    /**
     * An action on a thing, from a drop zone or from its card: done at once when there is nothing to ask, with «Отменить».
     * [quick] is a thing dragged onto «Выбросить»: all of it goes, a stack of gear still asks how many.
     */
    fun act(item: Item, mode: BagMode, quick: Boolean = false) {
        val have = state.inBag(item)
        val counted = item.unit != "г" && item.unit != "мл" && item.unit != "л" && item.unit != "кг"
        when {
            // Nothing of it is left: the cell itself goes
            mode == BagMode.LOSE && have <= 0.0001 -> scope.launch {
                stop.reset(item.id); if (stop.picked == item.id) stop.picked = null
                val u = state.removeItems(listOf(item)); Sfx.play(Sfx.Kind.LOSE)
                state.say("🗑 Убрал из раскладки: ${item.emoji} ${item.name}", u)
            }
            have <= 0.0001 -> state.message = "${item.emoji} ${item.name}: в рюкзаке нет"
            mode == BagMode.LOSE && (counted && have <= 1.0001 || quick && item.consumable) -> scope.launch {
                // All of it is gone: its panel has nothing left to mark, and must not come back with «Отменить»
                stop.reset(item.id); if (stop.picked == item.id) stop.picked = null
                val u = state.lose(item, have, "выбросил"); Sfx.play(Sfx.Kind.LOSE)
                state.say("🗑 Выбросил: ${item.emoji} ${item.name}" + (if (have > 1.0001 || !counted) " " + qtyText(have, item.unit) else ""), u)
            }
            else -> action = item to mode
        }
    }

    fun drop() {
        val item = drag.item ?: return
        // Let go over the second layout: the thing now lies in both
        val there = drag.otherBag
        if (there != null && drag.over() == null && drag.otherRect.contains(drag.pos)) {
            drag.item = null
            scope.launch {
                state.share(state.pieces(item), there)
                Sfx.play(Sfx.Kind.ADD)
                val where = state.allLayouts().firstOrNull { it.second.key == there }?.second?.name.orEmpty()
                state.message = "⇄ ${item.emoji} ${item.name}: теперь и в раскладке «$where»"
            }
            return
        }
        val mode = drag.over()
        val onDoll = drag.overDoll()
        // Let go over a dim target: it takes nothing, and neither does what lies under the targets. The reason is told
        if (mode == null && !onDoll && drag.overStrip()) {
            val dim = drag.zone()
            drag.item = null
            if (dim != null) { Sfx.play(Sfx.Kind.FAIL); state.message = "${item.emoji} ${item.name}: в рюкзаке нет" }
            return
        }
        val slot = drag.overSlot()
        val target = if (mode == null && !onDoll) drag.overItem()?.let { id -> state.items.firstOrNull { it.id == id } } else null
        val after = target != null && (drag.cells[target.id]?.let { drag.pos.x > it.center.x } ?: false)
        drag.item = null
        when {
            target != null -> {
                // Let go over another cell: the thing takes the place next to it. Over a thing of another section it moves
                // there, when the two sections take the same kind of things; food, clothes and bike parts stay what they are
                if (target.cat != item.cat) {
                    val to = target.cat
                    val open = setOf(ItemCat.GEAR, ItemCat.KITCHEN, ItemCat.SLEEP, ItemCat.HYGIENE, ItemCat.DOCS, ItemCat.SUPPLY)
                    if (item.cat in open && to in open && (to.mixed || to.consumable == item.consumable)) scope.launch {
                        val u = state.moveTo(item, to); Sfx.play(Sfx.Kind.EQUIP)
                        state.say("${item.emoji} ${item.name}: теперь в разделе «${to.label}»", u)
                    } else {
                        Sfx.play(Sfx.Kind.FAIL)
                        state.message = "${item.emoji} ${item.name}: это раздел «${item.cat.label}». Поменять раздел можно в карточке вещи."
                    }
                } else {
                    val row = shown(item.cat).filter { g -> g.none { it.id == item.id } }.toMutableList()
                    val at = row.indexOfFirst { g -> g.any { it.id == target.id } }
                    if (at >= 0) {
                        row.add(if (after) at + 1 else at, state.pieces(item))
                        scope.launch { state.arrange(row); Sfx.play(Sfx.Kind.EQUIP) }
                    }
                }
            }
            onDoll -> when {
                (stock[item.id] ?: 0.0) <= 0.0001 -> { Sfx.play(Sfx.Kind.FAIL); state.message = "${item.emoji} ${item.name}: в рюкзаке нет" }
                // Not clear where it goes: the item sheet offers the slots
                slot == null -> { open = item; state.message = "${item.emoji} ${item.name}: не знаю, куда это надеть — выбери место" }
                else -> scope.launch {
                    val def = if (item.wearMode == WearMode.NONE && item.life == null) defaultWear(item, slot) else null
                    val ready = if (def != null) item.copy(wearMode = def.first, life = def.second) else item
                    state.equip(ready, slot)
                    Sfx.play(Sfx.Kind.EQUIP)
                    state.message = "${item.emoji} ${item.name} → ${slot.emoji} ${slot.label}" +
                        (def?.let { " · ресурс ${Money.fmt(it.second)} ${it.first.unit}, поправь в «Изменить»" } ?: "")
                }
            }
            mode != null -> act(item, mode, quick = true)
        }
    }

    val listScroll = rememberScrollState()
    val density = LocalDensity.current
    val picked = stop.picked?.let { id -> state.items.firstOrNull { it.id == id } }?.takeIf { !cleaning && !packing }
    val lines = stop.lines(state)
    Box(Modifier.fillMaxSize().onGloballyPositioned { drag.origin = it.positionInRoot(); boxH = it.size.height }) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                val tight = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)
                // The class of the hero: each one keeps its own bag
                Box {
                    var menu by remember { mutableStateOf(false) }
                    TextButton(onClick = { menu = true }, contentPadding = tight) { Text("${state.kind.emoji} ${state.kind.label} ▾", fontSize = 15.sp, maxLines = 1) }
                    androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        Catalog.Kind.entries.forEach { k ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text((if (k == state.kind) "✓ " else "") + "${k.emoji} ${k.label}") },
                                onClick = {
                                    menu = false
                                    val old = state.kind
                                    if (k != old) scope.launch {
                                        settle()
                                        state.switchKind(k)
                                        Sfx.play(Sfx.Kind.EQUIP)
                                        state.message = "${k.emoji} ${k.label}" + ": свой рюкзак. Вещи прежнего класса сохранены"
                                    }
                                },
                            )
                        }
                    }
                }
                // Layouts of this class: several bags for different trips
                Box(Modifier.weight(1f)) {
                    var menu by remember { mutableStateOf(false) }
                    val all = remember(state.version, state.kind) { state.layouts() }
                    val cur = all.firstOrNull { it.key == state.bag } ?: all.first()
                    TextButton(onClick = { menu = true }, contentPadding = tight) { Text("📦 ${cur.name} ▾", fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                    androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        all.forEach { l ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text((if (l.key == state.bag) "✓ " else "") + "📦 ${l.name}") },
                                onClick = {
                                    menu = false
                                    if (l.key != state.bag) scope.launch {
                                        settle()
                                        state.openBag(state.kind, l.key); Sfx.play(Sfx.Kind.EQUIP)
                                        state.message = "📦 ${l.name}" + ": открыл раскладку. Прежняя сохранена"
                                    }
                                },
                            )
                        }
                        HorizontalDivider()
                        androidx.compose.material3.DropdownMenuItem(text = { Text("＋ Новая раскладка") }, onClick = { menu = false; layoutName = ""; layoutCopy = false; layoutNow = cur.name; layoutEdit = "new" })
                        androidx.compose.material3.DropdownMenuItem(text = { Text("✏️ Переименовать «${cur.name}»") }, onClick = { menu = false; layoutName = cur.name; layoutNow = cur.name; layoutEdit = "rename" })
                        if (all.size > 1) androidx.compose.material3.DropdownMenuItem(text = { Text("🗑 Удалить эту раскладку") }, onClick = { menu = false; layoutEdit = "delete" })
                    }
                }
                Box {
                    var menu by remember { mutableStateOf(false) }
                    // The button shows which mode is on now
                    val now = if (packing) "📋 Сборы" else if (cleaning) "🧹 Очистка" else "🧰 Действия"
                    Button(onClick = { menu = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp), modifier = Modifier.height(38.dp)) {
                        Text(now, fontSize = 14.sp, maxLines = 1)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        @Composable
                        fun Act(name: String, on: Boolean = false, onClick: () -> Unit) =
                            DropdownMenuItem(text = { Text((if (on) "✓ " else "") + name) }, onClick = { menu = false; onClick() })
                        if (state.items.isNotEmpty()) {
                            Act("📋 Сборы", packing) { packing = !packing; cleaning = false }
                            Act("🧹 Очистка", cleaning) { cleaning = !cleaning; packing = false; marked = emptySet() }
                        }
                        Act("🎒 Наборы", kits) { kits = !kits; if (kits) twin = false }
                        Act("⇄ Раскладки", twin) { twin = !twin; if (twin) kits = false }
                        if (state.order.isNotEmpty()) Act("🔤 Разложить по алфавиту") { scope.launch { state.arrange(emptyList()); state.message = "🔤 Вещи снова лежат по алфавиту внутри категорий" } }
                        if (Care.tasks(state.kind).isNotEmpty()) Act("🔧 Уход") { care = true }
                        Act("💧 Привычный глоток: ${state.sipMl} мл") { sipSet = true }
                        Act("📊 Таблица Excel") { ExcelSync.page = true }
                        Act("📜 Рецепты") { book = true }
                    }
                }
            }
            // While dragging near the top or bottom edge, scroll so that far slots can be reached
            LaunchedEffect(drag.item != null) {
                val edge = with(density) { 90.dp.toPx() }
                val bottomEdge = with(density) { 110.dp.toPx() }
                while (drag.item != null) {
                    val r = drag.listRect
                    val y = drag.pos.y
                    val top = maxOf(r.top + with(density) { 92.dp.toPx() }, drag.strip.bottom) // the drop zones cover the top
                    val speed = when {
                        y in top..(top + edge) -> -(top + edge - y) / edge * 30f
                        y in (r.bottom - bottomEdge)..r.bottom -> (y - (r.bottom - bottomEdge)) / bottomEdge * 30f
                        else -> 0f
                    }
                    if (speed != 0f) listScroll.scrollBy(speed)
                    kotlinx.coroutines.delay(16)
                }
            }
            // A panel opened from «＋» or from the menu is at the top of the list: show it
            LaunchedEffect(kits, twin) { if (kits || twin) listScroll.animateScrollTo(0) }
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .onGloballyPositioned { drag.listRect = it.boundsInRoot() }
                    .verticalScroll(listScroll).padding(horizontal = 10.dp),
            ) {
                // A kit or another layout to take things from: on top, so that it is seen at once
                if (kits) KitPanel(state, drag) { kits = false }
                if (twin) TwinPanel(state, drag) { twin = false }
                // Character sheet
                // Amounts are those of the open layout: a shared thing may be taken only in part
                val grams = state.stacks().sumOf { weightOf(it, state.carried(state.pieces(it))) ?: 0.0 }
                val kcal = state.items.filter { it.cat == ItemCat.FOOD || it.cat == ItemCat.WATER }
                    .sumOf { (Kcal.per(it) ?: 0.0) * state.carried(listOf(it)) }
                val water = state.items.filter { it.cat == ItemCat.WATER }
                    .sumOf { weightOf(it.copy(weightG = null), state.carried(listOf(it))) ?: 0.0 }
                // How far the water and food in the bag will take the hero
                val hot = (today?.temp?.second ?: Temperature.celsius ?: 20.0) > 25
                val left = Game.supply(water, kcal, state.kind, hot, HeartRate.bpm)
                fun reach(h: Double, km: Double) = if (h >= 48) "2+ дн" else "~${Fmt.duration((h * 3600).toLong())} ч, ${km.toInt()} км"
                var more by remember { mutableStateOf(false) }
                // Three numbers in one line; a tap adds the hero's bars
                Column(
                    Modifier.fillMaxWidth().padding(top = 2.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable { more = !more }.padding(horizontal = 8.dp, vertical = 7.dp),
                ) {
                    Row(Modifier.fillMaxWidth()) {
                        listOf(
                            "⚖️ ${String.format("%.1f", grams / 1000)} кг" to "где указан вес",
                            "💧 ${Fmt.liters(water.toInt())}" to if (water < 1) "воды нет" else reach(left.waterH, left.waterKm),
                            "🔥 ${kcal.toInt()} ккал" to if (kcal < 1) "еды нет" else reach(left.foodH, left.foodKm),
                        ).forEach { (a, b) ->
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(a, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                                Text(b, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)
                            }
                        }
                    }
                    if (more) {
                        bars?.let { HeroBars(it) }
                        if (Party.mates.isNotEmpty()) Text("Отряд: " + Party.mates.joinToString { "${it.avatar} ${it.name}" }, fontSize = 13.sp)
                    }
                }
                if (moved.isNotEmpty()) Column(
                    Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text("🗂 Новые разделы: Кухня, Ночёвка, Гигиена, Документы", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Разложил по ним вещей: ${moved.size}. Что-то попало не туда: нажми на вещь и выбери раздел под её названием, или перетащи её на вещь из нужного раздела.",
                        fontSize = 13.sp, lineHeight = 17.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { Sections.forget(ctxPack); moved = emptyMap() }) { Text("Понятно") }
                        TextButton(onClick = {
                            val back = moved
                            Sections.forget(ctxPack); moved = emptyMap()
                            scope.launch { val u = state.unsection(back); state.say("🗂 Вернул вещи в прежние разделы", u) }
                        }) { Text("Вернуть как было") }
                    }
                }
                val worn = state.items.filter { (!it.consumable || it.equipped) && state.ceiling(it) < 40 }
                val dirty = state.items.filter { it.cat == ItemCat.CLOTHES && (state.freshness(it) ?: 1.0) < 0.25 }
                val wash = state.dirty()
                val bad = state.items.filter { it.cat != ItemCat.CLOTHES && (stock[it.id] ?: 0.0) > 0.0001 && (state.freshness(it) ?: 1.0) < 0.3 }
                val old = state.items.filter { (stock[it.id] ?: 0.0) > 0.0001 && state.expiryNote(it) != null }
                val chores = listOfNotNull(
                    "замена".takeIf { worn.isNotEmpty() }, "стирка".takeIf { wash.isNotEmpty() || dirty.isNotEmpty() },
                    "еда портится".takeIf { bad.isNotEmpty() }, "уход".takeIf { careDue.isNotEmpty() }, "срок годности".takeIf { old.isNotEmpty() },
                )
                if (chores.isNotEmpty()) {
                    var all by remember { mutableStateOf(false) }
                    // Everything that asks for attention, folded into one line
                    Column(
                        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.errorContainer)
                            .clickable { all = !all }.padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Row {
                            Text("⚠️ Дела:", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                            androidx.compose.material3.Text(" " + chores.joinToString { Lang.tr(it) }, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f),
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onErrorContainer)
                            androidx.compose.material3.Text(if (all) "▴" else "▾", fontSize = 14.sp, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        if (all) {
                            if (worn.isNotEmpty()) Text("⚠️ Пора менять: " + worn.map { "${state.shownName(it)} (${state.ceiling(it)} %)" }.distinct().joinToString(), color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                            if (dirty.isNotEmpty()) Text("🧼 Пора стирать: " + dirty.map { state.shownName(it) }.distinct().joinToString(), color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                            if (wash.isNotEmpty()) TextButton(onClick = { scope.launch { val n = state.washAll(); Sfx.play(Sfx.Kind.WASH); state.message = "🧼 Постирал всё грязное: $n" } }) {
                                Text("🧼 Постирал всё грязное (${wash.size})")
                            }
                            if (bad.isNotEmpty()) Text("🤢 Портится: " + bad.joinToString { "${state.shownName(it)} (${state.condition(it)} %)" }, color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                            if (careDue.isNotEmpty()) Text("🔧 Пора: " + careDue.joinToString { "${it.task.label} (${it.gone.toInt()} км)" },
                                color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp, modifier = Modifier.clickable { care = true })
                            if (old.isNotEmpty()) Text("⏳ Срок: " + old.joinToString { "${it.name} — ${state.expiryNote(it)}" }, color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                        }
                    }
                }

                if (state.items.isNotEmpty()) HeroDoll(state, drag) { open = it }

                if (state.items.isEmpty()) {
                    Text(
                        "В этой раскладке пока пусто. Нажми «＋» внизу: там готовые наборы, вещи из другой раскладки и новая вещь. " +
                            "Когда вещи появятся, нажми на любую, чтобы отметить, сколько съел или выпил, или перетащи её на действие.",
                        Modifier.padding(vertical = 12.dp),
                    )
                    // The panel that is already open is right above: its button would look dead
                    if (!kits) OutlinedButton(onClick = { kits = true; twin = false }) { Text("🎒 Готовые наборы: пешком, велосипед, мотоцикл") }
                    if (!twin && state.allLayouts().size > 1) OutlinedButton(onClick = { twin = true; kits = false }) { Text("⇄ Взять вещи из другой раскладки") }
                }

                if (cleaning) {
                    Card(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            Text("🧹 Очистка: отмечено ${marked.size}", fontWeight = FontWeight.Medium)
                            Text("Нажимай на вещи, которые убрать из этой раскладки. Другие раскладки и история поездок не меняются.", fontSize = 12.sp)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(enabled = marked.isNotEmpty(), onClick = {
                                    val list = state.items.filter { it.id in marked }
                                    scope.launch { state.removeItems(list); Sfx.play(Sfx.Kind.LOSE); state.message = "🧹 Убрал вещей: ${list.size}"; marked = emptySet() }
                                }) { Text("Убрать отмеченные") }
                                TextButton(enabled = state.items.isNotEmpty(), onClick = { confirmAll = true }) { Text("Убрать всё", color = MaterialTheme.colorScheme.error) }
                                TextButton(onClick = { cleaning = false; marked = emptySet() }) { Text("Готово") }
                            }
                        }
                    }
                }

                if (packing) {
                    val things = state.stacks()
                    val done = things.filter { Packing.key(it) in packed }
                    fun grams(l: List<Item>) = l.sumOf { r -> weightOf(r, state.carried(state.pieces(r))) ?: 0.0 }
                    Card(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            Text("📋 Сборы: уложено ${done.size} из ${things.size} · ${String.format("%.1f", grams(done) / 1000)} из ${String.format("%.1f", grams(things) / 1000)} кг",
                                fontWeight = FontWeight.Medium)
                            val miss = things.filter { Packing.key(it) !in packed }
                            Text(if (miss.isEmpty()) "Всё уложено. Можно ехать." else "Нажимай на вещи, которые уже уложил. Осталось: " + miss.take(12).joinToString { it.name } + if (miss.size > 12) "…" else "",
                                fontSize = 12.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { packed = emptySet(); Packing.save(ctxPack, state.kind, packed) }) { Text("Сбросить") }
                                TextButton(onClick = {
                                    val rows = things.sortedBy { it.cat.ordinal }.map { r ->
                                        val ps = state.pieces(r)
                                        val q = state.carried(ps)
                                        Packing.Row(r.cat.label, r.name, q, r.unit, r.weightG, weightOf(r, q)?.takeIf { it > 0 },
                                            if (r.consumable && r.freshLife == null) null else state.condition(r), Packing.key(r) in packed)
                                    }
                                    val name = Packing.export(ctxPack, rows)
                                    state.message = if (name != null) "📊 Сохранил в Загрузки/Velodnevnik: $name" else "Не получилось сохранить файл"
                                }) { Text("📊 В Excel") }
                                TextButton(onClick = { packing = false }) { Text("Готово") }
                            }
                        }
                    }
                }

                // A packing checklist: small cells, at least six in a row, laid out by categories
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Whole pixels: a fraction lost in rounding used to push the sixth cell to the next row
                val gapPx = with(density) { 4.dp.roundToPx() }
                val wide = constraints.maxWidth
                val inRow = maxOf(6, (wide + gapPx) / with(density) { 66.dp.roundToPx() })
                val cell = with(density) { ((wide - gapPx * (inRow - 1)) / inRow).toDp() }
                val gap = with(density) { gapPx.toDp() }
                val listing = packing || cleaning
                Column(Modifier.padding(top = 2.dp)) {
                    ItemCat.entries.forEach { cat ->
                        // What is worn is on the hero, not in the bag: socks ×6 with one pair on are ×5 here.
                        // The packing list and the clean-up still show everything.
                        val cells = shown(cat).filter { g -> listing || !(g.any { it.equipped } && state.loose(g) < 0.0001) }
                        if (cells.isEmpty()) return@forEach
                        val shut = cat.name in folded
                        val grams = cells.sumOf { g -> weightOf(state.best(g), state.carried(g)) ?: 0.0 }
                        // The name of the category with how many things it holds; a tap folds it away
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).clickable {
                                folded = if (shut) folded - cat.name else folded + cat.name
                                viewPrefs.edit().putStringSet("folded", folded).apply()
                            }.padding(vertical = 5.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${cat.emoji} ${cat.label}", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            androidx.compose.material3.Text("  ${cells.size}" + (if (grams >= 50) " · " + String.format("%.1f", grams / 1000) + " " + Lang.tr("кг") else ""),
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            Box(Modifier.weight(1f).padding(horizontal = 8.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                            androidx.compose.material3.Text(if (shut) "▸" else "▾", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // A row whose cells only swap places is not laid out again by this version of the layout library:
                        // the new order showed up after a restart. So a new order makes a new row.
                        if (!shut) androidx.compose.runtime.key(cells.map { state.best(it).id }) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
                            cells.forEach { g ->
                                val item = state.best(g)
                                androidx.compose.runtime.key(item.id) {
                                    val qty = if (listing) state.carried(g) else state.loose(g)
                                    val ok = Packing.key(item) in packed
                                    // What the stop being marked does to this thing, shown on its cell until it is written
                                    val change = if (listing) null else stop.leftOf(state, item)?.let { it - state.carried(listOf(item)) }?.takeIf { kotlin.math.abs(it) > 0.0001 }
                                    Box(Modifier.alpha(if (packing && !ok) 0.45f else 1f)) {
                                        val spoil = state.spoilStage(item)
                                        val worn = state.wornStage(item)
                                        Slot(cell, item, state.shownName(item), Shabby.tile(item.name, item.cat, spoil, worn), spoil, worn, qty, state.condition(item), state.ceiling(item),
                                            if (item.consumable) state.leftPct(item, qty) else null, state.expiryNote(item),
                                            picked = picked?.id == item.id,
                                            badge = change?.let { (if (it < 0) "−" else "+") + Money.fmt(Math.round(kotlin.math.abs(it) * 100) / 100.0) },
                                            badgeColor = if (change == null) Color.Transparent else if (change > 0) addColor else if (stop.kept[item.id] == true) keepColor else eatColor,
                                            dragging = drag.item?.id == item.id, drag = drag, onDrop = { drop() }) {
                                            if (cleaning) marked = if (item.id in marked) marked - item.id else marked + item.id
                                            // Food, drinks and supplies are marked right here, at the bottom of the bag; a thing that is kept opens its card
                                            else if (!packing) { if (item.consumable) stop.picked = if (stop.picked == item.id) null else item.id else { stop.picked = null; open = item } }
                                            else {
                                                packed = if (ok) packed - Packing.key(item) else packed + Packing.key(item)
                                                Packing.save(ctxPack, state.kind, packed)
                                            }
                                        }
                                        if (packing && ok) androidx.compose.material3.Text("✅", fontSize = 11.sp, modifier = Modifier.align(Alignment.TopEnd))
                                        if (cleaning && item.id in marked) androidx.compose.material3.Text("❌", fontSize = 13.sp, modifier = Modifier.align(Alignment.TopEnd))
                                    }
                                }
                            }
                        }
                        }
                    }
                }
                }
                Box(Modifier.height(maxOf(100.dp, with(density) { panelH.toDp() } + 24.dp)))
            }
        }
        // The cell that was touched stays in sight above the panel
        LaunchedEffect(stop.picked, panelH) {
            val id = stop.picked ?: return@LaunchedEffect
            if (panelH == 0) return@LaunchedEffect
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            val cellRect = drag.cells[id] ?: return@LaunchedEffect
            val over = cellRect.bottom - (drag.origin.y + boxH - panelH - with(density) { 10.dp.toPx() })
            if (over > 0) listScroll.animateScrollBy(over)
        }

        if (drag.item != null) {
            // Drop zones: they appear over the top of the bag while a thing is dragged, so the list does not jump
            val hover = drag.over()
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).onGloballyPositioned { drag.strip = it.boundsInRoot() }) {
            val held = drag.item
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Eating and drinking is marked on the thing itself; here are the three things done with a thing as a whole.
                // A target that has nothing to do with the thing held is dim and takes nothing
                DropZone(
                    "🗑", "Выбросить", hover == BagMode.LOSE, held != null && drag.fits(held, BagMode.LOSE), Color(0xFFC62828),
                    Modifier.weight(1f).onGloballyPositioned { drag.loseZone = it.boundsInRoot() },
                )
                if (Party.mates.isNotEmpty()) {
                    DropZone(
                        "🤝", "Передать", hover == BagMode.GIVE, held != null && drag.fits(held, BagMode.GIVE), Color(0xFF6A1B9A),
                        Modifier.weight(1f).onGloballyPositioned { drag.giveZone = it.boundsInRoot() },
                    )
                }
                DropZone(
                    "📍", "На землю", hover == BagMode.DROP, held != null && drag.fits(held, BagMode.DROP), Color(0xFF795548),
                    Modifier.weight(1f).onGloballyPositioned { drag.dropZone = it.boundsInRoot() },
                )
            }
            // Clothes are put on right here. The hero's own card is at the top of the bag, and a thing from the bottom of a long
            // bag would have to be carried all the way up to it
            if (held != null && wearKind(held).isNotEmpty()) {
                val to = wearSlot(held)
                val can = (stock[held.id] ?: 0.0) > 0.0001
                val hot = can && drag.overWear()
                val ink = Color(0xFF3949AB)
                Row(
                    Modifier.fillMaxWidth().onGloballyPositioned { drag.wearZone = it.boundsInRoot() }
                        .padding(horizontal = 10.dp).padding(top = 4.dp, bottom = 4.dp).height(52.dp).clip(RoundedCornerShape(16.dp))
                        .background(if (hot) ink.copy(alpha = 0.45f) else if (can) ink.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant)
                        .border(if (hot) 3.dp else 1.dp, ink.copy(alpha = if (can) 1f else 0.4f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                ) {
                    Text(if (to == EquipSlot.BIKE) "🚲" else Hero.avatar, fontSize = if (hot) 26.sp else 22.sp)
                    Text(
                        if (to == EquipSlot.BIKE) "Поставить на велосипед" else "Надеть на героя" + (to?.let { " · ${it.emoji} ${it.label}" } ?: ""),
                        fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            Text("Или отпусти на другой вещи: встанет рядом с ней, а на вещи из соседнего раздела переедет в тот раздел.", fontSize = 12.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 6.dp))
            }
        }

        // One way in: everything that puts a thing into the bag is behind «＋». Eating and throwing away is done on the thing itself.
        val waits = picked == null && lines.isNotEmpty() && !cleaning && !packing
        val low = drag.item == null && (picked != null || waits)
        LaunchedEffect(low) { if (!low) panelH = 0 }
        if (drag.item == null && !cleaning && !packing && picked == null) Box(
            Modifier.align(Alignment.BottomEnd).padding(16.dp).padding(bottom = with(density) { panelH.toDp() }).size(60.dp).shadow(6.dp, CircleShape).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary).clickable { adding = true },
            contentAlignment = Alignment.Center,
        ) { androidx.compose.material3.Text("＋", fontSize = 28.sp, color = MaterialTheme.colorScheme.onPrimary) }
        if (drag.item == null && picked != null) QuickPanel(
            state, picked, stop, Modifier.align(Alignment.BottomCenter).onGloballyPositioned { panelH = it.size.height },
            onCard = { open = picked },
            onBuy = { n -> stop.reset(picked.id); state.buy = BuyAsk(picked.id, n) },
            onSip = { sipSet = true },
            onLose = { act(picked, BagMode.LOSE, quick = true) },
            onWrite = { scope.launch { settle() } },
            onClose = { stop.picked = null },
        ) else if (drag.item == null && waits) StopBar(
            state, lines, Modifier.align(Alignment.BottomCenter).onGloballyPositioned { panelH = it.size.height },
            onReset = { stop.clear() }, onWrite = { scope.launch { settle() } },
        )

        drag.other?.let { d ->
            val half = with(LocalDensity.current) { 32.dp.toPx() }
            Box(
                Modifier.offset { IntOffset((drag.pos.x - drag.origin.x - half).toInt(), (drag.pos.y - drag.origin.y - half * 1.6f).toInt()) }
                    .size(64.dp).clip(CircleShape).background(Color(0xFF1565C0).copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center,
            ) { Text(d.emoji, fontSize = 36.sp) }
        }
        drag.kit?.let { d ->
            val half = with(LocalDensity.current) { 32.dp.toPx() }
            Box(
                Modifier.offset { IntOffset((drag.pos.x - drag.origin.x - half).toInt(), (drag.pos.y - drag.origin.y - half * 1.6f).toInt()) }
                    .size(64.dp).clip(CircleShape).background(Color(0xFF2E7D32).copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center,
            ) { Text(d.emoji, fontSize = 36.sp) }
        }
        // The icon that follows the finger.
        drag.item?.let { d ->
            val density = LocalDensity.current
            val half = with(density) { 32.dp.toPx() }
            Box(
                Modifier.offset { IntOffset((drag.pos.x - drag.origin.x - half).toInt(), (drag.pos.y - drag.origin.y - half * 1.6f).toInt()) }
                    .size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center,
            ) { Text(d.emoji, fontSize = 36.sp) }
        }
    }

    open?.let { i ->
        val fresh = state.items.firstOrNull { it.id == i.id }
        if (fresh == null) open = null
        else ItemSheet(
            state, fresh, state.inBag(fresh),
            onEdit = { open = null; editing = fresh },
            onAction = { mode -> open = null; act(fresh, mode) },
            onBuy = { n -> open = null; stop.reset(fresh.id); state.buy = BuyAsk(fresh.id, n) },
            onSection = { to ->
                // What is worn now stays where clothes are: take it off first
                if (state.pieces(fresh).any { it.equipped } && wearKind(fresh.copy(cat = to)).isEmpty()) state.message = "${fresh.emoji} ${fresh.name}: сначала сними. В разделе «${to.label}» вещи не носят."
                else scope.launch { val u = state.moveTo(fresh, to); Sfx.play(Sfx.Kind.EQUIP); state.say("${fresh.emoji} ${fresh.name}: теперь в разделе «${to.label}»", u) }
            },
            onPick = { open = it },
            onCraft = { open = null; crafting = it },
            onRemove = {
                open = null
                scope.launch {
                    val u = state.removeItems(listOf(fresh)); Sfx.play(Sfx.Kind.LOSE)
                    state.say("🗑 Убрал из раскладки: ${fresh.emoji} ${fresh.name}", u)
                }
            },
        ) { open = null }
    }
    if (adding) AddSheet(
        twoLayouts = state.allLayouts().size > 1,
        onNew = { adding = false; editing = Item() },
        onKit = { adding = false; kits = true; twin = false },
        onTwin = { adding = false; twin = true; kits = false },
        onBought = { adding = false; state.buy = BuyAsk() },
        onWater = { adding = false; state.buy = BuyAsk(mode = BuyAsk.WATER) },
    ) { adding = false }
    if (sipSet) SipDialog(state) { sipSet = false }
    action?.let { (item, mode) -> AmountDialog(state, item, mode) { action = null } }
    crafting?.let { (r, main, add) -> CraftDialog(state, r, main, add) { crafting = null } }
    if (book) RecipeBook(state, onCraft = { book = false; crafting = it }) { book = false }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false },
        title = { Text("Убрать всё из раскладки?") },
        text = { Text("Все вещи этой раскладки исчезнут из рюкзака, вместе с надетыми. Сразу после этого их можно вернуть кнопкой «Отменить» вверху экрана, потом только заново из набора или вручную.") },
        confirmButton = { TextButton(onClick = {
            confirmAll = false
            val list = state.items
            scope.launch { val u = state.removeItems(list); Sfx.play(Sfx.Kind.LOSE); state.say("🧹 Рюкзак пуст", u); marked = emptySet(); cleaning = false }
        }) { Text("Убрать всё", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Отмена") } },
    )
    when (layoutEdit) {
        "new" -> AlertDialog(
            onDismissRequest = { layoutEdit = null },
            title = { Text("Новая раскладка") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Появится ещё одна раскладка. Нынешняя «$layoutNow» останется как есть.", fontSize = 13.sp)
                    OutlinedTextField(value = layoutName, onValueChange = { layoutName = it.take(24) }, label = { Text("Название новой раскладки") }, singleLine = true)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("Лёгкий", "ПВД", "Автономный", "Зимний").forEach { n ->
                            AssistChip(onClick = { layoutName = n }, label = { Text(n, fontSize = 12.sp) })
                        }
                    }
                    if (state.items.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { layoutCopy = !layoutCopy }) {
                        androidx.compose.material3.Checkbox(checked = layoutCopy, onCheckedChange = { layoutCopy = it })
                        Text("Начать с вещей из «$layoutNow»", fontSize = 14.sp)
                    }
                    Text(if (layoutCopy) "Вещи будут общими для обеих раскладок: одно состояние и один запас. Лишнее потом уберёшь."
                        else "Новая раскладка будет пустой: наполни её из набора или вручную.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(enabled = layoutName.isNotBlank(), onClick = {
                layoutEdit = null
                val from = if (layoutCopy) state.items else emptyList()
                scope.launch {
                    settle()
                    state.addLayout(layoutName)
                    if (from.isNotEmpty()) state.share(from, state.bag) else { kits = true; twin = false }
                    state.message = "📦 Новая раскладка «${layoutName.trim()}» открыта. Прежняя сохранена"
                }
            }) { Text("Создать") } },
            dismissButton = { TextButton(onClick = { layoutEdit = null }) { Text("Отмена") } },
        )
        "rename" -> AlertDialog(
            onDismissRequest = { layoutEdit = null },
            title = { Text("Переименовать «$layoutNow»") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Меняется только название. Вещи остаются те же, новая раскладка не создаётся.", fontSize = 13.sp)
                    OutlinedTextField(value = layoutName, onValueChange = { layoutName = it.take(24) }, label = { Text("Новое название") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(enabled = layoutName.isNotBlank(), onClick = {
                layoutEdit = null
                state.renameLayout(state.bag, layoutName)
            }) { Text("Переименовать") } },
            dismissButton = { TextButton(onClick = { layoutEdit = null }) { Text("Отмена") } },
        )
        "delete" -> AlertDialog(
            onDismissRequest = { layoutEdit = null },
            title = { Text("Удалить эту раскладку?") },
            text = { Text("Раскладка и все её вещи исчезнут. Остальные раскладки не меняются.") },
            confirmButton = { TextButton(onClick = { layoutEdit = null; stop.clear(); stop.picked = null; scope.launch { state.deleteLayout(); Sfx.play(Sfx.Kind.LOSE) } }) {
                Text("Удалить", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { layoutEdit = null }) { Text("Отмена") } },
        )
    }
    if (care) CareDialog(state) { care = false; scope.launch { careDue = Care.state(ctxPack, state).filter { it.over } } }
    editing?.let { i -> ItemEditor(state, i) { editing = null } }
}

/** Everything that puts a thing into the bag, behind the one «＋» button. */
@Composable
private fun AddSheet(twoLayouts: Boolean, onNew: () -> Unit, onKit: () -> Unit, onTwin: () -> Unit, onBought: () -> Unit, onWater: () -> Unit, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Что добавить?", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
            @Composable
            fun Line(emoji: String, title: String, hint: String, onClick: () -> Unit) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).clickable { onClick() }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(emoji, fontSize = 26.sp, modifier = Modifier.width(44.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(hint, fontSize = 12.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // On the road first: what is bought, found or filled up between two towns
            Line("🛒", "Купил в дороге", "Магазин, кафе, угостили, нашёл. Что съел на месте, сразу уйдёт в дневник.", onBought)
            Line("🚰", "Набрал воды", "Родник, колонка, кран: без цены.", onWater)
            Line("✏️", "Новая вещь из дома", "Название, сколько кладу, вес. Знакомые вещи подскажу сам.", onNew)
            Line("🎒", "Из готового набора", "Списки для похода, велосипеда и мотоцикла: бери по одной или группой.", onKit)
            if (twoLayouts) Line("⇄", "Из другой раскладки", "Та же вещь будет в обеих, с общим запасом.", onTwin)
        }
    }
}

/** Equipment as one compact strip of body zones; each zone holds layers. A thing dropped on the card finds its zone. */
@Composable
private fun HeroDoll(state: AppState, drag: DragCtl, onTap: (Item) -> Unit) {
    // Held over the hero's bar among the targets: the bar itself shows it, the card under the targets stays as it is
    val onCard = drag.overDoll() && !drag.overWear()
    val hover = if (onCard) Zone.of(drag.overSlot()) else null
    val on = state.items.filter { it.equipped }
    // Things that an older version let into a wrong slot move to their own
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        val prefs = ctx.getSharedPreferences("doll", android.content.Context.MODE_PRIVATE)
        if (!prefs.getBoolean("slots_fixed2", false)) {
            prefs.edit().putBoolean("slots_fixed2", true).apply()
            state.items.forEach { i ->
                val allowed = wearKind(i)
                val right = guessSlot(i)?.takeIf { it in allowed } ?: i.slot?.takeIf { it in allowed }
                when {
                    i.equipped && right == null -> state.unequip(i)
                    i.equipped && right != i.slot -> state.equip(i, right!!)
                    !i.equipped && right != i.slot -> state.saveItem(i.copy(slot = right))
                }
            }
        }
    }
    val all = onCard
    val prefsDoll = remember { ctx.getSharedPreferences("doll", android.content.Context.MODE_PRIVATE) }
    var full by remember { mutableStateOf(prefsDoll.getBoolean("full", false)) }
    fun fold() { full = !full; prefsDoll.edit().putBoolean("full", full).apply() }
    if (!full) {
        // Folded: everything worn in one line; a thing can be dropped here just as well
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp).onGloballyPositioned { drag.doll = it.boundsInRoot() }
                .clip(RoundedCornerShape(12.dp)).background(if (all) Color(0xFFC5CAE9) else MaterialTheme.colorScheme.surfaceVariant)
                .border(if (all) 3.dp else 0.dp, if (all) Color(0xFF3949AB) else Color.Transparent, RoundedCornerShape(12.dp))
                .clickable { fold() }.height(44.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(Hero.avatar, fontSize = 20.sp)
            if (on.isEmpty()) Text("Перетащи сюда одежду, чтобы надеть", fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            else Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Zone.entries.flatMap { it.layers(on) }.forEach { item ->
                    Column(
                        Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .clickable { onTap(item) }.padding(horizontal = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(item.emoji, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 1)
                        StateBar(state.condition(item), state.ceiling(item), Modifier.fillMaxWidth())
                    }
                }
            }
            androidx.compose.material3.Text("▾", fontSize = 16.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
        return
    }
    Card(Modifier.fillMaxWidth().padding(top = 8.dp).onGloballyPositioned { drag.doll = it.boundsInRoot() }
        .border(if (all) 3.dp else 0.dp, if (all) Color(0xFF3949AB) else Color.Transparent, RoundedCornerShape(12.dp))) {
        Column(Modifier.padding(8.dp)) {
            val worn = on.filter { it.slot != EquipSlot.BIKE }
            androidx.compose.material3.Text("▴", fontSize = 16.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().clickable { fold() }.padding(horizontal = 4.dp))
            Text("Экипировка · брось вещь сюда, встанет сама · слои слева направо, тап по значку — снять" +
                (if (worn.isNotEmpty()) " · 🛡 ${worn.map { state.condition(it) }.average().toInt()} %" else ""),
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val ink = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                Box(Modifier.size(66.dp, 150.dp)) {
                    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                        val h = size.height; val cx = size.width / 2
                        val round = androidx.compose.ui.graphics.StrokeCap.Round
                        for (sgn in listOf(-1f, 1f)) {
                            drawLine(ink, Offset(cx + sgn * 0.055f * h, 0.53f * h), Offset(cx + sgn * 0.075f * h, 0.92f * h), 0.075f * h, round)
                            drawLine(ink, Offset(cx + sgn * 0.12f * h, 0.26f * h), Offset(cx + sgn * 0.17f * h, 0.52f * h), 0.055f * h, round)
                        }
                        drawRoundRect(ink, Offset(cx - 0.11f * h, 0.215f * h), androidx.compose.ui.geometry.Size(0.22f * h, 0.33f * h),
                            androidx.compose.ui.geometry.CornerRadius(0.05f * h))
                        drawCircle(ink, 0.085f * h, Offset(cx, 0.115f * h))
                    }
                    Text(Hero.avatar, fontSize = 18.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp))
                }
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Zone.entries.forEach { z ->
                        val layers = z.layers(on)
                        val hot = hover == z
                        Row(
                            Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(7.dp))
                                .background(if (hot) Color(0xFFC5CAE9) else Color.Transparent)
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(z.label, fontSize = 10.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(42.dp))
                            if (layers.isEmpty()) Text(z.emoji, fontSize = 14.sp, modifier = Modifier.alpha(0.25f))
                            // From the skin outwards, left to right
                            layers.forEach { item ->
                                val c = state.condition(item)
                                Column(
                                    Modifier.size(30.dp, 24.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.surface)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(7.dp))
                                        .clickable { onTap(item) }.padding(horizontal = 3.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(item.emoji, fontSize = 13.sp, lineHeight = 15.sp, maxLines = 1)
                                    StateBar(c, state.ceiling(item), Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DropZone(emoji: String, label: String, hover: Boolean, active: Boolean, color: Color, modifier: Modifier) {
    val bg = when {
        hover -> color.copy(alpha = 0.45f)
        active -> color.copy(alpha = 0.18f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    // Sign above the words: four zones fit in a row without cutting the words
    Column(
        modifier.height(76.dp).clip(RoundedCornerShape(16.dp)).background(bg)
            .border(if (hover) 3.dp else 1.dp, color.copy(alpha = if (active) 1f else 0.4f), RoundedCornerShape(16.dp))
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(emoji, fontSize = if (hover) 26.sp else 22.sp, lineHeight = 28.sp)
        Text(label, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, textAlign = TextAlign.Center,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** An inventory slot, like in a game. Long-press and drag it: onto an action, onto the hero, or next to another thing. */
@Composable
private fun Slot(width: androidx.compose.ui.unit.Dp, item: Item, name: String, tile: Pair<String, String>?, spoil: Int, worn: Int, qty: Double, cond: Int, cap: Int, left: Int?, expiry: String?,
                 picked: Boolean, badge: String?, badgeColor: Color, dragging: Boolean, drag: DragCtl, onDrop: () -> Unit, onClick: () -> Unit) {
    val empty = qty <= 0.0001
    val where = remember { mutableStateOf(Offset.Zero) }
    val dropNow by rememberUpdatedState(onDrop)
    val current by rememberUpdatedState(item)
    // Another thing of the same category is held over this cell: a bar shows on which side it will land
    val over = drag.item != null && drag.item?.cat == item.cat && drag.over() == null && drag.overItem() == item.id
    val after = over && (drag.cells[item.id]?.let { drag.pos.x > it.center.x } ?: false)
    val mark = MaterialTheme.colorScheme.primary
    // A cell that goes away while it is held (its row was laid out anew) lets go of the thing, or the drop zones would stay
    DisposableEffect(item.id) { onDispose { drag.cells.remove(item.id); if (drag.item?.id == item.id) drag.item = null } }
    // A thing that has gone bad or is worn carries it in its name: two short lines instead of one
    val shabby = !empty && (spoil > 0 || worn > 0)
    Box {
    Column(
        Modifier.size(width, 62.dp)
            .onGloballyPositioned { where.value = it.positionInRoot(); drag.cells[item.id] = it.boundsInRoot() }
            .pointerInput(item.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { p -> drag.item = current; drag.pos = where.value + p },
                    // Absolute finger position: stays right while the list scrolls under the finger
                    onDrag = { change, _ -> change.consume(); drag.pos = where.value + change.position },
                    onDragEnd = { dropNow() },
                    onDragCancel = { drag.item = null },
                )
            }
            .drawWithContent {
                drawContent()
                if (over) {
                    val w = 5.dp.toPx()
                    drawRoundRect(mark, Offset(if (after) size.width - w else 0f, 0f), androidx.compose.ui.geometry.Size(w, size.height),
                        androidx.compose.ui.geometry.CornerRadius(w / 2))
                }
            }
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    dragging -> MaterialTheme.colorScheme.secondaryContainer
                    empty -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            )
            .border(
                if (picked) 3.dp else if (item.equipped) 2.dp else 1.dp,
                when {
                    picked -> MaterialTheme.colorScheme.primary
                    expiry != null && !empty -> MaterialTheme.colorScheme.error
                    item.equipped -> Color(0xFF3949AB)
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
                RoundedCornerShape(8.dp),
            )
            .clickable { onClick() }.padding(horizontal = 2.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ThingIcon(item.emoji, item.cat, if (empty) 0 else spoil, if (empty) 0 else worn, 20.sp, Modifier.alpha(if (dragging) 0.3f else if (empty) 0.45f else 1f),
            lineHeight = if (shabby) 22.sp else 24.sp)
        val ink = if (spoil >= 2 || worn >= 2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        if (shabby && tile != null) {
            // The word of the state on its own line, the name under it: neither pushes the other out of the cell
            // «Заплесневелый» is the longest of them: narrow letters keep the whole word inside the cell
            val long = tile.first.length > 11
            androidx.compose.material3.Text(tile.first, fontSize = if (long) 7.5.sp else if (tile.first.length > 9) 8.sp else 9.sp, lineHeight = 10.sp, maxLines = 1, softWrap = false,
                fontFamily = if (long) narrowLetters else null,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = ink, fontWeight = FontWeight.Medium)
            androidx.compose.material3.Text(tile.second, fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1, softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = ink)
        } else if (shabby) androidx.compose.material3.Text(name, fontSize = 9.sp, lineHeight = 10.sp, maxLines = 2, textAlign = TextAlign.Center,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = ink)
        else Text(item.name, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.alpha(if (empty) 0.6f else 1f))
        if (item.consumable) {
            // Blue frame = on the hero, red frame = expiring
            Text(if (empty) "нет" else qtyText(qty, item.unit), fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold,
                color = if (empty) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            // Food that spoils shows freshness; the rest shows how much is left of what was taken along
            if (!empty) {
                if (item.freshLife != null) StateBar(cond, cond, Modifier.padding(top = 1.dp).fillMaxWidth(0.8f))
                else if (left != null) StateBar(left, left, Modifier.padding(top = 1.dp).fillMaxWidth(0.8f))
            }
        } else if (empty) {
            // Gear that is written down but is not in the bag any more
            Text("нет", fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
        } else {
            // How many there are, and the charge of electronics
            val line = listOfNotNull(
                // Same icon, same cell: a broken thing is only marked
                if (cond < 5) "сломано" else null,
                if (qty > 1.0001) "×" + Money.fmt(Math.round(qty * 100) / 100.0) else null,
                if (item.cat == ItemCat.ELECTRONICS) "$cond %" else null,
            ).joinToString(" ")
            if (line.isNotEmpty()) Text(line, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold,
                color = if (cond < 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            StateBar(cond, cap, Modifier.padding(top = if (line.isEmpty()) 3.dp else 1.dp).fillMaxWidth(0.8f))
        }
    }
    // What the stop being marked takes from the thing or adds to it
    if (badge != null) androidx.compose.material3.Text(badge, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1,
        modifier = Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(7.dp)).background(badgeColor).padding(horizontal = 4.dp, vertical = 1.dp))
    }
}

/** How finely an amount is changed by the slider and by − and ＋: a piece, a sip, a handful. */
internal fun stepOf(unit: String, top: Double): Double = when (unit) {
    "мл" -> if (top <= 300) 10.0 else 50.0
    "г" -> if (top <= 100) 5.0 else if (top > 2000) 50.0 else 10.0
    "л", "кг" -> if (top <= 1) 0.05 else 0.1
    else -> 1.0
}

internal fun snapTo(v: Double, step: Double) = Math.round(Math.round(v / step) * step * 1000) / 1000.0

@Composable
internal fun RoundStep(sign: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (enabled) 1f else 0.4f))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(sign, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = if (enabled) 1f else 0.4f)) }
}

/**
 * «Сколько осталось»: one slider from nothing to a full stock, with − and ＋ at its ends for an exact step.
 * [grow] lets ＋ go past the full stock (more was put in).
 */
@Composable
internal fun AmountSlider(value: Double, top: Double, step: Double, grow: Boolean, modifier: Modifier = Modifier, onChange: (Double) -> Unit) {
    val end = maxOf(top, step)
    val marks = Math.round(end / step).toInt()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        RoundStep("−", value > 0.0001) { onChange(snapTo((value - step).coerceAtLeast(0.0), step)) }
        Slider(
            value = value.toFloat().coerceIn(0f, end.toFloat()),
            onValueChange = { onChange(snapTo(it.toDouble(), step).coerceIn(0.0, end)) },
            valueRange = 0f..end.toFloat(),
            // Few pieces: the slider clicks from one to the next
            steps = if (marks in 2..12) marks - 1 else 0,
            modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
        )
        RoundStep("＋", grow || value < end - 0.0001) { onChange(snapTo(value + step, step)) }
    }
}

/** A consumable in its card: how much is left, eaten and packed with the same slider. */
@Composable
private fun AmountBlock(state: AppState, item: Item, onBuy: (Double) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val have = state.carried(listOf(item))
    val full = maxOf(state.fullOf(item) ?: 0.0, have)
    var top by remember(item.id) { mutableStateOf(maxOf(full, stepOf(item.unit, full))) }
    val step = stepOf(item.unit, top)
    var v by remember(item.id, have) { mutableStateOf(have) }
    val diff = v - have
    val same = kotlin.math.abs(diff) < 0.0001
    fun done(text: String, u: Undo?, sound: Sfx.Kind) { Sfx.play(sound); state.say(text, u); onClose() }
    fun eat(n: Double) { scope.launch { val u = state.take(item, n); done(tookText(item, n, have - n), u, Sfx.taken(listOf(item))) } }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            when {
                !same -> "Станет ${qtyText(v, item.unit)}, сейчас ${qtyText(have, item.unit)}"
                have <= 0.0001 -> "Закончилось"
                have >= full - 0.0001 -> "В рюкзаке ${qtyText(have, item.unit)}"
                else -> "Осталось ${qtyText(have, item.unit)} из ${qtyText(full, item.unit)}"
            },
            fontWeight = FontWeight.Bold, fontSize = 16.sp,
        )
        AmountSlider(v, top, step, grow = true, modifier = Modifier.fillMaxWidth()) { v = it; if (it > top) top = it }
        when {
            diff < -0.0001 -> {
                Button(
                    onClick = { eat(-diff) }, modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White),
                ) { Text("😋 ${takeVerb(item.cat)} ${qtyText(-diff, item.unit)}", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                Kcal.per(item)?.takeIf { item.cat == ItemCat.FOOD || item.cat == ItemCat.WATER }?.let {
                    Text("≈ ${(it * -diff).toInt()} ккал — запишу в дневник", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = {
                    scope.launch { val u = state.pack(item, v); done("🎒 ${item.emoji} ${item.name}: беру ${qtyText(v, item.unit)}", u, Sfx.Kind.EQUIP) }
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(when (item.cat) {
                        ItemCat.FOOD -> "Не ел: просто беру с собой ${qtyText(v, item.unit)}"
                        ItemCat.WATER -> "Не пил: просто беру с собой ${qtyText(v, item.unit)}"
                        else -> "Не тратил: просто беру с собой ${qtyText(v, item.unit)}"
                    }, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
            }
            diff > 0.0001 -> {
                Button(
                    onClick = { scope.launch { val u = state.pack(item, v); done("🎒 ${item.emoji} ${item.name}: теперь ${qtyText(v, item.unit)}", u, Sfx.Kind.ADD) } },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("🎒 Положил ещё ${qtyText(diff, item.unit)}", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                TextButton(onClick = { onBuy(diff) }, modifier = Modifier.fillMaxWidth()) { Text("🛒 Купил в дороге: записать цену", fontSize = 14.sp) }
            }
            have > 0.0001 -> {
                // One touch: the usual helpings, done at once and taken back from the message at the top
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    portions(item.unit).filter { it < have - 0.0001 }.take(3).forEach { p ->
                        Button(onClick = { eat(p) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White)) {
                            Text("${takeVerb(item.cat)} ${qtyText(p, item.unit)}", fontSize = 14.sp, maxLines = 1)
                        }
                    }
                    OutlinedButton(onClick = { eat(have) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
                        Text(if (item.cat == ItemCat.WATER) "Выпил всё" else if (item.cat == ItemCat.FOOD) "Съел всё" else "Использовал всё", fontSize = 14.sp, maxLines = 1)
                    }
                }
                Text("Или сдвинь ползунок туда, сколько осталось.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> Text("Положил ещё? Сдвинь ползунок вправо или нажми ＋.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Gear and clothes in their card: how many of the thing this layout takes. */
@Composable
private fun CountBlock(state: AppState, item: Item) {
    val scope = rememberCoroutineScope()
    val group = state.pieces(item)
    val have = state.carried(group)
    val total = state.stock().let { st -> group.sumOf { st[it.id] ?: 0.0 } }
    val worn = group.count { it.equipped }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Беру с собой", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            val notes = listOfNotNull(
                if (total > have + 0.0001) "всего есть ${qtyText(total, item.unit)}" else null,
                if (worn > 0) "надето: $worn" else null,
            )
            if (notes.isNotEmpty()) androidx.compose.material3.Text(notes.joinToString(" · ") { Lang.tr(it) }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        RoundStep("−", have > worn + 0.0001) { scope.launch { state.pack(item, (have - 1).coerceAtLeast(0.0)) } }
        androidx.compose.material3.Text(Money.fmt(Math.round(have * 100) / 100.0), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        RoundStep("＋", true) { scope.launch { state.pack(item, have + 1); Sfx.play(Sfx.Kind.ADD) } }
    }
}

@Composable
private fun ItemSheet(state: AppState, item: Item, qty: Double, onEdit: () -> Unit, onAction: (BagMode) -> Unit, onBuy: (Double) -> Unit,
                      onSection: (ItemCat) -> Unit, onPick: (Item) -> Unit, onCraft: (Triple<Recipe, Item, Item>) -> Unit, onRemove: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var condition by remember(item.id) { mutableFloatStateOf(state.ceiling(item).toFloat()) }
    var why by remember(item.id) { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThingIcon(item.emoji, item.cat, state.spoilStage(item), state.wornStage(item), 40.sp, Modifier.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    androidx.compose.material3.Text(state.shownName(item), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    // The section is a choice: a touch moves the thing to another one
                    Box {
                        var menu by remember { mutableStateOf(false) }
                        Text("${item.cat.emoji} ${item.cat.label} ▾", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { menu = true }.padding(vertical = 3.dp))
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            ItemCat.entries.forEach { c ->
                                DropdownMenuItem(text = { Text((if (c == item.cat) "✓ " else "") + "${c.emoji} ${c.label}") }, onClick = { menu = false; if (c != item.cat) onSection(c) })
                            }
                        }
                    }
                    val facts = buildList {
                        // A number nobody gave is the app's guess: marked, and «Изменить» takes the real one
                        Kcal.per(item)?.takeIf { it > 0 || item.kcalPer != null }?.let {
                            add((if (item.kcalPer == null) "≈" else "") + "${Money.fmt(Math.round(it * 100) / 100.0)} ${Lang.tr("ккал")}/${Lang.tr(item.unit)}")
                        }
                        item.weightG?.let { add("${Money.fmt(it)} ${Lang.tr("г")}/${Lang.tr(item.unit)}") }
                        state.expiryNote(item)?.let { add("⏳ " + Lang.tr(it)) }
                        item.expires?.let { add(Lang.tr("годно до ${Fmt.date(Fmt.day(it))}")) }
                    }
                    if (facts.isNotEmpty()) androidx.compose.material3.Text(facts.joinToString(" · "), fontSize = 13.sp)
                }
                TextButton(onClick = onEdit) { Text("Изменить") }
            }
            // The amount comes first: it is what the card is opened for most often
            if (item.consumable) AmountBlock(state, item, onBuy, onClose) else CountBlock(state, item)

            // State: what care brings back and what is gone for good
            val fresh = state.freshness(item)
            if (fresh != null || !item.consumable) {
                val cond = state.condition(item)
                val cap = state.ceiling(item)
                Text("Состояние $cond %" + if (state.broken(item)) " · сломано: постирай, почини или выбрось" else "", fontWeight = FontWeight.Medium, color = conditionColor(cond))
                StateBar(cond, cap, Modifier.fillMaxWidth())
                if (fresh != null && item.cat == ItemCat.CLOTHES) {
                    Text("Чистота ${(fresh * 100).toInt()} % · ресурс $cap %. Стирка возвращает чистоту, износ остаётся.", fontSize = 12.sp)
                    if (fresh < 0.999) OutlinedButton(onClick = { scope.launch { state.wash(item); Sfx.play(Sfx.Kind.WASH); state.message = "🧼 Постирал: ${item.name}"; onClose() } },
                        modifier = Modifier.fillMaxWidth()) { Text("🧼 Постирал") }
                } else if (fresh != null) {
                    Text("Свежесть ${(fresh * 100).toInt()} %. Портится со временем, в жару быстрее. Новая покупка освежает запас.", fontSize = 12.sp)
                }
            }
            // Wear and equipment
            if (item.equipped) {
                OutlinedButton(onClick = { scope.launch { state.unequip(item); Sfx.play(Sfx.Kind.LOSE); onClose() } }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (item.slot == EquipSlot.BIKE) "🔧 Снять с велосипеда" else "🎒 Снять и убрать в рюкзак")
                }
            } else if (wearKind(item).isNotEmpty() && qty > 0.0001) {
                Text(if (item.cat == ItemCat.CLOTHES) "Надеть на героя:" else "Поставить:", fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    wearKind(item).forEach { sl ->
                        FilterChip(selected = item.slot == sl, onClick = {
                            scope.launch {
                                val def = if (item.wearMode == WearMode.NONE && item.life == null) defaultWear(item, sl) else null
                                state.equip(if (def != null) item.copy(wearMode = def.first, life = def.second) else item, sl)
                                Sfx.play(Sfx.Kind.EQUIP)
                                onClose()
                            }
                        }, label = { Text("${sl.emoji} ${sl.label}") })
                    }
                }
            }
            // What else can be done with the thing: short names, one row
            val tight = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { onAction(BagMode.LOSE) }, enabled = qty > 0.0001, modifier = Modifier.weight(1f), contentPadding = tight) {
                    Text("🗑 Выбросить", fontSize = 13.sp, maxLines = 1)
                }
                if (Party.mates.isNotEmpty()) {
                    OutlinedButton(onClick = { onAction(BagMode.GIVE) }, enabled = qty > 0.0001, modifier = Modifier.weight(1f), contentPadding = tight) {
                        Text("🤝 Передать", fontSize = 13.sp, maxLines = 1)
                    }
                }
                OutlinedButton(onClick = { onAction(BagMode.DROP) }, enabled = qty > 0.0001, modifier = Modifier.weight(1f), contentPadding = tight) {
                    Text("📍 На землю", fontSize = 13.sp, maxLines = 1)
                }
            }
            // Mixing: only what really makes something with this thing
            val mixes = remember(item.id, state.version) {
                val st = state.stock()
                state.looseStacks().filter { it.id != item.id && (st[it.id] ?: 0.0) > 0.0001 }.mapNotNull { Crafting.find(item, it) }
            }
            if (mixes.isNotEmpty() && qty > 0.0001) {
                Text("⚒ Смешать:", fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    mixes.forEach { m ->
                        val other = if (m.second.id == item.id) m.third else m.second
                        AssistChip(onClick = { onCraft(m) }, label = { Text("＋ ${other.emoji} ${other.name}", fontSize = 13.sp) })
                    }
                }
            }

            TextButton(onClick = { more = !more }) { Text(if (more) "Подробнее ▴" else "Подробнее: история, состояние вручную ▾") }
            if (more) {
                // Every piece of a stack has its own state; a tap opens that piece
                val pieces = state.pieces(item)
                if (pieces.size > 1) {
                    val st = state.stock()
                    Text("Все штуки (нажми, чтобы открыть):", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    pieces.sortedByDescending { state.condition(it) }.forEach { p ->
                        val n = st[p.id] ?: 0.0
                        Row(Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text((if (p.id == item.id) "▶ " else "") + (if (p.equipped) "надета" else "в рюкзаке ×" + Money.fmt(n)),
                                fontSize = 12.sp, modifier = Modifier.width(120.dp))
                            StateBar(state.condition(p), state.ceiling(p), Modifier.weight(1f))
                            Text("${state.condition(p)} %", fontSize = 12.sp, modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        }
                    }
                }
                val life = item.life
                if (item.wearMode != WearMode.NONE && life != null) {
                    val used = if (item.wearMode == WearMode.HOURS) state.hoursWorn(item) else state.kmRidden(item)
                    Text("Износ ${item.wearMode.label.lowercase()}: ${used.toInt()} из ${life.toInt()} ${item.wearMode.unit} · ресурс ${state.ceiling(item)} %",
                        fontSize = 13.sp)
                }
                if (!item.consumable) {
                    HorizontalDivider()
                    Text((if (item.cat == ItemCat.ELECTRONICS) "Заряд или ресурс вручную" else "Ресурс вручную (починил, порвал)") + ": ${condition.toInt()} %", fontWeight = FontWeight.Medium)
                    Slider(value = condition, onValueChange = { condition = it }, valueRange = 0f..100f, steps = if (item.cat == ItemCat.ELECTRONICS) 99 else 19)
                    OutlinedTextField(value = why, onValueChange = { why = it }, label = { Text("Что случилось (дырка, порвалось…)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { scope.launch { state.wear(item, condition.toInt(), why.trim()); onClose() } }) { Text("Сохранить состояние") }
                    Text("Заменил на новый: «🗑 Выбросить», потом добавь новую через «＋».", fontSize = 12.sp)
                }
                val history = state.moves.filter { it.itemId == item.id }.sortedByDescending { it.time }.take(30)
                if (history.isNotEmpty()) {
                    HorizontalDivider()
                    Text("История", fontWeight = FontWeight.Medium)
                    history.forEach { m ->
                        val what = when (m.kind) {
                            "buy" -> "🛒 купил +"; "add" -> "🎒 положил +"; "use" -> "😋 потратил −"; "lose" -> "🗑 убрал −"; "give" -> "🤝 передал −"; "drop" -> "📍 оставил −"; "fix" -> "📊 поправил в Excel −"; "craft" -> if (m.delta >= 0) "⚒ скрафтил +" else "⚒ в крафт −"; else -> "🔧 "
                        }
                        val amountText = if (m.kind == "wear") "" else qtyText(kotlin.math.abs(m.delta), item.unit)
                        Text("${Fmt.dateTime(m.time)}  $what$amountText" + (if (m.note.isNotBlank()) " · ${m.note}" else ""), fontSize = 13.sp)
                    }
                }
            }
            TextButton(onClick = onRemove) {
                Text("Убрать из этой раскладки", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

internal val bagUnits = listOf("шт", "г", "кг", "мл", "л", "пачка", "порция", "пара")

@Composable
internal fun ItemEditor(state: AppState, initial: Item, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val isNew = initial.id == 0L
    var name by remember { mutableStateOf(initial.name) }
    var cat by remember { mutableStateOf(initial.cat) }
    // Used up (gas, a roll of paper) or kept (a mug): asked only where the section holds both kinds
    var uses by remember { mutableStateOf(initial.consumable) }
    var emoji by remember { mutableStateOf(initial.emoji) }
    var unit by remember { mutableStateOf(initial.unit) }
    var kcal by remember { mutableStateOf(initial.kcalPer?.let { Money.fmt(it) } ?: "") }
    var weight by remember { mutableStateOf(initial.weightG?.let { Money.fmt(it) } ?: "") }
    var startQty by remember { mutableStateOf(if (isNew) "1" else "") }
    var slot by remember { mutableStateOf(initial.slot) }
    var wearMode by remember { mutableStateOf(initial.wearMode) }
    var life by remember { mutableStateOf(initial.life?.let { Money.fmt(it) } ?: "") }
    // Shown in hours of wearing for clothes and in days for food
    var fresh by remember { mutableStateOf(initial.freshLife?.let { Money.fmt(if (initial.cat == ItemCat.CLOTHES) it else it / 24) } ?: "") }
    val dateF = remember { java.time.format.DateTimeFormatter.ofPattern("d.M.yyyy") }
    var expires by remember { mutableStateOf(initial.expires?.let { Fmt.day(it).format(dateF) } ?: "") }
    val expiresMs = runCatching {
        java.time.LocalDate.parse(expires.trim(), dateF).atTime(23, 59).atZone(Fmt.zone).toInstant().toEpochMilli()
    }.getOrNull()

    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun fill(t: Item) {
        name = t.name; emoji = t.emoji; cat = t.cat; unit = t.unit; uses = t.consumable
        kcal = t.kcalPer?.let { Money.fmt(it) } ?: ""
        weight = t.weightG?.let { Money.fmt(it) } ?: ""
        slot = t.slot; wearMode = t.wearMode; life = t.life?.let { Money.fmt(it) } ?: ""
        fresh = t.freshLife?.let { Money.fmt(if (t.cat == ItemCat.CLOTHES) it else it / 24) } ?: ""
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (isNew) "Новая вещь" else "Вещь") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = name, onValueChange = { v ->
                    name = v
                    // A known name brings its icon and category while they are still untouched
                    if (isNew) {
                        // A thing the user described before comes back with everything they set, the weight too
                        val mine = Catalog.learned[v.trim().lowercase()]
                        if (mine != null) fill(mine.copy(name = v))
                        else Catalog.find(v)?.let { p ->
                            if (emoji == cat.emoji) { emoji = p.emoji; if (unit == cat.defaultUnit) unit = p.unit; cat = Sections.of(p.name, p.cat); uses = p.cat.consumable }
                        }
                    }
                }, label = { Text("Название") }, singleLine = true)
                if (isNew) {
                    val have = remember(state.version) { state.items.map { it.name.lowercase() }.toSet() }
                    val tips = Catalog.suggest(name, cat, have)
                    if (tips.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        tips.forEach { p ->
                            AssistChip(onClick = {
                                fill(Catalog.item(p))
                            }, label = { Text("${p.emoji} ${p.name}", fontSize = 12.sp) })
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ItemCat.entries.forEach { c ->
                        FilterChip(selected = cat == c, onClick = {
                            if (emoji == cat.emoji) emoji = c.emoji
                            if (unit == cat.defaultUnit) unit = c.defaultUnit
                            if (!c.mixed) uses = c.consumable
                            cat = c
                        }, label = { Text("${c.emoji} ${c.label}", fontSize = 12.sp) })
                    }
                }
                if (cat.mixed) {
                    Text("Что это:", fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = !uses, onClick = { uses = false }, label = { Text("🧰 Вещь: служит долго", fontSize = 12.sp) })
                        FilterChip(selected = uses, onClick = { uses = true }, label = { Text("♻️ Расходник: тратится", fontSize = 12.sp) })
                    }
                }
                OutlinedTextField(value = emoji, onValueChange = { emoji = it.take(4) }, label = { Text("Значок (эмодзи)") },
                    singleLine = true, modifier = Modifier.width(140.dp))
                Text("Единица:", fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    bagUnits.forEach { u ->
                        FilterChip(selected = unit == u, onClick = {
                            // Calories are per one unit: 4.5 kcal per gram is not 4.5 kcal per pack
                            val k = kcal.replace(',', '.').toDoubleOrNull()
                            val w = weight.replace(',', '.').toDoubleOrNull()
                            val small = setOf("г", "мл"); val big = setOf("кг", "л")
                            if (k != null && u != unit) {
                                val piece = unit !in small && unit !in big
                                val next = when {
                                    unit in small && u in small || unit in big && u in big || piece && u !in small && u !in big -> k
                                    unit in small && u in big -> k * 1000
                                    unit in big && u in small -> k / 1000
                                    unit in small -> w?.let { k * it }
                                    unit in big -> w?.let { k * it / 1000 }
                                    u in small -> w?.takeIf { it > 0 }?.let { k / it }
                                    else -> w?.takeIf { it > 0 }?.let { k / it * 1000 }
                                }
                                kcal = next?.let { Money.fmt(Math.round(it * 100) / 100.0) } ?: ""
                            }
                            unit = u
                        }, label = { Text(u) })
                    }
                }
                if (cat == ItemCat.FOOD || cat == ItemCat.WATER) {
                    OutlinedTextField(value = kcal, onValueChange = { v -> kcal = v.filter { it.isDigit() || it == '.' || it == ',' } },
                        label = { Text("Ккал в 1 $unit") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    if (cat == ItemCat.FOOD && kcal.isBlank() && name.isNotBlank()) {
                        val guess = Kcal.guessPer(name, unit, weight.replace(',', '.').toDoubleOrNull())
                        if (guess > 0) Text("Пусто: считаю примерно ${Money.fmt(Math.round(guess * 100) / 100.0)} ккал в 1 $unit", fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedTextField(value = weight, onValueChange = { v -> weight = v.filter { it.isDigit() || it == '.' || it == ',' } },
                    label = { Text("Вес 1 $unit, г (необязательно)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (uses) {
                    OutlinedTextField(value = expires, onValueChange = { expires = it.take(10) },
                        label = { Text("Годно до (д.м.гггг), если важно") }, singleLine = true,
                        isError = expires.isNotBlank() && expiresMs == null)
                }
                if (cat == ItemCat.CLOTHES) {
                    // The name can be anything, so the place on the body is chosen here; a known name pre-selects it
                    val shown = slot?.takeIf { it != EquipSlot.BIKE } ?: guessSlot(Item(name = name, emoji = emoji, cat = cat))?.takeIf { it != EquipSlot.BIKE }
                    Text("Куда надевается:", fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        bodySlots.forEach { sl ->
                            FilterChip(selected = shown == sl, onClick = {
                                slot = sl
                                if (wearMode == WearMode.NONE && life.isBlank()) {
                                    defaultWear(Item(name = name), sl)?.let { (m, l) -> wearMode = m; life = Money.fmt(l) }
                                }
                                if (fresh.isBlank()) fresh = defaultFresh(sl)?.let { Money.fmt(it) } ?: ""
                            }, label = { Text("${sl.emoji} ${sl.label}", fontSize = 12.sp) })
                        }
                    }
                }
                if (cat == ItemCat.CLOTHES || cat == ItemCat.FOOD || cat == ItemCat.WATER) {
                    OutlinedTextField(value = fresh, onValueChange = { v -> fresh = v.filter { it.isDigit() || it == '.' || it == ',' } },
                        label = { Text(if (cat == ItemCat.CLOTHES) "Пачкается за, часов ношения" else "Портится за, дней без холодильника") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Text(
                        if (cat == ItemCat.CLOTHES) "Пусто: не пачкается. Стирка возвращает чистоту полностью. Носки ≈ 16 ч, футболка ≈ 24 ч."
                        else "Пусто: не портится (крупы, консервы). Считается при 20 °C, в жару идёт быстрее. Хлеб ≈ 4 дня, сыр ≈ 4, молоко ≈ 1.",
                        fontSize = 12.sp,
                    )
                }
                if (cat == ItemCat.CLOTHES || cat == ItemCat.BIKE || cat == ItemCat.SUPPLY || cat == ItemCat.GEAR || cat == ItemCat.KITCHEN || cat == ItemCat.SLEEP) {
                    Text("Изнашивается само:", fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        WearMode.entries.forEach { m ->
                            FilterChip(selected = wearMode == m, onClick = { wearMode = m }, label = { Text(m.label, fontSize = 12.sp) })
                        }
                    }
                    if (wearMode != WearMode.NONE) {
                        OutlinedTextField(value = life, onValueChange = { v -> life = v.filter { it.isDigit() || it == '.' || it == ',' } },
                            label = { Text(if (wearMode == WearMode.HOURS) "Хватает на, часов ношения" else "Хватает на, км") },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        Text(
                            if (wearMode == WearMode.HOURS) "Считается, пока вещь надета на героя."
                            else "Считаются км записанного трека, пока вещь надета или стоит на велосипеде. Носки ≈ 1000 км, смазка ≈ 250 км, цепь ≈ 3000 км, колодки ≈ 1500 км.",
                            fontSize = 12.sp,
                        )
                    }
                }
                if (isNew) {
                    OutlinedTextField(value = startQty, onValueChange = { v -> startQty = v.filter { it.isDigit() || it == '.' || it == ',' } },
                        label = { Text("Сколько кладу сейчас, $unit") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isBlank()) return@TextButton
                scope.launch {
                    val item = initial.copy(
                        name = name.trim(), cat = cat, emoji = emoji.ifBlank { cat.emoji }, unit = unit, consumable = if (cat.mixed) uses else cat.consumable,
                        kcalPer = kcal.replace(',', '.').toDoubleOrNull(),
                        weightG = weight.replace(',', '.').toDoubleOrNull(),
                        slot = when (cat) {
                            ItemCat.CLOTHES -> slot?.takeIf { it != EquipSlot.BIKE } ?: guessSlot(Item(name = name, emoji = emoji, cat = cat))?.takeIf { it != EquipSlot.BIKE }
                            ItemCat.BIKE -> EquipSlot.BIKE
                            else -> slot?.takeIf { it == EquipSlot.BIKE }
                        },
                        wearMode = wearMode,
                        life = life.replace(',', '.').toDoubleOrNull()?.takeIf { wearMode != WearMode.NONE },
                        expires = expiresMs,
                        freshLife = fresh.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }?.let {
                            when (cat) { ItemCat.CLOTHES -> it; ItemCat.FOOD, ItemCat.WATER -> it * 24; else -> null }
                        },
                        freshAt = initial.freshAt ?: System.currentTimeMillis(),
                    )
                    val id = state.saveItem(item)
                    Catalog.learn(ctx, item)
                    val q = startQty.replace(',', '.').toDoubleOrNull()
                    if (isNew && q != null && q > 0) state.putIn(item.copy(id = id), q, null, state.lastCurrency, "")
                    onClose()
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

/** Adds a thing of a kit to the bag, with what it needs from the same kit. Returns the names that came along. */
private suspend fun takeFromKit(state: AppState, p: Preset, qty: Double, kit: List<KitItem>): List<String> {
    suspend fun take(x: Preset, q: Double): Boolean {
        if (state.items.any { it.name.equals(x.name, true) }) return false
        val item = Catalog.item(x)
        val id = state.saveItem(item)
        // The owner once described this thing in another unit (tea in ml, the kit counts tea bags): the kit's number
        // does not fit it, a usual helping does
        val n = if (item.unit == x.unit) q else portions(item.unit).let { it[if (item.unit == "г" || item.unit == "мл") 1 else 0] }
        state.putIn(item.copy(id = id), n, null, state.lastCurrency, "")
        return true
    }
    take(p, qty)
    val extra = Catalog.needs[p.name].orEmpty().mapNotNull { names -> names.firstNotNullOfOrNull { n -> kit.firstOrNull { it.preset.name == n } } }
    return extra.filter { take(it.preset, it.qty) }.map { it.preset.name }
}

/**
 * A ready kit inside the bag screen: the user's own packing lists by groups. A thing is dragged out of the panel
 * (long press) or tapped to move it into the bag; a whole group goes in with one button. Nothing is added by itself.
 */
/**
 * The second layout above the open bag, for moving things between layouts. A thing dragged (or tapped) here
 * comes into the open bag; a bag cell dragged onto this panel goes into the layout shown here.
 * It is the same thing in both: one state, one stock.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TwinPanel(state: AppState, drag: DragCtl, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var atHome by remember { mutableStateOf(false) }
    LaunchedEffect(state.version) { atHome = state.itemsOf(ExcelSync.HOME).isNotEmpty() }
    // Things written down in Excel without a layout lie at home until they are taken
    val choices = state.allLayouts().filter { it.second.key != state.bag }.map { (k, l) -> k.emoji + " " + l.name to l.key } +
        (if (atHome) listOf("🏠 Дома, ни в одной раскладке" to ExcelSync.HOME) else emptyList())
    var key by remember(state.bag) { mutableStateOf(state.layouts().firstOrNull { it.key != state.bag }?.key ?: choices.firstOrNull()?.second) }
    var menu by remember { mutableStateOf(false) }
    var things by remember { mutableStateOf<List<List<Item>>>(emptyList()) }
    LaunchedEffect(key, state.version) { things = key?.let { state.itemsOf(it) } ?: emptyList() }
    DisposableEffect(key) {
        // From the bag things go home by «Убрать», not by dragging
        drag.otherBag = key.takeIf { it != ExcelSync.HOME }
        onDispose { drag.otherBag = null; drag.otherRect = Rect.Zero; drag.other = null }
    }
    val here = remember(state.version) { state.items.map { it.id }.toSet() }
    val stock = state.stock()
    fun take(g: List<Item>) {
        scope.launch {
            state.share(g, state.bag)
            Sfx.play(Sfx.Kind.ADD)
        }
    }
    LaunchedEffect(atHome) { if (key == null && atHome) key = ExcelSync.HOME }
    val cur = choices.firstOrNull { it.second == key }
    Card(Modifier.fillMaxWidth().padding(top = 6.dp).onGloballyPositioned { drag.otherRect = it.boundsInRoot() }) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box {
                    TextButton(onClick = { menu = true }, enabled = choices.isNotEmpty()) {
                        Text(if (cur == null) "Нет другой раскладки" else cur.first + " ▾", fontWeight = FontWeight.Bold)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        choices.forEach { (title, k) ->
                            DropdownMenuItem(text = { Text(title) }, onClick = { key = k; menu = false })
                        }
                    }
                }
                Box(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Готово") }
            }
            if (cur == null) {
                Text("Сначала создай вторую раскладку: «📦 … ▾» в шапке рюкзака, «＋ Новая раскладка».", fontSize = 12.sp)
            } else {
                Text("Сверху другая раскладка, снизу открытая. Перетащи вещь (долгий тап) отсюда вниз или из рюкзака сюда: она будет в обеих. " +
                    "Это одна и та же вещь с общим износом и количеством.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (things.isEmpty()) Text("Здесь пока пусто. Перетащи сюда вещи из рюкзака.", fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
                Column(Modifier.heightIn(max = 250.dp).verticalScroll(rememberScrollState())) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        things.forEach { g ->
                            val head = g.first()
                            val got = g.all { it.id in here }
                            val qty = g.sumOf { stock[it.id] ?: 0.0 }
                            val where = remember { mutableStateOf(Offset.Zero) }
                            val group by rememberUpdatedState(g)
                            Row(
                                Modifier.onGloballyPositioned { where.value = it.positionInRoot() }
                                    .pointerInput(head.id, got) {
                                        if (!got) detectDragGesturesAfterLongPress(
                                            onDragStart = { p -> drag.other = group.first(); drag.pos = where.value + p },
                                            onDrag = { change, _ -> change.consume(); drag.pos = where.value + change.position },
                                            onDragEnd = { if (!drag.otherRect.contains(drag.pos)) take(group); drag.other = null },
                                            onDragCancel = { drag.other = null },
                                        )
                                    }
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (got) Color(0x332E7D32) else MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable(enabled = !got) { take(g) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                    .alpha(if (drag.other?.id == head.id) 0.3f else 1f),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text((if (got) "✓ " else "") + head.emoji + " " + head.name, fontSize = 12.sp, maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                if (qty > 1.0001 || head.consumable) androidx.compose.material3.Text(" ×" + Money.fmt(Math.round(qty * 10) / 10.0), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A thing of the kit that already lies in the bag: how many of it are taken, changed right here. */
@Composable
private fun KitCount(state: AppState, item: Item) {
    val scope = rememberCoroutineScope()
    val qty = state.carried(state.pieces(item))
    val step = stepOf(item.unit, qty)
    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x332E7D32)).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${item.emoji} ${item.name}", fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 140.dp))
        // Down to nothing: the thing leaves the bag and can be taken from the kit again
        androidx.compose.material3.Text("−", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp).clip(CircleShape).clickable {
            scope.launch { if (qty - step <= 0.0001) state.removeItems(listOf(item)) else state.pack(item, qty - step) }
        }.padding(horizontal = 10.dp, vertical = 5.dp))
        androidx.compose.material3.Text(Money.fmt(Math.round(qty * 100) / 100.0) + " " + Lang.tr(item.unit), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        androidx.compose.material3.Text("＋", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(CircleShape).clickable {
            scope.launch { state.pack(item, qty + step) }
        }.padding(horizontal = 10.dp, vertical = 5.dp))
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun KitPanel(state: AppState, drag: DragCtl, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    // The barbecue list is not offered as a kit for now (Serghei: "later"); its things stay in the suggestions
    val groups = Kits.groups(state.kind)
    val all = groups.flatMap { it.items }
    val have = remember(state.version) { state.stacks().associateBy { it.name.lowercase() } }
    fun take(k: KitItem) {
        scope.launch {
            val extra = takeFromKit(state, k.preset, k.qty, all)
            Sfx.play(Sfx.Kind.ADD)
            if (extra.isNotEmpty()) state.message = "${k.preset.name}: вместе с ней в рюкзак: " + extra.joinToString()
        }
    }
    Card(Modifier.fillMaxWidth().padding(top = 6.dp).onGloballyPositioned { drag.kitRect = it.boundsInRoot() }) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("🎒 Набор: ${state.kind.label}", fontWeight = FontWeight.Bold)
                Box(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Готово") }
            }
            Text("Нажми на вещь, и она ляжет в рюкзак. У того, что уже лежит, количество меняется кнопками − и ＋. Класс героя меняется в шапке рюкзака.", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.heightIn(max = 290.dp).verticalScroll(rememberScrollState())) {
                groups.forEach { g ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        val left = g.items.filter { it.preset.name.lowercase() !in have }
                        if (left.isNotEmpty()) TextButton(onClick = {
                            scope.launch { left.forEach { takeFromKit(state, it.preset, it.qty, all) }; Sfx.play(Sfx.Kind.ADD) }
                        }) { Text("＋ вся группа (${left.size})", fontSize = 12.sp) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        g.items.forEach { k ->
                            val mine = have[k.preset.name.lowercase()]
                            if (mine != null) { KitCount(state, mine); return@forEach }
                            val where = remember { mutableStateOf(Offset.Zero) }
                            val item by rememberUpdatedState(k)
                            Row(
                                Modifier.onGloballyPositioned { where.value = it.positionInRoot() }
                                    .pointerInput(k.preset.name) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { p -> drag.kit = item.preset; drag.pos = where.value + p },
                                            onDrag = { change, _ -> change.consume(); drag.pos = where.value + change.position },
                                            // Let go anywhere outside the kit panel: the thing is in the bag
                                            onDragEnd = { if (!drag.kitRect.contains(drag.pos)) take(item); drag.kit = null },
                                            onDragCancel = { drag.kit = null },
                                        )
                                    }
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { take(k) }
                                    .padding(horizontal = 6.dp, vertical = 6.dp)
                                    .alpha(if (drag.kit === k.preset) 0.3f else 1f),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${k.preset.emoji} ${k.preset.name}", fontSize = 12.sp, maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
