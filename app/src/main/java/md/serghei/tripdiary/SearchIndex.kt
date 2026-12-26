package md.serghei.tripdiary

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.cos

/**
 * Search without a network. The country files with places (Mapsforge .poi) keep all their tags in one text field and take
 * seconds to look through, so after the download they are rewritten into a small base of our own: name, how it sounds, kind.
 */
object SearchIndex {
    const val EXT = ".find"
    private const val PAGE = 3000

    /** The search file that belongs to a map file with this name. */
    fun file(ctx: Context, kind: MapKind, map: String) = File(OfflineMaps.dir(ctx, kind), map.removeSuffix(".map") + EXT)

    fun files(ctx: Context): List<File> = MapKind.entries.flatMap { k ->
        OfflineMaps.dir(ctx, k).listFiles { f -> f.isFile && f.name.endsWith(EXT) }?.toList() ?: emptyList()
    }

    /** Builds [to] from the .poi file [from]. [step] gets 0..1 and may throw to stop the work. */
    fun build(from: File, to: File, step: (Float) -> Unit) {
        val tmp = File(to.path + ".tmp"); SQLiteDatabase.deleteDatabase(tmp)
        try {
            SQLiteDatabase.openDatabase(from.path, null, SQLiteDatabase.OPEN_READONLY).use { src ->
                SQLiteDatabase.openOrCreateDatabase(tmp, null).use { dst ->
                    dst.execSQL("CREATE TABLE p (kind TEXT, sub TEXT, name TEXT, ru TEXT, k TEXT, lat REAL, lon REAL, area TEXT, rank INTEGER)")
                    dst.beginTransaction()
                    try {
                        fill(src, dst, step)
                        dst.setTransactionSuccessful()
                    } finally { dst.endTransaction() }
                    dst.execSQL("CREATE INDEX p_kind ON p (kind, lat)")
                }
            }
            to.delete()
            if (!tmp.renameTo(to)) throw IOException("не удалось сохранить файл")
        } finally { SQLiteDatabase.deleteDatabase(tmp) }
    }

