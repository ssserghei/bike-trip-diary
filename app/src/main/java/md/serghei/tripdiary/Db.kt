package md.serghei.tripdiary

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Db private constructor(context: Context) : SQLiteOpenHelper(context, "diary.db", null, 14) {
    private val appContext = context.applicationContext


    companion object {
        @Volatile private var instance: Db? = null
        /**
         * The bag that is open now. A class has one or more layouts (light hike, long autonomous trip…), each a bag
         * of its own: the first is named after the class ("HIKER"), the others "HIKER#<id>".
         */
        @Volatile var kind: String = "CYCLIST"
        /** One shared helper for the app and the recording service. */
        fun get(context: Context): Db = instance ?: synchronized(this) {
            instance ?: Db(context.applicationContext).also { instance = it }
        }

        /** The shared helper if the app has opened it, for code without a Context. */
        fun peek(): Db? = instance

        /** Closes the shared helper so the database file can be replaced (restore). */
        fun closeShared() = synchronized(this) { instance?.close(); instance = null }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE entries(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                time INTEGER NOT NULL,
                lat REAL, lon REAL,
                type TEXT NOT NULL,
                sub TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL DEFAULT '',
                kcal INTEGER, water INTEGER,
                place TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                photos TEXT NOT NULL DEFAULT '',
                imported INTEGER NOT NULL DEFAULT 0,
                track_id INTEGER,
                price REAL,
                currency TEXT NOT NULL DEFAULT 'MDL',
                qty REAL)"""
        )
        db.execSQL(
            """CREATE TABLE tracks(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                kind TEXT NOT NULL,
                visible INTEGER NOT NULL DEFAULT 1,
                created INTEGER NOT NULL,
                point_count INTEGER NOT NULL,
                length_m REAL NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE points(
                track_id INTEGER NOT NULL,
                seq INTEGER NOT NULL,
                seg INTEGER NOT NULL,
                lat REAL NOT NULL, lon REAL NOT NULL,
                ele REAL NOT NULL, time INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX points_track ON points(track_id, seq)")
        createSensors(db)
        db.execSQL("CREATE INDEX entries_time ON entries(time)")
        createInventory(db)
        addEquipment(db)
        addFreshness(db)
        addKind(db)
        addBags(db)
        addBagQty(db)
        addBagOrder(db)
        addKcalGuess(db)
        addSections(db)
        addPinned(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE entries ADD COLUMN price REAL")
            db.execSQL("ALTER TABLE entries ADD COLUMN currency TEXT NOT NULL DEFAULT 'MDL'")
        }
        if (oldVersion < 3) db.execSQL("ALTER TABLE entries ADD COLUMN qty REAL")
        if (oldVersion < 4) createSensors(db)
        if (oldVersion < 5) createInventory(db)
        if (oldVersion < 6) addEquipment(db)
        if (oldVersion < 7) addFreshness(db)
        if (oldVersion < 8) addKind(db)
        if (oldVersion < 9) addBags(db)
        if (oldVersion < 10) addBagQty(db)
        if (oldVersion < 11) addBagOrder(db)
        if (oldVersion < 12) addKcalGuess(db)
        if (oldVersion < 13) addSections(db)
        if (oldVersion < 14) addPinned(db)
    }

    /** v14: marks pinned to the map. */
    private fun addPinned(db: SQLiteDatabase) { db.execSQL("ALTER TABLE entries ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0") }

    /**
     * v13: kitchen, sleeping, hygiene and papers get sections of their own. A thing of a mixed section says itself whether
     * it is used up (NULL: as its section says). What already lay in «Снаряжение» and «Расходники» moves to its new section
     * once, here; the list of what moved is kept for the note in the bag, which can take the move back.
     */
    private fun addSections(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE items ADD COLUMN consumable INTEGER")
        // The things stay where they were if anything goes wrong here: tidy sections are not worth a database that does not open
        runCatching {
            val moved = LinkedHashMap<Long, String>()
            val found = ArrayList<Triple<Long, ItemCat, Boolean>>()
            db.rawQuery("SELECT id, name, cat, emoji FROM items WHERE cat IN ('GEAR', 'SUPPLY')", null).use { c ->
                while (c.moveToNext()) {
                    val from = ItemCat.of(c.getString(2))
                    val to = Sections.of(c.getString(1), from)
                    if (to != from) { found += Triple(c.getLong(0), to, from.consumable); moved[c.getLong(0)] = from.name }
                }
            }
            found.forEach { (id, to, used) -> db.execSQL("UPDATE items SET cat = '${to.name}', consumable = ${if (used) 1 else 0} WHERE id = $id") }
            Sections.remember(appContext, moved)
        }
    }

    /**
     * v12: calories that the app guessed itself are marked, to be shown with «≈». Food written down earlier without
     * calories did not move the satiety bar at all; it gets its guess once, here.
     */
    private fun addKcalGuess(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE entries ADD COLUMN kcal_est INTEGER NOT NULL DEFAULT 0")
        // Old food stays as it was if anything goes wrong here: a guess is not worth a database that does not open
        runCatching {
            val found = ArrayList<Pair<Long, Int>>()
            db.rawQuery(
                "SELECT e.id, e.title, m.delta, i.name, i.unit, i.weight_g, i.kcal_per FROM entries e " +
                    "LEFT JOIN moves m ON m.entry_id = e.id AND m.kind = 'use' LEFT JOIN items i ON i.id = m.item_id " +
                    "WHERE e.type = 'FOOD' AND e.kcal IS NULL AND e.imported = 0", null,
            ).use { c ->
                while (c.moveToNext()) {
                    // Eaten from the bag: the thing knows its unit and weight. Past the bag: only the name is known
                    val k = if (c.isNull(3)) Kcal.helping(c.getString(1))
                    else {
                        val per = if (c.isNull(6)) Kcal.guessPer(c.getString(3), c.getString(4), if (c.isNull(5)) null else c.getDouble(5)) else c.getDouble(6)
                        (per * -c.getDouble(2)).toInt()
                    }
                    if (k > 0) found += c.getLong(0) to k
                }
            }
            found.forEach { (id, k) -> db.execSQL("UPDATE entries SET kcal = $k, kcal_est = 1 WHERE id = $id") }
        }
    }

    /**
     * v11: what counts as a full stock of a thing in this bag (the bar under its cell is measured against it; NULL = the
     * level right after the last refill), and the place the owner gave the thing among its neighbours (0 = by name).
     */
    private fun addBagOrder(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE bag_items ADD COLUMN full REAL")
        db.execSQL("ALTER TABLE bag_items ADD COLUMN pos INTEGER NOT NULL DEFAULT 0")
        // An amount set by hand before this version is what the owner took along: its bar starts full
        db.execSQL("UPDATE bag_items SET full = qty WHERE qty IS NOT NULL")
    }

    /** v10: how many of a shared thing go into this bag (socks ×6 at home, one pair for a day hike). NULL = all there is. */
    private fun addBagQty(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE bag_items ADD COLUMN qty REAL")
    }

    /**
     * v9: one thing can lie in several bags (layouts) at once. It stays one record with one state;
     * bag_items says which bags show it. items.kind keeps the bag where the thing first appeared.
     */
    private fun addBags(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE bag_items(bag TEXT NOT NULL, item_id INTEGER NOT NULL, PRIMARY KEY(bag, item_id))")
        db.execSQL("INSERT INTO bag_items(bag, item_id) SELECT kind, id FROM items")
    }

    /** v8: a bag per class of the hero; everything packed so far stays with the cyclist. */
    private fun addKind(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE items ADD COLUMN kind TEXT NOT NULL DEFAULT 'CYCLIST'")
    }

    /** v7: freshness (wash brings it back; food spoils), clothes wear by km instead of hours. */
    private fun addFreshness(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE items ADD COLUMN fresh_life REAL")
        db.execSQL("ALTER TABLE items ADD COLUMN fresh_mark REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE items ADD COLUMN fresh_at INTEGER")
        // Old defaults counted hours of wearing; now hours make clothes dirty and km wear them out
        for ((slot, km, fresh) in listOf(
            Triple("SOCKS", 1000, 16), Triple("TORSO", 5000, 24), Triple("LEGS", 5000, 40),
            Triple("HANDS", 4000, 80), Triple("OUTER", 10000, 200),
        )) db.execSQL("UPDATE items SET wear_mode='KM', life=$km, fresh_life=$fresh, fresh_mark=used_h WHERE cat='CLOTHES' AND slot='$slot' AND wear_mode='HOURS'")
        db.execSQL("UPDATE items SET wear_mode='KM', life=3000 WHERE cat='CLOTHES' AND slot='FEET' AND wear_mode='HOURS'")
    }

    private fun createInventory(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE items(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL, cat TEXT NOT NULL, emoji TEXT NOT NULL,
                unit TEXT NOT NULL, kcal_per REAL, weight_g REAL,
                condition INTEGER NOT NULL DEFAULT 100,
                note TEXT NOT NULL DEFAULT '', archived INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE moves(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                item_id INTEGER NOT NULL, time INTEGER NOT NULL, delta REAL NOT NULL,
                kind TEXT NOT NULL, lat REAL, lon REAL,
                note TEXT NOT NULL DEFAULT '', entry_id INTEGER)"""
        )
        db.execSQL("CREATE INDEX moves_time ON moves(time)")
    }

    /** v6: equipment slot, automatic wear (by hours worn or km ridden), expiry date. */
    private fun addEquipment(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE items ADD COLUMN slot TEXT")
        db.execSQL("ALTER TABLE items ADD COLUMN wear_mode TEXT NOT NULL DEFAULT 'NONE'")
        db.execSQL("ALTER TABLE items ADD COLUMN life REAL")
        db.execSQL("ALTER TABLE items ADD COLUMN expires INTEGER")
        db.execSQL("ALTER TABLE items ADD COLUMN equipped_since INTEGER")
        db.execSQL("ALTER TABLE items ADD COLUMN used_h REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE items ADD COLUMN used_km REAL NOT NULL DEFAULT 0")
    }

    // ---------- inventory ----------

    /** Things of the current class; [all] — of every class (totals of past trips). */
    fun items(all: Boolean = false, bag: String = kind): List<Item> =
        readableDatabase.rawQuery(
            "SELECT * FROM items WHERE archived=0" + (if (all) "" else if (bag == ExcelSync.HOME) " AND id NOT IN (SELECT item_id FROM bag_items)" else " AND id IN (SELECT item_id FROM bag_items WHERE bag=?)") + " ORDER BY cat, name",
            if (all || bag == ExcelSync.HOME) null else arrayOf(bag),
        ).use { c ->
            val out = ArrayList<Item>()
            fun col(n: String) = c.getColumnIndexOrThrow(n)
            while (c.moveToNext()) {
                out += Item(
                    id = c.getLong(col("id")), name = c.getString(col("name")),
                    cat = ItemCat.of(c.getString(col("cat"))), emoji = c.getString(col("emoji")),
                    unit = c.getString(col("unit")),
                    kcalPer = if (c.isNull(col("kcal_per"))) null else c.getDouble(col("kcal_per")),
                    weightG = if (c.isNull(col("weight_g"))) null else c.getDouble(col("weight_g")),
                    condition = c.getInt(col("condition")), note = c.getString(col("note")),
                    slot = EquipSlot.of(c.getString(col("slot"))),
                    wearMode = WearMode.of(c.getString(col("wear_mode"))),
                    life = if (c.isNull(col("life"))) null else c.getDouble(col("life")),
                    expires = if (c.isNull(col("expires"))) null else c.getLong(col("expires")),
                    equippedSince = if (c.isNull(col("equipped_since"))) null else c.getLong(col("equipped_since")),
                    usedH = c.getDouble(col("used_h")), usedKm = c.getDouble(col("used_km")),
                    freshLife = if (c.isNull(col("fresh_life"))) null else c.getDouble(col("fresh_life")),
                    freshMark = c.getDouble(col("fresh_mark")),
                    freshAt = if (c.isNull(col("fresh_at"))) null else c.getLong(col("fresh_at")),
                    consumable = used(c.getString(col("cat")), if (c.isNull(col("consumable"))) null else c.getInt(col("consumable"))),
                )
            }
            out
        }

    /** Whether a thing is used up: its own answer in a mixed section, else what the section says. */
    private fun used(cat: String, own: Int?): Boolean = ItemCat.of(cat).let { c -> if (c.mixed && own != null) own != 0 else c.consumable }

    fun saveItem(i: Item): Long {
        val v = ContentValues().apply {
            if (i.cat.mixed) put("consumable", if (i.consumable) 1 else 0) else putNull("consumable")
            put("name", i.name); put("cat", i.cat.name); put("emoji", i.emoji); put("unit", i.unit)
            if (i.kcalPer != null) put("kcal_per", i.kcalPer) else putNull("kcal_per")
            if (i.weightG != null) put("weight_g", i.weightG) else putNull("weight_g")
            put("condition", i.condition); put("note", i.note)
            if (i.slot != null) put("slot", i.slot.name) else putNull("slot")
            put("wear_mode", i.wearMode.name)
            if (i.life != null) put("life", i.life) else putNull("life")
            if (i.expires != null) put("expires", i.expires) else putNull("expires")
            if (i.equippedSince != null) put("equipped_since", i.equippedSince) else putNull("equipped_since")
            put("used_h", i.usedH); put("used_km", i.usedKm)
            if (i.freshLife != null) put("fresh_life", i.freshLife) else putNull("fresh_life")
            put("fresh_mark", i.freshMark)
            if (i.freshAt != null) put("fresh_at", i.freshAt) else putNull("fresh_at")
        }
        return if (i.id == 0L) writableDatabase.insert("items", null, v.apply { put("kind", kind) }).also { link(kind, it) }
        else { writableDatabase.update("items", v, "id=?", arrayOf(i.id.toString())); i.id }
    }

    /** Hides every thing of one bag (a deleted layout). */
    fun archiveBag(key: String) {
        val db = writableDatabase
        db.execSQL("UPDATE items SET archived=1 WHERE id IN (SELECT item_id FROM bag_items WHERE bag=?) " +
            "AND id NOT IN (SELECT item_id FROM bag_items WHERE bag<>?)", arrayOf(key, key))
        db.delete("bag_items", "bag=?", arrayOf(key))
    }

    /** Shows a thing in one more bag. */
    fun link(bag: String, id: Long) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO bag_items(bag, item_id) VALUES(?, ?)", arrayOf<Any>(bag, id))
    }

    /** A piece split off a thing lies in every bag where the thing lies. */
    fun linkLike(from: Long, id: Long) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO bag_items(bag, item_id, qty, full, pos) SELECT bag, ?, qty, full, pos FROM bag_items WHERE item_id=?", arrayOf<Any>(id, from))
    }

    /** Own amounts of things in a bag: item id → how many are taken. Things without a line are taken whole. */
    fun limits(bag: String = kind): Map<Long, Double> =
        readableDatabase.rawQuery("SELECT item_id, qty FROM bag_items WHERE bag=? AND qty IS NOT NULL", arrayOf(bag)).use { c ->
            val out = HashMap<Long, Double>()
            while (c.moveToNext()) out[c.getLong(0)] = c.getDouble(1)
            out
        }

    fun setLimit(bag: String, ids: Collection<Long>, qty: Double?) {
        val v = ContentValues().apply { if (qty == null) putNull("qty") else put("qty", qty) }
        ids.forEach { writableDatabase.update("bag_items", v, "bag=? AND item_id=?", arrayOf(bag, it.toString())) }
    }

    /** What the owner counts as a full stock of things in a bag: item id → amount. Without a line: the level after the last refill. */
    fun fulls(bag: String = kind): Map<Long, Double> =
        readableDatabase.rawQuery("SELECT item_id, full FROM bag_items WHERE bag=? AND full IS NOT NULL", arrayOf(bag)).use { c ->
            val out = HashMap<Long, Double>()
            while (c.moveToNext()) out[c.getLong(0)] = c.getDouble(1)
            out
        }

    fun setFull(bag: String, ids: Collection<Long>, full: Double?) {
        val v = ContentValues().apply { if (full == null) putNull("full") else put("full", full) }
        ids.forEach { writableDatabase.update("bag_items", v, "bag=? AND item_id=?", arrayOf(bag, it.toString())) }
    }

    /** Places the owner gave to things in a bag: item id → place, counted from 1. Things without a place go by name. */
    fun order(bag: String = kind): Map<Long, Int> =
        readableDatabase.rawQuery("SELECT item_id, pos FROM bag_items WHERE bag=? AND pos>0", arrayOf(bag)).use { c ->
            val out = HashMap<Long, Int>()
            while (c.moveToNext()) out[c.getLong(0)] = c.getInt(1)
            out
        }

    fun setOrder(bag: String, pos: Map<Long, Int>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            pos.forEach { (id, p) -> db.execSQL("UPDATE bag_items SET pos=? WHERE bag=? AND item_id=?", arrayOf<Any>(p, bag, id)) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun clearOrder(bag: String) { writableDatabase.execSQL("UPDATE bag_items SET pos=0 WHERE bag=?", arrayOf<Any>(bag)) }

    /** A line of bag_items as it is, for putting it back after «Отменить». */
    class BagRow(val bag: String, val itemId: Long, val qty: Double?, val full: Double?, val pos: Int)

    fun bagRows(ids: Collection<Long>): List<BagRow> {
        if (ids.isEmpty()) return emptyList()
        return readableDatabase.rawQuery("SELECT bag, item_id, qty, full, pos FROM bag_items WHERE item_id IN (${ids.joinToString(",")})", null).use { c ->
            val out = ArrayList<BagRow>()
            while (c.moveToNext()) out += BagRow(c.getString(0), c.getLong(1), if (c.isNull(2)) null else c.getDouble(2),
                if (c.isNull(3)) null else c.getDouble(3), c.getInt(4))
            out
        }
    }

    /** Many changes as one: all of them are written, or none. */
    fun <T> whole(block: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try { return block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    /** Puts the bag lines of these things back exactly as they were. */
    fun putBagRows(ids: Collection<Long>, rows: List<BagRow>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM bag_items WHERE item_id IN (${ids.joinToString(",")})")
            rows.forEach { r ->
                val v = ContentValues().apply {
                    put("bag", r.bag); put("item_id", r.itemId); put("pos", r.pos)
                    if (r.qty == null) putNull("qty") else put("qty", r.qty)
                    if (r.full == null) putNull("full") else put("full", r.full)
                }
                db.insertWithOnConflict("bag_items", null, v, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Something came into the open bag or left it: its own amount there follows. */
    private fun adjustLimit(itemId: Long, delta: Double) {
        val db = writableDatabase
        var own: Int? = null
        val row = db.rawQuery("SELECT name, unit, cat, consumable FROM items WHERE id=?", arrayOf(itemId.toString())).use { c ->
            if (c.moveToFirst()) { own = if (c.isNull(3)) null else c.getInt(3); Triple(c.getString(0), c.getString(1), c.getString(2)) } else null
        } ?: return
        if (used(row.third, own)) {
            db.execSQL("UPDATE bag_items SET qty = MAX(0, qty + ?) WHERE bag=? AND qty IS NOT NULL AND item_id=?", arrayOf<Any>(delta, kind, itemId))
            // A refill: what is in the bag now is the new full stock (NULL: counted from the moves)
            if (delta > 0) db.execSQL("UPDATE bag_items SET full = qty WHERE bag=? AND item_id=?", arrayOf<Any>(kind, itemId))
        } else {
            // All pieces of one thing carry the same amount
            db.execSQL("UPDATE bag_items SET qty = MAX(0, qty + ?) WHERE bag=? AND qty IS NOT NULL AND item_id IN " +
                "(SELECT id FROM items WHERE name=? AND unit=? AND cat=?)", arrayOf<Any>(delta, kind, row.first, row.second, row.third))
        }
    }

    /** Takes a thing out of one bag. Out of its last bag: the thing is hidden for good. */
    fun unlink(bag: String, id: Long) {
        val db = writableDatabase
        db.delete("bag_items", "bag=? AND item_id=?", arrayOf(bag, id.toString()))
        val left = db.rawQuery("SELECT COUNT(*) FROM bag_items WHERE item_id=?", arrayOf(id.toString())).use { it.moveToFirst(); it.getInt(0) }
        if (left == 0) archiveItem(id)
    }

    fun archiveItem(id: Long) {
        writableDatabase.update("items", ContentValues().apply { put("archived", 1) }, "id=?", arrayOf(id.toString()))
    }

    /** A thing hidden a moment ago comes back («Отменить»). */
    fun restoreItem(id: Long) {
        writableDatabase.update("items", ContentValues().apply { put("archived", 0) }, "id=?", arrayOf(id.toString()))
    }

    /** Takes a move back as if it had never been written; the bag lines are put back separately. */
    fun deleteMove(id: Long) { writableDatabase.delete("moves", "id=?", arrayOf(id.toString())) }

    fun addMove(m: Move): Long {
        val v = ContentValues().apply {
            put("item_id", m.itemId); put("time", m.time); put("delta", m.delta); put("kind", m.kind)
            if (m.lat != null && m.lon != null) { put("lat", m.lat); put("lon", m.lon) }
            put("note", m.note)
            if (m.entryId != null) put("entry_id", m.entryId)
        }
        if (m.delta != 0.0 && m.kind != "wear") adjustLimit(m.itemId, m.delta)
        return writableDatabase.insert("moves", null, v)
    }

    fun moves(from: Long = 0, to: Long = Long.MAX_VALUE): List<Move> =
        readableDatabase.rawQuery(
            "SELECT * FROM moves WHERE time>=? AND time<? ORDER BY time, id",
            arrayOf(from.toString(), to.toString())
        ).use { c ->
            val out = ArrayList<Move>()
            fun col(n: String) = c.getColumnIndexOrThrow(n)
            while (c.moveToNext()) {
                out += Move(
                    id = c.getLong(col("id")), itemId = c.getLong(col("item_id")), time = c.getLong(col("time")),
                    delta = c.getDouble(col("delta")), kind = c.getString(col("kind")),
                    lat = if (c.isNull(col("lat"))) null else c.getDouble(col("lat")),
                    lon = if (c.isNull(col("lon"))) null else c.getDouble(col("lon")),
                    note = c.getString(col("note")),
                    entryId = if (c.isNull(col("entry_id"))) null else c.getLong(col("entry_id")),
                )
            }
            out
        }

    /** Time series from sensors: kind = "hr" (beats/min) or "temp" (°C). */
    private fun createSensors(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE sensors(time INTEGER NOT NULL, kind TEXT NOT NULL, value REAL NOT NULL)")
        db.execSQL("CREATE INDEX sensors_time ON sensors(kind, time)")
    }

    fun addSample(kind: String, time: Long, value: Double) {
        val v = ContentValues().apply { put("time", time); put("kind", kind); put("value", value) }
        writableDatabase.insert("sensors", null, v)
    }

    /** Samples of one kind between two moments, as (time, value) arrays. */
    fun samples(kind: String, from: Long, to: Long): Pair<LongArray, DoubleArray> =
        readableDatabase.rawQuery(
            "SELECT time, value FROM sensors WHERE kind=? AND time>=? AND time<? ORDER BY time",
            arrayOf(kind, from.toString(), to.toString())
        ).use { c ->
            val t = LongArray(c.count); val v = DoubleArray(c.count); var i = 0
            while (c.moveToNext()) { t[i] = c.getLong(0); v[i] = c.getDouble(1); i++ }
            t to v
        }

    // ---------- entries ----------

    fun entries(): List<Entry> =
        readableDatabase.rawQuery("SELECT * FROM entries ORDER BY time", null).use { c ->
            val out = ArrayList<Entry>(c.count)
            while (c.moveToNext()) out += c.toEntry()
            out
        }

    fun save(e: Entry): Long {
        val v = ContentValues().apply {
            put("time", e.time)
            if (e.lat != null && e.lon != null) { put("lat", e.lat); put("lon", e.lon) }
            else { putNull("lat"); putNull("lon") }
            put("type", e.type.name)
            put("sub", e.sub)
            put("title", e.title)
            if (e.kcal != null) put("kcal", e.kcal) else putNull("kcal")
            put("kcal_est", if (e.kcalEst && e.kcal != null) 1 else 0)
            put("pinned", if (e.pinned) 1 else 0)
            if (e.waterMl != null) put("water", e.waterMl) else putNull("water")
            put("place", e.place)
            put("note", e.note)
            put("photos", e.photos.joinToString("\n"))
            put("imported", if (e.imported) 1 else 0)
            if (e.trackId != null) put("track_id", e.trackId) else putNull("track_id")
            if (e.price != null) put("price", e.price) else putNull("price")
            put("currency", e.currency)
            if (e.qty != null) put("qty", e.qty) else putNull("qty")
        }
        val db = writableDatabase
        return if (e.id == 0L) db.insert("entries", null, v)
        else { db.update("entries", v, "id=?", arrayOf(e.id.toString())); e.id }
    }

    /** Many entries at once: all of them or none. */
    fun saveAll(list: List<Entry>) {
        if (list.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try { list.forEach { save(it) }; db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    fun pinEntries(ids: List<Long>, on: Boolean) {
        val db = writableDatabase
        val v = ContentValues().apply { put("pinned", if (on) 1 else 0) }
        db.beginTransaction()
        try { ids.forEach { db.update("entries", v, "id=?", arrayOf(it.toString())) }; db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    fun deleteEntries(ids: List<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try { ids.forEach { deleteEntry(it) }; db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    fun deleteEntry(id: Long) {
        writableDatabase.delete("entries", "id=?", arrayOf(id.toString()))
    }

    private fun Cursor.toEntry(): Entry {
        fun col(n: String) = getColumnIndexOrThrow(n)
        fun dbl(n: String) = if (isNull(col(n))) null else getDouble(col(n))
        fun int(n: String) = if (isNull(col(n))) null else getInt(col(n))
        val photos = getString(col("photos"))
        return Entry(
            id = getLong(col("id")),
            time = getLong(col("time")),
            lat = dbl("lat"), lon = dbl("lon"),
            type = EntryType.of(getString(col("type"))),
            sub = getString(col("sub")),
            title = getString(col("title")),
            kcal = int("kcal"), waterMl = int("water"),
            kcalEst = getInt(col("kcal_est")) != 0,
            pinned = getInt(col("pinned")) != 0,
            place = getString(col("place")),
            note = getString(col("note")),
            photos = if (photos.isBlank()) emptyList() else photos.split("\n"),
            imported = getInt(col("imported")) != 0,
            trackId = if (isNull(col("track_id"))) null else getLong(col("track_id")),
            price = dbl("price"),
            currency = getString(col("currency")) ?: "MDL",
            qty = dbl("qty"),
        )
    }

    // ---------- tracks ----------

    fun tracks(): List<Track> =
        readableDatabase.rawQuery("SELECT * FROM tracks ORDER BY created", null).use { c ->
            val out = ArrayList<Track>()
            while (c.moveToNext()) {
                out += Track(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    kind = runCatching { TrackKind.valueOf(c.getString(c.getColumnIndexOrThrow("kind"))) }
                        .getOrDefault(TrackKind.DONE),
                    visible = c.getInt(c.getColumnIndexOrThrow("visible")) != 0,
                    created = c.getLong(c.getColumnIndexOrThrow("created")),
                    pointCount = c.getInt(c.getColumnIndexOrThrow("point_count")),
                    lengthM = c.getDouble(c.getColumnIndexOrThrow("length_m")),
                )
            }
            out
        }

    fun points(trackId: Long): TrackPoints =
        readableDatabase.rawQuery(
            "SELECT lat, lon, ele, time, seg FROM points WHERE track_id=? ORDER BY seq",
            arrayOf(trackId.toString())
        ).use { c ->
            val n = c.count
            val p = TrackPoints(DoubleArray(n), DoubleArray(n), DoubleArray(n), LongArray(n), IntArray(n))
            var i = 0
            while (c.moveToNext()) {
                p.lat[i] = c.getDouble(0); p.lon[i] = c.getDouble(1); p.ele[i] = c.getDouble(2)
                p.time[i] = c.getLong(3); p.seg[i] = c.getInt(4)
                i++
            }
            p
        }

    fun insertTrack(gpx: Gpx.Result, name: String, kind: TrackKind): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val pts = gpx.points
            val tv = ContentValues().apply {
                put("name", name)
                put("kind", kind.name)
                put("visible", 1)
                put("created", System.currentTimeMillis())
                put("point_count", pts.size)
                put("length_m", Geo.length(pts))
            }
            val id = db.insert("tracks", null, tv)
            val st = db.compileStatement(
                "INSERT INTO points(track_id, seq, seg, lat, lon, ele, time) VALUES (?,?,?,?,?,?,?)"
            )
            for (i in 0 until pts.size) {
                st.clearBindings()
                st.bindLong(1, id); st.bindLong(2, i.toLong()); st.bindLong(3, pts.seg[i].toLong())
                st.bindDouble(4, pts.lat[i]); st.bindDouble(5, pts.lon[i])
                st.bindDouble(6, pts.ele[i]); st.bindLong(7, pts.time[i])
                st.executeInsert()
            }
            for (w in gpx.waypoints) save(w.copy(trackId = id))
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    // ---------- live recording ----------

    fun createRecordingTrack(name: String): Long {
        val v = ContentValues().apply {
            put("name", name); put("kind", TrackKind.DONE.name); put("visible", 1)
            put("created", System.currentTimeMillis()); put("point_count", 0); put("length_m", 0.0)
        }
        return writableDatabase.insert("tracks", null, v)
    }

    fun appendPoint(trackId: Long, seq: Int, seg: Int, lat: Double, lon: Double, ele: Double, time: Long) {
        val v = ContentValues().apply {
            put("track_id", trackId); put("seq", seq); put("seg", seg)
            put("lat", lat); put("lon", lon); put("ele", ele); put("time", time)
        }
        writableDatabase.insert("points", null, v)
    }

    fun trackExists(id: Long): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM tracks WHERE id=?", arrayOf(id.toString())).use { it.moveToFirst() }

    /** Recomputes the point count and length after recording. */
    fun refreshTrack(id: Long) {
        val p = points(id)
        val v = ContentValues().apply { put("point_count", p.size); put("length_m", Geo.length(p)) }
        writableDatabase.update("tracks", v, "id=?", arrayOf(id.toString()))
    }

    fun updateTrack(id: Long, kind: TrackKind? = null, visible: Boolean? = null) {
        val v = ContentValues()
        kind?.let { v.put("kind", it.name) }
        visible?.let { v.put("visible", if (it) 1 else 0) }
        if (v.size() > 0) writableDatabase.update("tracks", v, "id=?", arrayOf(id.toString()))
    }

    fun deleteTrack(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val a = arrayOf(id.toString())
            db.delete("points", "track_id=?", a)
            // What was pinned stays on the map without the route
            db.execSQL("UPDATE entries SET track_id=NULL WHERE track_id=? AND imported=1 AND pinned=1", a)
            db.delete("entries", "track_id=? AND imported=1", a)
            db.delete("tracks", "id=?", a)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
