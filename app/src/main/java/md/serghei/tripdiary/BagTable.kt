package md.serghei.tripdiary

import kotlin.math.abs

/** One thing of the bags as a line of the Excel table. [carry]: layout → how much of it goes there; no entry — it is not in that layout. */
data class TableLine(
    val id: String, val name: String, val cat: String, val unit: String, val weight: Double?, val kcal: Double?,
    val stock: Double?, val carry: Map<String, Double>, val cond: Int? = null, val note: String = "",
) {
    fun get(field: String): Any? = when (field) {
        "name" -> name; "cat" -> cat; "unit" -> unit; "weight" -> weight; "kcal" -> kcal; "stock" -> stock
        "note" -> note.ifBlank { null }; "cond" -> cond?.toDouble()
        else -> if (field.startsWith("@")) carry[field.drop(1)] else null
    }
}

/** All things of all layouts at one moment. [layouts]: key → title, in the order of the columns. */
class BagTable(val layouts: List<Pair<String, String>>, val lines: List<TableLine>) {
    val byId: Map<String, TableLine> = lines.associateBy { it.id }
}

/** How sections and units are called in the file, and back: the file may have been written in another language. */
interface TableWords {
    val cats: List<Pair<String, String>>
    val units: List<String>
    fun catOf(text: String): String?
    fun unit(code: String): String
    fun unitOf(text: String): String
    fun tr(s: String): String
}

/** One difference between the file and the bag. */
sealed class TableChange {
    /** A line the app has not seen. Fields the owner left empty are null and are filled in by the name. */
    class New(val row: Int, val name: String, val cat: String?, val unit: String?, val weight: Double?, val kcal: Double?, val stock: Double?,
              val carry: Map<String, Double>, val note: String) : TableChange()
    /** One cell. [clash]: the bag has changed this number too since the file was written; [was] is what it was then. */
    class Edit(val id: String, val field: String, val was: Any?, val app: Any?, val file: Any?, val clash: Boolean) : TableChange()
    class Gone(val id: String) : TableChange()
}

/** A cell that cannot be taken as it is. */
class TableIssue(val row: Int, val name: String, val field: String, val text: String, val kind: Kind) {
    enum class Kind { NUMBER, SECTION, NO_NAME, TWIN, LEFT }
}

class TablePlan(val changes: List<TableChange>, val issues: List<TableIssue>, val tooFew: Boolean) {
    /** Nothing in the file that the bag does not know. */
    val empty: Boolean get() = changes.isEmpty() && issues.isEmpty() && !tooFew
}

/**
 * The bag as an Excel file: one table for all layouts, a thing is a row, a layout is a column with amounts.
 * Column A and the first row are hidden and hold the keys by which rows and columns are found again, wherever
 * the owner has dragged or sorted them.
 */
