package md.serghei.tripdiary

/** A ready-made thing for quick adding: name, icon, category, unit and typical numbers. */
class Preset(val name: String, val emoji: String, val cat: ItemCat, val unit: String = cat.defaultUnit,
             val kcal: Double? = null, val weightG: Double? = null, val slot: EquipSlot? = null)

/** Built-in list of typical trip things. Works offline; names are matched by their beginning. */
object Catalog {
    private fun f(n: String, e: String, u: String, k: Double, w: Double? = null) = Preset(n, e, ItemCat.FOOD, u, k, w)
    private fun c(n: String, e: String, s: EquipSlot, w: Double) = Preset(n, e, ItemCat.CLOTHES, "шт", null, w, s)
    private fun g(n: String, e: String, cat: ItemCat, w: Double? = null, u: String = "шт") = Preset(n, e, cat, u, null, w)

    val all: List<Preset> = listOf(
        // food: kcal per unit
        f("Хлеб", "🍞", "г", 2.5), f("Гречка", "🥣", "г", 3.4), f("Овсянка", "🥣", "г", 3.7), f("Рис", "🍚", "г", 3.5),
        f("Макароны", "🍝", "г", 3.5), f("Батончик", "🍫", "шт", 200.0, 50.0), f("Шоколад", "🍫", "г", 5.4),
        f("Орехи", "🥜", "г", 6.0), f("Сухофрукты", "🍇", "г", 2.8), f("Банан", "🍌", "шт", 105.0, 120.0),
        f("Яблоко", "🍎", "шт", 80.0, 170.0), f("Сыр", "🧀", "г", 3.5), f("Колбаса", "🥓", "г", 4.0),
        f("Тушёнка", "🥫", "шт", 700.0, 340.0), f("Консервы рыбные", "🐟", "шт", 400.0, 240.0), f("Яйца", "🥚", "шт", 75.0, 60.0),
        f("Мёд", "🍯", "г", 3.2), f("Сахар", "🍬", "г", 4.0), f("Печенье", "🍪", "г", 4.5), f("Сало", "🥓", "г", 8.0),
        f("Лапша быстрая", "🍜", "шт", 350.0, 80.0), f("Сублимат", "🍛", "шт", 500.0, 120.0), f("Гель энергетический", "⚡", "шт", 100.0, 40.0),
        f("Картошка", "🥔", "г", 0.8), f("Помидор", "🍅", "шт", 25.0, 120.0), f("Огурец", "🥒", "шт", 15.0, 100.0),
        f("Лук", "🧅", "шт", 40.0, 100.0), f("Масло", "🧈", "г", 7.5), f("Изюм", "🍇", "г", 3.0), f("Финики", "🌴", "г", 2.9),
        Preset("Соль", "🧂", ItemCat.FOOD, "г", 0.0), Preset("Чай", "🫖", ItemCat.FOOD, "шт", 0.0), Preset("Кофе", "☕", ItemCat.FOOD, "шт", 5.0),
        // drinks
        Preset("Вода", "💧", ItemCat.WATER, "мл", 0.0), Preset("Изотоник", "🧃", ItemCat.WATER, "мл", 0.25),
        Preset("Сок", "🧃", ItemCat.WATER, "мл", 0.45), Preset("Кола", "🥤", ItemCat.WATER, "мл", 0.42),
        Preset("Кефир", "🥛", ItemCat.WATER, "мл", 0.5), Preset("Молоко", "🥛", ItemCat.WATER, "мл", 0.6), Preset("Пиво", "🍺", ItemCat.WATER, "мл", 0.43),
        // first aid
        g("Пластырь", "🩹", ItemCat.MEDS), g("Бинт", "🩹", ItemCat.MEDS), g("Обезболивающее", "💊", ItemCat.MEDS),
        g("Антисептик", "🧴", ItemCat.MEDS), g("Электролит", "🧂", ItemCat.MEDS), g("Уголь активированный", "💊", ItemCat.MEDS),
        g("От аллергии", "💊", ItemCat.MEDS), g("Жгут", "🩸", ItemCat.MEDS), g("Мазь от ушибов", "🧴", ItemCat.MEDS),
        // consumables
        g("Смазка цепи", "🛢", ItemCat.SUPPLY, 60.0), g("Крем от солнца", "🧴", ItemCat.SUPPLY, 80.0), g("Репеллент", "🦟", ItemCat.SUPPLY, 80.0),
        g("Газовый баллон", "🔥", ItemCat.SUPPLY, 380.0), g("Туалетная бумага", "🧻", ItemCat.SUPPLY, 100.0), g("Влажные салфетки", "🧻", ItemCat.SUPPLY, 120.0),
        g("Мыло", "🧼", ItemCat.SUPPLY, 50.0), g("Зубная паста", "🪥", ItemCat.SUPPLY, 40.0), g("Заплатки", "🩹", ItemCat.SUPPLY, 20.0),
        g("Стяжки", "🔗", ItemCat.SUPPLY, 2.0), g("Изолента", "🎗", ItemCat.SUPPLY, 40.0), g("Батарейки", "🔋", ItemCat.SUPPLY, 25.0),
        // clothes
        c("Шлем", "⛑", EquipSlot.HEAD, 300.0), c("Кепка", "🧢", EquipSlot.HEAD, 60.0), c("Бафф", "🧣", EquipSlot.HEAD, 40.0),
        c("Шапка", "🧶", EquipSlot.HEAD, 60.0), c("Очки", "🕶", EquipSlot.EYES, 30.0),
        c("Футболка", "👕", EquipSlot.TORSO, 150.0), c("Термобельё верх", "👕", EquipSlot.TORSO, 180.0), c("Джерси", "🎽", EquipSlot.TORSO, 140.0),
        c("Флиска", "🧶", EquipSlot.OUTER, 300.0), c("Куртка", "🧥", EquipSlot.OUTER, 350.0), c("Ветровка", "🧥", EquipSlot.OUTER, 120.0),
        c("Дождевик", "☔", EquipSlot.OUTER, 250.0), c("Пуховик", "🧥", EquipSlot.OUTER, 350.0),
        c("Перчатки", "🧤", EquipSlot.HANDS, 60.0), c("Велошорты", "🩳", EquipSlot.LEGS, 180.0), c("Шорты", "🩳", EquipSlot.LEGS, 150.0),
        c("Штаны", "👖", EquipSlot.LEGS, 350.0), c("Термобельё низ", "🩲", EquipSlot.LEGS, 160.0), c("Трусы", "🩲", EquipSlot.LEGS, 60.0),
        Preset("Носки", "🧦", ItemCat.CLOTHES, "пара", null, 50.0, EquipSlot.SOCKS), Preset("Носки тёплые", "🧦", ItemCat.CLOTHES, "пара", null, 80.0, EquipSlot.SOCKS),
        Preset("Кроссовки", "👟", ItemCat.CLOTHES, "пара", null, 700.0, EquipSlot.FEET), Preset("Ботинки", "🥾", ItemCat.CLOTHES, "пара", null, 1100.0, EquipSlot.FEET),
        Preset("Сандалии", "🩴", ItemCat.CLOTHES, "пара", null, 400.0, EquipSlot.FEET), Preset("Велотуфли", "👟", ItemCat.CLOTHES, "пара", null, 750.0, EquipSlot.FEET),
        // gear
        g("Палатка", "⛺", ItemCat.GEAR, 2000.0), g("Спальник", "🛌", ItemCat.GEAR, 1200.0), g("Коврик", "🧘", ItemCat.GEAR, 500.0),
        g("Тент", "🎪", ItemCat.GEAR, 500.0), g("Горелка", "🔥", ItemCat.GEAR, 100.0), g("Котелок", "🍲", ItemCat.GEAR, 250.0),
        g("Кружка", "☕", ItemCat.GEAR, 80.0), g("Ложка", "🥄", ItemCat.GEAR, 20.0), g("Нож", "🔪", ItemCat.GEAR, 100.0),
        g("Фонарь налобный", "🔦", ItemCat.GEAR, 90.0), g("Верёвка", "🪢", ItemCat.GEAR, 150.0), g("Зажигалка", "🔥", ItemCat.GEAR, 20.0),
        g("Фильтр для воды", "🚰", ItemCat.GEAR, 80.0), g("Бутылка", "🍶", ItemCat.GEAR, 80.0), g("Полотенце", "🧺", ItemCat.GEAR, 120.0),
        g("Рюкзак", "🎒", ItemCat.GEAR, 900.0), g("Гермомешок", "🛍", ItemCat.GEAR, 80.0), g("Аптечка", "⛑", ItemCat.GEAR, 250.0),
        g("Документы", "🪪", ItemCat.GEAR), g("Деньги", "💶", ItemCat.GEAR), g("Велозамок", "🔒", ItemCat.GEAR, 600.0),
        // bike
        g("Цепь", "⛓", ItemCat.BIKE, 280.0), g("Запасная камера", "🛞", ItemCat.BIKE, 180.0), g("Покрышка", "🛞", ItemCat.BIKE, 700.0),
        g("Тормозные колодки", "🛑", ItemCat.BIKE, 30.0, "пара"), g("Насос", "💨", ItemCat.BIKE, 120.0), g("Мультитул", "🔧", ItemCat.BIKE, 150.0),
        g("Монтажки", "🔧", ItemCat.BIKE, 30.0), g("Замок цепи", "🔗", ItemCat.BIKE, 5.0), g("Тросик", "➰", ItemCat.BIKE, 30.0),
        g("Спицы запасные", "🕸", ItemCat.BIKE, 20.0), g("Велосумка", "👜", ItemCat.BIKE, 900.0), g("Фара", "🔦", ItemCat.BIKE, 120.0),
        g("Задний фонарь", "🚨", ItemCat.BIKE, 50.0), g("Багажник", "🧳", ItemCat.BIKE, 700.0), g("Крылья", "🪽", ItemCat.BIKE, 400.0),
        // hammock camp, hiking, motorcycle
        g("Гамак", "🌴", ItemCat.GEAR, 600.0), g("Подгамачник", "🧶", ItemCat.GEAR, 700.0),
        g("Треккинговые палки", "🦯", ItemCat.GEAR, 500.0, "пара"), g("Компас", "🧭", ItemCat.GEAR, 40.0),
        g("Карта бумажная", "🗺", ItemCat.GEAR, 60.0), g("Свисток", "📯", ItemCat.GEAR, 10.0), g("Беруши", "👂", ItemCat.GEAR, 2.0),
        c("Мотошлем", "🪖", EquipSlot.HEAD, 1500.0), c("Мотокуртка", "🧥", EquipSlot.OUTER, 2200.0), c("Мотоштаны", "👖", EquipSlot.LEGS, 1600.0),
        c("Мотоперчатки", "🧤", EquipSlot.HANDS, 250.0),
        Preset("Мотоботы", "🥾", ItemCat.CLOTHES, "пара", null, 1800.0, EquipSlot.FEET),
        g("Ремкомплект для шин", "🧰", ItemCat.SUPPLY, 150.0), g("Масло моторное", "🛢", ItemCat.SUPPLY, 900.0),
        g("Компрессор", "💨", ItemCat.GEAR, 500.0), g("Канистра", "⛽", ItemCat.GEAR, 400.0), g("Замок на диск", "🔒", ItemCat.GEAR, 500.0),
        // electronics
        g("Пауэрбанк", "🔋", ItemCat.ELECTRONICS, 350.0), g("Телефон", "📱", ItemCat.ELECTRONICS, 200.0), g("Зарядка", "🔌", ItemCat.ELECTRONICS, 80.0),
        g("Кабель", "🔌", ItemCat.ELECTRONICS, 30.0), g("Наушники", "🎧", ItemCat.ELECTRONICS, 50.0), g("Датчик пульса", "❤️", ItemCat.ELECTRONICS, 60.0),
        g("Камера", "📷", ItemCat.ELECTRONICS, 400.0), g("Велокомпьютер", "🧭", ItemCat.ELECTRONICS, 80.0),
    )

