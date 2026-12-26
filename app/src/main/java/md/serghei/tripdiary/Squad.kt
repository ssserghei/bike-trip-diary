package md.serghei.tripdiary

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One chat message. [to] is empty for the whole party, or the id of the one companion it is for. */
class Msg(val id: String, val from: String, val fromName: String, val to: String, val text: String, val time: Long,
          /** A thing sent with the message, in the form of [Gift]; whoever taps «Забрать» first gets it. */
          val gift: JSONObject? = null,
          /** A photo or a voice sent with the message, see [Media]: what it is, its size, its key, a preview. */
          val media: JSONObject? = null,
          /** The message this one answers: {id, n: whose, t: its first words}. */
          val re: JSONObject? = null) {
    /** A line of the party's own story (somebody joined, the party was renamed): kept on this phone only. */
    val system: Boolean get() = from == SYS
    fun toJson(): JSONObject = JSONObject().put("id", id).put("from", from).put("fromName", fromName).put("to", to).put("text", text).put("time", time)
        .also { if (gift != null) it.put("gift", gift); if (media != null) it.put("media", media); if (re != null) it.put("re", re) }
    /** The message in a few words, for a notice and for a quote. */
    val brief: String get() = text.trim().replace('\n', ' ').take(120).let { t ->
        if (media != null) Media.words(media) + (if (t.isEmpty()) "" else " · $t")
        else t.ifBlank { gift?.let { "🎁 " + it.optString("emoji") + " " + it.optString("name") } ?: "" }
    }
    companion object {
        const val SYS = "sys"
        /** The words an app from before photos gets instead of the photo; with the photo at hand they are out of place. */
        private val instead = Regex("""^(📷|🎤)[^\n]*\(обнови Rucksaga, чтобы открыть\)\n?""")
        fun from(o: JSONObject): Msg {
            val media = o.optJSONObject("media")?.takeIf { Media.valid(o.getString("id"), it) }
            val text = o.optString("text").let { if (media != null) it.replace(instead, "") else it }
            return Msg(o.getString("id"), o.optString("from"), o.optString("fromName"), o.optString("to"), text, o.optLong("time"),
                o.optJSONObject("gift"), media, o.optJSONObject("re"))
        }
    }
}

/**
 * What companions tell each other besides positions: things on the ground, the layout one went out with
 * (only if its owner allows) and the party chat. Everything goes in one packet, made separately for every
 * companion and encrypted with the pair key: directly when near, or sealed inside data.json.
 */
object Squad {
    private const val WEEK = 7L * 24 * 3600 * 1000
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("squad", Context.MODE_PRIVATE)

    /** Show my open layout to every companion. */
    var shareAll by mutableStateOf(false)
        private set
    /** Leave documents, money and the first-aid kit out of what is shown. */
    var hide by mutableStateOf(true)
        private set
    /** Companions allowed to see my layout one by one. */
    var allowed by mutableStateOf<Set<String>>(emptySet())
        private set
    /** Companions I asked for their layout. */
    var asked by mutableStateOf<Set<String>>(emptySet())
        private set
    /** Companions who ask for mine and wait for an answer. */
    var requests by mutableStateOf<Set<String>>(emptySet())
        private set
    private var declined = setOf<String>()
    /** Layouts companions show me: their id → {n, k, t, i:[[emoji, name, qty, unit, cat]]}. */
    var bags by mutableStateOf<Map<String, JSONObject>>(emptyMap())
        private set
    var chat by mutableStateOf<List<Msg>>(emptyList())
        private set
    var unread by mutableStateOf(0)
        private set
    private var myBag: JSONObject? = null
    /** How far each companion has read me: their id → the time of my newest message their phone holds. */
    var acks by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /**
     * Did my message arrive? 2: every companion it was for has it, 1: some of them, 0: nobody yet.
     * Null when nobody it was for can tell (their app is older and does not report it).
     */
    fun delivery(m: Msg): Int? {
        val to = Party.mates.filter { it.secret.isNotBlank() && (m.to.isEmpty() || m.to == it.pid) && Box.reaches(m, it) }.map { it.pid }.filter { it in acks || Box.has(it) }
        if (to.isEmpty()) return null
        // A photo or a voice has arrived when the whole file has, not only the words about it
        val have = m.media?.let { got[m.id] ?: emptySet() }
        val got = to.count { if (have != null) it in have else (acks[it] ?: 0L) >= m.time }
        return when (got) { to.size -> 2; 0 -> 0; else -> 1 }
    }

    // ---------- photos, voice, likes ----------

    /** Who has the file of my message: message id → companions' ids. */
    var got by mutableStateOf<Map<String, Set<String>>>(emptyMap())
        private set
    /** My files that lie on my page. */
    var onPage by mutableStateOf<Set<String>>(emptySet())
        private set
    /** Companions' files that lie on their pages, as they say. */
    var theirPage = setOf<String>()
        private set
    /** What people put under a message: message id → (whose id → the sign). */
    var likes by mutableStateOf<Map<String, Map<String, String>>>(emptyMap())
        private set
    /** Messages deleted here: their senders repeat them for a week, and they must not come back. */
    private var hidden = setOf<String>()
    /** The packet version of each companion's app, as far as we know. */
    private var vers = mapOf<String, Int>()

