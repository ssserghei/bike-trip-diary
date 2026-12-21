package md.serghei.tripdiary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** What a top-level tile of the report sheet does. */
private sealed class Tile(val emoji: String, val label: String, val color: Int) {
    /** Opens a second level with the type's kinds; one tap there saves the event. */
    class Kinds(val type: EntryType) : Tile(type.emoji, type.label, type.color)
    /** Opens the full form (food, water, money — they need numbers). */
    class Form(val type: EntryType) : Tile(type.emoji, type.label, type.color)
    object Photo : Tile("📷", "Фото", 0xFF6A1B9A.toInt())
    object Note : Tile("📝", "Заметка", 0xFF6A1B9A.toInt())
    object Bag : Tile("🎒", "Из рюкзака", 0xFF5D4037.toInt())
}

private val tiles = listOf(
    Tile.Kinds(EntryType.WEATHER),
    Tile.Kinds(EntryType.SURFACE),
    Tile.Kinds(EntryType.DANGER),
    Tile.Kinds(EntryType.REST),
    Tile.Kinds(EntryType.FORAGE),
    Tile.Bag,
    Tile.Photo,
    Tile.Note,
    Tile.Kinds(EntryType.SPRING),
    Tile.Kinds(EntryType.CAMP),
    Tile.Kinds(EntryType.SHOP),
    Tile.Form(EntryType.FOOD),
    Tile.Form(EntryType.WATER),
    Tile.Kinds(EntryType.SUPPLY),
    Tile.Form(EntryType.EXPENSE),
    Tile.Form(EntryType.STAGE),
)

/**
 * Waze-style "report" button content: big tiles, the second level saves the event
 * at the current position in one tap, no typing.
 */
@Composable
fun ReportSheet(state: AppState, onPhoto: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var open by remember { mutableStateOf<EntryType?>(null) }
    var bag by remember { mutableStateOf(false) }

    fun here(): Pair<Double?, Double?> {
        val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 120_000 }
            ?: Locator.lastKnown(ctx)
        return loc?.latitude to loc?.longitude
    }

    fun quickSave(type: EntryType, sub: String) {
        val (lat, lon) = here()
        if (type == EntryType.SURFACE) {
            Recorder.surface = sub
            Recorder.prefs(ctx).edit().putString("surface", sub).apply()
        }
        scope.launch {
            if (type == EntryType.FORAGE) {
                // Eaten on the spot, past the backpack: an ordinary food entry, free, with rough calories
                val kcal = Forage.kcal(sub)
                state.save(Entry(type = EntryType.FOOD, sub = Forage.MARK, title = sub.substringBefore(" ("), kcal = kcal,
                    place = "нашёл по пути", lat = lat, lon = lon))
                state.message = "${subEmoji[sub] ?: "🥒"} $sub — съел на ходу, ~$kcal ккал" + (if (lat == null) " (без места: нет GPS)" else "")
                Sfx.play(Sfx.Kind.EAT)
                return@launch
            }
            state.save(Entry(type = type, sub = sub, title = sub, lat = lat, lon = lon,
                qty = if (type == EntryType.SUPPLY) 1.0 else null))
            state.message = "${subEmoji[sub] ?: type.emoji} $sub — отмечено" + (if (lat == null) " (без места: нет GPS)" else "")
        }
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 24.dp),
        ) {
            val type = open
            if (bag) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                    TextButton(onClick = { bag = false }) { Text("← Назад") }
                    Text("🎒 Что взял?", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
                val stock = state.stock()
                val list = state.items.filter { it.cat.consumable && (stock[it.id] ?: 0.0) > 0.0001 }
                if (list.isEmpty()) Text("В рюкзаке нет еды и расходников. Добавь их на вкладке «Рюкзак».")
                Grid {
                    list.forEach { item ->
                        val portion = when (item.unit) { "г" -> 100.0; "мл" -> 500.0; else -> 1.0 }
                        BigTile(item.emoji, "${item.name}\n−${Money.fmt(portion)} ${item.unit}", Color(0xFF5D4037)) {
                            scope.launch {
                                state.take(item, minOf(portion, stock[item.id] ?: portion))
                                state.message = "${item.emoji} ${item.name} — взял из рюкзака"
                            }
                            onDismiss()
                        }
                    }
                }
            } else if (type == null) {
                Text("Что случилось?", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(bottom = 12.dp))
                Grid {
                    tiles.forEach { t ->
                        BigTile(t.emoji, t.label, Color(t.color)) {
                            when (t) {
                                is Tile.Kinds -> open = t.type
                                Tile.Bag -> bag = true
                                is Tile.Form -> { onDismiss(); state.editing = Entry(type = t.type) }
                                Tile.Photo -> { onDismiss(); onPhoto() }
                                Tile.Note -> {
                                    val (lat, lon) = here()
                                    onDismiss(); state.editing = Entry(type = EntryType.NOTE, lat = lat, lon = lon)
                                }
                            }
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                    TextButton(onClick = { open = null }) { Text("← Назад") }
                    Text("${type.emoji} ${type.label}", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
                Grid {
                    type.subtypes.forEach { s ->
                        val selected = type == EntryType.SURFACE && Recorder.surface == s
                        BigTile(subEmoji[s] ?: type.emoji, s, Color(type.color), highlight = selected) { quickSave(type, s) }
                    }
                    BigTile("✏️", if (type == EntryType.FORAGE) "Другое…" else "Подробнее…", Color(0xFF757575)) {
                        val (lat, lon) = here()
                        onDismiss()
                        state.editing = if (type == EntryType.FORAGE) Entry(type = EntryType.FOOD, sub = Forage.MARK, place = "нашёл по пути", lat = lat, lon = lon)
                            else Entry(type = type, lat = lat, lon = lon)
                    }
                }
            }
        }
    }
}

@Composable
private fun Grid(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        maxItemsInEachRow = 3,
    ) { content() }
}

@Composable
private fun BigTile(emoji: String, label: String, color: Color, highlight: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.size(width = 104.dp, height = 112.dp).clip(RoundedCornerShape(16.dp)).clickable { onClick() }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            emoji, fontSize = 34.sp, textAlign = TextAlign.Center,
            modifier = Modifier.size(68.dp).clip(CircleShape)
                .background(if (highlight) color else color.copy(alpha = 0.18f))
                .padding(top = 10.dp),
        )
        Text(label, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.height(40.dp).padding(top = 4.dp))
    }
}
