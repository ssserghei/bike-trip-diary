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
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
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

    /**
     * Simulates today in 5-minute steps, like a game: food and water tanks burn down with time and
     * kilometres and fill up with what was eaten and drunk; stamina drops with km and climbs and
     * comes back during stops, a rest («Привал») and sleep.
     */
    fun bars(own: List<Entry>, done: List<TrackPoints>, hot: Boolean, now: Long = System.currentTimeMillis()): Bars {
        val w = Hero.weight
        val dayStart = LocalDate.now().atTime(6, 0).atZone(Fmt.zone).toInstant().toEpochMilli()
        val midnight = LocalDate.now().atStartOfDay(Fmt.zone).toInstant().toEpochMilli()
        val step = 5 * 60_000L
        val n = (((now - dayStart) / step).toInt() + 1).coerceAtLeast(1)
        val km = DoubleArray(n); val up = DoubleArray(n)
        for (p in done) {
            if (!p.hasTime) continue
            for (i in 1 until p.size) {
                val t = p.time[i]
                if (t < midnight || t > now || p.seg[i] != p.seg[i - 1]) continue
                val k = ((t - dayStart) / step).toInt().coerceIn(0, n - 1)
                km[k] += Geo.dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i]) / 1000
                val dh = p.ele[i] - p.ele[i - 1]
                if (dh in 0.5..30.0) up[k] += dh
            }
        }
        val today = own.filter { it.time in midnight..now }
        val kcalIn = DoubleArray(n); val mlIn = DoubleArray(n); val rest = IntArray(n); val sick = IntArray(n)
        for (e in today) {
            val k = ((e.time - dayStart) / step).toInt().coerceIn(0, n - 1)
            if (e.sub == Forage.ROTTEN) sick[k]++
            e.kcal?.let { kcalIn[k] += it }
            e.waterMl?.let { mlIn[k] += it }
            if (e.type == EntryType.REST) rest[k] = when (e.sub) { "Сон" -> 3; "Дневной сон" -> 2; else -> 1 }
        }
        val foodCap = 1500.0; val waterCap = 1500.0
        var food = 0.7 * foodCap; var water = 0.8 * waterCap; var stamina = 100.0
        var still = 0 // steps in a row without moving
        var needK = 0.0; var needW = 0.0
        for (k in 0 until n) {
            val h = step / 3_600_000.0
            val moving = km[k] > 0.05
            val burnK = 1.0 * w * h + km[k] * 28 * w / 85 + up[k] * w / 85 * 0.3
            val burnW = 2.0 * w * h + (if (moving) (if (hot) 750.0 else 500.0) * h else 0.0)
            needK += burnK; needW += burnW
            food = (food - burnK + kcalIn[k]).coerceIn(0.0, foodCap * 1.2)
            water = (water - burnW + mlIn[k]).coerceIn(0.0, waterCap * 1.2)
            stamina -= km[k] * 0.8 + up[k] * 0.06
            still = if (moving) 0 else still + 1
            // stopped for more than 10 minutes: resting
            if (still > 2) stamina += 12 * h * (if (food < 0.2 * foodCap || water < 0.2 * waterCap) 0.3 else 1.0)
            if (kcalIn[k] > 0) stamina += minOf(8.0, kcalIn[k] / 100)
            if (mlIn[k] > 0) stamina += minOf(4.0, mlIn[k] / 250)
            when (rest[k]) { 1 -> stamina += 10.0; 2 -> stamina += 35.0; 3 -> stamina = 100.0 }
            // Food that had gone bad fills the stomach and takes the strength away
            stamina -= ROTTEN_COST * sick[k]
            // running empty hurts
            if (food < 0.1 * foodCap || water < 0.1 * waterCap) stamina -= if (moving) 2.0 else 0.5
            stamina = stamina.coerceIn(0.0, 100.0)
        }
        return Bars(
            food = (food * 100 / foodCap).toInt().coerceIn(0, 100),
            water = (water * 100 / waterCap).toInt().coerceIn(0, 100),
            stamina = stamina.toInt(),
            needKcal = needK.toInt(), needMl = needW.toInt(),
            kcal = today.sumOf { it.kcal ?: 0 }, ml = today.sumOf { it.waterMl ?: 0 },
        )
    }

    /** What one helping of rotten food takes off the stamina bar. */
    const val ROTTEN_COST = 15.0

    /** Typical speed of the hero's class, km/h, until the recording shows the real one. */
    fun pace(kind: Catalog.Kind): Double {
        if (Recorder.active && Recorder.movingSec > 900 && Recorder.distM > 2000) return Recorder.distM / Recorder.movingSec * 3.6
        return when (kind) { Catalog.Kind.HIKER -> 4.5; Catalog.Kind.CYCLIST -> 15.0; Catalog.Kind.MOTO -> 60.0 }
    }

    /**
     * How long the water and food in the bag last on the move: hours and km.
     * Same burn rates as the bars; heat and a high pulse make the water go faster.
     */
    class Supply(val waterH: Double, val waterKm: Double, val foodH: Double, val foodKm: Double)

    fun supply(waterMl: Double, kcal: Double, kind: Catalog.Kind, hot: Boolean, bpm: Int?): Supply {
        val w = Hero.weight
        val v = pace(kind)
        var perH = 2.0 * w + if (kind == Catalog.Kind.MOTO) 150.0 else if (hot) 750.0 else 500.0
        if (bpm != null && bpm > 140) perH *= 1.0 + (bpm - 140) / 100.0
        // A motorcycle carries the rider: only the body's own burn counts
        val kcalH = 1.0 * w + if (kind == Catalog.Kind.MOTO) 0.5 * w else v * (if (kind == Catalog.Kind.HIKER) 60.0 else 28.0) * w / 85
        val wh = waterMl / perH; val fh = kcal / kcalH
        return Supply(wh, wh * v, fh, fh * v)
    }

    fun supplyText(s: Supply, waterMl: Double, kcal: Double): String {
        fun part(h: Double, km: Double) = if (h >= 48) "2+ дн" else "~${Fmt.duration((h * 3600).toLong())} ч, ${km.toInt()} км"
        return "💧 " + (if (waterMl < 1) "воды нет" else "хватит на " + part(s.waterH, s.waterKm)) +
            "   🍗 " + (if (kcal < 1) "еды нет" else "хватит на " + part(s.foodH, s.foodKm))
    }

    // ---------- experience ----------

    fun xp(total: Period?, unlocked: Int): Int =
        if (total == null) unlocked * 100
        else (total.stats.distM / 100).toInt() + total.stats.ascentM.toInt() + unlocked * 100 +
            total.entries.count { it.photos.isNotEmpty() && Beasts.of(it)?.dangerous != true } * 5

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

