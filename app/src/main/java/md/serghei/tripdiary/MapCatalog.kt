package md.serghei.tripdiary

/** Two kinds of maps that work without a network. Both are Mapsforge files made from OpenStreetMap. */
enum class MapKind(val title: String, val about: String) {
    PLAIN("Обычная", "Дороги, посёлки, магазины. Небольшие файлы, есть вся Европа."),
    HIKING("Походная", "Размеченные тропы и веломаршруты, сложность троп, линии высот, родники. Файлы больше."),
}

/**
 * A map offered for download. [mb] is the size on the server, seen in December 2026; the servers rebuild the files.
 * [findMb] is the size of the file with places, from which the search without a network is made.
 */
class MapOffer(val kind: MapKind, val title: String, val file: String, val mb: Int, val findMb: Int, val note: String? = null) {
    /** Name of the map file on the phone. */
    val local get() = "$file.map"
}

object MapCatalog {
    // The project's own server asks not to be used for mass downloads, so its fast mirror goes first
    private val plainSites = listOf(
        "https://ftp-stud.hs-esslingen.de/Mirrors/download.mapsforge.org/maps/v5/europe/",
        "https://download.mapsforge.org/maps/v5/europe/",
    )
    private val hikingSites = listOf(
        "https://ftp.gwdg.de/pub/misc/openstreetmap/openandromaps/",
        "https://osm.mathematik.tu-darmstadt.de/pub/openstreetmap/openandromaps/",
    )

    fun urls(o: MapOffer): List<String> = when (o.kind) {
        MapKind.PLAIN -> plainSites.map { it + o.file + ".map" }
        MapKind.HIKING -> hikingSites.map { it + "mapsV5/europe/" + o.file + ".zip" }
    }

    /** Files with settlements, shops and other places, for [SearchIndex]. */
    fun findUrls(o: MapOffer): List<String> = when (o.kind) {
        MapKind.PLAIN -> plainSites.map { it.replace("maps/v5/", "pois/") + o.file + ".poi" }
        MapKind.HIKING -> hikingSites.map { it + "pois/mapsforge/europe/" + o.file + ".Poi.zip" }
    }

    /** Up to this size the search comes together with the map; a bigger one is asked for separately. */
    const val FIND_WITH_MAP = 200

    /** The Elevate map style, made for the hiking maps. Its licence wants the package kept whole. */
    val themeUrls = hikingSites.map { it + "themes/elevate/Elevate.zip" }

    /** The first ones are Moldova and around it; the rest go by name. */
    const val NEAR = 7

    private fun p(title: String, file: String, mb: Int, find: Int) = MapOffer(MapKind.PLAIN, title, file, mb, find)
    private fun h(title: String, file: String, mb: Int, find: Int, note: String? = null) = MapOffer(MapKind.HIKING, title, file, mb, find, note)

    val plain = listOf(
        p("Молдова", "moldova", 83, 14), p("Румыния", "romania", 287, 62), p("Украина", "ukraine", 833, 166), p("Болгария", "bulgaria", 154, 42),
        p("Венгрия", "hungary", 255, 96), p("Сербия", "serbia", 193, 29), p("Словакия", "slovakia", 226, 67),
        p("Австрия", "austria", 528, 187), p("Азорские острова", "azores", 24, 3), p("Албания", "albania", 44, 11), p("Андорра", "andorra", 3, 1),
        p("Беларусь", "belarus", 316, 90), p("Бельгия", "belgium", 499, 122), p("Босния и Герцеговина", "bosnia-herzegovina", 154, 13),
        p("Великобритания", "great-britain", 1540, 575), p("Германия", "germany", 3070, 1434), p("Греция", "greece", 256, 70), p("Грузия", "georgia", 89, 29),
        p("Дания", "denmark", 324, 57), p("Ирландия", "ireland-and-northern-ireland", 323, 57), p("Исландия", "iceland", 92, 6),
        p("Испания", "spain", 1130, 392), p("Италия", "italy", 1640, 444), p("Кипр", "cyprus", 32, 10), p("Косово", "kosovo", 27, 4),
        p("Латвия", "latvia", 105, 38), p("Литва", "lithuania", 182, 25), p("Лихтенштейн", "liechtenstein", 3, 1), p("Люксембург", "luxembourg", 32, 9),
        p("Мальта", "malta", 7, 4), p("Нидерланды", "netherlands", 903, 173), p("Норвегия", "norway", 1740, 104), p("Польша", "poland", 1540, 449),
        p("Португалия", "portugal", 365, 123), p("Северная Македония", "macedonia", 24, 4), p("Словения", "slovenia", 228, 23), p("Турция", "turkey", 586, 113),
        p("Финляндия", "finland", 720, 89), p("Франция", "france", 3380, 1152), p("Хорватия", "croatia", 170, 36), p("Черногория", "montenegro", 27, 5),
        p("Чехия", "czech-republic", 578, 165), p("Швейцария", "switzerland", 319, 147), p("Швеция", "sweden", 792, 118), p("Эстония", "estonia", 107, 20),
    )

    val hiking = listOf(
        h("Румыния и Молдова", "Romania", 874, 39), h("Украина", "Ukraine", 1230, 97), h("Болгария", "Bulgaria", 244, 19), h("Венгрия", "Hungary", 405, 50),
        h("Балканы", "Balkan", 1146, 58, "Хорватия, Босния, Сербия, Албания, Северная Македония, Черногория"),
        h("Словакия", "Slovakia", 363, 33), h("Польша", "Poland", 1740, 173),
        h("Австрия", "Austria", 1130, 107), h("Альпы: восток", "Alps-East", 1430, 129), h("Альпы: запад", "Alps-West", 1430, 154), h("Андорра", "Andorra", 27, 2),
        h("Беларусь", "Belarus", 435, 41), h("Бельгия", "Belgium", 625, 69), h("Великобритания", "Great-Britain", 1640, 183), h("Греция", "Greece", 435, 38),
        h("Дания", "Denmark", 434, 47), h("Ирландия", "Ireland", 322, 29), h("Исландия", "Iceland", 234, 3), h("Испания и Португалия", "Spain-Portugal", 1640, 189),
        h("Италия: север", "Italy-North", 1430, 127), h("Италия: юг", "Italy-South", 937, 71), h("Кипр", "Cyprus", 43, 5), h("Корсика", "Corse", 61, 3),
        h("Латвия", "Latvia", 154, 15), h("Литва", "Lithuania", 237, 15), h("Люксембург", "Luxembourg", 66, 7), h("Нидерланды", "Netherlands", 850, 76),
        h("Норвегия", "Norway", 1740, 52), h("Пиренеи", "Pyrenees", 1020, 86), h("Португалия", "Portugal", 557, 47), h("Сардиния", "Sardegna", 109, 6),
        h("Сицилия", "Sicilia", 191, 13), h("Словения", "Slovenia", 493, 33), h("Турция", "Turkey", 1130, 68), h("Финляндия", "Finland", 1130, 56),
        h("Франция: север", "France-North", 1740, 212), h("Франция: юг", "France-South", 1950, 166), h("Чехия", "Czech-Republic", 706, 76),
        h("Швейцария", "Switzerland", 780, 87), h("Швеция", "Sweden", 1330, 66), h("Эстония", "Estonia", 117, 11),
    )

    fun of(kind: MapKind) = if (kind == MapKind.PLAIN) plain else hiking
}