    /** Days until fresh food spoils at about 20 °C, without a fridge. Dry and canned food is not here. */
    val shelfDays = mapOf(
        "Хлеб" to 4.0, "Банан" to 5.0, "Яблоко" to 20.0, "Сыр" to 4.0, "Колбаса" to 3.0, "Яйца" to 10.0, "Сало" to 14.0,
        "Картошка" to 30.0, "Помидор" to 5.0, "Огурец" to 5.0, "Лук" to 45.0, "Масло" to 2.0, "Кефир" to 1.0, "Молоко" to 1.0,
    )

    /** Bike parts and consumables that are mounted and wear out by km. */
    private val mounted = setOf("Смазка цепи", "Цепь", "Тормозные колодки", "Покрышка")

    /** What one thing does not work without: a tent needs a mat, a hammock needs an underquilt and a tarp. */
    val needs = mapOf("Палатка" to listOf("Коврик"), "Гамак" to listOf("Подгамачник", "Тент"))

    fun byName(name: String): Preset? = all.firstOrNull { it.name == name }

    /**
     * What the user set for a thing with this name (lower case): weight, calories, icon, wear.
     * The next thing with the same name starts from these numbers instead of the built-in ones.
     */
    var learned: Map<String, Item> = emptyMap()
        private set

    private fun prefs(ctx: android.content.Context) = ctx.getSharedPreferences("learned", android.content.Context.MODE_PRIVATE)

