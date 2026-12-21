package md.serghei.tripdiary

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime

// ---------- bars ----------

/** Today's bars, 0–100. Rough game estimates, not medicine. */
class Bars(val food: Int, val water: Int, val stamina: Int, val needKcal: Int, val needMl: Int, val kcal: Int, val ml: Int)

object Game {
    /** Share of the waking day (6:00–22:00) already passed. */
    private fun dayShare(): Double {
        val h = LocalTime.now().let { it.hour + it.minute / 60.0 }
        return ((h - 6) / 16).coerceIn(0.15, 1.0)
    }

    fun bars(today: Period): Bars {
        val w = Hero.weight
        val km = today.stats.distM / 1000
        val hours = today.stats.movingSec / 3600.0
        val hot = (today.temp?.second ?: 20.0) > 25
        val needKcal = (22 * w * dayShare() + km * 28 * w / 85).toInt().coerceAtLeast(300)
        val needMl = (35 * w * dayShare() + hours * (if (hot) 750 else 500)).toInt().coerceAtLeast(300)
        val fatigue = km * 0.8 + today.stats.ascentM * 0.06
        return Bars(
            food = (today.kcal * 100.0 / needKcal).toInt().coerceIn(0, 100),
            water = (today.waterMl * 100.0 / needMl).toInt().coerceIn(0, 100),
            stamina = (100 - fatigue).toInt().coerceIn(0, 100),
            needKcal = needKcal, needMl = needMl, kcal = today.kcal, ml = today.waterMl,
        )
    }

    // ---------- experience ----------

    fun xp(total: Period?, unlocked: Int): Int =
        if (total == null) unlocked * 100
        else (total.stats.distM / 100).toInt() + total.stats.ascentM.toInt() + unlocked * 100 +
            total.entries.count { it.photos.isNotEmpty() } * 5

    /** Level n needs 250·n² XP. */
    fun level(xp: Int): Int = Math.sqrt(xp / 250.0).toInt() + 1
    fun xpFor(level: Int): Int = 250 * (level - 1) * (level - 1)

    fun title(level: Int): String = when {
        level < 3 -> "Новичок"
        level < 5 -> "Путник"
        level < 8 -> "Странник"
        level < 12 -> "Бывалый"
        level < 16 -> "Покоритель дорог"
        else -> "Легенда"
    }
}

// ---------- achievements ----------

class Ach(val id: String, val emoji: String, val title: String, val how: String, val check: (AchData) -> Boolean)

class AchData(val days: List<Period>, val total: Period?, val moves: List<Move>, val items: List<Item>, val mates: Int)

object Achievements {
    private fun gravel(p: Period) = p.surfaces.filterKeys { it != "Асфальт" && it != "Плохой асфальт" }.values.sum()

