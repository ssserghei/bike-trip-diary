package md.serghei.tripdiary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What can be done with a thing besides eating it and buying more: thrown away, handed to a companion, left on the ground.
 * Eating and drinking is the slider of the bag (QuickPanel.kt), buying and filling up is «Купил в дороге» (BuyScreen.kt).
 */
enum class BagMode(val title: String, val emoji: String) {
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

/** Asks "how much" of a thing leaves the bag, then does the action. [preset] is an amount already chosen elsewhere. */
@Composable
fun AmountDialog(state: AppState, item: Item, mode: BagMode, preset: Double? = null, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val inBag = state.inBag(item)
    var amount by remember {
        val usual = portions(item.unit)[if (item.unit == "г" || item.unit == "мл") 1 else 0]
        // Nothing can leave the bag in a bigger amount than it holds
        mutableStateOf(Money.fmt(Math.round((preset ?: minOf(usual, inBag)) * 100) / 100.0))
    }
    var why by remember { mutableStateOf("") }
    var mate by remember { mutableStateOf(Party.mates.firstOrNull()) }
    val typed = amount.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val q = typed?.let { minOf(it, inBag) }?.takeIf { it > 0.0001 }
    val title = when (mode) {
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
                if (mode == BagMode.LOSE && item.consumable) Text("Выбросишь всё до конца, и вещь уйдёт из раскладки.", fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    portions(item.unit).filter { it <= inBag + 0.0001 }.forEach { p ->
                        AssistChip(onClick = { amount = Money.fmt(p) }, label = { Text("${Money.fmt(p)} ${item.unit}") })
                    }
                    if (inBag > 0) AssistChip(onClick = { amount = Money.fmt(Math.round(inBag * 100) / 100.0) }, label = { Text("всё") })
                }
                OutlinedTextField(
                    value = amount, onValueChange = { v -> amount = v.filter { it.isDigit() || it == '.' || it == ',' } },
                    label = { Text("Сколько, ${item.unit}") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (typed != null && typed > inBag + 0.0001) {
                    Text("В рюкзаке только ${Money.fmt(Math.round(inBag * 100) / 100.0)} ${item.unit}: возьму всё, что есть.", fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.error)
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
