package md.serghei.tripdiary

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Kinds of diary entries and map markers. */
enum class EntryType(
    val label: String,
    val emoji: String,
    val color: Int,
    val subtypes: List<String> = emptyList(),
) {
    FOOD("Еда", "🍞", 0xFFEF6C00.toInt()),
    WATER("Вода", "💧", 0xFF0288D1.toInt()),
    NOTE("Заметка / фото", "📷", 0xFF6A1B9A.toInt()),
    SPRING("Родник", "🚰", 0xFF00838F.toInt(),
        listOf("Родник", "Колонка", "Колодец", "Кран на кладбище/церкви")),
    CAMP("Ночлег", "⛺", 0xFF2E7D32.toInt(),
        listOf("Дикая палатка", "Кемпинг", "Гостевой дом", "Отель", "Под крышей / у людей")),
    SHOP("Магазин / кафе", "🛒", 0xFF5D4037.toInt(),
        listOf("Магазин", "Кафе / ресторан", "Рынок", "Заправка")),
    SUPPLY("Расходники / аптечка", "💊", 0xFF00897B.toInt(),
        listOf("Таблетки", "Обезболивающее", "Электролит / соль", "Гель / батончик", "Крем от солнца",
            "Пластырь / бинт", "Батарейки / пауэрбанк", "Камера / заплатка", "Смазка цепи", "Прочее")),
    EXPENSE("Расход", "💸", 0xFFAD1457.toInt(),
        listOf("Продукты", "Транспорт", "Ремонт / запчасти", "Снаряжение / одежда", "Связь", "Вход / музей", "Аптека",
            "Стирка / душ", "Прочее")),
    WEATHER("Погода", "🌦", 0xFF1E88E5.toInt(),
        listOf("Дождь", "Ливень", "Гроза", "Сильный ветер", "Встречный ветер", "Жара", "Холод", "Туман", "Снег", "Солнце")),
    DANGER("Опасность", "⚠️", 0xFFC62828.toInt(),
        listOf("Собаки", "Трафик", "Яма / плохая дорога", "Крутой спуск", "Брод / вода", "Стройка / перекрыто",
            "Нет обочины", "Животные", "Другое")),
    SURFACE("Смена покрытия", "🛣", 0xFF455A64.toInt(),
        listOf("Асфальт", "Плохой асфальт", "Гравий", "Грунт", "Лесная тропа", "Брусчатка", "Песок / грязь")),
    REST("Отдых", "😴", 0xFF5E35B1.toInt(),
        listOf("Привал", "Перекус-стоп", "Дневной сон", "Сон")),
    BEAST("Зверь", "🐾", 0xFF558B2F.toInt(), Beasts.all.map { it.name } + Beasts.OTHER),
    STAGE("Начало этапа", "🏁", 0xFF283593.toInt()),
    POI("Точка", "📍", 0xFF616161.toInt());

    companion object {
        fun of(name: String?): EntryType = entries.firstOrNull { it.name == name } ?: POI
        /** Types that make sense as "something ahead on the route". */
        val routeTypes = setOf(SPRING, CAMP, SHOP, DANGER, SURFACE, POI, WATER)
    }
}

data class Entry(
    val id: Long = 0,
    val time: Long = System.currentTimeMillis(),
    val lat: Double? = null,
    val lon: Double? = null,
    val type: EntryType = EntryType.FOOD,
    val sub: String = "",
    val title: String = "",
    val kcal: Int? = null,
    val waterMl: Int? = null,
    val place: String = "",
    val note: String = "",
    val photos: List<String> = emptyList(),
    val price: Double? = null,
    /** How many pieces were used (pills, gels…). */
    val qty: Double? = null,
    val currency: String = "MDL",
    /** Waypoints that came from an imported GPX file, not from the diary. */
    val imported: Boolean = false,
    val trackId: Long? = null,
    /** The calories are the app's own rough guess (nobody gave a number): shown with «≈». */
    val kcalEst: Boolean = false,
    /** A mark that stays on the map whatever kind of places is chosen there. */
    val pinned: Boolean = false,
) {
    val hasLocation get() = lat != null && lon != null

    /** Calories as the diary shows them: a guessed number is marked. */
    fun kcalText(): String? = kcal?.let { (if (kcalEst) "≈" else "") + it }

    fun displayTitle(): String = when {
        // «Яблоко» eaten rotten is «Гнилое яблоко» in the diary, in the language of the screen
        title.isNotBlank() && sub == Forage.ROTTEN && (type == EntryType.FOOD || type == EntryType.WATER) -> Shabby.eaten(title, type == EntryType.WATER)
        title.isNotBlank() -> title
        sub.isNotBlank() -> sub
        else -> type.label
    }
}

