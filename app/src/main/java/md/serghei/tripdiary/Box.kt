package md.serghei.tripdiary

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * This phone's pair of keys for parties entered by a link. Everybody in the party sees the open one, so two
 * members can make a key of their own that the other members cannot.
 */
object Keys {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("party", Context.MODE_PRIVATE)
    private const val B64 = Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING
    fun enc(b: ByteArray): String = Base64.encodeToString(b, B64)
    fun dec(s: String): ByteArray = Base64.decode(s, B64)
    fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
    fun sha(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)

    @Synchronized private fun pair(ctx: Context): Pair<String, String> {
        val p = prefs(ctx)
        val a = p.getString("ec_open", null); val b = p.getString("ec_own", null)
        if (a != null && b != null) return a to b
        val k = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val r = enc(k.public.encoded) to enc(k.private.encoded)
        p.edit().putString("ec_open", r.first).putString("ec_own", r.second).commit()
        return r
    }
    fun open(ctx: Context) = pair(ctx).first

    private val made = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    /** The key of the two of us, or null when [pub] is not a key at all. */
    fun shared(ctx: Context, pub: String): ByteArray? {
        val (open, own) = pair(ctx)
        return made[open + pub] ?: runCatching {
            val f = KeyFactory.getInstance("EC")
            val a = javax.crypto.KeyAgreement.getInstance("ECDH")
            a.init(f.generatePrivate(PKCS8EncodedKeySpec(dec(own))))
            a.doPhase(f.generatePublic(X509EncodedKeySpec(dec(pub))), true)
            sha("rucksaga:pair:".toByteArray() + a.generateSecret())
        }.getOrNull()?.also { made[open + pub] = it }
    }
}

/**
 * The party's mailbox: sealed letters wait there for those who are not near. The phones talk directly first;
 * only what somebody has not confirmed in a few seconds goes here. The server keeps who is in the party and
 * who may let in or remove others, but reads neither names nor words.
 */
object Box {
    /** Where the mailbox lives. Empty until there is one: then nothing of this shows in the app. */
    const val HOST = BuildConfig.MAILBOX
    fun host(ctx: Context): String = prefs(ctx).getString("host", null) ?: HOST
    fun there(ctx: Context) = host(ctx).isNotBlank()

    class Person(val id: String, val role: String, val name: String, val avatar: String, val pub: String, val joined: Long)
    class Asker(val id: String, val name: String, val avatar: String, val pub: String, val time: Long)
    class Invite(val id: String, val key: String, val approve: Boolean, val expires: Long)
    /** A link somebody opened: which party, which invitation, and the key that only the link has. */
    class Link(val party: String, val invite: String, val key: String)
    /** What the link says before one joins. */
    class Offer(val link: Link, val name: String, val by: String, val people: Int, val approve: Boolean, internal val card: JSONObject)
    class Refused(val status: Int, val code: String) : java.io.IOException("$status $code")

    var party by mutableStateOf("")
        private set
    var people by mutableStateOf<List<Person>>(emptyList())
        private set
    var asks by mutableStateOf<List<Asker>>(emptyList())
        private set
    var invite by mutableStateOf<Invite?>(null)
        private set
    /** I asked to be let in and wait for an admin's word: the party's name. */
    var waiting by mutableStateOf<String?>(null)
        private set
    /** The last talk with the mailbox failed. */
    var offline by mutableStateOf(false)
        private set
    /** A link opened in the app, waiting for the answer on the screen. */
    var opened by mutableStateOf<Link?>(null)

