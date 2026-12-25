package md.serghei.tripdiary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What a bag action does: put in (buy/pack), take out (eat/drink/use), throw away. */
enum class BagMode(val title: String, val emoji: String) {
    ADD("Пополнить", "🛒"),
    TAKE("Потратить", "😋"),
    LOSE("Выбросить", "🗑"),
    GIVE("Передать", "🤝"),
    DROP("Оставить", "📍"),
}

fun takeVerb(cat: ItemCat) = when (cat) {
    ItemCat.FOOD -> "Съел"; ItemCat.WATER -> "Выпил"; else -> "Использовал"
}

/** Ready-made amounts, so a portion is one tap. */
fun portions(unit: String) = when (unit) {
    "г" -> listOf(50.0, 100.0, 200.0, 500.0)
    "кг" -> listOf(0.5, 1.0, 2.0)
    "мл" -> listOf(250.0, 500.0, 1000.0, 1500.0)
    "л" -> listOf(0.5, 1.0, 1.5, 5.0)
    else -> listOf(1.0, 2.0, 3.0, 5.0)
}

/** One line for the message at the top: what was eaten, drunk or used, and what is left. */
fun tookText(i: Item, out: Double, left: Double): String {
    val a = qtyText(out, i.unit)
    val tail = if (left <= 0.0001) "больше нет" else "осталось ${qtyText(left, i.unit)}"
    return when (i.cat) {
        ItemCat.FOOD -> "${i.emoji} ${i.name}: съел $a, $tail"
        ItemCat.WATER -> "${i.emoji} ${i.name}: выпил $a, $tail"
        else -> "${i.emoji} ${i.name}: потратил $a, $tail"
    }
}

