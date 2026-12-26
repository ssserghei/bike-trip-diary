package md.serghei.tripdiary

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.time.Instant

/** How rarely an animal is met: the colour of its frame and the experience for the first meeting. */
enum class Rarity(val title: String, val color: Int, val xp: Int) {
    COMMON("Обычный", 0xFF7C8A7F.toInt(), 20),
    RARE("Редкий", 0xFF1565C0.toInt(), 50),
    LEGEND("Легендарный", 0xFFC77800.toInt(), 150),
}

enum class Habitat(val emoji: String, val title: String) {
    YARD("🏡", "Двор"), WATER("💧", "Вода"), FIELD("🌲", "Поле и лес"), HILLS("⛰", "Горы"),
}

/**
 * One animal of the book. [id] is also the name of its picture in assets/beasts. [name] goes into the diary
 * (Entry.sub), so it must not change. A dangerous animal has [advice]: it is shown before the meeting can be
 * written down, and such a meeting needs no photo.
 */
class Beast(
    val id: String, val name: String, val habitat: Habitat, val rarity: Rarity,
    val hints: List<String>,
    val advice: List<String> = emptyList(),
    /** What to do so as not to meet it, or if the worst has happened. */
    val more: String = "",
    /** An article of the knowledge base to open from the card. */
    val article: String? = null,
) {
    val dangerous get() = advice.isNotEmpty()
}

/**
 * The bestiary. A meeting is an ordinary diary entry of type BEAST: sub = the animal, title = the nickname its owner
 * gave it, with a photo, a place and a time like any other entry. So it is saved, backed up and shown on the map
 * together with the rest of the diary, and what has been met is always counted from the diary itself.
 */
object Beasts {
    /** Not in the book: the name is typed by hand. */
    const val OTHER = "Другой зверь"

