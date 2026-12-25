package md.serghei.tripdiary

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.io.Writer
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Reads tracks, routes and waypoints from GPX files (OsmAnd, Strava, Komoot…). */
object Gpx {

    class Result(val name: String?, val points: TrackPoints, val waypoints: List<Entry>)

    fun parse(input: InputStream): Result {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        val lat = ArrayList<Double>(); val lon = ArrayList<Double>()
        val ele = ArrayList<Double>(); val time = ArrayList<Long>(); val seg = ArrayList<Int>()
        val wpts = ArrayList<Entry>()
        var name: String? = null
        var segNo = -1

        // State of the element we are inside of
        var inPoint: String? = null   // "trkpt", "rtept" or "wpt"
        var pLat = 0.0; var pLon = 0.0; var pEle = 0.0; var pTime = 0L
        var wName = ""; var wDesc = ""; var wType = ""; var wSym = ""
        val stack = ArrayList<String>()

        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    stack += tag
                    when (tag) {
                        "trkseg", "rte" -> segNo++
                        "trkpt", "rtept", "wpt" -> {
                            inPoint = tag
                            pLat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: 0.0
                            pLon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: 0.0
                            pEle = 0.0; pTime = 0L
                            wName = ""; wDesc = ""; wType = ""; wSym = ""
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty() && stack.isNotEmpty()) {
                        val tag = stack.last()
                        val parent = stack.getOrNull(stack.size - 2)
                        if (inPoint != null && parent == inPoint) {
                            when (tag) {
                                "ele" -> pEle = text.toDoubleOrNull() ?: 0.0
                                "time" -> pTime = parseTime(text)
                                "name" -> wName = text
                                "desc", "cmt" -> if (wDesc.isEmpty()) wDesc = text
                                "type" -> wType = text
                                "sym" -> wSym = text
                            }
                        } else if (tag == "name" && name == null && (parent == "trk" || parent == "metadata" || parent == "rte")) {
                            name = text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.substringAfter(':')
                    if (tag == inPoint) {
                        if (tag == "wpt") {
                            val type = classify("$wName $wDesc $wType $wSym")
                            wpts += Entry(
                                time = if (pTime > 0) pTime else 0L,
                                lat = pLat, lon = pLon,
                                type = type,
                                sub = wType,
                                title = wName.ifBlank { type.label },
                                note = wDesc,
                                imported = true,
                            )
                        } else {
                            lat += pLat; lon += pLon; ele += pEle; time += pTime
                            seg += maxOf(segNo, 0)
                        }
                        inPoint = null
                    }
                    if (stack.isNotEmpty()) stack.removeAt(stack.size - 1)
                }
            }
            ev = parser.next()
        }
        val pts = TrackPoints(
            lat.toDoubleArray(), lon.toDoubleArray(), ele.toDoubleArray(),
            time.toLongArray(), seg.toIntArray()
        )
        return Result(name, pts, wpts)
    }

    private fun parseTime(s: String): Long =
        runCatching { Instant.parse(s).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }
            .recoverCatching { LocalDateTime.parse(s).toInstant(ZoneOffset.UTC).toEpochMilli() }
            .getOrDefault(0L)

    private val keywords = listOf(
        EntryType.SPRING to listOf("родник", "источник", "izvor", "spring", "water", "вода", "fountain",
            "fântân", "fantan", "fîntîn", "cișmea", "cismea", "drinking", "колонк", "колодец"),
        EntryType.CAMP to listOf("camp", "кемп", "ночлег", "ночёв", "ночев", "tent", "палат", "cazare",
            "hotel", "отель", "гостиниц", "pension", "pensiune", "guest", "hostel", "bivouac", "shelter", "cabana"),
        EntryType.SHOP to listOf("shop", "магазин", "magazin", "market", "cafe", "кафе", "restaurant",
            "ресторан", "food", "supermarket", "alimentar", "benzin", "fuel", "заправ"),
        EntryType.DANGER to listOf("danger", "опасн", "pericol", "dog", "собак", "câini", "caini", "warning"),
    )

    fun classify(text: String): EntryType {
        val t = text.lowercase()
        for ((type, words) in keywords) if (words.any { it in t }) return type
        return EntryType.POI
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")

    /** Writes diary markers as GPX waypoints, e.g. to load them into OsmAnd. */
    fun writeWaypoints(entries: List<Entry>, out: Writer) {
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.write("<gpx version=\"1.1\" creator=\"Rucksaga\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (e in entries) {
            if (!e.hasLocation) continue
            out.write("  <wpt lat=\"${e.lat}\" lon=\"${e.lon}\">\n")
            if (e.time > 0) out.write("    <time>${Instant.ofEpochMilli(e.time)}</time>\n")
            out.write("    <name>${esc(e.type.emoji + " " + e.displayTitle())}</name>\n")
            val desc = buildList {
                if (e.sub.isNotBlank() && e.sub != e.title) add(e.sub)
                e.kcalText()?.let { add("$it ккал") }
                e.waterMl?.let { add("$it мл воды") }
                if (e.place.isNotBlank()) add(e.place)
                if (e.note.isNotBlank()) add(e.note)
            }.joinToString(" · ")
            if (desc.isNotEmpty()) out.write("    <desc>${esc(desc)}</desc>\n")
            out.write("    <type>${esc(e.type.label)}</type>\n")
            out.write("  </wpt>\n")
        }
        out.write("</gpx>\n")
    }
}
