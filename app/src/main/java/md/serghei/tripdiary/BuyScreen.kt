package md.serghei.tripdiary

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val measured = setOf("г", "кг", "мл", "л")

/**
 * The thing a typed name stands for: one of the bag, else a new one as the owner's earlier things or the built-in list
 * describe it, else a plain piece of food (a drink when water is being filled up). [cat] and [unit] are the owner's
 * corrections for a new thing.
 */
private fun thingOf(state: AppState, name: String, mode: Int, cat: ItemCat?, unit: String?): Item? {
    val n = name.trim()
    if (n.isEmpty()) return null
    state.items.filter { it.name.equals(n, true) }.takeIf { it.isNotEmpty() }?.let { return state.best(it) }
    // «пирожок» typed in a hurry is «Пирожок» in the bag, like the things of the built-in list
    val nice = n.replaceFirstChar { it.titlecase() }
    val base = Catalog.learned[n.lowercase()] ?: Catalog.like(n)?.let { p -> Catalog.item(p).copy(name = if (p.name.equals(n, true)) p.name else nice) }
        ?: Item(name = nice, cat = if (mode == BuyAsk.WATER) ItemCat.WATER else ItemCat.FOOD)
    if (cat == null && unit == null) return base
    val c = cat ?: base.cat
    return base.copy(
        cat = c, unit = unit ?: if (c != base.cat) c.defaultUnit else base.unit, emoji = if (base.emoji == base.cat.emoji) c.emoji else base.emoji,
        consumable = if (c.mixed) base.consumable else c.consumable,
        // Calories of a piece say nothing about a gram
        kcalPer = base.kcalPer?.takeIf { (unit == null || unit == base.unit) && (c == ItemCat.FOOD || c == ItemCat.WATER) },
    )
}

@Composable
private fun Head(text: String) = Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))

/**
 * «Купил в дороге»: one screen for what is bought, got for nothing or filled up on the way. What, how many, how much of
 * it was eaten on the spot (nothing, unless told), the price and the place if wanted. Several things make one purchase
 * with one sum. What stays goes into the bag, what was eaten goes to the diary; one «Отменить» takes it all back.
 */