    val all: List<Ach> = listOf(
        Ach("km10", "🚲", "Первые шаги", "10 км за день") { d -> d.days.any { it.stats.distM >= 10_000 } },
        Ach("km50", "🛣", "Полтинник", "50 км за день") { d -> d.days.any { it.stats.distM >= 50_000 } },
        Ach("km100", "💯", "Сотка", "100 км за день") { d -> d.days.any { it.stats.distM >= 100_000 } },
        Ach("km150", "🚀", "Марафонец", "150 км за день") { d -> d.days.any { it.stats.distM >= 150_000 } },
        Ach("tot500", "🗺", "Пятисотка", "500 км за поездку") { d -> (d.total?.stats?.distM ?: 0.0) >= 500_000 },
        Ach("tot1000", "🌍", "Тысячник", "1000 км за поездку") { d -> (d.total?.stats?.distM ?: 0.0) >= 1_000_000 },
        Ach("asc1000", "🐐", "Горный козёл", "1000 м набора за день") { d -> d.days.any { it.stats.ascentM >= 1000 } },
        Ach("asc2000", "🏔", "Покоритель вершин", "2000 м набора за день") { d -> d.days.any { it.stats.ascentM >= 2000 } },
        Ach("gravel30", "🪨", "Гравийщик", "30 км не по асфальту за день") { d -> d.days.any { gravel(it) >= 30 } },
        Ach("water3", "🐫", "Верблюд наоборот", "3 л воды за день") { d -> d.days.any { it.waterMl >= 3000 } },
        Ach("kcal4000", "🍗", "Топка", "4000 ккал за день") { d -> d.days.any { it.kcal >= 4000 } },
        Ach("camp", "⛺", "Под звёздами", "первая ночёвка") { d -> d.total?.entries?.any { it.type == EntryType.CAMP } == true },
        Ach("spring", "🚰", "Водолаз", "отметил родник") { d -> d.total?.entries?.any { it.type == EntryType.SPRING } == true },
        Ach("danger", "🛡", "Бдительный", "отметил опасность") { d -> d.total?.entries?.any { it.type == EntryType.DANGER } == true },
        Ach("photo50", "📸", "Летописец", "50 записей с фото") { d -> (d.total?.entries?.count { it.photos.isNotEmpty() } ?: 0) >= 50 },
        Ach("days7", "📅", "Неделя в пути", "7 дней с треком") { d -> d.days.count { it.stats.distM > 5_000 } >= 7 },
        Ach("early", "🌅", "Ранняя пташка", "в пути до 6 утра") { d ->
            d.days.any { it.stats.distM > 1000 } && Db.peek()?.let { db ->
                db.tracks().any { t -> t.kind == TrackKind.DONE && db.points(t.id).let { p -> (0 until p.size).any { i -> Fmt.time(p.time[i]) < "06:00" } } }
            } == true
        },
        Ach("craft", "⚗️", "Алхимик", "первый крафт") { d -> d.moves.any { it.kind == "craft" } },
        Ach("craft3", "🧪", "Мастер зелий", "изотоник ★★★") { d -> d.items.any { tierOf(it) >= 3 } },
        Ach("give", "🤝", "Щедрая душа", "передал вещь спутнику") { d -> d.moves.any { it.kind == "give" } },
        Ach("party", "👥", "Отряд собран", "спутник в отряде") { d -> d.mates > 0 },
        Ach("equip5", "🛡", "В полной выкладке", "5 слотов экипировки заняты") { d -> d.items.count { it.equipped && it.slot != EquipSlot.BIKE } >= 5 },
        Ach("cheap", "🪙", "Скупой рыцарь", "день 50+ км меньше чем за 5 €") { d -> d.days.any { it.stats.distM >= 50_000 && it.eur < 5 && it.entries.isNotEmpty() } },
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ach", Context.MODE_PRIVATE)

    /** id → unlock time. */
    fun unlocked(ctx: Context): Map<String, Long> = prefs(ctx).all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()

    /** Checks everything and stores new unlocks. Returns the new ones. */
    fun update(ctx: Context, data: AchData): List<Ach> {
        val have = unlocked(ctx)
        val fresh = all.filter { it.id !in have && runCatching { it.check(data) }.getOrDefault(false) }
        if (fresh.isNotEmpty()) {
            val now = System.currentTimeMillis()
            prefs(ctx).edit().apply { fresh.forEach { putLong(it.id, now) } }.apply()
        }
        return fresh
    }
}

// ---------- chronicle ----------

object Chronicle {
    fun day(p: Period, n: Int, date: LocalDate, unlocked: List<Ach>): String = buildString {
        append("День $n, ${Fmt.date(date)}. ")
        val who = "${Hero.avatar} ${Hero.name.ifBlank { "Герой" }}"
        val s = p.stats
        if (s.distM > 500) {
            append("$who преодолел ${Fmt.km(s.distM)}")
            if (s.movingSec > 0) append(" за ${Fmt.duration(s.movingSec)} в движении")
            if (s.ascentM >= 50) append(" и набрал ${s.ascentM.toInt()} м высоты")
            append(". ")
        } else append("$who отдыхал или стоял на месте. ")
        if (p.surfaces.isNotEmpty()) {
            append("Под колёсами: " + p.surfaces.entries.sortedByDescending { it.value }
                .joinToString(", ") { "${it.key.lowercase()} ${it.value.toInt()} км" } + ". ")
        }
        val weather = p.entries.filter { it.type == EntryType.WEATHER }.map { it.displayTitle().lowercase() }.distinct()
        p.temp?.let { (lo, hi) -> append("Термометр показывал ${lo.toInt()}…${hi.toInt()}°") }
        if (weather.isNotEmpty()) append(if (p.temp != null) ", " else "Погода: ").append(weather.joinToString(", "))
        if (p.temp != null || weather.isNotEmpty()) append(". ")
        if (p.kcal > 0 || p.foods.isNotEmpty()) {
            val foods = p.foods.map { it.displayTitle() }.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
                .entries.sortedByDescending { it.value }.take(5).joinToString(", ") { it.key.lowercase() }
            append("Съедено ${p.kcal} ккал" + (if (foods.isNotEmpty()) ": $foods" else "") + ". ")
        }
        if (p.waterMl > 0) append("Выпито ${Fmt.liters(p.waterMl)}. ")
        val crafted = p.bag.filter { it.second > 0 && it.first.contains("★") }.map { it.first.substringBefore('|') }
        if (crafted.isNotEmpty()) append("В походной алхимии сварено: ${crafted.joinToString()}. ")
        if (p.spent.isNotEmpty()) {
            val cats = p.spent.groupBy { Money.category(it) }.map { (c, l) -> "${c.lowercase()} ${p.eurOf(l).toInt()} €" }
            append("Казна похудела на ${p.eur.toInt()} € (${cats.joinToString(", ")}). ")
        }
        val dangers = p.entries.filter { it.type == EntryType.DANGER }.map { it.displayTitle().lowercase() }
        if (dangers.isNotEmpty()) append("Опасности на пути: ${dangers.joinToString()}. ")
        val springs = p.entries.count { it.type == EntryType.SPRING }
        if (springs > 0) append("Найдено родников: $springs. ")
        p.hr?.let { (avg, max) -> append("Сердце билось в среднем $avg, до $max ударов. ") }
        p.entries.lastOrNull { it.type == EntryType.CAMP }?.let { append("Ночлег: ${it.displayTitle().lowercase()}. ") }
        if (unlocked.isNotEmpty()) append("Получено достижение: " + unlocked.joinToString { "${it.emoji} «${it.title}»" } + ". ")
    }.trim()
}

// ---------- screen ----------

@Composable
fun Bar(emoji: String, label: String, value: Int, color: Color, hint: String) {
    Column(Modifier.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("$emoji $label", fontSize = 13.sp, modifier = Modifier.width(120.dp))
            Box(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x22000000))) {
                Box(Modifier.fillMaxWidth(value / 100f).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(color))
            }
            Text(" $value %", fontSize = 12.sp, modifier = Modifier.width(48.dp))
        }
        Text(hint, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun HeroBars(b: Bars) {
    Bar("🍗", "Сытость", b.food, Color(0xFFEF6C00), "${b.kcal} из ~${b.needKcal} ккал к этому часу")
    Bar("💧", "Вода", b.water, Color(0xFF1E88E5), "${Fmt.liters(b.ml)} из ~${Fmt.liters(b.needMl)}")
    Bar("⚡", "Выносливость", b.stamina, Color(0xFF43A047), "падает с километрами и подъёмами, утром снова 100 %")
    val warn = buildList {
        if (b.food < 50 && b.needKcal > 600) add("🍗 Герой голоден — пора перекусить")
        if (b.water < 50 && b.needMl > 600) add("💧 Пора попить")
        if (b.stamina < 25) add("⚡ Силы на исходе — подумай о ночлеге")
    }
    warn.forEach { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
}

/** «Итоги → Герой»: level, today's bars, achievements, chronicle. */
@Composable
fun HeroTab(state: AppState, days: List<Period>, total: Period?) {
    val ctx = LocalContext.current
    var unlocked by remember { mutableStateOf(Achievements.unlocked(ctx)) }
    LaunchedEffect(days, total) {
        withContext(Dispatchers.Default) { Achievements.update(ctx, AchData(days, total, state.moves, state.items, Party.mates.size)) }
        unlocked = Achievements.unlocked(ctx)
    }
    val today = days.firstOrNull { Fmt.day(it.from) == LocalDate.now() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val xp = Game.xp(total, unlocked.size)
        val lvl = Game.level(xp)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Hero.avatar, fontSize = 44.sp)
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(Hero.name.ifBlank { "Герой" }, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Уровень $lvl · ${Game.title(lvl)}", fontSize = 14.sp)
                    }
                }
                val from = Game.xpFor(lvl); val to = Game.xpFor(lvl + 1)
                Bar("⭐", "Опыт", ((xp - from) * 100 / (to - from).coerceAtLeast(1)).coerceIn(0, 100), Color(0xFFFFB300),
                    "$xp XP, до уровня ${lvl + 1}: ${to - xp}. Опыт: 1 за 100 м, 1 за метр подъёма, 100 за достижение, 5 за фото")
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Сегодня", fontWeight = FontWeight.Bold)
                if (today != null) HeroBars(Game.bars(today)) else Text("Сегодня ещё ничего не записано", fontSize = 13.sp)
            }
        }
        Text("🏆 Достижения ${unlocked.size} из ${Achievements.all.size}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Achievements.all.forEach { a ->
                val got = unlocked[a.id]
                Column(
                    Modifier.width(104.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (got != null) Color(0x33FFB300) else MaterialTheme.colorScheme.surfaceVariant)
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(if (got != null) a.emoji else "🔒", fontSize = 28.sp, modifier = Modifier.alpha(if (got != null) 1f else 0.5f))
                    Text(a.title, fontSize = 12.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                    Text(a.how, fontSize = 10.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider()
        Text("📜 Летопись", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        if (days.isEmpty()) Text("Летопись начнётся с первого дня пути.", fontSize = 13.sp)
        val ordered = days.sortedBy { it.from }
        ordered.asReversed().forEach { p ->
            val n = ordered.indexOf(p) + 1
            val date = Fmt.day(p.from)
            val got = Achievements.all.filter { a -> unlocked[a.id]?.let { Fmt.day(it) == date } == true }
            Card(Modifier.fillMaxWidth()) {
                Text(Chronicle.day(p, n, date, got), Modifier.padding(12.dp), fontSize = 14.sp)
            }
        }
    }
}
