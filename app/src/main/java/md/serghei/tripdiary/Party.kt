package md.serghei.tripdiary

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** The player: a name and an avatar, chosen on first start. */
object Hero {
    /** Avatars grouped by the way of travelling. Plain emoji, no characters from any book or game. */
    val groups: List<Pair<String, List<String>>> = listOf(
        "На велосипеде" to listOf("🚴", "🚴‍♀️", "🚵", "🚵‍♀️", "🚲", "🛞"),
        "Пешком" to listOf("🥾", "🚶", "🚶‍♀️", "🧗", "🧗‍♀️", "🎒", "🏕"),
        "На мотоцикле" to listOf("🏍", "🛵", "🏁", "🪖"),
        "По воде" to listOf("🛶", "🚣", "🚣‍♀️", "⛵", "🏊"),
        "Горы и снег" to listOf("🏔", "⛷", "🏂", "🧊"),
        "Сказочный отряд" to listOf("🧙", "🧙‍♀️", "🧝", "🧝‍♀️", "🧚", "🧔", "🧌", "🐉", "🦉", "🐺", "🦊", "🐻", "🐢", "🍄"),
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("hero", Context.MODE_PRIVATE)

    var name by mutableStateOf("")
        private set
    var avatar by mutableStateOf("🚴")
        private set
    var sound by mutableStateOf(true)
        private set
    /** Body weight, kg: for the food and water bars. */
    var weight by mutableStateOf(80.0)
        private set
    var isSet by mutableStateOf(false)
        private set
    /** The hero screen is open from the settings. */
    var editing by mutableStateOf(false)

    fun load(ctx: Context) {
        val p = prefs(ctx)
        name = p.getString("name", "") ?: ""
        avatar = p.getString("avatar", "🚴") ?: "🚴"
        sound = p.getBoolean("sound", true)
        weight = p.getFloat("weight", 80f).toDouble()
        isSet = name.isNotBlank()
    }

    fun save(ctx: Context, newName: String, newAvatar: String, newWeight: Double? = null) {
        prefs(ctx).edit().putString("name", newName.trim()).putString("avatar", newAvatar)
            .apply { if (newWeight != null) putFloat("weight", newWeight.toFloat()) }.apply()
        load(ctx)
    }

    fun setSound(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("sound", on).apply(); sound = on }
}

/** A companion: someone else running the app, whose trip page we read. */
data class Mate(
    val repo: String,
    val name: String,
    val avatar: String,
    val lat: Double? = null,
    val lon: Double? = null,
    /** Time of the last known position, ms. */
    val seen: Long = 0,
    /** Last stretch of the companion's track: lat, lon pairs. */
    val tail: List<DoubleArray> = emptyList(),
    val error: String? = null,
)

/** Something handed to a companion. It travels inside the giver's data.json. */
data class Gift(
    val id: String, val to: String, val from: String, val fromName: String,
    val name: String, val cat: ItemCat, val emoji: String, val unit: String,
    val kcalPer: Double?, val weightG: Double?, val qty: Double, val time: Long,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("to", to).put("from", from).put("fromName", fromName)
        .put("name", name).put("cat", cat.name).put("emoji", emoji).put("unit", unit)
        .put("kcalPer", kcalPer ?: JSONObject.NULL).put("weightG", weightG ?: JSONObject.NULL)
        .put("qty", qty).put("time", time)

    companion object {
        fun from(o: JSONObject) = Gift(
            o.getString("id"), o.optString("to"), o.optString("from"), o.optString("fromName"),
            o.optString("name"), ItemCat.of(o.optString("cat")), o.optString("emoji", "🎁"), o.optString("unit", "шт"),
            if (o.isNull("kcalPer")) null else o.optDouble("kcalPer"),
            if (o.isNull("weightG")) null else o.optDouble("weightG"),
            o.optDouble("qty", 1.0), o.optLong("time"),
        )
    }
}

/**
 * The party ("отряд"). Every member publishes their own data.json to their own GitHub repository
 * (the same page friends watch); members read each other's file. No server of our own.
 */
object Party {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("party", Context.MODE_PRIVATE)

    var mates by mutableStateOf<List<Mate>>(emptyList())
        private set

    fun load(ctx: Context) {
        val a = JSONArray(prefs(ctx).getString("mates", "[]"))
        mates = (0 until a.length()).map { a.getJSONObject(it) }.map {
            Mate(it.getString("repo"), it.optString("name"), it.optString("avatar", "🚴"),
                if (it.has("lat")) it.getDouble("lat") else null, if (it.has("lon")) it.getDouble("lon") else null,
                it.optLong("seen"))
        }
    }

    private fun store(ctx: Context, list: List<Mate>) {
        val a = JSONArray()
        list.forEach { m ->
            val o = JSONObject().put("repo", m.repo).put("name", m.name).put("avatar", m.avatar).put("seen", m.seen)
            if (m.lat != null && m.lon != null) o.put("lat", m.lat).put("lon", m.lon)
            a.put(o)
        }
        prefs(ctx).edit().putString("mates", a.toString()).apply()
        mates = list
    }

    fun myRepo(ctx: Context) = Publisher.settings(ctx).repo.trim()