    val all: List<Beast> = listOf(
        Beast("cat", "Кошка", Habitat.YARD, Rarity.COMMON, listOf("🛒 Живёт у магазинов и на заборах.", "🧀 Просит колбасу.")),
        Beast("dog", "Собака", Habitat.YARD, Rarity.COMMON, listOf("🏡 Есть почти в каждом дворе.", "👂 Слышно раньше, чем видно.")),
        Beast("cow", "Корова", Habitat.YARD, Rarity.COMMON, listOf("🌾 Пасётся на лугах у сёл.", "🔔 Вечером сама идёт домой.")),
        Beast("horse", "Лошадь", Habitat.YARD, Rarity.COMMON, listOf("🛒 До сих пор возит телеги по сёлам.")),
        Beast("goose", "Гусь", Habitat.YARD, Rarity.COMMON, listOf("🏡 Ходит строем по сельской улице.", "😠 Шипит, если подойти.")),
        Beast("goat", "Коза", Habitat.YARD, Rarity.COMMON, listOf("🌿 Привязана к колышку на обочине.", "🧗 Залезет куда угодно.")),
        Beast("sheep", "Овца", Habitat.YARD, Rarity.COMMON, listOf("⛰ Ходит только большой компанией.", "👨‍🌾 Рядом пастух.")),
        Beast("donkey", "Осёл", Habitat.YARD, Rarity.RARE, listOf("👂 Длинные уши.", "🐑 Часто идёт вместе с отарой и несёт поклажу.")),

        Beast("stork", "Аист", Habitat.WATER, Rarity.RARE, listOf("🪵 Гнездо на столбе посреди села.", "☀️ Прилетает весной, в конце лета улетает.")),
        Beast("frog", "Лягушка", Habitat.WATER, Rarity.COMMON, listOf("🌙 Поёт вечером у пруда.")),
        Beast("duck", "Утка", Habitat.WATER, Rarity.COMMON, listOf("💧 Пруды, реки и сельские лужи.")),
        Beast("swan", "Лебедь", Habitat.WATER, Rarity.RARE, listOf("💧 Большая вода: озёра и водохранилища.", "👫 Чаще вдвоём.")),
        Beast("turtle", "Черепаха", Habitat.WATER, Rarity.RARE, listOf("☀️ Греется на коряге у тихой воды.", "💦 Ныряет, если подойти.")),
        Beast("beaver", "Бобр", Habitat.WATER, Rarity.RARE, listOf("🪵 Ищи погрызенные стволы у реки.", "🌙 Выходит в сумерках.")),
        Beast("otter", "Выдра", Habitat.WATER, Rarity.LEGEND, listOf("🐟 Чистые реки, где есть рыба.", "🌙 Осторожная, выходит в сумерках.")),
        Beast("snake", "Уж", Habitat.WATER, Rarity.COMMON, listOf("🟡 Жёлтые пятна по бокам головы.", "🏊 Хорошо плавает.")),

        Beast("hedgehog", "Ёж", Habitat.FIELD, Rarity.COMMON, listOf("🌙 Шуршит листьями по ночам.", "🏕 Приходит в лагерь на запах еды.")),
        Beast("butterfly", "Бабочка", Habitat.FIELD, Rarity.COMMON, listOf("🌼 Любой цветущий луг в солнечный день.")),
        Beast("fox", "Лиса", Habitat.FIELD, Rarity.RARE, listOf("🌾 Края полей на рассвете и на закате.", "🍗 Не оставляй ей ужин.")),
        Beast("hare", "Заяц", Habitat.FIELD, Rarity.COMMON, listOf("🌾 Выскакивает из-под колёс на полевой дороге.")),
        Beast("squirrel", "Белка", Habitat.FIELD, Rarity.COMMON, listOf("🌲 Парки и леса, смотри вверх.")),
        Beast("deer", "Олень или косуля", Habitat.FIELD, Rarity.RARE, listOf("🌅 Выходит на опушку рано утром.", "🤫 Стой тихо: слух у него отличный.")),
        Beast("boar", "Кабан", Habitat.FIELD, Rarity.RARE, listOf("🌳 Изрытая земля под дубами.", "🌙 Ходит ночью, часто всей семьёй."),
            advice = listOf(
                "Не подходи и не снимай, особенно если рядом полосатые поросята.",
                "Без резких движений. Медленно отходи назад.",
                "Ты с велосипедом: держи его между собой и кабаном.",
            ), more = "Едешь мимо стада: спокойно проезжай дальше, не останавливайся."),
        Beast("badger", "Барсук", Habitat.FIELD, Rarity.RARE, listOf("🌙 Выходит в сумерках и ночью.", "🕳 Роет большие норы на лесных склонах.", "⚪ На морде белые полосы.")),
        Beast("owl", "Сова", Habitat.FIELD, Rarity.RARE, listOf("🌙 Ухает ночью, днём спит на дереве.", "🔄 Поворачивает голову назад.")),
        Beast("lizard", "Ящерица", Habitat.FIELD, Rarity.COMMON, listOf("☀️ Греется на камнях и тропе.", "💨 Убегает быстрее, чем достанешь камеру.")),
        Beast("bat", "Летучая мышь", Habitat.FIELD, Rarity.COMMON, listOf("🌆 Кружит у фонарей после заката.", "🦇 Днём висит вниз головой.")),

        Beast("dogs", "Пастушьи собаки", Habitat.HILLS, Rarity.RARE, listOf("🐑 Где отара, там и они."),
            advice = listOf(
                "Увидел отару издалека: обойди её широкой дугой.",
                "Не беги, не кричи и не маши руками.",
                "Слезь с велосипеда и поставь его между собой и собаками.",
                "Прикрой лицо и руки рюкзаком или курткой, уходи спокойно.",
                "Не корми и не гладь, даже если они дружелюбные.",
            ), article = "dog"),
        Beast("bear", "Медведь", Habitat.HILLS, Rarity.LEGEND, listOf("⛰ Карпаты, глухие леса.", "🗑 Приходит на запах еды и мусора."),
            advice = listOf(
                "Не беги и не делай резких движений.",
                "Медленно отходи назад, не поворачиваясь спиной. В глаза не смотри.",
                "Не подходи, не снимай и не корми.",
                "Опасно или он идёт к людям: звони 112.",
            ), more = "Чтобы не встретить: иди не один, шуми и говори громко, еду на ночь вешай в стороне от палатки.", article = "food"),
        Beast("wolf", "Волк", Habitat.HILLS, Rarity.LEGEND, listOf("🌲 Большие леса и горы.", "🐾 Чаще увидишь след, чем его самого."),
            advice = listOf(
                "Не беги и не поворачивайся спиной.",
                "Медленно отходи назад, без резких движений.",
                "Не подходи и не корми.",
            ), more = "Не оставляй еду и мусор в лагере."),
        Beast("lynx", "Рысь", Habitat.HILLS, Rarity.LEGEND, listOf("🌲 Старый лес, скалы.", "👂 На ушах кисточки.", "🤫 Увидеть её почти невозможно.")),
        Beast("chamois", "Серна", Habitat.HILLS, Rarity.LEGEND, listOf("⛰ Скалы и крутые склоны высоко в горах.", "🪝 Рожки загнуты крючком.")),
        Beast("bison", "Зубр", Habitat.HILLS, Rarity.LEGEND, listOf("🌲 Живёт на воле в горах Царку и у Нямца.", "🐂 Самый большой зверь Европы."),
            advice = listOf(
                "Не подходи: спокойный с виду зверь разгоняется мгновенно.",
                "Стоит на тропе: подожди или обойди далеко стороной.",
                "Без резких движений, медленно отходи назад.",
            )),
        Beast("eagle", "Орёл", Habitat.HILLS, Rarity.RARE, listOf("🌤 Кружит высоко и почти не машет крыльями.")),
        Beast("viper", "Гадюка", Habitat.HILLS, Rarity.RARE, listOf("☀️ Греется на камнях, на тропе и у поленниц.", "〰️ Тёмный зигзаг на спине."),
            advice = listOf(
                "Остановись и дай ей уползти. Не трогай и не лови.",
                "Смотри, куда ставишь ногу и кладёшь руку.",
                "Укусила: сядь, не двигай рукой или ногой, звони 112.",
                "Сними кольца и браслеты, пока нет отёка.",
                "Не режь, не отсасывай яд, не накладывай жгут и лёд.",
            )),
        Beast("salamander", "Саламандра", Habitat.HILLS, Rarity.RARE, listOf("🌧 Выходит на лесную тропу после дождя.", "🟡 Чёрная с жёлтыми пятнами.", "✋ В руки не бери: кожа ядовитая.")),
    )

