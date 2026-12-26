package md.serghei.tripdiary

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Loaded(val entries: List<Entry>, val tracks: List<Track>, val items: List<Item>, val moves: List<Move>, val limits: Map<Long, Double>,
                     val fulls: Map<Long, Double>, val order: Map<Long, Int>)

/**
 * What the moves of the bag add up to: [now] is what there is of each thing, [top] what there was right after its
 * last refill. A stock never goes below zero: when more was eaten than was written down, the shelf is simply empty
 * and the next refill starts from nothing.
 */
class Stock(val now: Map<Long, Double>, val top: Map<Long, Double>) {
    companion object {
        /** [moves] in the order they happened. */
        fun of(moves: List<Move>): Stock {
            val now = HashMap<Long, Double>(); val top = HashMap<Long, Double>()
            for (m in moves) {
                val v = Math.round(((now[m.itemId] ?: 0.0) + m.delta).coerceAtLeast(0.0) * 1e6) / 1e6
                now[m.itemId] = v
                if (m.delta > 0 && v > 0.0001) top[m.itemId] = v
            }
            return Stock(now, top)
        }
    }
}

/** What one action in the bag changed, kept for a short while so that «Отменить» can put it back. */
class Undo internal constructor() {
    internal val items = LinkedHashMap<Long, Item>()
    internal val rows = HashMap<Long, List<Db.BagRow>>()
    internal val moves = ArrayList<Long>()
    internal val entries = ArrayList<Long>()
    /** Entries the action removed: they are written again. */
    internal val gone = ArrayList<Entry>()
    /** The same for marks of the search that were never written down. */
    internal val live = ArrayList<Entry>()
    /** Things the action itself created: they go away again. */
    internal val made = ArrayList<Long>()

    /** Several actions taken back as one; of two memories of one thing the earlier wins. */
    operator fun plusAssign(o: Undo?) {
        o ?: return
        o.items.forEach { (k, v) -> if (k !in items) items[k] = v }
        o.rows.forEach { (k, v) -> if (k !in rows) rows[k] = v }
        moves += o.moves; entries += o.entries; made += o.made; gone += o.gone; live += o.live
    }
}

/** One line of a stop marked in the bag: the thing and how much of it is left. [eaten] false: nothing was used, less is simply taken along. */
class StopLine(val item: Item, val left: Double, val eaten: Boolean)

/** One thing of a purchase: [item] with id 0 is a new thing; [qty] was bought (or got for nothing), [eaten] of it on the spot. */
class Bought(val item: Item, val qty: Double, val eaten: Double)

/** What the «Купил в дороге» screen is opened with: a thing and an amount already chosen in the bag, and the tab. */
class BuyAsk(val itemId: Long? = null, val qty: Double? = null, val mode: Int = BOUGHT) {
    companion object { const val BOUGHT = 0; const val WATER = 1; const val FREE = 2 }
}

/** A short message of the app, shown as a strip at the top of the screen. */
class Note(
    val id: Long, val text: String, val undo: Undo? = null,
    /** A photo just taken: the strip shows it and offers to put it into the bestiary. */
    val photo: Entry? = null,
)

/** Everything the screens show, loaded from the database. */
class AppState(context: Context) {
    companion object {
        /** The state the screens are looking at, when the app is open: the recording service writes through it. */
        @Volatile var live: AppState? = null
    }
    init { live = this }
    private val appContext = context.applicationContext
    val db: Db get() = Db.get(appContext)

    /** Work that has to be finished even when the screen or the sheet that began it is closed. */
    private val works = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    fun background(work: suspend () -> Unit) { works.launch { work() } }

    var entries by mutableStateOf<List<Entry>>(emptyList())
        private set
    var tracks by mutableStateOf<List<Track>>(emptyList())
        private set
    /** Increases on every change, so the map knows to redraw. */
    var version by mutableStateOf(0)
        private set

    private val pointCache = HashMap<Long, TrackPoints>()

    private val prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Euro per unit of each currency. */
    var rates by mutableStateOf(
        Money.currencies.associateWith { c -> prefs.getFloat("rate_$c", Money.defaultRates.getValue(c).toFloat()).toDouble() }
    )
        private set

    fun setRate(currency: String, eurPerUnit: Double) {
        prefs.edit().putFloat("rate_$currency", eurPerUnit.toFloat()).apply()
        rates = rates + (currency to eurPerUnit)
    }

    var lastCurrency: String
        get() = prefs.getString("currency", "MDL") ?: "MDL"
        set(v) { prefs.edit().putString("currency", v).apply() }

    fun toEur(list: List<Entry>): Double = list.sumOf { (it.price ?: 0.0) * (rates[it.currency] ?: 0.0) }

    /** Entry being edited (full-screen editor), or null. */
    var editing by mutableStateOf<Entry?>(null)
    /** Messages waiting to be seen, oldest first. The strip at the top shows the last one. */
    var notes by mutableStateOf<List<Note>>(emptyList())
        private set
    private var noteId = 0L

    /** Tells the user something; with [undo] the strip offers «Отменить». */
    @Synchronized fun say(text: String, undo: Undo? = null, photo: Entry? = null) { notes = (notes + Note(++noteId, text, undo, photo)).takeLast(12) }
    @Synchronized fun seen(upTo: Long = Long.MAX_VALUE) { notes = notes.filter { it.id > upTo } }
    /** One message is dealt with; the rest stay. */
    @Synchronized fun seen(note: Note) { notes = notes.filter { it.id != note.id } }

    /** The old way to tell something: every message set here goes to the strip. */
    var message: String?
        get() = null
        set(v) { if (!v.isNullOrBlank()) say(v) }
    /** The party chat is open over everything else. */
    var chatOpen by mutableStateOf(false)
    var inviteOpen by mutableStateOf(false)
    /** The map asks for the bag (a touch on «на сколько хватит» at its top). */
    var openBag by mutableStateOf(false)
    /** The «Купил в дороге» screen is open over everything else. */
    var buy by mutableStateOf<BuyAsk?>(null)
    /** A place the map is asked to show (sent in the chat, a companion picked from a list). */
    var lookAt by mutableStateOf<org.osmdroid.util.GeoPoint?>(null)
    /** The search is open over everything else. */
    var searchOpen by mutableStateOf(false)
    /** A place picked in the search: the map goes there and keeps it until it is closed. */
    var found by mutableStateOf<Found?>(null)
    /** The map has yet to go to [found]; coming back to the map later must not move it again. */
    var goFound by mutableStateOf(false)
    fun show(f: Found) { found = f; goFound = true }
    /** GPX files shared to the app from OsmAnd or a file manager, waiting to be imported. */
    var incoming by mutableStateOf<List<android.net.Uri>>(emptyList())

    // Map position survives switching tabs
    var mapLat: Double? = null
    var mapLon: Double? = null
    var mapZoom: Double = 13.0

    var items by mutableStateOf<List<Item>>(emptyList())
        private set
    var moves by mutableStateOf<List<Move>>(emptyList())
        private set

