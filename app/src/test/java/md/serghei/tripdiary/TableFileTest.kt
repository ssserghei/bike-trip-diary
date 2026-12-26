package md.serghei.tripdiary

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private object Ru : TableWords {
    override val cats = listOf("FOOD" to "Еда", "WATER" to "Вода и напитки", "SLEEP" to "Ночёвка", "CLOTHES" to "Одежда")
    override val units = listOf("шт", "г", "кг", "мл", "л", "пара")
    override fun catOf(text: String) = cats.firstOrNull { it.second.equals(text.trim(), true) }?.first
    override fun unit(code: String) = code
    override fun unitOf(text: String) = text.trim().lowercase()
    override fun tr(s: String) = s
}

class TableFileTest {
    private val lays = listOf("HIKER" to "Пеший: Основная", "HIKER#1" to "Пеший: Неделя", "CYCLIST" to "Вело: Основная")
    private val bar = TableLine("r1", "Батончик", "FOOD", "шт", 50.0, 200.0, 12.0, mapOf("HIKER" to 2.0, "HIKER#1" to 8.0))
    private val nuts = TableLine("r2", "Орехи", "FOOD", "г", null, 6.0, 500.0, mapOf("HIKER" to 300.0))
    private val water = TableLine("r3", "Вода", "WATER", "л", null, null, 3.0, mapOf("HIKER" to 1.5, "CYCLIST" to 3.0))
    private val tent = TableLine("r4", "Палатка", "SLEEP", "шт", 2000.0, null, 1.0, mapOf("HIKER#1" to 1.0), 88, "колышки <отдельно> & \"так\"")
    private val bank = TableLine("r5", "Повербанк", "CLOTHES", "шт", null, null, 1.0, mapOf("HIKER" to 1.0))
    private val t = BagTable(lays, listOf(bar, nuts, water, tent, bank))
    private fun file(t: BagTable = this.t, s: String = "s1") = TableFile.fresh(t, Ru).write(t, s, Ru)
    private fun BagTable.with(vararg l: TableLine) = BagTable(layouts, lines.map { o -> l.firstOrNull { it.id == o.id } ?: o })

    /** The file as the owner sees it: sheet «Вещи», cells changed by hand. */
    private fun edit(b: ByteArray, f: (Xlsx.Sheet, (String) -> Int, (String) -> Int) -> Unit): ByteArray {
        val x = Xlsx.open(b); val s = x.sheet(x.sheets[0])
        fun col(k: String) = s.rows.getValue(1).cells.entries.first { s.value(it.value) == k }.key
        fun row(name: String) = s.rows.entries.first { (_, l) -> l.cells.values.any { s.value(it) == name } }.key
        f(s, ::col, ::row); x.save(s); return x.bytes()
    }
    private fun plan(b: ByteArray, base: BagTable? = t, app: BagTable = t) = TableFile.open(b)!!.plan(base, app, Ru)
    private fun cell(b: ByteArray, name: String, key: String): Any? { var v: Any? = null; edit(b) { s, c, r -> v = s.value(r(name), c(key)) }; return v }

    @Test fun unchangedFileHasNoChanges() {
        val b = file()
        File("build/table.xlsx").writeBytes(b)
        assertEquals("s1", TableFile.open(b)!!.stamp)
        assertTrue(plan(b).empty)
        assertTrue(plan(TableFile.open(b)!!.write(t, "s2", Ru)).empty)
    }

    @Test fun totalsAreCounted() {
        val b = file()
        edit(b) { s, c, _ ->
            assertEquals(1.9, s.value(2, c("@HIKER")) as Double, 1e-9)   // 100 g + 300 g + 1500 g
            assertEquals(2200.0, s.value(3, c("@HIKER")) as Double, 1e-9)
            assertEquals(1.0, s.value(4, c("@HIKER")) as Double, 1e-9)   // the power bank has no weight
        }
    }

    @Test fun editsFromTheFile() {
        val p = plan(edit(file()) { s, c, r ->
            s.put(r("Батончик"), c("@HIKER"), 4)
            s.put(r("Палатка"), c("@HIKER#1"), null)
            s.put(r("Орехи"), c("weight"), "немного")
            s.put(r("Вода"), c("@CYCLIST"), "2,5")
            s.put(20, c("name"), "Изюм"); s.put(20, c("@HIKER"), 150)
        })
        val e = p.changes.filterIsInstance<TableChange.Edit>()
        assertEquals(listOf("r1 @HIKER 4.0", "r3 @CYCLIST 2.5", "r4 @HIKER#1 null"), e.map { "${it.id} ${it.field} ${it.file}" }.sorted())
        assertTrue(e.none { it.clash })
        assertEquals(mapOf("HIKER" to 150.0), p.changes.filterIsInstance<TableChange.New>().single().carry)
        assertEquals("немного", p.issues.single().text)
    }

    @Test fun changedOnBothSides() {
        val b = edit(file()) { s, c, r -> s.put(r("Орехи"), c("@HIKER"), 500); s.put(r("Батончик"), c("weight"), 55) }
        val app = t.with(nuts.copy(stock = 400.0, carry = mapOf("HIKER" to 200.0)), bar.copy(stock = 11.0, carry = mapOf("HIKER" to 1.0, "HIKER#1" to 8.0)))
        val e = plan(b, app = app).changes.filterIsInstance<TableChange.Edit>()
        assertEquals(2, e.size)
        assertTrue(e.first { it.id == "r2" }.let { it.clash && it.was == 300.0 && it.app == 200.0 && it.file == 500.0 })
        assertFalse(e.first { it.id == "r1" }.clash)
    }

    @Test fun oldCopyDoesNotBringEatenFoodBack() {
        val old = file()
        val app = t.with(bar.copy(stock = 10.0, carry = mapOf("HIKER" to 0.0, "HIKER#1" to 8.0)))
        assertTrue(plan(old, app = app).empty)
    }

