package md.serghei.tripdiary

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate
import kotlin.random.Random

/** Three small goals for every day; each gives experience once. */
object Quests {
    class Quest(val id: String, val emoji: String, val label: String, val goal: Double, val unit: String, val xp: Int,
                val value: (Period?, List<Entry>) -> Double)
    class Progress(val quest: Quest, val now: Double) { val done: Boolean get() = now >= quest.goal }

    /** Experience earned by quests so far. */
    var bonus by mutableIntStateOf(0)
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("quests", Context.MODE_PRIVATE)
    fun load(ctx: Context) { bonus = prefs(ctx).getInt("bonus", 0) }

    private val marks = setOf(EntryType.DANGER, EntryType.WEATHER, EntryType.SURFACE, EntryType.SPRING, EntryType.SHOP, EntryType.CAMP)

    private fun pool(kind: Catalog.Kind): Pair<List<Quest>, List<Quest>> {
        // A day's distance for a hiker, a cyclist and a motorcyclist differs by an order
        val k = when (kind) { Catalog.Kind.HIKER -> 0.3; Catalog.Kind.CYCLIST -> 1.0; Catalog.Kind.MOTO -> 5.0 }
        val km = { p: Period?, _: List<Entry> -> (p?.stats?.distM ?: 0.0) / 1000 }
        val way = listOf(
            Quest("km1", "🛣", "Путь за день", 20 * k, "км", 60, km),
            Quest("km2", "🛣", "Путь за день", 40 * k, "км", 120, km),
            Quest("km3", "🛣", "Путь за день", 60 * k, "км", 200, km),
        )
        val other = listOf(
            Quest("up1", "⛰", "Набор высоты", 200.0, "м", 80) { p, _ -> p?.stats?.ascentM ?: 0.0 },
            Quest("up2", "⛰", "Набор высоты", 500.0, "м", 180) { p, _ -> p?.stats?.ascentM ?: 0.0 },
            Quest("water", "💧", "Выпить воды", 2000.0, "мл", 50) { _, e -> e.sumOf { it.waterMl ?: 0 }.toDouble() },
            Quest("kcal", "🍗", "Съесть", 1500.0, "ккал", 40) { _, e -> e.sumOf { it.kcal ?: 0 }.toDouble() },
            Quest("photo", "📷", "Сделать фото", 3.0, "шт", 50) { _, e -> e.sumOf { it.photos.size }.toDouble() },
            Quest("marks", "📍", "Отметить события в пути", 3.0, "шт", 50) { _, e -> e.count { it.type in marks }.toDouble() },
            Quest("rest", "😴", "Сделать привал", 1.0, "шт", 30) { _, e -> e.count { it.type == EntryType.REST }.toDouble() },
        )
        return way to other
    }

    /** The same three quests all day: chosen by the date. */
    fun today(kind: Catalog.Kind, date: LocalDate = LocalDate.now()): List<Quest> {
        val (way, other) = pool(kind)
        val r = Random(date.toEpochDay())
        return listOf(way[r.nextInt(way.size)]) + other.shuffled(r).distinctBy { it.label }.take(2)
    }

    /** Progress of today's quests; newly finished ones are paid out and returned in [fresh]. */
    fun check(ctx: Context, kind: Catalog.Kind, today: Period?, own: List<Entry>, fresh: (Quest) -> Unit = {}): List<Progress> {
        val date = LocalDate.now()
        val from = date.atStartOfDay(Fmt.zone).toInstant().toEpochMilli()
        val mine = own.filter { !it.imported && it.time >= from }
        val key = "done_${date.toEpochDay()}"
        val p = prefs(ctx)
        val paid = p.getStringSet(key, emptySet())!!.toMutableSet()
        val out = today(kind, date).map { Progress(it, it.value(today, mine)) }
        out.filter { it.done && it.quest.id !in paid }.forEach {
            paid += it.quest.id
            bonus += it.quest.xp
            fresh(it.quest)
        }
        p.edit().putStringSet(key, paid).putInt("bonus", bonus).apply()
        return out
    }
}

/** Climbs as bosses: the longer and steeper, the more experience. Found in the recorded tracks. */
object Bosses {
    class Boss(val time: Long, val gainM: Double, val lenM: Double) {
        val grade: Double get() = if (lenM > 0) gainM / lenM * 100 else 0.0
        val xp: Int get() = (gainM * (1 + grade / 5)).toInt()
        val rank: String get() = when {
            gainM < 100 -> "Холм"
            gainM < 250 -> "Перевал"
            gainM < 500 -> "Гора"
            else -> "Великан"
        }
    }

    /**
     * A climb runs from a low point to the highest point after it, until the road drops 15 m.
     * It counts from 60 m of gain, 500 m of length and 3 % of average slope (phone altitude is noisy).
     */
    fun find(done: List<TrackPoints>): List<Boss> {
        val out = ArrayList<Boss>()
        for (p in done) {
            if (p.size < 3 || p.ele.all { it == 0.0 }) continue
            var s = 0; var top = 0
            fun finish() {
                val gain = p.ele[top] - p.ele[s]
                if (gain < 60) return
                var len = 0.0
                for (i in s + 1..top) len += Geo.dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i])
                if (len >= 500 && gain / len >= 0.03) out += Boss(p.time[top], gain, len)
            }
            for (i in 1 until p.size) {
                if (p.seg[i] != p.seg[i - 1]) { finish(); s = i; top = i; continue }
                when {
                    p.ele[i] > p.ele[top] -> top = i
                    top == s && p.ele[i] < p.ele[s] -> { s = i; top = i }
                    p.ele[top] - p.ele[i] > 15 -> { finish(); s = i; top = i }
                }
            }
            finish()
        }
        return out
    }
}
