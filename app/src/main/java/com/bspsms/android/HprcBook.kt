package com.bspsms.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class HprcStudent(val roll: String, val name: String) {
    val id: String get() = "$roll|$name"
    val title: String get() = if (roll.isBlank()) name else "$roll · $name"
}

/**
 * One remembered Excel (class sheet). kind = "HPRC" (HPRC Scan tool) or "REGISTER" (HPRC Register Scan tool).
 * values: studentId -> (cellKey -> value), cellKey = "CAT|rowKey|colKey" (see HprcSpec.cellKey).
 */
data class HprcBook(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Excel",
    val kind: String = "HPRC",
    val cls: String = "",
    val section: String = "",
    val students: List<HprcStudent> = emptyList(),
    val values: Map<String, Map<String, String>> = emptyMap(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isRegister: Boolean get() = kind == "REGISTER"

    fun valueOf(student: HprcStudent, key: String): String = values[student.id]?.get(key).orEmpty()

    fun withValues(student: HprcStudent, newValues: Map<String, String>): HprcBook {
        val cur = LinkedHashMap(values[student.id].orEmpty())
        newValues.forEach { (k, v) -> if (v.isBlank()) cur.remove(k) else cur[k] = v }
        val all = LinkedHashMap(values)
        all[student.id] = cur
        return copy(values = all, updatedAt = System.currentTimeMillis())
    }

    /** Adds students not present yet (same roll + name). Returns the new book and how many were added. */
    fun mergeStudents(incoming: List<HprcStudent>): Pair<HprcBook, Int> {
        val have = students.map { it.id.lowercase(Locale.ROOT) }.toMutableSet()
        val added = incoming.filter { have.add(it.id.lowercase(Locale.ROOT)) }
        val sorted = (students + added).sortedWith(compareBy({ it.roll.toIntOrNull() ?: Int.MAX_VALUE }, { it.name }))
        return copy(students = sorted, updatedAt = System.currentTimeMillis()) to added.size
    }

    fun filledCount(student: HprcStudent, keys: Collection<String>): Int =
        keys.count { valueOf(student, it).isNotBlank() }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("kind", kind); put("cls", cls); put("section", section)
        put("updatedAt", updatedAt)
        put("students", JSONArray().also { a -> students.forEach { a.put(JSONObject().put("roll", it.roll).put("name", it.name)) } })
        val vo = JSONObject()
        values.forEach { (sid, m) -> if (m.isNotEmpty()) vo.put(sid, JSONObject(m)) }
        put("values", vo)
    }

    companion object {
        fun fromJson(o: JSONObject): HprcBook {
            val sa = o.optJSONArray("students") ?: JSONArray()
            val students = (0 until sa.length()).mapNotNull { i ->
                sa.optJSONObject(i)?.let { HprcStudent(it.optString("roll"), it.optString("name")) }
            }
            val vo = o.optJSONObject("values") ?: JSONObject()
            val values = LinkedHashMap<String, Map<String, String>>()
            val it = vo.keys()
            while (it.hasNext()) {
                val sid = it.next()
                val m = vo.optJSONObject(sid) ?: continue
                val inner = LinkedHashMap<String, String>()
                val ik = m.keys()
                while (ik.hasNext()) { val k = ik.next(); val v = m.optString(k); if (v.isNotBlank()) inner[k] = v }
                values[sid] = inner
            }
            return HprcBook(
                id = o.optString("id", UUID.randomUUID().toString()),
                title = o.optString("title", "Excel"),
                kind = o.optString("kind", "HPRC"),
                cls = o.optString("cls"),
                section = o.optString("section"),
                students = students,
                values = values,
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
            )
        }
    }
}

/** Remembers every Excel on the phone until the teacher deletes it. */
object HprcBookStore {
    private fun dir(context: Context): File = File(context.filesDir, "hprc_books").also { it.mkdirs() }

    fun list(context: Context, kind: String? = null): List<HprcBook> =
        (dir(context).listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
            .mapNotNull { f -> runCatching { HprcBook.fromJson(JSONObject(f.readText())) }.getOrNull() }
            .filter { kind == null || it.kind == kind }
            .sortedByDescending { it.updatedAt }

    fun load(context: Context, id: String): HprcBook? =
        runCatching { HprcBook.fromJson(JSONObject(File(dir(context), "$id.json").readText())) }.getOrNull()

    fun save(context: Context, book: HprcBook) {
        runCatching { File(dir(context), "${book.id}.json").writeText(book.toJson().toString()) }
    }

    fun delete(context: Context, id: String) {
        runCatching { File(dir(context), "$id.json").delete() }
    }
}

/** Multi-sheet .xlsx writer for a book. HPRC books get one sheet per category with data; register books get a single sheet. */
object HprcXlsx {
    private class Col(val key: String?, val header: String, val computed: ((HprcStudent) -> String)? = null)

