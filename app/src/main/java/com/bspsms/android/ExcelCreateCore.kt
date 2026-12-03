package com.bspsms.android

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// ------------------------------------------------------------------ model

data class CreateStudent(
    val cls: String,
    val roll: String,
    val name: String,
    val values: Map<String, String> = emptyMap()
) {
    fun key(): String = (cls.trim() + "|" + roll.trim() + "|" + name.trim()).lowercase(Locale.ROOT)
}

data class CreateSheet(
    val title: String = "Class Sheet",
    val columns: List<String> = emptyList(),
    val students: List<CreateStudent> = emptyList()
) {
    fun withColumn(name: String): CreateSheet {
        val clean = name.trim()
        if (clean.isEmpty() || columns.any { it.equals(clean, ignoreCase = true) }) return this
        return copy(columns = columns + clean)
    }

    fun renameColumn(old: String, newName: String): CreateSheet {
        val clean = newName.trim()
        if (clean.isEmpty() || old == clean) return this
        if (columns.any { it.equals(clean, ignoreCase = true) && !it.equals(old, ignoreCase = true) }) return this
        return copy(
            columns = columns.map { if (it == old) clean else it },
            students = students.map { s ->
                if (s.values.containsKey(old)) {
                    val m = LinkedHashMap(s.values)
                    val v = m.remove(old) ?: ""
                    m[clean] = v
                    s.copy(values = m)
                } else s
            }
        )
    }

    fun removeColumn(name: String): CreateSheet = copy(
        columns = columns.filterNot { it == name },
        students = students.map { s -> s.copy(values = s.values.filterKeys { it != name }) }
    )

    fun setValue(studentIndex: Int, column: String, value: String): CreateSheet {
        if (studentIndex !in students.indices) return this
        val list = students.toMutableList()
        val s = list[studentIndex]
        val m = LinkedHashMap(s.values)
        if (value.isBlank()) m.remove(column) else m[column] = value
        list[studentIndex] = s.copy(values = m)
        return copy(students = list)
    }

    /** Adds students that are not in the sheet yet (same class + roll + name). */
    fun mergeStudents(incoming: List<CreateStudent>): Pair<CreateSheet, Int> {
        val have = students.map { it.key() }.toHashSet()
        val added = incoming.filter { have.add(it.key()) }
        val sorted = (students + added).sortedWith(
            compareBy<CreateStudent>({ it.cls }, { it.roll.toIntOrNull() ?: Int.MAX_VALUE }, { it.name })
        )
        return copy(students = sorted) to added.size
    }

    fun findStudentByRoll(roll: String): Int {
        val wanted = roll.trim().trimStart('0').ifEmpty { "0" }
        return students.indexOfFirst { it.roll.trim().trimStart('0').ifEmpty { "0" } == wanted }
    }
}

object ExcelCreateStore {
    private const val FILE = "excel_create_current.json"