    suspend fun reload() {
        val l = withContext(Dispatchers.IO) { Loaded(db.entries(), db.tracks(), db.items(), db.moves(), db.limits(), db.fulls(), db.order()) }
        entries = l.entries; tracks = l.tracks; items = l.items; moves = l.moves; limits = l.limits; fulls = l.fulls; order = l.order
        // What companions may be shown: the open layout, one line per thing
        Squad.setBag(appContext, layouts().firstOrNull { it.key == bag }?.name ?: "", kind,
            stacks().map { it to carried(pieces(it)) }.filter { it.second > 0.0001 || !it.first.consumable })
        kmWorn = withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            l.items.filter { it.wearMode == WearMode.KM && it.equippedSince != null }
                .associate { it.id to kmBetween(l.tracks, it.equippedSince!!, now) }
        }
        version++
    }

    // ---------- equipment and wear ----------

    /** Km ridden while each km-wearing item was mounted (current period). */
    var kmWorn by mutableStateOf<Map<Long, Double>>(emptyMap())
        private set

    /** Distance of recorded tracks between two moments. */
    private fun kmBetween(tracks: List<Track>, from: Long, to: Long): Double {
        var m = 0.0
        for (t in tracks) {
            if (t.kind != TrackKind.DONE) continue
            val p = synchronized(pointCache) { pointCache[t.id] } ?: db.points(t.id).also { synchronized(pointCache) { pointCache[t.id] = it } }
            for (i in 1 until p.size) {
                if (p.time[i - 1] < from || p.time[i] > to || p.seg[i] != p.seg[i - 1]) continue
                m += Geo.dist(p.lat[i - 1], p.lon[i - 1], p.lat[i], p.lon[i])
            }
        }
        return m / 1000
    }

    /** What is not shown on the map and in «Впереди»: keys of [showKey]. */
    var hidden by mutableStateOf(
        // Build 70 had a switch of its own for the animals: what was chosen there holds until something is chosen here
        prefs.getStringSet("marks_hidden", null)?.toSet() ?: if (prefs.getBoolean("map_beasts", true)) emptySet() else setOf("own:BEAST")
    )
        private set
    init {
        // Hostels and guest houses were one kind with hotels: who had hidden the hotels does not get the others back
        if (!prefs.getBoolean("hotels_split", false)) {
            if ("place:HOTEL" in hidden) hidden = hidden + listOf("place:HOSTEL", "place:GUEST")
            prefs.edit().putBoolean("hotels_split", true).putStringSet("marks_hidden", hidden).apply()
        }
    }
    fun hide(keys: Collection<String>, on: Boolean) {
        hidden = if (on) hidden + keys else hidden - keys.toSet()
        prefs.edit().putStringSet("marks_hidden", hidden).apply()
    }

    /** What the map shows now: everything, or one sort of places. */
    var focus by mutableStateOf(Focus.entries.firstOrNull { it.name == prefs.getString("marks_focus", "") } ?: Focus.ALL)
        private set
    fun pickFocus(f: Focus) {
        if (f != focus) nearby = emptyList()
        focus = f; prefs.edit().putString("marks_focus", f.name).apply()
        // A choice with all its kinds switched off would show nothing
        if (f.kinds.isNotEmpty() && f.kinds.all { it.key in hidden }) hide(f.kinds.map { it.key }, false)
    }

    /** The panel of the search at the bottom of the map. */
    var marksOpen by mutableStateOf(false)

    /**
     * What the search shows on this piece of the map: marks that are not written down anywhere. They change as the map
     * moves and go away with the choice; pinned ones become marks of the diary. Their ids are negative.
     */
    var nearby by mutableStateOf<List<Entry>>(emptyList())
        private set
    /** There are more places here than are shown. */
    var liveCut by mutableStateOf(false)
        private set
    /** The search files do not know this piece of the map: the internet is asked on a touch only. */
    var liveAsk by mutableStateOf(false)
        private set
    /** The map is asked to look for the chosen kind as after a touch: the choice was made outside of it. */
    var liveWanted by mutableStateOf(false)
    /** Off after everything was swept away, until something is chosen again. */
    private var liveOn = true
    private var liveNo = 0
    private var liveDone = 0
    private var liveId = 0L

    /** Fills the piece of the map on the screen with places of the chosen kinds. [ask]: a touch, so the internet may be asked too. */
    fun lookHere(area: Area, ask: Boolean) {
        val f = focus
        if (f.kinds.isEmpty() || alongRoute) return
        if (ask) liveOn = true else if (!liveOn) return
        val kinds = f.kinds.filter { it.key !in hidden }.toSet()
        if (kinds.isEmpty()) { nearby = emptyList(); return }
        val no = ++liveNo
        background {
            fun stale() = no < liveDone || focus != f || alongRoute || !liveOn || f.kinds.filter { it.key !in hidden }.toSet() != kinds
            try {
                var r = withContext(Dispatchers.IO) { Pois.findIn(appContext, area, kinds, quiet = true) }
                val file = r != null
                if (stale()) return@background
                liveAsk = !file
                if (r == null) {
                    if (!ask || seeking) return@background
                    if (area.across > 150_000) { say("Приблизь карту: на экране слишком большой кусок"); return@background }
                    seeking = true
                    r = try { withContext(Dispatchers.IO) { Pois.findIn(appContext, area, kinds, quiet = false) } } finally { seeking = false }
                    if (stale()) return@background
                    liveAsk = false
                }
                liveDone = no
                liveCut = r!!.cut
                val here = fresh(r.list, null, entries)
                // The internet is not asked at every move, so what it told stays; the files tell everything anew
                nearby = (if (file) emptyList() else nearby.filter { l -> here.none { it.sub == l.sub && it.lat == l.lat && it.lon == l.lon } }) + here.map { it.copy(id = --liveId) }
                if (ask && r.list.isEmpty()) say("Здесь такого нет. Подвинь или отдали карту")
                else if (ask && r.part) say("Нашёл не всё: сервер карт не ответил")
            } catch (e: Exception) {
                if (ask) say(Pois.why(e))
            }
        }
    }

    /** What the typed search shows on the map while it is open. */
    var typed by mutableStateOf<List<Found>>(emptyList())

    /** Where the panel of the map looks for places: on the screen, or along a route. */
    var alongRoute by mutableStateOf(prefs.getBoolean("along_route", false))
        private set
    var alongTrack by mutableStateOf(prefs.getLong("along_track", 0))
        private set
    fun pickArea(route: Boolean, track: Long) {
        if (route) nearby = emptyList()
        alongRoute = route; alongTrack = track
        prefs.edit().putBoolean("along_route", route).putLong("along_track", track).apply()
    }

    /** Places taken away one by one: a new search does not bring them back. */
    var gonePlaces by mutableStateOf(prefs.getStringSet("places_gone", emptySet())!!.toSet())
        private set
    fun forgive(ids: Set<String> = gonePlaces) { gonePlaces = gonePlaces - ids; prefs.edit().putStringSet("places_gone", gonePlaces).apply() }

    fun pin(list: List<Entry>, on: Boolean) = background {
        val (new, old) = list.partition { it.id < 0 }
        withContext(Dispatchers.IO) { db.saveAll(new.map { it.copy(id = 0, pinned = true) }); db.pinEntries(old.map { it.id }, on) }
        val ids = new.map { it.id }.toSet()
        nearby = nearby.filter { it.id !in ids }
        reload()
        say(if (on) "📌 Закрепил: ${list.size}. Они видны всегда" else "📌 Открепил: ${list.size}")
    }

    /** Takes marks off the map, with «Отменить». One picked by a touch ([one]) does not come back with the next search. */
    fun erase(list: List<Entry>, one: Boolean = false) = background {
        if (one) { gonePlaces = gonePlaces + list.filter { it.fromOsm }.map { placeId(it.sub, it.lat!!, it.lon!!) }; forgive(emptySet()) }
        val (seen, kept) = list.partition { it.id < 0 }
        val u = removePlaces(kept)
        if (seen.isNotEmpty()) {
            val ids = seen.map { it.id }.toSet()
            nearby = nearby.filter { it.id !in ids }; u.live += seen
            // Swept away all at once, they must not come back with the next move of the map
            if (!one) liveOn = false
        }
        say(if (one) "🗑 Убрал метку" else "🗑 Убрал меток: ${list.size}", u)
    }

    /** Looks for places of one sort along a route. */
    fun lookAlong(f: Focus, track: Long) {
        val radius = (if (f == Focus.FIX) alongBikes else alongRadius).toDouble()
        look(wanted(f.kinds.toSet())) { k -> Pois.find(appContext, points(track), k, radius, radius) to track }
    }

    /** Kinds switched off in the panel are not looked for; if all of them are, all are switched on again. */
    private fun wanted(kinds: Set<PlaceKind>): Set<PlaceKind> =
        kinds.filter { it.key !in hidden }.toSet().ifEmpty { hide(kinds.map { it.key }, false); kinds }

    private fun look(kinds: Set<PlaceKind>, find: suspend (Set<PlaceKind>) -> Pair<Pois.Result, Long?>) {
        if (seeking) return
        seeking = true
        background {
            try {
                val (r, track) = withContext(Dispatchers.IO) { find(kinds) }
                val new = keep(r.list, track)
                if (new.isNotEmpty()) reload()
                // Each piece is translated by itself: glued together they are not in the dictionary
                say(Lang.tr(when {
                    r.list.isEmpty() -> "Здесь такого нет (источник: ${Lang.tr(r.source)})"
                    else -> "🔎 Нашёл: ${r.list.size}, из них новых: ${new.size}"
                }) + if (r.part) ". " + Lang.tr("Нашёл не всё: сервер карт не ответил") else "")
            } catch (e: Exception) {
                say(Pois.why(e))
            } finally { seeking = false }
        }
    }

    /** Writes found places down, those that are not on the map yet and were not taken away by hand. */
    private suspend fun keep(list: List<Found>, track: Long?): List<Entry> = withContext(Dispatchers.IO) {
        fresh(list, track, db.entries()).also { db.saveAll(it) }
    }

    /** Found places as marks, without those that [all] has already and those taken away by hand. */
    private fun fresh(list: List<Found>, track: Long?, all: List<Entry>): List<Entry> {
        val shown = tracks.filter { it.visible }.map { it.id }.toSet()
        // Points of the route file count too: a spring marked there is not added once more
        val old = all.filter { it.imported && it.hasLocation && (it.pinned || it.trackId == null || if (track != null) it.trackId == track else it.trackId in shown) }
            .groupBy { Math.round(it.lat!! * 500) }
        return list.filter { f ->
            val row = Math.round(f.lat * 500)
            placeId(f.sub, f.lat, f.lon) !in gonePlaces && (row - 1..row + 1).none { r -> old[r]?.any { Pois.same(it.sub, it.lat!!, it.lon!!, f) } == true }
        }.mapNotNull { f ->
            val k = PlaceKind.ofSub(f.sub) ?: return@mapNotNull null
            Entry(type = k.type, sub = f.sub, title = f.name.ifBlank { f.ru }.ifBlank { f.sub }, lat = f.lat, lon = f.lon,
                place = Pois.MARK, imported = true, trackId = track)
        }
    }

    /** What was looked for along a route the last time, and how far from it. */
    var alongKinds by mutableStateOf(
        prefs.getStringSet("along_kinds", null)?.mapNotNull { n -> PlaceKind.entries.firstOrNull { it.name == n } }?.toSet()
            ?: setOf(PlaceKind.WATER, PlaceKind.FOOD, PlaceKind.BIKE)
    )
        private set
    var alongRadius by mutableStateOf(prefs.getInt("along_radius", 1000))
        private set
    /** The same for bicycle shops, which are rare. */
    var alongBikes by mutableStateOf(prefs.getInt("along_bikes", 30_000))
        private set
    fun pickAlong(kinds: Set<PlaceKind>, radius: Int, bikes: Int) {
        alongKinds = kinds; alongRadius = radius; alongBikes = bikes
        prefs.edit().putStringSet("along_kinds", kinds.map { it.name }.toSet()).putInt("along_radius", radius).putInt("along_bikes", bikes).apply()
    }

    /** Places along a route are being looked for now. */
    var seeking by mutableStateOf(false)

    /** Finds places along a route and keeps them as imported points of that route. Returns how many are new, by kind. */
    suspend fun findPlaces(trackId: Long, kinds: Set<PlaceKind>, radius: Double, bikes: Double): Pair<Map<PlaceKind, Int>, Pois.Result> {
        val pts = points(trackId)
        val res = withContext(Dispatchers.IO) {
            val r = Pois.find(appContext, pts, kinds, radius, bikes)
            keep(r.list, trackId).groupingBy { PlaceKind.of(it)!! }.eachCount() to r
        }
        // What was just asked for has to be seen
        hide(kinds.map { it.key }, false)
        reload()
        return res
    }

    /** Takes imported points away. They can be put back with «Отменить». */
    suspend fun removePlaces(list: List<Entry>): Undo {
        withContext(Dispatchers.IO) { db.deleteEntries(list.map { it.id }) }
        reload()
        return Undo().also { it.gone += list }
    }

    /** Kilometres of recorded tracks since a moment. */
    suspend fun kmSince(from: Long): Double = withContext(Dispatchers.IO) { kmBetween(tracks, from, System.currentTimeMillis()) }

    fun hoursWorn(i: Item): Double = i.usedH + (i.equippedSince?.let { (System.currentTimeMillis() - it) / 3_600_000.0 } ?: 0.0)
    fun kmRidden(i: Item): Double = i.usedKm + (kmWorn[i.id] ?: 0.0)

    /** Automatic wear in percent of the item's life, or null. */
    fun autoWear(i: Item): Double? {
        val life = i.life?.takeIf { it > 0 } ?: return null
        return when (i.wearMode) {
            WearMode.HOURS -> hoursWorn(i) / life * 100
            WearMode.KM -> kmRidden(i) / life * 100
            WearMode.NONE -> null
        }
    }

    /** The ceiling of the state: manual condition minus wear. Care (a wash) cannot lift the thing above it. */
    fun ceiling(i: Item): Int = (i.condition - (autoWear(i) ?: 0.0)).toInt().coerceIn(0, 100)

    /** Food spoils about twice as fast for every 10 °C above 20 °C, and slower in the cold. */
    private fun heat(): Double = Math.pow(2.0, ((Temperature.celsius ?: 20.0) - 20.0) / 10.0).coerceIn(0.25, 4.0)

    /** Freshness 0..1: clean clothes or fresh food are 1; null — the thing has no freshness. */
    fun freshness(i: Item): Double? {
        val life = i.freshLife?.takeIf { it > 0 } ?: return null
        val gone = if (i.cat == ItemCat.CLOTHES) hoursWorn(i) - i.freshMark
            else i.freshMark + (i.freshAt?.let { (System.currentTimeMillis() - it) / 3_600_000.0 * heat() } ?: 0.0)
        return (1 - gone / life).coerceIn(0.0, 1.0)
    }

    /** State shown to the player: the ceiling, lowered by dirt or spoiling. */
    fun condition(i: Item): Int = (ceiling(i) * (freshness(i) ?: 1.0)).toInt().coerceIn(0, 100)

    /** How far the freshness has gone: 0 fine, 1 on the way (подвявшее яблоко, несвежие носки), 2 gone (гнилое, вонючие). */
    fun spoilStage(i: Item): Int {
        val f = freshness(i) ?: return 0
        return if (i.cat == ItemCat.CLOTHES) (if (f < 0.25) 2 else if (f < 0.5) 1 else 0) else (if (f < 0.3) 2 else if (f < 0.6) 1 else 0)
    }

    /** Wear of clothes that no wash brings back: 1 протёртые, 2 дырявые. Other gear keeps its name and its bar. */
    fun wornStage(i: Item): Int {
        if (i.cat != ItemCat.CLOTHES) return 0
        val c = ceiling(i)
        return if (c < 40) 2 else if (c < 60) 1 else 0
    }

    /** The name of a thing as its state makes it: «Гнилое яблоко», «Вонючие дырявые носки». */
    fun shownName(i: Item): String = Shabby.name(i.name, i.cat, spoilStage(i), wornStage(i))

    /** Below this the thing counts as broken: wash it, repair it (set the state by hand) or throw it away. */
    fun broken(i: Item): Boolean = !i.consumable && condition(i) < 5

    /** Washed: freshness is full again, the wear stays. */
    suspend fun wash(i: Item) {
        withContext(Dispatchers.IO) {
            washNow(i)
        }
        reload()
    }

    private fun washNow(i: Item) {
        db.saveItem(i.copy(freshMark = hoursWorn(i)))
        db.addMove(Move(itemId = i.id, delta = 0.0, kind = "wear", note = "постирал"))
        // A clean, almost unworn piece goes back to its stack
        if (i.equipped || ceiling(i) < 97 || kotlin.math.abs((stock()[i.id] ?: 0.0) - 1.0) > 0.0001) return
        val stack = items.firstOrNull {
            it.id != i.id && !it.equipped && it.name.equals(i.name, true) && it.unit == i.unit && ceiling(it) >= 97 && (freshness(it) ?: 1.0) > 0.98
        } ?: return
        db.addMove(Move(itemId = i.id, delta = -1.0, kind = "wear", note = "в стопку"))
        db.addMove(Move(itemId = stack.id, delta = 1.0, kind = "wear", note = "вернулась чистая"))
        db.archiveItem(i.id)
    }

    /** All pieces of one thing: a stack in the bag plus the ones taken out of it and worn. Food has no pieces. */
    fun pieces(i: Item): List<Item> = if (i.consumable) listOf(i)
        else items.filter { it.cat == i.cat && it.unit == i.unit && it.name.equals(i.name, true) }

    /** The piece that stands for the whole thing in the bag: the best one that is not worn now. */
    fun best(list: List<Item>): Item {
        val st = stock()
        return list.filter { !it.equipped && (st[it.id] ?: 0.0) > 0.0001 }.maxWithOrNull(compareBy({ condition(it) }, { st[it.id] ?: 0.0 }))
            ?: list.first()
    }

    /** Own amounts of shared things in the open layout: item id → how many are taken. */
    var limits by mutableStateOf<Map<Long, Double>>(emptyMap())
        private set

    fun limitOf(g: List<Item>): Double? = g.firstNotNullOfOrNull { limits[it.id] }

    /** What the owner set as a full stock in the open layout: item id → amount. */
    var fulls by mutableStateOf<Map<Long, Double>>(emptyMap())
        private set
    /** Places the owner gave to things in the open layout: item id → place. */
    var order by mutableStateOf<Map<Long, Int>>(emptyMap())
        private set

    /** The amount that counts as 100 % for the stock bar: what was taken along, or what there was after the last refill. */
    fun fullOf(i: Item): Double? = fulls[i.id] ?: count().top[i.id]

    /** How full the stock of a consumable is, in percent of [fullOf]; null when there is nothing to compare with. */
    fun leftPct(i: Item, qty: Double): Int? = fullOf(i)?.takeIf { it > 0.0001 }?.let { (qty / it * 100).toInt().coerceIn(0, 100) }

    /** How much of this very thing can leave the open bag: not more than the layout carries. */
    fun inBag(i: Item): Double {
        val own = stock()[i.id] ?: 0.0
        return (if (i.consumable) carried(listOf(i)) else minOf(own, limitOf(pieces(i)) ?: own)).coerceAtLeast(0.0)
    }

    /** How many of a thing (all its pieces) the open layout carries: its own amount, or all there is. */
    fun carried(g: List<Item>): Double {
        val st = stock()
        val total = g.sumOf { st[it.id] ?: 0.0 }
        return limitOf(g)?.let { minOf(it, total) } ?: total
    }

    /** What of it lies in the bag itself: without the pieces worn now. */
    fun loose(g: List<Item>): Double = (carried(g) - g.count { it.equipped }).coerceAtLeast(0.0)

    suspend fun setLimit(g: List<Item>, qty: Double?) {
        withContext(Dispatchers.IO) { db.setLimit(bag, g.map { it.id }, qty); db.setFull(bag, g.map { it.id }, qty) }
        reload()
    }

    /**
     * Packing: the open layout takes exactly [qty] of the thing, and that is its full stock from now on.
     * More than there is at all: the rest is written down as put in from home.
     */
    suspend fun pack(i: Item, qty: Double): Undo {
        val u = withContext(Dispatchers.IO) { packNow(i, qty) }
        reload()
        return u
    }

    private fun packNow(i: Item, qty: Double): Undo {
        val g = pieces(i)
        val u = snap(g)
        val want = qty.coerceAtLeast(0.0)
        val total = g.sumOf { stock()[it.id] ?: 0.0 }
        if (want > total + 0.0001) {
            refresh(i, want - total)
            u.moves += db.addMove(Move(itemId = i.id, delta = want - total, kind = "add"))
        }
        val ids = g.map { it.id }
        db.setLimit(bag, ids, if (want >= total - 0.0001) null else want)
        db.setFull(bag, ids, want)
        return u
    }

    /**
     * A stop marked in the bag: everything eaten, drunk, used up and put in, written at once and taken back as one.
     * Null: nothing has changed.
     */
    suspend fun stop(lines: List<StopLine>): Undo? {
        val (lat, lon) = here()
        val u = withContext(Dispatchers.IO) {
            val u = Undo()
            var any = false
            lines.forEach { l ->
                val diff = l.left - carried(listOf(l.item))
                if (diff < -0.0001 && l.eaten) { if (takeNow(l.item, -diff, lat, lon, u)) any = true }
                else if (kotlin.math.abs(diff) > 0.0001) { u += packNow(l.item, l.left); any = true }
            }
            u.takeIf { any }
        }
        reload()
        return u
    }

    /** A thing goes to another section of the bag, with all its pieces. In a mixed section it stays what it was. */
    suspend fun moveTo(i: Item, to: ItemCat): Undo {
        val g = pieces(i)
        val u = withContext(Dispatchers.IO) {
            snap(g).also {
                g.forEach { p -> db.saveItem(p.copy(cat = to, consumable = if (to.mixed) p.consumable else to.consumable,
                    emoji = if (p.emoji == p.cat.emoji) to.emoji else p.emoji)) }
            }
        }
        reload()
        items.firstOrNull { it.id == i.id }?.let { Catalog.learn(appContext, it) }
        return u
    }

    /** Takes back the one-time move of things into the new sections: each goes where it lay before. «Отменить» sorts them again. */
    suspend fun unsection(moved: Map<Long, String>): Undo {
        val u = withContext(Dispatchers.IO) {
            val list = db.items(all = true).filter { it.id in moved }
            snap(list).also {
                list.forEach { i ->
                    val old = ItemCat.entries.firstOrNull { it.name == moved[i.id] } ?: return@forEach
                    db.saveItem(i.copy(cat = old, consumable = old.consumable, emoji = if (i.emoji == i.cat.emoji) old.emoji else i.emoji))
                }
            }
        }
        reload()
        return u
    }

    /** The owner's own order of things inside a category of the open layout; an empty list brings back the order by name. */
    suspend fun arrange(groups: List<List<Item>>) {
        withContext(Dispatchers.IO) {
            if (groups.isEmpty()) db.clearOrder(bag)
            else db.setOrder(bag, groups.flatMapIndexed { n, g -> g.map { it.id to n + 1 } }.toMap())
        }
        reload()
    }

    /** Things that can be eaten, thrown away or handed over: what is worn now is not in the bag. */
    fun looseStacks(): List<Item> = stacks().filter { !it.equipped }

    /** The bag as the player sees it: one cell per thing, however many pieces it has. */
    fun stacks(): List<Item> = items.groupBy { if (it.consumable) "#${it.id}" else "${it.cat}|${it.unit}|${it.name.lowercase()}" }
        .values.map { best(it) }

    /** Clothes that are not clean. */
    fun dirty(): List<Item> = items.filter { it.cat == ItemCat.CLOTHES && (freshness(it) ?: 1.0) < 0.9 }

    suspend fun washAll(): Int {
        val list = dirty()
        withContext(Dispatchers.IO) { list.forEach { washNow(it) } }
        reload()
        return list.size
    }

    /** Writes down how much the food has spoiled so far, at the temperature of this moment. */
    suspend fun spoilTick() {
        val now = System.currentTimeMillis()
        val k = heat()
        val due = items.filter { it.cat != ItemCat.CLOTHES && it.freshLife != null && (it.freshAt == null || now - it.freshAt > 600_000) }
        if (due.isEmpty()) return
        withContext(Dispatchers.IO) {
            due.forEach { i -> db.saveItem(i.copy(freshMark = i.freshMark + (i.freshAt?.let { (now - it) / 3_600_000.0 * k } ?: 0.0), freshAt = now)) }
        }
        reload()
    }

    /** "просрочено" / "годно ещё 2 дн" for food and meds close to the date, else null. */
    fun expiryNote(i: Item): String? {
        val e = i.expires ?: return null
        val days = Math.floorDiv(e - System.currentTimeMillis(), 86_400_000L)
        return when {
            e < System.currentTimeMillis() -> "просрочено"
            days <= 3 -> "годно ещё ${days + 1} дн"
            else -> null
        }
    }

    /** Put on or mount. A one-item slot gives its old item back to the bag. */
    suspend fun equip(i: Item, slot: EquipSlot) {
        val (lat, lon) = here()
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            var target = i
            var left = stock()[i.id] ?: 0.0
            if (!i.consumable && left > 1.0001) {
                // A stack (socks ×6): one piece goes on, the rest stays in the bag with its own state
                var stack = i
                if (i.equipped) { stack = parkWorn(i, now); left -= 1 }
                if (left > 1.0001) {
                    val one = stack.copy(id = 0, slot = slot, equippedSince = null)
                    val id = db.saveItem(one)
                    db.linkLike(stack.id, id)
                    db.addMove(Move(itemId = stack.id, delta = -1.0, kind = "wear", note = "взял одну из стопки"))
                    db.addMove(Move(itemId = id, delta = 1.0, kind = "wear", note = "из стопки"))
                    target = one.copy(id = id)
                } else target = stack
            }
            // The same thing is already worn here: they swap, the old one goes back to the bag as it is
            items.filter { it.id != target.id && it.id != i.id && it.equipped && it.slot == slot && it.name.equals(i.name, true) }
                .forEach { unequipNow(it) }
            // Layers: different things can be worn on one place at once
            if (!target.equipped || target.slot != slot) {
                db.saveItem(target.copy(slot = slot, equippedSince = now))
                db.addMove(Move(itemId = target.id, delta = 0.0, kind = "wear", lat = lat, lon = lon,
                    note = if (slot == EquipSlot.BIKE) "поставил на велосипед" else "надел"))
            }
        }
        reload()
    }

    /**
     * A worn stack: the piece that was on the hero becomes a thing of its own in the bag, with its wear and dirt;
     * the stack is clean again. Returns the stack.
     */
    private fun parkWorn(i: Item, now: Long): Item {
        val since = i.equippedSince ?: return i
        val km = if (i.wearMode == WearMode.KM) kmBetween(tracks, since, now) else 0.0
        val id = db.saveItem(i.copy(id = 0, equippedSince = null, usedH = i.usedH + (now - since) / 3_600_000.0, usedKm = i.usedKm + km))
        db.linkLike(i.id, id)
        db.addMove(Move(itemId = i.id, delta = -1.0, kind = "wear", note = "снял, ношеная лежит отдельно"))
        db.addMove(Move(itemId = id, delta = 1.0, kind = "wear", note = "снял"))
        val stack = i.copy(equippedSince = null, condition = 100, usedH = 0.0, usedKm = 0.0, freshMark = 0.0)
        db.saveItem(stack)
        return stack
    }

    /** A named set of things of one class: «Лёгкий», «ПВД», «Автономный». [key] is the bag key in the database. */
    class Layout(val key: String, val name: String)

    /** The hero's class: hiker, cyclist or motorcyclist. Each has its own bags and equipment. */
    var kind by mutableStateOf(Catalog.Kind.entries.firstOrNull { it.name == prefs.getString("class", null) } ?: Catalog.Kind.CYCLIST)
        private set

    /** The layout that is open now. */
    var bag by mutableStateOf((prefs.getString("bag_${kind.name}", null) ?: kind.name).also { Db.kind = it })
        private set

    /** Layouts of a class; the first one always exists and holds what the class had before layouts appeared. */
    fun layouts(k: Catalog.Kind = kind): List<Layout> {
        val saved = prefs.getString("layouts_${k.name}", null)?.lines()?.mapNotNull { l ->
            l.split('\t', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { Layout(it[0], it[1]) }
        }.orEmpty()
        return saved.ifEmpty { listOf(Layout(k.name, "Основная")) }
    }

    private fun saveLayouts(k: Catalog.Kind, list: List<Layout>) {
        prefs.edit().putString("layouts_${k.name}", list.joinToString("\n") { "${it.key}\t${it.name.replace('\t', ' ').replace('\n', ' ')}" }).apply()
    }

    /**
     * Opens another bag: another class or another layout of the same class. The bag that is left stays as it is
     * and waits; things worn there stop wearing out and are put on again on the way back.
     */
    suspend fun openBag(k: Catalog.Kind, key: String) {
        if (k == kind && key == bag) return
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val worn = items.filter { it.equipped }
            worn.forEach { i ->
                val since = i.equippedSince ?: return@forEach
                val km = if (i.wearMode == WearMode.KM) kmBetween(tracks, since, now) else 0.0
                db.saveItem(i.copy(equippedSince = null, usedH = i.usedH + (now - since) / 3_600_000.0, usedKm = i.usedKm + km))
            }
            prefs.edit().putString("worn_$bag", worn.joinToString(",") { it.id.toString() })
                .putString("class", k.name).putString("bag_${k.name}", key).apply()
            Db.kind = key
            val back = prefs.getString("worn_$key", "").orEmpty().split(",").mapNotNull { it.toLongOrNull() }.toSet()
            db.items().filter { it.id in back && it.slot != null }.forEach { db.saveItem(it.copy(equippedSince = now)) }
        }
        kind = k; bag = key
        reload()
    }

    /** Another class, with the layout that was open there last. */
    suspend fun switchKind(k: Catalog.Kind) {
        val key = prefs.getString("bag_${k.name}", null)?.takeIf { want -> layouts(k).any { it.key == want } } ?: layouts(k).first().key
        openBag(k, key)
    }

    /** A new empty layout of the current class; it is opened at once. */
    suspend fun addLayout(name: String) {
        val l = Layout("${kind.name}#${System.currentTimeMillis()}", name.trim().ifBlank { "Раскладка" })
        saveLayouts(kind, layouts() + l)
        openBag(kind, l.key)
    }

    fun renameLayout(key: String, name: String) {
        if (name.isBlank()) return
        saveLayouts(kind, layouts().map { if (it.key == key) Layout(key, name.trim()) else it })
        version++
    }

    /** Deletes the open layout with its things. The last layout of a class cannot be deleted, only emptied. */
    suspend fun deleteLayout(): Boolean {
        val all = layouts()
        if (all.size < 2) return false
        val gone = bag
        val next = all.first { it.key != gone }
        openBag(kind, next.key)
        withContext(Dispatchers.IO) { db.archiveBag(gone) }
        saveLayouts(kind, all.filter { it.key != gone })
        prefs.edit().remove("worn_$gone").apply()
        reload()
        return true
    }

    /**
     * Takes things out of the open bag, with all their pieces. A thing that also lies in another layout stays there;
     * out of its last layout it is gone for good. Its history in past totals stays.
     */
    suspend fun removeItems(list: List<Item>): Undo {
        val all = list.flatMap { pieces(it) }.distinctBy { it.id }
        val u = withContext(Dispatchers.IO) { snap(all).also { all.forEach { db.unlink(bag, it.id) } } }
        reload()
        return u
    }

    /** Every layout of every class, for moving things between them. */
    fun allLayouts(): List<Pair<Catalog.Kind, Layout>> = Catalog.Kind.entries.flatMap { k -> layouts(k).map { k to it } }

    /** What lies in another bag, one entry per thing. */
    suspend fun itemsOf(key: String): List<List<Item>> = withContext(Dispatchers.IO) {
        db.items(bag = key).groupBy { if (it.consumable) "#${it.id}" else "${it.cat}|${it.unit}|${it.name.lowercase()}" }.values.toList()
    }

    /** The same thing (all its pieces) is shown in one more layout: one record, one state, one stock. */
    suspend fun share(pieces: List<Item>, toBag: String) {
        withContext(Dispatchers.IO) { pieces.forEach { db.link(toBag, it.id) } }
        reload()
    }

    suspend fun unequip(i: Item) {
        withContext(Dispatchers.IO) { unequipNow(i) }
        reload()
    }

    private fun unequipNow(i: Item) {
        val since = i.equippedSince ?: return
        val now = System.currentTimeMillis()
        if (!i.consumable && (stock()[i.id] ?: 0.0) > 1.0001) { parkWorn(i, now); return }
        val km = if (i.wearMode == WearMode.KM) kmBetween(tracks, since, now) else 0.0
        db.saveItem(i.copy(equippedSince = null, usedH = i.usedH + (now - since) / 3_600_000.0, usedKm = i.usedKm + km))
        db.addMove(Move(itemId = i.id, delta = 0.0, kind = "wear", note = if (i.slot == EquipSlot.BIKE) "снял с велосипеда" else "снял"))
    }

    // ---------- inventory ----------

    @Volatile private var counted: Pair<List<Move>, Stock>? = null

    /** The moves added up once for every new list of them: the screens ask for the stock many times in a row. */
    private fun count(): Stock {
        val m = moves
        val c = counted
        if (c != null && c.first === m) return c.second
        return Stock.of(m).also { counted = m to it }
    }

    /** How many units of each item are in the bags now. */
    fun stock(): Map<Long, Double> = count().now

    /** Remembers the things as they are now, before an action changes them. Call on the IO thread. */
    private fun snap(list: List<Item>): Undo = Undo().also { u ->
        list.forEach { i -> u.items[i.id] = i; u.rows[i.id] = db.bagRows(listOf(i.id)) }
    }

    /** Takes an action back: its moves and diary entries are gone, the things and their bag lines are as before. */
    suspend fun undo(u: Undo) {
        withContext(Dispatchers.IO) {
            u.moves.forEach { db.deleteMove(it) }
            u.entries.forEach { db.deleteEntry(it) }
            // A place that is taken back may be found again
            forgive((u.gone + u.live).map { placeId(it.sub, it.lat!!, it.lon!!) }.toSet())
            // Points of a route that was deleted meanwhile have nowhere to return to
            val routes = db.tracks().map { it.id }
            db.saveAll(u.gone.filter { it.trackId == null || it.trackId in routes }.map { it.copy(id = 0) })
            u.items.values.forEach { db.saveItem(it); db.restoreItem(it.id) }
            u.rows.forEach { (id, rows) -> db.putBagRows(listOf(id), rows) }
            u.made.forEach { db.putBagRows(listOf(it), emptyList()); db.archiveItem(it) }
        }
        if (u.live.isNotEmpty() && focus.kinds.isNotEmpty()) { liveOn = true; nearby = nearby + u.live }
        reload()
    }

    /**
     * After [out] of a thing left the open bag for good, on the IO thread: an empty cell of gear is not kept.
     * With [always] the cell of a consumable goes too (thrown away to the last crumb); otherwise it stays as «нет»,
     * to remind of a refill.
     */
    private fun clearCell(i: Item, out: Double, always: Boolean) {
        val g = pieces(i)
        val st = stock()
        val left = (st[i.id] ?: 0.0) - out
        val total = g.sumOf { st[it.id] ?: 0.0 } - out
        val here = carried(g) - out
        if (i.consumable) { if (always && here <= 0.0001) db.unlink(bag, i.id) }
        else if (total <= 0.0001) g.forEach { db.archiveItem(it.id) }
        else {
            if (left <= 0.0001) db.archiveItem(i.id)
            if (here <= 0.0001) g.forEach { db.unlink(bag, it.id) }
        }
    }

    /** A fresh batch of food: an empty shelf starts over, a part-full one gets fresher in proportion. IO thread. */
    private fun refresh(i: Item, qty: Double) {
        if (i.cat == ItemCat.CLOTHES || i.freshLife == null || qty <= 0) return
        val had = (stock()[i.id] ?: 0.0).coerceAtLeast(0.0)
        val cur = items.firstOrNull { it.id == i.id } ?: i
        val now = System.currentTimeMillis()
        val gone = cur.freshMark + (cur.freshAt?.let { (now - it) / 3_600_000.0 * heat() } ?: 0.0)
        db.saveItem(cur.copy(freshMark = gone * had / (had + qty), freshAt = now))
    }

    private fun here(): Pair<Double?, Double?> {
        val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 300_000 } ?: Locator.lastKnown(appContext)
        return loc?.latitude to loc?.longitude
    }

    /**
     * What the owner changed in the Excel table comes into the bags: [edits] of cells, new lines and things whose
     * lines were erased. Everything is written at once and taken back as one.
     */
    suspend fun importTable(s: ExcelSync.Snap, edits: List<TableChange.Edit>, news: List<TableChange.New>, gone: List<String>): Undo {
        val u = withContext(Dispatchers.IO) {
            db.whole {
                val u = Undo()
                val now = System.currentTimeMillis()
                val bags = allLayouts().map { it.second.key }
                edits.groupBy { it.id }.forEach { (id, list) ->
                    val g = s.pieces[id] ?: return@forEach
                    val line = s.table.byId[id] ?: return@forEach
                    u += snap(g)
                    val f = list.associateBy { it.field }
                    val cat = (f["cat"]?.file as? String)?.let { ItemCat.of(it) }
                    val next = g.map { p ->
                        val c = cat ?: p.cat
                        p.copy(
                            name = f["name"]?.file as? String ?: p.name, cat = c, unit = f["unit"]?.file as? String ?: p.unit,
                            emoji = if (cat != null && p.emoji == p.cat.emoji) c.emoji else p.emoji,
                            consumable = if (cat == null || c.mixed) p.consumable else c.consumable,
                            weightG = if ("weight" in f) f["weight"]?.file as? Double else p.weightG,
                            kcalPer = if ("kcal" in f) f["kcal"]?.file as? Double else p.kcalPer,
                            note = if ("note" in f) f["note"]?.file as? String ?: "" else p.note,
                        )
                    }.toMutableList()
                    if (f.keys.any { it != "stock" && !it.startsWith("@") }) { next.forEach { db.saveItem(it) }; Catalog.learn(appContext, next.first()) }
                    val carried = f.filterKeys { it.startsWith("@") }.map { (k, e) -> k.drop(1) to e.file as? Double }.toMap()
                    if ("stock" in f || carried.isNotEmpty()) {
                        val had = line.stock ?: 0.0
                        // More taken into a layout than there is at all: the rest is put in from home
                        val total = maxOf(if ("stock" in f) f["stock"]?.file as? Double ?: 0.0 else had, carried.values.maxOfOrNull { it ?: 0.0 } ?: 0.0)
                        setStock(next, had, total, now, u)
                        val want = line.carry.filterKeys { it !in carried } + carried.filterValues { it != null }.mapValues { it.value!! }
                        bags.forEach { b ->
                            val q = want[b]
                            val ids = next.map { it.id }
                            if (q != null) {
                                if (b !in line.carry) ids.forEach { db.link(b, it) }
                                db.setLimit(b, ids, if (q >= total - 0.0001) null else q)
                                if (b in carried) db.setFull(b, ids, q)
                            } else if (b in line.carry) {
                                if (b == bag) next.filter { it.equipped }.forEach { p ->
                                    db.saveItem(p.copy(equippedSince = null, usedH = hoursWorn(p), usedKm = kmRidden(p)))
                                }
                                ids.forEach { i -> db.putBagRows(listOf(i), db.bagRows(listOf(i)).filter { it.bag != b }) }
                            }
                        }
                    }
                }
                news.forEach { n ->
                    val base = draftOf(n); val name = base.name
                    val cat = n.cat?.let { ItemCat.of(it) } ?: base.cat
                    val unit = n.unit ?: if (cat == base.cat) base.unit else cat.defaultUnit
                    val same = unit == base.unit
                    val i = base.copy(
                        id = 0, name = name, cat = cat, unit = unit, emoji = if (base.emoji == base.cat.emoji) cat.emoji else base.emoji,
                        consumable = if (cat == base.cat) base.consumable else cat.consumable,
                        weightG = n.weight ?: base.weightG.takeIf { same }, kcalPer = n.kcal ?: base.kcalPer.takeIf { same }, note = n.note, freshAt = now,
                        slot = base.slot.takeIf { cat == base.cat }, wearMode = if (cat == base.cat) base.wearMode else WearMode.NONE,
                    )
                    val id = db.saveItem(i)
                    u.made += id
                    val most = n.carry.values.maxOrNull() ?: 0.0
                    // Neither an amount nor a layout: one thing that lies at home
                    val total = maxOf(n.stock ?: if (n.carry.isEmpty() && !i.consumable) 1.0 else 0.0, most)
                    if (total > 0) u.moves += db.addMove(Move(itemId = id, time = now, delta = total, kind = "add", note = "Excel"))
                    db.putBagRows(listOf(id), n.carry.map { (b, q) -> Db.BagRow(b, id, if (q >= total - 0.0001) null else q, q, 0) })
                    Catalog.learn(appContext, i)
                }
                gone.forEach { id ->
                    val g = s.pieces[id] ?: return@forEach
                    u += snap(g)
                    g.forEach { db.putBagRows(listOf(it.id), emptyList()); db.archiveItem(it.id) }
                }
                u
            }
        }
        reload()
        return u
    }

    /** What the app knows about a new thing of the table by its name; an unknown one with calories is food, else it finds its section by its name. */
    fun draftOf(n: TableChange.New): Item {
        val name = n.name.replaceFirstChar { it.titlecase() }
        return Catalog.learned[name.lowercase()] ?: Catalog.like(name)?.let { p -> Catalog.item(p).copy(name = if (p.name.equals(name, true)) p.name else name) }
            ?: (if (n.kcal != null) ItemCat.FOOD else Sections.of(name, ItemCat.GEAR)).let { Item(name = name, cat = it) }
    }

    /** The stock of a thing becomes [total]: pieces that lie in the bag go before the worn ones. */
    private fun setStock(g: List<Item>, had: Double, total: Double, now: Long, u: Undo) {
        val diff = total - had
        if (diff > 0.0001) {
            val i = g.firstOrNull { !it.equipped } ?: g.first()
            // An empty shelf filled again: the food is fresh
            if (had <= 0.0001 && i.freshLife != null && i.cat != ItemCat.CLOTHES) db.saveItem(i.copy(freshMark = 0.0, freshAt = now))
            u.moves += db.addMove(Move(itemId = i.id, time = now, delta = diff, kind = "add", note = "Excel"))
        } else if (diff < -0.0001) {
            var left = -diff
            val st = Stock.of(db.moves()).now
            val rest = g.sortedBy { it.equipped }.map { i ->
                val here = st[i.id] ?: 0.0
                val out = minOf(left, here)
                if (out > 0.0001) { u.moves += db.addMove(Move(itemId = i.id, time = now, delta = -out, kind = "fix", note = "Excel")); left -= out }
                i to here - out
            }
            // Of a stack that got smaller the empty pieces go; of a thing that ran out one stays as «нет»
            val empty = rest.filter { it.second <= 0.0001 }.map { it.first }
            (if (empty.size == rest.size) empty.drop(1) else empty).forEach { db.archiveItem(it.id) }
        }
    }

    suspend fun saveItem(i: Item): Long { val id = withContext(Dispatchers.IO) { db.saveItem(i) }; reload(); return id }

    suspend fun archiveItem(i: Item) { withContext(Dispatchers.IO) { db.unlink(bag, i.id) }; reload() }

    /** Packed from home (no price) or bought on the way (price → also a spending entry). */
    suspend fun putIn(i: Item, qty: Double, price: Double?, currency: String, place: String): Undo {
        val (lat, lon) = here()
        val u = withContext(Dispatchers.IO) {
            val u = snap(listOfNotNull(items.firstOrNull { it.id == i.id }))
            var entryId: Long? = null
            if (price != null) {
                val sub = if (i.cat == ItemCat.FOOD || i.cat == ItemCat.WATER) "Продукты"
                    else if (i.cat == ItemCat.MEDS) "Аптека"
                    else if (i.cat == ItemCat.BIKE) "Ремонт / запчасти" else "Снаряжение / одежда"
                entryId = db.save(Entry(
                    type = EntryType.EXPENSE, sub = sub, title = "Купил: ${i.name} ×${Money.fmt(qty)}",
                    price = price, currency = currency, place = place, lat = lat, lon = lon,
                ))
                lastCurrency = currency
            }
            entryId?.let { u.entries += it }
            refresh(i, qty)
            u.moves += db.addMove(Move(itemId = i.id, delta = qty, kind = if (price != null) "buy" else "add",
                lat = lat, lon = lon, note = place, entryId = entryId))
            u
        }
        reload()
        return u
    }

    /**
     * Bought on the way, got for nothing or filled up: one purchase of several things. What stays goes into the bag
     * (a thing the bag did not know is made) and is its full stock from now on; what was eaten on the spot never saw
     * the bag and goes straight to the diary; the price is written once. [how] is one of [BuyAsk]: bought, water, free.
     */
    suspend fun purchase(list: List<Bought>, price: Double?, currency: String, place: String, how: Int): Undo {
        val (lat, lon) = here()
        val u = Undo()
        val from = place.trim()
        // A thing got for nothing counts for the forager by this note, as it did when it was put in as «нашёл»
        val note = from.ifBlank { if (how == BuyAsk.FREE) Forage.PLACE else "" }
        val mark = when (how) { BuyAsk.FREE -> Forage.FREE; BuyAsk.BOUGHT -> Forage.BOUGHT; else -> "" }
        val stays = list.filter { it.qty - it.eaten > 0.0001 }
        withContext(Dispatchers.IO) {
            var entryId: Long? = null
            if (price != null) lastCurrency = currency
            if (price != null && stays.isNotEmpty()) {
                val first = stays.first().item.cat
                val sub = if (stays.all { it.item.cat == ItemCat.FOOD || it.item.cat == ItemCat.WATER }) "Продукты"
                    else if (first == ItemCat.MEDS) "Аптека" else if (first == ItemCat.BIKE) "Ремонт / запчасти" else "Снаряжение / одежда"
                entryId = db.save(Entry(
                    type = EntryType.EXPENSE, sub = sub, title = "Купил: " + list.joinToString { "${it.item.name} ${qtyText(it.qty, it.item.unit)}" },
                    price = price, currency = currency, place = from, lat = lat, lon = lon,
                ))
                u.entries += entryId
            }
            stays.forEach { b ->
                val put = b.qty - b.eaten
                var i = b.item
                if (i.id == 0L) {
                    val id = db.saveItem(i.copy(freshAt = System.currentTimeMillis()))
                    i = i.copy(id = id); u.made += id
                } else {
                    u += snap(listOfNotNull(items.firstOrNull { it.id == i.id }))
                    // A thing of another layout, or one that was taken out: it lies in this bag again
                    db.restoreItem(i.id); db.link(bag, i.id)
                    refresh(i, put)
                }
                u.moves += db.addMove(Move(itemId = i.id, delta = put, kind = if (price != null) "buy" else "add",
                    lat = lat, lon = lon, note = note, entryId = entryId))
            }
            // The price of a purchase eaten whole sits on its first line; a purchase with things that stay has its own entry
            var pay = price.takeIf { stays.isEmpty() }
            list.filter { it.eaten > 0.0001 }.forEach { b ->
                val i = b.item
                val food = i.cat == ItemCat.FOOD
                val water = i.cat == ItemCat.WATER
                if (!food && !water) return@forEach
                u.entries += db.save(Entry(
                    type = if (water) EntryType.WATER else EntryType.FOOD, sub = mark, title = i.name,
                    kcal = (if (food) Kcal.per(i) else i.kcalPer)?.let { (it * b.eaten).toInt() }?.takeIf { it > 0 || i.kcalPer != null },
                    kcalEst = i.kcalPer == null, waterMl = if (water) mlPer(i)?.let { (it * b.eaten).toInt() } else null,
                    price = pay, currency = currency, place = from, lat = lat, lon = lon,
                ))
                pay = null
            }
        }
        reload()
        return u
    }

    /** Picked on the way and eaten at once, past the bag: a free food entry with rough calories. */
    suspend fun eatFound(name: String, kcal: Int?) {
        val (lat, lon) = here()
        save(Entry(type = EntryType.FOOD, sub = Forage.MARK, title = name, kcal = kcal, place = Forage.PLACE, lat = lat, lon = lon))
    }

    /** A repair done on the road, from the knowledge base. */
    suspend fun repaired(what: String) {
        val (lat, lon) = here()
        save(Entry(type = EntryType.NOTE, sub = Knowledge.REPAIR_MARK, title = "🔧 $what", lat = lat, lon = lon))
    }

    /** Something outside the database changed (knowledge marks): re-check achievements. */
    fun bump() { version++ }

    /** Millilitres in one unit of a drink, when the unit tells it. A bottle counted in pieces cannot be sipped from. */
    fun mlPer(i: Item): Double? = when (i.unit) { "мл" -> 1.0; "л" -> 1000.0; else -> null }

    /** One thing taken out and used, on the IO thread; [u] collects what to take back. False: the bag has none of it. */
    private fun takeNow(i: Item, qty: Double, lat: Double?, lon: Double?, u: Undo): Boolean {
        // The bag cannot give more than it holds
        val out = minOf(qty, inBag(i))
        if (out <= 0.0001) return false
        u += snap(listOf(i))
        // Eaten when it had already gone bad: the diary remembers, and the stamina pays for it
        val bad = if (spoilStage(i) >= 2) Forage.ROTTEN else ""
        val entry = when (i.cat) {
            // Food without calories of its own is counted by a rough guess, or the satiety bar would not notice it
            ItemCat.FOOD -> Entry(type = EntryType.FOOD, title = i.name, sub = bad, note = if (bad.isEmpty()) "" else "Зря.",
                kcal = Kcal.per(i)?.let { (it * out).toInt() }?.takeIf { it > 0 || i.kcalPer != null }, kcalEst = i.kcalPer == null,
                place = "из рюкзака", lat = lat, lon = lon)
            ItemCat.WATER -> Entry(type = EntryType.WATER, title = i.name, sub = bad, note = if (bad.isEmpty()) "" else "Зря.",
                place = "из рюкзака", lat = lat, lon = lon,
                waterMl = mlPer(i)?.let { (it * out).toInt() },
                kcal = i.kcalPer?.let { (it * out).toInt() })
            // Gas of the kitchen and paper of the hygiene section are supplies like any other
            else -> if (i.consumable) Entry(type = EntryType.SUPPLY, title = i.name, qty = out, place = "из рюкзака", lat = lat, lon = lon) else null
        }
        val entryId = entry?.let { db.save(it) }
        entryId?.let { u.entries += it }
        u.moves += db.addMove(Move(itemId = i.id, delta = -out, kind = "use", lat = lat, lon = lon, entryId = entryId))
        // A mounted consumable used again (chain lube applied): its wear starts over
        if (i.equipped) db.saveItem(i.copy(condition = 100, usedH = 0.0, usedKm = 0.0, equippedSince = System.currentTimeMillis()))
        return true
    }

    /**
     * Taken out and used: food and drinks also go to the diary with their calories and volume.
     * Returns what «Отменить» needs, or null when the bag has none of the thing.
     */
    suspend fun take(i: Item, qty: Double): Undo? {
        val (lat, lon) = here()
        val u = withContext(Dispatchers.IO) { Undo().takeIf { takeNow(i, qty, lat, lon, it) } }
        reload()
        return u
    }

    /** Drunk past the bag (a spring, a café, a companion's bottle): only the diary knows. */
    suspend fun drink(ml: Int): Undo {
        val (lat, lon) = here()
        val u = Undo()
        withContext(Dispatchers.IO) { u.entries += db.save(Entry(type = EntryType.WATER, title = "Вода", waterMl = ml, lat = lat, lon = lon)) }
        reload()
        return u
    }

    /** The usual sip for the one-tap button on the map, in millilitres. */
    var sipMl: Int
        get() = prefs.getInt("sip_ml", 250)
        set(v) { prefs.edit().putInt("sip_ml", v.coerceIn(30, 2000)).apply() }
    /** The drink the quick sip is taken from; 0 = the app chooses. */
    var sipItem: Long
        get() = prefs.getLong("sip_item", 0L)
        set(v) { prefs.edit().putLong("sip_item", v).apply() }

    /**
     * The usual helping of a thing for one-touch actions: a piece, a sip, a handful. Of what is kept by weight or
     * volume it is a part of what was taken along: a pinch of pepper from 20 g is not a handful of nuts from 300 g.
     */
    fun portion(i: Item): Double {
        val water = i.cat == ItemCat.WATER
        val full = fullOf(i) ?: 0.0
        fun part(cap: Double, step: Double) = if (full <= 0.0001) cap else (Math.round(full / 4 / step) * step).coerceIn(step, cap)
        return when (i.unit) {
            "мл" -> if (water) sipMl.toDouble() else part(50.0, 5.0)
            "л" -> if (water) sipMl / 1000.0 else part(0.05, 0.005)
            "г" -> part(50.0, 5.0)
            "кг" -> part(0.05, 0.005)
            else -> 1.0
        }
    }

    /**
     * Water (ml) and food energy (kcal) in the open bag, for «на сколько хватит». Food without calories of its own
     * counts by a rough guess. Null: the bag has no cell of food or drink at all, so there is nothing to tell.
     */
    fun carriedSupply(): Pair<Double, Double>? {
        val list = items.filter { it.cat == ItemCat.FOOD || it.cat == ItemCat.WATER }
        if (list.isEmpty()) return null
        return list.filter { it.cat == ItemCat.WATER }.sumOf { (mlPer(it) ?: 0.0) * carried(listOf(it)) } to
            list.sumOf { (Kcal.per(it) ?: 0.0) * carried(listOf(it)) }
    }

    /** Drinks that can be sipped: the amount in millilitres is known and there is some in the open bag. */
    fun drinks(): List<Item> = items.filter { it.cat == ItemCat.WATER && mlPer(it) != null && carried(listOf(it)) > 0.0001 }

    /** What the quick sip drinks from: the owner's choice, else plain water, else the fullest drink. */
    fun sipSource(): Item? {
        val all = drinks()
        fun ml(i: Item) = carried(listOf(i)) * (mlPer(i) ?: 0.0)
        return all.firstOrNull { it.id == sipItem }
            ?: all.filter { "вод" in it.name.lowercase() || "water" in it.name.lowercase() || "apă" in it.name.lowercase() }.maxByOrNull { ml(it) }
            ?: all.maxByOrNull { ml(it) }
    }

    /** One tap on the map: the usual sip. From the bag when it has a drink, else straight to the diary. */
    suspend fun sip(): Pair<String, Undo?> {
        val src = sipSource()
        val want = sipMl
        if (src == null) return "💧 Выпил $want мл. В рюкзаке воды нет: записал только в дневник" to drink(want)
        val per = mlPer(src) ?: 1.0
        val before = carried(listOf(src)) * per
        val got = minOf(want.toDouble(), before)
        val u = take(src, got / per)
        val left = before - got
        // 750 ml left is «750 мл», not a rounded «0.8 л»: the numbers must add up at a glance
        val tail = if (left < 1) "больше нет" else "осталось " + (if (left < 1000) "${left.toInt()} мл" else "${Money.fmt(Math.round(left / 10.0) / 100.0)} л")
        return "${src.emoji} ${src.name}: выпил ${got.toInt()} мл, $tail" to u
    }

    /**
     * Thrown away, torn, lost. The last of a thing takes its cell away with it.
     * Returns what «Отменить» needs, or null when the bag has none of the thing.
     */
    suspend fun lose(i: Item, qty: Double, why: String): Undo? {
        val (lat, lon) = here()
        val u = withContext(Dispatchers.IO) {
            val out = minOf(qty, inBag(i))
            if (out <= 0.0001) return@withContext null
            val u = snap(pieces(i))
            u.moves += db.addMove(Move(itemId = i.id, delta = -out, kind = "lose", lat = lat, lon = lon, note = why))
            // Gear thrown away: the next one starts new
            val left = (stock()[i.id] ?: 0.0) - out
            if (!i.consumable) db.saveItem(i.copy(condition = 100, usedH = 0.0, usedKm = 0.0, freshMark = 0.0,
                equippedSince = if (i.equipped && left > 0.0001) System.currentTimeMillis() else null))
            clearCell(i, out, always = true)
            u
        }
        reload()
        return u
    }

    /** Leaves the bag for a companion by a way that delivers it itself (the chat). */
    suspend fun handOut(i: Item, qty: Double, note: String) {
        val (lat, lon) = here()
        withContext(Dispatchers.IO) {
            val out = minOf(qty, inBag(i))
            if (out <= 0.0001) return@withContext
            db.addMove(Move(itemId = i.id, delta = -out, kind = "give", lat = lat, lon = lon, note = note))
            clearCell(i, out, always = false)
        }
        reload()
    }

    /** Left on the ground here. False when we do not know where we are. */
    suspend fun dropHere(i: Item, amount: Double): Boolean {
        val (lat, lon) = here()
        if (lat == null || lon == null) return false
        val qty = minOf(amount, inBag(i))
        if (qty <= 0.0001) return true
        withContext(Dispatchers.IO) {
            db.addMove(Move(itemId = i.id, delta = -qty, kind = "drop", lat = lat, lon = lon, note = "оставил на земле"))
            if (!i.consumable && i.equipped && (stock()[i.id] ?: 0.0) - qty <= 0.0001) db.saveItem(i.copy(equippedSince = null))
            clearCell(i, qty, always = false)
            Drops.add(appContext, Drop(
                id = "${System.currentTimeMillis()}-${(Math.random() * 1e6).toInt()}",
                owner = Party.myPid(appContext), ownerName = Hero.name,
                name = i.name, cat = i.cat, emoji = i.emoji, unit = i.unit,
                kcalPer = i.kcalPer, weightG = i.weightG, qty = qty, lat = lat, lon = lon, time = System.currentTimeMillis(),
                consumable = i.consumable,
            ))
        }
        reload()
        return true
    }

    /** Taken from the ground: into the same item if we have it, otherwise a new one. */
    suspend fun pickUp(d: Drop) {
        val (lat, lon) = here()
        withContext(Dispatchers.IO) {
            Drops.take(appContext, d)
            val existing = db.items().firstOrNull { it.name.equals(d.name, ignoreCase = true) && it.cat == d.cat && it.unit == d.unit }
            val id = existing?.id ?: db.saveItem(Item(name = d.name, cat = d.cat, emoji = d.emoji, unit = d.unit,
                kcalPer = d.kcalPer, weightG = d.weightG, consumable = if (d.cat.mixed) d.consumable else d.cat.consumable))
            db.addMove(Move(itemId = id, delta = d.qty, kind = "add", lat = lat, lon = lon,
                note = if (d.owner == Party.myPid(appContext)) "подобрал своё с земли" else "подобрал с земли, оставил ${d.ownerName.ifBlank { "спутник" }}"))
        }
        reload()
    }

    /** Somebody took the thing before us: it leaves the bag again. */
    suspend fun unpick(d: Drop) {
        withContext(Dispatchers.IO) {
            val st = stock()
            val got = db.items(all = true).filter { it.name.equals(d.name, ignoreCase = true) && it.cat == d.cat && it.unit == d.unit }
                .maxByOrNull { st[it.id] ?: 0.0 } ?: return@withContext
            val n = minOf(d.qty, st[got.id] ?: 0.0)
            if (n > 0.0001) db.addMove(Move(itemId = got.id, delta = -n, kind = "drop", note = "вещь досталась другому"))
        }
        reload()
    }

    /** Handed to a companion: leaves our bag now, appears in theirs after our next publish. */
    suspend fun give(i: Item, amount: Double, to: Mate) {
        val (lat, lon) = here()
        val qty = minOf(amount, inBag(i))
        if (qty <= 0.0001) return
        withContext(Dispatchers.IO) {
            db.addMove(Move(itemId = i.id, delta = -qty, kind = "give", lat = lat, lon = lon,
                note = "передал: ${to.label}"))
            clearCell(i, qty, always = false)
            Party.send(appContext, Gift(
                id = "${System.currentTimeMillis()}-${(Math.random() * 1e6).toInt()}",
                to = to.key, from = Party.myRepo(appContext).ifBlank { "p:" + Party.myPid(appContext) }, fromName = Hero.name,
                name = i.name, cat = i.cat, emoji = i.emoji, unit = i.unit,
                kcalPer = i.kcalPer, weightG = i.weightG, qty = qty, time = System.currentTimeMillis(),
                consumable = i.consumable,
            ))
        }
        reload()
    }

    /** A companion's gift arrives: into the same item if we have it, otherwise a new one. */
    suspend fun receive(g: Gift) {
        val (lat, lon) = here()
        withContext(Dispatchers.IO) {
            val existing = db.items().firstOrNull { it.name.equals(g.name, ignoreCase = true) && it.cat == g.cat && it.unit == g.unit }
            val id = existing?.id ?: db.saveItem(Item(name = g.name, cat = g.cat, emoji = g.emoji, unit = g.unit,
                kcalPer = g.kcalPer, weightG = g.weightG, consumable = if (g.cat.mixed) g.consumable else g.cat.consumable))
            db.addMove(Move(itemId = id, delta = g.qty, kind = "add", lat = lat, lon = lon,
                note = "подарок от ${g.fromName.ifBlank { g.from }}"))
            Party.markReceived(appContext, g.id)
        }
        reload()
    }

    /** Crafting: ingredients leave the bag, the result goes in (same item if we already have it). */
    suspend fun craft(main: Item, mainQty: Double, add: Item, addQty: Double, out: Item, outQty: Double) {
        val (lat, lon) = here()
        withContext(Dispatchers.IO) {
            val kcal = (main.kcalPer ?: 0.0) * mainQty + (add.kcalPer ?: 0.0) * addQty
            val existing = db.items().firstOrNull { it.name.equals(out.name, ignoreCase = true) && it.unit == out.unit }
            val id = existing?.id ?: db.saveItem(out.copy(kcalPer = if (kcal > 0) kcal / outQty else null))
            db.addMove(Move(itemId = main.id, delta = -mainQty, kind = "craft", lat = lat, lon = lon, note = "→ ${out.name}"))
            db.addMove(Move(itemId = add.id, delta = -addQty, kind = "craft", lat = lat, lon = lon, note = "→ ${out.name}"))
            db.addMove(Move(itemId = id, delta = outQty, kind = "craft", lat = lat, lon = lon, note = "из: ${main.name} + ${add.name}"))
        }
        reload()
    }

    /** Wear: condition of clothes and gear, 0–100 %. */
    suspend fun wear(i: Item, condition: Int, why: String) {
        val (lat, lon) = here()
        withContext(Dispatchers.IO) {
            // Set by hand (repaired, torn): this is the state from now on, the wear collected before is forgotten.
            // The dirt stays: hours since the last wash are carried over.
            val dirt = hoursWorn(i) - i.freshMark
            db.saveItem(i.copy(condition = condition, usedH = 0.0, usedKm = 0.0, freshMark = -dirt,
                equippedSince = if (i.equipped) System.currentTimeMillis() else null))
            db.addMove(Move(itemId = i.id, delta = 0.0, kind = "wear", lat = lat, lon = lon,
                note = "состояние $condition %" + if (why.isNotBlank()) ": $why" else ""))
        }
        reload()
    }

    suspend fun points(trackId: Long): TrackPoints = withContext(Dispatchers.IO) {
        synchronized(pointCache) { pointCache[trackId] } ?: db.points(trackId).also {
            synchronized(pointCache) { pointCache[trackId] = it }
        }
    }

    /** Points of all recorded (not planned) tracks. */
    suspend fun donePoints(): List<TrackPoints> =
        tracks.filter { it.kind == TrackKind.DONE }.map { points(it.id) }

    suspend fun save(e: Entry): Long {
        val id = withContext(Dispatchers.IO) { db.save(Kcal.fill(e)) }
        reload()
        return id
    }

    suspend fun delete(e: Entry) {
        withContext(Dispatchers.IO) {
            db.deleteEntry(e.id)
            e.photos.forEach { runCatching { java.io.File(it).delete() } }
        }
        reload()
    }

    suspend fun importGpx(result: Gpx.Result, fallbackName: String) {
        val kind = if (result.points.hasTime) TrackKind.DONE else TrackKind.PLAN
        withContext(Dispatchers.IO) { db.insertTrack(result, result.name ?: fallbackName, kind) }
        reload()
    }

    suspend fun updateTrack(id: Long, kind: TrackKind? = null, visible: Boolean? = null) {
        withContext(Dispatchers.IO) { db.updateTrack(id, kind, visible) }
        reload()
    }

    suspend fun deleteTrack(id: Long) {
        withContext(Dispatchers.IO) { db.deleteTrack(id) }
        synchronized(pointCache) { pointCache.remove(id) }
        reload()
    }

    /** Drops cached points of a track that is being recorded. */
    fun clearCache() { synchronized(pointCache) { pointCache.clear() } }

    fun forget(trackId: Long) { synchronized(pointCache) { pointCache.remove(trackId) } }

    /** Map colours the recorded tracks by surface instead of speed. */
    var mapBase by mutableStateOf(MapBase.entries.firstOrNull { it.name == prefs.getString("map_base", "") } ?: MapBase.OSM)
        private set
    var relief by mutableStateOf(Relief.entries.firstOrNull { it.name == prefs.getString("relief", "") } ?: Relief.OFF)
        private set
    fun pickMapBase(b: MapBase) { mapBase = b; prefs.edit().putString("map_base", b.name).apply() }
    fun pickRelief(r: Relief) { relief = r; prefs.edit().putString("relief", r.name).apply() }

    /** The map turns so that the direction of travel points up; otherwise north is up. */
    var headingUp by mutableStateOf(prefs.getBoolean("heading_up", false))
        private set
    fun pickHeadingUp(v: Boolean) { headingUp = v; prefs.edit().putBoolean("heading_up", v).apply() }

    var trackStyle by mutableStateOf(
        prefs.getString("track_style", null)?.let { n -> TrackStyle.entries.firstOrNull { it.name == n } }
            ?: if (prefs.getBoolean("color_surface", true)) TrackStyle.SURFACE else TrackStyle.SPEED
    )
        private set
    val colorBySurface get() = trackStyle == TrackStyle.SURFACE
    fun pickTrackStyle(s: TrackStyle) { trackStyle = s; prefs.edit().putString("track_style", s.name).apply() }

    /** Recent distinct foods, to fill the form in one tap. */
    fun recentFoods(limit: Int = 10): List<Entry> =
        entries.asReversed().asSequence()
            .filter { it.type == EntryType.FOOD && !it.imported && it.title.isNotBlank() }
            .distinctBy { it.title.lowercase() }
            .take(limit).toList()
}
