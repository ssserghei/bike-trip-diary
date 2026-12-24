package md.serghei.tripdiary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Level of a crafted drink, read from the stars in its name. */
fun tierOf(i: Item): Int = i.name.count { it == '★' }

private fun Item.has(vararg words: String): Boolean { val n = name.lowercase(); return words.any { it in n } }
private fun Item.isWater() = cat == ItemCat.WATER && tierOf(this) == 0 && has("вода", "water")

/**
 * A recipe: [main] is measured (water in ml, grain in g), [add] is the ingredient dropped on it.
 * Amounts of the ingredient and of the result are derived from the main amount.
 */
class Recipe(
    val book: String,
    val main: (Item) -> Boolean,
    val add: (Item) -> Boolean,
    /** What comes out: name, emoji, category, unit. */
    val result: (main: Item, add: Item) -> Item,
    /** Ingredient units needed for the given amount of main. */
    val addFor: (mainQty: Double, main: Item, add: Item) -> Double,
    val resultQty: (mainQty: Double, main: Item) -> Double = { q, _ -> q },
    val defaultMain: (Item) -> Double = { if (it.unit == "л") 0.5 else if (it.unit == "мл") 500.0 else 1.0 },
)

private fun ml(main: Item, q: Double) = if (main.unit == "л") q * 1000 else q
/** Amount of an ingredient in its own unit: grams (or ml) given, or pieces for "шт", "пакетик"… */
private fun dose(add: Item, grams: Double, pieces: Double) = when (add.unit) {
    "г", "мл" -> grams
    "кг", "л" -> grams / 1000
    else -> pieces
}
private fun perHalfLitre(main: Item, q: Double, add: Item, pinch: Double, grams: Double) =
    ml(main, q) / 500 * dose(add, grams, pinch)

