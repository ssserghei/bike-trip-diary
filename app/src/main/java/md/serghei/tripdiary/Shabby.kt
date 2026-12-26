package md.serghei.tripdiary

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text as PlainText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * A thing shown as its state makes it: an apple that lay too long is «Гнилое яблоко», socks worn for days are
 * «Вонючие носки», and after a thousand kilometres «Дырявые». The name in the database stays as the owner gave it;
 * a wash or a fresh batch brings the plain name back.
 *
 * [spoil] is freshness (food going bad, clothes getting dirty), [worn] is wear that no wash brings back.
 * Each goes 0 fine, 1 on the way, 2 gone.
 */
object Shabby {
    // Raw strings and not lists of words: the translation tool takes every quoted Russian word for a text of the app

    /** Adjectives in four forms: he, she, it, they. */
    private val forms: Map<String, List<String>> = """
        wilted Подвявший Подвявшая Подвявшее Подвявшие
        rotten Гнилой Гнилая Гнилое Гнилые
        stale Чёрствый Чёрствая Чёрствое Чёрствые
        moldy Заплесневелый Заплесневелая Заплесневелое Заплесневелые
        sour Прокисший Прокисшая Прокисшее Прокисшие
        off Протухший Протухшая Протухшее Протухшие
        tired Несвежий Несвежая Несвежее Несвежие
        unwashed Несвежий Несвежая Несвежее Несвежие
        spoiled Испорченный Испорченная Испорченное Испорченные
        smelly Вонючий Вонючая Вонючее Вонючие
        thin Протёртый Протёртая Протёртое Протёртые
        holey Дырявый Дырявая Дырявое Дырявые
    """.trim().lines().associate { l -> l.trim().split(' ').let { it[0] to it.drop(1) } }

    /** Food by the beginning of a word of its name, and how it goes bad: first on the way, then gone. */
    private val kinds: List<Triple<List<String>, String, String>> = """
        wilted rotten яблок груш банан помидор томат огур слив абрикос персик виноград ягод клубник малин черешн вишн морков перец перц фрукт овощ картош картоф лук зелен салат капуст кабач баклажан дын арбуз лимон апельсин мандарин
        stale moldy хлеб батон булк булоч лаваш лепёшк лепешк багет пирож пирог плацинд круассан пончик сухар блин вафл пряник
        tired moldy сыр брынз
        tired sour молок кефир йогурт сметан ряженк творог сливк суп борщ каш
        tired off мяс колбас сосис сардел ветчин салям бекон рыб скумбри сельд котлет куриц индейк яйц сало паштет фарш шашлык шаурм шаверм бургер бутерброд сэндвич сендвич дог чебурек беляш самс пицц
    """.trim().lines().map { l -> l.trim().split(' ').let { Triple(it.drop(2), it[0], it[1]) } }

    /** Words the endings would get wrong: plural that looks singular, and feminine words ending in a soft sign. */
    private val they = """яйца хлопья""".split(' ').toSet()
    private val she = """морковь зелень фасоль соль печень форель сельдь макрель вермишель карамель обувь шаль мазь""".split(' ').toSet()
    private val he = """кофе""".split(' ').toSet()

    /** The ending of a word and what it tells: 0 he, 1 she, 2 it, 3 they. The longer endings are tried first. */
    private val endings: List<Pair<String, Int>> = """ние:2 тие:2 ье:2 ые:3 ие:3 ая:1 яя:1 ое:2 ее:2 ый:0 ий:0 ой:0 ы:3 и:3 а:1 я:1 о:2 е:2 ё:2"""
        .split(' ').map { it.substringBefore(':') to it.substringAfter(':').toInt() }

    /** The same said after the name, for a name no adjective can agree with («Lavash · испортилось»). */
    private val labels: Map<String, String> = """wilted:портится stale:портится tired:портится unwashed:пора_стирать smelly:воняет thin:протёрлось holey:порвано"""
        .split(' ').associate { it.substringBefore(':') to it.substringAfter(':').replace('_', ' ') }
    private val gone = """испортилось"""

