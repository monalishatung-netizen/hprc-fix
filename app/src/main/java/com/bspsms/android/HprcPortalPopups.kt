package com.bspsms.android

import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

data class HprcField(val idx: Int, val label: String, val max: String)

/** Decides which portal box gets which scanned value. Never guesses: ambiguous layouts are left empty. */
object HprcMapper {
    fun writes(
        cat: HCat, cls: String, subject: HRow?, term: Int, fields: List<HprcField>,
        valueOf: (rowKey: String, colKey: String) -> String
    ): List<Pair<Int, String>> {
        val out = ArrayList<Pair<Int, String>>()
        fun put(f: HprcField, v: String) { if (v.isNotBlank()) out.add(f.idx to v) }
        when (cat) {
            HCat.FORMATIVE -> {
                val row = subject ?: return out
                val rx = Regex("(?<![A-Za-z0-9])(?:F|FA|Formative)?\\s*[-_.]?\\s*([1-3])\\s*[-_.]?\\s*([ABC])(?![A-Za-z0-9])", RegexOption.IGNORE_CASE)
                var labelled = 0
                for (f in fields) {
                    val m = rx.find(f.label) ?: continue
                    labelled++
                    put(f, valueOf(row.key, "F${m.groupValues[1]}${m.groupValues[2].uppercase(Locale.ROOT)}"))
                }
                if (labelled == 0 && term in 1..3) {
                    val keys = listOf("A", "B", "C").map { "F$term$it" }
                    when (fields.size) {
                        3 -> fields.forEachIndexed { i, f -> put(f, valueOf(row.key, keys[i])) }
                        9 -> fields.forEachIndexed { i, f -> put(f, valueOf(row.key, "F${i / 3 + 1}${"ABC"[i % 3]}")) }
                    }
                }
            }
            HCat.SUMMATIVE -> {
                val row = subject ?: return out
                if (fields.size == 1 && term in 1..3) put(fields[0], valueOf(row.key, "SE$term"))
                else for (f in fields) {
                    val t = hprcTermFrom(f.label)
                    if (t in 1..3 && !f.label.contains("total", true)) put(f, valueOf(row.key, "SE$t"))
                }
            }
            HCat.LPCD -> {
                if (term !in 1..3) return out
                val col = "P$term"
                var labelled = 0
                for (f in fields) {
                    val up = f.label.uppercase(Locale.ROOT)
                    val row = HprcSpec.lpcdRows.firstOrNull { Regex("\\b${it.key}\\b").containsMatchIn(up) }
                        ?: HprcSpec.lpcdRows.firstOrNull { it.rx.containsMatchIn(f.label) }
                    if (row != null) { labelled++; put(f, valueOf(row.key, col)) }
                }
                if (labelled == 0 && fields.size == HprcSpec.lpcdRows.size) {
                    fields.forEachIndexed { i, f -> put(f, valueOf(HprcSpec.lpcdRows[i].key, col)) }
                }
            }
            HCat.BCO -> {
                if (term !in 1..3) return out
                val col = "P$term"
                val rows = HprcSpec.bcoRows
                if (fields.size == rows.size || fields.size == rows.size - 1) {
                    fields.forEachIndexed { i, f -> put(f, valueOf(rows[i].key, col)) }
                }
            }
            HCat.DPLS -> {
                val rows = HprcSpec.dplsRows
                val candidates = if (cls in setOf("V", "VI", "VII", "VIII")) listOf(cls) else listOf("V", "VI", "VII", "VIII")
                val col = candidates.firstOrNull { c -> rows.any { valueOf(it.key, c).isNotBlank() } }
                if (col != null && fields.size == rows.size) fields.forEachIndexed { i, f -> put(f, valueOf(rows[i].key, col)) }
            }
        }
        return out
    }
}

/** Matches portal rows to students of an Excel (roll + name; never a loose guess). */
object HprcMatch {
    private fun tokens(n: String): List<String> =
        n.lowercase(Locale.ROOT).replace(Regex("[^a-z\\u0980-\\u09FF ]"), " ").split(Regex("\\s+")).filter { it.length >= 2 }