    /** Whom my message is for. */
    fun receivers(m: Msg): List<String> = Party.mates.filter { it.secret.isNotBlank() && (m.to.isEmpty() || m.to == it.pid) && Box.reaches(m, it) }.map { it.pid }
    /** My photos and voice that somebody has not got yet. */
    fun waiting(ctx: Context): List<Msg> {
        val me = Party.myPid(ctx)
        return chat.filter { m -> m.from == me && m.media != null && receivers(m).any { it !in (got[m.id] ?: emptySet()) } }
    }
    @Synchronized fun uploaded(ctx: Context, id: String) { onPage = onPage + id; save(ctx) }

    /** Puts a sign under a message, or takes the same one off. */
    @Synchronized fun like(ctx: Context, id: String, sign: String) {
        val me = Party.myPid(ctx)
        val now = likes[id] ?: emptyMap()
        val next = if (now[me] == sign) now - me else now + (me to sign)
        likes = if (next.isEmpty()) likes - id else likes + (id to next)
        save(ctx)
    }

    /** Takes a message off this phone. My own one that nobody has got yet goes nowhere any more. */
    @Synchronized fun delete(ctx: Context, m: Msg) {
        chat = chat.filter { it.id != m.id }
        hidden = (hidden + m.id).toList().takeLast(500).toSet()
        likes = likes - m.id
        Media.forget(ctx, m.id)
        save(ctx)
    }

    /** Sends a photo or a voice; [from] is moved into the chat. Not on the main thread: the file is encrypted here. */
    fun sendMedia(ctx: Context, to: String, text: String, from: java.io.File, card: JSONObject, re: JSONObject?) {
        val now = System.currentTimeMillis()
        val id = "$now-${(Math.random() * 1e6).toInt()}"
        synchronized(this) {
            // Under one lock with [load], which clears away files that belong to no message
            val media = Media.adopt(ctx, id, from, card)
            chat = (chat + Msg(id, Party.myPid(ctx), Hero.name, to, text.trim().take(1000), now, null, media, re)).takeLast(400)
            save(ctx)
        }
        Near.flush()
        Media.publishLater(ctx)
    }

    /** A line of the party's own story, shown in the chat between the messages. It never leaves this phone. */
    @Synchronized fun note(ctx: Context, text: String) {
        val now = System.currentTimeMillis()
        if (chat.lastOrNull()?.let { it.system && it.text == text && now - it.time < 60_000 } == true) return
        chat = (chat + Msg("$now-${(Math.random() * 1e6).toInt()}", Msg.SYS, "", "", text.take(300), now)).takeLast(400)
        save(ctx)
    }

    /** The party gets a new name: every companion's phone takes it at the next contact; the later change wins. */
    fun rename(ctx: Context, title: String) {
        val t = title.trim().take(40)
        if (t == Party.title) return
        Party.rename(ctx, t, System.currentTimeMillis(), Hero.name)
        if (t.isNotEmpty()) note(ctx, "✏️ Отряд теперь называется «$t»")
        Near.flush()
    }
    /** My position goes to the party only after an explicit yes. */
    var shareLoc by mutableStateOf(false)
        private set
    /** Things I left on the ground and my meeting flag are shown to the party. */
    var shareMarks by mutableStateOf(true)
        private set
    @Synchronized fun setShareLoc(ctx: Context, on: Boolean) { shareLoc = on; prefs(ctx).edit().putBoolean("share_loc", on).apply() }
    @Synchronized fun setShareMarks(ctx: Context, on: Boolean) { shareMarks = on; prefs(ctx).edit().putBoolean("share_marks", on).apply() }
    /** What companions say about their own position: id → "on", "off" (does not share) or "zone" (hidden just now). */
    var locOf by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** May this companion get my position now? "on", "off" (I do not share with them) or "zone" (I am in my home zone). */
    fun locState(ctx: Context, pid: String, lat: Double?, lon: Double?): String = when {
        !shareLoc || pid in noLoc -> "off"
        lat != null && lon != null && Publisher.inHome(ctx, lat, lon) -> "zone"
        else -> "on"
    }
    @Synchronized fun heardLoc(pid: String, st: String) { if (st.isNotEmpty() && locOf[pid] != st) locOf = locOf + (pid to st) }

    /** Companions who do not get my position over the direct link. */
    var noLoc by mutableStateOf<Set<String>>(emptySet())
        private set
    @Synchronized fun setLoc(ctx: Context, pid: String, share: Boolean) {
        if (pid.isBlank()) return
        noLoc = if (share) noLoc - pid else noLoc + pid
        prefs(ctx).edit().putStringSet("no_loc", noLoc).apply()
    }

    /** Things I sent through the chat: message id → "" (waits), "x" (I cancelled) or the id of who took it. */
    var offers by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    /** Things of others I asked for and wait for the sender's word. */
    var claims by mutableStateOf<Set<String>>(emptySet())
        private set
    /** How others' offers ended for me: message id → "me", "x" (cancelled) or "other". */
    var ended by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    private fun strMap(p: android.content.SharedPreferences, k: String): Map<String, String> = runCatching {
        val o = JSONObject(p.getString(k, "{}")!!)
        o.keys().asSequence().associateWith { o.optString(it) }
    }.getOrDefault(emptyMap())