enum class TrackKind(val label: String) { DONE("Пройденный"), PLAN("План маршрута") }

data class Track(
    val id: Long,
    val name: String,
    val kind: TrackKind,
    val visible: Boolean,
    val created: Long,
    val pointCount: Int,
    val lengthM: Double,
)

/** What the colour of a travelled track shows on the map. */
enum class TrackStyle(val emoji: String, val title: String) {
    SURFACE("🛣", "Покрытие"),
    SPEED("🚴", "Скорость, км/ч"),
    TEMP("🌡", "Температура"),
    HR("❤️", "Пульс, уд/мин"),
    ELE("⛰", "Высота, м"),
    GRADE("📐", "Уклон"),
    DAYS("📅", "По дням"),
    HOURS("🕑", "Время суток, ч"),
}

/** Track geometry kept in parallel arrays. time = 0 when the GPX had no time. */
class TrackPoints(
    val lat: DoubleArray,
    val lon: DoubleArray,
    val ele: DoubleArray,
    val time: LongArray,
    val seg: IntArray,
) {
    val size get() = lat.size
    val hasTime get() = size > 1 && time[0] > 0 && time[size - 1] > 0
}

/** Spending categories, currencies and conversion to euro. */
object Money {
    val currencies = listOf("MDL", "RON", "EUR")
    /** Euro per unit of currency; editable on the Tracks screen. */
    val defaultRates = mapOf("MDL" to 1 / 19.5, "RON" to 1 / 5.0, "EUR" to 1.0)
    val priced = setOf(EntryType.FOOD, EntryType.WATER, EntryType.CAMP, EntryType.SHOP, EntryType.EXPENSE, EntryType.SUPPLY)

    fun category(e: Entry): String = when (e.type) {
        EntryType.FOOD, EntryType.WATER, EntryType.SHOP -> "Еда и вода"
        EntryType.CAMP -> "Ночлег"
        EntryType.SUPPLY -> "Аптечка / расходники"
        EntryType.EXPENSE -> if (e.sub == "Продукты") "Еда и вода" else e.sub.ifBlank { "Прочее" }
        else -> "Прочее"
    }

    fun fmt(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else String.format("%.2f", v)

    /** "350 MDL + 40 RON" */
    fun byCurrency(list: List<Entry>): String =
        list.filter { it.price != null }.groupBy { it.currency }
            .map { (c, l) -> fmt(l.sumOf { it.price ?: 0.0 }) + " " + c }
            .joinToString(" + ")
}

/** Inventory: what is in the bags. Consumables are used up, gear wears out. */
/**
 * Sections of the bag, in the order the bag shows them. [consumable] is what a new thing of the section is by default:
 * used up (food, a roll of paper) or kept (a mug). In a [mixed] section each thing says it for itself, see [Item.consumable].
 */
enum class ItemCat(val label: String, val emoji: String, val consumable: Boolean, val defaultUnit: String, val mixed: Boolean = false) {
    FOOD("Еда", "🍞", true, "шт"),
    WATER("Вода и напитки", "💧", true, "мл"),
    MEDS("Аптечка", "💊", true, "шт"),
    HYGIENE("Гигиена", "🧼", false, "шт", mixed = true),
    SUPPLY("Расходники", "🧴", true, "шт"),
    CLOTHES("Одежда", "👕", false, "шт"),
    KITCHEN("Кухня", "🍳", false, "шт", mixed = true),
    SLEEP("Ночёвка", "⛺", false, "шт"),
    GEAR("Снаряжение", "🔦", false, "шт"),
    BIKE("Велосипед и запчасти", "🚲", false, "шт"),
    ELECTRONICS("Электроника", "🔋", false, "шт"),
    DOCS("Документы", "💼", false, "шт");