    /** Text to send to a companion in any messenger. */
    fun invite(ctx: Context): String {
        val o = JSONObject().put("r", myRepo(ctx)).put("n", Hero.name).put("a", Hero.avatar)
        val code = Base64.encodeToString(o.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
        return "${Hero.avatar} ${Hero.name} зовёт тебя в отряд в Велодневнике.\n" +
            "Открой Велодневник → Ещё → Отряд → «Добавить спутника» и вставь это сообщение целиком.\n" +
            "VELO-OTRYAD:$code"
    }

    /** Reads an invitation, or a bare "owner/repo", or a github.io page address. */
    fun parse(text: String): Mate? {
        Regex("VELO-OTRYAD:([A-Za-z0-9_=-]+)").find(text)?.let { m ->
            return runCatching {
                val o = JSONObject(String(Base64.decode(m.groupValues[1], Base64.URL_SAFE), Charsets.UTF_8))
                Mate(o.getString("r"), o.optString("n"), o.optString("a", "🚴"))
            }.getOrNull()
        }
        Regex("https?://([A-Za-z0-9-]+)\\.github\\.io/([A-Za-z0-9._-]+)").find(text)?.let {
            return Mate("${it.groupValues[1]}/${it.groupValues[2]}", it.groupValues[1], "🚴")
        }
        Regex("^\\s*([A-Za-z0-9-]+)/([A-Za-z0-9._-]+)\\s*$").find(text)?.let {
            return Mate("${it.groupValues[1]}/${it.groupValues[2]}", it.groupValues[1], "🚴")
        }
        return null
    }

    fun add(ctx: Context, m: Mate): String {
        if (m.repo.equals(myRepo(ctx), ignoreCase = true)) return "Это твоя собственная страница"
        if (mates.any { it.repo.equals(m.repo, ignoreCase = true) }) return "${m.name} уже в отряде"
        store(ctx, mates + m)
        return "${m.avatar} ${m.name.ifBlank { m.repo }} вступает в отряд!"
    }

    fun remove(ctx: Context, m: Mate) = store(ctx, mates.filter { it.repo != m.repo })

    // ---------- gifts ----------

    fun outbox(ctx: Context): List<Gift> {
        val a = JSONArray(prefs(ctx).getString("gifts", "[]"))
        return (0 until a.length()).map { Gift.from(a.getJSONObject(it)) }
    }

    fun send(ctx: Context, g: Gift) {
        val list = (outbox(ctx) + g).takeLast(100)
        prefs(ctx).edit().putString("gifts", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    private fun received(ctx: Context) = prefs(ctx).getStringSet("received", emptySet())!!

    fun markReceived(ctx: Context, id: String) {
        prefs(ctx).edit().putStringSet("received", received(ctx) + id).apply()
    }

    /**
     * Downloads every companion's data.json. Returns gifts addressed to us that are not taken yet.
     * Blocking; call from a background thread.
     */
    fun refresh(ctx: Context): List<Gift> {
        val me = myRepo(ctx)
        val got = received(ctx)
        val gifts = ArrayList<Gift>()
        val fresh = mates.map { m ->
            try {
                val json = JSONObject(download("https://raw.githubusercontent.com/${m.repo}/main/data.json"))
                val prof = json.optJSONObject("profile")
                val last = json.optJSONObject("last")
                val tail = ArrayList<DoubleArray>()
                json.optJSONArray("tracks")?.let { tracks ->
                    for (i in 0 until tracks.length()) {
                        val t = tracks.getJSONObject(i)
                        if (t.optBoolean("plan")) continue
                        val segs = t.getJSONArray("segs")
                        for (s in 0 until segs.length()) {
                            val seg = segs.getJSONArray(s)
                            for (k in 0 until seg.length()) {
                                val p = seg.getJSONArray(k)
                                tail += doubleArrayOf(p.getDouble(0), p.getDouble(1), p.getDouble(2))
                            }
                        }
                    }
                }
                tail.sortBy { it[2] }
                val recent = tail.takeLast(400)
                json.optJSONArray("gifts")?.let { a ->
                    for (i in 0 until a.length()) {
                        val g = Gift.from(a.getJSONObject(i))
                        if (g.to.equals(me, ignoreCase = true) && g.id !in got) gifts += g
                    }
                }
                m.copy(
                    name = prof?.optString("name")?.takeIf { it.isNotBlank() } ?: m.name,
                    avatar = prof?.optString("avatar")?.takeIf { it.isNotBlank() } ?: m.avatar,
                    lat = last?.optDouble("lat") ?: recent.lastOrNull()?.get(0) ?: m.lat,
                    lon = last?.optDouble("lon") ?: recent.lastOrNull()?.get(1) ?: m.lon,
                    seen = last?.optLong("time")?.let { it * 1000 } ?: recent.lastOrNull()?.let { (it[2] * 1000).toLong() } ?: m.seen,
                    tail = recent, error = null,
                )
            } catch (e: Exception) {
                m.copy(error = if (e is java.io.FileNotFoundException) "страница ещё пустая" else "нет связи")
            }
        }
        store(ctx, fresh)
        return gifts
    }

    private fun download(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.useCaches = false
        c.setRequestProperty("Cache-Control", "no-cache")
        try {
            if (c.responseCode == 404) throw java.io.FileNotFoundException(url)
            if (c.responseCode >= 400) throw java.io.IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }
}