    private fun fill(src: SQLiteDatabase, dst: SQLiteDatabase, step: (Float) -> Unit) {
        // Newer files keep a box for every place instead of one point
        val cols = src.rawQuery("PRAGMA table_info(poi_index)", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(1)) } }
        val point = if ("lat" in cols) "i.lat, i.lon" else "(i.minLat + i.maxLat) / 2, (i.minLon + i.maxLon) / 2"
        val last = src.rawQuery("SELECT max(id) FROM poi_data", null).use { if (it.moveToFirst()) it.getLong(0) else 0L }
        val towns = ArrayList<Found>()
        fun put(f: Found) {
            dst.insert("p", null, ContentValues(9).apply {
                put("kind", f.kind.name); put("sub", f.sub); put("name", f.name); put("ru", f.ru); put("k", f.keys)
                put("lat", f.lat); put("lon", f.lon); put("area", f.area); put("rank", f.rank)
            })
        }
        var id = Long.MIN_VALUE
        while (true) {
            // By pages: a cursor over the whole table would start again from the first row for every window
            var n = 0
            src.rawQuery("SELECT d.id, d.data, $point FROM poi_data d JOIN poi_index i ON i.id = d.id WHERE d.id > $id ORDER BY d.id LIMIT $PAGE", null).use { c ->
                while (c.moveToNext()) {
                    n++; id = c.getLong(0)
                    val tags = HashMap<String, String>()
                    c.getString(1)?.split('\r')?.forEach { l -> val e = l.indexOf('='); if (e > 0) tags[l.substring(0, e)] = l.substring(e + 1) }
                    val f = SearchText.read(tags, c.getDouble(2), c.getDouble(3)) ?: continue
                    if (f.kind != FindKind.PLACE) put(f) else if (f.keys.isNotEmpty()) towns += f
                }
            }
            if (n == 0) break
            if (last > 0) step((id.toFloat() / last).coerceIn(0f, 1f))
        }
        SearchText.merge(towns).forEach { put(it) }
    }

    private fun Cursor.found() = Found(
        FindKind.entries.firstOrNull { it.name == getString(0) } ?: FindKind.OTHER,
        // Search files made before build 77 wrote hostels down as guest houses; most of them say it in the name
        getString(1).let { if (it == "Гостевой дом" && "hostel" in getString(2).lowercase()) "Хостел" else it }, getString(2), getString(3),
        getDouble(4), getDouble(5), getString(6), getInt(7), getString(8),
    )
    private const val FIELDS = "kind, sub, name, ru, lat, lon, area, rank, k"

    private fun <T> each(ctx: Context, block: (SQLiteDatabase) -> List<T>): List<T> = files(ctx).flatMap { f ->
        // A broken file must not spoil the search in the others
        runCatching { SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY).use(block) }.getOrDefault(emptyList())
    }

    /** Settlements and places whose name sounds like [text]; the best ones first. */
    fun byName(ctx: Context, text: String, lat: Double, lon: Double): List<Found> {
        val q = SearchText.key(text)
        if (q.length < 2) return emptyList()
        val order = "(lat - $lat) * (lat - $lat) + (lon - $lon) * (lon - $lon) * ${cos(Math.toRadians(lat)).let { it * it }}"
        val list = each(ctx) { db ->
            fun ask(where: String, sort: String, max: Int, vararg a: String) =
                db.rawQuery("SELECT $FIELDS FROM p WHERE $where ORDER BY $sort LIMIT $max", a).use { c -> buildList { while (c.moveToNext()) add(c.found()) } }
            // Two letters fit half of the map, so only beginnings are looked at then
            val like = if (q.length < 3) arrayOf("%|$q%") else arrayOf("%|$q%", "% $q%")
            val cond = like.joinToString(" OR ", "(", ")") { "k LIKE ?" }
            ask("kind = 'PLACE' AND k LIKE ?", order, 60, "%|$q|%") + ask("kind = 'PLACE' AND $cond", "rank DESC, $order", 200, *like) +
                ask("kind <> 'PLACE' AND $cond", order, 60, *like)
        }
        return tidy(ctx, SearchText.sort(q, list, lat, lon))
    }

    /** The nearest places of one kind, looking further and further around. */
    fun byKind(ctx: Context, kind: FindKind, lat: Double, lon: Double): List<Found> {
        var list = emptyList<Found>()
        for (km in intArrayOf(3, 12, 50, 200)) {
            val dy = km / 111.2; val dx = dy / cos(Math.toRadians(lat)).coerceAtLeast(0.1)
            list = each(ctx) { db ->
                db.rawQuery("SELECT $FIELDS FROM p WHERE kind = '${kind.name}' AND lat BETWEEN ${lat - dy} AND ${lat + dy} AND lon BETWEEN ${lon - dx} AND ${lon + dx}", null)
                    .use { c -> buildList { while (c.moveToNext()) add(c.found()) } }
            }.filter { SearchText.near(lat, lon, it.lat, it.lon) <= km * 1000 }
            if (list.size >= 15) break
        }
        return tidy(ctx, list.sortedBy { SearchText.near(lat, lon, it.lat, it.lon) })
    }

    /** Places of these kinds near a route. */
    fun along(ctx: Context, kinds: Set<FindKind>, line: Pois.Line): List<Found> {
        // A little wider than the distance asked for; what is too far is left out by the caller
        val y = line.radius / 100_000 + 0.01; val x = y / cos(Math.toRadians(line.lat.maxOf { Math.abs(it) })).coerceAtLeast(0.1)
        val box = "lat BETWEEN ${line.lat.min() - y} AND ${line.lat.max() + y} AND lon BETWEEN ${line.lon.min() - x} AND ${line.lon.max() + x}"
        val names = kinds.joinToString { "'${it.name}'" }
        return each(ctx) { db ->
            db.rawQuery("SELECT $FIELDS FROM p WHERE kind IN ($names) AND $box", null).use { c ->
                buildList { while (c.moveToNext()) if (line.near(c.getDouble(4), c.getDouble(5))) add(c.found()) }
            }
        }
    }

    /** Places of these kinds on a piece of the map. */
    fun inside(ctx: Context, kinds: Set<FindKind>, a: Area): List<Found> {
        val names = kinds.joinToString { "'${it.name}'" }
        return each(ctx) { db ->
            db.rawQuery("SELECT $FIELDS FROM p WHERE kind IN ($names) AND lat BETWEEN ${a.south} AND ${a.north} AND lon BETWEEN ${a.west} AND ${a.east}", null)
                .use { c -> buildList { while (c.moveToNext()) add(c.found()) } }
        }
    }

    /** The search files know the whole route: something is written down in them near each of its parts, every few kilometres. */
    fun covers(ctx: Context, line: Pois.Line): Boolean =
        covers(ctx, ((line.lat.indices step maxOf(10, line.lat.size / 150)) + line.lat.lastIndex).map { line.lat[it] to line.lon[it] })

    fun covers(ctx: Context, spots: List<Pair<Double, Double>>): Boolean {
        val dbs = files(ctx).mapNotNull { runCatching { SQLiteDatabase.openDatabase(it.path, null, SQLiteDatabase.OPEN_READONLY) }.getOrNull() }
        if (dbs.isEmpty()) return false
        val names = FindKind.entries.joinToString { "'${it.name}'" }
        try {
            return spots.all { (a, b) ->
                dbs.any { db ->
                    runCatching {
                        db.rawQuery("SELECT 1 FROM p WHERE kind IN ($names) AND lat BETWEEN ${a - 0.06} AND ${a + 0.06} AND lon BETWEEN ${b - 0.09} AND ${b + 0.09} LIMIT 1", null)
                            .use { it.moveToFirst() }
                    }.getOrDefault(false)
                }
            }
        } finally { dbs.forEach { it.close() } }
    }

    /** Leaves out what two country files both have, and tells for each place the settlement it is in or near to. */
    private fun tidy(ctx: Context, list: List<Found>): List<Found> {
        val out = ArrayList<Found>()
        for (f in list) {
            val limit = if (f.kind == FindKind.PLACE) 4000 else 60
            if (out.any { it.kind == f.kind && (it.keys == f.keys || f.kind == FindKind.PLACE && SearchText.key(it.name) == SearchText.key(f.name)) &&
                    SearchText.near(it.lat, it.lon, f.lat, f.lon) < limit }) continue
            out += f
            if (out.size >= 60) break
        }
        if (out.none { it.area.isEmpty() }) return out
        val dbs = files(ctx).mapNotNull { runCatching { SQLiteDatabase.openDatabase(it.path, null, SQLiteDatabase.OPEN_READONLY) }.getOrNull() }
        try {
            return out.map { f -> if (f.area.isNotEmpty() || f.rank == 5) f else Found(f.kind, f.sub, f.name, f.ru, f.lat, f.lon, around(dbs, f), f.rank, f.keys) }
        } finally { dbs.forEach { it.close() } }
    }

    private fun around(dbs: List<SQLiteDatabase>, f: Found): String {
        // A village is told by the town near it, a shop by its village
        val town = f.kind == FindKind.PLACE
        val km = if (town) 40 else 10
        val dy = km / 111.2; val dx = dy / cos(Math.toRadians(f.lat)).coerceAtLeast(0.1)
        var best = ""; var dist = km * 1000.0
        for (db in dbs) runCatching {
            db.rawQuery("SELECT name, lat, lon, rank FROM p WHERE kind = 'PLACE' AND lat BETWEEN ${f.lat - dy} AND ${f.lat + dy} AND lon BETWEEN ${f.lon - dx} AND ${f.lon + dx} AND rank >= ${if (town) 4 else 2}", null).use { c ->
                while (c.moveToNext()) {
                    // The middle of a town may be further from its own shop than the next village is
                    val d = SearchText.near(f.lat, f.lon, c.getDouble(1), c.getDouble(2)) / (if (town) 1 else when (c.getInt(3)) { 5 -> 4; 4 -> 2; else -> 1 })
                    if (d < dist && !(town && c.getString(0) == f.name)) { dist = d; best = c.getString(0) }
                }
            }
        }
        return best
    }
}

