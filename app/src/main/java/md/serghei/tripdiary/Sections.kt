package md.serghei.tripdiary

import android.content.Context
import org.json.JSONObject

/**
 * The sections of the bag that used to hide inside «Снаряжение» and «Расходники»: kitchen, sleeping, hygiene and papers.
 * A thing finds its section by its name; the owner can move it to another one in its card.
 */
object Sections {
    /**
     * Words of a name that tell the section. A word is matched by its beginning; with «=» only the whole word counts
     * («=нож» is not «ножницы»), and «_» stands for a space inside a phrase.
     * A raw string and not lists of words: the translation tool takes every quoted Russian word for a text of the app.
     */
    private val table: List<Pair<ItemCat, List<String>>> = """
        HYGIENE туалетн зубн щётк щетк мыло мыльн шампун полотенц салфетк брит расчёск расческ дезодорант =душ ватн прокладк тампон гигиен презерватив крем toothbrush toothpaste soap shampoo towel săpun prosop
        KITCHEN вилк ложк кружк миск тарелк стакан котел котёл кастрюл сковород горелк плитк =газ =баллон чайник термос кофеварк турк =нож =ножи доск шампур мангал решётк решетк фольг =угли розжиг мусорн посуд губк открывал штопор =кан =каны бутылк фляг фильтр_для_вод зажигал спичк огнив spoon =fork =mug stove lighter =knife
        SLEEP палатк спальн коврик пенк каремат матрас гамак подгамач =тент тарп tarp подушк вкладыш беруш колышк бивак подстилк hammock sleeping =tent =cort
        DOCS документ паспорт техпаспорт =права удостоверен наличк наличн деньг кошел бумажник банковск кредитк =страховка =страховой медстрахов =полис билет =виза техосмотр булетин грин_кард =ручка passport =cash money pașaport
    """.trim().lines().map { l -> l.trim().split(' ').let { ItemCat.valueOf(it[0]) to it.drop(1) } }

    /** Only things of these two sections are looked at: food, clothes, bike parts and the rest stay where they are. */
    private fun open(cat: ItemCat) = cat == ItemCat.GEAR || cat == ItemCat.SUPPLY

    /** The section a thing with this name belongs to, when it now lies in [cat]. */
    fun of(name: String, cat: ItemCat): ItemCat {
        if (!open(cat)) return cat
        val n = name.lowercase()
        val words = n.split(' ', ',', '/', '(', ')', '-', '+', '!', '.', ':').filter { it.isNotEmpty() }
        for ((to, stems) in table) for (s in stems) {
            val hit = when {
                s.startsWith("=") -> s.substring(1) in words
                '_' in s -> s.replace('_', ' ') in n
                else -> words.any { it.startsWith(s) }
            }
            // A supply stays a supply: it moves only where things that are used up live too
            if (hit) return if (to.mixed || to.consumable == cat.consumable) to else cat
        }
        return cat
    }

    /** A thing as it lies in its section: the section by the name, and what it is (used up or kept) as before. */
    fun place(i: Item): Item {
        val to = of(i.name, i.cat)
        return if (to == i.cat) i else i.copy(cat = to, emoji = if (i.emoji == i.cat.emoji) to.emoji else i.emoji, consumable = i.consumable)
    }

    // ---------- the one-time move of things that were in the bag before the sections came ----------

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sections", Context.MODE_PRIVATE)

    /** Things the update moved, for the note in the bag: item id → the name of the section it came from. */
    fun moved(ctx: Context): Map<Long, String> = runCatching {
        val o = JSONObject(prefs(ctx).getString("moved", "{}") ?: "{}")
        o.keys().asSequence().associate { it.toLong() to o.getString(it) }
    }.getOrDefault(emptyMap())

    /** Called by the database right after it moved the things. */
    fun remember(ctx: Context, moved: Map<Long, String>) {
        val o = JSONObject()
        moved.forEach { (id, cat) -> o.put(id.toString(), cat) }
        prefs(ctx).edit().putString("moved", o.toString()).apply()
    }

    /** The owner has read the note, or took the move back. */
    fun forget(ctx: Context) { prefs(ctx).edit().remove("moved").apply() }
}
