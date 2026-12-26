package md.serghei.tripdiary

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Publishes the trip to a public GitHub repository served by GitHub Pages, so that
 * friends can follow it at https://<owner>.github.io/<repo>/. The page itself
 * (index.html) lives in that repository; the app only uploads data.json and photos.
 */
object Publisher {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("publish", Context.MODE_PRIVATE)

    class Settings(val repo: String, val token: String, val enabled: Boolean, val delayMin: Int)

    fun settings(ctx: Context) = prefs(ctx).let {
        Settings(
            it.getString("repo", "ssserghei/velo-live") ?: "",
            it.getString("token", "") ?: "",
            it.getBoolean("enabled", false),
            it.getInt("delay", 60),
        )
    }

    fun save(ctx: Context, s: Settings) {
        prefs(ctx).edit().putString("repo", s.repo.trim()).putString("token", s.token.trim())
            .putBoolean("enabled", s.enabled).putInt("delay", s.delayMin).apply()
    }

    // ---------- privacy ----------

    /** Home zone: nothing inside it is published (track points, markers, photos). */
    class Privacy(val lat: Double?, val lon: Double?, val radiusM: Int, val onlyNearTrack: Boolean)

    fun privacy(ctx: Context) = prefs(ctx).let {
        Privacy(
            if (it.contains("homeLat")) it.getFloat("homeLat", 0f).toDouble() else null,
            if (it.contains("homeLon")) it.getFloat("homeLon", 0f).toDouble() else null,
            it.getInt("homeR", 1000), it.getBoolean("nearTrack", true),
        )
    }

    fun savePrivacy(ctx: Context, p: Privacy) {
        prefs(ctx).edit().apply {
            if (p.lat != null && p.lon != null) putFloat("homeLat", p.lat.toFloat()).putFloat("homeLon", p.lon.toFloat())
            else remove("homeLat").remove("homeLon")
            putInt("homeR", p.radiusM).putBoolean("nearTrack", p.onlyNearTrack)
        }.apply()
    }

    /** Is this place inside the home zone? The zone is one for everything: the page, the party, things on the ground. */
    fun inHome(ctx: Context, lat: Double, lon: Double) = privacy(ctx).hides(lat, lon)

    private fun Privacy.hides(lat: Double, lon: Double) =
        this.lat != null && this.lon != null && Geo.dist(this.lat, this.lon, lat, lon) < radiusM

    fun pageUrl(repo: String): String {
        val (owner, name) = repo.split("/").let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
        return "https://${owner.lowercase()}.github.io/$name/"
    }

    fun status(ctx: Context): String {
        val p = prefs(ctx)
        val ok = p.getLong("lastOk", 0L)
        val err = p.getString("lastError", null)
        return buildString {
            append(if (ok > 0) "Последняя публикация: ${Fmt.dateTime(ok)}" else "Ещё не публиковалось")
            if (err != null) append("\nОшибка: $err")
        }
    }