    private var keys = mapOf<Int, String>()        // generation → the party's key
    private var gen = 0
    private var ver = 0L; private var seq = 0L
    private var start = 0L                          // when I joined, by the server's clock
    private var shift = 0L                          // the server's clock minus ours
    private var posted by mutableStateOf(setOf<String>())            // my messages that lie in the box: «id» or «id>whom»
    private var filed = setOf<String>()             // my photos and voice that lie there
    private var theirs = setOf<String>()            // companions' files that lie there
    private var heard = mapOf<String, JSONObject>() // «sender» and «sender>me» → what they last told about themselves
    private var pending: JSONObject? = null
    private var told = mapOf<String, String>()      // whom → the print of what I last told
    private var toldCore = mapOf<String, String>()  // the same without «arrived» marks
    private var toldAt = 0L
    private var place = ""

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("box", Context.MODE_PRIVATE)
    val active get() = party.isNotEmpty()
    fun myRole(ctx: Context) = people.firstOrNull { it.id == Party.myPid(ctx) }?.role ?: ""
    fun admin(ctx: Context) = myRole(ctx).let { it == "owner" || it == "admin" }
    /** May this phone change what is one for all: the name, the link. Without a mailbox party anybody may. */
    fun mayRename(ctx: Context) = !active || admin(ctx)
    fun role(pid: String) = people.firstOrNull { it.id == pid }?.role ?: ""
    fun pubOf(pid: String) = people.firstOrNull { it.id == pid }?.pub
    fun has(pid: String) = people.any { it.id == pid }
    fun isFiled(id: String) = id in filed
    /** The words are on their way: they lie in the box for everyone they were said to. */
    fun isPosted(id: String) = id in posted

    /**
     * Was this message for them? Whoever came by the link gets only what is said after they came, and nothing
     * from before I came here myself: that was said to another party.
     */
    fun reaches(m: Msg, mate: Mate): Boolean = !mate.linked || (people.firstOrNull { it.id == mate.pid }?.let { m.time + shift >= maxOf(it.joined, start) } ?: true)

    // ---------- storage ----------

