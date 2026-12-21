package md.serghei.tripdiary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Totals for one day or one stage. */
class Period(
    val title: String,
    val subtitle: String,
    val shortLabel: String,
    val entries: List<Entry>,
    val stats: Geo.Stats,
    val surfaces: Map<String, Double>,
    val from: Long,
    val to: Long,
    private val toEur: (List<Entry>) -> Double,
) {
    /** Heart rate (average, max) and air temperature (min, max) in this period. */
    val hr: Pair<Int, Int>? = Db.peek()?.samples("hr", from, to)?.second
        ?.takeIf { it.isNotEmpty() }?.let { it.average().toInt() to it.max().toInt() }
    /** What went into and out of the bags: item name to (in, out). */
    val bag: List<Triple<String, Double, Double>> = run {
        val db = Db.peek() ?: return@run emptyList()
        val items = db.items().associateBy { it.id }
        db.moves(from, to).filter { it.kind != "wear" }.groupBy { it.itemId }.mapNotNull { (id, l) ->
            val i = items[id] ?: return@mapNotNull null
            Triple("${i.emoji} ${i.name}|${i.unit}", l.filter { it.delta > 0 }.sumOf { it.delta }, -l.filter { it.delta < 0 }.sumOf { it.delta })
        }
    }
    val temp: Pair<Double, Double>? = Db.peek()?.samples("temp", from, to)?.second
        ?.takeIf { it.isNotEmpty() }?.let { it.min() to it.max() }
    val eur = toEur(entries)
    fun eurOf(list: List<Entry>) = toEur(list)
    val kcal = entries.sumOf { it.kcal ?: 0 }
    val waterMl = entries.sumOf { it.waterMl ?: 0 }
    val foods = entries.filter { it.type == EntryType.FOOD }
    val drinks = entries.filter { it.type == EntryType.WATER }
    val spent = entries.filter { it.price != null }
    val supplies = entries.filter { it.type == EntryType.SUPPLY }

    /** "Таблетки ×2 · Гель / батончик ×3" */
    fun suppliesText(): String = supplies.groupBy { it.displayTitle() }
        .map { (name, l) -> "$name ×" + Money.fmt(l.sumOf { it.qty ?: 1.0 }) }
        .joinToString(" · ")
}

/** Totals between two moments of a recorded track (a stretch picked on the map). */
fun segmentPeriod(own: List<Entry>, done: List<TrackPoints>, from: Long, to: Long, rates: Map<String, Double>): Period {
    val end = to + 1
    return Period(
        "📏 Отрезок", "${Fmt.dateTime(from)} → ${Fmt.dateTime(to)}", "",
        own.filter { it.time in from until end }, Geo.stats(done, from, end),
        Geo.surfaceKm(done, Road.marks(own), from, end), from, end,
    ) { list -> eur(list, rates) }
}