    fun load(ctx: android.content.Context) {
        learned = prefs(ctx).all.mapNotNull { (k, v) ->
            runCatching {
                val o = org.json.JSONObject(v as String)
                val cat = ItemCat.of(o.optString("cat"))
                k to Item(
                    name = o.getString("name"), cat = cat, emoji = o.optString("emoji", cat.emoji), unit = o.optString("unit", cat.defaultUnit),
                    kcalPer = if (o.has("kcal")) o.getDouble("kcal") else null, weightG = if (o.has("weight")) o.getDouble("weight") else null,
                    slot = EquipSlot.of(o.optString("slot")), wearMode = WearMode.of(o.optString("wear")),
                    life = if (o.has("life")) o.getDouble("life") else null, freshLife = if (o.has("fresh")) o.getDouble("fresh") else null,
                )
            }.getOrNull()
        }.toMap()
    }

    fun learn(ctx: android.content.Context, i: Item) {
        val o = org.json.JSONObject().put("name", i.name).put("cat", i.cat.name).put("emoji", i.emoji).put("unit", i.unit).put("wear", i.wearMode.name)
        i.kcalPer?.let { o.put("kcal", it) }; i.weightG?.let { o.put("weight", it) }; i.slot?.let { o.put("slot", it.name) }
        i.life?.let { o.put("life", it) }; i.freshLife?.let { o.put("fresh", it) }
        prefs(ctx).edit().putString(i.name.trim().lowercase(), o.toString()).apply()
        learned = learned + (i.name.trim().lowercase() to i.copy(id = 0, condition = 100, note = "", expires = null, equippedSince = null,
            usedH = 0.0, usedKm = 0.0, freshMark = 0.0, freshAt = null))
    }

