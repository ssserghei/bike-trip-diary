package md.serghei.tripdiary

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The bag and an Excel file in a folder of the phone, kept the same both ways.
 * What changes in the app goes to the file by itself. What the owner changes in the file is shown when the app is
 * opened, and comes into the bag only after «Импортировать». Until that answer the file is not written at all, so
 * changes made in Excel are never lost under a new export.
 */
object ExcelSync {
    const val NAME = "Rucksaga.xlsx"
    const val MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    /** The key of things that lie in no layout. */
    const val HOME = "home"
    private const val KEEP = 200

    /** The table of the bag with the pieces behind each line. */
    class Snap(val table: BagTable, val pieces: Map<String, List<Item>>)

    /** Changes found in a file, waiting for the owner's answer. [own]: the file of the folder, not one picked by hand. [plan] null: it cannot be read. */
    class Ask(val plan: TablePlan?, val app: BagTable, val bytes: ByteArray, val own: Boolean)

    /** Shown over the app. */
    var ask by mutableStateOf<Ask?>(null)
    /** Found, but put off: the file waits and nothing is written into it. */
    var waiting by mutableStateOf<Ask?>(null)
        private set
    /** The page «Таблица Excel» is open. */
    var page by mutableStateOf(false)
    /** Grows each time the app comes to the screen: that is when the file is looked at. */
    var visits by mutableIntStateOf(0)
    var trouble by mutableStateOf<String?>(null)
        private set
    var lastOk by mutableStateOf(0L)
        private set
    var auto by mutableStateOf(true)
        private set
    var docs by mutableStateOf(false)
        private set
    /** Turned on by the owner on the page «Таблица Excel». */
    var on by mutableStateOf(false)
        private set
    private var later = ""
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("excel", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.filesDir, "excel").apply { mkdirs() }

    fun load(ctx: Context) {
        val p = prefs(ctx)
        auto = p.getBoolean("auto", true); docs = p.getBoolean("docs", false); lastOk = p.getLong("ok", 0L)
        on = p.getBoolean("on", false)
    }

    fun setAuto(ctx: Context, v: Boolean) { auto = v; prefs(ctx).edit().putBoolean("auto", v).apply() }
    fun setDocs(ctx: Context, v: Boolean) { docs = v; prefs(ctx).edit().putBoolean("docs", v).apply() }

    // ---------- the folder ----------
    // It is the folder of the whole app (Folder.kt), shared with the player: that it is picked does not turn the table on,
    // and turning the table off does not take the folder away.

    fun turnOn(ctx: Context) {
        prefs(ctx).edit().putBoolean("on", true).apply()
        on = true; trouble = null; later = ""
    }

    /** The app stops looking at the file; the file itself stays where it is. */
    fun turnOff(ctx: Context) {
        prefs(ctx).edit().remove("on").remove("hash").remove("sig").remove("stamp").remove("ok").apply()
        on = false; trouble = null; waiting = null; ask = null; lastOk = 0
    }

    private class Doc(val uri: Uri, val modified: Long)

    private fun find(ctx: Context): Doc? =
        Folder.list(ctx, Folder.rootId).firstOrNull { !it.dir && it.name.equals(NAME, true) }?.let { Doc(Folder.uri(it.id), it.modified) }

    suspend fun fileUri(ctx: Context): Uri? = withContext(Dispatchers.IO) { runCatching { find(ctx)?.uri }.getOrNull() }

