package md.serghei.tripdiary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One line of values over time. */
class TimeSeries(val title: String, val unit: String, val color: Color, val t: LongArray, val v: DoubleArray)

/** Lines over the hours of one day: speed, elevation, heart rate, temperature. */
@Composable
fun DayCharts(state: AppState, days: List<Period>) {
    if (days.isEmpty()) return
    var selFrom by remember { mutableStateOf<Long?>(null) }
    val selected = days.firstOrNull { it.from == selFrom } ?: days.last()
    var series by remember { mutableStateOf<List<TimeSeries>>(emptyList()) }

    LaunchedEffect(selected.from, state.version) {
        val p = selected
        val done = state.donePoints()
        series = withContext(Dispatchers.Default) { buildSeries(state.db, done, p.from, p.to) }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("День по часам", fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEach { d ->
                    FilterChip(selected = d.from == selected.from, onClick = { selFrom = d.from }, label = { Text(d.shortLabel) })
                }
            }
            if (series.isEmpty()) {
                Text(
                    "За этот день нет записанного трека и данных датчиков. Пульс пишется с нагрудного датчика, " +
                        "температура — с датчика телефона или по погоде, когда идёт запись трека.",
                    fontSize = 13.sp,
                )
            }
            series.forEach { s -> LineChart(s) }
        }
    }
}

@Composable
private fun LineChart(s: TimeSeries) {
    val lo = s.v.min(); val hi = s.v.max()
    val avg = s.v.average()
    Text(
        "${s.title}: ср. ${fmt(avg)} ${s.unit}, от ${fmt(lo)} до ${fmt(hi)}",
        fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp),
    )
    val t0 = s.t.first(); val t1 = s.t.last()
    val grid = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(90.dp).padding(vertical = 4.dp)) {
        val span = (t1 - t0).coerceAtLeast(1).toFloat()
        val range = (hi - lo).coerceAtLeast(1e-6)
        drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1f)
        drawLine(grid, Offset(0f, 0f), Offset(size.width, 0f), 1f)
        val path = Path()
        var gap = true
        for (i in s.t.indices) {
            val x = (s.t[i] - t0) / span * size.width
            val y = size.height - ((s.v[i] - lo) / range * size.height).toFloat()
            // Break the line over pauses longer than 15 minutes
            if (i > 0 && s.t[i] - s.t[i - 1] > 15 * 60_000L) gap = true
            if (gap) path.moveTo(x, y) else path.lineTo(x, y)
            gap = false
        }
        drawPath(path, s.color, style = Stroke(width = 2.5f * density))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(Fmt.time(t0), fontSize = 11.sp)
        Text(Fmt.time(t1), fontSize = 11.sp)
    }
}

private fun fmt(v: Double) = if (kotlin.math.abs(v) >= 100) v.toInt().toString() else String.format("%.1f", v)

private fun buildSeries(db: Db, done: List<TrackPoints>, from: Long, to: Long): List<TimeSeries> {
    val out = ArrayList<TimeSeries>()
    // Speed and elevation, one value per minute
    val st = ArrayList<Long>(); val sv = ArrayList<Double>()
    val et = ArrayList<Long>(); val ev = ArrayList<Double>()
    for (p in done) {
        if (!p.hasTime) continue
        var bucketStart = -1; var bucketDist = 0.0
        for (i in 1 until p.size) {
            if (p.time[i] < from || p.time[i] >= to || p.seg[i] != p.seg[i - 1]) { bucketStart = -1; bucketDist = 0.0; continue }
            if (bucketStart < 0) { bucketStart = i - 1; bucketDist = 0.0 }
            bucketDist += Geo.dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i])
            val dt = p.time[i] - p.time[bucketStart]
            if (dt >= 60_000) {
                st += p.time[i]; sv += bucketDist / (dt / 1000.0) * 3.6
                if (p.ele[i] != 0.0) { et += p.time[i]; ev += p.ele[i] }
                bucketStart = i; bucketDist = 0.0
            }
        }
    }
    fun add(title: String, unit: String, color: Long, t: List<Long>, v: List<Double>) {
        if (t.size >= 2) {
            val order = t.indices.sortedBy { t[it] }
            out += TimeSeries(title, unit, Color(color), LongArray(t.size) { t[order[it]] }, DoubleArray(v.size) { v[order[it]] })
        }
    }
    add("Скорость", "км/ч", 0xFF2E7D32, st, sv)
    add("Высота", "м", 0xFF6D4C41, et, ev)
    db.samples("hr", from, to).let { (t, v) -> add("Пульс", "уд/мин", 0xFFD81B60, t.toList(), v.toList()) }
    db.samples("temp", from, to).let { (t, v) -> add("Температура", "°C", 0xFFF57C00, t.toList(), v.toList()) }
    return out
}