/** Asks "how much" (and for a purchase, the price), then does the action. [preset] is an amount already chosen elsewhere. */
@Composable
fun AmountDialog(state: AppState, item: Item, mode: BagMode, preset: Double? = null, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val inBag = state.inBag(item)
    var amount by remember {
        val usual = portions(item.unit)[if (item.unit == "г" || item.unit == "мл") 1 else 0]
        // Nothing can leave the bag in a bigger amount than it holds
        mutableStateOf(Money.fmt(Math.round((preset ?: if (mode == BagMode.ADD) usual else minOf(usual, inBag)) * 100) / 100.0))
    }
    var price by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(state.lastCurrency) }
    var place by remember { mutableStateOf("") }
    var why by remember { mutableStateOf("") }
    var mate by remember { mutableStateOf(Party.mates.firstOrNull()) }
    // Where an added thing comes from: 0 bought, 1 from home, 2 for nothing (found, picked, a treat)
    var source by remember { mutableStateOf(1) }
    var eatNow by remember { mutableStateOf(false) }
    val typed = amount.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val q = typed?.let { if (mode == BagMode.ADD) it else minOf(it, inBag) }?.takeIf { it > 0.0001 }
    val title = when (mode) {
        BagMode.ADD -> "🛒 Пополнить: ${item.name}"
        BagMode.TAKE -> "😋 ${takeVerb(item.cat)}: ${item.name}"
        BagMode.LOSE -> "🗑 Выбросить: ${item.name}"
        BagMode.GIVE -> "🤝 Передать: ${item.name}"
        BagMode.DROP -> "📍 Оставить на земле: ${item.name}"
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("В рюкзаке сейчас: ${Money.fmt(Math.round(inBag * 100) / 100.0)} ${item.unit}", fontSize = 13.sp)
                if (mode == BagMode.LOSE && item.cat.consumable) Text("Выбросишь всё до конца, и вещь уйдёт из раскладки.", fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    portions(item.unit).filter { mode == BagMode.ADD || it <= inBag + 0.0001 }.forEach { p ->
                        AssistChip(onClick = { amount = Money.fmt(p) }, label = { Text("${Money.fmt(p)} ${item.unit}") })
                    }
                    if (mode != BagMode.ADD && inBag > 0) {
                        AssistChip(onClick = { amount = Money.fmt(Math.round(inBag * 100) / 100.0) }, label = { Text("всё") })
                    }
                }
                OutlinedTextField(
                    value = amount, onValueChange = { v -> amount = v.filter { it.isDigit() || it == '.' || it == ',' } },
                    label = { Text("Сколько, ${item.unit}") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (mode != BagMode.ADD && typed != null && typed > inBag + 0.0001) {
                    Text("В рюкзаке только ${Money.fmt(Math.round(inBag * 100) / 100.0)} ${item.unit}: возьму всё, что есть.", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.error)
                }
                val per = Kcal.per(item)
                if (mode == BagMode.TAKE && per != null && q != null) {
                    Text("≈ ${(per * q).toInt()} ккал — запишу в дневник", fontSize = 13.sp)
                }
                if (mode == BagMode.ADD) {
                    Text("Откуда:", fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("🛒 Купил", "🏠 Из дома", "🎁 Бесплатно").forEachIndexed { i, l ->
                            FilterChip(selected = source == i, onClick = { source = i }, label = { Text(l) })
                        }
                    }
                    if (source == 0) {
                        OutlinedTextField(
                            value = price, onValueChange = { v -> price = v.filter { it.isDigit() || it == '.' || it == ',' } },
                            label = { Text("Цена") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Money.currencies.forEach { c -> FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c) }) }
                        }
                        OutlinedTextField(value = place, onValueChange = { place = it }, label = { Text("Где купил") }, singleLine = true)
                    }
                    if (item.cat.consumable) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = eatNow, onCheckedChange = { eatNow = it })
                            Text("😋 ${takeVerb(item.cat)} сразу — в рюкзак не кладу", fontSize = 14.sp)
                        }
                    }
                }
                if (mode == BagMode.DROP) {
                    Text("Вещь останется лежать здесь, на этих координатах. Её увидят на карте спутники из отряда; кто подойдёт ближе ${Drops.REACH.toInt()} м, сможет подобрать. Ты тоже можешь вернуться и забрать.", fontSize = 13.sp)
                }
                if (mode == BagMode.GIVE) {
                    if (Party.mates.isEmpty()) Text("В отряде пока никого. Добавь спутника: Ещё → Отряд.", fontSize = 13.sp)
                    Text("Кому:", fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Party.mates.forEach { m ->
                            FilterChip(selected = mate?.key == m.key, onClick = { mate = m },
                                label = { Text("${m.avatar} ${m.label}") })
                        }
                    }
                    Text("Вещь уйдёт из твоего рюкзака сейчас. У спутника появится, когда ваши телефоны окажутся рядом " +
                        "(офлайн-связь), либо через интернет после твоей следующей публикации.", fontSize = 12.sp)
                }
                if (mode == BagMode.LOSE) {
                    OutlinedTextField(value = why, onValueChange = { why = it }, label = { Text("Почему (порвалось, испортилось…)") }, singleLine = true)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = q != null && (mode != BagMode.GIVE || mate != null), onClick = {
                val n = q ?: return@TextButton
                scope.launch {
                    val nice = "${Money.fmt(Math.round(n * 100) / 100.0)} ${item.unit}"
                    when (mode) {
                        BagMode.ADD -> {
                            val p = if (source == 0) price.replace(',', '.').toDoubleOrNull() else null
                            val from = when (source) { 0 -> place.trim(); 2 -> Forage.PLACE; else -> "" }
                            val u = state.putIn(item, n, p, currency, from)
                            val how = when (source) { 0 -> "Купил"; 2 -> "Бесплатно"; else -> "Положил" }
                            if (eatNow && item.cat.consumable) {
                                u += state.take(item, n)
                                state.say("😋 $how и ${takeVerb(item.cat).lowercase()} сразу: ${item.name} $nice", u)
                                Sfx.play(Sfx.Kind.EAT)
                            } else {
                                state.say("🎒 $how: ${item.name} +$nice", u)
                                Sfx.play(Sfx.Kind.ADD)
                            }
                        }
                        BagMode.TAKE -> {
                            val u = state.take(item, n)
                            state.say(tookText(item, n, inBag - n), u)
                            Sfx.play(Sfx.Kind.EAT)
                        }
                        BagMode.LOSE -> {
                            val u = state.lose(item, n, why.trim().ifBlank { "выбросил" })
                            state.say("🗑 Выбросил: ${item.emoji} ${item.name} $nice", u)
                            Sfx.play(Sfx.Kind.LOSE)
                        }
                        BagMode.GIVE -> {
                            val m = mate ?: return@launch
                            state.give(item, n, m)
                            state.message = "🤝 ${item.name} $nice → ${m.avatar} ${m.name}"
                            Sfx.play(Sfx.Kind.GIVE)
                            val direct = Near.inReach(m)
                            Near.flush()
                            if (direct) state.message = "🤝 Из рук в руки: ${item.name} $nice → ${m.avatar} ${m.label}"
                            if (Publisher.settings(context).enabled) {
                                withContext(Dispatchers.IO) { Publisher.publish(context.applicationContext) }
                            } else if (!direct) {
                                state.message = "🤝 Передано. Дойдёт до ${m.label} при встрече рядом (офлайн-связь)"
                            }
                        }
                        BagMode.DROP -> {
                            if (state.dropHere(item, n)) {
                                state.message = "📍 ${item.name} $nice лежит на земле. Отметка на карте."
                                Sfx.play(Sfx.Kind.LOSE)
                                Near.flush()
                                if (Publisher.settings(context).enabled) withContext(Dispatchers.IO) { Publisher.publish(context.applicationContext) }
                            } else {
                                state.message = "📍 Не знаю, где ты: включи геолокацию и попробуй ещё раз"
                                Sfx.play(Sfx.Kind.FAIL)
                            }
                        }
                    }
                    onClose()
                }
            }) { Text(mode.title, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

/**
 * Picks an item for an action. TAKE shows only what is in the bag; ADD shows everything
 * and offers a new item.
 */
@Composable
fun ItemPicker(state: AppState, mode: BagMode, onPick: (Item) -> Unit, onNewItem: () -> Unit, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val stock = state.stock()
    var snack by remember { mutableStateOf(false) }
    if (snack) SnackDialog(state, onDone = { snack = false; onClose() }, onCancel = { snack = false })
    val list = state.looseStacks().filter {
        when (mode) {
            BagMode.ADD -> true
            BagMode.TAKE -> it.cat.consumable && (stock[it.id] ?: 0.0) > 0.0001
            else -> (stock[it.id] ?: 0.0) > 0.0001
        }
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
            Text(
                when (mode) {
                    BagMode.ADD -> "🛒 Что пополнить?"
                    BagMode.TAKE -> "😋 Что съел, выпил или использовал?"
                    BagMode.LOSE -> "🗑 Что выбросить?"
                    BagMode.GIVE -> "🤝 Что передать спутнику?"
                    BagMode.DROP -> "📍 Что оставить на земле?"
                },
                fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(bottom = 10.dp),
            )
            if (mode == BagMode.ADD) {
                OutlinedButton(onClick = { snack = true }, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Text("🍽 Перекус вне рюкзака: кафе, угостили, нашёл")
                }
            }
            if (list.isEmpty()) {
                Text(if (mode == BagMode.ADD) "Вещей пока нет." else "В рюкзаке пусто. Сначала пополни.")
            }
            ItemCat.entries.forEach { cat ->
                val l = list.filter { it.cat == cat }
                if (l.isEmpty()) return@forEach
                Text("${cat.emoji} ${cat.label}", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    l.forEach { item ->
                        Column(
                            Modifier.width(96.dp).clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onPick(item) }.padding(6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(item.emoji, fontSize = 30.sp)
                            Text(item.name, fontSize = 12.sp, maxLines = 2, textAlign = TextAlign.Center)
                            val q = stock[item.id] ?: 0.0
                            if (item.cat.consumable) Text("×${Money.fmt(Math.round(q * 100) / 100.0)} ${item.unit}", fontSize = 11.sp)
                        }
                    }
                }
            }
            if (mode == BagMode.ADD) {
                TextButton(onClick = onNewItem, modifier = Modifier.padding(top = 10.dp)) { Text("＋ Новая вещь, которой нет в списке") }
            }
        }
    }
}

/** Food that never went through the bag: bought ready and eaten at once, or got for nothing (a treat, picked, found). */
@Composable
fun SnackDialog(state: AppState, onDone: () -> Unit, onCancel: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(state.lastCurrency) }
    // 0 bought, 1 for nothing. «Угостили» and «Нашёл» used to be two buttons that differed in nothing the owner could see
    var source by remember { mutableStateOf(0) }
    // What was eaten this way before, newest first. A source once typed as a name («Угостили») is not food
    val past = remember(state.version) {
        state.entries.filter {
            it.type == EntryType.FOOD && (it.sub in Forage.bought || it.sub in Forage.free) && it.title.isNotBlank() &&
                it.title.trim().lowercase() !in Forage.notFood
        }.sortedByDescending { it.time }.distinctBy { it.title.lowercase() }.take(8)
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("🍽 Перекус вне рюкзака") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("🛒 Купил", "🎁 Бесплатно").forEachIndexed { i, l ->
                        FilterChip(selected = source == i, onClick = { source = i }, label = { Text(l) })
                    }
                }
                if (source == 1) Text("Угостили, сорвал, нашёл: цену не спрашиваю.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Что съел или выпил") }, singleLine = true)
                if (past.isNotEmpty()) {
                    Text("Уже было:", fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        past.forEach { e ->
                            AssistChip(onClick = {
                                name = e.title; kcal = e.kcal?.takeIf { !e.kcalEst }?.toString() ?: ""
                                source = if (e.sub in Forage.free) 1 else 0
                                if (e.price != null) { price = Money.fmt(e.price); currency = e.currency }
                            }, label = { Text(e.title + (e.kcalText()?.let { " · $it" } ?: "")) })
                        }
                    }
                }
                OutlinedTextField(
                    value = kcal, onValueChange = { v -> kcal = v.filter { it.isDigit() } },
                    label = { Text("Примерно ккал (можно пусто)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                // Left empty, the food still counts: by a rough guess from its name
                if (kcal.isBlank() && name.isNotBlank()) Kcal.helping(name).takeIf { it > 0 }?.let {
                    Text("Пусто: посчитаю примерно $it ккал", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(100, 300, 500, 800).forEach { k -> AssistChip(onClick = { kcal = k.toString() }, label = { Text("$k") }) }
                }
                if (source == 0) {
                    OutlinedTextField(
                        value = price, onValueChange = { v -> price = v.filter { it.isDigit() || it == '.' || it == ',' } },
                        label = { Text("Цена (можно пусто)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Money.currencies.forEach { c -> FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c) }) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                scope.launch {
                    val typed = kcal.toIntOrNull()
                    val k = typed ?: Kcal.helping(name).takeIf { it > 0 }
                    val p = if (source == 0) price.replace(',', '.').toDoubleOrNull() else null
                    state.snack(name.trim(), typed, p, currency, if (source == 0) Forage.BOUGHT else Forage.FREE)
                    state.message = "🍽 ${name.trim()}" + (k?.let { " · ~$it ккал" } ?: "") + (p?.let { " · ${Money.fmt(it)} $currency" } ?: "")
                    Sfx.play(Sfx.Kind.EAT)
                    onDone()
                }
            }) { Text("Записать", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Отмена") } },
    )
}
