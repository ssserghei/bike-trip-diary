package md.serghei.tripdiary

import android.content.Context
import org.json.JSONObject
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile
import java.util.Locale
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * What can be laid out along a route, each kind chosen, hidden and removed on its own. [subs] are the kinds of places as
 * the search knows them ([SearchText]); they are kept in the diary with the place, so places found by older builds fall
 * into the same groups.
 */
enum class PlaceKind(val emoji: String, val title: String, val color: Int, val type: EntryType, val find: FindKind, val subs: List<String>) {
    WATER("🚰", "Вода", EntryType.SPRING.color, EntryType.SPRING, FindKind.WATER, listOf("Колонка", "Родник", "Колодец")),
    FOOD("🛒", "Продукты", EntryType.SHOP.color, EntryType.SHOP, FindKind.SHOP, listOf("Магазин", "Рынок")),
    CAFE("☕", "Кафе", 0xFF8D6E63.toInt(), EntryType.SHOP, FindKind.CAFE, listOf("Кафе / ресторан")),
    BIKE("🔧", "Веломагазины и ремонт", 0xFFD84315.toInt(), EntryType.POI, FindKind.BIKE, listOf("Веломагазин", "Стойка для ремонта велосипеда")),
    GEAR("🧰", "Инструменты и снаряжение", 0xFF546E7A.toInt(), EntryType.POI, FindKind.GEAR, listOf("Снаряжение и спорт", "Инструменты и хозтовары")),
    CAMP("⛺", "Кемпинги", EntryType.CAMP.color, EntryType.CAMP, FindKind.SLEEP, listOf("Кемпинг")),
    HUT("🛖", "Приюты", 0xFF827717.toInt(), EntryType.CAMP, FindKind.SLEEP, listOf("Приют в горах")),
    HOTEL("🛏", "Отели", 0xFF3949AB.toInt(), EntryType.CAMP, FindKind.SLEEP, listOf("Отель")),
    HOSTEL("🛌", "Хостелы", 0xFF0277BD.toInt(), EntryType.CAMP, FindKind.SLEEP, listOf("Хостел")),
    GUEST("🏡", "Гостевые дома", 0xFF5E35B1.toInt(), EntryType.CAMP, FindKind.SLEEP, listOf("Гостевой дом")),
    PHARMACY("💊", "Аптеки", 0xFF00897B.toInt(), EntryType.POI, FindKind.PHARMACY, listOf("Аптека")),
    DOCTOR("🏥", "Больницы", 0xFFC2185B.toInt(), EntryType.POI, FindKind.DOCTOR, listOf("Больница")),
    ATM("🏧", "Банкоматы", 0xFF00695C.toInt(), EntryType.POI, FindKind.ATM, listOf("Банкомат", "Банк")),
    FUEL("⛽", "Заправки", 0xFF6D4C41.toInt(), EntryType.SHOP, FindKind.FUEL, listOf("Заправка")),
    TRAIN("🚉", "Вокзалы", 0xFF283593.toInt(), EntryType.POI, FindKind.TRAIN, listOf("Станция", "Автовокзал")),
    SIGHT("🏰", "Что посмотреть", 0xFF7B1FA2.toInt(), EntryType.POI, FindKind.SIGHT,
        listOf("Монастырь", "Крепость, замок", "Музей", "Вид", "Достопримечательность"));

    /** The key under which this kind is hidden. */
    val key get() = "place:$name"

    companion object {
        private val bySub = entries.flatMap { k -> k.subs.map { it to k } }.toMap()

        /** «отель» typed by hand means hotels, not every place to sleep. */
        fun typed(q: String): PlaceKind? = SearchText.key(q).takeIf { it.length >= 4 }?.let { k ->
            words.entries.firstOrNull { (_, w) -> w.split(' ').any { x -> val y = SearchText.key(x); y.startsWith(k) || k.startsWith(y) } }?.key
        }
        private val words = mapOf(
            HOTEL to """отель гостиниц мотель hotel motel""", HOSTEL to """хостел hostel""", CAMP to """кемпинг camping""",
            HUT to """приют cabana refugiu""", GUEST to """пансион гостевой pensiune guest""",
        )

        fun ofSub(sub: String): PlaceKind? = bySub[sub]

        /** The kind of a point that came with a route; null for the diary's own entries and for points that say nothing. */
        fun of(e: Entry): PlaceKind? = if (!e.imported) null else bySub[e.sub] ?: when (e.type) {
            EntryType.SPRING -> WATER
            EntryType.SHOP -> FOOD
            EntryType.CAMP -> CAMP
            else -> null
        }
    }
}