class TableFile private constructor(private val x: Xlsx, private val sheet: Xlsx.Sheet, private val idCol: Int, private val keyRow: Int) {
    companion object {
        private const val KEYS = "#keys:"
        private const val ROWS = 1000
        val FIELDS = listOf("cat", "name", "unit", "weight", "kcal", "stock", "note")
        private val NUMBERS = setOf("weight", "kcal", "stock")

        fun titleOf(field: String) = when (field) {
            "cat" -> "Категория"; "name" -> "Вещь"; "unit" -> "Единица"; "weight" -> "Вес одной, г"; "kcal" -> "Ккал в одной"
            "stock" -> "Всего есть"; "cond" -> "Состояние, %"; "note" -> "Заметка"; else -> ""
        }

        /** Null: a sound file, but not the table of this app. Throws [Xlsx.Broken] for a file that cannot be read. */
        fun open(bytes: ByteArray): TableFile? {
            val x = Xlsx.open(bytes)
            for (ref in x.sheets) {
                val s = x.sheet(ref)
                for ((r, l) in s.rows) { if (r > 60) break; for ((c, e) in l.cells) if ((s.value(e) as? String)?.startsWith(KEYS) == true) return TableFile(x, s, c, r) }
            }
            return null
        }

        fun same(a: Any?, b: Any?): Boolean = when {
            a is Number && b is Number -> abs(a.toDouble() - b.toDouble()) < 1e-4 * maxOf(1.0, abs(a.toDouble()) / 100)
            a is String && b is String -> a.trim() == b.trim()
            else -> a == b
        }

        fun grams(unit: String): Double? = when (unit) { "г", "мл" -> 1.0; "кг", "л" -> 1000.0; else -> null }

        /** An empty file with the look of the table; the things are put in by [write]. */
        fun fresh(t: BagTable, w: TableWords): TableFile {
            val cols = listOf("cat", "name", "unit", "weight", "kcal", "stock") + t.layouts.map { "@" + it.first } + listOf("cond", "note")
            fun e(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
            fun str(c: Int, r: Int, s: Int, v: String) = "<c r=\"${Xlsx.letters(c)}$r\" s=\"$s\" t=\"inlineStr\"><is><t>${e(v)}</t></is></c>"
            // Styles: 1 total label, 2 kg, 3 whole number, 4 header, 5 text, 6 number, 7 layout, 8 wear, 9 total of the last line
            fun body(k: String) = when { k == "cat" || k == "name" || k == "note" -> 5; k == "cond" -> 8; k.startsWith("@") -> 7; else -> 6 }
            val head = StringBuilder()
            fun row(r: Int, mark: String, attr: String, cell: (Int, String) -> String) {
                head.append("<row r=\"$r\"$attr>").append(str(1, r, 0, mark))
                cols.forEachIndexed { i, k -> head.append(cell(i + 2, k)) }
                head.append("</row>")
            }
            row(1, KEYS, " hidden=\"1\"") { c, k -> str(c, 1, body(k), k) }
            listOf("#kg" to "Вес, кг", "#kcal" to "Калории, ккал", "#bare" to "Без веса, вещей").forEachIndexed { i, (m, title) ->
                row(i + 2, m, "") { c, k -> if (k == "cat") str(c, i + 2, 1, w.tr(title)) else "<c r=\"${Xlsx.letters(c)}${i + 2}\" s=\"${if (!k.startsWith("@")) 1 else if (i == 0) 2 else 3}\"/>" }
            }
            row(5, "#head", " ht=\"32\" customHeight=\"1\"") { c, k ->
                str(c, 5, 4, if (k.startsWith("@")) t.layouts.first { "@" + it.first == k }.second else w.tr(titleOf(k)))
            }
            val widths = cols.map { when { it == "cat" -> 21; it == "name" -> 24; it == "note" -> 24; it.startsWith("@") -> 14; it == "cond" -> 12; else -> 11 } }
            fun col(k: String) = Xlsx.letters(cols.indexOf(k) + 2)
            val lastNum = Xlsx.letters(cols.indexOf("cond") + 1)
            val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
            val h = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            fun list(at: String, items: List<String>) = items.joinToString(",").takeIf { l -> l.length <= 250 && items.none { "," in it || "\"" in it } }
                ?.let { "<dataValidation type=\"list\" allowBlank=\"1\" sqref=\"$at\"><formula1>\"${e(it)}\"</formula1></dataValidation>" }
            val rules = listOfNotNull(list("${col("cat")}6:${col("cat")}$ROWS", w.cats.map { it.second }), list("${col("unit")}6:${col("unit")}$ROWS", w.units.map { w.unit(it) }),
                "<dataValidation type=\"decimal\" operator=\"greaterThanOrEqual\" allowBlank=\"1\" showErrorMessage=\"1\" error=\"${e(w.tr("Здесь нужно число: 0 или больше"))}\" " +
                    "sqref=\"${col("weight")}6:$lastNum$ROWS\"><formula1>0</formula1></dataValidation>")
            val table = "$h<worksheet xmlns=\"$ns\"><sheetViews><sheetView workbookViewId=\"0\" tabSelected=\"1\"><pane xSplit=\"3\" ySplit=\"5\" topLeftCell=\"D6\" activePane=\"bottomRight\" state=\"frozen\"/></sheetView></sheetViews>" +
                "<sheetFormatPr defaultRowHeight=\"15\"/><cols><col min=\"1\" max=\"1\" width=\"6\" hidden=\"1\" customWidth=\"1\"/>" +
                widths.mapIndexed { i, x -> "<col min=\"${i + 2}\" max=\"${i + 2}\" width=\"$x\" customWidth=\"1\"/>" }.joinToString("") + "</cols><sheetData>$head</sheetData>" +
                "<autoFilter ref=\"B5:${Xlsx.letters(cols.size + 1)}$ROWS\"/><dataValidations count=\"${rules.size}\">${rules.joinToString("")}</dataValidations></worksheet>"

            val sums = StringBuilder("<row r=\"1\" hidden=\"1\">" + str(1, 1, 0, "#totals") + "</row><row r=\"2\">" + str(1, 2, 0, "") + str(2, 2, 4, w.tr("Вес, кг")) + "</row>")
            val totals = "$h<worksheet xmlns=\"$ns\"><sheetFormatPr defaultRowHeight=\"15\"/><cols><col min=\"1\" max=\"1\" width=\"6\" hidden=\"1\" customWidth=\"1\"/>" +
                "<col min=\"2\" max=\"2\" width=\"26\" customWidth=\"1\"/><col min=\"3\" max=\"40\" width=\"18\" customWidth=\"1\"/></cols><sheetData>$sums</sheetData></worksheet>"
            val how = listOf(
                "Новая вещь: впиши строку внизу листа с вещами. Хватит названия и числа в раскладке.",
                "Положить в раскладку: число в её колонке. Убрать из раскладки: сотри число.",
                "Кончилось, но вещь остаётся в списке: поставь 0.",
                "Убрать вещь совсем: удали строку. Приложение переспросит.",
                "Состояние считает приложение, правки в этой колонке не учитываются.",
                "Вес и калории вверху и лист «Итоги» считаются сами.",
                "Для г и мл вес одной не нужен: 300 г весят 300 г. Калории при этом на один грамм.",
                "Свои листы можно добавлять: приложение их не трогает.",
                "Новую раскладку создавай в приложении: колонка появится здесь сама.",
            ).mapIndexed { i, s -> "<row r=\"${i + 1}\">" + str(1, i + 1, 0, w.tr(s)) + "</row>" }.joinToString("")
            val help = "$h<worksheet xmlns=\"$ns\"><sheetFormatPr defaultRowHeight=\"15\"/><cols><col min=\"1\" max=\"1\" width=\"95\" customWidth=\"1\"/></cols><sheetData>$how</sheetData></worksheet>"
            val r = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
            val ct = "application/vnd.openxmlformats-officedocument.spreadsheetml"
            fun font(x: String) = "<font>$x<sz val=\"11\"/>"
            fun xf(num: Int, font: Int, fill: Int, border: Int, center: Boolean, wrap: Boolean = false) = "<xf numFmtId=\"$num\" fontId=\"$font\" fillId=\"$fill\" borderId=\"$border\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\">" +
                "<alignment vertical=\"center\"${if (center) " horizontal=\"center\"" else ""}${if (wrap) " wrapText=\"1\"" else ""}/></xf>"
            val fills = listOf("DCE8DD", "2E5139", "FFF6DC", "EEEEEE").joinToString("") { "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF$it\"/><bgColor indexed=\"64\"/></patternFill></fill>" }
            val line = listOf("left", "right", "top", "bottom").joinToString("") { "<$it style=\"thin\"><color rgb=\"FFD0D0D0\"/></$it>" }
            val styles = "$h<styleSheet xmlns=\"$ns\"><numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"0.0\"/></numFmts>" +
                "<fonts count=\"4\">${font("")}<name val=\"Calibri\"/></font>${font("<b/>")}<name val=\"Calibri\"/></font>${font("<b/>")}<color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>${font("")}<color rgb=\"FF777777\"/><name val=\"Calibri\"/></font></fonts>" +
                "<fills count=\"6\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill>$fills</fills>" +
                "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border><border>$line<diagonal/></border></borders>" +
                "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"10\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
                xf(0, 1, 2, 0, false) + xf(164, 1, 2, 0, true) + xf(1, 1, 2, 0, true) + xf(0, 2, 3, 1, true, true) + xf(0, 0, 0, 1, false) + xf(0, 0, 0, 1, true) + xf(0, 0, 4, 1, true) + xf(0, 3, 5, 1, true) + xf(2, 1, 2, 0, true) +
                "</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>"
            val names = listOf("Вещи", "Итоги", "Как пользоваться").map { w.tr(it).take(31) }
            val x = Xlsx.of(linkedMapOf(
                "[Content_Types].xml" to "$h<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/xl/workbook.xml\" ContentType=\"$ct.sheet.main+xml\"/>" + (1..3).joinToString("") { "<Override PartName=\"/xl/worksheets/sheet$it.xml\" ContentType=\"$ct.worksheet+xml\"/>" } + "<Override PartName=\"/xl/styles.xml\" ContentType=\"$ct.styles+xml\"/></Types>",
                "_rels/.rels" to "$h<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"$r/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
                "xl/workbook.xml" to "$h<workbook xmlns=\"$ns\" xmlns:r=\"$r\"><sheets>" + names.mapIndexed { i, n -> "<sheet name=\"${e(n)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets>" +
                    "<calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>",
                "xl/_rels/workbook.xml.rels" to "$h<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" + (1..3).joinToString("") { "<Relationship Id=\"rId$it\" Type=\"$r/worksheet\" Target=\"worksheets/sheet$it.xml\"/>" } + "<Relationship Id=\"rId4\" Type=\"$r/styles\" Target=\"styles.xml\"/></Relationships>",
                "xl/worksheets/sheet1.xml" to table, "xl/worksheets/sheet2.xml" to totals, "xl/worksheets/sheet3.xml" to help, "xl/styles.xml" to styles,
            ))
            return TableFile(x, x.sheet(x.sheets[0]), 1, 1)
        }
    }

    /** Which writing of the app this file grew from. */
    val stamp: String get() = (sheet.value(keyRow, idCol) as String).removePrefix(KEYS)

    private fun keys(): Map<String, Int> = sheet.rows.getValue(keyRow).cells.entries.filter { it.key != idCol }
        .mapNotNull { (c, e) -> (sheet.value(e) as? String)?.let { it to c } }.reversed().toMap()
    private fun mark(m: String): Int? = sheet.rows.keys.firstOrNull { sheet.value(it, idCol) == m }
    private val headRow: Int get() = mark("#head") ?: (keyRow + 4)

    // ---------- reading ----------

    private class Raw(val row: Int, val id: String?, val f: Map<String, Any?>)

    private fun raws(): List<Raw> {
        val keys = keys().filter { it.key in FIELDS || it.key.startsWith("@") }
        return sheet.rows.tailMap(headRow, false).map { (r, l) ->
            Raw(r, sheet.value(r, idCol)?.toString()?.takeIf { it.startsWith("r") }, keys.mapValues { (_, c) -> l.cells[c]?.let { sheet.value(it) } })
        }
    }

    /** What the owner changed in the file. [base] is the table as the app wrote it with this file's [stamp], if it is remembered. */
    fun plan(base: BagTable?, app: BagTable, w: TableWords): TablePlan {
        val changes = ArrayList<TableChange>(); val issues = ArrayList<TableIssue>()
        val seen = HashSet<String>()
        val raws = raws().filter { r -> r.f.any { it.value != null } }
        val ids = raws.mapNotNull { it.id }.toSet()
        fun clean(v: Any?): String = (if (v is Double && v == Math.rint(v)) v.toLong().toString() else v?.toString() ?: "").trim()
        val layouts = app.layouts.map { "@" + it.first }.toSet()

        for (r in raws) {
            val name = clean(r.f["name"])
            // Only what the owner erased is left of the row: the hidden key
            val blank = r.f.all { (k, v) -> v == null || k == "cat" || k == "unit" }
            if (name.isEmpty()) {
                if (r.id != null && blank) continue
                if (r.id == null) { if (!blank) issues += TableIssue(r.row, "", "name", "", TableIssue.Kind.NO_NAME); continue }
            }
            // The numbers and words of the row; a cell that cannot be read is told about and left as it is in the bag
            val got = HashMap<String, Any?>()
            for ((k, v) in r.f) {
                if (k.startsWith("@") && k !in layouts) continue
                got[k] = when {
                    k == "name" -> name.ifEmpty { issues += TableIssue(r.row, "", k, "", TableIssue.Kind.NO_NAME); null } ?: continue
                    k == "note" -> clean(v).ifEmpty { null }
                    k == "unit" -> if (v == null) { if (r.id != null) continue else null } else w.unitOf(clean(v))
                    k == "cat" -> if (v == null) { if (r.id != null) continue else null }
                        else w.catOf(clean(v)) ?: run { issues += TableIssue(r.row, name, k, clean(v), TableIssue.Kind.SECTION); null } ?: continue
                    v == null -> null
                    else -> {
                        val n = (v as? Double) ?: clean(v).replace(" ", "").replace("\u00a0", "").replace(',', '.').toDoubleOrNull()
                        if (n == null || n < 0 || n > 1e7 || n.isNaN()) { issues += TableIssue(r.row, name, k, clean(v), TableIssue.Kind.NUMBER); continue }
                        Math.round(n * 1e6) / 1e6
                    }
                }
            }
            var id = r.id?.takeIf { it !in seen }
            var was = id?.let { base?.byId?.get(it) }
            var now = id?.let { app.byId[it] }
            // Without the memory of what was written the number alone proves nothing: after a new install it may be another thing
            if (now != null && was == null && !now.name.equals(name, true)) now = null
            if (now == null && was != null) {
                // Taken out of the bag since; the owner may still have changed its row
                seen += id!!
                if (got.any { (k, v) -> !same(v, was!!.get(k)) }) issues += TableIssue(r.row, name, "", "", TableIssue.Kind.LEFT)
                continue
            }
            if (now == null) {
                val unit = got["unit"] as String?
                val twin = app.lines.filter { it.name.equals(name, true) && (unit == null || it.unit == unit) }
                val free = twin.firstOrNull { it.id !in seen && (base == null || it.id !in ids) }
                if (free != null) { now = free; id = free.id; was = null }
                else if (twin.isNotEmpty()) { issues += TableIssue(r.row, name, "", "", TableIssue.Kind.TWIN); continue }
            }
            if (now == null) {
                changes += TableChange.New(r.row, name, got["cat"] as String?, got["unit"] as String?, got["weight"] as Double?, got["kcal"] as Double?, got["stock"] as Double?,
                    got.filter { it.key.startsWith("@") && it.value != null }.map { it.key.drop(1) to it.value as Double }.toMap(), got["note"] as String? ?: "")
                continue
            }
            seen += id!!
            for ((k, v) in got) {
                val a = now.get(k)
                if (same(v, a)) continue
                // Nothing to compare with: an empty cell is no wish to erase
                if (was == null && v == null) continue
                val b = was?.get(k)
                if (was != null && same(v, b)) continue
                changes += TableChange.Edit(id, k, b, a, v, clash = was == null || !same(a, b))
            }
        }
        val gone = base?.lines.orEmpty().map { it.id }.filter { it !in seen && it in app.byId }
        val tooFew = base != null && gone.size > 3 && gone.size * 2 > base.lines.size
        if (!tooFew) gone.forEach { changes += TableChange.Gone(it) }
        return TablePlan(changes, issues, tooFew)
    }

    // ---------- writing ----------

    /** Brings the file to what the bag is now. The owner's own sheets, columns and colours stay. */
    fun write(t: BagTable, stamp: String, w: TableWords): ByteArray {
        words = w
        val totals = x.sheets.filter { it.path != sheet.ref.path }.map { x.sheet(it) }.firstOrNull { it.value(1, 1) == "#totals" }
        // The owner added something that leans on places of cells: then nothing is moved, only filled in and erased
        val plain = !foreign() && !x.mentions(sheet.ref.name, setOfNotNull(sheet.ref.path, totals?.ref?.path))
        columns(t, plain, w)
        rows(t, plain, w)
        sums(t)
        sheet.put(keyRow, idCol, KEYS + stamp)
        x.save(sheet)
        totals?.let { if (totals(it, t, w)) x.save(it) }
        x.recount()
        return x.bytes()
    }

    private fun foreign(): Boolean {
        if (sheet.root.kids().any { it.local in setOf("mergeCells", "hyperlinks", "legacyDrawing", "drawing", "conditionalFormatting", "tableParts", "extLst") }) return true
        val own = keys().values.toSet() + idCol
        val head = headRow
        return sheet.rows.any { (r, l) -> l.cells.any { (c, e) -> sheet.value(e) != null && c !in own || r > head && sheet.formula(e) } || r > head && l.el.kids().any { it.local != "c" } }
    }

    private fun columns(t: BagTable, plain: Boolean, w: TableWords) {
        val head = headRow
        // Layouts that are gone
        val live = t.layouts.map { "@" + it.first }.toSet()
        keys().filter { it.key.startsWith("@") && it.key !in live }.entries.sortedByDescending { it.value }.forEach { (_, c) ->
            sheet.rows.values.forEach { l -> if (plain) l.cells.remove(c) else sheet.put(l, c, null) }
            if (plain) { sheet.shift(c + 1, -1); filterEnd(-1) }
        }
        fun add(key: String, title: String) {
            val k = keys()
            val like = k.entries.filter { it.key.startsWith("@") }.maxByOrNull { it.value }?.value
            val end = maxOf(k.values.maxOrNull() ?: idCol, sheet.rows.values.maxOf { it.cells.lastEntry()?.key ?: 0 }) + 1
            val at = if (plain && key.startsWith("@") && like != null) like + 1 else end
            if (at != end) { sheet.shift(at, 1); filterEnd(1) }
            val look = if (key.startsWith("@")) like else k["stock"]
            sheet.rows.forEach { (r, l) -> if (r >= keyRow) look?.let { l.cells[it]?.getAttribute("s") }?.takeIf { it.isNotEmpty() }?.let { sheet.put(l, at, null, style = it) } }
            sheet.put(keyRow, at, key); sheet.put(head, at, title)
        }
        (FIELDS + "cond").forEach { if (it !in keys()) add(it, w.tr(titleOf(it))) }
        t.layouts.forEach { (key, title) ->
            val c = keys()["@$key"]
            if (c == null) add("@$key", title) else if (!same(sheet.value(head, c), title)) sheet.put(head, c, title)
        }
    }

    private fun filterEnd(by: Int) {
        val f = sheet.root.kid("autoFilter") ?: return
        val (a, b) = f.getAttribute("ref").split(":").takeIf { it.size == 2 } ?: return
        f.setAttribute("ref", a + ":" + Xlsx.letters(Xlsx.column(b) + by) + b.dropWhile { it.isLetter() })
        x.forgetFilter()
        sheet.root.kid("dataValidations")?.kids("dataValidation").orEmpty().filter { it.getAttribute("type") == "decimal" }.forEach { d ->
            d.getAttribute("sqref").split(":").takeIf { it.size == 2 && ' ' !in it[1] }?.let { (from, to) ->
                d.setAttribute("sqref", from + ":" + Xlsx.letters(Xlsx.column(to) + by) + to.dropWhile { it.isLetter() })
            }
        }
        // A filter by one column may now stand on another one: all rows are shown again
        f.kids().forEach { f.removeChild(it) }
        sheet.rows.values.forEach { if (sheet.value(it.cells[idCol] ?: return@forEach)?.toString()?.startsWith("r") == true) it.el.removeAttribute("hidden") }
    }

    private fun rows(t: BagTable, plain: Boolean, w: TableWords) {
        val head = headRow; val keys = keys()
        val own = keys.filter { it.key in FIELDS || it.key == "cond" || it.key.startsWith("@") }
        fun fill(l: Xlsx.Sheet.Line, i: TableLine) {
            val idCell = l.cells[idCol]
            if (idCell == null || sheet.value(idCell) != i.id) sheet.put(l, idCol, i.id)
            own.forEach { (k, c) ->
                val want: Any? = when (k) { "cat" -> w.cats.firstOrNull { it.first == i.cat }?.second ?: i.cat; "unit" -> w.unit(i.unit); else -> i.get(k) }
                val cell = l.cells[c]
                val have = cell?.let { sheet.value(it) }
                val keep = same(have, want) || have is String && want is String && have.equals(want, true) && k != "name" && k != "note"
                if (cell == null || !keep) sheet.put(l, c, want, style = sheet.style(keyRow, c))
            }
        }
        val old = sheet.rows.tailMap(head, false).toMap()
        val byId = HashMap<String, Xlsx.Sheet.Line>()
        old.values.forEach { l -> l.cells[idCol]?.let { sheet.value(it) as? String }?.let { id -> if (id in t.byId && id !in byId) byId[id] = l } }
        if (plain) {
            val order = ArrayList(old.values.mapNotNull { l -> byId.entries.firstOrNull { it.value === l }?.key })
            t.lines.filter { it.id !in byId }.forEach { n ->
                byId[n.id] = sheet.newRow()
                // Next to its section, where the rows of the section lie
                val at = order.indexOfLast { t.byId.getValue(it).cat == n.cat }
                if (at >= 0) order.add(at + 1, n.id) else order.add(n.id)
            }
            old.keys.forEach { sheet.rows.remove(it) }
            order.forEachIndexed { i, id -> sheet.rows[head + 1 + i] = byId.getValue(id).also { fill(it, t.byId.getValue(id)) } }
        } else {
            old.forEach { (_, l) ->
                val i = byId.entries.firstOrNull { it.value === l }?.key?.let { t.byId.getValue(it) }
                if (i != null) fill(l, i)
                else if (l.cells[idCol]?.let { sheet.value(it) } != null || keys["name"]?.let { c -> l.cells[c]?.let { sheet.value(it) } } != null) {
                    l.cells[idCol]?.let { sheet.put(l, idCol, null) }
                    own.values.forEach { c -> l.cells[c]?.let { sheet.put(l, c, null) } }
                }
            }
            var next = (sheet.rows.entries.lastOrNull { (_, l) -> l.cells.values.any { sheet.value(it) != null } }?.key ?: head).coerceAtLeast(head) + 1
            t.lines.filter { it.id !in byId }.forEach { n -> fill(sheet.rows.getOrPut(next++) { sheet.newRow() }, n) }
        }
    }

    private fun weigh(i: TableLine, q: Double) = (grams(i.unit) ?: i.weight ?: 0.0) * q
    private fun range(k: String, sheetName: String = ""): String {
        val c = Xlsx.letters(keys().getValue(k)); val to = maxOf(ROWS, sheet.lastRow())
        return "$sheetName\$$c\$${headRow + 1}:\$$c\$$to"
    }
    private lateinit var words: TableWords
    /** Kilograms of a layout; [only] narrows it to one section. */
    private fun weight(q: String, s: String, only: String): String {
        val u = range("unit", s)
        fun any(vararg c: String) = c.joinToString("+") { "($u=\"${words.unit(it)}\")" }
        return "(SUMPRODUCT($q,(${any("г", "мл")})$only)+1000*SUMPRODUCT($q,(${any("кг", "л")})$only)+SUMPRODUCT($q,${range("weight", s)},(1-(${any("г", "мл", "кг", "л")}))$only))/1000"
    }

    private fun sums(t: BagTable) {
        val keys = keys()
        t.layouts.forEach { (key, _) ->
            val c = keys.getValue("@$key"); val q = range("@$key")
            val here = t.lines.mapNotNull { i -> i.carry[key]?.let { i to it } }
            // «*1» turns TRUE into 1: SUMPRODUCT takes a bare TRUE for nothing
            mark("#kg")?.let { sheet.put(it, c, here.sumOf { (i, n) -> weigh(i, n) } / 1000, weight(q, "", "*1")) }
            mark("#kcal")?.let { sheet.put(it, c, here.sumOf { (i, n) -> (i.kcal ?: 0.0) * n }, "SUMPRODUCT($q,${range("kcal")})") }
            mark("#bare")?.let { r ->
                val u = range("unit")
                val measured = listOf("г", "мл", "кг", "л").joinToString("+") { "($u=\"${words.unit(it)}\")" }
                sheet.put(r, c, here.count { (i, n) -> n > 0 && i.weight == null && grams(i.unit) == null }, "SUMPRODUCT(($q>0)*(${range("weight")}=\"\")*(1-($measured)))")
            }
        }
    }

    /** The sheet with weights by sections is written anew; when the owner has put something of their own there, it is left alone. */
    private fun totals(s: Xlsx.Sheet, t: BagTable, w: TableWords): Boolean {
        val width = s.rows.values.maxOf { it.cells.lastEntry()?.key ?: 0 }
        val old = s.rows.values.sumOf { l -> l.cells.values.count { s.value(it) != null } }
        val note = (s.value(1, 2) as? Double)?.toInt()
        if (note != null && note != old) return false
        val name = "'" + sheet.ref.name.replace("'", "''") + "'!"
        // The look is taken from the table: Excel numbers the styles anew each time it saves the file
        fun look(row: Int?, key: String) = row?.let { r -> keys()[key]?.let { sheet.style(r, it) } }
        val first = "@" + t.layouts.first().first
        val headS = look(headRow, "name"); val textS = look(keyRow, "name"); val numS = look(keyRow, first); val sumS = look(mark("#kg"), "cat"); val totS = look(mark("#kg"), first)
        s.rows.values.forEach { l -> for (c in 2..width) l.cells.remove(c) }
        s.rows.keys.filter { it > 2 }.forEach { s.rows.remove(it) }
        s.put(2, 2, w.tr("Вес, кг"), style = headS)
        t.layouts.forEachIndexed { j, l -> s.put(2, 3 + j, l.second, style = headS) }
        var r = 3
        w.cats.forEach { (code, label) ->
            s.put(r, 2, label, style = textS)
            t.layouts.forEachIndexed { j, (key, _) ->
                val v = t.lines.filter { it.cat == code }.sumOf { i -> weigh(i, i.carry[key] ?: 0.0) } / 1000
                s.put(r, 3 + j, Math.round(v * 1000) / 1000.0, "ROUND(" + weight(range("@$key", name), name, "*(${range("cat", name)}=\$B$r)") + ",3)", numS)
            }
            r++
        }
        s.put(r, 2, w.tr("Всего"), style = sumS)
        t.layouts.forEachIndexed { j, (key, _) ->
            val c = Xlsx.letters(3 + j)
            s.put(r, 3 + j, Math.round(t.lines.sumOf { i -> weigh(i, i.carry[key] ?: 0.0) }) / 1000.0, "SUM(${c}3:$c${r - 1})", totS)
        }
        // How many cells are ours: another number next time means that the owner wrote something here
        s.put(1, 2, s.rows.values.sumOf { l -> l.cells.values.count { s.value(it) != null } } + 1)
        return true
    }
}
