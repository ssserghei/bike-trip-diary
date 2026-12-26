package md.serghei.tripdiary

import java.text.Normalizer
import kotlin.math.cos

/** What can be looked for on the map. [words] are what people type for it; [osm] is the Overpass filter. */
enum class FindKind(val emoji: String, val title: String, val words: String, val osm: List<String>) {
    PLACE("🏘", "Населённый пункт", "", emptyList()),
    BIKE("🔧", "Вело: магазин, ремонт", "веломагазин велосипеды веломастерская велоремонт ремонт велосипеда bicycle bike shop biciclete velo",
        listOf("[shop=bicycle]", "[amenity=bicycle_repair_station]")),
    WATER("🚰", "Вода", "вода родник колодец колонка water spring well apa izvor fantana",
        listOf("[amenity=drinking_water]", "[amenity=water_point]", "[natural=spring]", "[man_made=water_well]")),
    SHOP("🛒", "Продукты", "продукты магазин супермаркет рынок shop supermarket grocery magazin alimentar piata",
        listOf("[shop~\"^(supermarket|convenience|bakery|greengrocer|general|kiosk|butcher|farm)$\"]", "[amenity=marketplace]")),
    CAFE("☕", "Кафе", "кафе ресторан еда столовая cafe restaurant food mancare", listOf("[amenity~\"^(cafe|restaurant|fast_food|pub|bar)$\"]")),
    SLEEP("🛏", "Ночлег", "ночлег гостиница отель кемпинг хостел пансион hotel camping hostel pensiune cazare",
        listOf("[tourism~\"^(camp_site|guest_house|hostel|hotel|motel|alpine_hut|wilderness_hut|chalet)$\"]")),
    PHARMACY("💊", "Аптека", "аптека лекарства pharmacy farmacie", listOf("[amenity=pharmacy]")),
    DOCTOR("🏥", "Больница", "больница врач поликлиника hospital doctor clinic spital", listOf("[amenity~\"^(hospital|clinic|doctors)$\"]")),
    ATM("🏧", "Банкомат", "банкомат банк atm bank bancomat banca", listOf("[amenity=atm]", "[amenity=bank]")),
    FUEL("⛽", "Заправка", "заправка бензин fuel gas petrol benzinarie", listOf("[amenity=fuel]")),
    GEAR("🧰", "Снаряжение", "снаряжение инструменты хозтовары спорттовары outdoor hardware sport unelte",
        listOf("[shop~\"^(outdoor|sports|hardware|doityourself)$\"]")),
    SIGHT("🏰", "Посмотреть", "достопримечательность музей крепость монастырь замок museum castle monastery sight muzeu cetate manastire",
        listOf("[tourism~\"^(attraction|museum|viewpoint)$\"]", "[historic~\"^(castle|fort|monastery|ruins)$\"]", "[amenity=monastery]")),
    TRAIN("🚉", "Вокзал", "вокзал станция поезд автовокзал station train gara autogara", listOf("[railway~\"^(station|halt)$\"]", "[amenity=bus_station]")),
    OTHER("📍", "Место", "", emptyList()),
}

/** A place found by name or by kind. [ru] is its Russian name, [area] the district or the nearest town. */
class Found(
    val kind: FindKind, val sub: String, val name: String, val ru: String,
    val lat: Double, val lon: Double, val area: String, val rank: Int, val keys: String = "",
)