object Crafting {
    val recipes: List<Recipe> = listOf(
        Recipe(
            "🧂 соль + 💧 вода → 🥤 Изотоник ★ (щепотка соли на 0,5 л)",
            main = { it.isWater() }, add = { it.has("соль") && !it.has("электролит", "изотоник") },
            result = { m, _ -> Item(name = "Изотоник ★ (соль)", cat = ItemCat.WATER, emoji = "🥤", unit = m.unit) },
            addFor = { q, m, a -> perHalfLitre(m, q, a, 1.0, 1.5) },
        ),
        Recipe(
            "🍯 мёд или сахар + 💧 вода → 🥤 Изотоник ★ (мёд) — 30 г на 0,5 л; добавь соль, будет ★★",
            main = { it.isWater() }, add = { it.has("мёд", "мед", "сахар") },
            result = { m, _ -> Item(name = "Изотоник ★ (мёд)", cat = ItemCat.WATER, emoji = "🥤", unit = m.unit) },
            addFor = { q, m, a -> perHalfLitre(m, q, a, 1.0, 30.0) },
        ),
        Recipe(
            "🧂 сухой изотоник или электролит + 💧 вода → 🧃 Изотоник ★★ (пакетик или таблетка на 0,5 л)",
            main = { it.isWater() },
            add = { (it.has("изотоник", "электролит", "регидрон", "hydro", "isostar") && tierOf(it) == 0) },
            result = { m, _ -> Item(name = "Изотоник ★★", cat = ItemCat.WATER, emoji = "🧃", unit = m.unit) },
            addFor = { q, m, a -> perHalfLitre(m, q, a, 1.0, 20.0) },
        ),
        Recipe(
            "🍯 мёд, сахар, 🍋 лимон или 🧂 соль + 🥤 Изотоник ★ → 🧃 Изотоник ★★",
            main = { tierOf(it) == 1 && it.has("изотоник") }, add = { it.has("мёд", "мед", "сахар", "лимон", "соль") },
            result = { m, _ -> Item(name = "Изотоник ★★", cat = ItemCat.WATER, emoji = "🧃", unit = m.unit) },
            addFor = { q, m, a -> perHalfLitre(m, q, a, 1.0, if (a.has("соль")) 1.5 else 15.0) },
        ),
        Recipe(
            "🍯 мёд, сахар, 🍋 лимон или электролит + 🧃 Изотоник ★★ → ⚗️ Изотоник ★★★",
            main = { tierOf(it) == 2 && it.has("изотоник") },
            add = { it.has("мёд", "мед", "сахар", "лимон", "электролит", "соль") },
            result = { m, _ -> Item(name = "Изотоник ★★★", cat = ItemCat.WATER, emoji = "⚗️", unit = m.unit) },
            addFor = { q, m, a -> perHalfLitre(m, q, a, 1.0, if (a.has("соль")) 1.5 else 15.0) },
        ),
        Recipe(
            "🫖 чай + 💧 вода → 🍵 Чай (пакетик на 0,3 л)",
            main = { it.isWater() }, add = { it.has("чай") },
            result = { m, _ -> Item(name = "Чай", cat = ItemCat.WATER, emoji = "🍵", unit = m.unit) },
            addFor = { q, m, a -> ml(m, q) / 300 * dose(a, 2.0, 1.0) },
            defaultMain = { if (it.unit == "л") 0.3 else 300.0 },
        ),
        Recipe(
            "☕ кофе + 💧 вода → ☕ Кофе (пакетик или 10 г на 0,2 л)",
            main = { it.isWater() }, add = { it.has("кофе") && !it.name.startsWith("Кофе готов") },
            result = { m, _ -> Item(name = "Кофе готовый", cat = ItemCat.WATER, emoji = "☕", unit = m.unit) },
            addFor = { q, m, a -> ml(m, q) / 200 * dose(a, 10.0, 1.0) },
            defaultMain = { if (it.unit == "л") 0.2 else 200.0 },
        ),
        Recipe(
            "🥣 крупа (гречка, овсянка, рис, макароны, кускус, булгур) + 💧 вода → 🍲 каша",
            main = { it.cat == ItemCat.FOOD && it.has("гречк", "овсян", "рис", "макарон", "кускус", "булгур", "пшен", "крупа") && !it.has("готов") },
            add = { it.isWater() },
            result = { m, _ -> Item(name = "${m.name} готовая", cat = ItemCat.FOOD, emoji = "🍲", unit = "г") },
            // about two parts of water to one of grain
            addFor = { q, m, a ->
                val grams = if (m.unit == "кг") q * 1000 else if (m.unit == "г") q else q * 80
                val water = grams * (if (m.has("кускус", "булгур", "овсян")) 1.5 else 2.0)
                if (a.unit == "л") water / 1000 else water
            },
            resultQty = { q, m -> (if (m.unit == "кг") q * 1000 else if (m.unit == "г") q else q * 80) * 2.6 },
            defaultMain = { if (it.unit == "г") 100.0 else if (it.unit == "кг") 0.1 else 1.0 },
        ),
        Recipe(
            "🍜 сублимат или лапша + 💧 вода → 🍛 Горячий обед (0,4 л на порцию)",
            main = { it.cat == ItemCat.FOOD && it.has("сублим", "лапш", "доширак", "пюре") && !it.has("готов") },
            add = { it.isWater() },
            result = { m, _ -> Item(name = "${m.name} готовый", cat = ItemCat.FOOD, emoji = "🍛", unit = "порция") },
            addFor = { q, _, a -> q * (if (a.unit == "л") 0.4 else 400.0) },
            resultQty = { q, _ -> q },
            defaultMain = { 1.0 },
        ),
    )

    /** Finds a recipe for "dragged onto target", in either order. Returns recipe, main, ingredient. */
    fun find(dragged: Item, target: Item): Triple<Recipe, Item, Item>? {
        for (r in recipes) {
            if (r.main(target) && r.add(dragged)) return Triple(r, target, dragged)
            if (r.main(dragged) && r.add(target)) return Triple(r, dragged, target)
        }
        return null
    }
}

