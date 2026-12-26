package md.serghei.tripdiary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What is marked in the bag and not yet written down: a stop in the making. */
internal class Stop {
    /** Thing id → how much of it will be left. A thing that is not here was not touched. */
    val left = mutableStateMapOf<Long, Double>()
    /**
     * How much there was of a thing when it was marked. While a mark waits, the amount can change some other way: in the
     * card of the thing, by a gift, by «Отменить» of an earlier action. A mark made for another amount means nothing any more.
     */
    private val was = HashMap<Long, Double>()
    /** Things whose amount goes down with nothing eaten: less is simply taken along. */
    val kept = mutableStateMapOf<Long, Boolean>()
    /** The thing whose panel is open at the bottom of the bag. */
    var picked by mutableStateOf<Long?>(null)

    fun mark(id: Long, have: Double, v: Double) { left[id] = v; was[id] = have }

    private fun fresh(state: AppState, i: Item) = was[i.id]?.let { kotlin.math.abs(it - state.carried(listOf(i))) < 0.0001 } ?: true

    /** What is marked for this thing, unless its amount has changed since. */
    fun leftOf(state: AppState, i: Item): Double? = left[i.id]?.takeIf { fresh(state, i) }

    fun lines(state: AppState): List<StopLine> = state.items.mapNotNull { i ->
        val v = leftOf(state, i) ?: return@mapNotNull null
        if (kotlin.math.abs(v - state.carried(listOf(i))) < 0.0001) null else StopLine(i, v, kept[i.id] != true)
    }

    /** Drops the marks of things that are gone or whose amount has changed some other way. */
    fun prune(state: AppState) {
        left.keys.toList().forEach { id -> val i = state.items.firstOrNull { it.id == id }; if (i == null || !fresh(state, i)) reset(id) }
    }

    fun reset(id: Long) { left.remove(id); kept.remove(id); was.remove(id) }
    fun clear() { left.clear(); kept.clear(); was.clear() }
}

internal val eatColor = Color(0xFFEF6C00)
internal val addColor = Color(0xFF1565C0)
internal val keepColor = Color(0xFF757575)
private val writeColor = Color(0xFF2E7D32)

/** «−300 мл», «+2 шт». */
internal fun deltaText(diff: Double, unit: String) = (if (diff < 0) "−" else "+") + qtyText(kotlin.math.abs(diff), unit)

/** The whole stop in one line: «💧 −300 мл · 🍪 −1 шт». */
internal fun stopSummary(state: AppState, lines: List<StopLine>): String =
    lines.joinToString(" · ") { l -> l.item.emoji + " " + deltaText(l.left - state.carried(listOf(l.item)), l.item.unit) }

/** What the one button will write when a single thing has changed. */
private fun oneLine(state: AppState, l: StopLine): String {
    val have = state.carried(listOf(l.item))
    val diff = l.left - have
    return when {
        diff > 0 -> "Записать: положил ещё ${qtyText(diff, l.item.unit)}"
        !l.eaten -> "Записать: беру ${qtyText(l.left, l.item.unit)}"
        l.item.cat == ItemCat.FOOD -> "Записать: съел ${qtyText(-diff, l.item.unit)}"
        l.item.cat == ItemCat.WATER -> "Записать: выпил ${qtyText(-diff, l.item.unit)}"
        else -> "Записать: потратил ${qtyText(-diff, l.item.unit)}"
    }
}