    fun load(context: Context): CreateSheet {
        return try {
            val f = File(context.filesDir, FILE)
            if (!f.exists()) return CreateSheet()
            val o = JSONObject(f.readText(Charsets.UTF_8))
            val cols = ArrayList<String>()
            o.optJSONArray("columns")?.let { a -> for (i in 0 until a.length()) cols.add(a.optString(i)) }
            val studs = ArrayList<CreateStudent>()
            o.optJSONArray("students")?.let { a ->
                for (i in 0 until a.length()) {
                    val so = a.optJSONObject(i) ?: continue
                    val vm = LinkedHashMap<String, String>()
                    so.optJSONObject("values")?.let { vo ->
                        val keys = vo.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            vm[k] = vo.optString(k)
                        }
                    }
                    studs.add(CreateStudent(so.optString("cls"), so.optString("roll"), so.optString("name"), vm))
                }
            }
            CreateSheet(o.optString("title", "Class Sheet"), cols, studs)
        } catch (e: Exception) {
            CreateSheet()
        }
    }

    fun save(context: Context, sheet: CreateSheet) {
        try {
            val o = JSONObject()
            o.put("title", sheet.title)
            o.put("columns", JSONArray(sheet.columns))
            val arr = JSONArray()
            sheet.students.forEach { s ->
                val so = JSONObject()
                so.put("cls", s.cls)
                so.put("roll", s.roll)
                so.put("name", s.name)
                val vo = JSONObject()
                s.values.forEach { (k, v) -> vo.put(k, v) }
                so.put("values", vo)
                arr.put(so)
            }
            o.put("students", arr)
            File(context.filesDir, FILE).writeText(o.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }
}

// ------------------------------------------------------------------ numbers (digits, Bengali digits, number words)

sealed class SpeechToken {
    data class Num(val value: Int) : SpeechToken()
    data class Word(val text: String) : SpeechToken()
}

object CreateNumbers {
    private const val BN_DIGITS = "০১২৩৪৫৬৭৮৯"

    fun normalizeDigits(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val i = BN_DIGITS.indexOf(c)
            if (i >= 0) sb.append('0' + i) else sb.append(c)
        }
        return sb.toString()
    }

    /** Bengali number words 0..100 (index = value). */
    private val BN_WORDS: List<String> = listOf(
        "শূন্য", "এক", "দুই", "তিন", "চার", "পাঁচ", "ছয়", "সাত", "আট", "নয়",
        "দশ", "এগারো", "বারো", "তেরো", "চৌদ্দ", "পনেরো", "ষোলো", "সতেরো", "আঠারো", "উনিশ",
        "কুড়ি", "একুশ", "বাইশ", "তেইশ", "চব্বিশ", "পঁচিশ", "ছাব্বিশ", "সাতাশ", "আঠাশ", "ঊনত্রিশ",
        "ত্রিশ", "একত্রিশ", "বত্রিশ", "তেত্রিশ", "চৌত্রিশ", "পঁয়ত্রিশ", "ছত্রিশ", "সাঁইত্রিশ", "আটত্রিশ", "ঊনচল্লিশ",
        "চল্লিশ", "একচল্লিশ", "বিয়াল্লিশ", "তেতাল্লিশ", "চুয়াল্লিশ", "পঁয়তাল্লিশ", "ছেচল্লিশ", "সাতচল্লিশ", "আটচল্লিশ", "ঊনপঞ্চাশ",
        "পঞ্চাশ", "একান্ন", "বায়ান্ন", "তিপ্পান্ন", "চুয়ান্ন", "পঞ্চান্ন", "ছাপ্পান্ন", "সাতান্ন", "আটান্ন", "ঊনষাট",
        "ষাট", "একষট্টি", "বাষট্টি", "তেষট্টি", "চৌষট্টি", "পঁয়ষট্টি", "ছেষট্টি", "সাতষট্টি", "আটষট্টি", "ঊনসত্তর",
        "সত্তর", "একাত্তর", "বাহাত্তর", "তিয়াত্তর", "চুয়াত্তর", "পঁচাত্তর", "ছিয়াত্তর", "সাতাত্তর", "আটাত্তর", "ঊনআশি",
        "আশি", "একাশি", "বিরাশি", "তিরাশি", "চুরাশি", "পঁচাশি", "ছিয়াশি", "সাতাশি", "অষ্টাশি", "ঊননব্বই",
        "নব্বই", "একানব্বই", "বিরানব্বই", "তিরানব্বই", "চুরানব্বই", "পঁচানব্বই", "ছিয়ানব্বই", "সাতানব্বই", "আটানব্বই", "নিরানব্বই",
        "একশো"
    )

    private val EXTRA_WORDS: Map<String, Int> = mapOf(
        "বিশ" to 20, "আটাশ" to 28, "একশ" to 100, "একশত" to 100, "শত" to 100,
        "ঊনত্রিশ" to 29, "উনত্রিশ" to 29, "উনচল্লিশ" to 39, "উনপঞ্চাশ" to 49, "উনষাট" to 59,
        "উনসত্তর" to 69, "উনআশি" to 79, "উননব্বই" to 89, "পনের" to 15, "ষোল" to 16, "সতের" to 17,
        "আঠার" to 18, "বার" to 12, "তের" to 13, "এগার" to 11, "পঁচিস" to 25, "পচিশ" to 25, "পঁচিশ" to 25
    )

    /** Romanised Bengali ("atharo" = 18) as a speech engine might write it. */
    private val ROMAN_WORDS: Map<String, Int> = mapOf(
        "shunyo" to 0, "ek" to 1, "dui" to 2, "tin" to 3, "char" to 4, "panch" to 5, "pach" to 5,
        "choy" to 6, "chhoy" to 6, "shat" to 7, "sat" to 7, "aat" to 8, "at" to 8, "noy" to 9,
        "dosh" to 10, "dos" to 10, "egaro" to 11, "baro" to 12, "tero" to 13, "choddo" to 14,
        "chouddo" to 14, "ponero" to 15, "pondro" to 15, "sholo" to 16, "shotero" to 17, "satero" to 17,
        "atharo" to 18, "unish" to 19, "kuri" to 20, "bish" to 20, "ekush" to 21,
        "baish" to 22, "teish" to 23, "chobbish" to 24, "pochish" to 25, "pachish" to 25, "chabbish" to 26,
        "shatash" to 27, "athash" to 28, "unotrish" to 29, "trish" to 30, "tirish" to 30, "chollish" to 40,
        "ponchash" to 50, "panchash" to 50, "shat" to 7, "sottor" to 70, "ashi" to 80, "nobboi" to 90, "ekshoto" to 100
    )

    private val EN_UNITS: Map<String, Int> = mapOf(
        "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70,
        "eighty" to 80, "ninety" to 90, "hundred" to 100
    )

    private val wordMap: Map<String, Int> by lazy {
        val m = HashMap<String, Int>()
        BN_WORDS.forEachIndexed { i, w -> m[w] = i }
        m.putAll(EXTRA_WORDS)
        m.putAll(ROMAN_WORDS)
        m.putAll(EN_UNITS)
        m
    }

    private val splitter = Regex("[^\\p{L}\\p{N}\\p{M}]+")

    /** Splits spoken text into numbers and words (digits, Bengali digits and number words all become numbers). */
    fun tokenize(raw: String): List<SpeechToken> {
        val text = normalizeDigits(raw).lowercase(Locale.ROOT)
        val parts = text.split(splitter).filter { it.isNotBlank() }
        val out = ArrayList<SpeechToken>()
        var i = 0
        while (i < parts.size) {
            val p = parts[i]
            val digits = p.toIntOrNull()
            if (digits != null && p.length <= 4) {
                out.add(SpeechToken.Num(digits)); i++; continue
            }
            val w = wordMap[p]
            if (w != null) {
                // "twenty five" -> 25
                val next = parts.getOrNull(i + 1)?.let { EN_UNITS[it] }
                if (w in 20..90 && w % 10 == 0 && next != null && next in 1..9 && EN_UNITS.containsKey(p)) {
                    out.add(SpeechToken.Num(w + next)); i += 2; continue
                }
                out.add(SpeechToken.Num(w)); i++; continue
            }
            out.add(SpeechToken.Word(p)); i++
        }
        return out
    }

    /**
     * Best number found in OCR text. Handles Bengali digits and typical hand-writing confusions
     * (O -> 0, l / I -> 1). Returns null when no number is visible.
     */
    fun numberFromOcr(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val text = normalizeDigits(raw)
        val candidates = ArrayList<String>()
        text.split(Regex("\\s+")).forEach { tok ->
            val t = tok.trim { !it.isLetterOrDigit() && it != '.' }
            if (t.isEmpty() || t.length > 6) return@forEach
            val fixed = StringBuilder()
            var digitLike = 0
            for (c in t) {
                when (c) {
                    'O', 'o', 'D', 'Q' -> { fixed.append('0'); digitLike++ }
                    'l', 'I', '|', 'i' -> { fixed.append('1'); digitLike++ }
                    'S', 's' -> { fixed.append('5'); digitLike++ }
                    'B' -> { fixed.append('8'); digitLike++ }
                    'Z', 'z' -> { fixed.append('2'); digitLike++ }
                    in '0'..'9', '.' -> { fixed.append(c); if (c != '.') digitLike++ }
                    else -> return@forEach
                }
            }
            val s = fixed.toString()
            if (digitLike >= 1 && Regex("^\\d{1,3}(\\.\\d{1,2})?$").matches(s)) candidates.add(s)
        }
        return candidates.firstOrNull()
    }

    fun cleanValue(raw: String): String = normalizeDigits(raw).trim()
}

