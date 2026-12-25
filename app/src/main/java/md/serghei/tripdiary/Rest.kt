package md.serghei.tripdiary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * A stop on the way: everything eaten and drunk is marked on one screen. Each thing has a slider «сколько осталось»,
 * one button writes it all down at once, and the message at the top takes it back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestSheet(state: AppState, onBuy: () -> Unit, onSnack: () -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Drinks first, then what was eaten most recently: the same few things are taken day after day
    val used = remember(state.version) { state.moves.filter { it.kind == "use" }.groupBy { it.itemId }.mapValues { (_, l) -> l.maxOf { it.time } } }
    val all = remember(state.version) {
        state.items.filter { it.cat.consumable && state.carried(listOf(it)) > 0.0001 }
            .sortedWith(compareBy<Item>({ if (it.cat == ItemCat.WATER) 0 else 1 }, { -(used[it.id] ?: 0L) }, { it.name.lowercase() }))
    }
    val food = all.filter { it.cat == ItemCat.WATER || it.cat == ItemCat.FOOD }
    val rest = all.filter { it.cat != ItemCat.WATER && it.cat != ItemCat.FOOD }
    var more by remember { mutableStateOf(false) }
    var sipSet by remember { mutableStateOf(false) }
    /** Item id → what will be left of it. A thing that is not here was not touched. */
    val left = remember { mutableStateMapOf<Long, Double>() }
    val changes = all.mapNotNull { i ->
        val have = state.carried(listOf(i))
        val v = left[i.id] ?: return@mapNotNull null
        (i to have - v).takeIf { it.second > 0.0001 }
    }
    val kcal = changes.sumOf { (i, q) -> (Kcal.per(i) ?: 0.0) * q }.toInt()
    val ml = changes.sumOf { (i, q) -> if (i.cat == ItemCat.WATER) (state.mlPer(i) ?: 0.0) * q else 0.0 }.toInt()

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("⛺ Привал", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("Сдвинь ползунок туда, сколько осталось. Всё запишу в дневник разом.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Only the list scrolls: with six things in the bag the button that writes it all down used to lie below the screen
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (all.isEmpty()) Text("В рюкзаке сейчас нет еды и воды. Если что-то купил или набрал воды, отметь это кнопкой ниже.", fontSize = 14.sp)
                food.forEach { i -> RestRow(state, i, left[i.id]) { left[i.id] = it } }
                if (rest.isNotEmpty()) {
                    TextButton(onClick = { more = !more }) { Text(if (more) "Аптечка и расходники ▴" else "Аптечка и расходники (${rest.size}) ▾") }
                    if (more) rest.forEach { i -> RestRow(state, i, left[i.id]) { left[i.id] = it } }
                }
            }
            if (changes.isNotEmpty() && (kcal > 0 || ml > 0)) {
                val parts = listOfNotNull(if (ml > 0) "💧 $ml мл" else null, if (kcal > 0) "🔥 $kcal ккал" else null)
                androidx.compose.material3.Text(parts.joinToString("   ") { Lang.tr(it) }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Button(
                enabled = changes.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32), contentColor = Color.White),
                onClick = {
                    val list = changes
                    scope.launch {
                        val u = state.takeAll(list)
                        Sfx.play(Sfx.Kind.EAT)
                        state.say("⛺ Привал: " + list.joinToString { (i, q) -> "${i.name} −${qtyText(q, i.unit)}" }, u)
                        onClose()
                    }
                },
            ) { Text(if (changes.isEmpty()) "Сначала сдвинь ползунок" else "Готово: записать (${changes.size})", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBuy, modifier = Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                    Text("🛒 Купил, набрал воды", fontSize = 13.sp, maxLines = 1)
                }
                OutlinedButton(onClick = onSnack, modifier = Modifier.weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp)) {
                    Text("🍽 Съел не из рюкзака", fontSize = 13.sp, maxLines = 1)
                }
            }
            // The map has no «Глоток» button any more; the size of a sip still serves the button in the recording's notification
            TextButton(onClick = { sipSet = true }, modifier = Modifier.fillMaxWidth()) { Text("💧 Привычный глоток: ${state.sipMl} мл", fontSize = 13.sp) }
        }
    }
    if (sipSet) SipDialog(state) { sipSet = false }
}

/** One thing at a stop: how much there was, and a slider down to what is left now. */
@Composable
private fun RestRow(state: AppState, item: Item, now: Double?, onChange: (Double) -> Unit) {
    val have = state.carried(listOf(item))
    val v = (now ?: have).coerceIn(0.0, have)
    val gone = have - v
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.emoji, fontSize = 24.sp, modifier = Modifier.width(38.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (gone > 0.0001) "−${qtyText(gone, item.unit)}, останется ${qtyText(v, item.unit)}" else "в рюкзаке ${qtyText(have, item.unit)}",
                    fontSize = 12.sp, fontWeight = if (gone > 0.0001) FontWeight.Bold else FontWeight.Normal,
                    color = if (gone > 0.0001) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (gone > 0.0001) TextButton(onClick = { onChange(have) }) { Text("Сброс", fontSize = 12.sp) }
        }
        AmountSlider(v, have, stepOf(item.unit, have), grow = false, modifier = Modifier.fillMaxWidth()) { onChange(it.coerceIn(0.0, have)) }
    }
}

/** The usual sip of the «Глоток» button in the recording's notification: how much, and from what. Opened from a stop. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SipDialog(state: AppState, onClose: () -> Unit) {
    var ml by remember { mutableStateOf(state.sipMl) }
    var src by remember { mutableStateOf(state.sipItem) }
    val drinks = remember(state.version) { state.drinks() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("💧 Привычный глоток") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Кнопка «💧 Глоток» в уведомлении записи пишет за одно касание столько:", fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(100, 150, 200, 250, 330, 500).forEach { n ->
                        FilterChip(selected = ml == n, onClick = { ml = n }, label = { Text("$n мл") })
                    }
                }
                Text("Откуда пить:", fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = src == 0L || drinks.none { it.id == src }, onClick = { src = 0L }, label = { Text("Вода, где её больше") })
                    drinks.forEach { d ->
                        FilterChip(selected = src == d.id, onClick = { src = d.id }, label = { Text("${d.emoji} ${d.name}") })
                    }
                }
                Text("Пьётся то, что в рюкзаке записано в мл или л. Если воды в рюкзаке нет, глоток запишется только в дневник. " +
                    "Каждый глоток можно сразу отменить в сообщении вверху экрана.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { state.sipMl = ml; state.sipItem = src; onClose() }) { Text("Сохранить", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}
