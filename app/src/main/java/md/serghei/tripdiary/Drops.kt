package md.serghei.tripdiary

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A thing left on the ground: it lies at its coordinates until somebody of the party comes and takes it. */
data class Drop(
    val id: String, val owner: String, val ownerName: String,
    val name: String, val cat: ItemCat, val emoji: String, val unit: String,
    val kcalPer: Double?, val weightG: Double?, val qty: Double,
    val lat: Double, val lon: Double, val time: Long,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("owner", owner).put("ownerName", ownerName)
        .put("name", name).put("cat", cat.name).put("emoji", emoji).put("unit", unit)
        .put("kcalPer", kcalPer ?: JSONObject.NULL).put("weightG", weightG ?: JSONObject.NULL)
        .put("qty", qty).put("lat", lat).put("lon", lon).put("time", time)

    companion object {
        fun from(o: JSONObject) = Drop(
            o.getString("id"), o.optString("owner"), o.optString("ownerName"),
            o.optString("name"), ItemCat.of(o.optString("cat")), o.optString("emoji", "📦"), o.optString("unit", "шт"),
            if (o.isNull("kcalPer")) null else o.optDouble("kcalPer"),
            if (o.isNull("weightG")) null else o.optDouble("weightG"),
            o.optDouble("qty", 1.0), o.getDouble("lat"), o.getDouble("lon"), o.optLong("time"),
        )
    }
}

/**
 * Things on the ground. Everyone keeps the list of their own drops and tells it to the companions
 * (directly when near, or sealed with the pair key inside data.json). Taking a thing is a claim sent
 * back to the owner; the owner confirms the first claim seen, a later one is undone on the taker's side.
 */
object Drops {
    /** How close one must be to take a thing, metres. */
    const val REACH = 50.0
    private const val KEEP = 30L * 24 * 3600 * 1000

    /** A claim: who took which drop. `drop` is kept by the taker to undo a lost race. */
    class Claim(val id: String, val by: String, val byName: String, val time: Long, val drop: Drop? = null) {
        fun toJson(full: Boolean): JSONObject = JSONObject().put("id", id).put("by", by).put("byName", byName).put("time", time)
            .also { if (full && drop != null) it.put("drop", drop.toJson()) }
        companion object {
            fun from(o: JSONObject) = Claim(o.getString("id"), o.optString("by"), o.optString("byName"), o.optLong("time"),
                o.optJSONObject("drop")?.let { Drop.from(it) })
        }
    }

    /** Something the app must do or tell after news from a companion. */
    class Event(val text: String, val undo: Drop? = null)

    var mine by mutableStateOf<List<Drop>>(emptyList())
        private set
    var theirs by mutableStateOf<List<Drop>>(emptyList())
        private set
    var events by mutableStateOf<List<Event>>(emptyList())
        private set
    private var claims = listOf<Claim>()   // what we took from companions
    private var gone = listOf<Claim>()     // our drops that are taken: the owner's final word
    private val heard = HashMap<String, Long>() // companion pid → time of their newest packet

