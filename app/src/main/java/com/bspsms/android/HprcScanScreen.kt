package com.bspsms.android

import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class HStep { HOME, MODE, SETUP, LIST }

/** Small selectable pill used for class / category / term / subject pickers. */
@Composable
fun HprcChip(text: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) Button(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(text, fontSize = 11.sp) }
    else OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(text, fontSize = 11.sp) }
}

@Composable
fun HprcChipRow(items: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { (key, label) -> HprcChip(label, key == selected) { onSelect(key) } }
    }
}

fun hprcTermFrom(text: String): Int {
    val t = text.lowercase(Locale.ROOT)
    return when {
        Regex("\\biii\\b|3rd|third|\\b3\\b|phase\\s*-?\\s*3|f3").containsMatchIn(t) -> 3
        Regex("\\bii\\b|2nd|second|\\b2\\b|phase\\s*-?\\s*2|f2").containsMatchIn(t) -> 2
        Regex("\\bi\\b|1st|first|\\b1\\b|phase\\s*-?\\s*1|f1").containsMatchIn(t) -> 1
        else -> 0
    }
}

private fun fmtTime(ms: Long): String = SimpleDateFormat("dd MMM, HH:mm", Locale.US).format(Date(ms))

@Composable
fun HprcScanScreen(
    locale: AppLocale,
    portalWebViewProvider: () -> WebView?,
    onRequestCameraPermission: ((Boolean) -> Unit) -> Unit,
    onCreateHprcExcel: (suggestedFileName: String, book: HprcBook) -> Unit,
    onOpenPortal: () -> Unit,
    onStartFill: (bookId: String) -> Unit,
    onStartIndividual: () -> Unit
) {
    val context = LocalContext.current
    fun tr(en: String, bn: String) = if (locale == AppLocale.BN) bn else en

    var step by remember { mutableStateOf(HStep.HOME) }
    var kind by remember { mutableStateOf("HPRC") }
    var fillPick by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val books = remember(refresh, kind) { HprcBookStore.list(context, kind) }
    var book by remember { mutableStateOf<HprcBook?>(null) }
    var cls by remember { mutableStateOf("V") }
    var cat by remember { mutableStateOf(HCat.FORMATIVE) }
    var term by remember { mutableIntStateOf(0) }
    var subjectKey by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var scanIdx by remember { mutableStateOf<Int?>(null) }
    var deleteTarget by remember { mutableStateOf<HprcBook?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var addRoll by remember { mutableStateOf("") }
    var addName by remember { mutableStateOf("") }

    val register = kind == "REGISTER"
    fun commit(b: HprcBook) {
        HprcBookStore.save(context, b)
        book = b
        refresh++
    }

    val allRows = HprcSpec.rows(cat, cls, register)
    val allCols = HprcSpec.cols(cat, register)
    val wantRows = if (subjectKey.isBlank()) allRows else allRows.filter { it.key == subjectKey }.ifEmpty { allRows }
    val wantCols = when {
        cat == HCat.DPLS -> if (register) allCols else allCols.filter { it.key == cls }.ifEmpty { allCols }
        term == 0 -> allCols
        else -> allCols.filter { it.term == term }
    }
    val spec = HprcReadSpec(cat, cls, allRows, allCols, wantRows, wantCols, register)
    val specSummary = if (true) "Auto-detect all pages · Class $cls" else buildString {
        append(cat.label)
        if (cat != HCat.DPLS) append(" · ").append(if (term == 0) "All terms" else "Term ${listOf("I", "II", "III")[term - 1]}")
        append(" · ").append(if (subjectKey.isBlank()) "All" else (allRows.firstOrNull { it.key == subjectKey }?.label ?: "All"))
        append(" · Class ").append(cls)
    }

    fun fetchStudents() {
        val wv = portalWebViewProvider()
        val b = book
        if (wv == null || b == null) { message = tr("Portal is not available.", "পোর্টাল পাওয়া যাচ্ছে না।"); return }
        wv.evaluateJavascript(ExcelCreateJs.extractStudentsJs()) { raw ->
            try {
                val decoded = if (raw != null && raw.startsWith("\"")) JSONArray("[$raw]").getString(0) else raw.orEmpty()
                val obj = JSONObject(decoded)
                if (!obj.optBoolean("ok", false)) {
                    message = obj.optString("error", tr("No student list found on this page.", "এই পেজে ছাত্রের তালিকা পাওয়া যায়নি।"))
                } else {
                    val arr = obj.optJSONArray("students") ?: JSONArray()
                    val list = (0 until arr.length()).mapNotNull { i ->
                        arr.optJSONObject(i)?.let { HprcStudent(it.optString("roll").trim(), it.optString("name").trim()) }
                    }.filter { it.name.isNotBlank() }
                    val (merged, added) = b.mergeStudents(list)
                    val pageCls = HprcSpec.normalizeClass(obj.optString("cls"))
                    var nb = merged
                    if (pageCls.isNotBlank()) { nb = nb.copy(cls = pageCls, section = obj.optString("section")); cls = pageCls }
                    commit(nb)
                    message = tr("Fetched ${list.size} student(s), $added new.", "${list.size} জন ছাত্র পাওয়া গেছে, নতুন $added জন।")
                }
            } catch (e: Exception) {
                message = "Could not read the portal page: ${e.message ?: "unknown error"}"
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(GT.pageBrush).verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ------------------------------------------------ header (menu collapses to a slim bar after the first choice)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("HPRC TOOL", "HPRC টুল"), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                val crumb = when (step) {
                    HStep.HOME -> tr("Choose what you want to do", "কী করতে চান বেছে নিন")
                    HStep.MODE -> if (register) "HPRC Register Scan" else "HPRC Scan"
                    HStep.SETUP -> (if (register) "HPRC Register Scan" else "HPRC Scan") + (if (fillPick) " > Fill" else " > Scan")
                    HStep.LIST -> (if (register) "HPRC Register Scan" else "HPRC Scan") + " > " + (book?.title ?: "")
                }
                Text(crumb, fontSize = 11.sp, color = GT.ink600)
            }
            if (step != HStep.HOME) {
                OutlinedButton(onClick = { step = HStep.HOME; fillPick = false }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text("MENU", fontSize = 11.sp)
                }
                Spacer(Modifier.width(6.dp))
            }
            OutlinedButton(onClick = onOpenPortal, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Portal", fontSize = 11.sp)
            }
        }

        if (message.isNotBlank()) {
            Surface(color = GT.soft, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                Text(message, fontSize = 11.sp, color = GT.ink800, modifier = Modifier.padding(8.dp))
            }
        }

        when (step) {
            // ------------------------------------------------ 1) three options
            HStep.HOME -> {
                HprcBigOption(
                    title = tr("1. HPRC SCAN", "১. HPRC স্ক্যান"),
                    desc = tr("Scan cards class-wise into a saved Excel, then fill the portal", "ক্লাস অনুযায়ী কার্ড স্ক্যান করে এক্সেলে সেভ, তারপর পোর্টালে ফিল"),
                    color = Color(0xFF15803D)
                ) { kind = "HPRC"; step = HStep.MODE; message = "" }
                HprcBigOption(
                    title = tr("2. INDIVIDUAL SCAN", "২. ইন্ডিভিজুয়াল স্ক্যান"),
                    desc = tr("Tap a marks box on the portal, scan, and the number is typed in directly (no Excel)", "পোর্টালের নম্বর ঘরে ট্যাপ করে স্ক্যান করুন, নম্বর সরাসরি বসবে (এক্সেল নয়)"),
                    color = Color(0xFF2563EB)
                ) { onStartIndividual() }
                HprcBigOption(
                    title = tr("3. HPRC REGISTER SCAN", "৩. HPRC রেজিস্টার স্ক্যান"),
                    desc = tr("Scan the full Card Register page into one Excel sheet, fill the portal later", "পুরো কার্ড রেজিস্টার পাতা এক শিটে স্ক্যান, পরে পোর্টালে ফিল"),
                    color = Color(0xFF6D28D9)
                ) { kind = "REGISTER"; step = HStep.MODE; message = "" }
                HprcAiSettingsCard()
            }

            // ------------------------------------------------ 2) scan / fill
            HStep.MODE -> {
                HprcBigOption(
                    title = tr("SCAN", "স্ক্যান"),
                    desc = tr("Choose class, term, subject and category, then scan student by student", "ক্লাস, টার্ম, সাবজেক্ট ও ক্যাটাগরি বেছে একে একে ছাত্র স্ক্যান করুন"),
                    color = Color(0xFF15803D)
                ) { fillPick = false; step = HStep.SETUP; message = "" }
                HprcBigOption(
                    title = tr("FILL", "ফিল"),
                    desc = tr("Open the portal marks page; a small panel at the bottom fills it from the saved Excel", "পোর্টালের নম্বর পেজ খুলুন; নিচের ছোট প্যানেল সেভ করা এক্সেল থেকে ভরবে"),
                    color = Color(0xFF6D28D9)
                ) { fillPick = true; step = HStep.SETUP; message = "" }
            }

            // ------------------------------------------------ 3) choose Excel (+ scan settings)
            HStep.SETUP -> {
                Text(tr("Saved Excel files", "সেভ করা এক্সেল"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                if (books.isEmpty()) Text(tr("No saved Excel yet.", "এখনও কোনো এক্সেল নেই।"), fontSize = 11.sp, color = GT.ink600)
                books.forEach { b ->
                    val selected = !fillPick && book?.id == b.id
                    Surface(
                        color = if (selected) GT.selectedBg else GT.card,
                        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) GT.brand else GT.line),
                        shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(b.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                                val cellCount = b.values.values.sumOf { it.size }
                                Text(
                                    "${b.students.size} students · $cellCount values · ${fmtTime(b.updatedAt)}" + if (b.cls.isNotBlank()) " · Class ${b.cls}" else "",
                                    fontSize = 10.sp, color = GT.ink600
                                )
                            }
                            if (fillPick) {
                                Button(onClick = { onStartFill(b.id) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Text("USE", fontSize = 11.sp)
                                }
                            } else {
                                OutlinedButton(onClick = { book = b; if (b.cls.isNotBlank()) cls = b.cls; message = "" }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                    Text(if (selected) "SELECTED" else "USE", fontSize = 11.sp)
                                }
                            }
                            IconButton(onClick = { onCreateHprcExcel("${b.title.replace(Regex("[^A-Za-z0-9_ -]"), "_")}.xlsx", b) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Outlined.Download, contentDescription = "Export", tint = GT.brand, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { deleteTarget = b }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (fillPick && books.isNotEmpty()) {
                    Text(
                        tr("Tap USE, then open the marks page in the portal. The Fill panel appears at the bottom.", "USE চাপুন, তারপর পোর্টালে নম্বরের পেজ খুলুন। নিচে ফিল প্যানেল আসবে।"),
                        fontSize = 11.sp, color = GT.ink600
                    )
                }
                if (!fillPick) {
                    Surface(color = GT.card, border = BorderStroke(1.dp, GT.line), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("New Excel", "নতুন এক্সেল"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                            OutlinedTextField(
                                value = newName, onValueChange = { newName = it }, singleLine = true,
                                label = { Text(tr("Name, e.g. Class V A", "নাম, যেমন Class V A")) }, modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = {
                                val nb = HprcBook(title = newName.trim().ifBlank { if (register) "Register ${books.size + 1}" else "Class $cls ${books.size + 1}" }, kind = kind, cls = cls)
                                commit(nb); newName = ""
                            }) { Text(tr("CREATE EXCEL", "এক্সেল তৈরি")) }
                        }
                    }

                    if (book != null) {
                        Surface(color = GT.card, border = BorderStroke(1.dp, GT.line), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                Text(tr("Scan settings", "স্ক্যান সেটিংস"), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                                Text(tr("Class", "ক্লাস"), fontSize = 10.sp, color = GT.ink600)
                                HprcChipRow(HprcSpec.classes.map { it to it }, cls) { cls = it; subjectKey = "" }
                                    Text(
                                        tr("No other choice needed: the app reads the page headings and finds Formative, Summative, LPCD, BCO or DPLS by itself.", "আর কিছু বাছতে হবে না: অ্যাপ পেজের হেডিং দেখে Formative, Summative, LPCD, BCO বা DPLS নিজেই বুঝে নেবে।"),
                                        fontSize = 11.sp, color = GT.ink600
                                    )
                                Button(
                                    onClick = { step = HStep.LIST; message = "" },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D)),
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(tr("START", "শুরু করুন"), fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }

            // ------------------------------------------------ 4) students -> tap to scan
            HStep.LIST -> {
                val b = book
                if (b == null) {
                    Text("No Excel selected.", color = GT.ink600, fontSize = 12.sp)
                } else {
                    Surface(color = GT.card, border = BorderStroke(1.dp, GT.line), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(specSummary, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { step = HStep.SETUP }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("Change", fontSize = 11.sp) }
                                OutlinedButton(onClick = { fetchStudents() }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(tr("Fetch students", "ছাত্র আনুন"), fontSize = 11.sp) }
                                OutlinedButton(onClick = { showAdd = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                                    Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                            }
                            Button(
                                onClick = { onCreateHprcExcel("${b.title.replace(Regex("[^A-Za-z0-9_ -]"), "_")}.xlsx", b) },
                                enabled = b.students.isNotEmpty(), modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("EXPORT .XLSX")
                            }
                        }
                    }
                    if (b.students.isEmpty()) {
                        Surface(color = Color(0xFFFFFBEB), border = BorderStroke(1.dp, Color(0xFFFDE68A)), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    tr(
                                        "This Excel has no student names yet. Open the portal page that lists the students (Roll + Name), then tap the button below.",
                                        "এই এক্সেলে এখনও ছাত্রের নাম নেই। পোর্টালে যে পেজে ছাত্রদের নাম ও রোল দেখায় সেটি খুলে নিচের বাটন চাপুন।"
                                    ),
                                    fontSize = 11.sp, color = Color(0xFF92400E)
                                )
                                Button(onClick = onOpenPortal) { Text(tr("OPEN PORTAL", "পোর্টাল খুলুন")) }
                                Button(onClick = { fetchStudents() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))) {
                                    Text(tr("FETCH STUDENTS", "ছাত্র আনুন"))
                                }
                            }
                        }
                    } else {
                        Text(tr("Tap a student to start scanning", "স্ক্যান শুরু করতে ছাত্রের নামে ট্যাপ করুন"), fontSize = 11.sp, color = GT.ink600)
                        val keys = wantRows.flatMap { r -> wantCols.map { c -> HprcSpec.cellKey(cat, r.key, c.key) } }
                        b.students.forEachIndexed { i, st ->
                            val stVals = b.values[st.id].orEmpty()
                            val catsDone = HCat.values().filter { c -> stVals.keys.any { it.startsWith(c.name + "|") } }
                            val filled = stVals.size
                            val done = catsDone.size >= 2
                            Surface(
                                color = GT.card, border = BorderStroke(1.dp, if (done) Color(0xFF86EFAC) else GT.line),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable { scanIdx = i }
                            ) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.CameraAlt, contentDescription = null, tint = GT.brand, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(st.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GT.ink900, modifier = Modifier.weight(1f))
                                    Text(
                                        if (catsDone.isEmpty()) "-" else catsDone.joinToString(" ") { it.label.take(1) + "✓" },
                                        fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        color = if (done) Color(0xFF15803D) else if (filled > 0) Color(0xFFB45309) else GT.ink500
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------ dialogs
    val sb = book
    val si = scanIdx
    if (sb != null && si != null && si in sb.students.indices) {
        val st = sb.students[si]
        if (true) {
            HprcAutoScannerDialog(
                cls = cls,
                title = (if (register) "HPRC Register Scan" else "HPRC Scan") + " · Class $cls",
                subtitle = "${st.title}  (${si + 1}/${sb.students.size})",
                saveLabel = if (si < sb.students.lastIndex) "SAVE & NEXT STUDENT" else "SAVE",
                resetKey = st.id,
                onRequestCameraPermission = onRequestCameraPermission,
                onSave = { vals ->
                    commit(sb.withValues(st, vals))
                    scanIdx = if (si < sb.students.lastIndex) si + 1 else null
                },
                onSkip = { scanIdx = if (si < sb.students.lastIndex) si + 1 else null },
                register = register,
                onClose = { scanIdx = null }
            )
        } else {
        HprcScannerDialog(
            spec = spec,
            title = specSummary,
            subtitle = "${st.title}  (${si + 1}/${sb.students.size})",
            saveLabel = if (si < sb.students.lastIndex) "SAVE & NEXT STUDENT" else "SAVE",
            resetKey = st.id,
            initialValues = spec.wantKeys.associateWith { k ->
                sb.valueOf(st, HprcSpec.cellKey(cat, k.substringBefore("|"), k.substringAfter("|")))
            }.filterValues { it.isNotBlank() },
            onRequestCameraPermission = onRequestCameraPermission,
            onSave = { vals ->
                commit(sb.withValues(st, vals.mapKeys { HprcSpec.cellKey(cat, it.key.substringBefore("|"), it.key.substringAfter("|")) }))
                scanIdx = if (si < sb.students.lastIndex) si + 1 else null
            },
            onSkip = { scanIdx = if (si < sb.students.lastIndex) si + 1 else null },
            onClose = { scanIdx = null }
        )
    
        }
    }

    val del = deleteTarget
    if (del != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"${del.title}\"?") },
            text = { Text("All scanned values saved in this Excel will be removed from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    HprcBookStore.delete(context, del.id)
                    if (book?.id == del.id) book = null
                    deleteTarget = null; refresh++
                }) { Text("DELETE", color = Color(0xFFDC2626)) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("CANCEL") } }
        )
    }

    if (showAdd && book != null) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add student") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = addRoll, onValueChange = { addRoll = it }, label = { Text("Roll") }, singleLine = true)
                    OutlinedTextField(value = addName, onValueChange = { addName = it }, label = { Text("Student name") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val b = book
                    if (b != null && addName.isNotBlank()) {
                        commit(b.mergeStudents(listOf(HprcStudent(addRoll.trim(), addName.trim()))).first)
                    }
                    addRoll = ""; addName = ""; showAdd = false
                }) { Text("ADD") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("CANCEL") } }
        )
    }
}

@Composable
private fun HprcBigOption(title: String, desc: String, color: Color, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp), color = GT.card, border = BorderStroke(1.5.dp, color),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = color)
            Spacer(Modifier.height(3.dp))
            Text(desc, fontSize = 11.sp, color = GT.ink600)
        }
    }
}

/** Optional: let an online AI read the handwriting of the captured photo (best accuracy). Key stays on this phone. */
@Composable
private fun HprcAiSettingsCard() {
    val context = LocalContext.current
    var cfg by remember { mutableStateOf(HprcAiConfig.load(context)) }
    var testResult by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    fun update(c: HprcAiConfig) { cfg = c; HprcAiConfig.save(context, c) }
    Surface(color = GT.card, border = BorderStroke(1.dp, GT.line), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("AI handwriting reading (online)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                    Text("After CAPTURE the photo is also read by an online AI - much better for handwriting.", fontSize = 10.sp, color = GT.ink600)
                }
                Switch(checked = cfg.enabled, onCheckedChange = { update(cfg.copy(enabled = it)) })
            }
            if (cfg.enabled) {
                HprcChipRow(listOf("gemini" to "Gemini (free)", "claude" to "Claude (paid)"), cfg.provider) { update(cfg.copy(provider = it, model = "")) }
                if (cfg.provider == "gemini") {
                    Text(
                        "Free for you: 1) tap GET FREE KEY and sign in with your own Google account  2) create the key  3) copy it and paste below. No card or billing needed. Free limits apply.",
                        fontSize = 10.sp, color = GT.ink600
                    )
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/apikey")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }) { Text("GET FREE KEY", fontSize = 11.sp) }
                } else {
                    Text("Claude has no free API tier: this needs your own Anthropic account with credit.", fontSize = 10.sp, color = GT.ink600)
                }
                OutlinedTextField(
                    value = cfg.apiKey, onValueChange = { update(cfg.copy(apiKey = it.trim())) }, singleLine = true,
                    label = { Text(if (cfg.provider == "gemini") "Gemini API key" else "Claude API key") },
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cfg.model, onValueChange = { update(cfg.copy(model = it.trim())) }, singleLine = true,
                    label = { Text("Model (blank = ${HprcAiConfig.defaultModel(cfg.provider)})") }, modifier = Modifier.fillMaxWidth()
                )
                val quick = if (cfg.provider == "gemini") listOf("gemini-3.5-flash-lite" to "Faster", "gemini-3.5-flash" to "More accurate")
                    else listOf("claude-haiku-5-5" to "Faster", "claude-sonnet-5-5" to "More accurate")
                HprcChipRow(quick, cfg.effectiveModel) { update(cfg.copy(model = it)) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            testing = true; testResult = "Testing…"
                            val c = cfg
                            val handler = android.os.Handler(android.os.Looper.getMainLooper())
                            Thread { val r = HprcAiReader.test(c); handler.post { testResult = r; testing = false } }.start()
                        },
                        enabled = !testing && cfg.apiKey.isNotBlank()
                    ) { Text("TEST KEY", fontSize = 11.sp) }
                    Text(testResult, fontSize = 10.sp, color = GT.ink600, modifier = Modifier.weight(1f))
                }
                Text(
                    "Privacy: the photo of the card page (it can show the student's name and marks) is sent to the provider using YOUR key. On Google's free tier the data may be used to improve Google products. Turn this off to stay fully offline.",
                    fontSize = 10.sp, color = Color(0xFF92400E)
                )
            }
        }
    }
}