    private fun oneEdit(a: String, b: String): Boolean {
        if (a == b) return true
        if (abs(a.length - b.length) > 1) return false
        var i = 0; var j = 0; var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++ } else {
                edits++
                if (edits > 1) return false
                when { a.length > b.length -> i++; a.length < b.length -> j++; else -> { i++; j++ } }
            }
        }
        edits += (a.length - i) + (b.length - j)
        return edits <= 1
    }

    private fun sameTok(a: String, b: String) = a == b || (a.length >= 5 && b.length >= 5 && oneEdit(a, b))

    fun namesLikelySame(a: String, b: String): Boolean {
        val ta = tokens(a); val tb = tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return false
        val (shorter, longer) = if (ta.size <= tb.size) ta to tb else tb to ta
        val used = BooleanArray(longer.size)
        for (w in shorter) {
            val k = longer.indices.firstOrNull { !used[it] && sameTok(w, longer[it]) } ?: return false
            used[k] = true
        }
        return shorter.size >= 2 || shorter.size == longer.size
    }

    fun find(students: List<HprcStudent>, roll: String, name: String): HprcStudent? {
        if (roll.isNotBlank() && name.isNotBlank()) {
            students.firstOrNull { it.roll == roll && namesLikelySame(it.name, name) }?.let { return it }
        }
        if (name.isNotBlank()) {
            val byName = students.filter { namesLikelySame(it.name, name) }
            if (byName.size == 1 && (roll.isBlank() || byName[0].roll.isBlank() || byName[0].roll == roll)) return byName[0]
        }
        if (roll.isNotBlank() && name.isBlank()) {
            val byRoll = students.filter { it.roll == roll }
            if (byRoll.size == 1) return byRoll[0]
        }
        return null
    }
}

private fun decodeJs(raw: String?): JSONObject? = try {
    if (raw.isNullOrBlank() || raw == "null") null
    else JSONObject(if (raw.startsWith("\"")) JSONArray("[$raw]").getString(0) else raw)
} catch (e: Exception) { null }

private fun parseCat(s: String): HCat? = HCat.values().firstOrNull { it.label.equals(s.trim(), true) }

private fun parseFields(arr: JSONArray?, idxKey: String): List<HprcField> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        arr.optJSONObject(i)?.let { HprcField(it.optInt(idxKey, i), it.optString("label"), it.optString("max")) }
    }
}

/** Adjust chips shared by both popups (category / subject / term). */
@Composable
private fun AdjustChips(
    cls: String, cat: HCat, catOv: HCat?, subjOv: String, termOv: Int,
    onCat: (HCat?) -> Unit, onSubj: (String) -> Unit, onTerm: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HprcChipRow(listOf("" to "Auto") + HCat.values().map { it.name to it.label }, catOv?.name ?: "") { onCat(if (it.isBlank()) null else HCat.valueOf(it)) }
        if (cat.isNumeric) HprcChipRow(listOf("" to "Auto") + HprcSpec.subjectRows(cls, true).map { it.key to it.label }, subjOv) { onSubj(it) }
        if (cat != HCat.DPLS) HprcChipRow(listOf("-1" to "Auto", "1" to "I", "2" to "II", "3" to "III"), termOv.toString()) { onTerm(it.toInt()) }
    }
}

// ================================================================== FILL (from a saved Excel)

private data class PortalRow(val rowIndex: Int, val roll: String, val name: String, val fields: List<HprcField>)
private data class PortalPage(val cat: HCat, val cls: String, val subject: String, val term: String, val rows: List<PortalRow>, val detected: Boolean)