// ------------------------------------------------------------------ voice command ("roll 18, atharo, bangla te 20")

data class VoiceCommand(val roll: String?, val column: String?, val value: String?)

object CreateVoiceParser {
    private val ROLL_WORDS = setOf("roll", "role", "rol", "রোল", "রোলে", "রল")
    private val NOISE_WORDS = setOf("no", "number", "nambar", "nombor", "নং", "নম্বর", "নাম্বার", "নম্বরে", "নাম্বারে", "er", "এর", "te", "তে", "এ", "ke", "কে", "of", "is")

    private val ALIAS_GROUPS: List<List<String>> = listOf(
        listOf("bangla", "bengali", "bangle", "বাংলা", "বাংলায়", "বাংলাতে", "বাংলার", "বাঙলা"),
        listOf("english", "ইংরেজি", "ইংরাজি", "ইংলিশ", "ইংরেজীতে"),
        listOf("math", "maths", "mathematics", "ganit", "গণিত", "অংক", "অঙ্ক", "ম্যাথ", "ম্যাথস"),
        listOf("evs", "environment", "poribesh", "paribesh", "পরিবেশ", "ইভিএস"),
        listOf("science", "bigyan", "বিজ্ঞান", "সায়েন্স"),
        listOf("history", "itihas", "ইতিহাস", "হিস্ট্রি"),
        listOf("geography", "bhugol", "ভূগোল", "জিওগ্রাফি"),
        listOf("art", "arts", "আর্ট", "শিল্প", "কর্মশিক্ষা"),
        listOf("health", "swasthya", "স্বাস্থ্য", "হেলথ"),
        listOf("total", "মোট", "টোটাল")
    )

