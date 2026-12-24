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
          val gift: JSONObject? = null) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("from", from).put("fromName", fromName).put("to", to).put("text", text).put("time", time)
        .also { if (gift != null) it.put("gift", gift) }
    companion object {
        fun from(o: JSONObject) = Msg(o.getString("id"), o.optString("from"), o.optString("fromName"), o.optString("to"), o.optString("text"), o.optLong("time"),
            o.optJSONObject("gift"))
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
        rows.forEach { (i, q) -> a.put(JSONArray().put(i.emoji).put(i.name).put(q).put(i.unit).put(i.cat.name)) }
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

    @Synchronized fun send(ctx: Context, to: String, text: String) {
        val t = text.trim().take(1000)
        if (t.isEmpty()) return
        val now = System.currentTimeMillis()
        chat = (chat + Msg("$now-${(Math.random() * 1e6).toInt()}", Party.myPid(ctx), Hero.name, to, t, now)).takeLast(400)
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
        val mine = chat.filter { it.from == me && it.time > old && (it.to.isEmpty() || it.to == pid) }.takeLast(60)
        p.put("m", JSONArray(mine.map { it.toJson() })).put("v", 2)
        val at = Recorder.lastLocation
        p.put("loc", locState(ctx, pid, at?.latitude, at?.longitude))
        // My word about the things I sent, and what I ask from this companion
        val live = chat.filter { it.from == me && it.gift != null && it.time > old }.map { it.id }.toSet()
        p.put("o", JSONObject(offers.filterKeys { it in live } as Map<*, *>))
        val theirs = chat.filter { it.from == pid && it.gift != null }.map { it.id }.toSet()
        p.put("oc", JSONArray(claims.filter { it in theirs }))
        meet?.takeIf { shareMarks && System.currentTimeMillis() - it.optLong("t") < 3L * 24 * 3600 * 1000 &&
            !Publisher.inHome(ctx, it.optDouble("lat"), it.optDouble("lon")) }?.let { p.put("meet", it) }
        return p
    }

    @Synchronized fun absorb(ctx: Context, mate: Mate, p: JSONObject) {
        val pid = mate.pid
        if (pid.isBlank()) return
        // Chat is safe to read from any packet, old or new: messages are told apart by id
        val me = Party.myPid(ctx)
        val known = chat.map { it.id }.toSet()
        val fresh = (p.optJSONArray("m")?.let { a -> (0 until a.length()).map { Msg.from(a.getJSONObject(it)) } } ?: emptyList())
            .filter { it.from == pid && it.id !in known && (it.to.isEmpty() || it.to == me) }
        if (fresh.isNotEmpty()) {
            chat = (chat + fresh).sortedBy { it.time }.takeLast(400)
            unread += fresh.size
            fresh.takeLast(2).forEach { Drops.tell("💬 ${mate.avatar} ${mate.label}: " + it.text.take(120)) }
        }
        // Things sent through the chat. Their claims for mine: the first one I see gets the thing
        var answer = false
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
        heardLoc(pid, p.optString("loc"))
        if (Drops.absorb(ctx, mate, p) && p.optInt("v") >= 2) {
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

/** The party chat: messages for everybody and private ones, in one list. */
@Composable
fun ChatDialog(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = Party.myPid(ctx)
    val mates = Party.mates.filter { it.secret.isNotBlank() }
    var to by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var thing by remember { mutableStateOf<Item?>(null) }
    var count by remember { mutableStateOf("1") }
    var picking by remember { mutableStateOf(false) }
    val stock = state.stock()
    fun push() { Near.flush(); scope.launch { if (Publisher.settings(ctx).enabled) withContext(Dispatchers.IO) { runCatching { Publisher.publish(ctx.applicationContext) } } } }
    var settings by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(Squad.chat.size) { Squad.read(ctx); scroll.scrollTo(Int.MAX_VALUE) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { if (Party.title.isBlank()) Text("💬 Чат отряда") else androidx.compose.material3.Text("💬 " + Party.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { settings = !settings }) { Text(if (settings) "⚙ Настройки отряда ▲" else "⚙ Настройки отряда ▼") }
                if (settings) Column(Modifier.height(330.dp).verticalScroll(rememberScrollState())) { SquadSettings() }
                if (mates.isEmpty()) Text("В отряде пока нет спутников с ключом. Обменяйтесь приглашениями в Ещё → Отряд.", fontSize = 13.sp)
                mates.filter { it.pid !in Party.confirmed }.forEach { m ->
                    Text("⚠️ ${m.label} ещё не принял тебя в отряд: сообщения до него не дойдут. Окажитесь рядом с открытым приложением или отправь ему своё приглашение.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                if (!settings) Column(Modifier.fillMaxWidth().height(300.dp).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (Squad.chat.isEmpty()) Text("Сообщений пока нет.", fontSize = 13.sp)
                    Squad.chat.forEach { m ->
                        val own = m.from == me
                        val who = if (own) "Я" else Party.mates.firstOrNull { it.pid == m.from }?.let { (if (Squad.locOf[it.pid] == "off") "🫣 " else "") + it.avatar + " " + it.label } ?: m.fromName
                        val whom = if (m.to.isEmpty()) "" else " 🔒 → " + (if (m.to == me) "мне" else Party.mates.firstOrNull { it.pid == m.to }?.label ?: "спутнику")
                        Column(
                            Modifier.fillMaxWidth().padding(start = if (own) 28.dp else 0.dp, end = if (own) 0.dp else 28.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (own) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            androidx.compose.material3.Text(Lang.tr(who) + Lang.tr(whom) + " · " + Fmt.dateTime(m.time), fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (m.text.isNotEmpty()) androidx.compose.material3.Text(m.text, fontSize = 14.sp)
                            m.gift?.let { gj ->
                                val g = Gift.from(gj)
                                androidx.compose.material3.Text("🎁 " + g.emoji + " " + Lang.tr(g.name) + " ×" + Money.fmt(g.qty) + " " + Lang.tr(g.unit),
                                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                if (own) {
                                    val st = Squad.offers[m.id]
                                    when {
                                        st == null -> {}
                                        st == "" -> Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("ждёт, пока заберут", fontSize = 12.sp)
                                            TextButton(onClick = {
                                                Squad.cancel(ctx, m.id)?.let { back -> scope.launch { state.receive(back.copy(fromName = "отмена передачи")); push() } }
                                            }) { Text("Отменить") }
                                        }
                                        st == "x" -> Text("отменено, вещь вернулась к тебе", fontSize = 12.sp)
                                        else -> Text("забрал: " + (Party.mates.firstOrNull { it.pid == st }?.label ?: "спутник"), fontSize = 12.sp)
                                    }
                                } else when {
                                    Squad.ended[m.id] == "me" -> Text("✅ у тебя в рюкзаке", fontSize = 12.sp)
                                    Squad.ended[m.id] == "x" -> Text("отправитель отменил", fontSize = 12.sp)
                                    Squad.ended[m.id] != null -> Text("уже забрал другой", fontSize = 12.sp)
                                    m.id in Squad.claims -> Text("⏳ жду подтверждения отправителя", fontSize = 12.sp)
                                    else -> Button(onClick = { Squad.claim(ctx, m.id); push() }) { Text("🤲 Забрать") }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Кому:", fontSize = 12.sp)
                    FilterChip(selected = to.isEmpty(), onClick = { to = "" }, label = { Text("Всем") })
                    mates.forEach { m -> FilterChip(selected = to == m.pid, onClick = { to = m.pid }, label = { androidx.compose.material3.Text("🔒 " + m.label) }) }
                }
                OutlinedTextField(value = text, onValueChange = { text = it.take(1000) }, label = { Text("Сообщение") }, maxLines = 4,
                    modifier = Modifier.fillMaxWidth())
                // A thing from the bag goes with the message; of several alike, as many as chosen
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.foundation.layout.Box {
                        TextButton(onClick = { picking = true }) {
                            val t = thing
                            if (t == null) Text("🎒 Приложить вещь") else androidx.compose.material3.Text("🎁 " + t.emoji + " " + Lang.tr(t.name))
                        }
                        androidx.compose.material3.DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                            if (thing != null) androidx.compose.material3.DropdownMenuItem(text = { Text("✖ Без вещи") }, onClick = { thing = null; picking = false })
                            state.looseStacks().filter { (stock[it.id] ?: 0.0) > 0.0001 }.forEach { i ->
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { androidx.compose.material3.Text(i.emoji + " " + Lang.tr(i.name) + "  ×" + Money.fmt(Math.round((stock[i.id] ?: 0.0) * 10) / 10.0)) },
                                    onClick = { thing = i; count = "1"; picking = false },
                                )
                            }
                        }
                    }
                    thing?.let { t ->
                        if ((stock[t.id] ?: 0.0) > 1.0001) OutlinedTextField(
                            value = count, onValueChange = { v -> count = v.filter { it.isDigit() || it == '.' || it == ',' } },
                            label = { Text("Сколько, ${t.unit}") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                        )
                    }
                }
                Text("Уходит сразу, если спутник рядом на прямой связи; иначе при встрече или через «Страницу для друзей» (зашифровано).", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            val t = thing
            val n = if (t == null) 0.0 else minOf(count.replace(',', '.').toDoubleOrNull() ?: 0.0, stock[t.id] ?: 0.0)
            Button(enabled = mates.isNotEmpty() && (if (t == null) text.isNotBlank() else n > 0.0001), onClick = {
                if (t == null) { Squad.send(ctx, to, text); text = ""; push() }
                else {
                    val words = text; val whom = to
                    text = ""; thing = null
                    scope.launch {
                        state.handOut(t, n, "отправил через чат")
                        Squad.offer(ctx, whom, words, Gift(id = "", to = whom, from = "p:" + me, fromName = Hero.name, name = t.name, cat = t.cat,
                            emoji = t.emoji, unit = t.unit, kcalPer = t.kcalPer, weightG = t.weightG, qty = n, time = System.currentTimeMillis()))
                        Sfx.play(Sfx.Kind.GIVE)
                        push()
                    }
                }
            }) { Text("Отправить", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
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
                    val list = rows.filter { it.optString(4) == c.name }
                    if (list.isEmpty()) return@forEach
                    Text("${c.emoji} ${c.label}", fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    list.forEach { r ->
                        val q = r.optDouble(2, 1.0)
                        androidx.compose.material3.Text(r.optString(0) + " " + Lang.tr(r.optString(1)) +
                            (if (q > 1.0001 || c.consumable) "  ×" + Money.fmt(Math.round(q * 10) / 10.0) + " " + Lang.tr(r.optString(3)) else ""), fontSize = 13.sp)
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
        OutlinedTextField(value = title, onValueChange = { title = it.take(40); Party.setTitle(ctx, title) }, label = { Text("Название отряда") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        @Composable fun line(label: String, on: Boolean, set: (Boolean) -> Unit) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
                androidx.compose.material3.Switch(checked = on, onCheckedChange = { set(it); Near.flush() })
            }
        }
        line("📍 Передавать отряду мои координаты", Squad.shareLoc) { Squad.setShareLoc(ctx, it) }
        line("🚩 Показывать мои вещи на земле и флажок встречи", Squad.shareMarks) { Squad.setShareMarks(ctx, it) }
        line("🎒 Показывать мою раскладку всему отряду", Squad.shareAll) { Squad.setShareAll(ctx, it) }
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

/** TEMP: replaced by the full-screen chat. */
@Composable
fun ChatScreen(state: AppState, onClose: () -> Unit) = ChatDialog(state, onClose)
