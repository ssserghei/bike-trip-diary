package md.serghei.tripdiary

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Start/pause/stop of track recording, live numbers and one-tap surface switching. */
@Composable
fun RecordPanel(state: AppState, follow: Boolean, onFollow: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmStop by remember { mutableStateOf(false) }
    var eco by remember { mutableStateOf(Recorder.eco(ctx)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Recorder.active) {
        while (Recorder.active) { now = System.currentTimeMillis(); delay(1000) }
    }
    var open by remember { mutableStateOf(Recorder.prefs(ctx).getBoolean("status_open", true)) }
    var bars by remember { mutableStateOf<Bars?>(null) }
    var limits by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { HeartRate.loadLimits(ctx) }
    val tick by produceState(0) { while (true) { delay(300_000); value++ } }
    LaunchedEffect(state.version, tick) {
        Recorder.trackId?.let { state.forget(it) }
        val done = state.donePoints()
        val own = state.entries.filter { !it.imported }
        val from = java.time.LocalDate.now().atStartOfDay(Fmt.zone).toInstant().toEpochMilli()
        val rates = state.rates
        bars = withContext(Dispatchers.Default) {
            val p = segmentPeriod(own, done, from, System.currentTimeMillis(), rates)
            Game.bars(own, done, (p.temp?.second ?: 20.0) > 25)
        }
    }

    Card(
        modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.93f)),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.clickable { open = !open; Recorder.prefs(ctx).edit().putBoolean("status_open", open).apply() },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val hr = HeartRate.bpm
                Box(Modifier.clickable { limits = true }) {
                    Gauge(
                        if (HeartRate.alarm < 0) "💙" else "❤️", hr?.toString() ?: "–", null, Color(0xFFE53935),
                        low = HeartRate.alarm != 0, blink = HeartRate.alarm != 0,
                    )
                }
                Gauge("💧", bars?.water?.toString() ?: "–", bars?.water, Color(0xFF1E88E5), low = (bars?.water ?: 100) < 30)
                Gauge("🍗", bars?.food?.toString() ?: "–", bars?.food, Color(0xFFEF6C00), low = (bars?.food ?: 100) < 30)
                Gauge("⚡", bars?.stamina?.toString() ?: "–", bars?.stamina, Color(0xFF43A047), low = (bars?.stamina ?: 100) < 25)
                if (!open) androidx.compose.material3.Text(
                    when {
                        !Recorder.active -> "⏺"
                        Recorder.paused -> "⏸ " + Fmt.km(Recorder.distM)
                        else -> "🔴 " + Fmt.km(Recorder.distM)
                    },
                    fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = if (Recorder.active) Modifier else Modifier.clickable {
                        if (!Locator.hasPermission(ctx)) state.message = "Нужно разрешение на геолокацию (настройки телефона)"
                        else { Recorder.start(ctx); onFollow(true) }
                    }.padding(horizontal = 6.dp),
                )
                androidx.compose.material3.Text(if (open) "▲" else "▼", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!open) return@Column
            if (!Recorder.active) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        if (!Locator.hasPermission(ctx)) state.message = "Нужно разрешение на геолокацию (настройки телефона)"
                        else { Recorder.start(ctx); onFollow(true) }
                    }) { Text("⏺ Записать трек") }
                    FilterChip(
                        selected = eco,
                        onClick = { eco = !eco; Recorder.setEco(ctx, eco) },
                        label = { Text("🔋 Эконом") },
                    )
                }
                return@Column
            }

            val total = (now - Recorder.startMs) / 1000
            Text(
                (if (Recorder.paused) "⏸ Пауза  " else "⏺ ") +
                    "${Fmt.km(Recorder.distM)} · ${Fmt.duration(Recorder.movingSec)} в движении",
                fontWeight = FontWeight.Bold,
            )
            Text(
                "%.1f км/ч · всего %s · GPS ±%d м".format(Recorder.speedKmh, Fmt.duration(total), Recorder.accuracy.toInt()) +
                    (if (Recorder.lastLocation == null) " · жду спутники…" else ""),
                fontSize = 12.sp,
            )
            Temperature.celsius?.let { androidx.compose.material3.Text("🌡 ${it.toInt()}°", fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (Recorder.paused) Button(onClick = { Recorder.resume(ctx) }) { Text("▶ Дальше") }
                else OutlinedButton(onClick = { Recorder.pause(ctx) }) { Text("⏸ Пауза") }
                OutlinedButton(onClick = { confirmStop = true }) { Text("⏹ Стоп") }
                FilterChip(selected = follow, onClick = { onFollow(!follow) }, label = { Text("За мной") })
            }
            Text("Покрытие сейчас:", fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Road.colors.keys.forEach { s ->
                    FilterChip(
                        selected = Recorder.surface == s,
                        onClick = {
                            if (Recorder.surface == s) return@FilterChip
                            Recorder.surface = s
                            Recorder.prefs(ctx).edit().putString("surface", s).apply()
                            val loc = Recorder.lastLocation
                            scope.launch {
                                state.save(Entry(type = EntryType.SURFACE, sub = s, title = s, lat = loc?.latitude, lon = loc?.longitude))
                                state.message = "🛣 Покрытие: $s"
                            }
                        },
                        label = { Text(s) },
                    )
                }
            }
        }
    }

    if (limits) HrLimitsDialog { limits = false }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Закончить запись?") },
            text = { Text("Трек сохранится на вкладке «Ещё», дальше будет писаться уже новый.") },
            confirmButton = {
                TextButton(onClick = { confirmStop = false; Recorder.stop(ctx); onFollow(false) }) { Text("Закончить") }
            },
            dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Отмена") } },
        )
    }
}