    /** A ready thing for the bag: place on the hero, wear by km, freshness. */
    fun item(p: Preset): Item {
        learned[p.name.lowercase()]?.let { return it }
        val slot = p.slot ?: if (p.name in mounted) EquipSlot.BIKE else null
        val wear = slot?.let { defaultWear(Item(name = p.name), it) }
        return Item(
            name = p.name, cat = p.cat, emoji = p.emoji, unit = p.unit, kcalPer = p.kcal?.takeIf { it > 0 }, weightG = p.weightG,
            slot = slot, wearMode = wear?.first ?: WearMode.NONE, life = wear?.second,
            freshLife = if (p.cat == ItemCat.CLOTHES) defaultFresh(slot) else shelfDays[p.name]?.let { it * 24 },
        )
    }

    enum class Kind(val label: String, val emoji: String) { HIKER("Пешком", "🥾"), CYCLIST("Велосипед", "🚴"), MOTO("Мотоцикл", "🏍") }

    private val common = listOf(
        "Вода" to 1500.0, "Батончик" to 4.0, "Орехи" to 200.0, "Гречка" to 300.0, "Соль" to 50.0, "Чай" to 10.0,
        "Пластырь" to 10.0, "Бинт" to 1.0, "Обезболивающее" to 10.0, "Антисептик" to 1.0, "Электролит" to 6.0,
        "Крем от солнца" to 1.0, "Репеллент" to 1.0, "Туалетная бумага" to 1.0, "Мыло" to 1.0,
        "Палатка" to 1.0, "Коврик" to 1.0, "Гамак" to 1.0, "Подгамачник" to 1.0, "Тент" to 1.0, "Спальник" to 1.0,
        "Горелка" to 1.0, "Газовый баллон" to 1.0, "Котелок" to 1.0, "Кружка" to 1.0, "Ложка" to 1.0, "Нож" to 1.0,
        "Зажигалка" to 1.0, "Фонарь налобный" to 1.0,
        "Футболка" to 2.0, "Носки" to 3.0, "Трусы" to 2.0, "Флиска" to 1.0, "Дождевик" to 1.0, "Кепка" to 1.0,
        "Телефон" to 1.0, "Пауэрбанк" to 1.0, "Кабель" to 1.0, "Документы" to 1.0, "Деньги" to 1.0,
    )
    private val own = mapOf(
        Kind.HIKER to listOf(
            "Рюкзак" to 1.0, "Ботинки" to 1.0, "Штаны" to 1.0, "Сандалии" to 1.0, "Треккинговые палки" to 1.0,
            "Фильтр для воды" to 1.0, "Гермомешок" to 1.0, "Компас" to 1.0, "Карта бумажная" to 1.0, "Свисток" to 1.0, "Верёвка" to 1.0,
        ),
        Kind.CYCLIST to listOf(
            "Шлем" to 1.0, "Очки" to 1.0, "Перчатки" to 1.0, "Велошорты" to 1.0, "Джерси" to 1.0, "Ветровка" to 1.0, "Кроссовки" to 1.0,
            "Бутылка" to 2.0, "Велосумка" to 2.0, "Смазка цепи" to 1.0, "Цепь" to 1.0, "Тормозные колодки" to 1.0,
            "Запасная камера" to 2.0, "Заплатки" to 6.0, "Насос" to 1.0, "Мультитул" to 1.0, "Монтажки" to 2.0, "Замок цепи" to 1.0,
            "Стяжки" to 10.0, "Фара" to 1.0, "Задний фонарь" to 1.0, "Велозамок" to 1.0,
        ),
        Kind.MOTO to listOf(
            "Мотошлем" to 1.0, "Мотокуртка" to 1.0, "Мотоштаны" to 1.0, "Мотоперчатки" to 1.0, "Мотоботы" to 1.0, "Бафф" to 1.0, "Беруши" to 2.0,
            "Ремкомплект для шин" to 1.0, "Компрессор" to 1.0, "Смазка цепи" to 1.0, "Масло моторное" to 1.0, "Мультитул" to 1.0,
            "Стяжки" to 10.0, "Изолента" to 1.0, "Канистра" to 1.0, "Гермомешок" to 2.0, "Замок на диск" to 1.0, "Зарядка" to 1.0,
        ),
    )

