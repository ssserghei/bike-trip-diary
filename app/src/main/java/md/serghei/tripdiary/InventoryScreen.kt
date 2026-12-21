package md.serghei.tripdiary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.launch

private fun qtyText(q: Double, unit: String) = Money.fmt(Math.round(q * 100) / 100.0) + " " + unit

private fun conditionColor(c: Int) = when {
    c >= 70 -> Color(0xFF2E7D32)
    c >= 40 -> Color(0xFFF9A825)
    else -> Color(0xFFC62828)
}

/** Grams of one stock line, if the weight is known. Water in ml/l weighs by volume. */
private fun weightOf(i: Item, q: Double): Double? = when {
    i.weightG != null -> i.weightG * q
    i.unit == "мл" -> q
    i.unit == "л" -> q * 1000
    i.unit == "г" -> q
    i.unit == "кг" -> q * 1000
    else -> null
}

/** Where the finger is while an item is dragged, and where the drop zones are. */
private class DragCtl {
    var item by mutableStateOf<Item?>(null)
    var pos by mutableStateOf(Offset.Zero)
    var eatZone by mutableStateOf(Rect.Zero)
    var loseZone by mutableStateOf(Rect.Zero)
    var giveZone by mutableStateOf(Rect.Zero)
    var origin by mutableStateOf(Offset.Zero)
    fun over(): BagMode? = when {
        item == null -> null
        eatZone.contains(pos) -> BagMode.TAKE
        loseZone.contains(pos) -> BagMode.LOSE
        Party.mates.isNotEmpty() && giveZone.contains(pos) -> BagMode.GIVE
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
    val drag = remember { DragCtl() }
    val stock = state.stock()
    val inBag = state.items.filter { (stock[it.id] ?: 0.0) > 0.0001 || !it.cat.consumable }

    fun drop() {
        val item = drag.item ?: return
        val mode = drag.over()
        drag.item = null
        when {
            mode == BagMode.TAKE && !item.cat.consumable -> state.message = "${item.emoji} ${item.name} — не расходник. Его можно только выбросить или отметить износ."
            mode == BagMode.TAKE && (stock[item.id] ?: 0.0) <= 0.0001 -> state.message = "${item.emoji} ${item.name}: в рюкзаке пусто — сначала пополни"
            mode != null -> action = item to mode
        }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { drag.origin = it.positionInRoot() }) {
        Column(Modifier.fillMaxSize()) {
            if (state.items.isNotEmpty()) {
                // Drop zones: long-press an item and drag it here.
                val hover = drag.over()
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DropZone(
                        "😋", "Съесть / выпить / использовать", hover == BagMode.TAKE, drag.item != null, Color(0xFF2E7D32),
                        Modifier.weight(2f).onGloballyPositioned { drag.eatZone = it.boundsInRoot() },
                    )
                    DropZone(
                        "🗑", "Выбросить", hover == BagMode.LOSE, drag.item != null, Color(0xFFC62828),
                        Modifier.weight(1f).onGloballyPositioned { drag.loseZone = it.boundsInRoot() },
                    )
                    if (Party.mates.isNotEmpty()) {
                        DropZone(
                            "🤝", "Передать", hover == BagMode.GIVE, drag.item != null, Color(0xFF6A1B9A),
                            Modifier.weight(1f).onGloballyPositioned { drag.giveZone = it.boundsInRoot() },
                        )
                    }
                }
                Text(
                    "Тап по вещи — подробности. Долгий тап и тяни вещь в «😋» или «🗑».",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                )
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp)) {
                // Character sheet
                val grams = inBag.sumOf { weightOf(it, stock[it.id] ?: if (it.cat.consumable) 0.0 else 1.0) ?: 0.0 }
                val kcal = state.items.filter { it.cat == ItemCat.FOOD || it.cat == ItemCat.WATER }
                    .sumOf { (it.kcalPer ?: 0.0) * (stock[it.id] ?: 0.0) }
                val water = state.items.filter { it.cat == ItemCat.WATER }
                    .sumOf { weightOf(it.copy(weightG = null), stock[it.id] ?: 0.0) ?: 0.0 }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(if (Hero.isSet) "${Hero.avatar} ${Hero.name}: рюкзак" else "🎒 Рюкзак", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        if (Party.mates.isNotEmpty()) Text("Отряд: " + Party.mates.joinToString { "${it.avatar} ${it.name}" }, fontSize = 13.sp)
                        Text("⚖️ ${String.format("%.1f", grams / 1000)} кг (где указан вес)   🔥 ${kcal.toInt()} ккал запаса   💧 ${Fmt.liters(water.toInt())}")
                        val worn = state.items.filter { !it.cat.consumable && it.condition < 40 }
                        if (worn.isNotEmpty()) Text("⚠️ Пора менять: " + worn.joinToString { it.name }, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    }
                }

                if (state.items.isEmpty()) {
                    Text(
                        "Рюкзак пуст. Добавь вещи: еду и воду с калориями, аптечку, одежду, снаряжение. " +
                            "Потом «🛒 Пополнить», когда купил или положил, и «😋 Потратить», когда съел, выпил или использовал. " +
                            "Итоги этапов покажут, что пришло и ушло.",
                        Modifier.padding(vertical = 12.dp),
                    )
                    OutlinedButton(onClick = { scope.launch { starterKit(state) } }) { Text("Добавить типовой набор для старта") }
                }

                ItemCat.entries.forEach { cat ->
                    val list = state.items.filter { it.cat == cat }
                    if (list.isEmpty()) return@forEach
                    Text("${cat.emoji} ${cat.label}", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        list.forEach { item ->
                            Slot(item, stock[item.id] ?: 0.0, dragging = drag.item?.id == item.id, drag = drag, onDrop = { drop() }) { open = item }
                        }
                    }
                }
                Box(Modifier.height(100.dp))
            }
        }