/** The words side of the search: no files and no screens, only names and tags. */
object SearchText {
    private val cyr = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'ґ' to "g", 'д' to "d", 'е' to "e", 'ё' to "e", 'є' to "e", 'ж' to "j", 'з' to "z",
        'и' to "i", 'і' to "i", 'ї' to "i", 'й' to "i", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r",
        'с' to "s", 'т' to "t", 'у' to "u", 'ў' to "u", 'ф' to "f", 'х' to "h", 'ц' to "t", 'ч' to "c", 'ш' to "s", 'щ' to "s", 'ъ' to "a",
        'ы' to "Y", 'ь' to "", 'э' to "a", 'ю' to "u", 'я' to "a", 'ј' to "i", 'љ' to "l", 'њ' to "n", 'ћ' to "c", 'ђ' to "j", 'џ' to "j",
    )
    private val latin = mapOf('ß' to "s", 'ł' to "l", 'đ' to "d", 'ø' to "o", 'æ' to "a", 'œ' to "o", 'ı' to "i", 'þ' to "t", 'ð' to "d")
    private val marks = Regex("\\p{Mn}+")
    private val other = Regex("[^a-z0-9]+")
    private val twice = Regex("([a-z])\\1+")

    /**
     * How a name sounds, roughly, in Latin letters: «Путна» and "Putna", «Сучава» and "Suceava", «Рэдэуць» and "Rădăuți"
     * come out alike, so any of the spellings finds the place. Not for showing.
     */
    fun key(s: String): String {
        val b = StringBuilder()
        // The vowel ы is written â or î in Romanian; without its mark it is found by the second key, see [keys]
        for (ch in s.lowercase().replace("дж", "j").replace('â', 'ы').replace('î', 'ы')) {
            b.append(cyr[ch] ?: latin[ch] ?: letter(ch))
        }
        val bare = marks.replace(Normalizer.normalize(b, Normalizer.Form.NFD), "")
        return other.replace(sound(bare), " ").trim()
    }

    // Latin c, g and the pairs with h, and the vowel ы, are kept apart (as capitals) from the sounds that Cyrillic letters give at once
    private fun letter(ch: Char): String = when (ch) { 'c' -> "Q"; 'g' -> "W"; 'h' -> "H"; else -> ch.toString() }

    private fun sound(s: String): String {
        val b = StringBuilder(); var i = 0
        while (i < s.length) {
            val ch = s[i]; val next = s.getOrNull(i + 1); val after = s.getOrNull(i + 2)
            when (ch) {
                'Q' -> if (next == 'H') { b.append(if (after == 'e' || after == 'i') "k" else "h"); i++ }
                    else b.append(if (next == 'e' || next == 'i') "c" else "k")
                'W' -> if (next == 'H') { b.append("g"); i++ } else b.append(if (next == 'e' || next == 'i') "j" else "g")
                's' -> { b.append("s"); if (next == 'H') i++ }
                't' -> { b.append("t"); if (next == 's' || next == 'z') i++ }
                'H' -> b.append("h"); 'Y' -> b.append("i"); 'x' -> b.append("ks"); 'w' -> b.append("v"); 'y' -> b.append("i"); 'q' -> b.append("k")
                else -> b.append(ch)
            }
            i++
        }
        return twice.replace(
            b.toString().replace("ia", "a").replace("ea", "a").replace("ie", "e").replace("iu", "u").replace("io", "o").replace("eo", "o"), "$1")
    }

    /** Keys of all the spellings, each one after a "|". */
    fun keys(names: Collection<String>): String {
        val out = LinkedHashSet<String>()
        for (n in names) {
            if (n.isBlank()) continue
            out += key(n)
            if (n.any { it in "âÂîÎ" }) out += key(n.replace('â', 'a').replace('Â', 'a'))
        }
        out.remove("")
        return if (out.isEmpty()) "" else out.joinToString("|", "|", "|")
    }

    private val nameTags = listOf("name", "name:ru", "name:ro", "name:en", "name:md", "alt_name", "old_name", "official_name", "loc_name", "brand", "operator")
    private val foodShops = setOf("supermarket", "convenience", "bakery", "greengrocer", "general", "kiosk", "butcher", "farm")
    private val towns = mapOf(
        "city" to ("Город" to 5), "town" to ("Город" to 4), "village" to ("Село" to 3), "hamlet" to ("Хутор" to 2),
        "isolated_dwelling" to ("Хутор" to 1), "farm" to ("Хутор" to 1), "suburb" to ("Район города" to 1),
        "quarter" to ("Район города" to 1), "neighbourhood" to ("Район города" to 1), "locality" to ("Урочище" to 1), "island" to ("Остров" to 1),
    )

    private fun kindOf(t: Map<String, String>): Pair<FindKind, String>? {
        val a = t["amenity"]; val s = t["shop"]; val tour = t["tourism"]; val h = t["historic"]; val rail = t["railway"]; val nat = t["natural"]
        return when {
            s == "bicycle" -> FindKind.BIKE to "Веломагазин"
            a == "bicycle_repair_station" -> FindKind.BIKE to "Стойка для ремонта велосипеда"
            a == "drinking_water" || a == "water_point" -> FindKind.WATER to "Колонка"
            nat == "spring" -> FindKind.WATER to "Родник"
            t["man_made"] == "water_well" -> FindKind.WATER to "Колодец"
            s != null && s in foodShops -> FindKind.SHOP to "Магазин"
            a == "marketplace" -> FindKind.SHOP to "Рынок"
            a == "cafe" || a == "restaurant" || a == "fast_food" || a == "pub" || a == "bar" -> FindKind.CAFE to "Кафе / ресторан"
            tour == "camp_site" -> FindKind.SLEEP to "Кемпинг"
            tour == "hostel" -> FindKind.SLEEP to "Хостел"
            tour == "guest_house" || tour == "chalet" -> FindKind.SLEEP to "Гостевой дом"
            tour == "alpine_hut" || tour == "wilderness_hut" -> FindKind.SLEEP to "Приют в горах"
            tour == "hotel" || tour == "motel" -> FindKind.SLEEP to "Отель"
            a == "pharmacy" -> FindKind.PHARMACY to "Аптека"
            a == "hospital" || a == "clinic" || a == "doctors" -> FindKind.DOCTOR to "Больница"
            a == "atm" -> FindKind.ATM to "Банкомат"
            a == "bank" -> FindKind.ATM to "Банк"
            a == "fuel" -> FindKind.FUEL to "Заправка"
            s == "outdoor" || s == "sports" -> FindKind.GEAR to "Снаряжение и спорт"
            s == "hardware" || s == "doityourself" -> FindKind.GEAR to "Инструменты и хозтовары"
            a == "monastery" || h == "monastery" -> FindKind.SIGHT to "Монастырь"
            h == "castle" || h == "fort" || h == "ruins" -> FindKind.SIGHT to "Крепость, замок"
            tour == "museum" -> FindKind.SIGHT to "Музей"
            tour == "viewpoint" -> FindKind.SIGHT to "Вид"
            tour == "attraction" -> FindKind.SIGHT to "Достопримечательность"
            rail == "station" || rail == "halt" -> FindKind.TRAIN to "Станция"
            a == "bus_station" -> FindKind.TRAIN to "Автовокзал"
            t["name"].isNullOrBlank() || t["highway"] == "bus_stop" || t["public_transport"] != null -> null
            a == "place_of_worship" -> FindKind.OTHER to "Церковь"
            nat == "peak" || nat == "saddle" -> FindKind.OTHER to "Гора, перевал"
            s != null -> FindKind.OTHER to "Магазин"
            a != null || tour != null || h != null || nat != null || t["leisure"] != null || t["waterway"] != null -> FindKind.OTHER to "Место"
            else -> null
        }
    }

    /** Reads the tags of one OpenStreetMap object; null when there is nothing in it to look for. */
    fun read(t: Map<String, String>, lat: Double, lon: Double): Found? {
        val name = t["name"].orEmpty()
        val names = nameTags.mapNotNull { t[it] }
        val town = t["place"]?.let { towns[it] }
        if (town != null) {
            if (name.isBlank()) return null
            return Found(FindKind.PLACE, town.first, name, t["name:ru"].orEmpty(), lat, lon, district(t), town.second, keys(names))
        }
        val (kind, sub) = kindOf(t) ?: return null
        return Found(kind, sub, name.ifBlank { t["brand"] ?: t["operator"] ?: "" }, t["name:ru"].orEmpty(), lat, lon, "", 0, keys(names))
    }

    /** "ro:Putna, Suceava" and the like tell the district when no tag does. */
    private fun district(t: Map<String, String>): String =
        t["siruta:county"] ?: t["is_in:county"] ?: t["wikipedia"]?.substringAfter(", ", "")?.takeIf { it.length in 3..40 }.orEmpty()

    /** Metres; good enough for nearby points and quick. */
    fun near(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val y = (aLat - bLat) * 111_200; val x = (aLon - bLon) * 111_200 * cos(Math.toRadians((aLat + bLat) / 2))
        return Math.sqrt(x * x + y * y)
    }

    /** One settlement is often drawn several times: a point, an outline, a boundary. Leaves one, with all its names. */
    fun merge(places: List<Found>): List<Found> {
        val out = ArrayList<Found>()
        for (same in places.groupBy { it.keys.substring(1).substringBefore('|') }.values) {
            val kept = ArrayList<Found>()
            for (p in same.sortedWith(compareByDescending<Found> { it.rank }.thenByDescending { it.area.isNotEmpty() }.thenByDescending { it.keys.length })) {
                val i = kept.indexOfFirst { near(it.lat, it.lon, p.lat, p.lon) < if (it.rank != p.rank) 1_500 else if (it.rank >= 4) 10_000 else 4_000 }
                if (i < 0) { kept += p; continue }
                val k = kept[i]
                val names = LinkedHashSet((k.keys + p.keys).split('|').filter { it.isNotEmpty() })
                kept[i] = Found(k.kind, k.sub, k.name, k.ru.ifEmpty { p.ru }, k.lat, k.lon, k.area.ifEmpty { if (p.rank == k.rank) p.area else "" }, k.rank,
                    names.joinToString("|", "|", "|"))
            }
            out += kept
        }
        return out
    }

    /** The kind of place meant by the typed words, if they name one: «веломаг» is a bicycle shop. */
    fun kindBy(q: String): FindKind? {
        val k = key(q)
        if (k.length < 3) return null
        return FindKind.entries.firstOrNull { f -> f.words.isNotEmpty() && key(f.words).let { " $it".contains(" $k") } }
            ?: FindKind.entries.firstOrNull { f -> f.words.split(' ').any { w -> val x = key(w); x.length >= 5 && k.split(' ').any { it.startsWith(x.dropLast(1)) } } }
    }

    /**
     * Best first: whole names before beginnings before words inside; then nearer, where a city counts as nearer
     * than a village at the same distance.
     */
    fun sort(q: String, list: List<Found>, lat: Double, lon: Double): List<Found> {
        fun tier(f: Found) = when {
            f.keys.contains("|$q|") -> if (f.kind == FindKind.PLACE) 0 else 1
            f.keys.contains("|$q") -> if (f.kind == FindKind.PLACE) 1 else 2
            else -> 3
        }
        fun far(f: Found) = near(lat, lon, f.lat, f.lon) / when (f.rank) { 5 -> 10.0; 4 -> 4.0; 0 -> 1.5; 1, 2 -> 1.0; else -> 1.5 }
        return list.sortedWith(compareBy({ tier(it) }, { far(it) }))
    }
}