/** One number of the hero's state: icon, value and a thin level bar (none for the pulse). */
@Composable
private fun Gauge(emoji: String, value: String, level: Int?, color: Color, low: Boolean, blink: Boolean = false) {
    val alpha = if (!blink) 1f else {
        val t = rememberInfiniteTransition(label = "blink")
        t.animateFloat(1f, 0.15f, infiniteRepeatable(tween(350), RepeatMode.Reverse), label = "blink").value
    }
    Column(Modifier.alpha(alpha), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.Text(
            "$emoji $value", fontSize = 13.sp, fontWeight = FontWeight.Bold,
            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Box(Modifier.width(40.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(color.copy(alpha = if (level == null) 0f else 0.25f))) {
            if (level != null) Box(Modifier.fillMaxHeight().fillMaxWidth(level.coerceIn(0, 100) / 100f).background(if (low) MaterialTheme.colorScheme.error else color))
        }
    }
}

/** Lower and upper pulse limits; an empty field switches the limit off. */
@Composable
private fun HrLimitsDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var lo by remember { mutableStateOf(HeartRate.low.takeIf { it > 0 }?.toString() ?: "") }
    var hi by remember { mutableStateOf(HeartRate.high.takeIf { it > 0 }?.toString() ?: "") }
    val l = lo.trim().toIntOrNull()?.takeIf { it in 30..220 } ?: 0
    val h = hi.trim().toIntOrNull()?.takeIf { it in 30..240 } ?: 0
    val bad = l > 0 && h > 0 && l >= h
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("❤️ Пороги пульса") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Датчик: ${HeartRate.status}", fontSize = 12.sp)
                OutlinedTextField(value = hi, onValueChange = { hi = it.filter(Char::isDigit).take(3) }, singleLine = true,
                    label = { Text("Верхний порог, уд/мин") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(value = lo, onValueChange = { lo = it.filter(Char::isDigit).take(3) }, singleLine = true,
                    label = { Text("Нижний порог, уд/мин") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(
                    if (bad) "Нижний порог должен быть меньше верхнего"
                    else "Пустое поле выключает порог. Выше верхнего: частый высокий сигнал и мигает сердце. Ниже нижнего: низкий сигнал, только когда идёт запись и ты едешь (на стоянке и на паузе молчит). Сигнал повторяется каждые 15 секунд, громкость как у музыки.",
                    fontSize = 12.sp, color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(enabled = !bad, onClick = { HeartRate.setLimits(ctx, l, h); onClose() }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}