        // Clear split: what comes in, what goes out.
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { picking = BagMode.ADD }, modifier = Modifier.weight(1f).height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
            ) { Text("🛒 Пополнить", fontSize = 16.sp) }
            Button(
                onClick = { picking = BagMode.TAKE }, modifier = Modifier.weight(1f).height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
            ) { Text("😋 Потратить", fontSize = 16.sp) }
            OutlinedButton(onClick = { editing = Item() }, modifier = Modifier.height(56.dp)) { Text("＋") }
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
    editing?.let { i -> ItemEditor(state, i) { editing = null } }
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
        Text(emoji, fontSize = if (hover) 34.sp else 28.sp)
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2, modifier = Modifier.padding(start = 6.dp))
    }
}

/** An inventory slot, like in a game. Long-press and drag to eat or throw away. */
@Composable
private fun Slot(item: Item, qty: Double, dragging: Boolean, drag: DragCtl, onDrop: () -> Unit, onClick: () -> Unit) {
    val empty = item.cat.consumable && qty <= 0.0001
    val where = remember { mutableStateOf(Offset.Zero) }
    val dropNow by rememberUpdatedState(onDrop)
    val current by rememberUpdatedState(item)
    Column(
        Modifier.width(100.dp)
            .onGloballyPositioned { where.value = it.positionInRoot() }
            .pointerInput(item.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { p -> drag.item = current; drag.pos = where.value + p },
                    onDrag = { change, delta -> change.consume(); drag.pos += delta },
                    onDragEnd = { dropNow() },
                    onDragCancel = { drag.item = null },
                )
            }
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    dragging -> MaterialTheme.colorScheme.secondaryContainer
                    empty -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            )
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable { onClick() }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(item.emoji, fontSize = 30.sp, modifier = Modifier.alpha(if (dragging) 0.3f else 1f))
        Text(item.name, fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.height(32.dp))
        if (item.cat.consumable || qty != 0.0) {
            Text(if (empty) "нет" else "×" + qtyText(qty, item.unit), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (empty) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        if (!item.cat.consumable) {
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x22000000))) {
                Box(Modifier.fillMaxWidth(item.condition / 100f).fillMaxHeight().background(conditionColor(item.condition)))
            }
            Text("${item.condition} %", fontSize = 11.sp)
        }
    }
}