/** "Craft": how much of the main thing to use; shows what goes in and what comes out. */
@Composable
fun CraftDialog(state: AppState, recipe: Recipe, main: Item, add: Item, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val stock = state.stock()
    val haveMain = stock[main.id] ?: 0.0
    val haveAdd = stock[add.id] ?: 0.0
    var amount by remember { mutableStateOf(Money.fmt(minOf(recipe.defaultMain(main), haveMain).let { Math.round(it * 100) / 100.0 })) }
    val q = amount.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val needAdd = q?.let { Math.round(recipe.addFor(it, main, add) * 100) / 100.0 }
    val out = q?.let { recipe.result(main, add) }
    val outQty = q?.let { Math.round(recipe.resultQty(it, main) * 100) / 100.0 }
    val enough = q != null && needAdd != null && q <= haveMain + 1e-6 && needAdd <= haveAdd + 1e-6

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("⚒ Крафт") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(recipe.book, fontSize = 13.sp)
                OutlinedTextField(
                    value = amount, onValueChange = { v -> amount = v.filter { it.isDigit() || it == '.' || it == ',' } },
                    label = { Text("${main.name}, ${main.unit} (есть ${Money.fmt(Math.round(haveMain * 100) / 100.0)})") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (needAdd != null) {
                    Text("Уйдёт: ${main.emoji} ${main.name} −${Money.fmt(q)} ${main.unit}, ${add.emoji} ${add.name} −${Money.fmt(needAdd)} ${add.unit}" +
                        " (есть ${Money.fmt(Math.round(haveAdd * 100) / 100.0)})", fontSize = 13.sp)
                }
                if (out != null && outQty != null) {
                    Text("Получится: ${out.emoji} ${out.name} +${Money.fmt(outQty)} ${out.unit}", fontWeight = FontWeight.Bold)
                }
                if (q != null && !enough) Text("Не хватает ингредиентов", color = androidx.compose.material3.MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = enough, onClick = {
                val mq = q ?: return@TextButton
                val aq = needAdd ?: return@TextButton
                val template = out ?: return@TextButton
                val rq = outQty ?: return@TextButton
                scope.launch {
                    state.craft(main, mq, add, aq, template, rq)
                    Sfx.play(Sfx.Kind.CRAFT)
                    state.message = "⚒ Скрафтил: ${template.emoji} ${template.name} +${Money.fmt(rq)} ${template.unit}"
                    onClose()
                }
            }) { Text("⚒ Скрафтить", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}

/** All recipes, so the player knows what can be combined; what the bag allows right now is mixed from here. */
@Composable
fun RecipeBook(state: AppState, onCraft: (Triple<Recipe, Item, Item>) -> Unit, onClose: () -> Unit) {
    val ready = remember(state.version) {
        val st = state.stock()
        val have = state.looseStacks().filter { (st[it.id] ?: 0.0) > 0.0001 }
        have.flatMapIndexed { n, a -> have.drop(n + 1).mapNotNull { b -> Crafting.find(a, b) } }.distinctBy { it.second.id to it.third.id }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("📜 Книга рецептов") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ready.isNotEmpty()) {
                    Text("Можно смешать сейчас:", fontWeight = FontWeight.Bold)
                    ready.forEach { m ->
                        androidx.compose.material3.OutlinedButton(onClick = { onCraft(m) }) {
                            Text("⚒ ${m.second.emoji} ${m.second.name} + ${m.third.emoji} ${m.third.name}", fontSize = 13.sp)
                        }
                    }
                } else Text("Сейчас в рюкзаке нет пары для смешивания.", fontSize = 13.sp)
                Text("Смешать можно и из карточки вещи: если ей есть пара, там появится «⚒ Смешать». Рецепт узнаётся по названию вещей, например «Соль», «Вода», «Гречка».", fontSize = 12.sp)
                Crafting.recipes.forEach { Text("• " + it.book, fontSize = 14.sp) }
                Text("Калории ингредиентов переходят в результат.", fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}
