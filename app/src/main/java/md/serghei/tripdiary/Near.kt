package md.serghei.tripdiary

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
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
    private val users = HashSet<String>()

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
    fun acquire(ctx: Context, who: String) { users += who; start(ctx) }
    fun release(who: String) { users -= who; if (users.isEmpty()) stop() }
    fun restart(ctx: Context) { stop(); if (users.isNotEmpty()) start(ctx) }

    private fun start(ctx: Context) {
        if (client != null) return
        val c = ctx.applicationContext
        Party.load(c)
        Drops.load(c)
        Squad.load(c)
        val mates = Party.mates.filter { it.secret.isNotBlank() }
        when {
            !enabled(c) -> { status = "выключено"; return }
            mates.isEmpty() -> { status = "нет спутников с ключом — обменяйтесь приглашениями"; return }
            !hasPermissions(c) -> { status = "нужны разрешения «Устройства поблизости» и «Местоположение»"; return }
        }
        app = c
        val cl = Nearby.getConnectionsClient(c)
        client = cl
        val me = Party.myPid(c)
        status = "ищу спутников рядом…"
        cl.startAdvertising(me, SERVICE, lifecycle, AdvertisingOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
            .addOnFailureListener { status = "не удалось включить: ${it.message ?: it.javaClass.simpleName}" }
        cl.startDiscovery(SERVICE, discovery, DiscoveryOptions.Builder().setStrategy(Strategy.P2P_CLUSTER).build())
            .addOnFailureListener { status = "не удалось включить поиск: ${it.message ?: it.javaClass.simpleName}" }
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 30_000)
    }

    fun stop() {
        handler.removeCallbacks(tick)
        client?.let { it.stopAdvertising(); it.stopDiscovery(); it.stopAllEndpoints(); status = "остановлено" }
        client = null
        linked.clear(); asking.clear()
    }

    private fun mateByPid(pid: String) = Party.mates.firstOrNull { it.secret.isNotBlank() && it.pid == pid }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            val c = app ?: return
            if (info.serviceId != SERVICE || mateByPid(info.endpointName) == null) return
            // Both sides see each other; only one of them calls, or the requests collide
            val me = Party.myPid(c)
            if (me < info.endpointName) client?.requestConnection(me, id, lifecycle)
        }
        override fun onEndpointLost(id: String) {}
    }

    private val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            // Only phones that advertise a known companion's id; the content is checked by the key anyway
            if (mateByPid(info.endpointName) != null) {
                asking[id] = info.endpointName
                client?.acceptConnection(id, payloads)
            } else client?.rejectConnection(id)
        }
        override fun onConnectionResult(id: String, result: ConnectionResolution) {
            val pid = asking.remove(id)
            val mate = pid?.let { mateByPid(it) }
            if (result.status.isSuccess && mate != null) {
                linked[id] = mate
                describe()
                send(id, mate)
            }
        }
        override fun onDisconnected(id: String) { linked.remove(id); describe() }
    }

    private fun describe() {
        status = if (linked.isEmpty()) "ищу спутников рядом…"
        else "на связи: " + linked.values.joinToString { "${it.avatar} ${it.label}" }
    }

    private val tick = object : Runnable {
        override fun run() {
            for ((id, mate) in linked) send(id, mate)
            handler.postDelayed(this, 30_000)
        }
    }

    /** Send our state to everyone in reach right now: a thing handed over arrives without waiting for the next tick. */
    fun flush() { handler.post { for ((id, mate) in linked) send(id, mate) } }
    fun inReach(mate: Mate) = mate.pid.isNotBlank() && linked.values.any { it.pid == mate.pid }

    /** Our state for one companion: who we are, where we are, and what we hand over to them. */
    private fun send(endpoint: String, mate: Mate) {
        val c = app ?: return
        val fresh = mateByPid(mate.pid) ?: return
        val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 600_000 } ?: Locator.lastKnown(c)
        val o = JSONObject().put("v", 1).put("t", System.currentTimeMillis()).put("n", Hero.name).put("a", Hero.avatar)
        if (loc != null) o.put("lat", loc.latitude).put("lon", loc.longitude).put("lt", loc.time)
        val mine = Party.outbox(c).filter { it.to == fresh.key || it.to == "p:" + fresh.pid }
        if (mine.isNotEmpty()) o.put("g", JSONArray(mine.map { it.toJson() }))
        o.put("dr", Squad.packetFor(c, fresh))
        val bytes = Party.encrypt(Party.pairKey(c, fresh), o.toString().toByteArray(Charsets.UTF_8))
        client?.sendPayload(endpoint, Payload.fromBytes(bytes))
    }

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, payload: Payload) {
            val c = app ?: return
            val mate = linked[id]?.let { mateByPid(it.pid) } ?: return
            val data = payload.asBytes() ?: return
            // Wrong key or tampered data: drop silently
            val plain = Party.decrypt(Party.pairKey(c, mate), data) ?: return
            val o = runCatching { JSONObject(String(plain, Charsets.UTF_8)) }.getOrNull() ?: return
            Party.heard(
                c, mate, o.optString("n"), o.optString("a"),
                if (o.has("lat")) o.getDouble("lat") else null, if (o.has("lon")) o.getDouble("lon") else null,
                o.optLong("lt", o.optLong("t")),
            )
            o.optJSONObject("dr")?.let { Squad.absorb(c, mate, it) }
            o.optJSONArray("g")?.let { a ->
                val known = inbox.map { it.id }.toSet()
                val fresh = (0 until a.length()).map { Gift.from(a.getJSONObject(it)) }
                    .filter { it.id !in known && !Party.isReceived(c, it.id) }
                if (fresh.isNotEmpty()) inbox = inbox + fresh
            }
        }
        override fun onPayloadTransferUpdate(id: String, update: PayloadTransferUpdate) {}
    }
}
