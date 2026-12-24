package md.serghei.tripdiary

/** Two kinds of maps that work without a network. Both are Mapsforge files made from OpenStreetMap. */
enum class MapKind(val title: String, val about: String) {
    PLAIN("Обычная", "Дороги, посёлки, магазины. Небольшие файлы, есть вся Европа."),
    HIKING("Походная", "Размеченные тропы и веломаршруты, сложность троп, линии высот, родники. Файлы больше."),
}

/** A map offered for download. [mb] is the size on the server, seen in December 2026; the servers rebuild the files. */
class MapOffer(val kind: MapKind, val title: String, val file: String, val mb: Int, val note: String? = null) {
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

    /** The Elevate map style, made for the hiking maps. Its licence wants the package kept whole. */
    val themeUrls = hikingSites.map { it + "themes/elevate/Elevate.zip" }

    /** The first ones are Moldova and around it; the rest go by name. */
    const val NEAR = 7

    private fun p(title: String, file: String, mb: Int) = MapOffer(MapKind.PLAIN, title, file, mb)
    private fun h(title: String, file: String, mb: Int, note: String? = null) = MapOffer(MapKind.HIKING, title, file, mb, note)

    val plain = listOf(
        p("Молдова", "moldova", 83), p("Румыния", "romania", 287), p("Украина", "ukraine", 833), p("Болгария", "bulgaria", 154),
        p("Венгрия", "hungary", 255), p("Сербия", "serbia", 193), p("Словакия", "slovakia", 226),
        p("Австрия", "austria", 528), p("Азорские острова", "azores", 24), p("Албания", "albania", 44), p("Андорра", "andorra", 3),
        p("Беларусь", "belarus", 316), p("Бельгия", "belgium", 499), p("Босния и Герцеговина", "bosnia-herzegovina", 154),
        p("Великобритания", "great-britain", 1540), p("Германия", "germany", 3070), p("Греция", "greece", 256), p("Грузия", "georgia", 89),
        p("Дания", "denmark", 324), p("Ирландия", "ireland-and-northern-ireland", 323), p("Исландия", "iceland", 92),
        p("Испания", "spain", 1130), p("Италия", "italy", 1640), p("Кипр", "cyprus", 32), p("Косово", "kosovo", 27),
        p("Латвия", "latvia", 105), p("Литва", "lithuania", 182), p("Лихтенштейн", "liechtenstein", 3), p("Люксембург", "luxembourg", 32),
        p("Мальта", "malta", 7), p("Нидерланды", "netherlands", 903), p("Норвегия", "norway", 1740), p("Польша", "poland", 1540),
        p("Португалия", "portugal", 365), p("Северная Македония", "macedonia", 24), p("Словения", "slovenia", 228), p("Турция", "turkey", 586),
        p("Финляндия", "finland", 720), p("Франция", "france", 3380), p("Хорватия", "croatia", 170), p("Черногория", "montenegro", 27),
        p("Чехия", "czech-republic", 578), p("Швейцария", "switzerland", 319), p("Швеция", "sweden", 792), p("Эстония", "estonia", 107),
    )

    val hiking = listOf(
        h("Румыния и Молдова", "Romania", 874), h("Украина", "Ukraine", 1230), h("Болгария", "Bulgaria", 244), h("Венгрия", "Hungary", 405),
        h("Балканы", "Balkan", 1146, "Хорватия, Босния, Сербия, Албания, Северная Македония, Черногория"),
        h("Словакия", "Slovakia", 363), h("Польша", "Poland", 1740),
        h("Австрия", "Austria", 1130), h("Альпы: восток", "Alps-East", 1430), h("Альпы: запад", "Alps-West", 1430), h("Андорра", "Andorra", 27),
        h("Беларусь", "Belarus", 435), h("Бельгия", "Belgium", 625), h("Великобритания", "Great-Britain", 1640), h("Греция", "Greece", 435),
        h("Дания", "Denmark", 434), h("Ирландия", "Ireland", 322), h("Исландия", "Iceland", 234), h("Испания и Португалия", "Spain-Portugal", 1640),
        h("Италия: север", "Italy-North", 1430), h("Италия: юг", "Italy-South", 937), h("Кипр", "Cyprus", 43), h("Корсика", "Corse", 61),
        h("Латвия", "Latvia", 154), h("Литва", "Lithuania", 237), h("Люксембург", "Luxembourg", 66), h("Нидерланды", "Netherlands", 850),
        h("Норвегия", "Norway", 1740), h("Пиренеи", "Pyrenees", 1020), h("Португалия", "Portugal", 557), h("Сардиния", "Sardegna", 109),
        h("Сицилия", "Sicilia", 191), h("Словения", "Slovenia", 493), h("Турция", "Turkey", 1130), h("Финляндия", "Finland", 1130),
        h("Франция: север", "France-North", 1740), h("Франция: юг", "France-South", 1950), h("Чехия", "Czech-Republic", 706),
        h("Швейцария", "Switzerland", 780), h("Швеция", "Sweden", 1330), h("Эстония", "Estonia", 117),
    )

    fun of(kind: MapKind) = if (kind == MapKind.PLAIN) plain else hiking
}
