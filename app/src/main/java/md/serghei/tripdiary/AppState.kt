package md.serghei.tripdiary

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything the screens show, loaded from the database. */
class AppState(context: Context) {
    private val appContext = context.applicationContext
    val db: Db get() = Db.get(appContext)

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
    var message by mutableStateOf<String?>(null)
    /** GPX files shared to the app from OsmAnd or a file manager, waiting to be imported. */
    var incoming by mutableStateOf<List<android.net.Uri>>(emptyList())

    // Map position survives switching tabs
    var mapLat: Double? = null
    var mapLon: Double? = null
    var mapZoom: Double = 13.0

    suspend fun reload() {
        val (e, t) = withContext(Dispatchers.IO) { db.entries() to db.tracks() }
        entries = e
        tracks = t
        version++
    }

    suspend fun points(trackId: Long): TrackPoints = withContext(Dispatchers.IO) {
        synchronized(pointCache) { pointCache[trackId] } ?: db.points(trackId).also {
            synchronized(pointCache) { pointCache[trackId] = it }
        }
    }

    /** Points of all recorded (not planned) tracks. */
    suspend fun donePoints(): List<TrackPoints> =
        tracks.filter { it.kind == TrackKind.DONE }.map { points(it.id) }

    suspend fun save(e: Entry) {
        withContext(Dispatchers.IO) { db.save(e) }
        reload()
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
    var colorBySurface by mutableStateOf(prefs.getBoolean("color_surface", true))
        private set
    fun setColorBySurface(v: Boolean) { colorBySurface = v; prefs.edit().putBoolean("color_surface", v).apply() }

    /** Recent distinct foods, to fill the form in one tap. */
    fun recentFoods(limit: Int = 10): List<Entry> =
        entries.asReversed().asSequence()
            .filter { it.type == EntryType.FOOD && !it.imported && it.title.isNotBlank() }
            .distinctBy { it.title.lowercase() }
            .take(limit).toList()
}