    /**
     * The section a build that does not know kitchen, sleeping, hygiene and papers files such a thing under. Sent to
     * companions next to the real section, so that an older phone still shows the thing and knows whether it is used up.
     */
    fun legacy(consumable: Boolean): ItemCat = if (this == KITCHEN || this == SLEEP || this == HYGIENE || this == DOCS) (if (consumable) SUPPLY else GEAR) else this

    companion object {
        fun of(n: String?) = entries.firstOrNull { it.name == n } ?: GEAR

        /** A thing that came from another phone: [sec] is its section as a newer build names it, [cat] is what any build understands. */
        fun received(sec: String?, cat: String?, name: String): ItemCat = entries.firstOrNull { it.name == sec } ?: Sections.of(name, of(cat))
    }
}

data class Item(
    val id: Long = 0,
    val name: String = "",
    val cat: ItemCat = ItemCat.FOOD,
    val emoji: String = cat.emoji,
    val unit: String = cat.defaultUnit,
    /** Calories in one unit (food). */
    val kcalPer: Double? = null,
    /** Weight of one unit, grams. */
    val weightG: Double? = null,
    /** 0–100 %, for gear and clothes. */
    val condition: Int = 100,
    val note: String = "",
    /** Where it is worn or mounted; null — goes nowhere (food, tent…). */
    val slot: EquipSlot? = null,
    val wearMode: WearMode = WearMode.NONE,
    /** Hours of wearing or km of riding until worn out. */
    val life: Double? = null,
    /** Best before, ms (food, meds). */
    val expires: Long? = null,
    /** Put on / mounted since; null — lies in the bag. */
    val equippedSince: Long? = null,
    /** Wear collected in earlier periods of wearing. */
    val usedH: Double = 0.0,
    val usedKm: Double = 0.0,
    /**
     * Freshness, the part of the state that care brings back. Clothes: hours of wearing until dirty.
     * Food: hours until spoiled at 20 °C. null — the thing has no freshness.
     */
    val freshLife: Double? = null,
    /** Clothes: hours worn at the moment of the last wash. Food: hours of spoiling collected so far (heat counts faster). */
    val freshMark: Double = 0.0,
    /** Food: when [freshMark] was last brought up to date. */
    val freshAt: Long? = null,
    /**
     * Used up (an amount that goes down: food, gas, a roll of paper) or kept (a thing with a state: a mug, a tent).
     * The section tells it, except in the mixed ones (kitchen, hygiene), where each thing keeps its own answer.
     */
    val consumable: Boolean = cat.consumable,
) {
    val equipped: Boolean get() = equippedSince != null
}

/** Paper-doll slots of the hero. BIKE holds many parts, the others one item each. */
enum class EquipSlot(val label: String, val emoji: String, val many: Boolean = false) {
    HEAD("Голова", "⛑"),
    EYES("Очки", "🕶"),
    OUTER("Куртка", "🧥"),
    TORSO("Тело", "👕"),
    HANDS("Перчатки", "🧤"),
    LEGS("Ноги", "🩳"),
    SOCKS("Носки", "🧦"),
    FEET("Обувь", "👟"),
    BIKE("Велосипед", "🚲", many = true);

    companion object { fun of(n: String?) = entries.firstOrNull { it.name == n } }
}

/** A part of the body (or the bike) that holds layers of things, bottom layer first. */
enum class Zone(val label: String, val emoji: String, val slots: List<EquipSlot>) {
    HEAD("Голова", "🧢", listOf(EquipSlot.HEAD, EquipSlot.EYES)),
    TORSO("Торс", "👕", listOf(EquipSlot.TORSO, EquipSlot.OUTER)),
    HANDS("Руки", "🧤", listOf(EquipSlot.HANDS)),
    LEGS("Ноги", "🩳", listOf(EquipSlot.LEGS)),
    FEET("Стопы", "👟", listOf(EquipSlot.SOCKS, EquipSlot.FEET)),
    BIKE("Вело", "🚲", listOf(EquipSlot.BIKE));

