package md.serghei.tripdiary

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * An .xlsx file opened for small changes: everything that is not touched (the owner's own sheets, colours, widths)
 * goes back as it was. No Android in here, so that it can be tested on a computer.
 */
class Xlsx private constructor(private val parts: LinkedHashMap<String, ByteArray>) {
    class Broken(why: String) : Exception(why)

    companion object {
        private const val MAX = 40L * 1024 * 1024

        fun open(bytes: ByteArray): Xlsx {
            val parts = LinkedHashMap<String, ByteArray>()
            var total = 0L
            try {
                ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        if (e.isDirectory) continue
                        val out = ByteArrayOutputStream(); val buf = ByteArray(16384)
                        while (true) {
                            val n = z.read(buf); if (n < 0) break
                            total += n; if (total > MAX) throw Broken("too big")
                            out.write(buf, 0, n)
                        }
                        parts[e.name.trimStart('/')] = out.toByteArray()
                    }
                }
            } catch (e: Broken) { throw e } catch (e: Exception) { throw Broken(e.message ?: "zip") }
            if ("xl/workbook.xml" !in parts) throw Broken("no workbook")
            return Xlsx(parts).also { it.sheets }
        }

        fun of(parts: Map<String, String>) = Xlsx(LinkedHashMap(parts.mapValues { it.value.toByteArray(Charsets.UTF_8) }))

        fun parse(b: ByteArray): Element = try {
            DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false; isExpandEntityReferences = false }
                .newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) } }
                .parse(ByteArrayInputStream(b)).documentElement
        } catch (e: Exception) { throw Broken(e.message ?: "xml") }

        private fun esc(s: String, attr: Boolean, sb: StringBuilder) {
            for (c in s) when {
                c == '&' -> sb.append("&amp;"); c == '<' -> sb.append("&lt;"); c == '>' -> sb.append("&gt;")
                attr && c == '"' -> sb.append("&quot;")
                attr && (c == '\n' || c == '\t') || c == '\r' -> sb.append("&#").append(c.code).append(';')
                c < ' ' && c != '\n' && c != '\t' -> {}
                else -> sb.append(c)
            }
        }

        private fun write(n: Node, sb: StringBuilder) {
            when (n.nodeType) {
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> esc(n.nodeValue ?: "", false, sb)
                Node.ELEMENT_NODE -> {
                    sb.append('<').append(n.nodeName)
                    val a = n.attributes
                    for (i in 0 until a.length) { sb.append(' ').append(a.item(i).nodeName).append("=\""); esc(a.item(i).nodeValue ?: "", true, sb); sb.append('"') }
                    var c = n.firstChild
                    if (c == null) { sb.append("/>"); return }
                    sb.append('>')
                    while (c != null) { write(c, sb); c = c.nextSibling }
                    sb.append("</").append(n.nodeName).append('>')
                }
            }
        }

        fun text(root: Element): ByteArray =
            StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n").also { write(root, it) }.toString().toByteArray(Charsets.UTF_8)

        fun letters(col: Int): String { var c = col; var s = ""; while (c > 0) { s = ('A' + (c - 1) % 26) + s; c = (c - 1) / 26 }; return s }
        fun column(ref: String): Int = ref.takeWhile { it.isLetter() }.uppercase().fold(0) { a, c -> a * 26 + (c - 'A' + 1) }
    }

    class SheetRef(val name: String, val path: String)

    val sheets: List<SheetRef> by lazy {
        val rels = parts["xl/_rels/workbook.xml.rels"]?.let { parse(it).kids("Relationship").associate { r -> r.getAttribute("Id") to r.getAttribute("Target") } }.orEmpty()
        parse(parts.getValue("xl/workbook.xml")).kid("sheets")?.kids("sheet").orEmpty().mapNotNull { s ->
            val id = (0 until s.attributes.length).map { s.attributes.item(it) }.firstOrNull { it.nodeName == "id" || it.nodeName.endsWith(":id") }?.nodeValue
            val t = rels[id] ?: return@mapNotNull null
            SheetRef(s.getAttribute("name"), if (t.startsWith("/")) t.drop(1) else "xl/$t").takeIf { it.path in parts }
        }
    }

    private val strings: List<String> by lazy {
        parts["xl/sharedStrings.xml"]?.let { b -> parse(b).kids("si").map { plain(it) } }.orEmpty()
    }

    /** Text of a string item: a plain one or glued from its coloured runs, without the phonetic hints. */
    private fun plain(si: Element): String = si.all().filter { it.local == "t" }.joinToString("") { it.textContent ?: "" }
    private fun Element.all(): List<Element> = kids().flatMap { if (it.local == "rPh") emptyList() else listOf(it) + it.all() }

    fun sheet(ref: SheetRef) = Sheet(ref, parse(parts.getValue(ref.path)))
    fun save(s: Sheet) { s.tidy(); parts[s.ref.path] = text(s.root) }

    /** Whether anything outside these sheets speaks about the sheet [name]: another sheet's formula, a chart, a named range. */
    fun mentions(name: String, except: Set<String>): Boolean = parts.any { (p, b) ->
        p !in except && p.endsWith(".xml") && !p.startsWith("docProps/") && p != "xl/sharedStrings.xml" && when (p) {
            "xl/workbook.xml" -> parse(b).kid("definedNames")?.kids().orEmpty().any { !it.getAttribute("name").startsWith("_xlnm._Filter") && name in (it.textContent ?: "") }
            else -> String(b, Charsets.UTF_8).let { t -> name in t || name.replace("'", "''") in t }
        }
    }

    /** The order of calculation is kept by Excel in a part of its own; without it Excel counts everything anew. */
    fun recount() {
        if (parts.remove("xl/calcChain.xml") != null) {
            parse(parts.getValue("[Content_Types].xml")).let { t -> t.kids("Override").filter { it.getAttribute("PartName").endsWith("/calcChain.xml") }.forEach { t.removeChild(it) }; parts["[Content_Types].xml"] = text(t) }
            parse(parts.getValue("xl/_rels/workbook.xml.rels")).let { t -> t.kids("Relationship").filter { it.getAttribute("Target").endsWith("calcChain.xml") }.forEach { t.removeChild(it) }; parts["xl/_rels/workbook.xml.rels"] = text(t) }
        }
        val w = parse(parts.getValue("xl/workbook.xml"))
        w.kid("calcPr")?.let { it.setAttribute("fullCalcOnLoad", "1"); parts["xl/workbook.xml"] = text(w) }
    }

    /** Excel remembers the area of a filter in a hidden name as well; it makes the name again from the filter itself. */
    fun forgetFilter() {
        val w = parse(parts.getValue("xl/workbook.xml")); val names = w.kid("definedNames") ?: return
        names.kids().filter { it.getAttribute("name") == "_xlnm._FilterDatabase" }.forEach { names.removeChild(it) }
        if (names.kids().isEmpty()) w.removeChild(names)
        parts["xl/workbook.xml"] = text(w)
    }

    fun bytes(): ByteArray = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z ->
            // Always the same time, so that the same content gives the same file
            parts.forEach { (n, b) -> z.putNextEntry(ZipEntry(n).apply { time = 1_600_000_000_000L }); z.write(b); z.closeEntry() }
        }
    }.toByteArray()

    /** One sheet: rows and cells by their numbers, counted from 1. */
    inner class Sheet(val ref: SheetRef, val root: Element) {
        private val data: Element = root.kid("sheetData") ?: throw Broken("no sheetData")
        private val pre = data.nodeName.substringBefore("sheetData")
        val rows = java.util.TreeMap<Int, Line>()

        inner class Line(val el: Element) {
            val cells = java.util.TreeMap<Int, Element>()
            init { var c = 0; el.kids("c").forEach { x -> c = x.getAttribute("r").takeIf { it.isNotEmpty() }?.let { column(it) } ?: (c + 1); cells[c] = x } }
        }

        init { var n = 0; data.kids("row").forEach { r -> n = r.getAttribute("r").toIntOrNull() ?: (n + 1); rows[n] = Line(r) } }

        private fun make(name: String) = root.ownerDocument.createElement(pre + name)
        fun newRow() = Line(make("row"))
        fun lastRow() = rows.lastEntry()?.key ?: 0

        /** What the cell shows: a number, a text or nothing. */
        fun value(row: Int, col: Int): Any? = rows[row]?.cells?.get(col)?.let { value(it) }
        fun value(c: Element): Any? {
            val v = c.kid("v")?.textContent
            return when (c.getAttribute("t")) {
                "s" -> v?.trim()?.toIntOrNull()?.let { strings.getOrNull(it) }
                "inlineStr" -> c.kid("is")?.let { plain(it) }
                "str", "e", "d" -> v
                "b" -> v
                else -> v?.trim()?.let { it.toDoubleOrNull() ?: it }
            }?.let { if (it is String && it.isBlank()) null else it }
        }
        fun formula(c: Element) = c.kid("f") != null

        fun style(row: Int, col: Int): String? = rows[row]?.cells?.get(col)?.getAttribute("s")?.takeIf { it.isNotEmpty() }

        /** Writes a value (or a formula with its result) into the cell, keeping how it looks; [style] dresses a new cell. */
        fun put(row: Int, col: Int, v: Any?, formula: String? = null, style: String? = null) = put(rows.getOrPut(row) { newRow() }, col, v, formula, style)
        fun put(line: Line, col: Int, v: Any?, formula: String? = null, style: String? = null) {
            val c = line.cells[col] ?: if (v == null && formula == null && style == null) return
                else make("c").also { if (style != null) it.setAttribute("s", style); line.cells[col] = it }
            while (c.firstChild != null) c.removeChild(c.firstChild)
            c.removeAttribute("t"); c.removeAttribute("cm"); c.removeAttribute("vm")
            if (formula != null) c.appendChild(make("f").apply { textContent = formula })
            when (v) {
                null -> {}
                is Number -> c.appendChild(make("v").apply { textContent = num(v.toDouble()) })
                else -> if (formula != null) { c.setAttribute("t", "str"); c.appendChild(make("v").apply { textContent = v.toString() }) }
                    else {
                        c.setAttribute("t", "inlineStr")
                        c.appendChild(make("is").apply { appendChild(make("t").apply { setAttribute("xml:space", "preserve"); textContent = v.toString() }) })
                    }
            }
        }

        private fun num(d: Double) = if (d == Math.rint(d) && Math.abs(d) < 1e15) d.toLong().toString() else java.math.BigDecimal(d).round(java.math.MathContext(12)).stripTrailingZeros().toPlainString()

        /** Moves the cells and widths from column [at] on by [by] (one to the right or one to the left). */
        fun shift(at: Int, by: Int) {
            rows.values.forEach { l ->
                val moved = l.cells.tailMap(at, true).toMap()
                moved.keys.forEach { l.cells.remove(it) }
                moved.forEach { (k, v) -> l.cells[k + by] = v }
            }
            val cols = root.kid("cols") ?: return
            val w = java.util.TreeMap<Int, Element>()
            cols.kids("col").forEach { c -> for (i in c.getAttribute("min").toInt()..minOf(c.getAttribute("max").toInt(), 200)) w[i] = c }
            val next = java.util.TreeMap<Int, Element>()
            w.forEach { (k, v) -> if (k >= at) next[k + by] = v else if (by > 0 || k < at - 1) next[k] = v }
            // A new column is as wide as the one before it
            if (by > 0) w[at - 1]?.let { next[at] = it }
            cols.kids().forEach { cols.removeChild(it) }
            next.forEach { (k, v) -> cols.appendChild((v.cloneNode(true) as Element).apply { setAttribute("min", "$k"); setAttribute("max", "$k") }) }
        }

        /** Puts the rows and cells back into the document in their order, with right addresses. */
        fun tidy() {
            data.kids().forEach { data.removeChild(it) }
            rows.forEach { (n, l) ->
                l.el.setAttribute("r", "$n"); l.el.removeAttribute("spans")
                l.el.kids("c").forEach { l.el.removeChild(it) }
                val rest = l.el.firstChild
                l.cells.forEach { (c, x) -> x.setAttribute("r", letters(c) + n); l.el.insertBefore(x, rest) }
                data.appendChild(l.el)
            }
            root.kid("dimension")?.let { root.removeChild(it) }
        }
    }
}

internal val Node.local: String get() = nodeName.substringAfterLast(':')
internal fun Element.kids(name: String? = null): List<Element> {
    val out = ArrayList<Element>(); var c = firstChild
    while (c != null) { if (c is Element && (name == null || c.local == name)) out += c; c = c.nextSibling }
    return out
}
internal fun Element.kid(name: String): Element? = kids(name).firstOrNull()