/** Points of a route file that belong to no kind. */
const val GPX_KEY = "gpx"

/** The kind of a place, also for an own mark set by hand («Родник», «Магазин», «Ночлег»). */
fun Entry.placeKind(): PlaceKind? = if (imported) PlaceKind.of(this) else when (type) {
    EntryType.SPRING -> PlaceKind.WATER
    EntryType.SHOP, EntryType.CAMP -> PlaceKind.ofSub(sub) ?: if (type == EntryType.SHOP) PlaceKind.FOOD else PlaceKind.CAMP
    else -> null
}

/** Points of a route are on the map while the route is; places found on the screen belong to no route. */
fun Entry.onMap(routes: Set<Long>) = !imported || trackId == null || trackId in routes

/** A place found on the map, as a name that stays the same when it is found again. */
fun placeId(sub: String, lat: Double, lon: Double) = "${PlaceKind.ofSub(sub)?.name} ${Math.round(lat * 10_000)} ${Math.round(lon * 10_000)}"

/** Under which name an entry is shown or hidden: the kind of an imported place, or the type of an own entry. */
fun Entry.showKey(): String = if (imported) PlaceKind.of(this)?.key ?: GPX_KEY else "own:${type.name}"
val Entry.markEmoji: String get() = PlaceKind.of(this)?.emoji ?: type.emoji
val Entry.markColor: Int get() = PlaceKind.of(this)?.color ?: type.color
val Entry.fromOsm: Boolean get() = imported && place == Pois.MARK

/** Two routes along one road both bring the same shop; it is shown once. */
fun List<Entry>.placesOnce(): List<Entry> {
    val seen = HashSet<String>()
    return filter { e -> !e.fromOsm || !e.hasLocation || seen.add("${e.sub} ${Math.round(e.lat!! * 10_000)} ${Math.round(e.lon!! * 10_000)}") }
}

/**
 * Places along a route, from OpenStreetMap. The search file of a country knows all the kinds and needs no network; where
 * there is none, the Overpass API is asked, and without a network the drawn offline map, which knows only a part of them.
 * Found places are kept in the diary's database as imported points of the route, so afterwards they work offline on the
 * map and in «Впереди».
 */
object Pois {
    const val MARK = "OSM"

    /** What to tell when nothing answered. */
    fun why(e: Throwable) = if (e is java.net.UnknownHostException || e is java.net.ConnectException) "Не нашёл: нет файла поиска для этих мест и нет интернета"
        else "Сервер карт сейчас занят и не ответил. Попробуй ещё раз через минуту"

    /** [part]: neither the search file nor the network was there, so some kinds may be missing. */
    class Result(val list: List<Found>, val source: String, val part: Boolean, val cut: Boolean = false)

    /** The route as points no further than [step] metres apart, and the squares of the map that lie within [radius] of it. */
    class Line(p: TrackPoints, val radius: Double, step: Double = 500.0) {
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>()
        private val cells = HashSet<Long>()
        private val dy = maxOf(radius, 500.0) * 1.05 / 110_540
        private val dx = dy / cos(Math.toRadians(p.lat.average())).coerceAtLeast(0.1)

        init {
            for (i in 0 until p.size) {
                if (i == 0) { add(p.lat[0], p.lon[0]); continue }
                val far = Geo.dist(lat.last(), lon.last(), p.lat[i], p.lon[i])
                if (far < step && i < p.size - 1) continue
                val a = lat.last(); val b = lon.last(); val n = ceil(far / step).toInt().coerceIn(1, 100_000)
                for (k in 1..n) add(a + (p.lat[i] - a) * k / n, b + (p.lon[i] - b) * k / n)
            }
        }