    private val byName = all.associateBy { it.name }
    fun of(e: Entry): Beast? = if (e.type == EntryType.BEAST) byName[e.sub] else null

    /** The first animals to offer: what is met in villages most often. */
    val usual = listOf("cat", "dog", "stork", "cow", "horse", "goose", "goat", "hedgehog").mapNotNull { id -> all.firstOrNull { it.id == id } }

    /** What the button writes down for an animal; «Другой зверь» for null. */
    fun title(e: Entry): String = e.title.ifBlank { e.sub.ifBlank { OTHER } }

    fun meetings(own: List<Entry>): List<Entry> = own.filter { it.type == EntryType.BEAST && !it.imported }
    fun met(own: List<Entry>): Map<Beast, List<Entry>> =
        meetings(own).sortedByDescending { it.time }.mapNotNull { e -> of(e)?.let { it to e } }.groupBy({ it.first }, { it.second })

    const val AGAIN = 5

    /** Experience: the first meeting by rarity, every other one a little. Dangerous ones give nothing extra for a photo. */
    fun xp(own: List<Entry>): Int {
        val met = met(own)
        val others = meetings(own).count { of(it) == null }
        return met.entries.sumOf { (b, l) -> b.rarity.xp + (l.size - 1) * AGAIN } + others * AGAIN
    }

    private val birds = setOf("goose", "duck", "swan", "stork", "owl", "eagle")
    private val carpathian = setOf("bear", "lynx", "bison", "chamois", "wolf")

    /** A goal of the collection: how much is done out of how much. */
    class Goal(val id: String, val emoji: String, val title: String, val how: String, val goal: Int, val now: (List<Entry>) -> Int)

    val goals = listOf(
        Goal("beast1", "🐾", "Первая встреча", "первый зверь в книге", 1) { meetings(it).size },
        Goal("cats10", "🐈", "10 котов", "десять кошек с фото", 10) { l -> meetings(l).count { of(it)?.id == "cat" && it.photos.isNotEmpty() } },
        Goal("birds5", "🐦", "Пять птиц", "пять разных птиц", 5) { l -> met(l).keys.count { it.id in birds } },
        Goal("yard", "🏡", "Свой во дворе", "все домашние звери", all.count { it.habitat == Habitat.YARD }) { l -> met(l).keys.count { it.habitat == Habitat.YARD } },
        Goal("nightwatch", "🌙", "Ночной дозор", "три встречи после 21:00", 3) { l ->
            meetings(l).count { Instant.ofEpochMilli(it.time).atZone(Fmt.zone).hour.let { h -> h >= 21 || h < 5 } }
        },
        Goal("carpathia", "🏔", "Сердце Карпат", "медведь, волк, рысь, зубр или серна", 1) { l -> met(l).keys.count { it.id in carpathian } },
        Goal("peace", "🕊", "Разошлись мирно", "встретил опасного зверя и спокойно ушёл", 1) { l -> met(l).keys.count { it.dangerous } },
        Goal("book", "📖", "Вся книга", "все звери бестиария", all.size) { met(it).size },
    )

    // ---------- pictures ----------

    private val pictures = HashMap<String, ImageBitmap>()

    /** The drawing of an animal (Noto Emoji and a few of our own): the same on every phone, unlike emoji. */
    fun picture(ctx: Context, id: String): ImageBitmap? = synchronized(pictures) {
        pictures[id] ?: runCatching {
            ctx.assets.open("beasts/$id.webp").use { BitmapFactory.decodeStream(it) }.asImageBitmap()
        }.getOrNull()?.also { pictures[id] = it }
    }

    fun pictureOf(e: Entry): String = of(e)?.id ?: "other"

    // ---------- what is open ----------

    /** An entry that is about to become a meeting: a photo already in the diary, or a new entry without one. */
    var asking by mutableStateOf<Entry?>(null)
    /** The animal chosen beforehand (its card asked for the meeting). */
    var askingFor: Beast? = null
    /** A meeting with an animal seen for the first time: the big card. */
    var won by mutableStateOf<Entry?>(null)

    fun ask(e: Entry, b: Beast? = null) { askingFor = b; asking = e }
}