/** Writes a stop down and tells about it at the top of the screen, where «Отменить» takes it back. */
internal suspend fun writeStop(state: AppState, lines: List<StopLine>, auto: Boolean = false) {
    if (lines.isEmpty()) return
    // The words are put together before the write: afterwards the amounts are the new ones
    val rotten = lines.filter { l ->
        l.eaten && l.left < state.carried(listOf(l.item)) - 0.0001 && (l.item.cat == ItemCat.FOOD || l.item.cat == ItemCat.WATER) && state.spoilStage(l.item) >= 2
    }
    val cost = (Game.ROTTEN_COST * rotten.size).toInt()
    val one = lines.singleOrNull()
    // Translated by parts: the name of a spoiled thing is already in the language of the screen. The strip at the top
    // holds three short lines, so what the spoiled food has cost comes first and is said briefly
    val text = if (one != null) {
        val i = one.item
        val have = state.carried(listOf(i))
        when {
            one.left > have -> Lang.tr("🎒 ${i.emoji} ${i.name}: теперь ${qtyText(one.left, i.unit)}")
            !one.eaten -> Lang.tr("🎒 ${i.emoji} ${i.name}: беру ${qtyText(one.left, i.unit)}")
            rotten.isNotEmpty() -> "🤢 ${state.shownName(i)}: " +
                Lang.tr(if (i.cat == ItemCat.WATER) "выпил ${qtyText(have - one.left, i.unit)}. Зря: ⚡ −$cost" else "съел ${qtyText(have - one.left, i.unit)}. Зря: ⚡ −$cost")
            else -> Lang.tr(tookText(i, have - one.left, one.left))
        }
    } else (if (rotten.isEmpty()) "" else "🤢 ${rotten.joinToString { state.shownName(it.item) }}: " + Lang.tr("зря, ⚡ −$cost.") + " ") +
        Lang.tr("⛺ Привал: " + stopSummary(state, lines))
    val u = state.stop(lines) ?: return
    Sfx.play(if (rotten.isNotEmpty()) Sfx.Kind.FAIL else if (lines.any { it.eaten }) Sfx.Kind.EAT else Sfx.Kind.ADD)
    state.say((if (auto) Lang.tr("Записал сам.") + " " else "") + text, u)
}

/**
 * «Сколько осталось» with a memory of how much there was: the solid part is what stays, the hatched part is what was
 * eaten (or simply left at home), a blue part past the mark is what was put in. − and ＋ at the ends move by one step,
 * and ＋ goes past the full stock.
 */
@Composable
private fun StopSlider(value: Double, was: Double, top: Double, step: Double, kept: Boolean, modifier: Modifier = Modifier, onChange: (Double) -> Unit) {
    val end = maxOf(top, step)
    val marks = Math.round(end / step).toInt()
    val stay = MaterialTheme.colorScheme.primary
    val rail = MaterialTheme.colorScheme.outlineVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val gone = if (kept) keepColor else eatColor
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundStep("−", value > 0.0001) { onChange(snapTo((value - step).coerceAtLeast(0.0), step)) }
            Slider(
                value = value.toFloat().coerceIn(0f, end.toFloat()),
                onValueChange = { onChange(snapTo(it.toDouble(), step).coerceIn(0.0, end)) },
                valueRange = 0f..end.toFloat(),
                // Few pieces: the slider clicks from one to the next
                steps = if (marks in 2..12) marks - 1 else 0,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                track = { st ->
                    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                        val w = size.width; val h = size.height
                        val x = (st.value / end.toFloat()).coerceIn(0f, 1f) * w
                        val xWas = (was / end).toFloat().coerceIn(0f, 1f) * w
                        val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(h / 2))) }
                        clipPath(shape) {
                            drawRect(rail)
                            drawRect(stay, size = Size(minOf(x, xWas), h))
                            if (x < xWas - 0.5f) {
                                drawRect(gone.copy(alpha = 0.25f), Offset(x, 0f), Size(xWas - x, h))
                                clipRect(x, 0f, xWas, h) {
                                    val gap = 7.dp.toPx()
                                    var sx = x - h
                                    while (sx < xWas) { drawLine(gone, Offset(sx, h), Offset(sx + h, 0f), 2.dp.toPx()); sx += gap }
                                }
                            } else if (x > xWas + 0.5f) drawRect(addColor, Offset(xWas, 0f), Size(x - xWas, h))
                            // Few pieces: a dot for each
                            if (marks in 2..12) for (n in 1 until marks) {
                                val dx = w * n / marks
                                drawCircle(if (dx < minOf(x, xWas) || (dx > xWas && dx < x)) Color.White.copy(alpha = 0.8f) else ink.copy(alpha = 0.35f), 1.5.dp.toPx(), Offset(dx, h / 2))
                            }
                        }
                        // Where it stood before the stop
                        if (was > 0.0001 && was < end - 0.0001 || kotlin.math.abs(x - xWas) > 0.5f) drawLine(ink, Offset(xWas, -3.dp.toPx()), Offset(xWas, h + 3.dp.toPx()), 2.dp.toPx())
                    }
                },
            )
            RoundStep("＋", true) { onChange(snapTo(value + step, step)) }
        }
        // The word under the mark, so that the mark needs no guessing
        if (kotlin.math.abs(value - was) > 0.0001) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 52.dp).height(13.dp)) {
            val frac = (was / end).toFloat().coerceIn(0f, 1f)
            Text("было", fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                modifier = Modifier.offset(x = ((maxWidth - 30.dp) * frac).coerceAtLeast(0.dp)))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Quick(label: String, color: Color? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val line = color ?: MaterialTheme.colorScheme.outline
    Box(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, line, RoundedCornerShape(18.dp))
            .background(color?.copy(alpha = 0.12f) ?: Color.Transparent)
            .combinedClickable(onLongClick = onLong, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = 13.sp, maxLines = 1, fontWeight = FontWeight.Medium, color = color ?: MaterialTheme.colorScheme.onSurface) }
}