    /** The suggested list for a kind of traveller: own things first, then what everybody needs. */
    fun kit(kind: Kind): List<Pair<Preset, Double>> =
        (own.getValue(kind) + common).mapNotNull { (n, q) -> byName(n)?.let { it to q } }

    /** Presets for what is typed so far; with an empty name, the typical things of the category. */
    fun suggest(typed: String, cat: ItemCat, have: Set<String>, limit: Int = 10): List<Preset> {
        val t = typed.trim().lowercase()
        // The user's own things first, with their icons; then the built-in list
        val mine = learned.values.filter { m -> all.none { it.name.equals(m.name, true) } }
            .map { Preset(it.name, it.emoji, it.cat, it.unit, it.kcalPer, it.weightG, it.slot) }
        val fresh = (mine + all).filter { it.name.lowercase() !in have }
        return if (t.isEmpty()) fresh.filter { it.cat == cat }.take(limit)
        else (fresh.filter { it.name.lowercase().startsWith(t) } + fresh.filter { t in it.name.lowercase() && !it.name.lowercase().startsWith(t) })
            .filter { !it.name.equals(typed.trim(), true) }.take(limit)
    }

    /** The icon for a typed name, when the name is known. */
    fun find(typed: String): Preset? {
        val t = typed.trim().lowercase()
        if (t.length < 3) return null
        return all.firstOrNull { it.name.lowercase() == t } ?: all.firstOrNull { it.name.lowercase().startsWith(t) }
    }
}
