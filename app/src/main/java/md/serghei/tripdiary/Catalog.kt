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
        // ready food bought on the road: kcal in one piece
        f("Пирожок", "🥟", "шт", 250.0, 90.0), f("Булочка", "🥯", "шт", 250.0, 80.0), f("Плацинда", "🫓", "шт", 400.0, 150.0),
        f("Бутерброд", "🥪", "шт", 300.0, 130.0), f("Шаурма", "🌯", "шт", 550.0, 300.0), f("Хот-дог", "🌭", "шт", 300.0, 130.0),
        f("Бургер", "🍔", "шт", 500.0, 200.0), f("Пицца, кусок", "🍕", "шт", 270.0, 100.0), f("Чебурек", "🥟", "шт", 400.0, 140.0),
        f("Круассан", "🥐", "шт", 230.0, 60.0), f("Пончик", "🍩", "шт", 250.0, 60.0), f("Мороженое", "🍦", "шт", 200.0, 80.0),
        f("Йогурт", "🥛", "шт", 120.0, 150.0),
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
        "Пирожок" to 2.0, "Булочка" to 3.0, "Плацинда" to 2.0, "Бутерброд" to 1.0, "Шаурма" to 0.5, "Хот-дог" to 0.5, "Бургер" to 0.5,
        "Пицца, кусок" to 1.0, "Чебурек" to 1.0, "Круассан" to 3.0, "Пончик" to 2.0, "Йогурт" to 1.0,
        // from Serghei's own lists
        "Мясо" to 1.0, "Скумбрия" to 1.0, "Помидоры" to 5.0, "Баклажаны" to 7.0, "Огурцы" to 5.0, "Лук/Зелень" to 4.0, "Бананы" to 5.0,
        "Майонез" to 20.0, "Кетчуп" to 60.0, "Молоко ультрапастеризованное" to 90.0,
    )

    /** Bike parts and consumables that are mounted and wear out by km. */
    private val mounted = setOf("Смазка цепи", "Цепь", "Тормозные колодки", "Покрышка")

    /**
     * What one thing does not work without: a tent needs a mat, a hammock needs an underquilt and a tarp.
     * Each inner list holds names of the same thing in different kits; the first one found in the kit is taken.
     */
    val needs = mapOf(
        "Палатка" to listOf(listOf("Матрас", "Коврик")),
        "Гамак" to listOf(listOf("Подгамачник"), listOf("Тент/tarp", "Тент")),
    )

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
                    consumable = if (cat.mixed && o.has("cons")) o.getBoolean("cons") else cat.consumable,
                )
            }.getOrNull()
        }.toMap()
        // Things described before the kitchen, sleeping, hygiene and papers sections came: they move there once, as the bag did
        val flags = ctx.getSharedPreferences("sections", android.content.Context.MODE_PRIVATE)
        if (!flags.getBoolean("learned", false)) {
            flags.edit().putBoolean("learned", true).apply()
            learned.values.toList().forEach { i -> Sections.place(i).takeIf { it.cat != i.cat }?.let { learn(ctx, it) } }
        }
    }

    fun learn(ctx: android.content.Context, i: Item) {
        val o = org.json.JSONObject().put("name", i.name).put("cat", i.cat.name).put("emoji", i.emoji).put("unit", i.unit).put("wear", i.wearMode.name)
        i.kcalPer?.let { o.put("kcal", it) }; i.weightG?.let { o.put("weight", it) }; i.slot?.let { o.put("slot", it.name) }
        i.life?.let { o.put("life", it) }; i.freshLife?.let { o.put("fresh", it) }
        if (i.cat.mixed) o.put("cons", i.consumable)
        prefs(ctx).edit().putString(i.name.trim().lowercase(), o.toString()).apply()
        learned = learned + (i.name.trim().lowercase() to i.copy(id = 0, condition = 100, note = "", expires = null, equippedSince = null,
            usedH = 0.0, usedKm = 0.0, freshMark = 0.0, freshAt = null))
    }

    /** A ready thing for the bag: place on the hero, wear by km, freshness. */
    fun item(p: Preset): Item {
        learned[p.name.lowercase()]?.let { return it }
        val slot = p.slot ?: if (p.name in mounted) EquipSlot.BIKE else null
        val wear = slot?.let { defaultWear(Item(name = p.name), it) }
        // A mug goes to the kitchen and a tent to the sleeping things, whatever the list it comes from calls them
        return Sections.place(Item(
            name = p.name, cat = p.cat, emoji = p.emoji, unit = p.unit, kcalPer = p.kcal?.takeIf { it > 0 }, weightG = p.weightG,
            slot = slot, wearMode = wear?.first ?: WearMode.NONE, life = wear?.second,
            freshLife = if (p.cat == ItemCat.CLOTHES) defaultFresh(slot) else shelfDays[p.name]?.let { it * 24 },
        ))
    }

    enum class Kind(val label: String, val emoji: String) { HIKER("Пешком", "🥾"), CYCLIST("Велосипед", "🚴"), MOTO("Мотоцикл", "🏍") }

    /** Presets for what is typed so far; with an empty name, the typical things of the category. */
    fun suggest(typed: String, cat: ItemCat, have: Set<String>, limit: Int = 10): List<Preset> {
        val t = typed.trim().lowercase()
        // The user's own things first, with their icons; then the built-in list
        val mine = learned.values.filter { m -> all.none { it.name.equals(m.name, true) } }
            .map { Preset(it.name, it.emoji, it.cat, it.unit, it.kcalPer, it.weightG, it.slot) }
        val fresh = (mine + all + Kits.presets).distinctBy { it.name.lowercase() }.filter { it.name.lowercase() !in have }
        return if (t.isEmpty()) fresh.filter { it.cat == cat }.take(limit)
        else (fresh.filter { it.name.lowercase().startsWith(t) } + fresh.filter { t in it.name.lowercase() && !it.name.lowercase().startsWith(t) })
            .filter { !it.name.equals(typed.trim(), true) }.take(limit)
    }

    /** The built-in thing a typed name stands for: the same name, a name that goes on after it («Хлеб белый»), or its beginning. */
    fun like(typed: String): Preset? {
        val t = typed.trim().lowercase()
        if (t.length < 3) return null
        val list = all + Kits.presets
        return list.firstOrNull { it.name.lowercase() == t }
            ?: list.filter { t.startsWith(it.name.lowercase() + " ") }.maxByOrNull { it.name.length }
            ?: list.firstOrNull { it.name.lowercase().startsWith(t) }
    }

    /** The icon for a typed name, when the name is known. */
    fun find(typed: String): Preset? {
        val t = typed.trim().lowercase()
        if (t.length < 3) return null
        val list = all + Kits.presets
        return list.firstOrNull { it.name.lowercase() == t } ?: list.firstOrNull { it.name.lowercase().startsWith(t) }
    }
}