        private fun cell(y: Int, x: Int) = y.toLong() shl 32 or (x.toLong() and 0xFFFFFFFFL)
        private fun add(a: Double, b: Double) {
            lat += a; lon += b
            // The middle of a step may be half a step nearer to a place than its ends: two squares around are enough
            val y = floor(a / dy).toInt(); val x = floor(b / dx).toInt()
            for (i in -2..2) for (j in -2..2) cells += cell(y + i, x + j)
        }

        /** A quick look that lets through everything near the route and a little more. */
        fun near(a: Double, b: Double) = cell(floor(a / dy).toInt(), floor(b / dx).toInt()) in cells
    }

    /** Bicycle shops are few (about 300 in all of Romania), so they are looked for further away, up to [bikes] metres. */
    fun find(ctx: Context, p: TrackPoints, kinds: Set<PlaceKind>, radius: Double, bikes: Double): Result {
        val all = listOfNotNull(
            (kinds - PlaceKind.BIKE).takeIf { it.isNotEmpty() }?.let { find(ctx, p, it, radius) },
            if (PlaceKind.BIKE in kinds) find(ctx, p, setOf(PlaceKind.BIKE), bikes) else null,
        )
        return Result(all.flatMap { it.list }, all.map { it.source }.distinct().joinToString(", ") { Lang.tr(it) }, all.any { it.part })
    }

    private fun find(ctx: Context, p: TrackPoints, kinds: Set<PlaceKind>, radius: Double): Result {
        if (p.size < 2) return Result(emptyList(), "", false)
        val line = Line(p, radius, (radius / 10).coerceIn(500.0, 2000.0))
        val finds = kinds.map { it.find }.toSet()
        val known = SearchIndex.along(ctx, finds, line)
        val r = if (SearchIndex.covers(ctx, line)) Result(known, "поиск на телефоне", false)
        else runCatching { Result(online(line, finds) + known, "интернет", false) }.getOrElse { e ->
            val drawn = offline(ctx, line)
            if (drawn == null && known.isEmpty()) throw e
            Result(known + drawn.orEmpty(), "офлайн-карта", true)
        }
        val idx = Geo.RouteIndex(p)
        val out = ArrayList<Found>()
        for (f in r.list) {
            val kind = PlaceKind.ofSub(f.sub)
            if (kind == null || kind !in kinds || !line.near(f.lat, f.lon)) continue
            if ((idx.project(f.lat, f.lon)?.offset ?: continue) > radius) continue
            if (out.none { same(it.sub, it.lat, it.lon, f) }) out += f
        }
        return Result(out, r.source, r.part)
    }

    /** Places on a piece of the map, the nearest to its middle first. With [quiet] only the search files are asked; null = they do not know this area. */
    fun findIn(ctx: Context, a: Area, kinds: Set<PlaceKind>, quiet: Boolean): Result? {
        val finds = kinds.map { it.find }.toSet()
        val known = SearchIndex.inside(ctx, finds, a)
        // The middle and the points halfway to the corners
        val spots = listOf(0.5 to 0.5, 0.25 to 0.25, 0.25 to 0.75, 0.75 to 0.25, 0.75 to 0.75)
            .map { (y, x) -> a.south + (a.north - a.south) * y to a.west + (a.east - a.west) * x }
        val r = if (SearchIndex.covers(ctx, spots)) Result(known, "поиск на телефоне", false)
        else if (quiet) return null
        else runCatching {
            val box = "(%.4f,%.4f,%.4f,%.4f)".format(Locale.US, a.south, a.west, a.north, a.east)
            Result(ask(finds.flatMap { it.osm }.joinToString("") { "nwr$box$it;" }) + known, "интернет", false)
        }.getOrElse { e ->
            val drawn = drawn(ctx) { files -> read(files, tilesOf(a)) }
            if (drawn == null && known.isEmpty()) throw e
            Result(known + drawn.orEmpty(), "офлайн-карта", true)
        }
        val out = ArrayList<Found>()
        for (f in r.list.filter { PlaceKind.ofSub(it.sub) in kinds && it.lat in a.south..a.north && it.lon in a.west..a.east }
            .sortedBy { SearchText.near(a.lat, a.lon, it.lat, it.lon) }) {
            if (out.none { same(it.sub, it.lat, it.lon, f) }) out += f
            if (out.size >= MOST) break
        }
        return Result(out, r.source, r.part, out.size >= MOST)
    }

