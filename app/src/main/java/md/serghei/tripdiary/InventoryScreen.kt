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
import kotlinx.coroutines.launch

private fun qtyText(q: Double, unit: String) = Money.fmt(Math.round(q * 100) / 100.0) + " " + unit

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
    var eatZone by mutableStateOf(Rect.Zero)
    var loseZone by mutableStateOf(Rect.Zero)
    var giveZone by mutableStateOf(Rect.Zero)
    var dropZone by mutableStateOf(Rect.Zero)
    /** The whole hero card: a thing dropped anywhere on it goes to its own slot. */
    var doll by mutableStateOf(Rect.Zero)
    /** A thing dragged out of the kit panel, and the panel itself. */
    var kit by mutableStateOf<Preset?>(null)
    var kitRect by mutableStateOf(Rect.Zero)
    /** The second layout shown above the bag: a thing dragged out of it, the panel itself and its bag key. */
    var other by mutableStateOf<Item?>(null)
    var otherRect by mutableStateOf(Rect.Zero)
    var otherBag by mutableStateOf<String?>(null)
    // The drop zones lie over the top of the bag, so they win over what is under them
    fun overDoll() = item != null && over() == null && doll.contains(pos)
    val cells = HashMap<Long, Rect>()
    fun overItem(): Long? = item?.let { d -> cells.entries.firstOrNull { it.key != d.id && it.value.contains(pos) }?.key }
    fun overSlot(): EquipSlot? = item?.let { if (overDoll()) wearSlot(it) else null }
    var origin by mutableStateOf(Offset.Zero)
    fun over(): BagMode? = when {
        item == null -> null
        eatZone.contains(pos) -> BagMode.TAKE
        loseZone.contains(pos) -> BagMode.LOSE
        Party.mates.isNotEmpty() && giveZone.contains(pos) -> BagMode.GIVE
        dropZone.contains(pos) -> BagMode.DROP
        else -> null
    }
}