    /** What is worn here, from the skin outwards. */
    fun layers(on: List<Item>): List<Item> =
        on.filter { it.slot in slots }.sortedWith(compareBy({ slots.indexOf(it.slot) }, { it.equippedSince ?: 0L }))

    companion object { fun of(slot: EquipSlot?) = entries.firstOrNull { slot in it.slots } }
}

/** Where a thing belongs on the hero, guessed from its name and icon; null when it is not wearable. */
fun guessSlot(item: Item): EquipSlot? {
    val n = item.name.lowercase()
    fun has(vararg w: String) = w.any { it in n }
    val icon = item.emoji
    fun emo(set: String) = icon.isNotEmpty() && icon in set
    return when {
        item.cat == ItemCat.FOOD || item.cat == ItemCat.WATER || item.cat == ItemCat.MEDS -> null
        has("носк", "носок", "гетр", "sock", "șosete", "sosete") || emo("🧦") -> EquipSlot.SOCKS
        has("перчат", "варежк", "glove", "mănuș", "manus") || emo("🧤") -> EquipSlot.HANDS
        has("очки", "glasses", "ochelari") || emo("🕶👓🥽") -> EquipSlot.EYES
        has("шлем", "каск", "кепк", "шапк", "бандан", "бафф", "панам", "helmet", "cap", "hat", "casc", "șapc") || emo("⛑🧢🎩👒🪖") -> EquipSlot.HEAD
        has("обув", "кроссов", "ботин", "сандал", "туфл", "тапк", "кед", "shoe", "boot", "pantofi", "ghete") || emo("👟🥾👞🩴") -> EquipSlot.FEET
        has("шорт", "штан", "брюк", "трус", "леггин", "тайтс", "памперс", "pants", "shorts", "pantalon") || emo("🩳👖") -> EquipSlot.LEGS
        has("куртк", "ветровк", "дождевик", "плащ", "жилет", "пуховик", "флис", "кофт", "худи", "свитер", "jacket", "geac", "hanorac") || emo("🧥") -> EquipSlot.OUTER
        has("футболк", "майк", "джерси", "термобел", "рубашк", "велоформ", "shirt", "jersey", "tricou") || emo("👕🎽👚") -> EquipSlot.TORSO
        item.cat == ItemCat.BIKE -> EquipSlot.BIKE
        has("смаз", "цеп", "колод", "покрыш", "шин", "кассет", "трос", "камер", "lube", "chain") -> EquipSlot.BIKE
        else -> null
    }
}

/** Body places for clothes (everything except the bike). */
val bodySlots get() = EquipSlot.entries.filter { it != EquipSlot.BIKE }

/**
 * Whether a thing can be put on at all is decided by its category, not its name: clothes go on
 * the body, bike parts (and bike consumables like chain lube) on the bike, nothing else is worn.
 */
fun wearKind(item: Item): List<EquipSlot> = when (item.cat) {
    ItemCat.CLOTHES -> bodySlots
    ItemCat.BIKE -> listOf(EquipSlot.BIKE)
    ItemCat.SUPPLY -> if (guessSlot(item) == EquipSlot.BIKE) listOf(EquipSlot.BIKE) else emptyList()
    else -> emptyList()
}

/** The place a wearable thing goes to: the one chosen in its card, else guessed from the name; null = ask. */
fun wearSlot(item: Item): EquipSlot? {
    val allowed = wearKind(item)
    if (allowed.size == 1) return allowed[0]
    return item.slot?.takeIf { it in allowed } ?: guessSlot(item)?.takeIf { it in allowed }
}

/** How an item wears out by itself. */
enum class WearMode(val label: String, val unit: String) {
    NONE("Не изнашивается само", ""),
    HOURS("По времени ношения", "ч"),
    KM("По километрам", "км");

