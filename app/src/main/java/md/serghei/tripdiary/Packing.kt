package md.serghei.tripdiary

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Packing before the trip: what is already in the bags, and the list as an Excel file. */
object Packing {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("packing", Context.MODE_PRIVATE)

    /** One key for all pieces of a thing, so a changed pair of socks stays ticked. */
    fun key(i: Item) = "${i.unit}|${i.name.lowercase()}"

    fun packed(ctx: Context, kind: Catalog.Kind): Set<String> = prefs(ctx).getStringSet(kind.name, emptySet())!!.toSet()
    fun save(ctx: Context, kind: Catalog.Kind, set: Set<String>) { prefs(ctx).edit().putStringSet(kind.name, set).apply() }

    class Row(val cat: String, val name: String, val qty: Double, val unit: String, val each: Double?, val total: Double?, val cond: Int?, val packed: Boolean)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun cell(v: Any?): String = when (v) {
        null -> "<c/>"
        is Number -> "<c><v>$v</v></c>"
        else -> "<c t=\"inlineStr\"><is><t>${esc(v.toString())}</t></is></c>"
    }

    /** A minimal .xlsx: one sheet, text and numbers, no styles. Opens in Excel, Google Sheets, LibreOffice. */
    fun xlsx(out: OutputStream, head: List<String>, rows: List<List<Any?>>) {
        ZipOutputStream(out).use { z ->
            fun put(name: String, body: String) { z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            val x = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            put("[Content_Types].xml", x + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>")
            put("_rels/.rels", x + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            put("xl/workbook.xml", x + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
                "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"Rucksaga\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", x + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>")
            val sb = StringBuilder(x).append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
            (listOf<List<Any?>>(head) + rows).forEach { r -> sb.append("<row>"); r.forEach { sb.append(cell(it)) }; sb.append("</row>") }
            put("xl/worksheets/sheet1.xml", sb.append("</sheetData></worksheet>").toString())
        }
    }

    /** Saves the list to Downloads/Velodnevnik and offers to send it. Returns the file name, or null. */
    fun export(ctx: Context, rows: List<Row>): String? = runCatching {
        val name = "rucksaga-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".xlsx"
        val mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Velodnevnik")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        val t = { s: String -> Lang.tr(s) }
        ctx.contentResolver.openOutputStream(uri)!!.use { out ->
            xlsx(out,
                listOf(t("Категория"), t("Вещь"), t("Количество"), t("Единица"), t("Вес одной, г"), t("Вес всего, г"), t("Состояние, %"), t("Уложено")),
                rows.map { listOf(t(it.cat), t(it.name), it.qty, t(it.unit), it.each, it.total, it.cond, if (it.packed) t("да") else "") })
        }
        runCatching {
            ctx.startActivity(Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null,
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        name
    }.getOrNull()
}
