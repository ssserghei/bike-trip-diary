package md.serghei.tripdiary

import android.content.Context
import org.json.JSONObject
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Water, shops and places to sleep along a route, from OpenStreetMap.
 * Without a network they are read from the downloaded offline map (Mapsforge file);
 * with a network and no offline map, from the Overpass API. Found places are kept in the diary's database
 * as imported points of the route, so afterwards they work offline on the map and in «Впереди».
 */
object Pois {
    const val MARK = "OSM"
    const val RADIUS = 2000.0

    class Poi(val lat: Double, val lon: Double, val type: EntryType, val sub: String, val name: String)

    private val shops = setOf("supermarket", "convenience", "bakery", "greengrocer", "general", "kiosk", "butcher", "farm")

    fun classify(tag: (String) -> String?): Pair<EntryType, String>? {
        val amenity = tag("amenity"); val shop = tag("shop"); val tourism = tag("tourism")
        return when {
            amenity == "drinking_water" || amenity == "water_point" -> EntryType.SPRING to "Колонка"
            tag("natural") == "spring" -> EntryType.SPRING to "Родник"
            tag("man_made") == "water_well" -> EntryType.SPRING to "Колодец"
            shop != null && shop in shops -> EntryType.SHOP to "Магазин"
            amenity == "marketplace" -> EntryType.SHOP to "Рынок"
            amenity == "cafe" || amenity == "restaurant" || amenity == "fast_food" -> EntryType.SHOP to "Кафе / ресторан"
            amenity == "fuel" -> EntryType.SHOP to "Заправка"
            tourism == "camp_site" -> EntryType.CAMP to "Кемпинг"
            tourism == "guest_house" || tourism == "hostel" -> EntryType.CAMP to "Гостевой дом"
            tourism == "hotel" || tourism == "motel" -> EntryType.CAMP to "Отель"
            else -> null
        }
    }

    private fun tileX(lon: Double, z: Int) = floor((lon + 180) / 360 * (1 shl z)).toInt()
    private fun tileY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat)
        return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl z)).toInt()
    }

    /** Reads the offline map files: zoom-14 tiles around the route, with everything visible down to zoom 17. */
    fun offline(ctx: Context, p: TrackPoints): List<Poi>? {
        if (p.size < 2) return null
        // Hiking maps come first: they also know wells and village shops, which the plain ones leave out
        return read(OfflineMaps.files(ctx, MapKind.HIKING), p) ?: read(OfflineMaps.files(ctx, MapKind.PLAIN), p)
    }

    private fun read(files: List<java.io.File>, p: TrackPoints): List<Poi>? {
        if (files.isEmpty()) return null
        val tiles = HashSet<Long>()
        var i = 0
        while (i < p.size) {
            val x = tileX(p.lon[i], 14); val y = tileY(p.lat[i], 14)
            for (dx in -1..1) for (dy in -1..1) tiles += (x + dx).toLong() shl 32 or (y + dy).toLong()
            i += maxOf(1, p.size / 4000)
        }
        val out = ArrayList<Poi>()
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
                    for (poi in res.pointOfInterests) {
                        val tags = poi.tags.associate { it.key to it.value }
                        val (type, sub) = classify { tags[it] } ?: continue
                        out += Poi(poi.position.latitude, poi.position.longitude, type, sub, tags["name"] ?: "")
                    }
                }
            } finally { runCatching { map.close() } }
        }
        return if (covered) out else null
    }

    /** Asks the Overpass API for the same things within [RADIUS] of the route. Needs internet. */
    fun online(p: TrackPoints): List<Poi> {
        val step = maxOf(1, p.size / 150)
        val line = (0 until p.size step step).joinToString(",") { "%.4f,%.4f".format(java.util.Locale.US, p.lat[it], p.lon[it]) }
        val a = "(around:${RADIUS.toInt()},$line)"
        val q = "[out:json][timeout:60];(" +
            "node$a[amenity~\"^(drinking_water|water_point|marketplace|cafe|restaurant|fast_food|fuel)$\"];" +
            "node$a[natural=spring];node$a[man_made=water_well];" +
            "node$a[shop~\"^(${shops.joinToString("|")})$\"];" +
            "node$a[tourism~\"^(camp_site|guest_house|hostel|hotel|motel)$\"];);out body 3000;"
        val c = URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 90000
        c.setRequestProperty("User-Agent", "Rucksaga-trip-diary")
        c.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
        if (c.responseCode != 200) throw java.io.IOException("Overpass: HTTP ${c.responseCode}")
        val els = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("elements")
        val out = ArrayList<Poi>()
        for (k in 0 until els.length()) {
            val e = els.getJSONObject(k)
            val tags = e.optJSONObject("tags") ?: continue
            val (type, sub) = classify { tags.optString(it).ifEmpty { null } } ?: continue
            out += Poi(e.getDouble("lat"), e.getDouble("lon"), type, sub, tags.optString("name"))
        }
        return out
    }
}