    companion object { fun of(n: String?) = entries.firstOrNull { it.name == n } ?: NONE }
}

/**
 * One change in the bags. kind: "add" (packed), "buy" (bought), "use" (taken/eaten),
 * "lose" (thrown away, torn, lost), "wear" (condition changed, delta 0).
 */
data class Move(
    val id: Long = 0,
    val itemId: Long,
    val time: Long = System.currentTimeMillis(),
    val delta: Double,
    val kind: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val note: String = "",
    val entryId: Long? = null,
)

/** Pictures for the quick-report tiles. */
/** Snacks found on the way and eaten at once: emoji and rough kcal of a usual portion. */
object Forage {
    val table: List<Triple<String, String, Int>> = listOf(
        Triple("Огурец", "🥒", 15), Triple("Помидор", "🍅", 20), Triple("Яблоко", "🍎", 80), Triple("Груша", "🍐", 90),
        Triple("Сливы (горсть)", "🫐", 60), Triple("Абрикосы", "🍑", 50), Triple("Вишня / черешня (горсть)", "🍒", 60),
        Triple("Виноград (гроздь)", "🍇", 100), Triple("Ягоды (горсть)", "🍓", 40), Triple("Орехи (горсть)", "🌰", 180),
        Triple("Арбуз / дыня (ломоть)", "🍉", 90), Triple("Кукуруза", "🌽", 120), Triple("Угостили", "🥧", 300),
    )
    val names = table.map { it.first }
    fun kcal(name: String) = table.firstOrNull { it.first == name }?.third
    const val MARK = "Находка"
    const val PLACE = "нашёл по пути"
    /** Eaten past the bag for nothing: a treat, picked, found. One word instead of the old «Угостили» and «Находка». */
    const val FREE = "Бесплатно"
    /** Bought ready and eaten at once. */
    const val BOUGHT = "Купил"
    /** Every mark food got for nothing was ever written with, and the same for bought food. */
    val free = setOf(FREE, MARK, "Угостили")
    val bought = setOf(BOUGHT, "Кафе")
    /** Food and drink taken when it had already gone bad. */
    const val ROTTEN = "Испорченное"
    /** Words of a source that once got into the name of the food itself (lower case). */
    val notFood = """угостили нашёл нашел находка бесплатно купил""".split(' ').toSet()
}

val subEmoji = Forage.table.associate { it.first to it.second } + mapOf(
    "Дождь" to "🌧", "Ливень" to "⛈", "Гроза" to "🌩", "Сильный ветер" to "💨", "Встречный ветер" to "🌬",
    "Жара" to "🥵", "Холод" to "🥶", "Туман" to "🌫", "Снег" to "🌨", "Солнце" to "☀️",
    "Собаки" to "🐕", "Трафик" to "🚛", "Яма / плохая дорога" to "🕳", "Крутой спуск" to "⛰",
    "Брод / вода" to "🌊", "Стройка / перекрыто" to "🚧", "Нет обочины" to "🛑", "Животные" to "🐄", "Другое" to "❗",
    "Асфальт" to "🛣", "Плохой асфальт" to "🚧", "Гравий" to "🪨", "Грунт" to "🟫", "Лесная тропа" to "🌲",
    "Брусчатка" to "🧱", "Песок / грязь" to "🏜",
    "Родник" to "🚰", "Колонка" to "🚱", "Колодец" to "🪣", "Кран на кладбище/церкви" to "⛪",
    "Дикая палатка" to "⛺", "Кемпинг" to "🏕", "Гостевой дом" to "🏡", "Хостел" to "🛌", "Отель" to "🏨", "Под крышей / у людей" to "🏠",
    "Таблетки" to "💊", "Обезболивающее" to "💊", "Электролит / соль" to "🧂", "Гель / батончик" to "🍫",
    "Крем от солнца" to "🧴", "Пластырь / бинт" to "🩹", "Батарейки / пауэрбанк" to "🔋", "Камера / заплатка" to "🛞",
    "Смазка цепи" to "🛢", "Прочее" to "📦",
    "Магазин" to "🛒", "Кафе / ресторан" to "🍽", "Рынок" to "🧺", "Заправка" to "⛽",
)

object Road {
    /**
     * Colours from OsmAnd's "Road surface" route info (OsmAnd-resources,
     * rendering_styles/default.render.xml). Gravel uses OsmAnd's night colour,
     * because its day colour is almost white on the map; "bad asphalt" uses
     * OsmAnd's "horrible smoothness" red, forest path its grass green.
     */
    val colors = mapOf(
        "Асфальт" to 0xFF6F687E.toInt(),        // surface=asphalt
        "Плохой асфальт" to 0xFFFF7F7F.toInt(), // smoothness=horrible
        "Гравий" to 0xFF6093AC.toInt(),         // surface=gravel (night)
        "Грунт" to 0xFFCC9900.toInt(),          // surface=ground
        "Лесная тропа" to 0xFF1FBE1F.toInt(),   // surface=grass
        "Брусчатка" to 0xFFA7CDF8.toInt(),      // surface=sett/cobblestone
        "Песок / грязь" to 0xFF765902.toInt(),  // surface=mud
    )
    const val UNKNOWN = 0xFFE8E8E8.toInt()      // surface=undefined
    fun color(name: String?) = colors[name] ?: UNKNOWN