    /**
     * Builds data.json and uploads it with new photos. Runs on a background thread. One at a time: two
     * uploads of the same file at once are refused by GitHub.
     */
    @Synchronized fun publish(ctx: Context): String {
        val s = settings(ctx)
        if (s.token.isBlank() || !s.repo.contains('/')) return "Не заданы репозиторий и токен"
        return try {
            val db = Db.get(ctx)
            val priv = privacy(ctx)
            val cutoff = System.currentTimeMillis() - s.delayMin * 60_000L
            val entries = db.entries().filter { !it.imported && it.time <= cutoff }
                // An animal met at home would tell about the home: such a meeting stays on the phone altogether
                .filter { it.type != EntryType.BEAST || it.lat == null || it.lon == null || !priv.hides(it.lat, it.lon) }
            val tracks = db.tracks().filter { it.visible }
            // Published track points, to know which markers lie on the route
            val near = ArrayList<DoubleArray>()
            for (t in tracks) {
                if (t.kind != TrackKind.DONE) continue
                val p = db.points(t.id)
                var k = 0
                while (k < p.size) {
                    if (p.time[k] <= cutoff && !priv.hides(p.lat[k], p.lon[k])) near += doubleArrayOf(p.lat[k], p.lon[k])
                    k += 5
                }
            }
            /** May this place be shown? Not in the home zone, and (if asked) close to a published track. */
            fun showPlace(lat: Double?, lon: Double?): Boolean {
                if (lat == null || lon == null) return false
                if (priv.hides(lat, lon)) return false
                if (!priv.onlyNearTrack) return true
                return near.any { Geo.dist(it[0], it[1], lat, lon) < 300 }
            }

            val uploaded = prefs(ctx).getStringSet("photos", emptySet())!!.toMutableSet()
            var newPhotos = 0
            for (e in entries) for (path in e.photos) {
                if (!showPlace(e.lat, e.lon)) continue // a photo can show where you live
                val f = File(path)
                if (!f.exists() || f.name in uploaded) continue
                if (newPhotos >= 15) break // the rest goes with the next run
                put(s, "photos/${f.name}", f.readBytes(), "photo")
                uploaded += f.name
                newPhotos++
            }
            prefs(ctx).edit().putStringSet("photos", uploaded).apply()

            val json = JSONObject()
            json.put("updated", System.currentTimeMillis())
            json.put("delayMin", s.delayMin)
            json.put("rates", JSONObject(AppStateRates.load(ctx)))
            Hero.load(ctx)
            if (Hero.isSet) json.put("profile", JSONObject().put("name", Hero.name).put("avatar", Hero.avatar))
            val gifts = Party.outbox(ctx)
            if (gifts.isNotEmpty()) json.put("gifts", JSONArray(gifts.map { it.toJson() }))
            // Things on the ground: readable by companions only, the public page must not show where they lie
            // Photos and voice of the chat go first: the packet below tells companions that they are there
            Media.upload(ctx) { path, bytes -> put(s, path, bytes, "chat") }
            Squad.sealed(ctx)?.let { json.put("sealed", it) }
            var lastPos: JSONObject? = null
            val tj = JSONArray()
            for (t in tracks) {
                val p = db.points(t.id)
                val segs = JSONArray()
                var cur = JSONArray()
                var lastLat = Double.NaN; var lastLon = Double.NaN
                var hiddenGap = false
                for (i in 0 until p.size) {
                    if (t.kind == TrackKind.DONE && p.time[i] > cutoff) break
                    if (priv.hides(p.lat[i], p.lon[i])) { hiddenGap = true; continue }
                    val newSeg = i > 0 && (p.seg[i] != p.seg[i - 1] || hiddenGap)
                    hiddenGap = false
                    if (newSeg && cur.length() > 0) { segs.put(cur); cur = JSONArray() }
                    // Thin out to one point per ~15 m to keep the file small
                    val far = lastLat.isNaN() || Geo.dist(lastLat, lastLon, p.lat[i], p.lon[i]) > 15 || newSeg
                    if (!far && i != p.size - 1) continue
                    lastLat = p.lat[i]; lastLon = p.lon[i]
                    cur.put(JSONArray().put(round(p.lat[i])).put(round(p.lon[i])).put(p.time[i] / 1000).put(p.ele[i].toInt()))
                }
                if (cur.length() > 0) segs.put(cur)
                if (t.kind == TrackKind.DONE && cur.length() > 0) {
                    val lp = cur.getJSONArray(cur.length() - 1)
                    if (lastPos == null || lp.getLong(2) > lastPos!!.getLong("time")) {
                        lastPos = JSONObject().put("lat", lp.getDouble(0)).put("lon", lp.getDouble(1)).put("time", lp.getLong(2))
                    }
                }
                if (segs.length() == 0) continue
                tj.put(JSONObject().put("name", t.name).put("plan", t.kind == TrackKind.PLAN).put("segs", segs))
            }
            json.put("tracks", tj)
            lastPos?.let { json.put("last", it) }
            val ej = JSONArray()
            for (e in entries) {
                val o = JSONObject()
                    .put("type", e.type.name).put("emoji", e.type.emoji).put("label", e.type.label)
                    .put("sub", e.sub).put("title", e.displayTitle()).put("time", e.time / 1000)
                    .put("place", e.place).put("note", e.note).put("cat", Money.category(e))
                if (e.lat != null && e.lon != null && showPlace(e.lat, e.lon)) o.put("lat", round(e.lat)).put("lon", round(e.lon))
                e.kcal?.let { o.put("kcal", it) }
                e.waterMl?.let { o.put("water", it) }
                e.qty?.let { o.put("qty", it) }
                e.price?.let { o.put("price", it).put("cur", e.currency) }
                if (e.photos.isNotEmpty() && showPlace(e.lat, e.lon)) o.put("photos", JSONArray(e.photos.map { File(it).name }.filter { it in uploaded }))
                ej.put(o)
            }
            json.put("entries", ej)
            put(s, "data.json", json.toString().toByteArray(Charsets.UTF_8), "update")
            prefs(ctx).edit().putLong("lastOk", System.currentTimeMillis()).remove("lastError").apply()
            "Опубликовано" + if (newPhotos > 0) ", новых фото: $newPhotos" else ""
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            prefs(ctx).edit().putString("lastError", msg).apply()
            "Не удалось опубликовать: $msg"
        }
    }

    private fun round(v: Double) = Math.round(v * 1e5) / 1e5

    /** Creates or replaces one file through the GitHub contents API. */
    private fun put(s: Settings, path: String, bytes: ByteArray, what: String) {
        val url = "https://api.github.com/repos/${s.repo}/contents/$path"
        val sha = request("GET", url, s.token, null).let { (code, body) ->
            if (code == 200) JSONObject(body).optString("sha", "") else ""
        }
        val body = JSONObject()
            .put("message", "Rucksaga: $what")
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
        if (sha.isNotEmpty()) body.put("sha", sha)
        val (code, resp) = request("PUT", url, s.token, body.toString())
        if (code !in 200..201) {
            val m = runCatching { JSONObject(resp).optString("message") }.getOrNull()
            throw IllegalStateException("GitHub $code ${m ?: ""}".trim())
        }
    }

    private fun request(method: String, url: String, token: String, body: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return code to text
    }
}

/** Currency rates as saved by AppState, readable without it (for the service). */
object AppStateRates {
    fun load(ctx: Context): Map<String, Double> {
        val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        return Money.currencies.associateWith { c -> p.getFloat("rate_$c", Money.defaultRates.getValue(c).toFloat()).toDouble() }
    }
}