@Composable
fun InventoryScreen(state: AppState) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Item?>(null) }
    var editing by remember { mutableStateOf<Item?>(null) }
    var picking by remember { mutableStateOf<BagMode?>(null) }
    var action by remember { mutableStateOf<Pair<Item, BagMode>?>(null) }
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
    // "Full" for a consumable is what was in the bag right after its last refill
    val full = remember(state.version) {
        val run = HashMap<Long, Double>(); val top = HashMap<Long, Double>()
        state.moves.sortedBy { it.time }.forEach { m ->
            val v = (run[m.itemId] ?: 0.0) + m.delta
            run[m.itemId] = v
            if (m.delta > 0 && v > 0.0001) top[m.itemId] = v
        }
        top
    }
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
    val inBag = state.items.filter { (stock[it.id] ?: 0.0) > 0.0001 || !it.cat.consumable }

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
        val slot = drag.overSlot()
        val target = if (mode == null && !onDoll) drag.overItem()?.let { id -> state.items.firstOrNull { it.id == id } } else null
        drag.item = null
        when {
            target != null -> {
                val found = Crafting.find(item, target)
                if (found == null) {
                    Sfx.play(Sfx.Kind.FAIL)
                    state.message = "${item.emoji} + ${target.emoji}: ничего не получается. Рецепты — в «📜»."
                } else crafting = found
            }
            onDoll -> when {
                wearKind(item).isEmpty() -> {
                    Sfx.play(Sfx.Kind.FAIL)
                    state.message = "${item.emoji} ${item.name} (${item.cat.label}) не надевается. Надеть можно только одежду и детали велосипеда; категория меняется в «Изменить»."
                }
                (stock[item.id] ?: 0.0) <= 0.0001 -> state.message = "${item.emoji} ${item.name}: в рюкзаке нет"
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
            mode == BagMode.TAKE && !item.cat.consumable -> state.message = "${item.emoji} ${item.name} — не расходник. Его можно только выбросить или отметить износ."
            mode == BagMode.TAKE && (stock[item.id] ?: 0.0) <= 0.0001 -> state.message = "${item.emoji} ${item.name}: в рюкзаке пусто — сначала пополни"
            mode != null -> action = item to mode
        }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { drag.origin = it.positionInRoot() }) {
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
                                        state.openBag(state.kind, l.key); Sfx.play(Sfx.Kind.EQUIP)
                                        state.message = "📦 ${l.name}" + ": открыл раскладку. Прежняя сохранена"
                                    }
                                },
                            )
                        }
                        HorizontalDivider()
                        androidx.compose.material3.DropdownMenuItem(text = { Text("＋ Новая раскладка") }, onClick = { menu = false; layoutName = ""; layoutEdit = "new" })
                        androidx.compose.material3.DropdownMenuItem(text = { Text("✏️ Переименовать эту") }, onClick = { menu = false; layoutName = cur.name; layoutEdit = "rename" })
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
                        Act("🎒 Наборы", kits) { kits = !kits }
                        Act("⇄ Раскладки", twin) { twin = !twin }
                        if (Care.tasks(state.kind).isNotEmpty()) Act("🔧 Уход") { care = true }
                        Act("📜 Рецепты") { book = true }
                    }
                }
            }
            val listScroll = rememberScrollState()
            val density = LocalDensity.current
            // While dragging near the top or bottom edge, scroll so that far slots can be reached
            LaunchedEffect(drag.item != null) {
                val edge = with(density) { 90.dp.toPx() }
                val bottomEdge = with(density) { 150.dp.toPx() } // the big buttons cover the bottom
                while (drag.item != null) {
                    val r = drag.listRect
                    val y = drag.pos.y
                    val top = r.top + with(density) { 92.dp.toPx() } // the drop zones cover the top
                    val speed = when {
                        y in top..(top + edge) -> -(top + edge - y) / edge * 30f
                        y in (r.bottom - bottomEdge)..r.bottom -> (y - (r.bottom - bottomEdge)) / bottomEdge * 30f
                        else -> 0f
                    }
                    if (speed != 0f) listScroll.scrollBy(speed)
                    kotlinx.coroutines.delay(16)
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .onGloballyPositioned { drag.listRect = it.boundsInRoot() }
                    .verticalScroll(listScroll).padding(horizontal = 10.dp),
            ) {
                // Character sheet
                // Amounts are those of the open layout: a shared thing may be taken only in part
                val grams = state.stacks().sumOf { weightOf(it, state.carried(state.pieces(it))) ?: 0.0 }
                val kcal = state.items.filter { it.cat == ItemCat.FOOD || it.cat == ItemCat.WATER }
                    .sumOf { (it.kcalPer ?: 0.0) * state.carried(listOf(it)) }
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
                val worn = state.items.filter { (!it.cat.consumable || it.equipped) && state.ceiling(it) < 40 }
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
                            if (worn.isNotEmpty()) Text("⚠️ Пора менять: " + worn.map { "${it.name} (${state.ceiling(it)} %)" }.distinct().joinToString(), color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                            if (dirty.isNotEmpty()) Text("🧼 Пора стирать: " + dirty.map { it.name }.distinct().joinToString(), color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                            if (wash.isNotEmpty()) TextButton(onClick = { scope.launch { val n = state.washAll(); Sfx.play(Sfx.Kind.CRAFT); state.message = "🧼 Постирал всё грязное: $n" } }) {
                                Text("🧼 Постирал всё грязное (${wash.size})")
                            }
                            if (bad.isNotEmpty()) Text("🤢 Портится: " + bad.joinToString { "${it.name} (${state.condition(it)} %)" }, color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                            if (careDue.isNotEmpty()) Text("🔧 Пора: " + careDue.joinToString { "${it.task.label} (${it.gone.toInt()} км)" },
                                color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp, modifier = Modifier.clickable { care = true })
                            if (old.isNotEmpty()) Text("⏳ Срок: " + old.joinToString { "${it.name} — ${state.expiryNote(it)}" }, color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 13.sp)
                        }
                    }
                }

                if (state.items.isNotEmpty()) HeroDoll(state, drag) { open = it }

                if (state.items.isEmpty()) {
                    Text(
                        "Рюкзак пуст. Добавь вещи: еду и воду с калориями, аптечку, одежду, снаряжение. " +
                            "Потом «🛒 Пополнить», когда купил или положил, и «😋 Потратить», когда съел, выпил или использовал. " +
                            "Итоги этапов покажут, что пришло и ушло.",
                        Modifier.padding(vertical = 12.dp),
                    )
                    OutlinedButton(onClick = { kits = true }) { Text("🎒 Готовые наборы: пешком, велосипед, мотоцикл") }
                    if (state.allLayouts().size > 1) OutlinedButton(onClick = { twin = true }) { Text("⇄ Взять вещи из другой раскладки") }
                }

                if (kits) KitPanel(state, drag) { kits = false }
                if (twin) TwinPanel(state, drag) { twin = false }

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
                                            if (r.cat.consumable && r.freshLife == null) null else state.condition(r), Packing.key(r) in packed)
                                    }
                                    val name = Packing.export(ctxPack, rows)
                                    state.message = if (name != null) "📊 Сохранил в Загрузки/Velodnevnik: $name" else "Не получилось сохранить файл"
                                }) { Text("📊 В Excel") }
                                TextButton(onClick = { packing = false }) { Text("Готово") }
                            }
                        }
                    }
                }

                // A packing checklist: small cells, all categories in one flow, at least six in a row
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                val inRow = maxOf(6, ((maxWidth.value + 4) / 66).toInt())
                val cell = ((maxWidth.value - 4 * (inRow - 1)) / inRow - 0.1f).dp
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ItemCat.entries.forEach { cat ->
                        val list = state.items.filter { it.cat == cat }
                        if (list.isEmpty()) return@forEach
                        // One cell per thing: pieces of a stack (worn, washed, fresh) are seen in its card
                        list.groupBy { if (it.cat.consumable) "#${it.id}" else "${it.unit}|${it.name.lowercase()}" }.values.forEach { g ->
                            val item = state.best(g)
                            // What is worn is on the hero, not in the bag: socks ×6 with one pair on are ×5 here.
                            // The packing list and the clean-up still show everything.
                            val listing = packing || cleaning
                            if (!listing && g.any { it.equipped } && state.loose(g) < 0.0001) return@forEach
                            val qty = if (listing) state.carried(g) else state.loose(g)
                            val ok = Packing.key(item) in packed
                            Box(Modifier.alpha(if (packing && !ok) 0.45f else 1f)) {
                                Slot(cell, item, qty, state.condition(item), state.ceiling(item),
                                    full[item.id]?.let { f -> (qty / f * 100).toInt().coerceIn(0, 100) }, state.expiryNote(item),
                                    dragging = drag.item?.id == item.id, drag = drag, onDrop = { drop() }) {
                                    if (cleaning) marked = if (item.id in marked) marked - item.id else marked + item.id
                                    else if (!packing) open = item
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
                Box(Modifier.height(100.dp))
            }
        }

        if (drag.item != null) {
            // Drop zones: they appear over the top of the bag while a thing is dragged, so the list does not jump
            val hover = drag.over()
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DropZone(
                    "😋", "Съесть / выпить / использовать", hover == BagMode.TAKE, drag.item != null, Color(0xFF2E7D32),
                    Modifier.weight(2f).onGloballyPositioned { drag.eatZone = it.boundsInRoot() },
                )
                DropZone(
                    "🗑", "Выбросить", hover == BagMode.LOSE, drag.item != null, Color(0xFFC62828),
                    Modifier.weight(1.25f).onGloballyPositioned { drag.loseZone = it.boundsInRoot() },
                )
                if (Party.mates.isNotEmpty()) {
                    DropZone(
                        "🤝", "Передать", hover == BagMode.GIVE, drag.item != null, Color(0xFF6A1B9A),
                        Modifier.weight(1f).onGloballyPositioned { drag.giveZone = it.boundsInRoot() },
                    )
                }
                // Leave on the ground: the zone shows up only while a thing is dragged
                if (drag.item != null) {
                    DropZone(
                        "📍", "На землю", hover == BagMode.DROP, true, Color(0xFF795548),
                        Modifier.weight(1f).onGloballyPositioned { drag.dropZone = it.boundsInRoot() },
                    )
                }
            }
        }

        // Clear split: what comes in, what goes out.
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { picking = BagMode.ADD }, modifier = Modifier.weight(1f).height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
            ) { Text("🛒 Пополнить", fontSize = 16.sp, maxLines = 1) }
            Button(
                onClick = { picking = BagMode.TAKE }, modifier = Modifier.weight(1f).height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0), contentColor = Color.White),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
            ) { Text("😋 Потратить", fontSize = 16.sp, maxLines = 1) }
            OutlinedButton(onClick = { editing = Item() }, modifier = Modifier.height(56.dp)) { Text("＋") }
        }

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
            state, fresh, stock[fresh.id] ?: 0.0,
            onEdit = { open = null; editing = fresh },
            onAction = { mode -> open = null; action = fresh to mode },
            onPick = { open = it },
        ) { open = null }
    }
    picking?.let { mode ->
        ItemPicker(
            state, mode,
            onPick = { picking = null; action = it to mode },
            onNewItem = { picking = null; editing = Item() },
        ) { picking = null }
    }
    action?.let { (item, mode) -> AmountDialog(state, item, mode) { action = null } }
    crafting?.let { (r, main, add) -> CraftDialog(state, r, main, add) { crafting = null } }
    if (book) RecipeBook { book = false }
    if (confirmAll) AlertDialog(
        onDismissRequest = { confirmAll = false },
        title = { Text("Убрать всё из раскладки?") },
        text = { Text("Все вещи этой раскладки исчезнут из рюкзака, вместе с надетыми. Вернуть их можно будет только заново из набора или вручную.") },
        confirmButton = { TextButton(onClick = {
            confirmAll = false
            val list = state.items
            scope.launch { state.removeItems(list); Sfx.play(Sfx.Kind.LOSE); state.message = "🧹 Рюкзак пуст"; marked = emptySet(); cleaning = false }
        }) { Text("Убрать всё", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Отмена") } },
    )
    when (layoutEdit) {
        "new", "rename" -> AlertDialog(
            onDismissRequest = { layoutEdit = null },
            title = { Text(if (layoutEdit == "new") "Новая раскладка" else "Название раскладки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = layoutName, onValueChange = { layoutName = it.take(24) }, label = { Text("Название") }, singleLine = true)
                    if (layoutEdit == "new") {
                        Text("Новая раскладка пустая: наполни её из «🎒 Наборы» или вручную. Нынешняя останется как есть.", fontSize = 12.sp)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Лёгкий", "ПВД", "Автономный", "Зимний").forEach { n ->
                                AssistChip(onClick = { layoutName = n }, label = { Text(n, fontSize = 12.sp) })
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(enabled = layoutName.isNotBlank(), onClick = {
                val mode = layoutEdit; layoutEdit = null
                if (mode == "new") scope.launch { state.addLayout(layoutName); kits = true } else state.renameLayout(state.bag, layoutName)
            }) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { layoutEdit = null }) { Text("Отмена") } },
        )
        "delete" -> AlertDialog(
            onDismissRequest = { layoutEdit = null },
            title = { Text("Удалить эту раскладку?") },
            text = { Text("Раскладка и все её вещи исчезнут. Остальные раскладки не меняются.") },
            confirmButton = { TextButton(onClick = { layoutEdit = null; scope.launch { state.deleteLayout(); Sfx.play(Sfx.Kind.LOSE) } }) {
                Text("Удалить", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { layoutEdit = null }) { Text("Отмена") } },
        )
    }
    if (care) CareDialog(state) { care = false; scope.launch { careDue = Care.state(ctxPack, state).filter { it.over } } }
    editing?.let { i -> ItemEditor(state, i) { editing = null } }
}

/** Equipment as one compact strip of body zones; each zone holds layers. A thing dropped on the card finds its zone. */
@Composable
private fun HeroDoll(state: AppState, drag: DragCtl, onTap: (Item) -> Unit) {
    val hover = Zone.of(drag.overSlot())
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
    val all = drag.overDoll()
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
    Row(
        modifier.height(if (active) 76.dp else 56.dp).clip(RoundedCornerShape(16.dp)).background(bg)
            .border(if (hover) 3.dp else 1.dp, color.copy(alpha = if (active) 1f else 0.4f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        Text(emoji, fontSize = if (hover) 30.sp else 24.sp)
        // One word never breaks in the middle: it shrinks to one line instead
        val one = ' ' !in label
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = if (one) 1 else 2, softWrap = !one,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
    }
}

/** An inventory slot, like in a game. Long-press and drag to eat or throw away. */
@Composable
private fun Slot(width: androidx.compose.ui.unit.Dp, item: Item, qty: Double, cond: Int, cap: Int, left: Int?, expiry: String?, dragging: Boolean, drag: DragCtl, onDrop: () -> Unit, onClick: () -> Unit) {
    val empty = item.cat.consumable && qty <= 0.0001
    val where = remember { mutableStateOf(Offset.Zero) }
    val dropNow by rememberUpdatedState(onDrop)
    val current by rememberUpdatedState(item)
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
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    dragging -> MaterialTheme.colorScheme.secondaryContainer
                    drag.item != null && drag.overItem() == item.id -> Color(0x66FFB300)
                    empty -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            )
            .border(
                if (item.equipped) 2.dp else 1.dp,
                when {
                    expiry != null && !empty -> MaterialTheme.colorScheme.error
                    item.equipped -> Color(0xFF3949AB)
                    else -> MaterialTheme.colorScheme.outlineVariant
                },
                RoundedCornerShape(8.dp),
            )
            .clickable { onClick() }.padding(horizontal = 2.dp, vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(item.emoji, fontSize = 20.sp, lineHeight = 24.sp, maxLines = 1, modifier = Modifier.alpha(if (dragging) 0.3f else if (empty) 0.45f else 1f))
        Text(item.name, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (item.cat.consumable) {
            // Blue frame = on the hero, red frame = expiring
            Text(if (empty) "нет" else qtyText(qty, item.unit), fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold,
                color = if (empty) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            // Food that spoils shows freshness; the rest shows how much is left since the last refill
            if (!empty) {
                if (item.freshLife != null) StateBar(cond, cond, Modifier.padding(top = 1.dp).fillMaxWidth(0.8f))
                else if (left != null) StateBar(left, left, Modifier.padding(top = 1.dp).fillMaxWidth(0.8f))
            }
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
}

@Composable
private fun ItemSheet(state: AppState, item: Item, qty: Double, onEdit: () -> Unit, onAction: (BagMode) -> Unit, onPick: (Item) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var condition by remember(item.id) { mutableFloatStateOf(state.ceiling(item).toFloat()) }
    var why by remember(item.id) { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.emoji, fontSize = 40.sp, modifier = Modifier.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    val facts = buildList {
                        add("в рюкзаке: " + qtyText(qty, item.unit))
                        item.kcalPer?.let { add("${Money.fmt(it)} ккал/${item.unit}") }
                        item.weightG?.let { add("${Money.fmt(it)} г/${item.unit}") }
                        state.expiryNote(item)?.let { add("⏳ $it") }
                        item.expires?.let { add("годно до ${Fmt.date(Fmt.day(it))}") }
                    }
                    Text(facts.joinToString(" · "), fontSize = 13.sp)
                }
                TextButton(onClick = onEdit) { Text("Изменить") }
            }
            // A thing shared by several layouts: how many of it this layout takes
            val group = state.pieces(item)
            val total = state.stock().let { st -> group.sumOf { st[it.id] ?: 0.0 } }
            val lim = state.limitOf(group)
            if (total > 1.0001 || lim != null) {
                var take by remember(item.id) { mutableStateOf(lim?.let { Money.fmt(it) } ?: "") }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = take, singleLine = true, modifier = Modifier.weight(1f),
                        onValueChange = { v ->
                            take = v.filter { it.isDigit() || it == '.' || it == ',' }
                            scope.launch { state.setLimit(group, take.replace(',', '.').toDoubleOrNull()) }
                        },
                        label = { Text("В эту раскладку беру, ${item.unit}") },
                        placeholder = { Text("всё") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Text("из " + qtyText(total, item.unit), fontSize = 13.sp)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onAction(BagMode.ADD) }, modifier = Modifier.weight(1f).height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White),
                ) { Text("🛒 Пополнить") }
                if (item.cat.consumable) {
                    Button(
                        onClick = { onAction(BagMode.TAKE) }, enabled = qty > 0.0001, modifier = Modifier.weight(1f).height(56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0), contentColor = Color.White),
                    ) { Text("😋 ${takeVerb(item.cat)}") }
                }
            }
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
            // State: what care brings back and what is gone for good
            val fresh = state.freshness(item)
            if (fresh != null || !item.cat.consumable) {
                val cond = state.condition(item)
                val cap = state.ceiling(item)
                Text("Состояние $cond %" + if (state.broken(item)) " · сломано: постирай, почини или выбрось" else "", fontWeight = FontWeight.Medium, color = conditionColor(cond))
                StateBar(cond, cap, Modifier.fillMaxWidth())
                if (fresh != null && item.cat == ItemCat.CLOTHES) {
                    Text("Чистота ${(fresh * 100).toInt()} % · ресурс $cap %. Стирка возвращает чистоту, износ остаётся.", fontSize = 12.sp)
                    if (fresh < 0.999) OutlinedButton(onClick = { scope.launch { state.wash(item); Sfx.play(Sfx.Kind.CRAFT); state.message = "🧼 Постирал: ${item.name}"; onClose() } },
                        modifier = Modifier.fillMaxWidth()) { Text("🧼 Постирал") }
                } else if (fresh != null) {
                    Text("Свежесть ${(fresh * 100).toInt()} %. Портится со временем, в жару быстрее. Новая покупка освежает запас.", fontSize = 12.sp)
                }
            }
            // Wear and equipment
            val life = item.life
            if (item.wearMode != WearMode.NONE && life != null) {
                val used = if (item.wearMode == WearMode.HOURS) state.hoursWorn(item) else state.kmRidden(item)
                Text("Износ ${item.wearMode.label.lowercase()}: ${used.toInt()} из ${life.toInt()} ${item.wearMode.unit} · ресурс ${state.ceiling(item)} %",
                    fontSize = 13.sp)
            }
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onAction(BagMode.LOSE) }, enabled = qty > 0.0001, modifier = Modifier.weight(1f)) {
                    Text(if (item.cat.consumable) "🗑 Испортилось" else "🗑 Выбросил")
                }
                if (Party.mates.isNotEmpty()) {
                    OutlinedButton(onClick = { onAction(BagMode.GIVE) }, enabled = qty > 0.0001, modifier = Modifier.weight(1f)) {
                        Text("🤝 Передать")
                    }
                }
            }
            OutlinedButton(onClick = { onAction(BagMode.DROP) }, enabled = qty > 0.0001, modifier = Modifier.fillMaxWidth()) {
                Text("📍 Оставить на земле")
            }

            if (!item.cat.consumable) {
                HorizontalDivider()
                Text((if (item.cat == ItemCat.ELECTRONICS) "Заряд или ресурс вручную" else "Ресурс вручную (починил, порвал)") + ": ${condition.toInt()} %", fontWeight = FontWeight.Medium)
                Slider(value = condition, onValueChange = { condition = it }, valueRange = 0f..100f, steps = if (item.cat == ItemCat.ELECTRONICS) 99 else 19)
                OutlinedTextField(value = why, onValueChange = { why = it }, label = { Text("Что случилось (дырка, порвалось…)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { scope.launch { state.wear(item, condition.toInt(), why.trim()); onClose() } }) { Text("Сохранить состояние") }
                Text("Заменил на новый: «🗑 Выбросил», потом «🛒 Пополнить» и состояние 100 %.", fontSize = 12.sp)
            }

            val history = state.moves.filter { it.itemId == item.id }.sortedByDescending { it.time }.take(30)
            if (history.isNotEmpty()) {
                HorizontalDivider()
                Text("История", fontWeight = FontWeight.Medium)
                history.forEach { m ->
                    val what = when (m.kind) {
                        "buy" -> "🛒 купил +"; "add" -> "🎒 положил +"; "use" -> "😋 потратил −"; "lose" -> "🗑 убрал −"; "give" -> "🤝 передал −"; "drop" -> "📍 оставил −"; "craft" -> if (m.delta >= 0) "⚒ скрафтил +" else "⚒ в крафт −"; else -> "🔧 "
                    }
                    val amountText = if (m.kind == "wear") "" else qtyText(kotlin.math.abs(m.delta), item.unit)
                    Text("${Fmt.dateTime(m.time)}  $what$amountText" + (if (m.note.isNotBlank()) " · ${m.note}" else ""), fontSize = 13.sp)
                }
            }
            TextButton(onClick = { scope.launch { state.archiveItem(item); onClose() } }) {
                Text("Убрать вещь из списка", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private val units = listOf("шт", "г", "кг", "мл", "л", "пачка", "порция", "пара")

@Composable
internal fun ItemEditor(state: AppState, initial: Item, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val isNew = initial.id == 0L
    var name by remember { mutableStateOf(initial.name) }
    var cat by remember { mutableStateOf(initial.cat) }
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
        name = t.name; emoji = t.emoji; cat = t.cat; unit = t.unit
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
                            if (emoji == cat.emoji) { emoji = p.emoji; if (unit == cat.defaultUnit) unit = p.unit; cat = p.cat }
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
                            cat = c
                        }, label = { Text("${c.emoji} ${c.label}", fontSize = 12.sp) })
                    }
                }
                OutlinedTextField(value = emoji, onValueChange = { emoji = it.take(4) }, label = { Text("Значок (эмодзи)") },
                    singleLine = true, modifier = Modifier.width(140.dp))
                Text("Единица:", fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    units.forEach { u ->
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
                }
                OutlinedTextField(value = weight, onValueChange = { v -> weight = v.filter { it.isDigit() || it == '.' || it == ',' } },
                    label = { Text("Вес 1 $unit, г (необязательно)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                if (cat.consumable) {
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
                if (cat == ItemCat.CLOTHES || cat == ItemCat.BIKE || cat == ItemCat.SUPPLY || cat == ItemCat.GEAR) {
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
                        name = name.trim(), cat = cat, emoji = emoji.ifBlank { cat.emoji }, unit = unit,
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
        state.putIn(item.copy(id = id), q, null, state.lastCurrency, "")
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
    val choices = state.allLayouts().filter { it.second.key != state.bag }
    var key by remember(state.bag) { mutableStateOf(choices.firstOrNull { it.first == state.kind }?.second?.key ?: choices.firstOrNull()?.second?.key) }
    var menu by remember { mutableStateOf(false) }
    var things by remember { mutableStateOf<List<List<Item>>>(emptyList()) }
    LaunchedEffect(key, state.version) { things = key?.let { state.itemsOf(it) } ?: emptyList() }
    DisposableEffect(key) {
        drag.otherBag = key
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
    val cur = choices.firstOrNull { it.second.key == key }
    Card(Modifier.fillMaxWidth().padding(top = 6.dp).onGloballyPositioned { drag.otherRect = it.boundsInRoot() }) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box {
                    TextButton(onClick = { menu = true }, enabled = choices.isNotEmpty()) {
                        Text(if (cur == null) "Нет другой раскладки" else cur.first.emoji + " " + cur.second.name + " ▾", fontWeight = FontWeight.Bold)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        choices.forEach { (k, l) ->
                            DropdownMenuItem(text = { Text(k.emoji + " " + l.name) }, onClick = { key = l.key; menu = false })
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
                                if (qty > 1.0001 || head.cat.consumable) androidx.compose.material3.Text(" ×" + Money.fmt(Math.round(qty * 10) / 10.0), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun KitPanel(state: AppState, drag: DragCtl, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    // The barbecue list is not offered as a kit for now (Serghei: "later"); its things stay in the suggestions
    val groups = Kits.groups(state.kind)
    val all = groups.flatMap { it.items }
    val have = remember(state.version) { state.items.map { it.name.lowercase() }.toSet() }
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
                Text("${state.kind.emoji} ${state.kind.label}", fontWeight = FontWeight.Bold)
                Box(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Готово") }
            }
            Text("Перетащи вещь из набора вниз в рюкзак (долгий тап) или просто нажми на неё. Класс героя меняется в шапке рюкзака.", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.heightIn(max = 250.dp).verticalScroll(rememberScrollState())) {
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
                            val got = k.preset.name.lowercase() in have
                            val where = remember { mutableStateOf(Offset.Zero) }
                            val item by rememberUpdatedState(k)
                            Row(
                                Modifier.onGloballyPositioned { where.value = it.positionInRoot() }
                                    .pointerInput(k.preset.name, got) {
                                        if (!got) detectDragGesturesAfterLongPress(
                                            onDragStart = { p -> drag.kit = item.preset; drag.pos = where.value + p },
                                            onDrag = { change, _ -> change.consume(); drag.pos = where.value + change.position },
                                            // Let go anywhere outside the kit panel: the thing is in the bag
                                            onDragEnd = { if (!drag.kitRect.contains(drag.pos)) take(item); drag.kit = null },
                                            onDragCancel = { drag.kit = null },
                                        )
                                    }
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (got) Color(0x332E7D32) else MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable(enabled = !got) { take(k) }
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                                    .alpha(if (drag.kit === k.preset) 0.3f else 1f),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text((if (got) "✓ " else "") + "${k.preset.emoji} ${k.preset.name}", fontSize = 12.sp, maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