@Composable
private fun ItemSheet(state: AppState, item: Item, qty: Double, onEdit: () -> Unit, onAction: (BagMode) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var condition by remember(item.id) { mutableFloatStateOf(item.condition.toFloat()) }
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
                    }
                    Text(facts.joinToString(" · "), fontSize = 13.sp)
                }
                TextButton(onClick = onEdit) { Text("Изменить") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onAction(BagMode.ADD) }, modifier = Modifier.weight(1f).height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                ) { Text("🛒 Пополнить") }
                if (item.cat.consumable) {
                    Button(
                        onClick = { onAction(BagMode.TAKE) }, enabled = qty > 0.0001, modifier = Modifier.weight(1f).height(56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                    ) { Text("😋 ${takeVerb(item.cat)}") }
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

            if (!item.cat.consumable) {
                HorizontalDivider()
                Text("Состояние: ${condition.toInt()} %", fontWeight = FontWeight.Medium)
                Slider(value = condition, onValueChange = { condition = it }, valueRange = 0f..100f, steps = 19)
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
                        "buy" -> "🛒 купил +"; "add" -> "🎒 положил +"; "use" -> "😋 потратил −"; "lose" -> "🗑 убрал −"; "give" -> "🤝 передал −"; else -> "🔧 "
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

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (isNew) "Новая вещь" else "Вещь") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true)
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
                    units.forEach { u -> FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) }) }
                }
                if (cat == ItemCat.FOOD || cat == ItemCat.WATER) {
                    OutlinedTextField(value = kcal, onValueChange = { v -> kcal = v.filter { it.isDigit() || it == '.' || it == ',' } },
                        label = { Text("Ккал в 1 $unit") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                OutlinedTextField(value = weight, onValueChange = { v -> weight = v.filter { it.isDigit() || it == '.' || it == ',' } },
                    label = { Text("Вес 1 $unit, г (необязательно)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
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
                    )
                    val id = state.saveItem(item)
                    val q = startQty.replace(',', '.').toDoubleOrNull()
                    if (isNew && q != null && q > 0) state.putIn(item.copy(id = id), q, null, state.lastCurrency, "")
                    onClose()
                }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

/** A first set so the screen is not empty; everything can be edited or removed. */
private suspend fun starterKit(state: AppState) {
    val kit = listOf(
        Item(name = "Вода", cat = ItemCat.WATER, emoji = "💧", unit = "мл") to 1500.0,
        Item(name = "Гречка", cat = ItemCat.FOOD, emoji = "🥣", unit = "г", kcalPer = 3.4) to 500.0,
        Item(name = "Батончик", cat = ItemCat.FOOD, emoji = "🍫", unit = "шт", kcalPer = 200.0, weightG = 50.0) to 4.0,
        Item(name = "Электролит", cat = ItemCat.MEDS, emoji = "🧂", unit = "шт", weightG = 5.0) to 6.0,
        Item(name = "Обезболивающее", cat = ItemCat.MEDS, emoji = "💊", unit = "шт") to 10.0,
        Item(name = "Смазка цепи", cat = ItemCat.SUPPLY, emoji = "🛢", unit = "шт", weightG = 60.0) to 1.0,
        Item(name = "Носки", cat = ItemCat.CLOTHES, emoji = "🧦", unit = "пара", weightG = 50.0) to 3.0,
        Item(name = "Куртка", cat = ItemCat.CLOTHES, emoji = "🧥", unit = "шт", weightG = 350.0) to 1.0,
        Item(name = "Палатка", cat = ItemCat.GEAR, emoji = "⛺", unit = "шт", weightG = 2000.0) to 1.0,
        Item(name = "Спальник", cat = ItemCat.GEAR, emoji = "🛌", unit = "шт", weightG = 1200.0) to 1.0,
        Item(name = "Запасная камера", cat = ItemCat.BIKE, emoji = "🛞", unit = "шт", weightG = 180.0) to 2.0,
        Item(name = "Тормозные колодки", cat = ItemCat.BIKE, emoji = "🛑", unit = "пара", weightG = 30.0) to 1.0,
        Item(name = "Пауэрбанк", cat = ItemCat.ELECTRONICS, emoji = "🔋", unit = "шт", weightG = 350.0) to 1.0,
    )
    for ((item, q) in kit) {
        val id = state.saveItem(item)
        state.putIn(item.copy(id = id), q, null, state.lastCurrency, "")
    }
    state.message = "Добавил типовой набор — поправь под себя"
}