    private fun strs(o: JSONObject, k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
    private fun objs(a: JSONArray?) = a?.let { (0 until it.length()).map { k -> it.getJSONObject(k) } } ?: emptyList()

    @Volatile private var loaded = false
    /** Once in the life of the app: the lock may be held by a round that waits for the network. */
    fun ready(ctx: Context) { if (!loaded) load(ctx) }

    @Synchronized fun load(ctx: Context) {
        loaded = true
        val o = runCatching { JSONObject(prefs(ctx).getString("state", "{}")!!) }.getOrDefault(JSONObject())
        party = o.optString("party"); gen = o.optInt("gen"); ver = o.optLong("v"); seq = o.optLong("s")
        start = o.optLong("start"); shift = o.optLong("shift")
        keys = o.optJSONObject("keys")?.let { k -> k.keys().asSequence().associate { it.toInt() to k.getString(it) } } ?: emptyMap()
        people = objs(o.optJSONArray("people")).map { Person(it.optString("id"), it.optString("role"), it.optString("n"), it.optString("a"), it.optString("pub"), it.optLong("joined")) }
        asks = objs(o.optJSONArray("asks")).map { Asker(it.optString("id"), it.optString("n"), it.optString("a"), it.optString("pub"), it.optLong("time")) }
        invite = o.optJSONObject("invite")?.let { Invite(it.optString("id"), it.optString("key"), it.optBoolean("approve"), it.optLong("expires")) }
        posted = strs(o, "posted"); filed = strs(o, "filed"); theirs = strs(o, "theirs")
        heard = o.optJSONObject("heard")?.let { h -> h.keys().asSequence().associateWith { h.getJSONObject(it) } } ?: emptyMap()
        pending = o.optJSONObject("pending"); waiting = pending?.optString("n")
        told = emptyMap(); toldCore = emptyMap(); toldAt = 0L; place = ""
    }

    private fun save(ctx: Context) {
        val o = JSONObject().put("party", party).put("gen", gen).put("v", ver).put("s", seq).put("start", start).put("shift", shift)
            .put("keys", JSONObject().also { k -> keys.forEach { (g, v) -> k.put(g.toString(), v) } })
            .put("people", JSONArray(people.map { JSONObject().put("id", it.id).put("role", it.role).put("n", it.name).put("a", it.avatar).put("pub", it.pub).put("joined", it.joined) }))
            .put("asks", JSONArray(asks.map { JSONObject().put("id", it.id).put("n", it.name).put("a", it.avatar).put("pub", it.pub).put("time", it.time) }))
            .put("posted", JSONArray(posted.toList().takeLast(600))).put("filed", JSONArray(filed.toList().takeLast(300))).put("theirs", JSONArray(theirs.toList().takeLast(300)))
            .put("heard", JSONObject(heard as Map<*, *>))
        invite?.let { o.put("invite", JSONObject().put("id", it.id).put("key", it.key).put("approve", it.approve).put("expires", it.expires)) }
        pending?.let { o.put("pending", it) }
        prefs(ctx).edit().putString("state", o.toString()).apply()
    }

    // ---------- talking to the server ----------

    private fun token(ctx: Context, p: String) = Keys.enc(Keys.sha("mailbox:$p:${Party.mySecret(ctx)}".toByteArray()))

    private fun call(ctx: Context, p: String, method: String, path: String, body: ByteArray? = null, own: Boolean = true): ByteArray {
        val c = URL("${host(ctx)}/v1/$p$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000; c.readTimeout = 60_000
            c.useCaches = false
            if (own) c.setRequestProperty("Authorization", "Bearer ${Party.myPid(ctx)}.${token(ctx, p)}")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/octet-stream")
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            if (code != 200) {
                val said = runCatching { c.errorStream?.use { String(it.readBytes(), Charsets.UTF_8) } }.getOrNull() ?: ""
                throw Refused(code, runCatching { JSONObject(said).optString("error") }.getOrDefault(""))
            }
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }
    private fun ask(ctx: Context, p: String, method: String, path: String, body: JSONObject? = null, own: Boolean = true) =
        JSONObject(String(call(ctx, p, method, path, body?.toString()?.toByteArray(Charsets.UTF_8), own), Charsets.UTF_8))

    private fun seal(key: ByteArray, o: JSONObject) = Keys.enc(Party.encrypt(key, o.toString().toByteArray(Charsets.UTF_8)))
    private fun unseal(key: ByteArray?, s: String): JSONObject? = runCatching {
        JSONObject(String(Party.decrypt(key!!, Keys.dec(s))!!, Charsets.UTF_8))
    }.getOrNull()
    private fun key(g: Int = gen) = keys[g]?.let { Keys.dec(it) }

    /** Who I am, for the members. The open key is inside as well: the server cannot put another one in its place. */
    private fun card(ctx: Context) = JSONObject().put("n", Hero.name).put("a", Hero.avatar).put("p", Party.myPid(ctx)).put("pub", Keys.open(ctx))
    /** The party's key for one member, made by [ctx]'s owner. */
    private fun wrap(ctx: Context, pub: String, g: Int, k: String): JSONObject? =
        Keys.shared(ctx, pub)?.let { JSONObject().put("by", Keys.open(ctx)).put("d", seal(it, JSONObject().put("g", g).put("k", k))) }

    // ---------- making a party, the link, coming in ----------

    /** Makes a party of my own; whoever is a companion already is called in at the next direct contact. Blocking. */
    @Synchronized fun create(ctx: Context) {
        if (active) return
        val p = prefs(ctx).getString("making", null) ?: Keys.enc(Keys.random(12)).also { prefs(ctx).edit().putString("making", it).commit() }
        val k = prefs(ctx).getString("making_key", null) ?: Keys.enc(Keys.random(32)).also { prefs(ctx).edit().putString("making_key", it).commit() }
        ask(ctx, p, "POST", "/new", JSONObject().put("pub", Keys.open(ctx)).put("card", seal(Keys.dec(k), card(ctx))))
        enter(ctx, p, mapOf(1 to k), 1)
        prefs(ctx).edit().remove("making").remove("making_key").apply()
        sync(ctx)
    }

    private fun enter(ctx: Context, p: String, k: Map<Int, String>, g: Int) {
        party = p; keys = k; gen = g; ver = 0; seq = 0; start = System.currentTimeMillis()
        people = emptyList(); asks = emptyList(); invite = null; posted = emptySet(); filed = emptySet(); theirs = emptySet(); heard = emptyMap()
        pending = null; waiting = null; told = emptyMap()
        save(ctx)
    }

    /** A new link; the one before stops working. Blocking. */
    @Synchronized fun newInvite(ctx: Context, days: Int, approve: Boolean) {
        create(ctx)
        val id = Keys.enc(Keys.random(6)); val lk = Keys.enc(Keys.random(16))
        val o = JSONObject().put("n", Party.title).put("by", "${Hero.avatar} ${Hero.name}")
        // With the admin's consent asked, the link alone opens nothing: the key comes with the consent
        if (!approve) o.put("g", gen).put("k", keys[gen])
        val r = ask(ctx, party, "POST", "/invites", JSONObject().put("id", id).put("days", days).put("approve", approve)
            .put("blob", seal(Keys.sha(Keys.dec(lk)), o)).put("note", seal(key()!!, JSONObject().put("k", lk))))
        invite = Invite(id, lk, approve, r.optLong("expires"))
        save(ctx)
    }

    @Synchronized fun dropInvite(ctx: Context) {
        invite?.let { ask(ctx, party, "DELETE", "/invites/${it.id}") }
        invite = null; save(ctx)
    }

    fun url(ctx: Context): String? = invite?.takeIf { it.key.isNotEmpty() && it.expires > System.currentTimeMillis() + shift }?.let { "${host(ctx)}/o/$party/${it.id}#${it.key}" }

    private val form = Regex("""https?://[A-Za-z0-9.:-]+/o/([A-Za-z0-9_-]{8,64})/([A-Za-z0-9_-]{4,64})(?:\?k=|#)([A-Za-z0-9_-]{16,64})""")
    /** Finds a link to a party in any text. The address must be our mailbox. */
    fun parse(ctx: Context, text: String): Link? = form.find(text)?.takeIf { there(ctx) && it.value.startsWith(host(ctx) + "/") }
        ?.let { Link(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }

    /** Reads what the link offers. Blocking. */
    fun look(ctx: Context, l: Link): Offer {
        val r = ask(ctx, l.party, "GET", "/invite/${l.invite}", own = false)
        val c = unseal(Keys.sha(Keys.dec(l.key)), r.optString("blob")) ?: throw Refused(400, "bad_link")
        return Offer(l, c.optString("n").take(40), c.optString("by").take(40), r.optInt("people"), r.optBoolean("approve"), c)
    }

    /** Joins, or asks to be let in. True when already inside. Blocking. */
    @Synchronized fun join(ctx: Context, f: Offer): Boolean {
        val l = f.link
        val body = JSONObject().put("pub", Keys.open(ctx))
        val lk = Keys.sha(Keys.dec(l.key))
        if (f.approve) {
            body.put("card", seal(lk, card(ctx)))
            pending = JSONObject().put("party", l.party).put("invite", l.invite).put("key", l.key).put("n", f.name)
            val inside = ask(ctx, l.party, "POST", "/invite/${l.invite}", body).optBoolean("joined")
            waiting = f.name; save(ctx)
            return if (inside) letIn(ctx) else false
        }
        val k = f.card.optString("k"); val g = f.card.optInt("g")
        body.put("card", seal(Keys.dec(k), card(ctx)))
        ask(ctx, l.party, "POST", "/invite/${l.invite}", body)
        enter(ctx, l.party, mapOf(g to k), g)
        came(ctx, f.name)
        return true
    }

    private fun came(ctx: Context, name: String) {
        if (name.isNotBlank()) Party.rename(ctx, name, 0L, "")
        Squad.note(ctx, "👋 Ты в отряде" + if (name.isBlank()) "" else " «$name»")
        sync(ctx)
    }

    /** I asked before: was I let in? */
    private fun letIn(ctx: Context): Boolean {
        val w = pending ?: return false
        val p = w.optString("party")
        val inside = try { ask(ctx, p, "GET", "/asked").optBoolean("joined") } catch (e: Refused) {
            if (e.status != 410 && e.status != 404) throw e
            pending = null; waiting = null; save(ctx)
            Drops.tell("🚪 В отряд «${w.optString("n")}» тебя не впустили")
            return false
        }
        if (!inside) return false
        // The key lies sealed twice: with the link's key, that only the admin and I have, and with the key of us two
        val s = ask(ctx, p, "GET", "/sync?v=0&s=0")
        val o = unseal(Keys.sha(Keys.dec(w.optString("key"))), s.optString("wrap"))
        val k = o?.let { unseal(Keys.shared(ctx, it.optString("by")), it.optString("d")) } 
        if (k == null) {
            // The party's key was changed before this phone came for it: only a new link helps
            runCatching { ask(ctx, p, "POST", "/leave", JSONObject()) }
            pending = null; waiting = null; save(ctx)
            Drops.tell("🚪 Ссылка в отряд «${w.optString("n")}» устарела, попроси новую")
            return false
        }
        enter(ctx, p, mapOf(k.optInt("g") to k.optString("k")), k.optInt("g"))
        came(ctx, w.optString("n"))
        return true
    }

    /** A companion we already have calls us into their mailbox: no question is needed, only a try now and then. */
    fun follow(ctx: Context, url: String) {
        val l = parse(ctx, url) ?: return
        val now = System.currentTimeMillis()
        if (now - followed < 60_000) return
        followed = now
        val c = ctx.applicationContext
        hand.post { runCatching { synchronized(this) { if (!active) join(c, look(c, l)) } } }
    }
    private var followed = 0L

    fun stopWaiting(ctx: Context) { waiting = null; hand.post { synchronized(this) { pending = null; save(ctx) } } }

    /** An admin's answer to somebody who asked to be let in. Blocking. */
    @Synchronized fun answer(ctx: Context, a: Asker, yes: Boolean) {
        val body = JSONObject().put("id", a.id).put("yes", yes)
        if (yes) {
            val lk = Keys.sha(Keys.dec(invite?.key ?: throw Refused(410, "link_off")))
            body.put("gen", gen).put("wrap", seal(lk, wrap(ctx, a.pub, gen, keys[gen]!!) ?: throw Refused(400, "bad_key")))
                .put("card", seal(key()!!, JSONObject().put("n", a.name).put("a", a.avatar).put("p", a.id).put("pub", a.pub)))
        }
        ask(ctx, party, "POST", "/answer", body)
        sync(ctx)
    }

    @Synchronized fun setRole(ctx: Context, id: String, role: String) {
        ask(ctx, party, "POST", "/role", JSONObject().put("id", id).put("role", role))
        sync(ctx)
    }

    /** Puts somebody out. The party gets a new key, so what is said later is closed to them. The link stops working. */
    @Synchronized fun expel(ctx: Context, id: String) {
        sync(ctx)
        val k = Keys.enc(Keys.random(32)); val g = gen + 1
        val w = JSONObject(); val c = JSONObject()
        people.filter { it.id != id }.forEach { p ->
            w.put(p.id, (wrap(ctx, p.pub, g, k) ?: throw Refused(400, "bad_key")).toString())
            c.put(p.id, seal(Keys.dec(k), JSONObject().put("n", p.name).put("a", p.avatar).put("p", p.id).put("pub", p.pub)))
        }
        ask(ctx, party, "POST", "/remove", JSONObject().put("id", id).put("gen", g).put("wraps", w).put("cards", c))
        keys = keys + (g to k); gen = g; invite = null; told = emptyMap()
        save(ctx)
        sync(ctx)
    }

    /** Leaves the party; [next] becomes its owner when I was the one. Blocking. */
    @Synchronized fun leave(ctx: Context, next: String? = null) {
        try { ask(ctx, party, "POST", "/leave", JSONObject().also { if (next != null) it.put("next", next) }) }
        catch (e: Refused) { if (e.status != 403 && e.status != 404) throw e }
        forget(ctx)
    }

    private fun forget(ctx: Context) {
        val ids = people.map { it.id }.toSet()
        party = ""; keys = emptyMap(); gen = 0
        people = emptyList(); asks = emptyList(); invite = null; posted = emptySet(); filed = emptySet(); theirs = emptySet(); heard = emptyMap()
        save(ctx)
        Party.mates.filter { it.linked && it.pid in ids }.forEach { Party.remove(ctx, it) }
    }

    // ---------- the round ----------

    /** One round: what is mine goes out, what is new comes in. Blocking; not on the main thread. */
    @Synchronized fun step(ctx: Context) {
        if (!there(ctx)) return
        if (pending != null) letIn(ctx)
        if (!active) return
        // What has come goes first: it may bring new members and a new key, and the marks «arrived» go with the rest
        sync(ctx)
        if (!active || gen !in keys) return
        push(ctx)
        fetch(ctx)
    }

    private fun mates() = Party.mates.filter { it.pid.isNotEmpty() && has(it.pid) }

    private fun push(ctx: Context) {
        val me = Party.myPid(ctx)
        val now = System.currentTimeMillis()
        val all = mates()
        for (m in Squad.chat) {
            if (m.from != me || m.system || now - m.time > WEEK) continue
            // Whoever is near gets a few seconds to take it directly and to say so
            val left = all.filter { (m.to.isEmpty() || m.to == it.pid) && reaches(m, it) && (Squad.acks[it.pid] ?: 0L) < m.time }
            if (left.isNotEmpty() && (now - m.time > DIRECT || left.none { it.pid in Near.reach })) {
                // What was said before this party had a mailbox goes only to those it was said to
                if (m.to.isEmpty() && m.time + shift < start) left.forEach { letter(ctx, m, it.pid) } else letter(ctx, m, m.to)
            }
            if (m.media != null && m.id !in filed && Media.far(ctx)) {
                val lack = all.filter { (m.to.isEmpty() || m.to == it.pid) && reaches(m, it) && it.pid !in (Squad.got[m.id] ?: emptySet()) }
                if (lack.isEmpty() || (now - m.time < Media.GRACE && lack.any { it.pid in Near.reach })) continue
                val f = Media.sealedOf(ctx, m) ?: continue
                try { call(ctx, party, "PUT", "/file/${f.first}?to=${m.to}", f.second) }
                catch (e: Refused) { if (e.status !in listOf(409, 413, 507)) throw e }
                filed = filed + m.id
                save(ctx)
            }
        }
        tell(ctx)
    }

    private fun letter(ctx: Context, m: Msg, to: String) {
        val mark = if (to == m.to) m.id else "${m.id}>$to"
        if (mark in posted) return
        val k = (if (to.isEmpty()) key() else pubOf(to)?.let { Keys.shared(ctx, it) }) ?: return
        ask(ctx, party, "POST", "/letter", JSONObject().put("gen", gen).put("to", to).put("body", seal(k, m.toJson())))
        posted = posted + mark
        save(ctx)
    }

    /** My own state: what I have read, my signs, my place. It lies in one slot, so a new one replaces the old. */
    private fun tell(ctx: Context) {
        val now = System.currentTimeMillis()
        val at = Recorder.lastLocation?.takeIf { now - it.time < 600_000 } ?: Locator.lastKnown(ctx)
        // In a big party «arrived» marks would be the main traffic: there they wait for company
        val marksWait = people.size > 12 && now - toldAt < 120_000
        val spot = at?.let { "%.3f %.3f".format(java.util.Locale.US, it.latitude, it.longitude) } ?: ""
        // A place that moves is told about every minute and a half, not at every step
        if (spot != place && now - toldAt > 90_000) place = spot
        for ((to, o) in Squad.boxState(ctx, mates(), filed, at)) {
            val print = if (marksWait) JSONObject(o.toString()).also { it.remove("am"); it.remove("h") }.toString() + (if (Squad.shareLoc) place else "")
                else o.toString() + (if (Squad.shareLoc) place else "")
            if (marksWait && toldCore[to] == print) continue
            if (to.isNotEmpty() && o.length() == 0 && to !in told) { told = told + (to to print); continue }
            if (told[to] == print) continue
            val k = (if (to.isEmpty()) key() else pubOf(to)?.let { Keys.shared(ctx, it) }) ?: continue
            val full = JSONObject(o.toString()).put("t", now)
            if (at != null && o.optString("loc") == "on") full.put("lat", at.latitude).put("lon", at.longitude).put("lt", at.time)
            ask(ctx, party, "PUT", "/state", JSONObject().put("gen", gen).put("to", to).put("body", seal(k, full)))
            told = told + (to to o.toString() + (if (Squad.shareLoc) place else "")); toldAt = now
            toldCore = toldCore + (to to JSONObject(o.toString()).also { it.remove("am"); it.remove("h") }.toString() + (if (Squad.shareLoc) place else ""))
        }
    }

    /** Takes what is new. True when there were letters. */
    private fun sync(ctx: Context): Boolean {
        var news = false
        val me = Party.myPid(ctx)
        for (round in 0 until 20) {
            val r = try { ask(ctx, party, "GET", "/sync?v=$ver&s=$seq") } catch (e: Refused) {
                if (e.code != "not_member" && e.code != "no_party") throw e
                val name = Party.title
                forget(ctx)
                Drops.tell(if (name.isBlank()) "🚪 Ты больше не в отряде" else "🚪 Ты больше не в отряде «$name»")
                return false
            }
            shift = r.optLong("now") - System.currentTimeMillis()
            if (r.has("people")) members(ctx, r)
            // Without the current key nothing of this can be read: keep the place and come back
            if (gen !in keys) { save(ctx); return false }
            for (l in objs(r.optJSONArray("letters"))) {
                val from = l.optString("from")
                val mate = Party.mates.firstOrNull { it.pid == from } ?: continue
                val k = if (l.optString("to").isEmpty()) key(l.optInt("gen")) else pubOf(from)?.let { Keys.shared(ctx, it) }
                val m = unseal(k, l.optString("body")) ?: continue
                if (m.optString("from") != from) continue
                Squad.absorb(ctx, mate, JSONObject().put("m", JSONArray().put(m)))
                news = true
            }
            val changed = LinkedHashSet<String>()
            for (s in objs(r.optJSONArray("states"))) {
                val from = s.optString("from"); val one = s.optString("to").isNotEmpty()
                val k = if (one) pubOf(from)?.let { Keys.shared(ctx, it) } else key(s.optInt("gen"))
                val o = unseal(k, s.optString("body")) ?: continue
                heard = heard + ((if (one) "$from>" else from) to o); changed += from
            }
            for (from in changed) hear(ctx, from, me)
            ver = r.optLong("v"); seq = r.optLong("s")
            save(ctx)
            if (!r.optBoolean("more")) break
        }
        return news
    }

    /** Puts together what a companion told everybody and what they told only me. */
    private fun hear(ctx: Context, from: String, me: String) {
        val mate = Party.mates.firstOrNull { it.pid == from } ?: return
        val all = heard[from]; val one = heard["$from>"]
        if (all == null) return
        val p = JSONObject(all.toString())
        one?.keys()?.forEach { k ->
            val was = p.opt(k); val v = one.get(k)
            when {
                v is JSONArray && was is JSONArray -> for (i in 0 until v.length()) was.put(v.get(i))
                v is JSONObject && was is JSONObject && k in setOf("l", "o") -> v.keys().forEach { was.put(it, v.get(it)) }
                k == "t" -> p.put("t", maxOf(p.optLong("t"), one.optLong("t")))
                else -> p.put(k, v)
            }
        }
        p.optJSONObject("am")?.takeIf { it.has(me) }?.let { p.put("a", it.optLong(me)) }
        p.optJSONArray("fb")?.let { a -> theirs = theirs + (0 until a.length()).map { a.optString(it) } }
        if (role(from) == "member") { p.remove("g"); p.remove("gt") } // the name is the admins' business
        if (p.has("lat") && p.has("lon")) Party.far(ctx, from, p.getDouble("lat"), p.getDouble("lon"), p.optLong("lt"))
        p.optJSONArray("gifts")?.let { Near.gifts(ctx, it) }
        Squad.absorb(ctx, mate, p)
    }

    private fun members(ctx: Context, r: JSONObject) {
        val me = Party.myPid(ctx)
        val g = r.optInt("gen")
        val rows = objs(r.optJSONArray("people"))
        if (g !in keys) {
            // The key was changed by an admin: it lies sealed for me, by somebody whose open key I know
            val w = runCatching { JSONObject(r.optString("wrap")) }.getOrNull()
            val k = w?.takeIf { x -> people.any { it.pub == x.optString("by") } }?.let { unseal(Keys.shared(ctx, it.optString("by")), it.optString("d")) }
            if (k != null && k.optInt("g") == g) keys = (keys + (g to k.optString("k"))).toList().sortedBy { it.first }.takeLast(4).toMap()
        }
        gen = g
        if (g !in keys) return
        val was = people.associateBy { it.id }
        val now = rows.mapNotNull { p ->
            val id = p.optString("id")
            val c = unseal(key(), p.optString("card"))
            // A card that does not open is not a member for us; one who changed the key under the same id neither
            if (c == null || c.optString("p") != id || c.optString("pub").isEmpty() || was[id]?.let { it.pub != c.optString("pub") } == true) was[id]
            else Person(id, p.optString("role"), c.optString("n").take(40), c.optString("a", "🚴").take(16), c.optString("pub"), p.optLong("joined"))
        }
        people = now
        now.firstOrNull { it.id == me }?.let { start = it.joined }
        now.filter { it.id != me }.forEach { p ->
            if (Party.addLinked(ctx, p.id, p.name, p.avatar, p.pub) && was.isNotEmpty()) Squad.note(ctx, "👋 ${p.avatar} ${p.name} в отряде")
        }
        (was.keys - now.map { it.id }.toSet()).forEach { id ->
            heard = heard - id - "$id>"
            Party.mates.firstOrNull { it.pid == id && it.linked }?.let { Party.remove(ctx, it); Squad.note(ctx, "🚪 ${it.avatar} ${it.label} больше не в отряде") }
        }
        if (admin(ctx)) {
            val i = r.optJSONObject("invite")
            invite = i?.let { x ->
                val k = invite?.takeIf { it.id == x.optString("id") }?.key?.ifEmpty { null } ?: unseal(key(), x.optString("note"))?.optString("k") ?: ""
                Invite(x.optString("id"), k, x.optInt("approve") == 1, x.optLong("expires"))
            }
            val lk = invite?.key?.takeIf { it.isNotEmpty() }?.let { Keys.sha(Keys.dec(it)) }
            val before = asks.map { it.id }.toSet()
            asks = objs(r.optJSONArray("asks")).mapNotNull { a ->
                val c = unseal(lk, a.optString("card")) ?: return@mapNotNull asks.firstOrNull { it.id == a.optString("id") }
                if (c.optString("p") != a.optString("id")) null
                else Asker(a.optString("id"), c.optString("n").take(40), c.optString("a", "🚴").take(16), c.optString("pub"), a.optLong("time"))
            }
            asks.filter { it.id !in before }.forEach { Drops.tell("✋ ${it.avatar} ${it.name} просится в отряд") }
        } else { asks = emptyList(); invite = null }
        // My name or picture has changed: the others learn it from the card
        now.firstOrNull { it.id == me }?.let { if (Hero.name.isNotBlank() && (it.name != Hero.name.take(40) || it.avatar != Hero.avatar)) runCatching {
            ask(ctx, party, "PUT", "/card", JSONObject().put("card", seal(key()!!, card(ctx))))
            people = people.map { p -> if (p.id == me) Person(p.id, p.role, Hero.name.take(40), Hero.avatar, p.pub, p.joined) else p }
        } }
    }

    private fun fetch(ctx: Context) {
        for (mate in mates()) for (m in Media.lacking(mate.pid)) {
            if (m.id !in theirs) continue
            val name = Media.nameOf(m) ?: continue
            val data = try { call(ctx, party, "GET", "/file/$name") } catch (e: Refused) { if (e.status == 404) theirs = theirs - m.id; continue }
            Media.arrived(ctx, m, data)
        }
    }

    // ---------- the rhythm ----------

    /** The chat is on the screen: look more often. */
    @Volatile var watching = false
    private const val WEEK = 7L * 24 * 3600 * 1000
    /** How long a companion in reach has to take a message directly. */
    private const val DIRECT = 5_000L
    private val hand: Handler by lazy { Handler(HandlerThread("mailbox").apply { start() }.looper) }
    private var fails = 0
    private var app: Context? = null

    /** The requests are counted for all parties together, so a closed chat asks rarely. */
    private fun pause(): Long = when {
        fails > 0 -> minOf(300_000L, 10_000L shl minOf(fails, 5))
        watching && Near.watched -> 15_000L
        Near.watched -> 60_000L
        else -> 180_000L
    }

    private val round = object : Runnable {
        override fun run() {
            val c = app ?: return
            hand.removeCallbacks(this)
            if (!there(c) || !Near.needed || (!active && pending == null)) return
            try { step(c); fails = 0; offline = false }
            catch (e: Refused) {
                // The key was changed a moment ago: the next round has the new one
                if (e.code == "old_key") runCatching { synchronized(Box) { sync(c) } }
                fails++; offline = e.status >= 500
            } catch (e: Exception) { fails++; offline = true }
            hand.postDelayed(this, pause())
        }
    }

    /** Something has changed here: look into the box now, and once more when the direct way has had its time. */
    fun poke(ctx: Context) {
        app = ctx.applicationContext
        if (!there(ctx) || (!active && pending == null)) return
        hand.removeCallbacks(round); hand.postDelayed(round, 700)
        hand.removeCallbacks(late); hand.postDelayed(late, DIRECT + 1_500)
    }
    private val late = Runnable { round.run() }
}