@Composable
fun SummaryScreen(state: AppState) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var days by remember { mutableStateOf<List<Period>>(emptyList()) }
    var stages by remember { mutableStateOf<List<Period>>(emptyList()) }
    var total by remember { mutableStateOf<Period?>(null) }

    LaunchedEffect(state.version, state.rates) {
        Recorder.trackId?.let { state.forget(it) } // include what has been recorded so far
        val done = state.donePoints()
        val own = state.entries.filter { !it.imported }
        val rates = state.rates
        val r = withContext(Dispatchers.Default) { computePeriods(own, done) { list -> eur(list, rates) } }
        days = r.first; stages = r.second; total = r.third
    }

    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(8.dp)) {
            listOf("Дни", "Этапы", "Графики", "Герой").forEachIndexed { i, label ->
                SegmentedButton(
                    selected = mode == i, onClick = { mode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 4),
                ) { Text(label) }
            }
        }
        if (mode == 3) {
            HeroTab(state, days, total)
            return@Column
        }
        if (mode == 2) {
            Charts(state, days.reversed(), total)
            return@Column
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

/** A day or stage: the headline numbers, and on tap what was eaten, drunk and paid for. */
@Composable
fun PeriodCard(p: Period, highlight: Boolean = false, startOpen: Boolean = false) {
    var open by remember(p) { mutableStateOf(startOpen) }
    Card(
        colors = if (highlight) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.cardColors(),
        modifier = Modifier.fillMaxWidth().clickable { open = !open },
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(p.title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (p.subtitle.isNotBlank()) Text(p.subtitle, fontSize = 13.sp)
            val s = p.stats
            if (s.distM > 0) {
                Text("🚴 ${Fmt.km(s.distM)} · в движении ${Fmt.duration(s.movingSec)} · ↗ ${s.ascentM.toInt()} м")
            }
            if (p.surfaces.isNotEmpty()) {
                Text(
                    "🛣 " + p.surfaces.entries.sortedByDescending { it.value }
                        .joinToString(" · ") { "${it.key} ${num(it.value)} км" },
                    fontSize = 13.sp,
                )
            }
            val sensorLine = buildList {
                p.hr?.let { (avg, max) -> add("❤️ ср. $avg, макс. $max уд/мин") }
                p.temp?.let { (lo, hi) -> add(if (hi - lo < 1) "🌡 ${lo.toInt()}°" else "🌡 ${lo.toInt()}…${hi.toInt()}°") }
            }.joinToString(" · ")
            if (sensorLine.isNotEmpty()) Text(sensorLine)
            val out = p.bag.filter { it.third > 0 }
            val inn = p.bag.filter { it.second > 0 }
            fun line(l: List<Triple<String, Double, Double>>, v: (Triple<String, Double, Double>) -> Double) =
                l.joinToString(", ") { t -> t.first.substringBefore('|') + " ×" + Money.fmt(Math.round(v(t) * 100) / 100.0) + " " + t.first.substringAfter('|') }
            if (out.isNotEmpty()) Text("🎒 Ушло из рюкзака: " + line(out) { it.third }, fontSize = 13.sp)
            if (inn.isNotEmpty()) Text("🎒 Пришло в рюкзак: " + line(inn) { it.second }, fontSize = 13.sp)
            val perKm = if (s.distM > 1000 && p.kcal > 0) " · ${(p.kcal / (s.distM / 1000)).toInt()} ккал/км" else ""
            Text("🔥 ${p.kcal} ккал (${p.foods.size} приём.)$perKm")
            Text("💧 ${Fmt.liters(p.waterMl)}")
            if (p.supplies.isNotEmpty()) Text("💊 " + p.suppliesText(), fontSize = 14.sp)
            if (p.spent.isNotEmpty()) {
                Text("💰 ${Money.byCurrency(p.spent)}  ≈ ${Money.fmt(Math.round(p.eur * 100) / 100.0)} €", fontWeight = FontWeight.Medium)
                val cats = p.spent.groupBy { Money.category(it) }
                    .map { (c, l) -> c to p.eurOf(l) }
                    .sortedByDescending { it.second }
                Text(cats.joinToString(" · ") { (c, v) -> "$c ${v.toInt()} €" }, fontSize = 13.sp)
            }
            Text(if (open) "▲ свернуть" else "▼ что ел, пил, принял, на что потратил", fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
            if (open) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                if (p.foods.isNotEmpty()) {
                    Text("Еда", fontWeight = FontWeight.Bold)
                    p.foods.sortedBy { it.time }.forEach { Line(it, highlight) }
                }
                if (p.drinks.isNotEmpty()) {
                    Text("Питьё", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    p.drinks.sortedBy { it.time }.forEach { Line(it, highlight) }
                }
                if (p.supplies.isNotEmpty()) {
                    Text("Расходники / аптечка", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    p.supplies.sortedBy { it.time }.forEach { Line(it, highlight) }
                }
                val other = p.spent.filter { it.type != EntryType.FOOD && it.type != EntryType.WATER && it.type != EntryType.SUPPLY }
                if (other.isNotEmpty()) {
                    Text("Другие траты", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    other.sortedBy { it.time }.forEach { Line(it, highlight) }
                }
                if (p.foods.isEmpty() && p.drinks.isEmpty() && p.supplies.isEmpty() && other.isEmpty()) Text("Записей нет")
            }
        }
    }
}

@Composable
private fun Line(e: Entry, withDate: Boolean) {
    val parts = buildList {
        e.kcal?.let { add("$it ккал") }
        e.waterMl?.let { add("$it мл") }
        e.qty?.let { add("×" + Money.fmt(it)) }
        e.price?.let { add(Money.fmt(it) + " " + e.currency) }
        if (e.place.isNotBlank()) add(e.place)
    }.joinToString(" · ")
    val time = if (withDate) Fmt.dateTime(e.time) else Fmt.time(e.time)
    Text("$time  ${e.type.emoji} ${e.displayTitle()}" + (if (parts.isNotEmpty()) " — $parts" else ""), fontSize = 14.sp)
}

// ---------- charts ----------

private class Series(val title: String, val unit: String, val color: Color, val value: (Period) -> Double)

@Composable
private fun Charts(state: AppState, days: List<Period>, total: Period?) {
    if (days.isEmpty()) {
        Text("Графики появятся, когда будут записи или треки.", Modifier.padding(16.dp))
        return
    }
    val series = listOf(
        Series("Проехал за день", "км", Color(0xFF2E7D32)) { it.stats.distM / 1000 },
        Series("Съел", "ккал", Color(0xFFEF6C00)) { it.kcal.toDouble() },
        Series("Выпил", "л", Color(0xFF0288D1)) { it.waterMl / 1000.0 },
        Series("Потратил", "€", Color(0xFFAD1457)) { it.eur },
        Series("Набор высоты", "м", Color(0xFF6D4C41)) { it.stats.ascentM },
        Series("Средний пульс", "уд/мин", Color(0xFFD81B60)) { (it.hr?.first ?: 0).toDouble() },
        Series("Самая высокая температура", "°C", Color(0xFFF57C00)) { it.temp?.second ?: 0.0 },
    )
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { DayCharts(state, days) }
        items(series) { s ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    val values = days.map(s.value)
                    val sum = values.sum()
                    val avg = values.filter { it > 0 }.let { if (it.isEmpty()) 0.0 else it.average() }
                    Text(s.title, fontWeight = FontWeight.Bold)
                    Text("всего ${num(sum)} ${s.unit} · в среднем ${num(avg)} ${s.unit}/день", fontSize = 13.sp)
                    BarChart(days.map { it.shortLabel }, values, s.color)
                }
            }
        }
        if (total != null && total.spent.isNotEmpty()) {
            item { CategoryChart(total) }
        }
    }
}

private fun num(v: Double) = if (v >= 100) v.toInt().toString() else String.format("%.1f", v)

@Composable
private fun BarChart(labels: List<String>, values: List<Double>, color: Color) {
    val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(1e-9)
    val barW = 34.dp
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEachIndexed { i, v ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(barW)) {
                Text(if (v > 0) num(v) else "", fontSize = 10.sp, maxLines = 1)
                Canvas(Modifier.size(barW, 110.dp)) {
                    val h = (v / max * size.height).toFloat()
                    drawRoundRect(
                        color, topLeft = Offset(size.width * 0.15f, size.height - h),
                        size = Size(size.width * 0.7f, h), cornerRadius = CornerRadius(6f, 6f),
                    )
                }
                Text(labels[i], fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun CategoryChart(total: Period) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Куда ушли деньги", fontWeight = FontWeight.Bold)
            val byCat = total.spent.groupBy { Money.category(it) }
            val eurTotal = total.eur.coerceAtLeast(1e-9)
            val shares = byCat.map { (c, l) -> Triple(c, l, total.eurOf(l)) }.sortedByDescending { it.third }
            shares.forEach { (c, l, e) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text(c, Modifier.width(130.dp), fontSize = 13.sp, maxLines = 1)
                    Box(Modifier.weight(1f).height(14.dp)) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRoundRect(Color(0xFFAD1457), size = Size((e / eurTotal * size.width).toFloat(), size.height),
                                cornerRadius = CornerRadius(6f, 6f))
                        }
                    }
                    Text(" ${e.toInt()} €", fontSize = 13.sp)
                }
                Text(Money.byCurrency(l), fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

// ---------- computing ----------

internal fun eur(list: List<Entry>, rates: Map<String, Double>) =
    list.sumOf { (it.price ?: 0.0) * (rates[it.currency] ?: 0.0) }

private val shortF = DateTimeFormatter.ofPattern("d.MM")

private fun dayStart(d: LocalDate) = d.atStartOfDay(Fmt.zone).toInstant().toEpochMilli()

internal fun computePeriods(
    own: List<Entry>,
    done: List<TrackPoints>,
    toEur: (List<Entry>) -> Double,
): Triple<List<Period>, List<Period>, Period?> {
    val roadMarks = Road.marks(own)
    fun period(title: String, subtitle: String, short: String, list: List<Entry>, from: Long, to: Long) =
        Period(title, subtitle, short, list, Geo.stats(done, from, to), Geo.surfaceKm(done, roadMarks, from, to), from, to, toEur)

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
        period(Fmt.date(d), "", d.format(shortF), own.filter { it.time in from until to }, from, to)
    }

    val marks = own.filter { it.type == EntryType.STAGE }.sortedBy { it.time }
    val stages = marks.mapIndexed { i, m ->
        val from = m.time
        val to = marks.getOrNull(i + 1)?.time ?: Long.MAX_VALUE
        val end = if (to == Long.MAX_VALUE) "сейчас" else Fmt.dateTime(to)
        period(
            "🏁 Этап ${i + 1}: ${m.displayTitle()}",
            "${Fmt.dateTime(from)} → $end", "${i + 1}",
            own.filter { it.time in from until to }, from, to,
        )
    }.reversed()

    val total = if (own.isEmpty() && done.none { it.hasTime }) null
    else period("Всего за поездку", "${daySet.size} дн.", "", own, 0L, Long.MAX_VALUE)
    return Triple(days, stages, total)
}