    val all: List<Drop> get() = mine + theirs

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("drops", Context.MODE_PRIVATE)
    private fun list(o: JSONObject, k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()

    @Synchronized fun load(ctx: Context) {
        val o = runCatching { JSONObject(prefs(ctx).getString("state", "{}")!!) }.getOrDefault(JSONObject())
        val old = System.currentTimeMillis() - KEEP
        mine = list(o, "mine").map { Drop.from(it) }
        theirs = list(o, "theirs").map { Drop.from(it) }
        claims = list(o, "claims").map { Claim.from(it) }.filter { it.time > old }
        gone = list(o, "gone").map { Claim.from(it) }.filter { it.time > old }
        o.optJSONObject("heard")?.let { h -> h.keys().forEach { heard[it] = h.optLong(it) } }
    }

    private fun save(ctx: Context) {
        val o = JSONObject()
            .put("mine", JSONArray(mine.map { it.toJson() })).put("theirs", JSONArray(theirs.map { it.toJson() }))
            .put("claims", JSONArray(claims.map { it.toJson(true) })).put("gone", JSONArray(gone.map { it.toJson(false) }))
            .put("heard", JSONObject(heard as Map<*, *>))
        prefs(ctx).edit().putString("state", o.toString()).apply()
    }

    @Synchronized fun add(ctx: Context, d: Drop) { mine = mine + d; save(ctx) }

    /** We take a thing: our own goes back at once, a companion's becomes a claim for its owner. */
    @Synchronized fun take(ctx: Context, d: Drop) {
        val me = Party.myPid(ctx)
        val c = Claim(d.id, me, Hero.name, System.currentTimeMillis(), d)
        if (d.owner == me) { mine = mine.filter { it.id != d.id }; gone = gone + c }
        else { theirs = theirs.filter { it.id != d.id }; claims = claims + c }
        save(ctx)
    }

    @Synchronized fun done(e: Event) { events = events.filter { it !== e } }

    /** What we tell every companion. */
    @Synchronized fun packet(): JSONObject = JSONObject().put("t", System.currentTimeMillis())
        .put("d", JSONArray(mine.map { it.toJson() }))
        .put("c", JSONArray(claims.map { it.toJson(false) }))
        .put("x", JSONArray(gone.map { it.toJson(false) }))

    /** News from a companion, from either channel. Older packets than the last one heard are ignored. */
    @Synchronized fun absorb(ctx: Context, mate: Mate, p: JSONObject) {
        val pid = mate.pid
        if (pid.isBlank()) return
        val t = p.optLong("t")
        if (t <= (heard[pid] ?: 0L)) return
        heard[pid] = t
        val me = Party.myPid(ctx)
        val out = ArrayList<Event>()
        // 1. Their final word about their own drops
        val dead = list(p, "x").map { Claim.from(it) }
        val deadIds = dead.map { it.id }.toSet()
        for (x in dead) {
            val c = claims.firstOrNull { it.id == x.id } ?: continue
            claims = claims.filter { it.id != x.id }
            if (x.by != me && c.drop != null) {
                out += Event("↩️ ${c.drop.emoji} ${c.drop.name}: раньше тебя подобрал ${x.byName.ifBlank { "другой спутник" }}. Убрал из рюкзака.", c.drop)
            }
        }
        // 2. What lies on the ground from them now
        val taken = claims.map { it.id }.toSet()
        val now = list(p, "d").map { Drop.from(it) }.filter { it.owner == pid && it.id !in taken && it.id !in deadIds }
        val known = theirs.map { it.id }.toSet()
        now.filter { it.id !in known }.forEach {
            out += Event("📍 ${mate.avatar} ${mate.label} оставил на земле: ${it.emoji} ${it.name}. Смотри на карте.")
        }
        theirs = theirs.filter { it.owner != pid } + now
        // 3. Their claims for our drops: the first one we see wins
        for (c in list(p, "c").map { Claim.from(it) }) {
            val d = mine.firstOrNull { it.id == c.id } ?: continue
            mine = mine.filter { it.id != c.id }
            gone = gone + Claim(c.id, pid, c.byName.ifBlank { mate.label }, System.currentTimeMillis())
            out += Event("🤲 ${mate.avatar} ${mate.label} подобрал: ${d.emoji} ${d.name}")
        }
        save(ctx)
        if (out.isNotEmpty()) events = events + out
    }

    /** For data.json: the packet sealed separately for every companion, so the public page shows nothing. */
    fun sealed(ctx: Context): JSONObject? {
        val mates = Party.mates.filter { it.secret.isNotBlank() }
        if (mates.isEmpty()) return null
        val plain = packet().toString().toByteArray(Charsets.UTF_8)
        val o = JSONObject()
        mates.forEach { m ->
            o.put(m.pid, android.util.Base64.encodeToString(Party.encrypt(Party.pairKey(ctx, m), plain), android.util.Base64.NO_WRAP))
        }
        return o
    }

    fun unseal(ctx: Context, mate: Mate, sealed: JSONObject?) {
        if (mate.secret.isBlank()) return
        val text = sealed?.optString(Party.myPid(ctx))?.takeIf { it.isNotBlank() } ?: return
        val data = runCatching { android.util.Base64.decode(text, android.util.Base64.NO_WRAP) }.getOrNull() ?: return
        val plain = Party.decrypt(Party.pairKey(ctx, mate), data) ?: return
        runCatching { absorb(ctx, mate, JSONObject(String(plain, Charsets.UTF_8))) }
    }
}

/** Tapped a thing on the map: who left it, how far it is, and the button to take it. */
@Composable
fun DropDialog(state: AppState, d: Drop, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = Party.myPid(ctx)
    val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 120_000 } ?: Locator.lastKnown(ctx)
    val dist = loc?.let { Geo.dist(it.latitude, it.longitude, d.lat, d.lon) }
    val near = dist != null && dist <= Drops.REACH + loc!!.accuracy.coerceAtMost(30f)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("${d.emoji} ${d.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Лежит на земле: ${Money.fmt(d.qty)} ${d.unit}", fontWeight = FontWeight.Medium)
                Text(if (d.owner == me) "Оставил ты, ${Fmt.dateTime(d.time)}" else "Оставил ${d.ownerName.ifBlank { "спутник" }}, ${Fmt.dateTime(d.time)}", fontSize = 13.sp)
                Text(
                    when {
                        dist == null -> "Не знаю, где ты: включи геолокацию."
                        near -> "Ты рядом — можно подобрать."
                        dist < 1000 -> "До вещи ${dist.toInt()} м. Подойди ближе ${Drops.REACH.toInt()} м."
                        else -> "До вещи ${Money.fmt(Math.round(dist / 100.0) / 10.0)} км. Подойди ближе ${Drops.REACH.toInt()} м."
                    },
                    fontSize = 13.sp,
                )
            }
        },
        confirmButton = {
            Button(enabled = near, onClick = {
                scope.launch {
                    state.pickUp(d)
                    state.message = "🤲 Подобрал: ${d.emoji} ${d.name} ×${Money.fmt(d.qty)} ${d.unit}"
                    Sfx.play(Sfx.Kind.GET)
                    Near.flush()
                    if (Publisher.settings(ctx).enabled) withContext(Dispatchers.IO) { runCatching { Publisher.publish(ctx.applicationContext) } }
                }
                onClose()
            }) { Text("🤲 Подобрать", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}
