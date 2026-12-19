package md.serghei.tripdiary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Totals for one day or one stage. */
class Period(
    val title: String,
    val subtitle: String,
    val kcal: Int,
    val waterMl: Int,
    val foodCount: Int,
    val stats: Geo.Stats,
    val places: List<String>,
)

@Composable
fun SummaryScreen(state: AppState) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var days by remember { mutableStateOf<List<Period>>(emptyList()) }
    var stages by remember { mutableStateOf<List<Period>>(emptyList()) }
    var total by remember { mutableStateOf<Period?>(null) }

    LaunchedEffect(state.version) {
        val done = state.donePoints()
        val own = state.entries.filter { !it.imported }
        val r = withContext(Dispatchers.Default) { compute(own, done) }
        days = r.first; stages = r.second; total = r.third
    }

    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(8.dp)) {
            listOf("По дням", "По этапам").forEachIndexed { i, label ->
                SegmentedButton(
                    selected = mode == i, onClick = { mode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                ) { Text(label) }
            }
        }
        val list = if (mode == 0) days else stages
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            total?.let { t -> item { PeriodCard(t, highlight = true) } }
            if (mode == 1 && stages.isEmpty()) {
                item {
                    Text(
                        "Этапов пока нет. В дневнике добавь «🏁 Начало этапа» в момент старта этапа " +
                            "(например, утром каждого перегона или у каждого крупного города). " +
                            "Этап длится до следующей такой отметки.",
                        Modifier.padding(16.dp),
                    )
                }
            }
            if (mode == 0 && days.isEmpty()) {
                item { Text("Пока нет ни записей, ни пройденных треков.", Modifier.padding(16.dp)) }
            }
            items(list) { PeriodCard(it) }
        }
    }
}

@Composable
private fun PeriodCard(p: Period, highlight: Boolean = false) {
    Card(
        colors = if (highlight) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.cardColors(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(p.title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (p.subtitle.isNotBlank()) Text(p.subtitle, fontSize = 13.sp)
            Text("🔥 ${p.kcal} ккал (${p.foodCount} приём.)    💧 ${Fmt.liters(p.waterMl)}")
            val s = p.stats
            if (s.distM > 0) {
                val perKm = if (s.distM > 1000) " · ${(p.kcal / (s.distM / 1000)).toInt()} ккал/км" else ""
                Text("🚴 ${Fmt.km(s.distM)} · в движении ${Fmt.duration(s.movingSec)} · ↗ ${s.ascentM.toInt()} м$perKm")
            }
            if (p.places.isNotEmpty()) Text("🏪 " + p.places.joinToString(", "), fontSize = 13.sp)
        }
    }
}

private fun dayStart(d: LocalDate) = d.atStartOfDay(Fmt.zone).toInstant().toEpochMilli()

private fun period(title: String, subtitle: String, list: List<Entry>, done: List<TrackPoints>, from: Long, to: Long) =
    Period(
        title, subtitle,
        kcal = list.sumOf { it.kcal ?: 0 },
        waterMl = list.sumOf { it.waterMl ?: 0 },
        foodCount = list.count { it.type == EntryType.FOOD },
        stats = Geo.stats(done, from, to),
        places = list.filter { it.type == EntryType.FOOD || it.type == EntryType.WATER }
            .map { it.place.trim() }.filter { it.isNotEmpty() }.distinct(),
    )

private fun compute(own: List<Entry>, done: List<TrackPoints>): Triple<List<Period>, List<Period>, Period?> {
    // Days that have entries or recorded track points
    val daySet = own.map { Fmt.day(it.time) }.toMutableSet()
    for (p in done) {
        if (!p.hasTime) continue
        var i = 0
        while (i < p.size) { daySet += Fmt.day(p.time[i]); i += 30 }
        daySet += Fmt.day(p.time[p.size - 1])
    }
    val days = daySet.sortedDescending().map { d ->
        val from = dayStart(d); val to = dayStart(d.plusDays(1))
        period(Fmt.date(d), "", own.filter { it.time in from until to }, done, from, to)
    }

    val marks = own.filter { it.type == EntryType.STAGE }.sortedBy { it.time }
    val stages = marks.mapIndexed { i, m ->
        val from = m.time
        val to = marks.getOrNull(i + 1)?.time ?: Long.MAX_VALUE
        val end = if (to == Long.MAX_VALUE) "сейчас" else Fmt.dateTime(to)
        period(
            "🏁 Этап ${i + 1}: ${m.displayTitle()}",
            "${Fmt.dateTime(from)} → $end",
            own.filter { it.time in from until to }, done, from, to,
        )
    }.reversed()

    val total = if (own.isEmpty() && done.none { it.hasTime }) null
    else period("Всего за поездку", "${daySet.size} дн.", own, done, 0L, Long.MAX_VALUE)
    return Triple(days, stages, total)
}