@Composable
fun BuyScreen(state: AppState, ask: BuyAsk, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var mode by remember { mutableStateOf(ask.mode) }
    val asked = remember { ask.itemId?.let { id -> state.items.firstOrNull { it.id == id } } }
    // The thing being typed
    /** The drink water is filled into, when nothing else is said: the one the quick sip is taken from. */
    fun waterName() = (state.sipSource() ?: state.items.firstOrNull { it.cat == ItemCat.WATER })?.name ?: "Вода"
    var name by remember { mutableStateOf(asked?.name ?: if (ask.mode == BuyAsk.WATER) waterName() else "") }
    var cat by remember { mutableStateOf<ItemCat?>(null) }
    var unit by remember { mutableStateOf<String?>(null) }
    var qty by remember { mutableStateOf(ask.qty ?: 0.0) }
    // An amount brought from the bag that is none of the usual ones is shown as a typed one: it can be seen and changed
    val own = remember {
        val q = ask.qty
        val i = asked
        if (q == null || q <= 0.0001 || i == null) false
        else {
            val usual = if (i.unit in measured) portions(i.unit) else listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0)
            val toFull = (state.fullOf(i) ?: 0.0) - state.carried(state.pieces(i))
            usual.none { kotlin.math.abs(it - q) < 0.0001 } && kotlin.math.abs(toFull - q) > 0.0001
        }
    }
    var qtyTyped by remember { mutableStateOf(if (own) Money.fmt(ask.qty ?: 0.0) else "") }
    var typing by remember { mutableStateOf(own) }
    var eaten by remember { mutableStateOf(0.0) }
    var tune by remember { mutableStateOf(false) }
    // Things of this purchase that are already put down
    val done = remember { mutableStateListOf<Bought>() }
    var price by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(state.lastCurrency) }
    var place by remember { mutableStateOf("") }
    BackHandler { onClose() }

    val water = mode == BuyAsk.WATER
    val thing = thingOf(state, name, mode, cat, unit)
    val fresh = thing != null && thing.id == 0L
    val eats = thing != null && thing.consumable && (thing.cat == ItemCat.FOOD || thing.cat == ItemCat.WATER)
    val have = thing?.takeIf { it.id != 0L }?.let { state.carried(state.pieces(it)) } ?: 0.0
    val full = thing?.takeIf { it.id != 0L && it.consumable }?.let { state.fullOf(it) } ?: 0.0
    val u = thing?.unit ?: "шт"
    val eat = minOf(eaten, qty)
    fun clearThing() { name = ""; cat = null; unit = null; qty = 0.0; qtyTyped = ""; typing = false; eaten = 0.0; tune = false }
    fun current(): Bought? = thing?.takeIf { qty > 0.0001 }?.let { Bought(it, qty, eat) }
    val all = done + listOfNotNull(current())
    val paid = price.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && mode == BuyAsk.BOUGHT }

    // What to offer under the name: the bag first, then what was bought before, then the usual road food
    val hints = remember(state.version, name, mode, done.size) {
        val t = name.trim().lowercase()
        val taken = done.map { it.item.name.lowercase() }.toSet()
        val last = state.moves.filter { it.kind == "buy" || it.kind == "add" }.groupBy { it.itemId }.mapValues { (_, l) -> l.maxOf { it.time } }
        val mine = state.stacks().filter { if (water) it.cat == ItemCat.WATER else it.consumable }
            .sortedWith(compareBy<Item>({ if (it.cat == ItemCat.FOOD || it.cat == ItemCat.WATER) 0 else 1 }, { -(last[it.id] ?: 0L) }, { it.name.lowercase() }))
            .map { Triple(it.emoji, it.name, true) }
        val past = if (water) emptyList() else state.entries.asSequence()
            .filter { it.type == EntryType.FOOD && (it.sub in Forage.bought || it.sub in Forage.free) && it.title.isNotBlank() && it.title.trim().lowercase() !in Forage.notFood }
            .sortedByDescending { it.time }.map { it.title.trim() }.distinctBy { it.lowercase() }.take(6)
            .map { Triple(Catalog.like(it)?.emoji ?: ItemCat.FOOD.emoji, it, false) }.toList()
        val known = Catalog.suggest(name, if (water) ItemCat.WATER else ItemCat.FOOD, emptySet(), 24)
            .filter { if (water) it.cat == ItemCat.WATER else it.cat == ItemCat.FOOD || it.cat == ItemCat.WATER || t.isNotEmpty() }
            .map { Triple(it.emoji, it.name, false) }
        (mine + past + known).distinctBy { it.second.lowercase() }
            .filter { it.second.lowercase() !in taken && !it.second.equals(name.trim(), true) }
            .filter { t.isEmpty() || t in it.second.lowercase() }
            .sortedBy { if (t.isNotEmpty() && it.second.lowercase().startsWith(t)) 0 else 1 }
            .take(if (t.isEmpty()) 10 else 8)
    }

    fun write() {
        val list = all
        if (list.isEmpty()) return
        scope.launch {
            val undo = state.purchase(list, paid, currency, place, mode)
            list.filter { it.item.id == 0L }.forEach { Catalog.learn(ctx, it.item) }
            Sfx.play(if (list.any { it.eaten > 0.0001 }) Sfx.Kind.EAT else Sfx.Kind.ADD)
            val lead = when (mode) { BuyAsk.WATER -> "🚰 Набрал"; BuyAsk.FREE -> "🎁 Бесплатно"; else -> "🛒 Купил" }
            val words = list.joinToString { b ->
                val left = b.qty - b.eaten
                b.item.name + " " + qtyText(b.qty, b.item.unit) + when {
                    b.eaten <= 0.0001 -> ""
                    left <= 0.0001 -> if (b.item.cat == ItemCat.WATER) " (выпил всё)" else " (съел всё)"
                    else -> if (b.item.cat == ItemCat.WATER) " (выпил ${qtyText(b.eaten, b.item.unit)})" else " (съел ${qtyText(b.eaten, b.item.unit)})"
                }
            }
            state.say("$lead: $words" + (paid?.let { " · ${Money.fmt(it)} $currency" } ?: ""), undo)
            onClose()
        }
    }

    Surface(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.testTag("buy"), color = scheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(scheme.surfaceContainer).statusBarsPadding().height(56.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text("←", fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable { onClose() }.padding(horizontal = 14.dp, vertical = 8.dp))
                Text(when (mode) { BuyAsk.WATER -> "Набрал воды"; BuyAsk.FREE -> "Досталось бесплатно"; else -> "Купил в дороге" }, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(BuyAsk.BOUGHT to "🛒 Купил", BuyAsk.WATER to "🚰 Набрал воды", BuyAsk.FREE to "🎁 Бесплатно").forEach { (m, l) ->
                        FilterChip(selected = mode == m, onClick = {
                            if (mode != m) {
                                // Another kind of purchase starts from its own usual thing, unless one is already being put down
                                if (done.isEmpty() && asked == null && (m == BuyAsk.WATER || mode == BuyAsk.WATER)) { clearThing(); if (m == BuyAsk.WATER) name = waterName() }
                                mode = m
                            }
                        }, label = { Text(l, fontSize = 13.sp, maxLines = 1) })
                    }
                }
                if (mode == BuyAsk.FREE) Text("Угостили, сорвал, нашёл: цену не спрашиваю.", fontSize = 12.sp, color = scheme.onSurfaceVariant)

                // Things of this purchase that are already put down
                done.forEachIndexed { n, b ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(scheme.surfaceVariant).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(b.item.emoji + " " + b.item.name + " " + qtyText(b.qty, b.item.unit) + (if (b.eaten > 0.0001) ", съел ${qtyText(b.eaten, b.item.unit)}" else ""),
                            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        TextButton(onClick = { done.removeAt(n) }) { androidx.compose.material3.Text("✕") }
                    }
                }

                Head(if (water) "КУДА НАБРАЛ" else "ЧТО")
                OutlinedTextField(
                    value = name, onValueChange = { name = it; cat = null; unit = null; tune = false }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("buy-name"),
                    placeholder = { Text(if (water) "Вода" else "Пирожок, вода, батончик…") },
                    leadingIcon = { androidx.compose.material3.Text(thing?.emoji ?: (if (water) "💧" else "🛒"), fontSize = 22.sp) },
                )
                if (hints.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    hints.forEach { (e, n, mine) ->
                        AssistChip(onClick = { name = n; cat = null; unit = null; tune = false; qty = 0.0; qtyTyped = ""; typing = false; eaten = 0.0 },
                            label = { Text("$e $n", fontSize = 13.sp, maxLines = 1, fontWeight = if (mine) FontWeight.Medium else FontWeight.Normal) })
                    }
                }
                if (thing != null) {
                    if (!fresh) Text(if (have > 0.0001) "Уже лежит в рюкзаке: ${qtyText(have, u)}" else "Есть в рюкзаке, сейчас закончилось", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    else {
                        val k = if (thing.cat == ItemCat.FOOD) Kcal.per(thing) else thing.kcalPer
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Новая вещь: положу в «${thing.cat.label}»" + (k?.takeIf { it > 0 }?.let { ", ≈${Money.fmt(Math.round(it * 100) / 100.0)} ккал в 1 $u" } ?: ""),
                                fontSize = 13.sp, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            TextButton(onClick = { tune = !tune }) { Text(if (tune) "Готово" else "Поправить", fontSize = 13.sp) }
                        }
                        if (tune) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                ItemCat.entries.forEach { c -> FilterChip(selected = thing.cat == c, onClick = { cat = c; qty = 0.0; eaten = 0.0 }, label = { Text("${c.emoji} ${c.label}", fontSize = 12.sp) }) }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                listOf("шт", "г", "кг", "мл", "л", "пачка", "порция").forEach { x -> FilterChip(selected = u == x, onClick = { unit = x; qty = 0.0; eaten = 0.0 }, label = { Text(x, fontSize = 12.sp) }) }
                            }
                        }
                    }

                    Head("СКОЛЬКО")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        // A bottle is filled to the top more often than by a number
                        if (thing.consumable && full > have + 0.0001) FilterChip(selected = !typing && kotlin.math.abs(qty - (full - have)) < 0.0001, onClick = { qty = full - have; typing = false; eaten = 0.0 },
                            label = { Text("До полной: +${qtyText(full - have, u)}", fontSize = 13.sp) })
                        (if (u in measured) portions(u) else listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0)).forEach { p ->
                            FilterChip(selected = !typing && kotlin.math.abs(qty - p) < 0.0001, onClick = { qty = p; typing = false; eaten = minOf(eaten, p) },
                                label = { Text(if (u in measured) qtyText(p, u) else Money.fmt(p), fontSize = 14.sp) })
                        }
                        FilterChip(selected = typing, onClick = { typing = true; qtyTyped = if (qty > 0) Money.fmt(qty) else ""; }, label = { Text("другое", fontSize = 13.sp) })
                    }
                    if (typing) OutlinedTextField(
                        value = qtyTyped, onValueChange = { v -> qtyTyped = v.filter { it.isDigit() || it == '.' || it == ',' }; qty = qtyTyped.replace(',', '.').toDoubleOrNull() ?: 0.0; eaten = minOf(eaten, qty) },
                        label = { Text("Сколько, $u") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(180.dp),
                    )

                    if (eats && qty > 0.0001) {
                        val drink = thing.cat == ItemCat.WATER
                        Head(if (drink) "ВЫПИЛ СРАЗУ" else "СЪЕЛ СРАЗУ")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            FilterChip(selected = eat <= 0.0001, onClick = { eaten = 0.0 }, label = { Text("ничего", fontSize = 14.sp) })
                            if (u in measured) { if (qty > 0.0001) FilterChip(selected = kotlin.math.abs(eat - qty / 2) < 0.0001, onClick = { eaten = qty / 2 }, label = { Text("половину", fontSize = 14.sp) }) }
                            else listOf(1.0, 2.0, 3.0).filter { it < qty - 0.0001 }.forEach { p ->
                                FilterChip(selected = kotlin.math.abs(eat - p) < 0.0001, onClick = { eaten = p }, label = { Text(Money.fmt(p), fontSize = 14.sp) })
                            }
                            FilterChip(selected = eat >= qty - 0.0001, onClick = { eaten = qty }, label = { Text("всё", fontSize = 14.sp) })
                        }
                        val k = (if (thing.cat == ItemCat.FOOD) Kcal.per(thing) else thing.kcalPer)?.let { (it * eat).toInt() }?.takeIf { it > 0 }
                        Text(
                            when {
                                eat <= 0.0001 -> "Всё пойдёт в рюкзак: ${qtyText(qty, u)}."
                                eat >= qty - 0.0001 -> (if (drink) "Выпил всё: в рюкзак ничего не кладу." else "Съел всё: в рюкзак ничего не кладу.") + (k?.let { " Запишу ≈$it ккал." } ?: "")
                                else -> "В рюкзак пойдёт ${qtyText(qty - eat, u)}. " + (if (drink) "Выпил" else "Съел") + " ${qtyText(eat, u)}" + (k?.let { ": запишу ≈$it ккал." } ?: ".")
                            },
                            fontSize = 13.sp, color = scheme.onSurfaceVariant,
                        )
                    }
                }

                if (mode == BuyAsk.BOUGHT) {
                    Head("ЗАПЛАТИЛ (можно пусто)")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = price, onValueChange = { v -> price = v.filter { it.isDigit() || it == '.' || it == ',' } }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(120.dp).testTag("buy-price"),
                        )
                        Money.currencies.forEach { c -> FilterChip(selected = currency == c, onClick = { currency = c }, label = { Text(c, fontSize = 13.sp) }) }
                    }
                    if (paid != null && all.size == 1 && all[0].qty > 1.0001 && all[0].item.unit !in measured)
                        Text("Выходит ${Money.fmt(Math.round(paid / all[0].qty * 100) / 100.0)} $currency за 1 ${all[0].item.unit}", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                }
                Head("ГДЕ (можно пусто)")
                OutlinedTextField(value = place, onValueChange = { place = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(if (water) "Родник, колонка, кафе…" else "Магазин, рынок, кафе…") })

                if (!water) TextButton(enabled = current() != null, onClick = { current()?.let { done += it }; clearThing() }) { Text("＋ Ещё вещь из этой покупки") }
            }

            // What will happen, in one line, and the one button
            Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer).navigationBarsPadding().imePadding().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (all.isNotEmpty()) {
                    val one = all.singleOrNull()
                    val stays = all.filter { it.qty - it.eaten > 0.0001 }
                    val ate = all.filter { it.eaten > 0.0001 }
                    val kcal = ate.sumOf { b -> ((if (b.item.cat == ItemCat.FOOD) Kcal.per(b.item) else b.item.kcalPer) ?: 0.0) * b.eaten }.toInt()
                    val parts = listOfNotNull(
                        if (stays.isEmpty()) null else if (one != null) "🎒 в рюкзак ${qtyText(one.qty - one.eaten, one.item.unit)}" else "🎒 в рюкзак вещей: ${stays.size}",
                        if (ate.isEmpty()) null else (if (one != null) "😋 сразу ${qtyText(one.eaten, one.item.unit)}" else "😋 сразу: ${ate.size}") + (if (kcal > 0) ", ≈$kcal ккал" else ""),
                        paid?.let { "💸 ${Money.fmt(it)} $currency" },
                    )
                    androidx.compose.material3.Text(parts.joinToString(" · ") { Lang.tr(it) }, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    enabled = all.isNotEmpty(), onClick = { write() }, modifier = Modifier.fillMaxWidth().height(54.dp).testTag("buy-done"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White),
                ) {
                    Text(if (all.isNotEmpty()) "Готово: записать" else if (thing == null) (if (water) "Сначала выбери, куда набрал" else "Сначала напиши, что купил") else "Сначала выбери, сколько",
                        fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}
