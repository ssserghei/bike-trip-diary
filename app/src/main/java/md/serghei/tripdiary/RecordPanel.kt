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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.size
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
fun RecordPanel(
    state: AppState, onFollow: (Boolean) -> Unit, modifier: Modifier = Modifier,
    /** Where the free space on the right begins, pixels from the top. */
    onFreeTop: (Int) -> Unit = {},
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmStop by remember { mutableStateOf(false) }
    var eco by remember { mutableStateOf(Recorder.eco(ctx)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Recorder.active) {
        while (Recorder.active) { now = System.currentTimeMillis(); delay(1000) }
    }
    var open by remember { mutableStateOf(Recorder.prefs(ctx).getBoolean("rec_open", false)) }
    var bars by remember { mutableStateOf<Bars?>(null) }
    var limits by remember { mutableStateOf(false) }
    var sos by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { HeartRate.loadLimits(ctx) }
    val tick by produceState(0) { while (true) { delay(300_000); value++ } }
    var hot by remember { mutableStateOf(false) }
    LaunchedEffect(state.version, tick) {
        Recorder.trackId?.let { state.forget(it) }
        val done = state.donePoints()
        val own = state.entries.filter { !it.imported }
        val from = java.time.LocalDate.now().atStartOfDay(Fmt.zone).toInstant().toEpochMilli()
        val rates = state.rates
        val (b, h) = withContext(Dispatchers.Default) {
            val p = segmentPeriod(own, done, from, System.currentTimeMillis(), rates)
            val h = (p.temp?.second ?: 20.0) > 25
            Game.bars(own, done, h) to h
        }
        bars = b; hot = h
    }
    // The pulse row lives while the strap sends beats; a minute of silence puts it away
    fun beats() = HeartRate.bpm != null && System.currentTimeMillis() - HeartRate.beatAt < 60_000
    val pulse by produceState(beats(), HeartRate.bpm) { while (true) { value = beats(); delay(5_000) } }
    // What stands in its place: how long the water and food of the open bag will last. A bag that never held any says nothing
    val stock = remember(state.version) { state.carriedSupply() }

    var strip by remember { mutableStateOf(Recorder.prefs(ctx).getBoolean("strip_open", true)) }
    fun toggle() { open = !open; Recorder.prefs(ctx).edit().putBoolean("rec_open", open).apply() }
    var stripH by remember { mutableStateOf(0) }
    var cardH by remember { mutableStateOf(0) }
    val wide = !open && Recorder.active
    LaunchedEffect(stripH, cardH, wide) { onFreeTop(stripH + if (wide) cardH else 0) }
    Column(modifier) {
    Row(Modifier.onSizeChanged { stripH = it.height }.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            HealthStrip(
                bars, strip, pulse, stock?.let { (ml, kcal) -> Triple(ml, kcal, Game.supply(ml, kcal, state.kind, hot, null)) },
                onToggle = { strip = !strip; Recorder.prefs(ctx).edit().putBoolean("strip_open", strip).apply() },
                onLimits = { limits = true }, onBag = { state.openBag = true },
            )
        }
        // Opens a ready SMS with coordinates; nothing is sent by the tap itself
        androidx.compose.material3.Text("🆘", fontSize = 22.sp, modifier = Modifier.clickable { sos = true }.padding(horizontal = 8.dp, vertical = 6.dp))
    }
    if (!open) {
        // Collapsed: the red button opens the block, nothing starts or stops by itself
        @Composable
        fun RecButton() = Box(
            Modifier.size(46.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (Recorder.active && !Recorder.paused) Color(0xFFD32F2F) else Color(0xFF757575))
                .clickable { toggle() },
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Text(if (Recorder.paused) "⏸" else "⏺", fontSize = 20.sp, color = Color.White)
        }
        if (!Recorder.active) Box(Modifier.padding(start = 8.dp, top = 6.dp)) { RecButton() }
        // While recording: numbers big enough to read on the move and in the sun
        else Row(
            Modifier.onSizeChanged { cardH = it.height }.fillMaxWidth().padding(start = 8.dp, top = 6.dp, end = 8.dp)
                .shadow(3.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surface).clickable { toggle() }.padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RecButton()
            BigNumber("%.0f".format(if (Recorder.paused) 0.0 else Recorder.speedKmh.toDouble()), "км/ч", Modifier.weight(1f))
            BigNumber("%.1f".format(Recorder.distM / 1000), "км", Modifier.weight(1f))
            BigNumber(Fmt.duration(Recorder.movingSec), "в движении", Modifier.weight(1f))
            Box(
                Modifier.size(46.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .clickable { if (Recorder.paused) Recorder.resume(ctx) else Recorder.pause(ctx) },
                contentAlignment = Alignment.Center,
            ) { androidx.compose.material3.Text(if (Recorder.paused) "▶" else "⏸", fontSize = 18.sp) }
        }
    } else Card(
        Modifier.padding(start = 8.dp, top = 6.dp, end = 64.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.93f)),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            androidx.compose.material3.Text("▲", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().clickable { toggle() }, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (!Recorder.active) {
                Button(onClick = {
                    if (!Locator.hasPermission(ctx)) state.message = "Нужно разрешение на геолокацию (настройки телефона)"
                    else { Recorder.start(ctx); onFollow(true) }
                }) { Text("⏺ Записать трек") }
                SaveBattery(eco) { eco = it; Recorder.setEco(ctx, it) }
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
            }
            SaveBattery(eco) { eco = it; Recorder.setEco(ctx, it); Recorder.tune(ctx) }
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
    }

    if (limits) HrLimitsDialog { limits = false }
    if (sos) SosDialog(state) { sos = false }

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

/** The switch that makes the recording easier on the battery, with what it costs in plain words. */
@Composable
private fun SaveBattery(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = on, onClick = { onChange(!on) }, label = { Text("🔋 Беречь батарею") })
        Text(
            if (on) "Точка раз в 10 с или 20 м: заряда хватает намного дольше, повороты чуть грубее"
            else "Сейчас точка каждые 2 с или 5 м. Включи в долгом походе",
            fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BigNumber(value: String, unit: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.Text(value, fontSize = 26.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(unit, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** «На сколько хватит» in a few characters: minutes under an hour, halves up to three hours, then whole hours. */
private fun lasts(h: Double): String {
    if (h >= 48) return "2+ дн"
    if (h < 0.96) return "${(Math.round(h * 12) * 5).toInt().coerceIn(5, 55)} мин"
    val x = if (h >= 3) Math.round(h).toDouble() else Math.round(h * 2) / 2.0
    val n = if (x == Math.floor(x)) x.toLong().toString() else String.format("%.1f", x)
    return "$n ч"
}

/**
 * Hero's state across the whole screen: three thin bars and one row above them. With a strap that sends beats the row
 * is the pulse; without one (most people have none) it tells how long the water and the food in the bag will last,
 * and a touch on it opens the bag. [supply]: millilitres, calories and the forecast; null — the bag never held any.
 */
@Composable
private fun HealthStrip(
    bars: Bars?, open: Boolean, pulse: Boolean, supply: Triple<Double, Double, Game.Supply>?,
    onToggle: () -> Unit, onLimits: () -> Unit, onBag: () -> Unit,
) {
    val alarm = HeartRate.alarm
    val blink = if (alarm == 0) 1f else {
        val t = rememberInfiniteTransition(label = "blink")
        t.animateFloat(1f, 0.15f, infiniteRepeatable(tween(350), RepeatMode.Reverse), label = "blink").value
    }
    Column(
        Modifier.fillMaxWidth().clickable { onToggle() }
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (pulse) {
        val hr = HeartRate.bpm
        // Pulse on a scale of 40–200 beats; the white marks are the limits
        fun pos(v: Int) = ((v - 40) / 160f).coerceIn(0f, 1f)
        // The heart and the number open the limits; the bars themselves fold and unfold the strip
        Row(Modifier.alpha(blink), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Text(if (alarm < 0) "💙" else "❤️", fontSize = 12.sp, lineHeight = 14.sp, modifier = Modifier.width(20.dp).clickable { onLimits() })
            Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x33E53935))) {
                if (hr != null) Box(Modifier.fillMaxHeight().fillMaxWidth(pos(hr)).background(if (alarm < 0) Color(0xFF1E88E5) else Color(0xFFE53935)))
                listOf(HeartRate.low, HeartRate.high).filter { it > 0 }.forEach { lim ->
                    Row(Modifier.fillMaxWidth().fillMaxHeight()) {
                        if (pos(lim) > 0f) Box(Modifier.weight(pos(lim)))
                        Box(Modifier.width(2.dp).fillMaxHeight().background(Color.White))
                        if (pos(lim) < 1f) Box(Modifier.weight(1f - pos(lim)))
                    }
                }
            }
            androidx.compose.material3.Text(hr?.toString() ?: "–", fontSize = 13.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(34.dp).clickable { onLimits() },
                color = if (alarm != 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        } else if (supply != null) {
            val (ml, kcal, left) = supply
            val bad = MaterialTheme.colorScheme.error; val ok = MaterialTheme.colorScheme.onSurface
            // «💧 1.2 л ≈ 3 ч · 🍞 ≈ 6 ч»: how much water there is and for how long; for how long the food will do. Red when little is left
            val text = androidx.compose.ui.text.buildAnnotatedString {
                pushStyle(androidx.compose.ui.text.SpanStyle(color = if (ml < 1 || left.waterH < 1) bad else ok))
                append("💧 " + Lang.tr(if (ml < 1) "воды нет" else Fmt.liters(ml.toInt()) + " ≈ " + lasts(left.waterH))); pop()
                append("  ·  ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = if (kcal < 1 || left.foodH < 1) bad else ok))
                append("🍞 " + Lang.tr(if (kcal < 1) "еды нет" else "≈ " + lasts(left.foodH))); pop()
            }
            // The words open the bag; the arrow on the right folds and unfolds the bars, like the bars themselves
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text("🎒", fontSize = 12.sp, lineHeight = 14.sp, modifier = Modifier.width(20.dp).clickable { onBag() })
                androidx.compose.material3.Text(text, fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable { onBag() })
                androidx.compose.material3.Text(if (open) "▴" else "▾", fontSize = 12.sp, lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(34.dp))
            }
        }
        // Nothing to show in the row: folded, one thin bar stays to unfold the strip by
        if (!pulse && supply == null && !open) Thin("⚡", bars?.stamina, Color(0xFF43A047), 25)
        if (open) {
            Thin("💧", bars?.water, Color(0xFF1E88E5), 30)
            Thin("🍗", bars?.food, Color(0xFFEF6C00), 30)
            Thin("⚡", bars?.stamina, Color(0xFF43A047), 25)
        }
    }
}

/** A thin level bar with its icon on the left and the percent on the right. */
@Composable
private fun Thin(emoji: String, level: Int?, color: Color, lowAt: Int) {
    val low = level != null && level < lowAt
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Text(emoji, fontSize = 9.sp, lineHeight = 10.sp, modifier = Modifier.width(20.dp))
        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(color.copy(alpha = 0.22f))) {
            if (level != null) Box(Modifier.fillMaxHeight().fillMaxWidth(level.coerceIn(0, 100) / 100f).background(if (low) MaterialTheme.colorScheme.error else color))
        }
        androidx.compose.material3.Text(level?.toString() ?: "–", fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.width(34.dp),
            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
}

/** Lower and upper pulse limits; an empty field switches the limit off. Opened from the pulse row and from the strap's settings. */
@Composable
internal fun HrLimitsDialog(onClose: () -> Unit) {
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