class AchData(val days: List<Period>, val total: Period?, val moves: List<Move>, val items: List<Item>, val mates: Int, val flags: Set<String> = emptySet())

object Achievements {
    private fun gravel(p: Period) = p.surfaces.filterKeys { it != "Асфальт" && it != "Плохой асфальт" }.values.sum()

    private fun repairs(d: AchData) = d.total?.entries?.count { it.type == EntryType.NOTE && it.sub == Knowledge.REPAIR_MARK } ?: 0
    private fun foraged(d: AchData) = (d.total?.entries?.count { it.sub in Forage.free } ?: 0) + d.moves.count { it.note == Forage.PLACE }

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
        Ach("km200", "🦾", "Железный", "200 км за день") { d -> d.days.any { it.stats.distM >= 200_000 } },
        Ach("tot2000", "🧭", "Две тысячи", "2000 км за поездку") { d -> (d.total?.stats?.distM ?: 0.0) >= 2_000_000 },
        Ach("tot5000", "👑", "Король дорог", "5000 км за поездку") { d -> (d.total?.stats?.distM ?: 0.0) >= 5_000_000 },
        Ach("everest", "🗻", "Свой Эверест", "8849 м набора за поездку") { d -> (d.total?.stats?.ascentM ?: 0.0) >= 8849 },
        Ach("days30", "🗓", "Месяц в пути", "30 дней с треком") { d -> d.days.count { it.stats.distM > 5_000 } >= 30 },
        Ach("rest", "😴", "Привал!", "отметил отдых") { d -> d.total?.entries?.any { it.type == EntryType.REST } == true },
        Ach("rest5", "🧘", "Неспешный", "5 привалов за день") { d -> d.days.any { p -> p.entries.count { it.type == EntryType.REST } >= 5 } },
        Ach("sleep", "🛌", "Богатырский сон", "отметил сон") { d -> d.total?.entries?.any { it.type == EntryType.REST && it.sub.contains("сон", true) } == true },
        Ach("gourmet", "🍽", "Гурман", "8 разных блюд за день") { d -> d.days.any { p -> p.foods.map { it.displayTitle().lowercase() }.distinct().size >= 8 } },
        Ach("hermit", "🏕", "Отшельник", "день 30+ км без трат") { d -> d.days.any { it.stats.distM >= 30_000 && it.spent.isEmpty() } },
        Ach("night", "🦉", "Ночной гонщик", "в пути после 22:00") { d ->
            Db.peek()?.let { db ->
                db.tracks().any { t -> t.kind == TrackKind.DONE && db.points(t.id).let { p -> (0 until p.size).any { i -> Fmt.time(p.time[i]) >= "22:00" } } }
            } == true
        },
        Ach("rain", "☔", "Промокший", "отметил дождь") { d -> d.total?.entries?.any { it.type == EntryType.WEATHER && (it.sub.contains("Дожд") || it.sub.contains("Ливень") || it.sub.contains("Гроза")) } == true },
        Ach("hot35", "🔥", "Пекло", "35° и выше") { d -> d.days.any { (it.temp?.second ?: 0.0) >= 35 } },
        Ach("cold0", "🥶", "Морозостойкий", "ниже 0°") { d -> d.days.any { (it.temp?.first ?: 10.0) < 0 } },
        Ach("hr170", "❤️‍🔥", "Сердце льва", "пульс 170+") { d -> d.days.any { (it.hr?.second ?: 0) >= 170 } },
        Ach("danger10", "☢️", "Сталкер", "10 отмеченных опасностей") { d -> (d.total?.entries?.count { it.type == EntryType.DANGER } ?: 0) >= 10 },
        Ach("spring10", "🪄", "Лозоходец", "10 родников") { d -> (d.total?.entries?.count { it.type == EntryType.SPRING } ?: 0) >= 10 },
        Ach("photo100", "🎞", "Кинохроника", "100 записей с фото") { d -> (d.total?.entries?.count { it.photos.isNotEmpty() } ?: 0) >= 100 },
        Ach("craft10", "🧙", "Зельевар", "10 крафтов") { d -> d.moves.count { it.kind == "craft" && it.delta > 0 } >= 10 },
        Ach("hr3h", "💚", "Ровный мотор", "3 часа в движении в своих лимитах пульса") { d -> "hr3h" in d.flags },
        Ach("hrfull", "❤️‍🔥", "Шкала до края", "пульс дошёл до верхнего порога") { d -> "hrfull" in d.flags },
        Ach("give5", "🎁", "Меценат", "5 передач спутникам") { d -> d.moves.count { it.kind == "give" } >= 5 },
        Ach("wornout", "🩹", "Сносил до дыр", "выбросил сношенную вещь") { d -> d.moves.any { m -> m.kind == "lose" && d.items.any { it.id == m.itemId && !it.consumable } } },
        Ach("forage", "🥒", "Подножный корм", "съел по пути то, что нашёл или чем угостили") { d -> foraged(d) >= 1 },
        Ach("forage10", "🧺", "Собиратель", "10 раз ел по пути найденное или подаренное") { d -> foraged(d) >= 10 },
        Ach("knot1", "🪢", "Первый узел", "освоил узел в «Знаниях»") { _ -> Knowledge.count(Section.KNOTS) >= 1 },
        Ach("knot5", "🧵", "Вяжу не глядя", "освоил 5 узлов") { _ -> Knowledge.count(Section.KNOTS) >= 5 },
        Ach("knotAll", "⚓", "Мастер узлов", "освоил все узлы") { _ -> Knowledge.count(Section.KNOTS) >= Knowledge.total(Section.KNOTS) },
        Ach("mech", "🔧", "Теоретик", "изучил весь ремонт") { _ -> Knowledge.count(Section.REPAIR) >= Knowledge.total(Section.REPAIR) },
        Ach("fix1", "🩹", "Полевой ремонт", "починил что-то в пути") { d -> repairs(d) >= 1 },
        Ach("fix3", "🛠", "Сам себе механик", "3 ремонта в пути") { d -> repairs(d) >= 3 },
        Ach("fix10", "⚙️", "Веломастер", "10 ремонтов в пути") { d -> repairs(d) >= 10 },
        Ach("medic", "⛑", "Санитар", "изучил всю первую помощь") { _ -> Knowledge.count(Section.AID) >= Knowledge.total(Section.AID) },
        Ach("scout", "🏕", "Бывалый", "изучил весь раздел «Лагерь»") { _ -> Knowledge.count(Section.CAMP) >= Knowledge.total(Section.CAMP) },
        Ach("sage", "📚", "Энциклопедист", "освоил всю базу знаний") { _ -> Knowledge.learned.size >= Knowledge.all.size },
        Ach("stage5", "🏁", "Пять этапов", "5 этапов") { d -> (d.total?.entries?.count { it.type == EntryType.STAGE } ?: 0) >= 5 },
    ) + Beasts.goals.map { g -> Ach(g.id, g.emoji, g.title, g.how) { d -> g.now(d.total?.entries.orEmpty()) >= g.goal } }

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
        val beasts = Beasts.meetings(p.entries).map { e -> e.sub.ifBlank { Beasts.OTHER }.lowercase() + (if (e.title.isNotBlank()) " «${e.title}»" else "") }
        if (beasts.isNotEmpty()) append("Встречи со зверями: ${beasts.distinct().joinToString()}. ")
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
    Bar("🍗", "Сытость", b.food, Color(0xFFEF6C00), "съедено ${b.kcal} ккал, потрачено ~${b.needKcal} · еда наполняет")
    Bar("💧", "Вода", b.water, Color(0xFF1E88E5), "выпито ${Fmt.liters(b.ml)}, ушло ~${Fmt.liters(b.needMl)} · питьё наполняет")
    Bar("⚡", "Выносливость", b.stamina, Color(0xFF43A047), "км и подъёмы отнимают; стоянка, еда, «😴 Привал» и сон возвращают")
    val warn = buildList {
        if (b.food < 30) add("🍗 Герой голоден — пора перекусить")
        if (b.water < 30) add("💧 Пора попить")
        if (b.stamina < 25) add("⚡ Силы на исходе — привал или ночлег")
    }
    warn.forEach { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
}