    private fun read(ctx: Context, u: Uri): ByteArray = ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() }

    private fun make(ctx: Context, name: String): Uri = Folder.makeFile(ctx, Folder.rootId, MIME, name)

    private fun hash(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    // ---------- the bag as a table ----------

    private object Words : TableWords {
        override val cats get() = ItemCat.entries.map { it.name to Lang.tr(it.label) }
        override val units get() = bagUnits
        override fun catOf(text: String) = ItemCat.entries.firstOrNull { c -> Lang.forms(c.label).any { it.equals(text.trim(), true) } }?.name
        override fun unit(code: String) = Lang.tr(code)
        override fun unitOf(text: String) = text.trim().let { t -> bagUnits.firstOrNull { u -> Lang.forms(u).any { it.equals(t, true) } } ?: t }
        override fun tr(s: String) = Lang.tr(s)
    }

    /** Which line of the table a piece belongs to: the line keeps its name when pieces come and go. */
    private fun ids(ctx: Context): HashMap<Long, String> = HashMap<Long, String>().also { m ->
        runCatching { val o = JSONObject(File(dir(ctx), "ids.json").readText()); o.keys().forEach { m[it.toLong()] = o.getString(it) } }
    }

    private fun snap(ctx: Context, state: AppState): Snap {
        val db = state.db
        val all = db.items(all = true).filter { docs || it.cat != ItemCat.DOCS }
        val st = Stock.of(db.moves()).now
        val rows = db.bagRows(all.map { it.id }).groupBy { it.itemId }
        val bags = state.allLayouts()
        val known = ids(ctx); val used = HashSet<String>()
        val pieces = LinkedHashMap<String, List<Item>>()
        val lines = all.groupBy { if (it.consumable) "#${it.id}" else "${it.cat}|${it.unit}|${it.name.lowercase()}" }.values
            .sortedWith(compareBy({ it.first().cat.ordinal }, { it.first().name.lowercase() }))
            .map { g ->
                val id = g.firstNotNullOfOrNull { i -> known[i.id]?.takeIf { it !in used } } ?: generateSequence("r${g.minOf { it.id }}") { it + "x" }.first { it !in used && it !in known.values }
                used += id; pieces[id] = g; g.forEach { known[it.id] = id }
                val i = g.first()
                val carry = LinkedHashMap<String, Double>()
                bags.forEach { (_, l) ->
                    val here = g.filter { p -> rows[p.id].orEmpty().any { it.bag == l.key } }
                    if (here.isNotEmpty()) {
                        val sum = here.sumOf { st[it.id] ?: 0.0 }
                        val own = here.firstNotNullOfOrNull { p -> rows[p.id].orEmpty().first { it.bag == l.key }.qty }
                        carry[l.key] = round(own?.let { minOf(it, sum) } ?: sum)
                    }
                }
                val best = g.maxOf { state.condition(it) }
                TableLine(id, i.name.trim(), i.cat.name, i.unit, i.weightG?.let { round(it) }, Kcal.per(i)?.let { round(it) }, round(g.sumOf { st[it.id] ?: 0.0 }), carry,
                    if (i.consumable && i.freshLife == null) null else best, i.note.trim())
            }
        val live = all.map { it.id }.toSet()
        val o = JSONObject(); known.filter { it.key in live || docs.not() }.forEach { (k, v) -> o.put(k.toString(), v) }
        save(File(dir(ctx), "ids.json"), o.toString().toByteArray())
        return Snap(BagTable(bags.map { (k, l) -> l.key to "${Lang.tr(k.label)}: ${Lang.tr(l.name)}" }, lines), pieces)
    }

    private fun round(d: Double) = Math.round(d * 1e4) / 1e4

    private fun save(f: File, b: ByteArray) { val t = File(f.path + ".tmp"); t.writeBytes(b); t.renameTo(f) }

    /** Everything that is worth writing; wear alone changes by the hour and waits for the next real change. */
    private fun sig(t: BagTable) = hash((Lang.code + t.layouts + t.lines.map { it.copy(cond = null) }).toByteArray())

    /** What was written under each stamp, to tell later what the owner has changed: also in a copy that lay on a computer for a week. */
    private fun remember(ctx: Context, stamp: String, t: BagTable) {
        val o = JSONObject()
        o.put("layouts", JSONArray(t.layouts.map { JSONArray(listOf(it.first, it.second)) }))
        o.put("lines", JSONArray(t.lines.map { l ->
            JSONObject().put("id", l.id).put("name", l.name).put("cat", l.cat).put("unit", l.unit).put("weight", l.weight).put("kcal", l.kcal).put("stock", l.stock)
                .put("note", l.note).put("carry", JSONObject(l.carry as Map<*, *>))
        }))
        val d = File(dir(ctx), "written").apply { mkdirs() }
        val f = File(d, "$stamp.gz")
        GZIPOutputStream(f.outputStream()).use { it.write(o.toString().toByteArray()) }
        d.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
    }

    private fun recall(ctx: Context, stamp: String): BagTable? = runCatching {
        if (stamp.isEmpty() || !stamp.all { it.isLetterOrDigit() }) return null
        val o = JSONObject(GZIPInputStream(File(dir(ctx), "written/$stamp.gz").inputStream()).use { String(it.readBytes()) })
        fun JSONObject.num(k: String) = if (has(k) && !isNull(k)) getDouble(k) else null
        BagTable(o.getJSONArray("layouts").let { a -> (0 until a.length()).map { a.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } } },
            o.getJSONArray("lines").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.map { l ->
                val c = l.getJSONObject("carry")
                TableLine(l.getString("id"), l.getString("name"), l.getString("cat"), l.getString("unit"), l.num("weight"), l.num("kcal"), l.num("stock"),
                    c.keys().asSequence().associateWith { c.getDouble(it) }, null, l.optString("note"))
            })
    }.getOrNull()

    // ---------- both ways ----------

    enum class Done { WRITTEN, SAME, ASK, OFF, FAILED }

    /**
     * Looks at the file first: with changes of the owner in it nothing is written and the answer is awaited.
     * Else the bag goes into the file, if it differs from what was written last.
     */
    private suspend fun sync(ctx: Context, state: AppState): Done = lock.withLock {
        if (!on) return@withLock Done.OFF
        withContext(Dispatchers.IO) {
            try {
                var done = Done.SAME
                for (attempt in 1..3) {
                    val doc = find(ctx)
                    val s = snap(ctx, state)
                    if (doc == null) { put(ctx, make(ctx, NAME), TableFile.fresh(s.table, Words), s.table); done = Done.WRITTEN; break }
                    val b = read(ctx, doc.uri)
                    val p = prefs(ctx)
                    val changed = hash(b) != p.getString("hash", null)
                    var file: TableFile? = null
                    if (changed) {
                        file = try { TableFile.open(b) } catch (_: Xlsx.Broken) { null }
                        // The app itself was stopped in the middle of writing
                        if (file == null && p.getBoolean("writing", false)) { put(ctx, doc.uri, TableFile.fresh(s.table, Words), s.table); done = Done.WRITTEN; break }
                        val plan = file?.plan(recall(ctx, file.stamp), s.table, Words)
                        if (plan == null || !plan.empty) {
                            withContext(Dispatchers.Main) { waiting = Ask(plan, s.table, b, true) }
                            done = Done.ASK; break
                        }
                    }
                    val stale = changed && file!!.stamp != p.getString("stamp", null)
                    if (!stale && sig(s.table) == p.getString("sig", null)) { if (changed) p.edit().putString("hash", hash(b)).apply(); break }
                    // Somebody saved the file while it was being read: start again
                    if (find(ctx)?.modified != doc.modified) continue
                    put(ctx, doc.uri, file ?: TableFile.open(b)!!, s.table); done = Done.WRITTEN; break
                }
                withContext(Dispatchers.Main) {
                    trouble = null
                    if (done != Done.ASK) { waiting = null; lastOk = System.currentTimeMillis(); prefs(ctx).edit().putLong("ok", lastOk).apply() }
                }
                done
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val lost = e is SecurityException || e.message == "no folder" || e is IllegalArgumentException
                withContext(Dispatchers.Main) { trouble = if (lost) "Папка с файлом недоступна. Выбери её снова." else "Не получилось записать файл. Возможно, он занят другой программой." }
                Done.FAILED
            }
        }
    }

    private fun put(ctx: Context, u: Uri, f: TableFile, t: BagTable) {
        val stamp = System.currentTimeMillis().toString(36) + (100..999).random()
        val b = f.write(t, stamp, Words)
        remember(ctx, stamp, t)
        val p = prefs(ctx)
        p.edit().putBoolean("writing", true).commit()
        ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(b) }
        if (!read(ctx, u).contentEquals(b)) throw java.io.IOException("not written")
        p.edit().putString("hash", hash(b)).putString("sig", sig(t)).putString("stamp", stamp).putBoolean("writing", false).commit()
    }

    /** The app has come to the screen: the file is looked at, and the owner is asked about what is new in it. */
    suspend fun visit(ctx: Context, state: AppState) {
        if (!on || !auto) return
        if (sync(ctx, state) == Done.ASK) waiting?.let { if (hash(it.bytes) != later) ask = it }
    }

    /** Something changed in the app: the file follows without a question. */
    suspend fun follow(ctx: Context, state: AppState) { if (on && auto) sync(ctx, state) }

    /** The app leaves the screen, perhaps for Excel itself: the last change must be in the file by then. */
    fun leave(ctx: Context, state: AppState) { if (on && auto) scope.launch { sync(ctx, state) } }

    /** The buttons «Импорт» and «Экспорт»: the same look at the file, with an answer in words. */
    suspend fun byHand(ctx: Context, state: AppState, import: Boolean) {
        when (sync(ctx, state)) {
            Done.ASK -> ask = waiting
            Done.WRITTEN -> state.message = if (import) "📊 Новых правок в файле нет. Рюкзак записан в файл" else "📊 Рюкзак записан в файл Excel"
            Done.SAME -> state.message = if (import) "📊 Новых правок в файле нет" else "📊 В файле уже всё как в рюкзаке"
            else -> trouble?.let { state.message = it }
        }
    }

    /** A copy of the table picked by hand: sent back from a computer or by somebody. */
    suspend fun fromOther(ctx: Context, state: AppState, u: Uri) {
        val a = withContext(Dispatchers.IO) {
            val b = runCatching { read(ctx, u) }.getOrNull() ?: return@withContext null
            val s = snap(ctx, state)
            val f = try { TableFile.open(b) } catch (_: Xlsx.Broken) { null }
            f?.let { Ask(it.plan(recall(ctx, it.stamp), s.table, Words), s.table, b, false) }
        }
        when {
            a == null -> state.message = "Это не таблица Rucksaga или файл повреждён"
            a.plan!!.empty -> state.message = "📊 Новых правок в файле нет"
            else -> ask = a
        }
    }

    fun postpone() {
        ask?.let { if (it.own) later = hash(it.bytes) }
        ask = null
    }

    /** «Импортировать»: [app] holds the cells (thing + field) where the owner keeps the number of the bag, [stay] the erased things that stay. */
    fun accept(ctx: Context, state: AppState, a: Ask, app: Set<String>, stay: Set<String>) {
        val plan = a.plan ?: return
        // The question closes at once, so the work goes on in the scope of the app, not of its screen
        ask = null
        scope.launch { take(ctx, state, a, plan, app, stay) }
    }

    private suspend fun take(ctx: Context, state: AppState, a: Ask, plan: TablePlan, app: Set<String>, stay: Set<String>) {
        val undo = lock.withLock {
            val s = withContext(Dispatchers.IO) { snap(ctx, state) }
            val u = state.importTable(s, plan.changes.filterIsInstance<TableChange.Edit>().filter { "${it.id}|${it.field}" !in app },
                plan.changes.filterIsInstance<TableChange.New>(), plan.changes.filterIsInstance<TableChange.Gone>().map { it.id }.filter { it !in stay })
            // What was in the file has been dealt with: from now on it may be written again
            if (a.own) { prefs(ctx).edit().putString("hash", hash(a.bytes)).remove("sig").commit(); waiting = null }
            u
        }
        state.say("📊 Рюкзак обновлён из Excel", undo)
        if (on && (auto || a.own)) sync(ctx, state)
    }

    /** «Не импортировать»: the file becomes as the bag is; what was in it is kept next to it under another name. */
    fun refuse(ctx: Context, state: AppState, a: Ask) {
        ask = null
        if (a.own) scope.launch { restore(ctx, state) }
    }

    private suspend fun restore(ctx: Context, state: AppState) {
        val name = "Rucksaga " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss")) + ".xlsx"
        val ok = lock.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val doc = find(ctx) ?: throw java.io.IOException("no file")
                    val b = read(ctx, doc.uri)
                    val copy = make(ctx, name)
                    ctx.contentResolver.openOutputStream(copy, "wt")!!.use { it.write(b) }
                    if (!read(ctx, copy).contentEquals(b)) throw java.io.IOException("no copy")
                    val t = snap(ctx, state).table
                    val f = try { TableFile.open(b) } catch (_: Xlsx.Broken) { null }
                    put(ctx, doc.uri, f ?: TableFile.fresh(t, Words), t)
                }.isSuccess
            }
        }
        if (ok) { waiting = null; trouble = null; state.say("📊 Рюкзак не изменился. Файл с твоими правками сохранён рядом: $name") }
        else trouble = "Не получилось записать файл. Возможно, он занят другой программой."
    }
}
