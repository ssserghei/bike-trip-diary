package md.serghei.tripdiary

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import org.json.JSONArray
import org.json.JSONObject

/**
 * Offline channel of the party: phones of companions that are near each other (Bluetooth,
 * Wi-Fi Direct; no internet) exchange position and handed-over items. Every message is
 * encrypted with the pair's AES-256-GCM key, so a stranger's phone nearby reads nothing.
 * What is visible on air: a random-looking id of each phone.
 */
object Near {
    private const val SERVICE = "md.serghei.rucksaga.party"

    var status by mutableStateOf("выключено")
        private set
    /** Gifts that arrived directly and wait to be put into the bag by the app. */
    var inbox by mutableStateOf<List<Gift>>(emptyList())
        private set

    private var app: Context? = null
    private var client: ConnectionsClient? = null
    private val linked = HashMap<String, Mate>()   // endpoint id → companion
    private val asking = HashMap<String, String>() // endpoint id → advertised pid
    private val handler = Handler(Looper.getMainLooper())
    /** Who needs the channel now: the visible app and/or the recording service. */
    private val users: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("party", Context.MODE_PRIVATE)
    fun enabled(ctx: Context) = prefs(ctx).getBoolean("near", true)
    fun setEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("near", on).apply()
        if (on) restart(ctx) else stop()
    }

    fun permissions(): Array<String> = buildList {
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) {
            add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_ADVERTISE); add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
    }.toTypedArray()

    fun hasPermissions(ctx: Context) =
        permissions().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    fun taken(id: String) { inbox = inbox.filter { it.id != id } }

    /** [who] is "ui" or "rec"; the channel runs while at least one of them needs it. */
    fun acquire(ctx: Context, who: String) {
        if (who == "ui") handler.removeCallbacks(uiGone)
        users += who
        app = ctx.applicationContext
        start(ctx)
        Box.poke(ctx)
    }
    fun release(who: String) {
        // Picking a photo or a glance at another app hides the screen for a moment: the link outlives that
        if (who == "ui") { handler.removeCallbacks(uiGone); handler.postDelayed(uiGone, 60_000) } else drop(who)
    }
    private val uiGone = Runnable { drop("ui") }
    private fun drop(who: String) { users -= who; if (users.isEmpty()) stop() }
    fun restart(ctx: Context) { stop(); if (users.isNotEmpty()) start(ctx) }

    /** Replaced in tests. */
    internal var open: (Context) -> ConnectionsClient = { Nearby.getConnectionsClient(it) }

    private fun start(ctx: Context) {
        if (client != null) return
        val c = ctx.applicationContext
        Party.load(c)
        Drops.load(c)
        Squad.load(c)
        Box.ready(c)
        when {
            !enabled(c) -> { status = "выключено"; return }
            !hasPermissions(c) -> { status = "нужны разрешения «Устройства поблизости» и «Местоположение»"; return }
        }
        app = c
        client = open(c)
        cycles = 0
        describe()
        advertise(); discover()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, TICK)
    }

    private fun advertise() {
        val c = app ?: return
        val cl = client ?: return
        cl.startAdvertising(Party.myPid(c), SERVICE, lifecycle, AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
            .addOnFailureListener { if (client === cl) failed("не удалось включить: ${why(it)}", it) }
    }

    private fun discover() {
        val cl = client ?: return
        searchedAt = now()
        cl.startDiscovery(SERVICE, discovery, DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
            .addOnFailureListener { if (client === cl) failed("не удалось включить поиск: ${why(it)}", it) }
    }

    private fun failed(text: String, e: Exception) {
        if (code(e) == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING || code(e) == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) return
        note(text)
        if (linked.isEmpty()) status = text
    }

    private fun code(e: Exception) = (e as? ApiException)?.statusCode ?: -1
    private fun why(e: Exception) = code(e).let { if (it >= 0) "$it ${ConnectionsStatusCodes.getStatusCodeString(it)}" else e.message ?: e.javaClass.simpleName }
    private fun now() = SystemClock.elapsedRealtime()

    fun stop() {
        handler.removeCallbacks(tick)
        client?.let { it.stopAdvertising(); it.stopDiscovery(); it.stopAllEndpoints(); status = "остановлено"; note("остановлено") }
        client = null
        linked.clear(); asking.clear(); strangers.clear(); reach = emptySet(); pulled.clear()
        seen.clear(); calls.clear(); heardAt.clear()
    }

    /** What happened on the link lately, newest last: the only way to see from outside why two phones do not meet. */
    var log by mutableStateOf<List<String>>(emptyList())
        private set
    private fun note(text: String) {
        val t = java.time.LocalTime.now(Fmt.zone).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss"))
        log = (log + "$t ${Lang.tr(text)}").takeLast(60)
    }

    /** What the owner can mend on this phone, or null when the search is really on. */
    fun trouble(ctx: Context): String? = when {
        !enabled(ctx) -> "Связь рядом выключена"
        !hasPermissions(ctx) -> "Нет разрешений для связи рядом"
        runCatching { ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == false }.getOrDefault(false) -> "Bluetooth выключен"
        runCatching { ctx.getSystemService(LocationManager::class.java)?.isLocationEnabled == false }.getOrDefault(false) -> "Местоположение на телефоне выключено"
        else -> null
    }

    private fun mateByPid(pid: String) = Party.mates.firstOrNull { it.secret.isNotBlank() && it.pid == pid }

    private const val TICK = 10_000L
    /** Phones on air now: endpoint id → advertised pid. */
    private val seen = LinkedHashMap<String, String>()
    private class Call(var tries: Int, var next: Long)
    private val calls = HashMap<String, Call>()
    /** When a link last gave a sign of life. Both sides speak every 30 s, so a long silence means it is dead. */
    private val heardAt = HashMap<String, Long>()
    private var searchedAt = 0L
    private var cycles = 0
    private var beats = 0

    /**
     * Calls every companion seen on air and not linked yet. The system reports a phone once and a call
     * often fails (radio busy, the other phone just woke up), so one attempt is not enough.
     */
    private fun callAround() {
        val c = app ?: return
        val me = Party.myPid(c)
        val t = now()
        for ((id, pid) in seen.entries.reversed().distinctBy { it.value }.map { it.key to it.value }) {
            val mate = mateByPid(pid) ?: continue
            if (linked.values.any { it.pid == pid } || asking.containsKey(id)) continue
            // Both sides see each other; one of them calls first, or the requests collide. The other one waits
            // and calls too: that phone may not see us, or not know us yet (it did not take our invitation)
            val call = calls.getOrPut(id) { Call(0, if (me < pid) t else t + if (pid in Party.confirmed) 25_000 else 6_000) }
            if (t < call.next) continue
            call.tries++
            call.next = t + minOf(60_000L, 10_000L shl minOf(call.tries - 1, 3)) + (Math.random() * 3000).toLong()
            note("зову: ${mate.label}")
            val cl = client ?: return
            cl.requestConnection(me, id, lifecycle).addOnFailureListener { e ->
                if (client !== cl || linked.containsKey(id)) return@addOnFailureListener
                note("не дозвался: ${why(e)}")
                when (code(e)) {
                    // The system holds a link this app has lost track of: let it go and call anew
                    ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT -> if (!asking.containsKey(id)) cl.disconnectFromEndpoint(id)
                    // That phone has left or taken a new address: only a new search finds it
                    ConnectionsStatusCodes.STATUS_ENDPOINT_UNKNOWN -> { seen.remove(id); calls.remove(id); cycles = 0 }
                }
            }
        }
    }

    /** The search goes deaf after a while or a lost link, so while somebody is missing it is started anew, ever more rarely. */
    private fun searchAnew() {
        val t = now()
        val missing = Party.mates.any { m -> m.secret.isNotBlank() && linked.values.none { it.pid == m.pid } }
        if (!missing || asking.isNotEmpty() || pulled.values.any { System.currentTimeMillis() - it < 15_000 }) return
        if (calls.any { (id, call) -> id in seen && call.tries < 3 }) return // calls are going on, the search would spoil them
        val gap = if (linked.isNotEmpty()) 300_000L else minOf(300_000L, 45_000L shl minOf(cycles, 3))
        if (t - searchedAt < gap) return
        cycles++
        val cl = client ?: return
        note("ищу заново")
        cl.stopDiscovery(); seen.clear(); calls.clear()
        if (cycles % 2 == 0) { cl.stopAdvertising(); advertise() }
        discover()
    }

    /** Lets go of links that have been silent for too long, and of calls that never got an answer. */
    private fun dropDead() {
        val t = now()
        linked.keys.filter { t - (heardAt[it] ?: t) > 100_000 }.forEach { note("молчит, разрываю: ${linked[it]?.label}"); cut(it) }
        asking.keys.filter { t - (askedAt[it] ?: 0L) > 40_000 }.forEach { asking.remove(it); askedAt.remove(it); client?.disconnectFromEndpoint(it) }
    }

    private fun cut(id: String) { client?.disconnectFromEndpoint(id); gone(id) }
    private fun gone(id: String) {
        linked.remove(id); pulled.remove(id); strangers.remove(id); heardAt.remove(id); calls.remove(id); cycles = 0
        describe()
    }
    private val askedAt = HashMap<String, Long>()

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            if (app == null || info.serviceId != SERVICE) return
            seen.remove(id); seen[id] = info.endpointName
            mateByPid(info.endpointName)?.let { note("вижу рядом: ${it.label}") }
            callAround()
        }
        override fun onEndpointLost(id: String) { seen.remove(id); calls.remove(id) }
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            // Only phones that advertise a known companion's id; the content is checked by the key anyway
            // A stranger may be somebody who accepted our invitation: we listen to one request to join, nothing more
            asking[id] = info.endpointName; askedAt[id] = now()
            client?.acceptConnection(id, payloads)
        }
        override fun onConnectionResult(id: String, result: ConnectionResolution) {
            val pid = asking.remove(id); askedAt.remove(id)
            val mate = pid?.let { mateByPid(it) }
            if (result.status.isSuccess && mate != null) {
                // The same phone came back under a new address: its old link is dead
                linked.filter { it.key != id && it.value.pid == mate.pid }.keys.forEach { cut(it) }
                linked[id] = mate; heardAt[id] = now(); calls.remove(id); cycles = 0
                note("на связи: ${mate.label}")
                describe()
                if (mate.pid !in Party.confirmed) join(id, mate)
                send(id, mate)
            } else if (result.status.isSuccess && pid != null) strangers[id] = pid
            else if (!result.status.isSuccess && mate != null) note("связь не удалась: ${result.status.statusCode} ${ConnectionsStatusCodes.getStatusCodeString(result.status.statusCode)}")
        }
        override fun onDisconnected(id: String) { linked[id]?.let { note("связь пропала: ${it.label}") }; gone(id) }
    }

    /** Ids of companions in direct reach now, readable from any thread. */
    @Volatile var reach: Set<String> = emptySet()
        private set

    private fun describe() {
        reach = linked.values.map { it.pid }.toSet()
        // Without companions we still listen: whoever accepted our invitation can ask to join when near
        status = if (Party.mates.none { it.secret.isNotBlank() }) "жду тех, кто принял приглашение…"
        else if (linked.isEmpty()) "ищу спутников рядом…"
        else "на связи: " + linked.values.joinToString { "${it.avatar} ${it.label}" }
    }

    private val tick = object : Runnable {
        override fun run() {
            dropDead()
            if (++beats % 3 == 0) for ((id, mate) in linked.toList()) { send(id, mate); pull(id, mate) }
            callAround()
            searchAnew()
            handler.postDelayed(this, TICK)
        }
    }

    /** When a frame about files last came or went on this link: a transfer that goes on is not asked for again. */
    private val pulled = HashMap<String, Long>()

    /** Asks a companion for the photos and voice we still lack; the answers bring the next requests themselves. */
    private fun pull(endpoint: String, mate: Mate) {
        val c = app ?: return
        if (System.currentTimeMillis() - (pulled[endpoint] ?: 0L) < 10_000) return
        val fresh = mateByPid(mate.pid) ?: return
        Media.ask(c, fresh.pid)?.let { frame(endpoint, fresh, it) }
    }

    private fun frame(endpoint: String, mate: Mate, plain: ByteArray) {
        val c = app ?: return
        pulled[endpoint] = System.currentTimeMillis()
        put(endpoint, Party.encrypt(Party.pairKey(c, mate), plain))
    }

    private val strangers = HashMap<String, String>() // endpoint id → advertised id of a phone we do not know

    /** "I accepted your invitation, let me in": readable with the inviter's own secret. */
    private fun join(endpoint: String, mate: Mate) {
        val c = app ?: return
        val o = JSONObject().put("j", 1).put("n", Hero.name).put("a", Hero.avatar).put("s", Party.mySecret(c)).put("r", Party.myRepo(c))
        client?.sendPayload(endpoint, Payload.fromBytes(Party.encrypt(Party.joinKey(mate.secret), o.toString().toByteArray(Charsets.UTF_8))))
    }

    /** The owner let a joiner in: if their phone is still connected, talk to it at once. */
    fun welcome(mate: Mate) {
        handler.post {
            val id = strangers.entries.firstOrNull { it.value == mate.pid }?.key ?: return@post
            strangers.remove(id); linked[id] = mate; heardAt[id] = now(); describe(); send(id, mate)
        }
    }

    /** Send our state to everyone in reach right now: a thing handed over arrives without waiting for the next tick. */
    fun flush() { app?.let { Box.poke(it) }; handler.post { for ((id, mate) in linked.toList()) send(id, mate) } }
    /** Is anybody looking at the app, or only the recording going on, or neither. */
    val watched get() = "ui" in users
    val needed get() = users.isNotEmpty()
    fun inReach(mate: Mate) = mate.pid.isNotBlank() && linked.values.any { it.pid == mate.pid }

    /** Our state for one companion: who we are, where we are, and what we hand over to them. */
    private fun send(endpoint: String, mate: Mate) {
        val c = app ?: return
        val fresh = mateByPid(mate.pid) ?: return
        val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 600_000 } ?: Locator.lastKnown(c)
        val o = JSONObject().put("v", 1).put("t", System.currentTimeMillis()).put("n", Hero.name).put("a", Hero.avatar)
        val st = Squad.locState(c, fresh.pid, loc?.latitude, loc?.longitude)
        if (loc != null && st == "on") o.put("lat", loc.latitude).put("lon", loc.longitude).put("lt", loc.time)
        o.put("loc", st)
        val mine = Party.outbox(c).filter { it.to == fresh.key || it.to == "p:" + fresh.pid }
        if (mine.isNotEmpty()) o.put("g", JSONArray(mine.map { it.toJson() }))
        o.put("dr", Squad.packetFor(c, fresh))
        val bytes = Party.encrypt(Party.pairKey(c, fresh), o.toString().toByteArray(Charsets.UTF_8))
        put(endpoint, bytes)
    }

    private fun put(endpoint: String, bytes: ByteArray) {
        val cl = client ?: return
        cl.sendPayload(endpoint, Payload.fromBytes(bytes)).addOnFailureListener { e ->
            if (client !== cl || !linked.containsKey(endpoint)) return@addOnFailureListener
            note("не отправилось: ${why(e)}")
            // The system no longer knows this link: without this the app would go on talking to nobody
            if (code(e) == ConnectionsStatusCodes.STATUS_ENDPOINT_UNKNOWN || code(e) == ConnectionsStatusCodes.STATUS_NOT_CONNECTED_TO_ENDPOINT) gone(endpoint)
        }
    }

    /** Things handed over to us, from either channel; each is taken once. */
    @Synchronized fun gifts(c: Context, a: JSONArray) {
        val known = inbox.map { it.id }.toSet()
        val fresh = (0 until a.length()).map { Gift.from(a.getJSONObject(it)) }
            .filter { it.id !in known && !Party.isReceived(c, it.id) }
        if (fresh.isNotEmpty()) inbox = inbox + fresh
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, payload: Payload) {
            val c = app ?: return
            val data = payload.asBytes() ?: return
            if (linked.containsKey(id)) heardAt[id] = now()
            strangers[id]?.let { pid ->
                val plain = Party.decrypt(Party.joinKey(Party.mySecret(c)), data) ?: return
                val o = runCatching { JSONObject(String(plain, Charsets.UTF_8)) }.getOrNull() ?: return
                val m = Mate(o.optString("r"), o.optString("n"), o.optString("a", "🚴"), secret = o.optString("s"))
                // The secret must be the one behind the id this phone advertises
                if (o.optInt("j") == 1 && m.secret.isNotBlank() && m.pid == pid) {
                    Party.asked(m)
                    Drops.tell("👥 ${m.avatar} ${m.label} принял твоё приглашение и просится в отряд. Ответь в Ещё → Отряд.")
                }
                return
            }
            val mate = linked[id]?.let { mateByPid(it.pid) } ?: return
            // Wrong key or tampered data: drop silently
            val plain = Party.openFrom(c, mate, data) ?: return
            if (Media.isFrame(plain)) {
                val next = runCatching { Media.answer(c, mate, plain) }.getOrNull()
                // No answer: this side has nothing more to ask for or to give, the next request may go at once
                if (next != null) frame(id, mate, next) else pulled.remove(id)
                return
            }
            val o = runCatching { JSONObject(String(plain, Charsets.UTF_8)) }.getOrNull() ?: return
            Party.confirm(c, mate.pid)
            Party.heard(
                c, mate, o.optString("n"), o.optString("a"),
                if (o.has("lat")) o.getDouble("lat") else null, if (o.has("lon")) o.getDouble("lon") else null,
                o.optLong("lt", o.optLong("t")),
            )
            Squad.heardLoc(mate.pid, o.optString("loc"))
            o.optJSONObject("dr")?.let { Squad.absorb(c, mate, it) }
            pull(id, mate)
            o.optJSONArray("g")?.let { gifts(c, it) }
        }
        override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {}
    }
}
