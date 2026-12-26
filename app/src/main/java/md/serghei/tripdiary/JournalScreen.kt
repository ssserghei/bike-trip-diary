package md.serghei.tripdiary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun JournalScreen(state: AppState) {
    var viewPhoto by remember { mutableStateOf<String?>(null) }
    val own = state.entries.filter { !it.imported }
    val byDay = own.groupBy { Fmt.day(it.time) }.entries.sortedByDescending { it.key }

    Column(Modifier.fillMaxSize()) {
        // Four frequent records at hand, the rest one tap further
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp)) {
            @Composable
            fun Add(emoji: String, name: String, color: Int, onClick: () -> Unit) = Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { onClick() },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RoundIcon(emoji, Color(color), 52.dp)
                Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
            fun new(t: EntryType) { state.editing = Entry(type = t) }
            Add("🍞", "Еда", EntryType.FOOD.color) { new(EntryType.FOOD) }
            Add("💧", "Вода", EntryType.WATER.color) { new(EntryType.WATER) }
            Add("💸", "Расход", EntryType.EXPENSE.color) { new(EntryType.EXPENSE) }
            Add("📷", "Заметка", EntryType.NOTE.color) { new(EntryType.NOTE) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                var menu by remember { mutableStateOf(false) }
                Row { Add("＋", "Другое", EntryType.POI.color) { menu = true } }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    listOf(EntryType.SUPPLY, EntryType.CAMP, EntryType.SPRING, EntryType.SHOP, EntryType.DANGER,
                        EntryType.SURFACE, EntryType.WEATHER, EntryType.STAGE).forEach { t ->
                        DropdownMenuItem(text = { Text("${t.emoji} ${t.label}") }, onClick = { menu = false; new(t) })
                    }
                }
            }
        }
        if (own.isEmpty()) {
            Text(
                "Записей пока нет. Нажми «🍞 Еда» или «💧 Вода» вверху — место и время подставятся сами.",
                Modifier.padding(24.dp),
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            byDay.forEach { (day, list) ->
                item(key = "h$day") {
                    val kcal = list.sumOf { it.kcal ?: 0 }
                    val water = list.sumOf { it.waterMl ?: 0 }
                    val money = Money.byCurrency(list)
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                        FlowRow(
                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val today = java.time.LocalDate.now()
                            Row {
                                if (day == today) Text("Сегодня", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(end = 6.dp))
                                if (day == today.minusDays(1)) Text("Вчера", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(end = 6.dp))
                                Text(Fmt.date(day), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Text("🔥 $kcal   💧 ${Fmt.liters(water)}" + (if (money.isNotEmpty()) "   💰 $money" else ""), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                items(list.sortedByDescending { it.time }, key = { it.id }) { e ->
                    Row(
                        Modifier.fillMaxWidth().clickable { state.editing = e }.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The main number stands on the right, so that a column of them is easy to compare
                        val main: Pair<String, String>? = when {
                            e.kcal != null -> (e.kcalText() ?: "") to "ккал"
                            e.waterMl != null -> "${e.waterMl}" to "мл"
                            e.qty != null -> "×" + Money.fmt(e.qty) to ""
                            e.price != null -> Money.fmt(e.price) to e.currency
                            else -> null
                        }
                        if (e.type == EntryType.BEAST) Box(
                            Modifier.size(38.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(e.type.color).copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) { BeastPicture(Beasts.pictureOf(e), 28.dp) }
                        else RoundIcon(e.type.emoji, Color(e.type.color))
                        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                            Text(e.displayTitle(), fontWeight = FontWeight.Medium)
                            val details = buildList {
                                add(Fmt.time(e.time))
                                if (e.sub.isNotBlank() && e.sub != e.title) add(e.sub)
                                if (e.kcal != null) e.waterMl?.let { add("$it мл") }
                                if (e.kcal != null || e.waterMl != null) e.qty?.let { add("×" + Money.fmt(it)) }
                                if (e.kcal != null || e.waterMl != null || e.qty != null) e.price?.let { add(Money.fmt(it) + " " + e.currency) }
                                if (e.place.isNotBlank()) add(e.place)
                                if (!e.hasLocation) add("без места")
                            }.joinToString(" · ")
                            Text(details, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (e.note.isNotBlank()) Text(e.note, fontSize = 13.sp, maxLines = 3)
                            if (e.photos.isNotEmpty()) {
                                Row(
                                    Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) { e.photos.forEach { p -> Thumb(p, 64) { viewPhoto = p } } }
                            }
                        }
                        main?.let { (n, unit) ->
                            androidx.compose.material3.Text(n, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            if (unit.isNotEmpty()) Text(unit, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
        }
    }
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
}