    private fun colsFor(book: HprcBook, cat: HCat): List<Col> {
        val reg = book.isRegister
        val rows = HprcSpec.rows(cat, book.cls, true) // every subject that was scanned, whatever the class
        val cols = HprcSpec.cols(cat, reg)
        val out = ArrayList<Col>()
        for (r in rows) {
            var any = false
            for (c in cols) {
                val key = HprcSpec.cellKey(cat, r.key, c.key)
                if (book.students.any { book.valueOf(it, key).isNotBlank() }) {
                    out.add(Col(key, "${r.label} · ${c.label}")); any = true
                }
            }
            if (any && cat == HCat.SUMMATIVE) {
                val keys = cols.map { HprcSpec.cellKey(cat, r.key, it.key) }
                out.add(Col(null, "${r.label} · Total") { st ->
                    val nums = keys.mapNotNull { book.valueOf(st, it).toDoubleOrNull() }
                    if (nums.isEmpty()) "" else fmt(nums.sum())
                })
            }
        }
        if (cat == HCat.SUMMATIVE && out.isNotEmpty()) {
            val rowKeys = rows.map { r -> cols.map { HprcSpec.cellKey(cat, r.key, it.key) } }
            val grand: (HprcStudent) -> Double? = { st ->
                val nums = rowKeys.flatten().mapNotNull { book.valueOf(st, it).toDoubleOrNull() }
                if (nums.isEmpty()) null else nums.sum()
            }
            out.add(Col(null, "Grand Total") { st -> grand(st)?.let { fmt(it) } ?: "" })
            val usedRows = rows.filter { r -> cols.any { c -> book.students.any { book.valueOf(it, HprcSpec.cellKey(cat, r.key, c.key)).isNotBlank() } } }
            val max = HprcSpec.summativeGrandMax(book.cls.ifBlank { "V" }, usedRows)
            if (max > 0) out.add(Col(null, "Percentage") { st -> grand(st)?.let { fmt(it * 100.0 / max) } ?: "" })
        }
        return out
    }

    private fun fmt(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else String.format(Locale.US, "%.2f", d)

    private fun table(book: HprcBook, cats: List<HCat>): List<List<String>> {
        val cols = cats.flatMap { colsFor(book, it) }
        val header = listOf("Roll", "Student Name") + cols.map { it.header }
        val body = book.students.map { st ->
            listOf(st.roll, st.name) + cols.map { c -> c.key?.let { book.valueOf(st, it) } ?: c.computed?.invoke(st).orEmpty() }
        }
        return listOf(header) + body
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it.code >= 32 || it == '\n' || it == '\t' }

    private fun colLetter(i: Int): String {
        var n = i; val sb = StringBuilder()
        do { sb.insert(0, ('A'.code + n % 26).toChar()); n = n / 26 - 1 } while (n >= 0)
        return sb.toString()
    }

    private fun sheetXml(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        sb.append("<sheetViews><sheetView workbookViewId=\"0\"><pane xSplit=\"2\" ySplit=\"1\" topLeftCell=\"C2\" activePane=\"bottomRight\" state=\"frozen\"/></sheetView></sheetViews>")
        sb.append("<cols><col min=\"1\" max=\"1\" width=\"7\" customWidth=\"1\"/><col min=\"2\" max=\"2\" width=\"28\" customWidth=\"1\"/><col min=\"3\" max=\"200\" width=\"14\" customWidth=\"1\"/></cols><sheetData>")
        rows.forEachIndexed { ri, row ->
            sb.append("<row r=\"${ri + 1}\">")
            row.forEachIndexed { ci, v ->
                val ref = colLetter(ci) + (ri + 1)
                val style = if (ri == 0) " s=\"1\"" else ""
                when {
                    v.isEmpty() -> if (ri == 0) sb.append("<c r=\"$ref\"$style/>")
                    ri > 0 && Regex("^-?\\d+(\\.\\d+)?$").matches(v) && !(v.length > 1 && v.startsWith("0") && !v.startsWith("0.")) ->
                        sb.append("<c r=\"$ref\"><v>$v</v></c>")
                    else -> sb.append("<c r=\"$ref\"$style t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(v)}</t></is></c>")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    fun write(book: HprcBook, out: OutputStream) {
        val sheets = ArrayList<Pair<String, List<List<String>>>>()
        if (book.isRegister) {
            sheets.add("Register" to table(book, HCat.values().toList()))
        } else {
            HCat.values().forEach { cat ->
                val t = table(book, listOf(cat))
                if (t.first().size > 2) sheets.add(cat.label to t)
            }
        }
        if (sheets.isEmpty()) sheets.add("Students" to table(book, emptyList()))
        ZipOutputStream(out).use { zip ->
            fun put(path: String, content: String) { zip.putNextEntry(ZipEntry(path)); zip.write(content.toByteArray(Charsets.UTF_8)); zip.closeEntry() }
            put("[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
                sheets.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" } + "</Types>")
            put("_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            put("xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>" +
                sheets.mapIndexed { i, s -> "<sheet name=\"${esc(s.first.take(31))}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } +
                "<Relationship Id=\"rId${sheets.size + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>")
            put("xl/styles.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFE0ECFF\"/><bgColor indexed=\"64\"/></patternFill></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"2\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/><xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"0\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\"/></cellXfs></styleSheet>")
            sheets.forEachIndexed { i, s -> put("xl/worksheets/sheet${i + 1}.xml", sheetXml(s.second)) }
        }
    }
}
