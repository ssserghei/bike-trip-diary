package md.serghei.tripdiary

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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(EntryType.FOOD, EntryType.WATER, EntryType.SUPPLY, EntryType.EXPENSE, EntryType.NOTE, EntryType.STAGE, EntryType.CAMP,
                EntryType.SPRING, EntryType.SHOP, EntryType.DANGER, EntryType.SURFACE, EntryType.WEATHER).forEach { t ->
                AssistChip(onClick = { state.editing = Entry(type = t) }, label = { Text("+ ${t.emoji} ${t.label}") })
            }
        }
        HorizontalDivider()
        if (own.isEmpty()) {
            Text(
                "Записей пока нет. Нажми «+ 🍞 Еда» или «+ 💧 Вода» вверху — место и время подставятся сами.",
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
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Text(Fmt.date(day), fontWeight = FontWeight.Bold)
                            Text("🔥 $kcal ккал   💧 ${Fmt.liters(water)}" + (if (money.isNotEmpty()) "   💰 $money" else ""), fontSize = 14.sp)
                        }
                    }
                }
                items(list.sortedByDescending { it.time }, key = { it.id }) { e ->
                    Row(
                        Modifier.fillMaxWidth().clickable { state.editing = e }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(Fmt.time(e.time), Modifier.padding(end = 10.dp), fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.outline)
                        Column(Modifier.weight(1f)) {
                            Text("${e.type.emoji} ${e.displayTitle()}", fontWeight = FontWeight.Medium)
                            val details = buildList {
                                if (e.sub.isNotBlank() && e.sub != e.title) add(e.sub)
                                e.kcal?.let { add("$it ккал") }
                                e.waterMl?.let { add("$it мл") }
                                e.qty?.let { add("×" + Money.fmt(it)) }
                                e.price?.let { add(Money.fmt(it) + " " + e.currency) }
                                if (e.place.isNotBlank()) add(e.place)
                                if (!e.hasLocation) add("без места")
                            }.joinToString(" · ")
                            if (details.isNotEmpty()) Text(details, fontSize = 14.sp)
                            if (e.note.isNotBlank()) Text(e.note, fontSize = 13.sp, maxLines = 3)
                            if (e.photos.isNotEmpty()) {
                                Row(
                                    Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) { e.photos.forEach { p -> Thumb(p, 64) { viewPhoto = p } } }
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    viewPhoto?.let { PhotoViewer(it) { viewPhoto = null } }
}