    private fun aliasesFor(column: String): Set<String> {
        val c = CreateNumbers.normalizeDigits(column).lowercase(Locale.ROOT).trim()
        val out = HashSet<String>()
        out.add(c)
        ALIAS_GROUPS.forEach { g ->
            if (g.any { a -> c == a || c.contains(a) || a.contains(c) && c.length >= 3 }) out.addAll(g)
        }
        return out
    }

    fun parse(raw: String, columns: List<String>): VoiceCommand {
        val tokens = CreateNumbers.tokenize(raw)
        // "18, atharo" is the same number said twice -> keep one
        val items = ArrayList<SpeechToken>()
        for (t in tokens) {
            val last = items.lastOrNull()
            if (t is SpeechToken.Num && last is SpeechToken.Num && last.value == t.value) continue
            items.add(t)
        }

        val rollWordIdx = items.indexOfFirst { it is SpeechToken.Word && it.text in ROLL_WORDS }
        val numIdx = items.indices.filter { items[it] is SpeechToken.Num }

        var roll: Int? = null
        var value: Int? = null
        if (rollWordIdx >= 0) {
            val after = numIdx.filter { it > rollWordIdx }
            if (after.isNotEmpty()) {
                roll = (items[after.first()] as SpeechToken.Num).value
                val rest = after.drop(1)
                if (rest.isNotEmpty()) value = (items[rest.last()] as SpeechToken.Num).value
            }
        }
        if (roll == null) {
            if (numIdx.size >= 2) {
                roll = (items[numIdx.first()] as SpeechToken.Num).value
                value = (items[numIdx.last()] as SpeechToken.Num).value
            } else if (numIdx.size == 1) {
                value = (items[numIdx.first()] as SpeechToken.Num).value
            }
        }

        var column: String? = null
        val words = items.filterIsInstance<SpeechToken.Word>().map { it.text }
        outer@ for (col in columns) {
            val aliases = aliasesFor(col)
            for (w in words) {
                if (w in NOISE_WORDS || w in ROLL_WORDS) continue
                if (aliases.any { a -> a.isNotEmpty() && (w == a || (w.length >= 3 && w.startsWith(a)) || (a.length >= 3 && a.startsWith(w) && w.length >= 3)) }) {
                    column = col
                    break@outer
                }
            }
        }
        return VoiceCommand(roll?.toString(), column, value?.toString())
    }
}

