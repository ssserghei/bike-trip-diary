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
class Msg(val id: String, val from: String, val fromName: String, val to: String, val text: String, val time: Long) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("from", from).put("fromName", fromName).put("to", to).put("text", text).put("time", time)
    companion object {
        fun from(o: JSONObject) = Msg(o.getString("id"), o.optString("from"), o.optString("fromName"), o.optString("to"), o.optString("text"), o.optLong("time"))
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
        if (shareAll || pid in allowed) shownBag()?.let { p.put("bag", it) }
        if (pid in asked && pid !in bags) p.put("ask", true)
        val me = Party.myPid(ctx)
        val old = System.currentTimeMillis() - WEEK
        val mine = chat.filter { it.from == me && it.time > old && (it.to.isEmpty() || it.to == pid) }.takeLast(60)
        p.put("m", JSONArray(mine.map { it.toJson() })).put("v", 2)
        meet?.takeIf { System.currentTimeMillis() - it.optLong("t") < 3L * 24 * 3600 * 1000 }?.let { p.put("meet", it) }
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
        runCatching { absorb(ctx, mate, JSONObject(String(plain, Charsets.UTF_8))) }
    }
}

/** The party chat: messages for everybody and private ones, in one list. */
@Composable
fun ChatDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = Party.myPid(ctx)
    val mates = Party.mates.filter { it.secret.isNotBlank() }
    var to by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    val scroll = rememberScrollState()
    LaunchedEffect(Squad.chat.size) { Squad.read(ctx); scroll.scrollTo(Int.MAX_VALUE) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("💬 Чат отряда") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (mates.isEmpty()) Text("В отряде пока нет спутников с ключом. Обменяйтесь приглашениями в Ещё → Отряд.", fontSize = 13.sp)
                Column(Modifier.fillMaxWidth().height(300.dp).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (Squad.chat.isEmpty()) Text("Сообщений пока нет.", fontSize = 13.sp)
                    Squad.chat.forEach { m ->
                        val own = m.from == me
                        val who = if (own) "Я" else Party.mates.firstOrNull { it.pid == m.from }?.let { it.avatar + " " + it.label } ?: m.fromName
                        val whom = if (m.to.isEmpty()) "" else " 🔒 → " + (if (m.to == me) "мне" else Party.mates.firstOrNull { it.pid == m.to }?.label ?: "спутнику")
                        Column(
                            Modifier.fillMaxWidth().padding(start = if (own) 28.dp else 0.dp, end = if (own) 0.dp else 28.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (own) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            androidx.compose.material3.Text(Lang.tr(who) + Lang.tr(whom) + " · " + Fmt.dateTime(m.time), fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            androidx.compose.material3.Text(m.text, fontSize = 14.sp)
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
                Text("Уходит сразу, если спутник рядом на прямой связи; иначе при встрече или через «Страницу для друзей» (зашифровано).", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(enabled = text.isNotBlank() && mates.isNotEmpty(), onClick = {
                Squad.send(ctx, to, text); text = ""
                Near.flush()
                scope.launch { if (Publisher.settings(ctx).enabled) withContext(Dispatchers.IO) { runCatching { Publisher.publish(ctx.applicationContext) } } }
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
