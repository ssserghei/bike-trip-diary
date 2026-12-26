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
    /** The companion's secret from their invitation; with ours it makes the pair's encryption key. */
    val secret: String = "",
    /** Last time we talked directly (offline), ms. */
    val nearAt: Long = 0,
    /** Where that direct contact happened. */
    val nearLat: Double? = null,
    val nearLon: Double? = null,
) {
    /** Public id, derived from the secret: what the companion's phone advertises nearby. */
    val pid: String get() = when {
        secret.isBlank() -> ""
        linked -> secret.split(':').getOrElse(1) { "" }
        else -> Party.idOf(secret)
    }
    /** Came by the party's link: instead of a secret we know their open key, «ec:id:key». */
    val linked: Boolean get() = secret.startsWith("ec:")
    /** Stable key: the repository, or the id for companions without a page. */
    val key: String get() = repo.ifBlank { "p:$pid" }
    val label: String get() = name.ifBlank { repo.ifBlank { pid } }
}

/** Something handed to a companion. It travels inside the giver's data.json. */
data class Gift(
    val id: String, val to: String, val from: String, val fromName: String,
    val name: String, val cat: ItemCat, val emoji: String, val unit: String,
    val kcalPer: Double?, val weightG: Double?, val qty: Double, val time: Long,
    /** Used up or kept, see [Item.consumable]; an older build does not send it. */
    val consumable: Boolean = cat.consumable,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("to", to).put("from", from).put("fromName", fromName)
        .put("name", name).put("cat", cat.legacy(consumable).name).put("sec", cat.name).put("emoji", emoji).put("unit", unit)
        .put("kcalPer", kcalPer ?: JSONObject.NULL).put("weightG", weightG ?: JSONObject.NULL)
        .put("qty", qty).put("time", time).put("cons", consumable)

    companion object {
        fun from(o: JSONObject) = Gift(
            o.getString("id"), o.optString("to"), o.optString("from"), o.optString("fromName"),
            o.optString("name"), ItemCat.received(o.optString("sec"), o.optString("cat"), o.optString("name")), o.optString("emoji", "🎁"), o.optString("unit", "шт"),
            if (o.isNull("kcalPer")) null else o.optDouble("kcalPer"),
            if (o.isNull("weightG")) null else o.optDouble("weightG"),
            o.optDouble("qty", 1.0), o.optLong("time"),
            o.optBoolean("cons", ItemCat.of(o.optString("cat")).consumable),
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

    /** The party's name, one for all its members: whoever changed it last decides. */
    var title by mutableStateOf("")
        private set
    /** When the name was changed last (0: before names were shared) and by whom. */
    var titleAt = 0L
        private set
    var titleBy = ""
        private set
    fun rename(ctx: Context, t: String, at: Long, by: String) {
        title = t.trim().take(40); titleAt = at; titleBy = by
        prefs(ctx).edit().putString("title", title).putLong("title_at", at).putString("title_by", by).apply()
    }

    /** People who accepted our invitation and ask to be let in (their phone told ours directly). */
    var joiners by mutableStateOf<List<Mate>>(emptyList())
        private set
    fun asked(m: Mate) { if (joiners.none { it.secret == m.secret } && mates.none { it.secret == m.secret }) joiners = joiners + m }
    fun answer(ctx: Context, m: Mate, yes: Boolean): String? {
        joiners = joiners.filter { it.secret != m.secret }
        return if (yes) add(ctx, m) else null
    }

    /** Companions whose phone has answered ours with the pair key: they have us in their party too. */
    var confirmed by mutableStateOf<Set<String>>(emptySet())
        private set
    fun confirm(ctx: Context, pid: String) {
        if (pid in confirmed) return
        confirmed = confirmed + pid
        prefs(ctx).edit().putStringSet("confirmed", confirmed).apply()
    }

    /** The key for a request to join: made from the inviter's secret alone, which the invitation carries. */
    fun joinKey(secret: String): ByteArray = sha("join:$secret")

    fun load(ctx: Context) {
        title = prefs(ctx).getString("title", "") ?: ""
        titleAt = prefs(ctx).getLong("title_at", 0L)
        titleBy = prefs(ctx).getString("title_by", "") ?: ""
        confirmed = prefs(ctx).getStringSet("confirmed", emptySet())!!.toSet()
        val a = JSONArray(prefs(ctx).getString("mates", "[]"))
        mates = (0 until a.length()).map { a.getJSONObject(it) }.map {
            Mate(it.optString("repo"), it.optString("name"), it.optString("avatar", "🚴"),
                if (it.has("lat")) it.getDouble("lat") else null, if (it.has("lon")) it.getDouble("lon") else null,
                it.optLong("seen"), secret = it.optString("secret"), nearAt = it.optLong("nearAt"),
                nearLat = if (it.has("nearLat")) it.getDouble("nearLat") else null,
                nearLon = if (it.has("nearLon")) it.getDouble("nearLon") else null)
        }
    }

    private fun store(ctx: Context, list: List<Mate>) {
        val a = JSONArray()
        list.forEach { m ->
            val o = JSONObject().put("repo", m.repo).put("name", m.name).put("avatar", m.avatar).put("seen", m.seen)
                .put("secret", m.secret).put("nearAt", m.nearAt)
            if (m.lat != null && m.lon != null) o.put("lat", m.lat).put("lon", m.lon)
            if (m.nearLat != null && m.nearLon != null) o.put("nearLat", m.nearLat).put("nearLon", m.nearLon)
            a.put(o)
        }
        prefs(ctx).edit().putString("mates", a.toString()).apply()
        mates = list
    }

    /** Our repository, or "" when the friends' page is not set up (offline-only party). */
    fun myRepo(ctx: Context) = Publisher.settings(ctx).let { if (it.token.isBlank()) "" else it.repo.trim() }

    // ---------- keys ----------

    /** Our own secret, made once; it travels inside invitations. */
    fun mySecret(ctx: Context): String {
        prefs(ctx).getString("secret", null)?.let { return it }
        val b = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val s = Base64.encodeToString(b, Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
        prefs(ctx).edit().putString("secret", s).apply()
        return s
    }

    private fun sha(s: String) = java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
    fun idOf(secret: String): String = sha("id:$secret").take(8).joinToString("") { "%02x".format(it) }
    fun myPid(ctx: Context) = idOf(mySecret(ctx))

    /** AES-256 key shared by us and one companion: both secrets, in a fixed order. */
    fun pairKey(ctx: Context, mate: Mate): ByteArray {
        // A companion who knows us only by the link speaks with the open keys: we answer the same way
        if (mate.linked || mate.pid in open) return openKey(ctx, mate) ?: ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        return oldKey(ctx, mate)
    }
    private val open = java.util.Collections.synchronizedSet(HashSet<String>())
    private fun openKey(ctx: Context, mate: Mate): ByteArray? =
        (if (mate.linked) mate.secret.substringAfterLast(':') else Box.pubOf(mate.pid))?.let { Keys.shared(ctx, it) }

    /** Opens what this companion sent directly, whichever of the two keys it was made with. */
    fun openFrom(ctx: Context, mate: Mate, data: ByteArray): ByteArray? {
        if (!mate.linked) decrypt(oldKey(ctx, mate), data)?.let { open -= mate.pid; return it }
        return openKey(ctx, mate)?.let { decrypt(it, data) }?.also { if (!mate.linked) open += mate.pid }
    }

    private fun oldKey(ctx: Context, mate: Mate): ByteArray {
        val a = mySecret(ctx); val b = mate.secret
        return sha("pair:" + if (a < b) "$a|$b" else "$b|$a")
    }

    fun encrypt(key: ByteArray, plain: ByteArray): ByteArray {
        val iv = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.GCMParameterSpec(128, iv))
        return iv + c.doFinal(plain)
    }

    /** Null when the data was not made with this key or was changed on the way. */
    fun decrypt(key: ByteArray, data: ByteArray): ByteArray? = runCatching {
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        c.init(javax.crypto.Cipher.DECRYPT_MODE, javax.crypto.spec.SecretKeySpec(key, "AES"), javax.crypto.spec.GCMParameterSpec(128, data, 0, 12))
        c.doFinal(data, 12, data.size - 12)
    }.getOrNull()

    /** A direct (offline) message from a companion: fresher position and identity. */
    @Synchronized fun heard(ctx: Context, mate: Mate, name: String, avatar: String, lat: Double?, lon: Double?, time: Long) {
        // The meeting place: the companion's position, or ours if they have no GPS fix
        val here = Recorder.lastLocation ?: Locator.lastKnown(ctx)
        val meetLat = lat ?: here?.latitude
        val meetLon = lon ?: here?.longitude
        store(ctx, mates.map {
            if (it.key != mate.key) it
            else it.copy(
                name = name.ifBlank { it.name }, avatar = avatar.ifBlank { it.avatar },
                lat = lat ?: it.lat, lon = lon ?: it.lon, seen = if (lat != null) time else it.seen,
                nearAt = System.currentTimeMillis(), error = null,
                nearLat = meetLat ?: it.nearLat, nearLon = meetLon ?: it.nearLon,
            )
        })
    }

    /** Text to send to a companion in any messenger. */
    fun invite(ctx: Context): String {
        val o = JSONObject().put("r", myRepo(ctx)).put("n", Hero.name).put("a", Hero.avatar).put("s", mySecret(ctx)).put("g", title)
        val code = Base64.encodeToString(o.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP or Base64.URL_SAFE)
        return "${Hero.avatar} ${Hero.name} зовёт тебя в отряд в Rucksaga.\n" +
            "Открой Rucksaga → Ещё → Отряд → «Добавить спутника» и вставь это сообщение целиком.\n" +
            "VELO-OTRYAD:$code"
    }

    /** Reads an invitation, or a bare "owner/repo", or a github.io page address. */
    fun parse(text: String): Mate? {
        Regex("VELO-OTRYAD:([A-Za-z0-9_=-]+)").find(text)?.let { m ->
            return runCatching {
                val o = JSONObject(String(Base64.decode(m.groupValues[1], Base64.URL_SAFE), Charsets.UTF_8))
                invitedTo = o.optString("g")
                Mate(o.optString("r"), o.optString("n"), o.optString("a", "🚴"), secret = o.optString("s"))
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

    /** The party name read from the last parsed invitation. */
    var invitedTo = ""

    @Synchronized fun add(ctx: Context, m: Mate): String {
        if (m.repo.isBlank() && m.secret.isBlank()) return "В приглашении нет ни страницы, ни ключа"
        if ((m.repo.isNotBlank() && m.repo.equals(myRepo(ctx), ignoreCase = true)) || (m.secret.isNotBlank() && m.secret == mySecret(ctx)))
            return "Это твоё собственное приглашение"
        val old = mates.firstOrNull {
            (m.repo.isNotBlank() && it.repo.equals(m.repo, ignoreCase = true)) || (m.secret.isNotBlank() && (it.secret == m.secret || it.pid == m.pid))
        }
        if (old != null) {
            // A newer invitation: take the key and the page from it
            store(ctx, mates.map { if (it === old) it.copy(secret = m.secret.ifBlank { it.secret }, repo = m.repo.ifBlank { it.repo }, name = m.name.ifBlank { it.name }, avatar = m.avatar) else it })
            return "${m.avatar} ${m.label}: приглашение обновлено"
        }
        store(ctx, mates + m)
        if (title.isBlank() && invitedTo.isNotBlank()) rename(ctx, invitedTo, 0L, "")
        Squad.note(ctx, "👋 ${m.avatar} ${m.label} в отряде")
        return "${m.avatar} ${m.label} вступает в отряд!"
    }

    /** Somebody of the party we are in by the link. Returns true when they are new here. */
    @Synchronized fun addLinked(ctx: Context, pid: String, name: String, avatar: String, pub: String): Boolean {
        val old = mates.firstOrNull { it.pid == pid }
        if (old == null) store(ctx, mates + Mate("", name, avatar, secret = "ec:$pid:$pub"))
        else if (old.name != name || old.avatar != avatar) store(ctx, mates.map { if (it.pid == pid) it.copy(name = name.ifBlank { it.name }, avatar = avatar.ifBlank { it.avatar }) else it })
        confirm(ctx, pid)
        return old == null
    }

    /** News of a companion through the mailbox: a fresher place, if they show it. */
    @Synchronized fun far(ctx: Context, pid: String, lat: Double, lon: Double, time: Long) {
        if (mates.none { it.pid == pid && it.seen < time }) return
        store(ctx, mates.map { if (it.pid == pid) it.copy(lat = lat, lon = lon, seen = time, error = null) else it })
    }

    @Synchronized fun remove(ctx: Context, m: Mate) = store(ctx, mates.filter { it.key != m.key })

    /** Is this gift for us? Addressed by our page or by our id. */
    fun isForMe(ctx: Context, g: Gift): Boolean {
        val repo = myRepo(ctx)
        return (repo.isNotBlank() && g.to.equals(repo, ignoreCase = true)) || g.to == "p:" + myPid(ctx)
    }

    fun isReceived(ctx: Context, id: String) = id in received(ctx)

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
        val got = received(ctx)
        val gifts = ArrayList<Gift>()
        val fresh = mates.map { m ->
            if (m.repo.isBlank()) return@map m // offline-only companion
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
                        if (isForMe(ctx, g) && g.id !in got) gifts += g
                    }
                }
                Squad.unseal(ctx, m, json.optJSONObject("sealed"))
                Media.fetch(ctx, m)
                val seen = last?.optLong("time")?.let { it * 1000 } ?: recent.lastOrNull()?.let { (it[2] * 1000).toLong() } ?: 0L
                val newer = seen > m.seen // a direct offline contact may be fresher than the page
                m.copy(
                    name = prof?.optString("name")?.takeIf { it.isNotBlank() } ?: m.name,
                    avatar = prof?.optString("avatar")?.takeIf { it.isNotBlank() } ?: m.avatar,
                    lat = if (newer) last?.optDouble("lat") ?: recent.lastOrNull()?.get(0) ?: m.lat else m.lat,
                    lon = if (newer) last?.optDouble("lon") ?: recent.lastOrNull()?.get(1) ?: m.lon else m.lon,
                    seen = if (newer) seen else m.seen,
                    tail = recent, error = null,
                )
            } catch (e: Exception) {
                m.copy(error = if (e is java.io.FileNotFoundException) "страница ещё пустая" else "нет связи")
            }
        }
        // People may have come and gone while the pages were being read
        val by = fresh.associateBy { it.key }
        synchronized(this) { store(ctx, mates.map { m -> by[m.key]?.let { if (m.nearAt > it.nearAt || m.seen > it.seen) m else it } ?: m }) }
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