    private fun cyr(c: Char) = c in 'а'..'я' || c == 'ё'

    private fun words(name: String) = name.lowercase().split(' ', ',', '/', '(', ')', '-').filter { it.isNotEmpty() }

    /** 0 he, 1 she, 2 it, 3 they; null: not a Russian word an adjective could agree with. */
    private fun gender(name: String): Int? {
        // «МТБ шорты» are shorts: letters that stand for a longer name tell nothing
        val first = name.trim().split(' ', ',', '/', '(').firstOrNull { it.isNotEmpty() && !(it.length in 2..5 && it.all { c -> c.isUpperCase() }) } ?: return null
        val w = first.lowercase().substringAfterLast('-').trimEnd('.', ':', ';', '!')
        if (w.length < 2 || !w.all { cyr(it) }) return null
        return when {
            w in they -> 3
            w in she -> 1
            w in he -> 0
            // A consonant or a soft sign at the end: «хлеб», «сыр», «шампунь»
            else -> endings.firstOrNull { w.endsWith(it.first) }?.second ?: 0
        }
    }

    /** The words for one thing, the freshness one first: «smelly», «holey». Empty: the thing is fine. */
    private fun ids(name: String, cat: ItemCat, spoil: Int, worn: Int): List<String> {
        val out = ArrayList<String>(2)
        if (cat == ItemCat.CLOTHES) {
            if (spoil == 1) out += "unwashed" else if (spoil >= 2) out += "smelly"
            if (worn == 1) out += "thin" else if (worn >= 2) out += "holey"
        } else if (spoil > 0) {
            val ws = words(name)
            val kind = ws.firstNotNullOfOrNull { w -> kinds.firstOrNull { k -> k.first.any { w.startsWith(it) } } }
            out += if (spoil == 1) kind?.second ?: "tired" else kind?.third ?: "spoiled"
        }
        return out
    }

    private fun lowerFirst(s: String) = if (s.length > 1 && s[1].isUpperCase()) s else s.replaceFirstChar { it.lowercase() }

    /** The form the dictionary knows: in English the word goes before the name, in Romanian after it. */
    private fun keyed(id: String, n: String): String = when (id) {
        "wilted" -> "Вещь подвяла: $n"
        "rotten" -> "Вещь сгнила: $n"
        "stale" -> "Вещь зачерствела: $n"
        "moldy" -> "Вещь заплесневела: $n"
        "sour" -> "Вещь прокисла: $n"
        "off" -> "Вещь протухла: $n"
        "tired" -> "Вещь несвежая: $n"
        "unwashed" -> "Одежда несвежая: $n"
        "smelly" -> "Вещь воняет: $n"
        "thin" -> "Вещь протёрлась: $n"
        "holey" -> "Вещь с дырками: $n"
        else -> "Вещь испортилась: $n"
    }

    /** The name in Russian, as the diary and the messages keep it. */
    fun russian(name: String, cat: ItemCat, spoil: Int, worn: Int): String {
        val list = ids(name, cat, spoil, worn)
        if (list.isEmpty()) return name
        val g = gender(name)
        // «Lavash» or «GoPro»: the word cannot agree, so the state is told after the name
        if (g == null) return name + " · " + list.joinToString(", ") { labels[it] ?: gone }
        val adj = list.mapIndexed { n, id -> forms.getValue(id)[g].let { if (n == 0) it else it.lowercase() } }
        return adj.joinToString(" ") + " " + lowerFirst(name)
    }

    /** The name as the screen shows it, in the language of the interface. */
    fun name(name: String, cat: ItemCat, spoil: Int, worn: Int): String {
        if (Lang.code == "ru") return russian(name, cat, spoil, worn)
        val list = ids(name, cat, spoil, worn)
        if (list.isEmpty()) return name
        return Lang.tr(list.foldRight(name) { id, n -> keyed(id, n) })
    }