/** «Итоги → Герой»: level, today's bars, achievements, chronicle. */
@Composable
fun HeroTab(state: AppState, days: List<Period>, total: Period?) {
    val ctx = LocalContext.current
    var unlocked by remember { mutableStateOf(Achievements.unlocked(ctx)) }
    LaunchedEffect(days, total) {
        withContext(Dispatchers.Default) { Achievements.update(ctx, AchData(days, total, state.moves, state.items, Party.mates.size, HeartRate.flags(ctx))) }
        unlocked = Achievements.unlocked(ctx)
    }
    val today = days.firstOrNull { Fmt.day(it.from) == LocalDate.now() }
    var bars by remember { mutableStateOf<Bars?>(null) }
    var bosses by remember { mutableStateOf<List<Bosses.Boss>>(emptyList()) }
    var quests by remember { mutableStateOf<List<Quests.Progress>>(emptyList()) }
    val tick by produceState(0) { while (true) { delay(300_000); value++ } }
    LaunchedEffect(state.version, today, tick) {
        Recorder.trackId?.let { state.forget(it) }
        val done = state.donePoints()
        val own = state.entries.filter { !it.imported }
        val hot = (today?.temp?.second ?: 20.0) > 25
        bars = withContext(Dispatchers.Default) { Game.bars(own, done, hot) }
        bosses = withContext(Dispatchers.Default) { Bosses.find(done) }
        quests = Quests.check(ctx, state.kind, today, own) { q ->
            Sfx.play(Sfx.Kind.CRAFT)
            state.message = "🎯 " + Lang.tr("Задание выполнено") + ": " + Lang.tr(q.label) + " +${q.xp} XP"
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val xp = Game.xp(total, unlocked.size) + Quests.bonus + bosses.sumOf { it.xp } + Beasts.xp(state.entries)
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
                    "$xp XP, до уровня ${lvl + 1}: ${to - xp}. Опыт: 1 за 100 м, 1 за метр подъёма, 100 за достижение, 5 за фото, 20–150 за нового зверя")
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Сегодня", fontWeight = FontWeight.Bold)
                bars?.let { HeroBars(it) }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("🎯 Задания дня", fontWeight = FontWeight.Bold)
                quests.forEach { q ->
                    Bar(if (q.done) "✅" else q.quest.emoji, q.quest.label, (q.now * 100 / q.quest.goal).toInt().coerceIn(0, 100), Color(0xFF7CB342),
                        "${minOf(q.now, q.quest.goal).toInt()} / ${q.quest.goal.toInt()} ${q.quest.unit} · +${q.quest.xp} XP")
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("👹 Боссы-подъёмы: ${bosses.size}, опыт ${bosses.sumOf { it.xp }} XP", fontWeight = FontWeight.Bold)
                if (bosses.isEmpty()) Text("Подъём от 60 м набора и 3 % уклона в записанном треке станет боссом. Чем длиннее и круче, тем больше опыта.", fontSize = 13.sp)
                bosses.sortedByDescending { it.xp }.take(5).forEach { b ->
                    Text("${Lang.tr(b.rank)}: +${b.gainM.toInt()} м, ${Fmt.km(b.lenM)}, ${String.format("%.1f", b.grade)} % · ${b.xp} XP · ${Fmt.date(Fmt.day(b.time))}", fontSize = 13.sp)
                }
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