/** Search over the internet, only when the user asks for it: names from Nominatim, kinds from Overpass. */
object SearchOnline {
    private fun ask(url: String, body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 45_000
            c.setRequestProperty("User-Agent", "Rucksaga-trip-diary")
            if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(body.toByteArray()) } }
            if (c.responseCode != 200) throw IOException("ответ сервера ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    /** Where to look first is told only roughly, to a whole degree: the server need not know where the user is. */
    fun byName(text: String, lat: Double, lon: Double): List<Found> {
        val y = Math.round(lat); val x = Math.round(lon)
        val a = JSONArray(ask("https://nominatim.openstreetmap.org/search?format=jsonv2&limit=20&addressdetails=1&namedetails=1&extratags=1" +
            "&accept-language=${Lang.locale.language}&viewbox=${x - 4},${y + 3},${x + 4},${y - 3}&q=" + URLEncoder.encode(text.trim(), "UTF-8")))
        return (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val la = o.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
            val lo = o.optString("lon").toDoubleOrNull() ?: return@mapNotNull null
            val names = o.optJSONObject("namedetails") ?: JSONObject()
            val tags = HashMap<String, String>()
            names.keys().forEach { tags[it] = names.optString(it) }
            tags[o.optString("category")] = o.optString("type")
            // A settlement drawn as a boundary says what it is in another field
            if (o.optString("category") == "boundary") tags["place"] = o.optString("addresstype")
            if (tags["name"].isNullOrBlank()) tags["name"] = o.optString("name")
            val adr = o.optJSONObject("address")
            val area = adr?.optString("county").orEmpty().ifEmpty { adr?.optString("state").orEmpty() }.ifEmpty { adr?.optString("country").orEmpty() }
            val f = SearchText.read(tags, la, lo)
            val name = tags["name"].orEmpty().ifEmpty { o.optString("display_name").substringBefore(',') }
            Found(f?.kind ?: FindKind.OTHER, f?.sub ?: "Место", name, tags["name:ru"].orEmpty(), la, lo, area, f?.rank ?: 0, f?.keys.orEmpty())
        }.distinctBy { Triple(it.name, it.sub, it.area) }.let { SearchText.sort(SearchText.key(text), it, lat, lon) }
    }

    /** The main server is often too busy to answer; the second one has the same data. Then the main one is asked once more. */
    fun overpass(q: String): String {
        val body = "data=" + URLEncoder.encode(q, "UTF-8")
        val main = "https://overpass-api.de/api/interpreter"
        var why: IOException? = null
        for ((n, url) in listOf(main, "https://overpass.private.coffee/api/interpreter", main).withIndex()) {
            if (n == 2) Thread.sleep(5000)
            try { return ask(url, body) } catch (e: IOException) {
                android.util.Log.w("Overpass", "$url: $e")
                // Without a network there is nothing to wait for; the name of the second server alone may be unknown
                if (n == 0 && e is java.net.UnknownHostException) throw e
                if (why == null) why = e
            }
        }
        throw why!!
    }

    /** One object of an Overpass answer. */
    fun read(e: JSONObject): Found? {
        val at = e.optJSONObject("center") ?: e
        val o = e.optJSONObject("tags") ?: return null
        val tags = HashMap<String, String>(); o.keys().forEach { tags[it] = o.optString(it) }
        val f = SearchText.read(tags, at.optDouble("lat"), at.optDouble("lon")) ?: return null
        return Found(f.kind, f.sub, f.name, f.ru, f.lat, f.lon, tags["addr:city"].orEmpty(), 0, f.keys)
    }

    /** Places of one kind within [km] kilometres. */
    fun byKind(kind: FindKind, lat: Double, lon: Double, km: Int = 30): List<Found> {
        val around = "(around:${km * 1000},%.4f,%.4f)".format(Locale.US, lat, lon)
        val q = "[out:json][timeout:40];(" + kind.osm.joinToString("") { "nwr$around$it;" } + ");out center 300;"
        val els = JSONObject(overpass(q)).getJSONArray("elements")
        return (0 until els.length()).mapNotNull { i -> read(els.getJSONObject(i))?.takeIf { it.kind == kind } }.sortedBy { SearchText.near(lat, lon, it.lat, it.lon) }.take(60)
    }
}