    /** Sends a thing with a message. The thing has already left the bag. */
    @Synchronized fun offer(ctx: Context, to: String, text: String, g: Gift) {
        val now = System.currentTimeMillis()
        val id = "$now-${(Math.random() * 1e6).toInt()}"
        chat = (chat + Msg(id, Party.myPid(ctx), Hero.name, to, text.trim().take(1000), now, g.copy(id = id).toJson())).takeLast(400)
        offers = offers + (id to "")
        save(ctx)
    }

    /** Takes my thing back while nobody has it. Returns it, or null when it is too late. */
    @Synchronized fun cancel(ctx: Context, id: String): Gift? {
        if (offers[id] != "") return null
        val g = chat.firstOrNull { it.id == id }?.gift ?: return null
        offers = offers + (id to "x")
        save(ctx)
        return Gift.from(g)
    }

    @Synchronized fun claim(ctx: Context, id: String) { claims = claims + id; save(ctx) }

    /** "We meet here": my point {lat, lon, t} and the companions' points by their id. */
    var meet by mutableStateOf<JSONObject?>(null)
        private set
    var meets by mutableStateOf<Map<String, JSONObject>>(emptyMap())
        private set

    @Synchronized fun setMeet(ctx: Context, lat: Double?, lon: Double?) {
        meet = if (lat == null || lon == null) null else JSONObject().put("lat", lat).put("lon", lon).put("t", System.currentTimeMillis())
        save(ctx)
    }

    private fun strs(ctx: Context, k: String) = prefs(ctx).getStringSet(k, emptySet())!!.toSet()