    /** More places than this on one screen help nobody. */
    const val MOST = 300

    private fun tilesOf(a: Area): Set<Long> {
        val tiles = HashSet<Long>()
        for (x in tileX(a.west, 14)..tileX(a.east, 14)) for (y in tileY(a.north, 14)..tileY(a.south, 14)) {
            if (tiles.size > 1500) return tiles
            tiles += x.toLong() shl 32 or y.toLong()
        }
        return tiles
    }

    /** One place told twice: by two files, or once as a point and once as a house. */
    fun same(sub: String, lat: Double, lon: Double, f: Found) =
        Math.abs(lat - f.lat) < 0.001 && PlaceKind.ofSub(sub) == PlaceKind.ofSub(f.sub) && Geo.dist(lat, lon, f.lat, f.lon) < 40

    private fun tileX(lon: Double, z: Int) = floor((lon + 180) / 360 * (1 shl z)).toInt()
    private fun tileY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat)
        return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl z)).toInt()
    }

    /** Reads the offline map files: zoom-14 tiles around the route, with everything visible down to zoom 17. */
    private fun offline(ctx: Context, line: Line): List<Found>? {
        val tiles = HashSet<Long>()
        // Drawn tiles are slow to read, so not further than 5 km here
        for (i in line.lat.indices) {
            val dy = minOf(line.radius, 5000.0) / 110_540; val dx = dy / cos(Math.toRadians(line.lat[i])).coerceAtLeast(0.1)
            for (x in tileX(line.lon[i] - dx, 14)..tileX(line.lon[i] + dx, 14))
                for (y in tileY(line.lat[i] + dy, 14)..tileY(line.lat[i] - dy, 14)) tiles += x.toLong() shl 32 or y.toLong()
        }
        return drawn(ctx) { read(it, tiles) }
    }

    /** Hiking maps come first: they also know wells and village shops, which the plain ones leave out. */
    private fun drawn(ctx: Context, read: (List<java.io.File>) -> List<Found>?) =
        read(OfflineMaps.files(ctx, MapKind.HIKING)) ?: read(OfflineMaps.files(ctx, MapKind.PLAIN))

    private fun read(files: List<java.io.File>, tiles: Set<Long>): List<Found>? {
        if (files.isEmpty()) return null
        val out = ArrayList<Found>()
        var covered = false
        for (f in files) {
            val map = runCatching { MapFile(f) }.getOrNull() ?: continue
            try {
                for (t in tiles) {
                    val x = (t shr 32).toInt(); val y = (t and 0xFFFFFFFFL).toInt()
                    val a = Tile(x * 8, y * 8, 17.toByte(), 256)
                    if (!map.supportsTile(a)) continue
                    covered = true
                    val res = runCatching { map.readPoiData(a, Tile(x * 8 + 7, y * 8 + 7, 17.toByte(), 256)) }.getOrNull() ?: continue
                    for (poi in res.pointOfInterests)
                        SearchText.read(poi.tags.associate { it.key to it.value }, poi.position.latitude, poi.position.longitude)?.let { out += it }
                }
            } finally { runCatching { map.close() } }
        }
        return if (covered) out else null
    }

    /** Asks the Overpass API, a long route by pieces: one question about all of it is refused as too heavy. */
    private fun online(line: Line, kinds: Set<FindKind>): List<Found> {
        val out = ArrayList<Found>()
        val piece = 200
        for (from in 0 until line.lat.size step piece) {
            // Pieces share a point, so that nothing falls between them
            val pts = (from..minOf(from + piece, line.lat.size - 1)).joinToString(",") { "%.4f,%.4f".format(Locale.US, line.lat[it], line.lon[it]) }
            // Between two points the route may bend away a little; what is too far is left out later
            val a = "(around:${(line.radius + 500).toInt()},$pts)"
            out += ask(kinds.flatMap { it.osm }.joinToString("") { "nwr$a$it;" })
        }
        return out
    }

    private fun ask(what: String): List<Found> {
        val els = JSONObject(SearchOnline.overpass("[out:json][timeout:60];($what);out center 4000;")).getJSONArray("elements")
        return (0 until els.length()).mapNotNull { SearchOnline.read(els.getJSONObject(it)) }
    }
}