/**
 * The quick panel at the bottom of the bag: a touch on food, a drink or a supply opens it, and the bag stays in sight
 * above. Nothing is written until the one button: several things marked one after another make one stop.
 */
@Composable
internal fun QuickPanel(
    state: AppState, item: Item, stop: Stop, modifier: Modifier = Modifier,
    onCard: () -> Unit, onBuy: (Double?) -> Unit, onSip: () -> Unit, onLose: () -> Unit, onWrite: () -> Unit, onClose: () -> Unit,
) {
    val have = state.carried(listOf(item))
    val full = maxOf(state.fullOf(item) ?: 0.0, have)
    var top by remember(item.id) { mutableStateOf(maxOf(full, stop.leftOf(state, item) ?: 0.0, stepOf(item.unit, full))) }
    val step = stepOf(item.unit, top)
    val v = stop.leftOf(state, item) ?: have
    val diff = v - have
    val kept = stop.kept[item.id] == true
    val food = item.cat == ItemCat.FOOD
    val water = item.cat == ItemCat.WATER
    val bad = (food || water) && state.spoilStage(item) >= 2 && have > 0.0001
    fun set(x: Double) {
        val n = x.coerceAtLeast(0.0)
        if (kotlin.math.abs(n - have) < 0.0001) stop.reset(item.id) else stop.mark(item.id, have, n)
        if (n > top) top = n
    }
    val lines = stop.lines(state)

    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), shadowElevation = 16.dp, tonalElevation = 3.dp) {
        Column(Modifier.padding(horizontal = 12.dp).padding(top = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThingIcon(item.emoji, item.cat, state.spoilStage(item), state.wornStage(item), 28.sp, Modifier.padding(end = 10.dp))
                Column(Modifier.weight(1f)) {
                    androidx.compose.material3.Text(state.shownName(item), fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            have <= 0.0001 -> "закончилось"
                            have >= full - 0.0001 -> "в рюкзаке ${qtyText(have, item.unit)}"
                            else -> "в рюкзаке ${qtyText(have, item.unit)} из ${qtyText(full, item.unit)}"
                        },
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
                // The card of the thing: state, history, hand over, change
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { onCard() }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Text("⋯", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { onClose() }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Text("✕", fontSize = 18.sp)
                }
            }
            if (bad) Text("🤢 Испортилось. Съешь: выносливость ⚡ −${Game.ROTTEN_COST.toInt()}. Лучше выбросить.", fontSize = 13.sp, color = MaterialTheme.colorScheme.error)

            // What the button will write about this thing; the word is a choice
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(34.dp)) {
                when {
                    diff < -0.0001 -> {
                        Box {
                            var menu by remember { mutableStateOf(false) }
                            Text(
                                (if (kept) "Беру меньше на" else takeVerb(item.cat)) + " ${qtyText(-diff, item.unit)} ▾",
                                fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (kept) keepColor else eatColor, maxLines = 1,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { menu = true }.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("😋 ${takeVerb(item.cat)}: запишу в дневник") }, onClick = { stop.kept.remove(item.id); menu = false })
                                DropdownMenuItem(
                                    text = { Text(when { food -> "🎒 Не ел: просто беру меньше"; water -> "🎒 Не пил: просто беру меньше"; else -> "🎒 Не тратил: просто беру меньше" }) },
                                    onClick = { stop.kept[item.id] = true; menu = false },
                                )
                            }
                        }
                        Box(Modifier.weight(1f))
                        Text("останется ${qtyText(v, item.unit)}", fontSize = 13.sp, maxLines = 1)
                    }
                    diff > 0.0001 -> {
                        Text("Положил ещё ${qtyText(diff, item.unit)}", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = addColor, maxLines = 1,
                            modifier = Modifier.padding(horizontal = 4.dp))
                        Box(Modifier.weight(1f))
                        Text("станет ${qtyText(v, item.unit)}", fontSize = 13.sp, maxLines = 1)
                    }
                    else -> Text(
                        when { food -> "Влево: сколько съел. Вправо: положил ещё."; water -> "Влево: сколько выпил. Вправо: долил."; else -> "Влево: сколько потратил. Вправо: положил ещё." },
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (diff < -0.0001 && !kept && (food || water)) Kcal.per(item)?.takeIf { it > 0 }?.let {
                Text("≈ ${(it * -diff).toInt()} ккал — запишу в дневник", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            StopSlider(v, have, top, step, kept, Modifier.fillMaxWidth()) { set(it) }

            // One touch: the usual helpings, counted from what there was
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val buy: @Composable () -> Unit = {
                    Quick(if (diff > 0.0001) "🛒 Купил: цена, магазин" else "🛒 Купил ещё", addColor) { onBuy(diff.takeIf { it > 0.0001 }) }
                }
                if (bad) Quick("🗑 Выбросить", MaterialTheme.colorScheme.error) { onLose() }
                if (kotlin.math.abs(diff) > 0.0001) Quick("↩ Как было") { stop.reset(item.id) }
                // Something was put in: where it came from is the next thing to say, so that chip does not hide behind the edge
                if (diff > 0.0001) buy()
                if (have > 0.0001) {
                    val measured = item.unit == "г" || item.unit == "кг" || item.unit == "мл" || item.unit == "л"
                    val sip = state.portion(item)
                    val verb = takeVerb(item.cat)
                    if (water && state.mlPer(item) != null) {
                        if (sip < have - 0.0001) Quick("Глоток ${qtyText(sip, item.unit)}", eatColor, onLong = onSip) { set(have - sip) }
                    } else if (measured) {
                        (listOf(sip) + portions(item.unit)).distinct().filter { it < have - 0.0001 }.take(2).forEach { p -> Quick("−${qtyText(p, item.unit)}", eatColor) { set(have - p) } }
                    } else {
                        listOf(1.0, 2.0).filter { it < have - 0.0001 }.forEach { p -> Quick("$verb ${Money.fmt(p)}", eatColor) { set(have - p) } }
                    }
                    if (measured && have > step * 2) Quick("Половину", eatColor) { set(snapTo(have / 2, step)) }
                    Quick(when { food -> "Съел всё"; water -> "Выпил всё"; else -> "Всё" }, eatColor) { set(0.0) }
                }
                if (v < full - 0.0001 && diff >= -0.0001) Quick("До полной", addColor) { set(full) }
                if (diff <= 0.0001) buy()
            }

            // Other things marked at this stop
            if (lines.size > 1 || (lines.size == 1 && lines[0].item.id != item.id)) {
                Text("⛺ Привал: " + stopSummary(state, lines), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            Button(
                enabled = lines.isNotEmpty(), onClick = onWrite, modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = writeColor, contentColor = Color.White),
            ) {
                Text(
                    when (lines.size) { 0 -> "Сначала сдвинь ползунок"; 1 -> oneLine(state, lines[0]); else -> "Записать привал (${lines.size})" },
                    fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The stop that waits to be written while no panel is open: what it holds, and the same one button. */
@Composable
internal fun StopBar(state: AppState, lines: List<StopLine>, modifier: Modifier = Modifier, onReset: () -> Unit, onWrite: () -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp), shadowElevation = 16.dp, tonalElevation = 3.dp) {
        Column(Modifier.padding(horizontal = 12.dp).padding(top = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("⛺ Привал: " + stopSummary(state, lines), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = onReset) { Text("Сбросить") }
            }
            Button(
                onClick = onWrite, modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = writeColor, contentColor = Color.White),
            ) {
                Text(if (lines.size == 1) oneLine(state, lines[0]) else "Записать привал (${lines.size})", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