// ------------------------------------------------------------------ xlsx writer

object CreateXlsxWriter {
    private fun colLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A' + (n % 26)))
            n = n / 26 - 1
        }
        return sb.toString()
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it == '\n' || it == '\t' || it == '\r' || it.code >= 0x20 }

    private fun cell(ref: String, value: String, style: Int = 0): String {
        val v = value.trim()
        val s = if (style != 0) " s=\"$style\"" else ""
        if (v.isEmpty()) return ""
        return if (Regex("^-?\\d{1,9}(\\.\\d+)?$").matches(v) && !(v.length > 1 && v.startsWith("0") && !v.startsWith("0."))) {
            "<c r=\"$ref\"$s><v>$v</v></c>"
        } else {
            "<c r=\"$ref\"$s t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(value)}</t></is></c>"
        }
    }

    private fun sheetXml(sheet: CreateSheet): String {
        val headers = listOf("Class", "Roll", "Name") + sheet.columns
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
        sb.append("<cols>")
        headers.forEachIndexed { i, _ ->
            val w = when (i) { 0 -> 9; 1 -> 8; 2 -> 30; else -> 14 }
            sb.append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$w\" customWidth=\"1\"/>")
        }
        sb.append("</cols><sheetData>")
        sb.append("<row r=\"1\">")
        headers.forEachIndexed { i, h -> sb.append("<c r=\"${colLetter(i)}1\" s=\"1\" t=\"inlineStr\"><is><t>${esc(h)}</t></is></c>") }
        sb.append("</row>")
        sheet.students.forEachIndexed { idx, s ->
            val r = idx + 2
            sb.append("<row r=\"$r\">")
            sb.append(cell("A$r", s.cls))
            sb.append(cell("B$r", s.roll))
            sb.append(cell("C$r", s.name))
            sheet.columns.forEachIndexed { ci, col ->
                sb.append(cell("${colLetter(ci + 3)}$r", s.values[col].orEmpty()))
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFDDEBF7"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""

    private const val CONTENT_TYPES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>"""

    private const val ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    private const val WORKBOOK_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""

    fun write(sheet: CreateSheet, out: OutputStream) {
        val name = sheet.title.replace(Regex("[:\\\\/?*\\[\\]]"), " ").trim().take(31).ifBlank { "Students" }
        val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(name)}" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        ZipOutputStream(out).use { zip ->
            fun put(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", CONTENT_TYPES)
            put("_rels/.rels", ROOT_RELS)
            put("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            put("xl/workbook.xml", workbook)
            put("xl/styles.xml", STYLES)
            put("xl/worksheets/sheet1.xml", sheetXml(sheet))
            zip.finish()
            zip.flush()
        }
    }
}

// ------------------------------------------------------------------ portal side: read class / roll / name

object ExcelCreateJs {
    /** Reads the best student table on the current portal page: Roll + Name (+ class from the page). */
    fun extractStudentsJs(): String = """
(function() {
    var docs = [document];
    Array.from(document.querySelectorAll('iframe')).forEach(function(fr) {
        try { if (fr.contentDocument && fr.contentDocument.body) docs.push(fr.contentDocument); } catch (e) {}
    });
    function clean(s) { return String(s || '').replace(/\u00a0/g, ' ').replace(/\s+/g, ' ').trim(); }
    function txt(el) {
        var t = el.innerText;
        if (!t || !t.trim()) t = el.textContent;
        return clean(t);
    }
    function cellValue(td) {
        var t = txt(td);
        if (t) return t;
        var inp = td.querySelector('input[type="text"], input:not([type]), select');
        if (inp && inp.tagName === 'SELECT') { var o = inp.options[inp.selectedIndex]; return o ? clean(o.text) : ''; }
        return inp ? clean(inp.value) : '';
    }
    var best = [];
    var tableCount = 0;
    docs.forEach(function(d) {
        Array.from(d.querySelectorAll('table')).forEach(function(tbl) {
            tableCount++;
            if (tbl.querySelector('table')) return;
            var rows = Array.from(tbl.rows);
            if (rows.length < 2) return;
            var headIdx = -1, headers = [];
            for (var r = 0; r < Math.min(rows.length, 4); r++) {
                var hc = Array.from(rows[r].cells).map(txt);
                var hasRoll = hc.some(function(c) { return /^roll(\s*no\.?|\s*number)?${'$'}/i.test(c); });
                var hasName = hc.some(function(c) { return /student'?s?\s*name|name\s*of\s*(the\s*)?student|^name${'$'}/i.test(c); });
                if (hasRoll || hasName) { headIdx = r; headers = hc; break; }
            }
            var rollCol = -1, nameCol = -1;
            headers.forEach(function(h, i) {
                if (rollCol < 0 && /^roll(\s*no\.?|\s*number)?${'$'}/i.test(h)) rollCol = i;
                if (nameCol < 0 && /student'?s?\s*name|name\s*of\s*(the\s*)?student|^name${'$'}/i.test(h)) nameCol = i;
            });
            var list = [];
            var body = rows.slice(headIdx >= 0 ? headIdx + 1 : 0);
            body.forEach(function(tr) {
                var cells = Array.from(tr.cells).map(cellValue);
                var roll = '', name = '';
                if (rollCol >= 0 && nameCol >= 0) {
                    roll = cells[rollCol] || '';
                    name = cells[nameCol] || '';
                } else {
                    var smalls = [];
                    cells.forEach(function(c, i) { if (i < 5 && /^\d{1,3}${'$'}/.test(c)) smalls.push(c); });
                    var serial = String(list.length + 1);
                    roll = (smalls.length > 1 && smalls[0] === serial) ? smalls[1] : (smalls[0] || '');
                    for (var i = 0; i < cells.length; i++) {
                        var c = cells[i];
                        if (/[A-Za-z\u0980-\u09FF]{3,}/.test(c) && c.length < 60 && !/\d{4,}/.test(c) &&
                            !/^(male|female|other|general|sc|st|obc|hindu|muslim|christian|yes|no)${'$'}/i.test(c)) { name = c; break; }
                    }
                }
                roll = roll.replace(/[^0-9A-Za-z\/-]/g, '');
                if (/^\d{1,4}${'$'}/.test(roll) && name && name.length >= 2) list.push({ roll: roll, name: name });
            });
            if (list.length > best.length) best = list;
        });
    });
    if (best.length === 0) {
        return JSON.stringify({ ok: false, error: 'No student table (Roll + Name) found on this page. Open the student list / marks-entry page first.', tables: tableCount });
    }
    var cls = '', sec = '';
    docs.forEach(function(d) {
        Array.from(d.querySelectorAll('select')).forEach(function(sel) {
            var meta = ((sel.name || '') + ' ' + (sel.id || '')).toLowerCase();
            var o = sel.options[sel.selectedIndex];
            if (!o) return;
            var t = clean(o.text);
            if (!t || /select|choose|--/i.test(t)) return;
            if (/class/.test(meta) && !cls) cls = t;
            if (/section/.test(meta) && !sec) sec = t;
        });
    });
    var pageText = docs.map(function(d) { return d.body ? d.body.innerText : ''; }).join('\n');
    if (!cls) {
        var m = pageText.match(/\bClass\s*[:\-]?\s*(?:CLASS\s*)?([IVXLC]+|\d{1,2})\b/i);
        if (m) cls = m[1];
    }
    if (!sec) {
        var ms = pageText.match(/\bSection\s*[:\-]?\s*([A-Za-z0-9]{1,3})\b/i);
        if (ms) sec = ms[1];
    }
    cls = clean(cls).replace(/^class\s*[-:]?\s*/i, '').toUpperCase();
    return JSON.stringify({ ok: true, cls: cls, section: clean(sec).toUpperCase(), students: best });
})();
"""
}