    @Test fun goneAndErasedRows() {
        val b = edit(file()) { s, c, r ->
            s.rows.remove(r("Палатка"))
            s.rows.getValue(r("Вода")).cells.keys.filter { it > 1 }.forEach { k -> s.put(r2(s, "r3"), k, null) }
        }
        assertEquals(setOf("r3", "r4"), plan(b).changes.map { (it as TableChange.Gone).id }.toSet())
        // Taken out in the app itself: nothing to ask
        assertTrue(plan(file(), app = BagTable(lays, t.lines - tent)).empty)
        assertTrue(plan(edit(file()) { s, _, _ -> s.rows.keys.filter { it > 6 }.forEach { s.rows.remove(it) } }).tooFew)
    }
    private fun r2(s: Xlsx.Sheet, id: String) = s.rows.keys.first { s.value(it, 1) == id }

    @Test fun sortedAndCopiedRows() {
        val b = edit(file()) { s, c, _ ->
            val l = s.rows.tailMap(6).values.reversed().toList()
            s.rows.tailMap(6).keys.toList().forEach { s.rows.remove(it) }
            l.forEachIndexed { i, x -> s.rows[6 + i] = x }
            val copy = s.newRow(); s.put(copy, 1, "r1"); s.put(copy, c("name"), "Батончик большой"); s.rows[30] = copy
        }
        assertEquals("Батончик большой", (plan(b).changes.single() as TableChange.New).name)
    }

    @Test fun writingFollowsTheBag() {
        val raisins = TableLine("r9", "Изюм", "FOOD", "г", null, 3.0, 150.0, mapOf("HIKER" to 150.0, "MOTO" to 20.0))
        val next = BagTable(listOf(lays[0], lays[2], "MOTO" to "Мото"), listOf(bar.copy(carry = mapOf("HIKER" to 1.0)), nuts, water, raisins))
        val b = TableFile.open(file())!!.write(next, "s2", Ru)
        File("build/table2.xlsx").writeBytes(b)
        assertTrue(plan(b, next, next).empty)
        edit(b) { s, c, r ->
            assertEquals(listOf("cat", "name", "unit", "weight", "kcal", "stock", "@HIKER", "@CYCLIST", "@MOTO", "cond", "note"), s.rows.getValue(1).cells.toList().drop(1).map { s.value(it.second) })
            assertEquals("next to its section", r("Орехи") + 1, r("Изюм"))
            assertEquals(4, s.rows.tailMap(5, false).size)
            assertNotNull(s.style(r("Изюм"), c("name")))
        }
    }

    @Test fun ownColumnsAndFormulasStay() {
        val b = edit(file()) { s, c, r ->
            s.put(5, 20, "Цена"); s.put(r("Орехи"), 20, 35)
            s.put(r("Батончик"), c("weight"), 50, "25*2")
        }
        val next = BagTable(lays + ("MOTO" to "Мото"), listOf(nuts, bar, tent, TableLine("r9", "Изюм", "FOOD", "г", null, 3.0, 150.0, mapOf("MOTO" to 150.0))))
        val out = TableFile.open(b)!!.write(next, "s2", Ru)
        File("build/table3.xlsx").writeBytes(out)
        assertTrue(plan(out, next, next).empty)
        edit(out) { s, c, r ->
            assertEquals(35.0, s.value(r("Орехи"), 20)); assertEquals("Цена", s.value(5, 20))
            assertTrue(s.formula(s.rows.getValue(r("Батончик")).cells.getValue(c("weight"))))
            assertTrue(s.rows.values.none { l -> l.cells.values.any { s.value(it) == "Вода" } })
        }
    }

    @Test fun freshInstallTakesEverythingAndMatchesByName() {
        val empty = BagTable(lays, emptyList())
        assertEquals(5, plan(file(), null, empty).changes.count { it is TableChange.New })
        val app = BagTable(lays, listOf(TableLine("r1", "Орехи", "FOOD", "г", null, 6.0, 100.0, mapOf("HIKER" to 100.0))))
        val p = plan(file(), null, app)
        assertEquals(4, p.changes.count { it is TableChange.New })
        assertEquals(setOf("r1"), p.changes.filterIsInstance<TableChange.Edit>().map { it.id }.toSet())
    }

    @Test fun strangeFiles() {
        assertThrows(Xlsx.Broken::class.java) { TableFile.open(ByteArray(100)) }
        assertThrows(Xlsx.Broken::class.java) { TableFile.open(file().copyOf(700)) }
        val o = ByteArrayOutputStream(); ZipOutputStream(o).use { it.putNextEntry(ZipEntry("a.txt")); it.write(1) }
        assertThrows(Xlsx.Broken::class.java) { TableFile.open(o.toByteArray()) }
    }

    /** Files saved by other programs, put here by tools/excel/roundtrip.py; skipped when there are none. */
    @Test fun filesSavedByOtherPrograms() {
        File("build/other").listFiles().orEmpty().filter { it.name.endsWith(".xlsx") }.forEach { f ->
            val p = plan(f.readBytes())
            assertTrue(f.name + " issues", p.issues.isEmpty())
            assertEquals(f.name, listOf("r1 @HIKER 4.0"), p.changes.map { (it as TableChange.Edit).let { e -> "${e.id} ${e.field} ${e.file}" } })
            val app = t.with(bar.copy(carry = mapOf("HIKER" to 4.0, "HIKER#1" to 8.0)))
            val out = TableFile.open(f.readBytes())!!.write(app, "s2", Ru)
            assertTrue(plan(out, app, app).empty)
            File("build/other/out-" + f.name + ".bin").writeBytes(out)
        }
    }
}