    /** Surface marks of the diary, (time, surface) sorted by time. */
    fun marks(entries: List<Entry>): List<Pair<Long, String>> =
        entries.filter { it.type == EntryType.SURFACE && !it.imported && it.sub.isNotBlank() }
            .sortedBy { it.time }.map { it.time to it.sub }

    /** Surface in effect at a moment: the last mark before it. */
    fun at(marks: List<Pair<Long, String>>, ms: Long): String? {
        var lo = 0; var hi = marks.size
        while (lo < hi) { val mid = (lo + hi) / 2; if (marks[mid].first <= ms) lo = mid + 1 else hi = mid }
        return if (lo == 0) null else marks[lo - 1].second
    }
}

object Fmt {
    val zone: ZoneId get() = ZoneId.systemDefault()
    private val timeF = DateTimeFormatter.ofPattern("HH:mm")
    private val dateF get() = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Lang.locale)
    private val dateTimeF get() = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Lang.locale)

    fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    fun time(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(timeF)
    fun date(d: LocalDate): String = d.format(dateF)
    fun dateTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(dateTimeF)

    fun km(m: Double): String = when {
        m < 1000 -> "${m.toInt()} м"
        m < 10000 -> String.format("%.1f км", m / 1000)
        else -> "${(m / 1000).toInt()} км"
    }

    fun liters(ml: Int): String = String.format("%.1f л", ml / 1000.0)

    fun duration(sec: Long): String = "%d:%02d".format(sec / 3600, (sec % 3600) / 60)
}

/** Typical life of a thing put on a slot, so wear works without filling forms. Edit in «Изменить». */
fun defaultWear(item: Item, slot: EquipSlot): Pair<WearMode, Double>? {
    val n = item.name.lowercase()
    return when (slot) {
        // Clothes wear out with the kilometres travelled in them; washing does not bring this back
        EquipSlot.SOCKS -> WearMode.KM to 1000.0
        EquipSlot.TORSO -> WearMode.KM to 5000.0
        EquipSlot.LEGS -> WearMode.KM to 5000.0
        EquipSlot.HANDS -> WearMode.KM to 4000.0
        EquipSlot.OUTER -> WearMode.KM to 10000.0
        EquipSlot.FEET -> WearMode.KM to 3000.0
        EquipSlot.HEAD, EquipSlot.EYES -> null
        EquipSlot.BIKE -> WearMode.KM to when {
            "смаз" in n -> 250.0
            "цеп" in n -> 3000.0
            "колод" in n -> 1500.0
            "покрыш" in n || "шин" in n -> 4000.0
            "кассет" in n -> 8000.0
            "трос" in n -> 5000.0
            "камер" in n -> 5000.0
            else -> 3000.0
        }
    }
}

/** Hours of wearing until a thing on this place needs a wash; null — it is not washed (helmet, shoes). */
fun defaultFresh(slot: EquipSlot?): Double? = when (slot) {
    EquipSlot.SOCKS -> 16.0
    EquipSlot.TORSO -> 24.0
    EquipSlot.LEGS -> 40.0
    EquipSlot.HANDS -> 80.0
    EquipSlot.OUTER -> 200.0
    else -> null
}