/**
 * Rough calories for food whose calories nobody gave. Without them the satiety bar and the day's sum stood still
 * after a pie that was simply named «Пирожок». Game estimates, not a diet: shown with «≈» and open to a correction.
 */
object Kcal {
    /**
     * Ready food and whole meals by a part of the name: kcal in one piece or helping. The more exact names go first;
     * the last line is what a companion may type in Romanian or English.
     * A raw string and not a list of pairs: the translation tool takes every quoted Russian word for a text of the app.
     */
    private val ready: List<Pair<String, Int>> = """
        бутерброд 300, сэндвич 300, сендвич 300, хот-дог 300, хотдог 300, хот дог 300, пирож 250, булоч 250, булк 250,
        плацинд 400, шаурм 550, шаверм 550, бургер 500, пицц 270, чебурек 400, беляш 350, самс 350, круассан 230,
        пончик 250, вафл 150, пряник 150, блин 150, морожен 200, йогурт 120, сникерс 250, сосиск 150, котлет 200,
        завтрак 450, обед 700, ужин 650, суп 250, борщ 250, зама 250, каш 300, плов 500, пельмен 450, вареник 400,
        мамалыг 350, яичниц 300, омлет 300, салат 200,
        plăcint 400, placint 400, covrig 250, pizza 270, burger 500, hot dog 300, sandwich 300, kebab 550, șaorm 550,
        shaorm 550, saorm 550
    """.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { it.substringBeforeLast(' ') to it.substringAfterLast(' ').toInt() }
    private val measured = setOf("г", "мл", "кг", "л")

    /** Grams or millilitres in one unit: the unit tells it, or the weight the owner gave. */
    private fun amount(unit: String, weightG: Double?): Double? = when (unit) {
        "г", "мл" -> 1.0
        "кг", "л" -> 1000.0
        else -> weightG?.takeIf { it > 0 }
    }

    private fun known(name: String): Preset? {
        val n = name.trim().lowercase()
        return Catalog.all.filter { (it.cat == ItemCat.FOOD || it.cat == ItemCat.WATER) && it.kcal != null }
            .filter { p -> p.name.lowercase().let { n == it || n.startsWith("$it ") } }.maxByOrNull { it.name.length }
    }

    /**
     * Calories in one unit of a thing without a number of its own: a name from the built-in list (also «Хлеб белый»),
     * then ready food by a part of its name, then by weight as bread and pastry. A piece of unknown weight is a small snack.
     */
    fun guessPer(name: String, unit: String, weightG: Double?): Double {
        val g = amount(unit, weightG)
        val piece = unit !in measured
        known(name)?.let { p ->
            val k = p.kcal ?: 0.0
            return when {
                p.unit in measured -> k * (g ?: 100.0)
                piece -> if (g != null && p.weightG != null) k * g / p.weightG else k
                else -> p.weightG?.let { k / it * (g ?: 1.0) } ?: (2.5 * (g ?: 1.0))
            }
        }
        val n = name.lowercase()
        ready.firstOrNull { it.first in n }?.let { (_, k) -> return if (piece) k.toDouble() else 2.5 * (g ?: 1.0) }
        return when {
            unit == "мл" || unit == "л" -> 0.6 * (g ?: 1.0)
            g != null -> 2.5 * g
            unit == "порция" -> 350.0
            else -> 200.0
        }
    }

    /** Calories in one unit of food from the bag: the owner's number, else the guess. Drinks and other things are not guessed. */
    fun per(i: Item): Double? = i.kcalPer ?: if (i.cat == ItemCat.FOOD) guessPer(i.name, i.unit, i.weightG) else null

    /** One helping eaten past the bag, when only its name is known. */
    fun helping(title: String): Int {
        val t = title.trim()
        Forage.kcal(t)?.let { return it }
        known(t)?.let { p -> return ((p.kcal ?: 0.0) * (if (p.unit in measured) 100.0 else 1.0)).toInt() }
        val n = t.lowercase()
        return ready.firstOrNull { it.first in n }?.second ?: 300
    }

    /** A food entry saved without calories gets the guess and its mark; a number that was given is left alone. */
    fun fill(e: Entry): Entry {
        if (e.type != EntryType.FOOD || e.kcal != null || e.imported) return e
        // Tea and salt have none: nothing to mark
        val k = helping(e.title).takeIf { it > 0 } ?: return e
        return e.copy(kcal = k, kcalEst = true)
    }
}