    /**
     * For the narrow cell of the bag, where «Вонючие дырявые носки» does not fit: one word of the state and the name under
     * it. Of two words the worse one is shown: it is what the owner has to deal with first. Null: show the whole name.
     */
    fun tile(name: String, cat: ItemCat, spoil: Int, worn: Int): Pair<String, String>? {
        if (Lang.code != "ru") return null
        val g = gender(name) ?: return null
        val list = ids(name, cat, spoil, worn)
        val id = list.firstOrNull { it == "smelly" || it == "holey" } ?: list.firstOrNull() ?: return null
        return forms.getValue(id)[g] to lowerFirst(name)
    }

    /** Food eaten when it was already gone, as the diary shows it: «Гнилое яблоко». */
    fun eaten(title: String, water: Boolean): String = name(title, if (water) ItemCat.WATER else ItemCat.FOOD, 2, 0)

    /** A small sign for the corner of the icon: food gone bad, clothes that smell, clothes with holes. */
    fun mark(cat: ItemCat, spoil: Int, worn: Int): String? = when {
        cat == ItemCat.CLOTHES && spoil >= 2 -> "🦨"
        cat == ItemCat.CLOTHES && worn >= 2 -> "🕳"
        cat != ItemCat.CLOTHES && spoil >= 2 -> "🤢"
        else -> null
    }

    /** The icon loses its colour as the thing goes: [k] of the colour stays, tinted towards [r], [g], [b]. */
    private fun fade(k: Float, r: Float, g: Float, b: Float): ColorFilter {
        val lr = 0.213f * (1 - k); val lg = 0.715f * (1 - k); val lb = 0.072f * (1 - k)
        return ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            (lr + k) * r, lg * r, lb * r, 0f, 0f,
            lr * g, (lg + k) * g, lb * g, 0f, 0f,
            lr * b, lg * b, (lb + k) * b, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )))
    }
    private val rotten = fade(0.3f, 0.78f, 0.86f, 0.42f)
    private val limp = fade(0.65f, 0.95f, 0.95f, 0.8f)
    private val grubby = fade(0.45f, 0.9f, 0.88f, 0.6f)
    private val faded = fade(0.35f, 1f, 1f, 1f)

    internal fun filter(cat: ItemCat, spoil: Int, worn: Int): ColorFilter? = when {
        cat == ItemCat.CLOTHES && spoil >= 2 -> grubby
        cat == ItemCat.CLOTHES && worn >= 2 -> faded
        cat != ItemCat.CLOTHES && spoil >= 2 -> rotten
        cat != ItemCat.CLOTHES && spoil == 1 -> limp
        else -> null
    }
}

/** The icon of a thing as its state makes it: the colour goes, and a small sign sits in the corner. */
@Composable
fun ThingIcon(emoji: String, cat: ItemCat, spoil: Int, worn: Int, fontSize: TextUnit, modifier: Modifier = Modifier, lineHeight: TextUnit = TextUnit.Unspecified) {
    val filter = Shabby.filter(cat, spoil, worn)
    val mark = Shabby.mark(cat, spoil, worn)
    val paint = remember(filter) { filter?.let { f -> Paint().apply { colorFilter = f } } }
    Box(modifier) {
        PlainText(
            emoji, fontSize = fontSize, lineHeight = lineHeight, maxLines = 1,
            modifier = if (paint == null) Modifier else Modifier.drawWithContent {
                drawIntoCanvas { c ->
                    c.saveLayer(Rect(Offset.Zero, size), paint)
                    drawContent()
                    c.restore()
                }
            },
        )
        if (mark != null) PlainText(mark, fontSize = (fontSize.value * 0.5f).sp, lineHeight = (fontSize.value * 0.55f).sp, maxLines = 1,
            modifier = Modifier.align(Alignment.BottomEnd))
    }
}