@Composable
fun HprcFillPopup(
    bookId: String,
    locale: AppLocale,
    portalWebViewProvider: () -> WebView?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val book = remember(bookId) { HprcBookStore.load(context, bookId) }
    fun tr(en: String, bn: String) = if (locale == AppLocale.BN) bn else en

    var status by remember { mutableStateOf(tr("Open the marks page on the portal, then tap CHECK PAGE.", "পোর্টালে নম্বরের পেজ খুলে CHECK PAGE চাপুন।")) }
    var total by remember { mutableStateOf(0) }
    var filled by remember { mutableStateOf(0) }
    var adjust by remember { mutableStateOf(false) }
    var catOv by remember { mutableStateOf<HCat?>(null) }
    var subjOv by remember { mutableStateOf("") }
    var termOv by remember { mutableStateOf(-1) }
    var busy by remember { mutableStateOf(false) }
    var ignoreMismatch by remember { mutableStateOf(false) }
    var lastCat by remember { mutableStateOf(HCat.FORMATIVE) }
    var lastCls by remember { mutableStateOf(book?.cls?.ifBlank { "V" } ?: "V") }

    if (book == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    /** Reads the portal page, builds the plan and (optionally) applies it. */
    fun run(apply: Boolean) {
        val wv = portalWebViewProvider()
        if (wv == null) { status = tr("Portal is not available.", "পোর্টাল পাওয়া যাচ্ছে না।"); return }
        busy = true
        wv.evaluateJavascript(PortalHrpcDomScripts.inspectHprcFillContextJs()) { raw ->
            val o = decodeJs(raw)
            if (o == null || !o.optBoolean("ok", false) || !o.optBoolean("detected", false)) {
                busy = false
                status = tr("No marks entry table found on this page.", "এই পেজে নম্বর বসানোর টেবিল পাওয়া যায়নি।")
                return@evaluateJavascript
            }
            val url = o.optString("portalUrl")
            val cat = catOv ?: (if (url.contains("dpls", true)) HCat.DPLS else parseCat(o.optString("category"))) ?: HCat.SUMMATIVE
            val cls = HprcSpec.normalizeClass(o.optString("className")).ifBlank { book.cls }.ifBlank { "V" }
            val term = if (termOv >= 0) termOv else hprcTermFrom(o.optString("term"))
            val subject = if (subjOv.isNotBlank()) HprcSpec.subjectRows(cls, true).firstOrNull { it.key == subjOv }
            else HprcSpec.matchSubject(o.optString("subject"), cls, true)
            lastCat = cat; lastCls = cls

            // ---- is it the right class / section for this Excel?
            fun norm(x: String) = x.uppercase(Locale.ROOT).replace("SECTION", "").replace(Regex("[^A-Z0-9]"), "")
            val pageCls = HprcSpec.normalizeClass(o.optString("className"))
            val pageSec = norm(o.optString("section"))
            val mism = ArrayList<String>()
            if (pageCls.isNotBlank() && book.cls.isNotBlank() && HprcSpec.normalizeClass(book.cls) != pageCls) mism.add("class $pageCls (Excel: ${book.cls})")
            if (pageSec.isNotBlank() && book.section.isNotBlank() && norm(book.section) != pageSec) mism.add("section $pageSec (Excel: ${book.section})")
            if (mism.isNotEmpty() && !ignoreMismatch) {
                busy = false; ignoreMismatch = true
                status = tr("This page is ${mism.joinToString(" and ")}. Open the right Excel, or press the button again to fill anyway.",
                    "এই পেজ ${mism.joinToString(" ও ")}। সঠিক এক্সেল নিন, অথবা তবুও ভরতে আবার বাটন চাপুন।")
                return@evaluateJavascript
            }

            // ---- anything the page did not tell us: ask, never guess
            val rowsProbe = o.optJSONArray("rows")
            val probeFields = (0 until (rowsProbe?.length() ?: 0)).firstNotNullOfOrNull { i ->
                parseFields(rowsProbe?.optJSONObject(i)?.optJSONArray("fields"), "fieldIdx").takeIf { it.isNotEmpty() }
            }.orEmpty()
            val termInLabels = (cat == HCat.FORMATIVE && probeFields.any { Regex("F\\s*[1-3]\\s*[ABC]", RegexOption.IGNORE_CASE).containsMatchIn(it.label) }) ||
                (cat == HCat.SUMMATIVE && probeFields.size > 1 && probeFields.any { hprcTermFrom(it.label) in 1..3 })
            val missing = ArrayList<String>()
            if (cat.isNumeric && subject == null) missing.add("Subject")
            if (cat != HCat.DPLS && term !in 1..3 && !termInLabels) missing.add("Term")
            if (missing.isNotEmpty()) {
                busy = false; adjust = true
                status = tr("Could not find ${missing.joinToString(" and ")} on this page. Pick it under ADJUST, then press the button again.",
                    "পেজে ${missing.joinToString(" ও ")} পাওয়া যায়নি। ADJUST থেকে বেছে আবার বাটন চাপুন।")
                return@evaluateJavascript
            }

            val rowsArr = o.optJSONArray("rows") ?: JSONArray()
            val plan = JSONArray()
            var matched = 0
            var matchedStudents = 0
            var mappable = 0
            var sample = ""
            for (i in 0 until rowsArr.length()) {
                val r = rowsArr.optJSONObject(i) ?: continue
                val fields = parseFields(r.optJSONArray("fields"), "fieldIdx")
                if (sample.isEmpty()) sample = "${fields.size} box(es) per row: " + fields.take(6).joinToString(" | ") { it.label.take(16) }
                val st = HprcMatch.find(book.students, r.optString("roll"), r.optString("studentName")) ?: continue
                matchedStudents++
                if (HprcMapper.writes(cat, cls, subject, term, fields) { _, _ -> "1" }.isNotEmpty()) mappable++
                val w = HprcMapper.writes(cat, cls, subject, term, fields) { rk, ck -> book.valueOf(st, HprcSpec.cellKey(cat, rk, ck)) }
                if (w.isEmpty()) continue
                matched++
                plan.put(JSONObject().put("rowIndex", r.optInt("rowIndex", i)).put("writes", JSONArray().also { a2 ->
                    w.forEach { (idx, v) -> a2.put(JSONObject().put("fieldIdx", idx).put("value", v)) }
                }))
            }
            total = matched
            filled = 0
            val head = "${cat.label} · Class $cls" + (if (pageSec.isNotBlank()) " · Sec $pageSec" else "") +
                (if (cat.isNumeric) " · ${subject?.label ?: "subject ?"}" else "") +
                (if (cat != HCat.DPLS) " · ${if (term in 1..3) "Term ${listOf("I", "II", "III")[term - 1]}" else "term ?"}" else "")
            if (matched == 0) {
                busy = false
                val excelRows = book.values.values.flatMap { it.keys }.filter { it.startsWith(cat.name + "|") }
                    .map { it.split("|").getOrElse(1) { "" } }.distinct()
                val why = when {
                    rowsArr.length() == 0 -> "the portal shows no student rows."
                    matchedStudents == 0 -> "none of the ${rowsArr.length()} portal students matched this Excel's names/rolls. Check the Excel class/section, or press Fetch students again from this same portal page."
                    mappable == 0 -> "the app cannot tell which portal box is which ($sample). Send this to the developer."
                    else -> "$matchedStudents students matched, but this Excel has no saved ${cat.label} values for " +
                        "${if (cat.isNumeric) (subject?.label ?: "this subject") else "this page"}" +
                        (if (cat != HCat.DPLS) " / term ${if (term in 1..3) listOf("I", "II", "III")[term - 1] else "?"}" else "") +
                        ". Excel has ${cat.label} for: ${if (excelRows.isEmpty()) "nothing yet" else excelRows.joinToString(", ")}."
                }
                status = "$head — nothing to fill: $why"
                return@evaluateJavascript
            }
            if (!apply) {
                busy = false
                status = "$head — " + tr("$matched student row(s) ready.", "$matched জন ছাত্রের ঘর তৈরি।")
                return@evaluateJavascript
            }
            wv.evaluateJavascript(PortalHrpcDomScripts.applyHprcFillPlanJs(plan.toString())) { res ->
                val ro = decodeJs(res)
                busy = false
                filled = ro?.optInt("updatedRows", 0) ?: 0
                status = "$head — " + tr(
                    "filled ${ro?.optInt("filledFields", 0) ?: 0} box(es) in $filled row(s). Not submitted - check and submit yourself.",
                    "$filled সারিতে ${ro?.optInt("filledFields", 0) ?: 0}টি ঘর ভরা হয়েছে। সাবমিট হয়নি - নিজে দেখে সাবমিট করুন।"
                )
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        color = GT.cardSolid, shadowElevation = 14.dp, border = BorderStroke(1.dp, GT.line)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("HPRC AUTO FILL", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                    Text("${book.title} · ${book.students.size} students", fontSize = 10.sp, color = GT.ink600)
                }
                TextButton(onClick = { adjust = !adjust }) { Text("ADJUST", fontSize = 11.sp) }
                TextButton(onClick = onClose) { Text("CLOSE", fontSize = 11.sp) }
            }
            Text(status, fontSize = 11.sp, color = GT.ink800)
            if (adjust) AdjustChips(lastCls, catOv ?: lastCat, catOv, subjOv, termOv, { catOv = it }, { subjOv = it }, { termOv = it })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Total $total · Filled $filled · Left ${(total - filled).coerceAtLeast(0)}", fontSize = 10.sp, color = GT.ink600, modifier = Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { run(false) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("CHECK PAGE", fontSize = 12.sp) }
                Button(
                    onClick = { run(true) }, enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D)), modifier = Modifier.weight(1.3f)
                ) { Text(if (busy) "…" else "AUTO FILL", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

// ================================================================== INDIVIDUAL SCAN (straight into the portal row)

private data class SelInfo(
    val selected: Boolean, val rowIndex: Int, val student: String, val roll: String,
    val category: String, val subject: String, val term: String, val className: String, val fields: List<HprcField>
)

private fun parseSel(raw: String?): SelInfo? {
    val o = decodeJs(raw) ?: return null
    return SelInfo(
        selected = o.optBoolean("selected"), rowIndex = o.optInt("rowIndex", -1), student = o.optString("studentName"),
        roll = o.optString("roll"), category = o.optString("category"), subject = o.optString("subject"),
        term = o.optString("term"), className = o.optString("className"), fields = parseFields(o.optJSONArray("fields"), "idx")
    )
}

private class IndScan(
    val spec: HprcReadSpec, val sel: SelInfo, val cat: HCat, val cls: String, val subject: HRow?, val term: Int
)

@Composable
fun HprcIndividualPopup(
    locale: AppLocale,
    portalWebViewProvider: () -> WebView?,
    onRequestCameraPermission: ((Boolean) -> Unit) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    fun tr(en: String, bn: String) = if (locale == AppLocale.BN) bn else en
    var info by remember { mutableStateOf<SelInfo?>(null) }
    var status by remember { mutableStateOf(tr("Tap the student's marks box on the portal, then press SCAN.", "পোর্টালে ছাত্রের নম্বর ঘরে ট্যাপ করে SCAN চাপুন।")) }
    var adjust by remember { mutableStateOf(false) }
    var catOv by remember { mutableStateOf<HCat?>(null) }
    var subjOv by remember { mutableStateOf("") }
    var termOv by remember { mutableStateOf(-1) }
    var scan by remember { mutableStateOf<IndScan?>(null) }

    // Keep the row-tracker alive and refresh what the portal page is showing.
    LaunchedEffect(Unit) {
        while (isActive) {
            val wv = portalWebViewProvider()
            if (wv != null && scan == null) {
                wv.evaluateJavascript(HprcIndividualJs.TRACKER, null)
                wv.evaluateJavascript(HprcIndividualJs.readSelectionJs()) { raw -> info = parseSel(raw) }
            }
            delay(1500)
        }
    }

    fun resolve(sel: SelInfo): Pair<IndScan?, String> {
        val cat = catOv ?: parseCat(sel.category) ?: HCat.SUMMATIVE
        val cls = HprcSpec.normalizeClass(sel.className).ifBlank { "V" }
        val allRows = HprcSpec.rows(cat, cls, true)
        val allCols = HprcSpec.cols(cat)
        val term = if (termOv >= 0) termOv else hprcTermFrom(sel.term)
        val subject = if (cat.isNumeric) {
            (if (subjOv.isNotBlank()) allRows.firstOrNull { it.key == subjOv } else HprcSpec.matchSubject(sel.subject, cls, true))
                ?: return null to tr("Subject not recognised - open ADJUST and pick it.", "সাবজেক্ট চেনা যায়নি - ADJUST-এ বেছে নিন।")
        } else null
        val wantRows = if (subject != null) listOf(subject) else allRows
        val wantCols: List<HCol> = when (cat) {
            HCat.FORMATIVE -> {
                val labelled = allCols.filter { c -> sel.fields.any { f -> f.label.replace(" ", "").equals(c.key, true) } }
                when {
                    labelled.isNotEmpty() -> labelled
                    term in 1..3 -> allCols.filter { it.term == term }
                    else -> return null to tr("Term not recognised - open ADJUST and pick it.", "টার্ম চেনা যায়নি - ADJUST-এ বেছে নিন।")
                }
            }
            HCat.SUMMATIVE, HCat.LPCD, HCat.BCO ->
                if (term in 1..3) allCols.filter { it.term == term }
                else return null to tr("Term not recognised - open ADJUST and pick it.", "টার্ম চেনা যায়নি - ADJUST-এ বেছে নিন।")
            HCat.DPLS -> allCols.filter { it.key == cls }.ifEmpty { allCols }
        }
        return IndScan(HprcReadSpec(cat, cls, allRows, allCols, wantRows, wantCols), sel, cat, cls, subject, term) to ""
    }

    fun startScan() {
        val wv = portalWebViewProvider()
        if (wv == null) { status = tr("Portal is not available.", "পোর্টাল পাওয়া যাচ্ছে না।"); return }
        wv.evaluateJavascript(HprcIndividualJs.readSelectionJs()) { raw ->
            val sel = parseSel(raw)
            if (sel == null || !sel.selected || sel.fields.isEmpty()) {
                status = tr("First tap the student's marks box on the portal.", "আগে পোর্টালে ছাত্রের নম্বর ঘরে ট্যাপ করুন।")
                return@evaluateJavascript
            }
            val (r, err) = resolve(sel)
            if (r == null) { status = err; adjust = true } else { scan = r; status = "" }
        }
    }

    val cur = info
    val detectedLine = if (cur == null) tr("Waiting for the portal page…", "পোর্টাল পেজের অপেক্ষা…")
    else buildString {
        append(if (cur.selected) (cur.student.ifBlank { "Row ${cur.rowIndex + 1}" }) else tr("No student selected", "ছাত্র বাছা হয়নি"))
        append(" · ").append(catOv?.label ?: parseCat(cur.category)?.label ?: cur.category)
        if (cur.subject.isNotBlank()) append(" · ").append(cur.subject)
        if (cur.term.isNotBlank()) append(" · ").append(cur.term)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        color = GT.cardSolid, shadowElevation = 14.dp, border = BorderStroke(1.dp, GT.line)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("INDIVIDUAL SCAN", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                    Text(detectedLine, fontSize = 10.sp, color = GT.ink600)
                }
                TextButton(onClick = { adjust = !adjust }) { Text("ADJUST", fontSize = 11.sp) }
                TextButton(onClick = onClose) { Text("CLOSE", fontSize = 11.sp) }
            }
            if (status.isNotBlank()) Text(status, fontSize = 11.sp, color = GT.ink800)
            if (adjust) {
                val c = catOv ?: cur?.let { parseCat(it.category) } ?: HCat.SUMMATIVE
                AdjustChips(HprcSpec.normalizeClass(cur?.className.orEmpty()).ifBlank { "V" }, c, catOv, subjOv, termOv, { catOv = it }, { subjOv = it }, { termOv = it })
            }
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = { startScan() }, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                contentPadding = PaddingValues(vertical = 10.dp)
            ) { Text("SCAN", fontWeight = FontWeight.Bold) }
        }
    }

    val s = scan
    if (s != null) {
        HprcAutoScannerDialog(
            cls = s.cls,
            title = "Individual Scan · ${s.cat.label}",
            subtitle = s.sel.student.ifBlank { "Row ${s.sel.rowIndex + 1}" },
            saveLabel = "FILL PORTAL ROW",
            resetKey = s.sel.rowIndex,
            onRequestCameraPermission = onRequestCameraPermission,
            onSave = { vals ->
                // the whole page was read; only what this portal row needs is used
                val w = HprcMapper.writes(s.cat, s.cls, s.subject, s.term, s.sel.fields) { rk, ck -> vals[HprcSpec.cellKey(s.cat, rk, ck)].orEmpty() }
                scan = null
                val wv = portalWebViewProvider()
                if (w.isEmpty() || wv == null) {
                    status = tr("Nothing on the scanned page matched this portal row - not filled.", "স্ক্যান করা পেজের কিছুই এই পোর্টাল সারির সাথে মেলেনি - কিছু ভরা হয়নি।")
                } else {
                    val plan = JSONObject().put("expectedRow", s.sel.rowIndex).put("writes", JSONArray().also { a ->
                        w.forEach { (idx, v) -> a.put(JSONObject().put("fieldIdx", idx).put("value", v)) }
                    })
                    wv.evaluateJavascript(HprcIndividualJs.applyJs(plan.toString())) { res ->
                        val ro = decodeJs(res)
                        status = if (ro != null && ro.optBoolean("ok"))
                            tr("Filled ${ro.optInt("filled")} box(es)" + (if (ro.optInt("skipped") > 0) ", ${ro.optInt("skipped")} skipped (over full marks / no match)" else "") + ". Not submitted.",
                                "${ro.optInt("filled")}টি ঘর ভরা হয়েছে। সাবমিট হয়নি।")
                        else tr("The selected row changed - tap the box again and rescan.", "বাছা সারি বদলে গেছে - আবার ট্যাপ করে স্ক্যান করুন।")
                    }
                }
            },
            onClose = { scan = null }
        )
    }
}