    @Synchronized fun load(ctx: Context) {
        val p = prefs(ctx)
        shareAll = p.getBoolean("share_all", false); hide = p.getBoolean("hide", true)
        allowed = strs(ctx, "allowed"); asked = strs(ctx, "asked"); requests = strs(ctx, "requests"); declined = strs(ctx, "declined")
        myBag = p.getString("my_bag", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        bags = runCatching {
            val o = JSONObject(p.getString("bags", "{}")!!)
            o.keys().asSequence().associateWith { o.getJSONObject(it) }
        }.getOrDefault(emptyMap())
        chat = runCatching {
            val a = JSONArray(p.getString("chat", "[]"))
            (0 until a.length()).map { Msg.from(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())
        unread = p.getInt("unread", 0)
        acks = runCatching {
            val o = JSONObject(p.getString("acks", "{}")!!)
            o.keys().asSequence().associateWith { o.optLong(it) }
        }.getOrDefault(emptyMap())
        got = runCatching {
            val o = JSONObject(p.getString("got", "{}")!!)
            o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }
        }.getOrDefault(emptyMap())
        likes = runCatching {
            val o = JSONObject(p.getString("likes", "{}")!!)
            o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { l -> l.keys().asSequence().associateWith { l.getString(it) } } }
        }.getOrDefault(emptyMap())
        vers = runCatching {
            val o = JSONObject(p.getString("vers", "{}")!!)
            o.keys().asSequence().associateWith { o.optInt(it) }
        }.getOrDefault(emptyMap())
        onPage = strs(ctx, "on_page"); theirPage = strs(ctx, "their_page"); hidden = strs(ctx, "hidden")
        // What belongs to messages that have left the chat goes with them
        val ids = chat.map { it.id }.toSet()
        got = got.filterKeys { it in ids }; likes = likes.filterKeys { it in ids }
        onPage = onPage.filter { it in ids }.toSet(); theirPage = theirPage.filter { it in ids }.toSet()
        Media.load(ctx, chat)
        noLoc = strs(ctx, "no_loc")
        // Those who were in a party before this choice appeared keep sharing; a new member is asked first
        shareLoc = if (p.contains("share_loc")) p.getBoolean("share_loc", false) else Party.mates.isNotEmpty()
        shareMarks = p.getBoolean("share_marks", true)
        offers = strMap(p, "offers"); ended = strMap(p, "ended"); claims = strs(ctx, "claims")
        meet = p.getString("meet", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        meets = runCatching {
            val o = JSONObject(p.getString("meets", "{}")!!)
            o.keys().asSequence().associateWith { o.getJSONObject(it) }
        }.getOrDefault(emptyMap())
    }

    private fun save(ctx: Context) {
        prefs(ctx).edit().putBoolean("share_all", shareAll).putBoolean("hide", hide)
            .putStringSet("allowed", allowed).putStringSet("asked", asked).putStringSet("requests", requests).putStringSet("declined", declined)
            .putString("bags", JSONObject(bags as Map<*, *>).toString())
            .putString("chat", JSONArray(chat.map { it.toJson() }).toString()).putInt("unread", unread)
            .putString("acks", JSONObject(acks as Map<*, *>).toString())
            .putString("got", JSONObject(got.mapValues { JSONArray(it.value.toList()) } as Map<*, *>).toString())
            .putString("likes", JSONObject(likes.mapValues { JSONObject(it.value as Map<*, *>) } as Map<*, *>).toString())
            .putString("vers", JSONObject(vers as Map<*, *>).toString())
            .putStringSet("on_page", onPage).putStringSet("their_page", theirPage).putStringSet("hidden", hidden)
            .putString("offers", JSONObject(offers as Map<*, *>).toString()).putString("ended", JSONObject(ended as Map<*, *>).toString()).putStringSet("claims", claims)
            .putString("meet", meet?.toString()).putString("meets", JSONObject(meets as Map<*, *>).toString()).apply()
    }

    @Synchronized fun setShareAll(ctx: Context, on: Boolean) { shareAll = on; save(ctx) }
    @Synchronized fun setHide(ctx: Context, on: Boolean) { hide = on; save(ctx) }
    @Synchronized fun allow(ctx: Context, pid: String, yes: Boolean) {
        requests = requests - pid
        if (yes) { allowed = allowed + pid; declined = declined - pid } else { allowed = allowed - pid; declined = declined + pid }
        save(ctx)
    }
    @Synchronized fun ask(ctx: Context, pid: String) { asked = asked + pid; save(ctx) }
    @Synchronized fun read(ctx: Context) { if (unread != 0) { unread = 0; save(ctx) } }

    /** Names that are never shown while [hide] is on: what the kits keep under documents, money and first aid. */
    private val secret: Set<String> by lazy {
        Catalog.Kind.entries.flatMap { Kits.groups(it) }
            .filter { g -> listOf("окумент", "еньг", "птечк").any { it in g.title } }
            .flatMap { g -> g.items.map { it.preset.name.lowercase() } }.toSet()
    }
    private val words = listOf("паспорт", "карт", "деньг", "налич", "документ", "права", "страхов", "полис", "виз", "cash", "card", "pașaport", "bani")

    /** The app tells what the open layout holds now: one line per thing. */
    @Synchronized fun setBag(ctx: Context, name: String, kind: Catalog.Kind, rows: List<Pair<Item, Double>>) {
        val a = JSONArray()
        // The fifth place is a section any build knows, the sixth the real one: an older phone still lists the thing
        rows.forEach { (i, q) -> a.put(JSONArray().put(i.emoji).put(i.name).put(q).put(i.unit).put(i.cat.legacy(i.consumable).name).put(i.cat.name)) }
        val o = JSONObject().put("n", name).put("k", kind.name).put("t", System.currentTimeMillis()).put("i", a)
        myBag = o
        prefs(ctx).edit().putString("my_bag", o.toString()).apply()
    }

    private fun shownBag(): JSONObject? {
        val b = myBag ?: return null
        if (!hide) return b
        val src = b.optJSONArray("i") ?: return b
        val a = JSONArray()
        for (k in 0 until src.length()) {
            val r = src.getJSONArray(k)
            val n = r.optString(1).lowercase()
            if (r.optString(4) == ItemCat.MEDS.name || n in secret || words.any { it in n }) continue
            a.put(r)
        }
        return JSONObject().put("n", b.optString("n")).put("k", b.optString("k")).put("t", b.optLong("t")).put("i", a)
    }

    @Synchronized fun send(ctx: Context, to: String, text: String, re: JSONObject? = null) {
        val t = text.trim().take(1000)
        if (t.isEmpty()) return
        val now = System.currentTimeMillis()
        chat = (chat + Msg("$now-${(Math.random() * 1e6).toInt()}", Party.myPid(ctx), Hero.name, to, t, now, re = re)).takeLast(400)
        save(ctx)
    }

    /** Everything for one companion. Old versions read only the part about things on the ground. */
    @Synchronized fun packetFor(ctx: Context, mate: Mate): JSONObject {
        val p = Drops.packet()
        val pid = mate.pid
        // Places I marked: not for the party when switched off, and never from inside the home zone
        val src = p.optJSONArray("d") ?: JSONArray()
        val shown = JSONArray()
        if (shareMarks) for (k in 0 until src.length()) {
            val d = src.getJSONObject(k)
            if (!Publisher.inHome(ctx, d.optDouble("lat"), d.optDouble("lon"))) shown.put(d)
        }
        p.put("d", shown)
        if (shareAll || pid in allowed) shownBag()?.let { p.put("bag", it) }
        if (pid in asked && pid !in bags) p.put("ask", true)
        val me = Party.myPid(ctx)
        val old = System.currentTimeMillis() - WEEK
        val mine = chat.filter { it.from == me && it.time > old && (it.to.isEmpty() || it.to == pid) && Box.reaches(it, mate) }.takeLast(60)
        // An app from before photos and voice shows at least that something was sent
        val plain = vers[pid] == 2
        p.put("m", JSONArray(mine.map { m ->
            val o = m.toJson()
            if (m.media != null) {
                // Who has the message has its preview too
                if ((acks[pid] ?: 0L) >= m.time) o.put("media", JSONObject(m.media.toString()).also { it.remove("pv") })
                if (plain) o.put("text", (Media.words(m.media) + " (обнови Rucksaga, чтобы открыть)\n" + m.text).trim())
            }
            o
        })).put("v", 3)
        // Files of theirs that are whole here, files of mine that lie on my page, and my signs under what they can see
        val recent = chat.filter { it.time > old }
        p.put("h", JSONArray(recent.filter { it.from == pid && it.media != null && it.id in Media.ready }.map { it.id }))
        p.put("up", JSONArray(mine.filter { it.id in onPage }.map { it.id }))
        val signs = JSONObject()
        recent.filter { !it.system && (it.to.isEmpty() || it.from == pid || it.to == pid) }.forEach { m -> likes[m.id]?.get(me)?.let { signs.put(m.id, it) } }
        p.put("l", signs)
        // How far I have read this companion, so that their phone can mark what has arrived
        p.put("a", chat.filter { it.from == pid }.maxOfOrNull { it.time } ?: 0L)
        // The party's name is one for all: the later change wins
        p.put("g", Party.title).put("gt", Party.titleAt).put("gb", Party.titleBy)
        val at = Recorder.lastLocation
        p.put("loc", locState(ctx, pid, at?.latitude, at?.longitude))
        // My word about the things I sent, and what I ask from this companion
        val live = chat.filter { it.from == me && it.gift != null && it.time > old }.map { it.id }.toSet()
        p.put("o", JSONObject(offers.filterKeys { it in live } as Map<*, *>))
        val theirs = chat.filter { it.from == pid && it.gift != null }.map { it.id }.toSet()
        p.put("oc", JSONArray(claims.filter { it in theirs }))
        meet?.takeIf { shareMarks && System.currentTimeMillis() - it.optLong("t") < 3L * 24 * 3600 * 1000 &&
            !Publisher.inHome(ctx, it.optDouble("lat"), it.optDouble("lon")) }?.let { p.put("meet", it) }
        // A companion from before the mailbox is called into it with my link
        if (Box.active && !Box.has(pid)) Box.url(ctx)?.let { p.put("box", it) }
        return p
    }

    /**
     * What I tell through the mailbox: "" → one word for everybody, a companion's id → what is only for them.
     * The same things as in [packetFor], but said once for the whole party, not once for each.
     */
    @Synchronized fun boxState(ctx: Context, mates: List<Mate>, filed: Set<String>, at: android.location.Location?): Map<String, JSONObject> {
        val me = Party.myPid(ctx)
        val old = System.currentTimeMillis() - WEEK
        val recent = chat.filter { it.time > old && !it.system }
        val ids = mates.map { it.pid }
        val out = LinkedHashMap<String, JSONObject>()
        fun part(o: JSONObject, ms: List<Msg>, from: String?) {
            fun arr(k: String, l: List<String>) { if (l.isNotEmpty() || from == null) o.put(k, JSONArray(l)) }
            arr("h", ms.filter { it.from != me && it.media != null && it.id in Media.ready }.map { it.id })
            arr("fb", ms.filter { it.from == me && it.id in filed }.map { it.id })
            arr("oc", ms.filter { it.from != me && it.id in claims }.map { it.id })
            val l = JSONObject(); ms.forEach { m -> likes[m.id]?.get(me)?.let { l.put(m.id, it) } }
            val of = JSONObject(); ms.filter { it.from == me && it.gift != null }.forEach { m -> offers[m.id]?.let { of.put(m.id, it) } }
            if (l.length() > 0 || from == null) o.put("l", l)
            if (of.length() > 0 || from == null) o.put("o", of)
        }
        val p = Drops.packet().also { it.remove("t") }
        val src = p.optJSONArray("d") ?: JSONArray()
        p.put("d", JSONArray((0 until src.length()).map { src.getJSONObject(it) }.filter { shareMarks && !Publisher.inHome(ctx, it.optDouble("lat"), it.optDouble("lon")) }))
        p.put("v", 3)
        part(p, recent.filter { it.to.isEmpty() }, null)
        val am = JSONObject()
        ids.forEach { id -> chat.filter { it.from == id }.maxOfOrNull { it.time }?.let { am.put(id, it) } }
        p.put("am", am).put("g", Party.title).put("gt", Party.titleAt).put("gb", Party.titleBy)
        if (shareAll) shownBag()?.let { p.put("bag", it) }
        meet?.takeIf { shareMarks && !Publisher.inHome(ctx, it.optDouble("lat"), it.optDouble("lon")) }?.let { p.put("meet", it) }
        // Hidden from somebody means that the common word is «hidden», and the others are told one by one
        val picky = shareLoc && ids.any { it in noLoc }
        p.put("loc", if (picky) "off" else locState(ctx, "", at?.latitude, at?.longitude))
        out[""] = p
        val gifts = Party.outbox(ctx)
        for (mate in mates) {
            val o = JSONObject()
            part(o, recent.filter { it.to.isNotEmpty() && (it.from == mate.pid || it.to == mate.pid) }, mate.pid)
            if (!shareAll && mate.pid in allowed) shownBag()?.let { o.put("bag", it) }
            if (mate.pid in asked && mate.pid !in bags) o.put("ask", true)
            if (picky && mate.pid !in noLoc) o.put("loc", locState(ctx, mate.pid, at?.latitude, at?.longitude))
            val g = gifts.filter { it.to == mate.key || it.to == "p:" + mate.pid }
            if (g.isNotEmpty()) o.put("gifts", JSONArray(g.map { it.toJson() }))
            out[mate.pid] = o
        }
        return out
    }

    @Synchronized fun absorb(ctx: Context, mate: Mate, p: JSONObject) {
        val pid = mate.pid
        if (pid.isBlank()) return
        // Chat is safe to read from any packet, old or new: messages are told apart by id
        val me = Party.myPid(ctx)
        val known = chat.associateBy { it.id }
        val all = (p.optJSONArray("m")?.let { a -> (0 until a.length()).map { Msg.from(a.getJSONObject(it)) } } ?: emptyList())
            .filter { it.from == pid && it.id !in hidden && (it.to.isEmpty() || it.to == me) }
        val fresh = all.filter { it.id !in known }
        // Messages this phone got before it could show photos: the same ones come again, now with the photo
        val fuller = all.filter { it.media != null && known[it.id]?.let { k -> k.from == pid && k.media == null } == true }.associateBy { it.id }
        if (fuller.isNotEmpty()) chat = chat.map { fuller[it.id] ?: it }
        // Things sent through the chat. Their claims for mine: the first one I see gets the thing
        var answer = false
        if (fresh.isNotEmpty()) {
            chat = (chat + fresh).sortedBy { it.time }.takeLast(400)
            unread += fresh.size
            fresh.takeLast(2).forEach { m ->
                Drops.tell("💬 ${mate.avatar} ${mate.label}: ${m.brief}")
            }
            // Tell at once that it has arrived
            answer = true
        }
        if (p.has("a")) {
            val a = p.optLong("a")
            if (pid !in acks || a > (acks[pid] ?: 0L)) acks = acks + (pid to maxOf(a, acks[pid] ?: 0L))
        }
        if (p.has("v") && vers[pid] != p.optInt("v")) vers = vers + (pid to maxOf(p.optInt("v"), vers[pid] ?: 0))
        p.optJSONArray("h")?.let { a ->
            for (k in 0 until a.length()) {
                val id = a.optString(k)
                val was = got[id] ?: emptySet()
                if (pid !in was && chat.any { it.id == id && it.from == me && it.media != null }) got = got + (id to was + pid)
            }
        }
        p.optJSONArray("up")?.let { a -> theirPage = theirPage + (0 until a.length()).map { a.optString(it) }.filter { id -> chat.any { it.id == id && it.from == pid } } }
        if (p.has("gt")) {
            val g = p.optString("g").trim().take(40)
            val gt = p.optLong("gt")
            val mine = Party.title
            // Names given before they were shared carry no time: then the phone with the smaller id decides, so all agree
            val newer = gt > Party.titleAt || (gt == Party.titleAt && (mine.isBlank() || pid < me))
            if (g.isNotBlank() && g != mine && newer) {
                val by = p.optString("gb").take(24)
                Party.rename(ctx, g, gt, by)
                note(ctx, if (by.isBlank() || gt == 0L) "✏️ Отряд теперь называется «$g»" else "✏️ $by: отряд теперь называется «$g»")
            }
        }
        p.optJSONArray("oc")?.let { a ->
            for (k in 0 until a.length()) {
                val id = a.optString(k)
                if (offers[id] != "") continue
                val m = chat.firstOrNull { it.id == id && it.from == me } ?: continue
                if (m.to.isNotEmpty() && m.to != pid) continue
                offers = offers + (id to pid); answer = true
                Drops.tell("🎁 ${mate.avatar} ${mate.label} забрал из чата: " + (m.gift?.optString("emoji") ?: "") + " " + (m.gift?.optString("name") ?: ""))
            }
        }
        // Their word about theirs
        p.optJSONObject("o")?.let { o ->
            o.keys().forEach { id ->
                val st = o.optString(id)
                if (st.isEmpty() || id in ended) return@forEach
                val m = chat.firstOrNull { it.id == id && it.from == pid } ?: return@forEach
                val g = m.gift?.let { Gift.from(it) } ?: return@forEach
                val mineNow = st == me
                ended = ended + (id to if (mineNow) "me" else if (st == "x") "x" else "other")
                if (mineNow) Drops.tell("🎁 ${mate.avatar} ${mate.label} передал тебе: ${g.emoji} ${g.name}", g)
                else if (id in claims) Drops.tell(if (st == "x") "↩️ ${g.emoji} ${g.name}: отправитель отменил передачу" else "↩️ ${g.emoji} ${g.name}: уже забрал другой")
                claims = claims - id
            }
        }
        if (answer) Near.flush()
        // They have a mailbox for the party we are both in: this phone goes there by itself
        if (p.has("box") && !Box.active && Box.waiting == null && pid in Party.confirmed) Box.follow(ctx, p.optString("box"))
        if (p.has("loc")) heardLoc(pid, p.optString("loc"))
        if (Drops.absorb(ctx, mate, p) && p.optInt("v") >= 2) {
            p.optJSONObject("l")?.let { heardLikes(mate, it, me) }
            val bag = p.optJSONObject("bag")
            if (bag != null) {
                if (pid !in bags && pid in asked) Drops.tell("🎒 ${mate.avatar} ${mate.label} открыл тебе свою раскладку. Ещё → Отряд.")
                bags = bags + (pid to bag); asked = asked - pid
            } else if (pid in bags) bags = bags - pid
            val mp = p.optJSONObject("meet")
            if (mp != null) {
                if (meets[pid]?.optLong("t") != mp.optLong("t")) Drops.tell("🚩 ${mate.avatar} ${mate.label} зовёт встретиться: флажок на карте")
                meets = meets + (pid to mp)
            } else if (pid in meets) meets = meets - pid
            if (p.optBoolean("ask") && !shareAll && pid !in allowed && pid !in declined && pid !in requests) {
                requests = requests + pid
                Drops.tell("🎒 ${mate.avatar} ${mate.label} просит показать твою раскладку. Ответь в Ещё → Отряд.")
            }
        }
        save(ctx)
    }

    /** Signs of one companion. Their packet names all of the last week, so what is not named was taken off. */
    private fun heardLikes(mate: Mate, l: JSONObject, me: String) {
        val pid = mate.pid
        // An hour aside: their week and ours do not end at the same moment
        val from = System.currentTimeMillis() - WEEK + 3600_000
        for (m in chat) {
            if (m.system || (m.to.isNotEmpty() && m.from != pid && m.to != pid)) continue
            val was = likes[m.id] ?: emptyMap()
            val sign = l.optString(m.id).take(8)
            if (sign.isEmpty() && m.time < from || sign == (was[pid] ?: "")) continue
            val next = if (sign.isEmpty()) was - pid else was + (pid to sign)
            likes = if (next.isEmpty()) likes - m.id else likes + (m.id to next)
            if (sign.isNotEmpty() && m.from == me) Drops.tell("💬 ${mate.avatar} ${mate.label}: $sign «${m.brief.take(40)}»")
        }
    }

    /** For data.json: a packet per companion, sealed with the pair key, so the public page shows nothing. */
    fun sealed(ctx: Context): JSONObject? {
        val mates = Party.mates.filter { it.secret.isNotBlank() }
        if (mates.isEmpty()) return null
        val o = JSONObject()
        mates.forEach { m ->
            val plain = packetFor(ctx, m).toString().toByteArray(Charsets.UTF_8)
            o.put(m.pid, android.util.Base64.encodeToString(Party.encrypt(Party.pairKey(ctx, m), plain), android.util.Base64.NO_WRAP))
        }
        return o
    }

    fun unseal(ctx: Context, mate: Mate, sealed: JSONObject?) {
        if (mate.secret.isBlank()) return
        val text = sealed?.optString(Party.myPid(ctx))?.takeIf { it.isNotBlank() } ?: return
        val data = runCatching { android.util.Base64.decode(text, android.util.Base64.NO_WRAP) }.getOrNull() ?: return
        val plain = Party.decrypt(Party.pairKey(ctx, mate), data) ?: return
        Party.confirm(ctx, mate.pid)
        runCatching { absorb(ctx, mate, JSONObject(String(plain, Charsets.UTF_8))) }
    }
}

/** A companion's layout, as they show it: read only. */
@Composable
fun MateBagDialog(mate: Mate, bag: JSONObject, onClose: () -> Unit) {
    val rows = bag.optJSONArray("i")?.let { a -> (0 until a.length()).map { a.getJSONArray(it) } } ?: emptyList()
    val kind = Catalog.Kind.entries.firstOrNull { it.name == bag.optString("k") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { androidx.compose.material3.Text("🎒 " + mate.avatar + " " + mate.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                androidx.compose.material3.Text((kind?.let { it.emoji + " " + Lang.tr(it.label) + " · " } ?: "") + "📦 " + Lang.tr(bag.optString("n")) + " · " + Fmt.dateTime(bag.optLong("t")),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (rows.isEmpty()) Text("Раскладка пустая.", fontSize = 13.sp)
                ItemCat.entries.forEach { c ->
                    // A bag sent by an older build has no kitchen or hygiene: its things find their section by the name
                    val list = rows.filter { ItemCat.received(it.optString(5), it.optString(4), it.optString(1)) == c }
                    if (list.isEmpty()) return@forEach
                    Text("${c.emoji} ${c.label}", fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    list.forEach { r ->
                        val q = r.optDouble(2, 1.0)
                        androidx.compose.material3.Text(r.optString(0) + " " + Lang.tr(r.optString(1)) +
                            (if (q > 1.0001 || ItemCat.of(r.optString(4)).consumable) "  ×" + Money.fmt(Math.round(q * 10) / 10.0) + " " + Lang.tr(r.optString(3)) else ""), fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}

/** Privacy comes first: asked when one joins a party or lets somebody in. Nothing is shared before an explicit yes. */
@Composable
fun PrivacyStep(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val priv = remember { Publisher.privacy(ctx) }
    val loc = Recorder.lastLocation ?: Locator.lastKnown(ctx)
    var atHome by remember { mutableStateOf(false) }
    var km by remember { mutableStateOf(1.0) }
    fun done(share: Boolean) {
        if (atHome && loc != null) Publisher.savePrivacy(ctx, Publisher.Privacy(loc.latitude, loc.longitude, (km * 1000).toInt(), priv.onlyNearTrack))
        Squad.setShareLoc(ctx, share)
        Near.flush()
        onClose()
    }
    AlertDialog(
        onDismissRequest = { done(false) },
        title = { Text("🔒 Сначала приватность") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Передавать отряду, где ты находишься? Без твоего «да» координаты никому не уходят. Чат и передача вещей работают в любом случае.", fontSize = 14.sp)
                if (priv.lat != null) Text("Домашняя зона уже задана: внутри неё место не передаётся никогда.", fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = atHome, onCheckedChange = { atHome = it }, enabled = loc != null)
                    Text(if (priv.lat != null) "Я сейчас дома: перенести домашнюю зону сюда" else "Я сейчас дома: скрывать это место", fontSize = 14.sp)
                }
                if (loc == null) Text("Не знаю, где ты: домашнюю зону можно задать позже в настройках отряда.", fontSize = 12.sp)
                if (atHome) {
                    Text("На сколько километров вокруг дома не передавать координаты:", fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0.5, 1.0, 2.0, 5.0, 10.0).forEach { r ->
                            FilterChip(selected = km == r, onClick = { km = r }, label = { androidx.compose.material3.Text(Money.fmt(r) + " " + Lang.tr("км")) })
                        }
                    }
                }
                Text("Изменить можно в любой момент: чат отряда → «⚙ Настройки отряда».", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = { done(true) }) { Text("Да, передавать") } },
        dismissButton = { TextButton(onClick = { done(false) }) { Text("Нет, не передавать") } },
    )
}

/** The party is its chat: name and what I share with it. */
@Composable
fun SquadSettings() {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf(Party.title) }
    var priv by remember { mutableStateOf(Publisher.privacy(ctx)) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // One name for the whole party: saved by the button, then it goes to every companion's phone
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = title, onValueChange = { title = it.take(40) }, label = { Text("Название отряда") }, enabled = Box.mayRename(ctx),
                singleLine = true, modifier = Modifier.weight(1f))
            if (title.trim() != Party.title) Button(onClick = { Squad.rename(ctx, title); title = Party.title }) { Text("Сохранить") }
        }
        Text(if (Box.active) "Название одно на всех, меняют его владелец и админы." else "Название одно на всех: кто изменил последним, того и видят все спутники после ближайшей связи.", fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        @Composable fun line(label: String, on: Boolean, set: (Boolean) -> Unit) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
                androidx.compose.material3.Switch(checked = on, onCheckedChange = { set(it); Near.flush() })
            }
        }
        line("📍 Передавать отряду мои координаты", Squad.shareLoc) { Squad.setShareLoc(ctx, it) }
        line("🚩 Показывать мои вещи на земле и флажок встречи", Squad.shareMarks) { Squad.setShareMarks(ctx, it) }
        line("🎒 Показывать мою раскладку всему отряду", Squad.shareAll) { Squad.setShareAll(ctx, it) }
        var far by remember { mutableStateOf(Media.far(ctx)) }
        line("🌐 Фото и голос через интернет", far) { far = it; Media.setFar(ctx, it) }
        Text(if (Box.there(ctx)) "Рядом они идут напрямую. Издалека ждут в почтовом ящике зашифрованными, не дольше недели." else "Рядом они идут напрямую. Издалека лежат на твоей «Странице для друзей» зашифрованными: откроет только тот, кому отправлено. Но файл остаётся в истории страницы, даже если удалить сообщение.",
            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        line("🙈 Не показывать документы, деньги и аптечку", Squad.hide) { Squad.setHide(ctx, it) }
        Text(if (priv.lat == null) "🏠 Домашняя зона не задана" else "🏠 Домашняя зона: ${Money.fmt(priv.radiusM / 1000.0)} км вокруг дома. Внутри неё место, вещи на земле и флажок не передаются.", fontSize = 13.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(500, 1000, 2000, 5000, 10000).forEach { r ->
                FilterChip(selected = priv.radiusM == r, onClick = {
                    priv = Publisher.Privacy(priv.lat, priv.lon, r, priv.onlyNearTrack); Publisher.savePrivacy(ctx, priv)
                }, label = { androidx.compose.material3.Text(Money.fmt(r / 1000.0) + " " + Lang.tr("км")) })
            }
            TextButton(onClick = {
                val l = Recorder.lastLocation ?: Locator.lastKnown(ctx)
                if (l != null) { priv = Publisher.Privacy(l.latitude, l.longitude, priv.radiusM, priv.onlyNearTrack); Publisher.savePrivacy(ctx, priv) }
            }) { Text("Дом здесь") }
        }
        Text("SOS всегда отправляет точные координаты, даже из домашней зоны: это сообщение ты пишешь сам и только своим контактам.", fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How a companion's place is seen: hidden for good, hidden just now, or nothing to say. */
fun locBadge(pid: String): String = when (Squad.locOf[pid]) {
    "off" -> "🫣 Скрытный"
    "zone" -> "📍 место скрыто"
    else -> ""
}
