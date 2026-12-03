package com.bspsms.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Size
import android.webkit.WebView
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

private const val HPRC_SESSION_PREFS = "bsp_hprc_scan_session_v1"
private const val KEY_STUDENTS_JSON = "students_json"
private const val KEY_QUEUE_JSON = "queue_json"
private const val KEY_ACTIVE_STUDENT_ID = "active_student_id"

object HprcSessionStore {
    fun saveSession(
        context: Context,
        students: List<HprcStudentScanRecord>,
        queue: List<HprcUncertainField>,
        activeStudentId: String?
    ) {
        val prefs = context.getSharedPreferences(HPRC_SESSION_PREFS, Context.MODE_PRIVATE)
        val stuArr = JSONArray().apply { students.forEach { put(it.toJson()) } }
        val qArr = JSONArray().apply { queue.forEach { put(it.toJson()) } }
        prefs.edit()
            .putString(KEY_STUDENTS_JSON, stuArr.toString())
            .putString(KEY_QUEUE_JSON, qArr.toString())
            .putString(KEY_ACTIVE_STUDENT_ID, activeStudentId.orEmpty())
            .apply()
    }

    fun loadStudents(context: Context): List<HprcStudentScanRecord> {
        val raw = context.getSharedPreferences(HPRC_SESSION_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_STUDENTS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { HprcStudentScanRecord.fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }

    fun loadQueue(context: Context): List<HprcUncertainField> {
        val raw = context.getSharedPreferences(HPRC_SESSION_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_QUEUE_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { HprcUncertainField.fromJson(it) }
            }
        }.getOrDefault(emptyList())
    }

    fun loadActiveStudentId(context: Context): String? {
        return context.getSharedPreferences(HPRC_SESSION_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_STUDENT_ID, null)
            ?.takeIf { it.isNotBlank() }
    }

    fun exportToStream(students: List<HprcStudentScanRecord>, outStream: OutputStream) {
        HprcWorkbookExporter.writeWorkbook(students, outStream)
    }
}

@Composable
fun HprcScanScreen(
    locale: AppLocale,
    portalWebViewProvider: () -> WebView?,
    onRequestCameraPermission: ((Boolean) -> Unit) -> Unit,
    onCreateHprcExcel: (suggestedFileName: String, studentsSnapshot: List<HprcStudentScanRecord>) -> Unit,
    onCreateHprcSeparateZip: (suggestedFileName: String, studentsSnapshot: List<HprcStudentScanRecord>) -> Unit = { _, _ -> },
    onOpenPortal: () -> Unit,
    onOpenIndividualScan: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val primaryBlue = GT.brand
    val accentGreen = Color(0xFF15803D)
    val accentPurple = Color(0xFF6D28D9)

    var students by remember { mutableStateOf(HprcSessionStore.loadStudents(context)) }
    var reviewQueue by remember { mutableStateOf(HprcSessionStore.loadQueue(context)) }
    var activeStudentId by remember {
        mutableStateOf(HprcSessionStore.loadActiveStudentId(context) ?: students.lastOrNull()?.localId)
    }
    var previewMode by remember { mutableStateOf(HprcPreviewMode.STUDENT_WISE) }
    var isScanning by remember { mutableStateOf(false) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var statusMessage by remember {
        mutableStateOf(
            if (students.isNotEmpty()) {
                "Loaded saved session (${students.size} student(s)). Tap SCAN to open the camera, then CAPTURE PAGE for each page."
            } else {
                "Tap SCAN to open the camera, place ONE HPRC page in view and tap CAPTURE PAGE. Pages of one student merge automatically."
            }
        )
    }
    var lastFrameProcessedAtMs by remember { mutableLongStateOf(0L) }
    val captureFlag = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var lastCapturedSignature by remember { mutableStateOf("") }
    var registerScanMode by remember { mutableStateOf(false) }
    var scanCategory by remember { mutableStateOf("All Categories") }
    var scanTerm by remember { mutableStateOf("All Terms") }
    var scanSubject by remember { mutableStateOf("") }

    fun importPortalStudents() {
        val wv = portalWebViewProvider()
        if (wv == null) {
            statusMessage = "Portal is not available. Open the student list page first."
            return
        }
        val js = """(function(){
          var out=[], seen={};
          var tables=Array.from(document.querySelectorAll('table'));
          tables.forEach(function(t){
            var rows=Array.from(t.querySelectorAll('tr'));
            rows.forEach(function(r){
              var cells=Array.from(r.querySelectorAll('td,th')).map(function(c){return (c.innerText||'').replace(/\s+/g,' ').trim();});
              if(cells.length<2) return;
              var joined=cells.join(' ').toLowerCase();
              if(/student|name|roll/.test(joined) && /name/.test(joined) && /roll/.test(joined)) return;
              var vals=cells.filter(Boolean);
              var roll=vals.find(function(v){return /^\d{1,4}$/.test(v);});
              var name=vals.find(function(v){return /[a-zA-Z\u0980-\u09FF]{2,}/.test(v) && !/^(male|female|student)$/i.test(v);});
              if(!roll || !name) return;
              var key=roll+'|'+name.toLowerCase(); if(seen[key]) return; seen[key]=1;
              out.push({roll:roll,name:name});
            });
          });
          return JSON.stringify(out);
        })();"""
        wv.evaluateJavascript(js) { raw ->
            try {
                val decoded = org.json.JSONTokener(raw ?: "null").nextValue()
                val arr = when (decoded) {
                    is JSONArray -> decoded
                    is String -> JSONArray(decoded)
                    else -> JSONArray()
                }
                if (arr.length() == 0) {
                    statusMessage = "No student rows detected. Open the portal page showing Roll and Student Name, then retry."
                    return@evaluateJavascript
                }
                val imported = ArrayList<HprcStudentScanRecord>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val roll = o.optString("roll").trim()
                    val name = o.optString("name").trim()
                    if (roll.isBlank() || name.isBlank()) continue
                    val existing = students.firstOrNull { it.rollNo == roll && it.studentName.equals(name, true) }
                    imported.add((existing ?: HprcStudentScanRecord()).copy(rollNo=roll, studentName=name))
                }
                if (imported.isNotEmpty()) {
                    val byKey = (students + imported).associateBy { it.rollNo + "|" + it.studentName.lowercase() }
                    students = byKey.values.toList().sortedWith(compareBy({ it.rollNo.toIntOrNull() ?: Int.MAX_VALUE }, { it.studentName }))
                    activeStudentId = imported.first().localId
                    statusMessage = "Imported ${imported.size} portal student(s). Select a student below before scanning."
                }
            } catch (e: Exception) {
                statusMessage = "Could not read portal student list: ${e.message ?: "unknown error"}"
            }
        }
    }

    // Fill dialog state
    var showFillDialog by remember { mutableStateOf(false) }
    var fillContext by remember { mutableStateOf<HprcPortalContext?>(null) }
    var fillPreviewRows by remember { mutableStateOf<List<HprcFillPreviewRow>>(emptyList()) }
    var fillPlanJson by remember { mutableStateOf("[]") }
    var isFillInspecting by remember { mutableStateOf(false) }
    var fillPaused by remember { mutableStateOf(false) }
    var fillRunning by remember { mutableStateOf(false) }
    var fillCompletedRows by remember { mutableStateOf(0) }
    var showExportDialog by remember { mutableStateOf(false) }

    // Manual edit dialog state
    var editingQueueItem by remember { mutableStateOf<HprcUncertainField?>(null) }
    var editingQueueValue by remember { mutableStateOf("") }
    var pendingParsed by remember { mutableStateOf<HprcParsedPageResult?>(null) }
    var pendingValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(students, reviewQueue, activeStudentId) {
        HprcSessionStore.saveSession(context, students, reviewQueue, activeStudentId)
    }

    fun startNewStudentSlot() {
        val newStudent = HprcStudentScanRecord(localId = UUID.randomUUID().toString())
        students = students + newStudent
        activeStudentId = newStudent.localId
        lastCapturedSignature = ""
        statusMessage = "Ready for Next Student (#${students.size}). Scan Page 1–5."
    }

    fun absorbParsedPage(parsed: HprcParsedPageResult) {
        if (!parsed.hasUsefulData) return
        if (parsed.pageSignature == lastCapturedSignature) return

        val existingList = students.toMutableList()
        var targetIdx = existingList.indexOfFirst { it.localId == activeStudentId }

        // Detect if OCR clearly found a DIFFERENT student already (different name/roll/code) -> create/switch student automatically
        if (targetIdx >= 0) {
            val cur = existingList[targetIdx]
            val differentCode = parsed.studentCode.isNotBlank() && cur.studentCode.isNotBlank() &&
                parsed.studentCode != cur.studentCode
            val differentRoll = parsed.rollNo.isNotBlank() && cur.rollNo.isNotBlank() &&
                parsed.rollNo != cur.rollNo
            val differentName = parsed.studentName.isNotBlank() && cur.studentName.isNotBlank() &&
                !namesLikelySame(parsed.studentName, cur.studentName)
            if (differentCode || (differentRoll && differentName)) {
                val matchIdx = existingList.indexOfFirst { st ->
                    (parsed.studentCode.isNotBlank() && st.studentCode == parsed.studentCode) ||
                        (parsed.rollNo.isNotBlank() && st.rollNo == parsed.rollNo && parsed.studentName.isNotBlank() && namesLikelySame(st.studentName, parsed.studentName))
                }
                if (matchIdx >= 0) {
                    targetIdx = matchIdx
                } else {
                    val nextSt = HprcStudentScanRecord(localId = UUID.randomUUID().toString())
                    existingList.add(nextSt)
                    targetIdx = existingList.lastIndex
                }
            }
        } else {
            val identityMatch = existingList.indexOfFirst { st ->
                (parsed.studentCode.isNotBlank() && st.studentCode == parsed.studentCode) ||
                    (parsed.rollNo.isNotBlank() && st.rollNo == parsed.rollNo &&
                        (parsed.studentName.isBlank() || namesLikelySame(st.studentName, parsed.studentName)))
            }
            if (identityMatch >= 0) targetIdx = identityMatch
            else {
                val newSt = HprcStudentScanRecord(localId = UUID.randomUUID().toString())
                existingList.add(newSt)
                targetIdx = existingList.lastIndex
            }
        }

        val current = existingList[targetIdx]
        if (current.rawPageSignatures.contains(parsed.pageSignature)) {
            lastCapturedSignature = parsed.pageSignature
            return
        }

        val updatedPages = if (parsed.detectedPageNumber != null && !current.scannedPages.contains(parsed.detectedPageNumber)) {
            current.scannedPages + parsed.detectedPageNumber
        } else {
            current.scannedPages
        }

        val conflictItems = mutableListOf<HprcUncertainField>()
        val mergedStudent = current.copy(
            studentName = current.studentName.ifBlank { parsed.studentName },
            rollNo = current.rollNo.ifBlank { parsed.rollNo },
            studentCode = current.studentCode.ifBlank { parsed.studentCode },
            className = current.className.ifBlank { parsed.className },
            section = current.section.ifBlank { parsed.section },
            academicYear = current.academicYear.ifBlank { parsed.academicYear },
            medium = current.medium.ifBlank { parsed.medium },
            scannedPages = updatedPages,
            formativeMarks = mergeScanMap(current.formativeMarks, parsed.formativeMarks, "Formative", conflictItems),
            summativeMarks = mergeScanMap(current.summativeMarks, parsed.summativeMarks, "Summative", conflictItems),
            lpcdResponses = mergeScanMap(current.lpcdResponses, parsed.lpcdResponses, "LPCD", conflictItems),
            bcoResponses = mergeScanMap(current.bcoResponses, parsed.bcoResponses, "BCO", conflictItems),
            dplsResponses = mergeScanMap(current.dplsResponses, parsed.dplsResponses, "DPLS", conflictItems),
            remarks = current.remarks.ifBlank { parsed.remarks },
            rawPageSignatures = current.rawPageSignatures + parsed.pageSignature
        )

        existingList[targetIdx] = mergedStudent
        students = existingList
        activeStudentId = mergedStudent.localId
        lastCapturedSignature = parsed.pageSignature

        if (parsed.uncertainFields.isNotEmpty() || conflictItems.isNotEmpty()) {
            val newQueueItems = (parsed.uncertainFields + conflictItems).map {
                it.copy(
                    studentLocalId = mergedStudent.localId,
                    studentLabel = mergedStudent.displayTitle
                )
            }
            val existingKeys = reviewQueue.map { "${it.studentLocalId}|${it.section}|${it.fieldKey}|${it.rawOcrText}" }.toSet()
            val deduped = newQueueItems.filterNot {
                existingKeys.contains("${it.studentLocalId}|${it.section}|${it.fieldKey}|${it.rawOcrText}")
            }
            if (deduped.isNotEmpty()) {
                reviewQueue = reviewQueue + deduped
            }
        }

        val secSummary = parsed.detectedSections.joinToString(", ").ifBlank { "Student Info" }
        statusMessage = "Captured [$secSummary] for ${mergedStudent.displayTitle} (Total fields: " +
            "${mergedStudent.summativeMarks.size + mergedStudent.formativeMarks.size + mergedStudent.lpcdResponses.size + mergedStudent.bcoResponses.size + mergedStudent.dplsResponses.size})"
    }

    fun handleCapture(parsed: HprcParsedPageResult?) {
        when {
            parsed == null ->
                statusMessage = "Could not read this photo. Hold steady and tap CAPTURE PAGE again."
            !parsed.hasUsefulData ->
                statusMessage = "Nothing readable found in this photo. Fill the frame with one page, keep it flat and well lit, then capture again."
            parsed.pageSignature == lastCapturedSignature ->
                statusMessage = "This page was already saved. Move to the next page and capture again."
            else -> {
                val filtered = if (registerScanMode || scanCategory == "All Categories") parsed else {
                    val termKey = when (scanTerm) { "Term I", "1st Phase" -> "T1"; "Term II", "2nd Phase" -> "T2"; "Term III", "3rd Phase" -> "T3"; else -> "" }
                    fun keep(map: Map<String, String>): Map<String, String> = map.filter { (key, _) ->
                        val subjectOk = scanSubject.isBlank() || key.substringBefore("|").contains(scanSubject, true)
                        val termOk = when {
                            termKey.isBlank() || scanCategory == "DPLS" -> true
                            scanCategory == "Formative" -> key.endsWith("|$termKey") || key.substringAfter("|").startsWith("F${termKey.removePrefix("T")}")
                            else -> key.endsWith("|$termKey")
                        }
                        subjectOk && termOk
                    }
                    parsed.copy(
                        formativeMarks = if (scanCategory == "Formative") keep(parsed.formativeMarks) else emptyMap(),
                        summativeMarks = if (scanCategory == "Summative") keep(parsed.summativeMarks) else emptyMap(),
                        lpcdResponses = if (scanCategory == "LPCD") keep(parsed.lpcdResponses) else emptyMap(),
                        bcoResponses = if (scanCategory == "BCO") keep(parsed.bcoResponses) else emptyMap(),
                        dplsResponses = if (scanCategory == "DPLS") keep(parsed.dplsResponses) else emptyMap(),
                        detectedSections = parsed.detectedSections.intersect(setOf(scanCategory))
                    )
                }
                val values = linkedMapOf<String, String>()
                values["meta|Student Name"] = filtered.studentName
                values["meta|Roll No"] = filtered.rollNo
                values["meta|Student Code"] = filtered.studentCode
                values["meta|Class"] = filtered.className
                values["meta|Section"] = filtered.section
                values["meta|Academic Year"] = filtered.academicYear
                values["meta|Medium"] = filtered.medium
                filtered.formativeMarks.forEach { (k, v) -> values["Formative|$k"] = v }
                filtered.summativeMarks.forEach { (k, v) -> values["Summative|$k"] = v }
                filtered.lpcdResponses.forEach { (k, v) -> values["LPCD|$k"] = v }
                filtered.bcoResponses.forEach { (k, v) -> values["BCO|$k"] = v }
                filtered.dplsResponses.forEach { (k, v) -> values["DPLS|$k"] = v }
                pendingValues = values
                pendingParsed = filtered
                statusMessage = "OCR found ${values.size} field(s). Review and correct every value before saving."
            }
        }
    }

    fun inspectPortalAndPrepareFill() {
        val wv = portalWebViewProvider()
        if (wv == null) {
            statusMessage = "Open Portal page with marks-entry table first before tapping FILL."
            return
        }
        if (students.isEmpty()) {
            statusMessage = "Scan at least one HPRC card before using FILL."
            return
        }
        isFillInspecting = true
        wv.evaluateJavascript(PortalHrpcDomScripts.inspectHprcFillContextJs()) { raw ->
            isFillInspecting = false
            val decoded = runCatching {
                if (raw != null && raw.startsWith("\"")) JSONArray("[$raw]").getString(0) else raw.orEmpty()
            }.getOrDefault("{}")
            val obj = runCatching { JSONObject(decoded) }.getOrNull()
            if (obj == null || !obj.optBoolean("ok", false)) {
                statusMessage = "Could not inspect Portal marks table."
                return@evaluateJavascript
            }
            val ctx = HprcPortalContext(
                detected = obj.optBoolean("detected", false),
                category = obj.optString("category", "Summative"),
                academicYear = obj.optString("academicYear", ""),
                medium = obj.optString("medium", ""),
                className = obj.optString("className", ""),
                section = obj.optString("section", ""),
                subject = obj.optString("subject", ""),
                term = obj.optString("term", ""),
                portalUrl = obj.optString("portalUrl", ""),
                writableRowCount = obj.optInt("writableRowCount", 0)
            )
            fillContext = ctx

            val portalRowsArr = obj.optJSONArray("rows") ?: JSONArray()
            val previewList = mutableListOf<HprcFillPreviewRow>()
            val planArr = JSONArray()

            for (i in 0 until portalRowsArr.length()) {
                val rObj = portalRowsArr.optJSONObject(i) ?: continue
                val rowIdx = rObj.optInt("rowIndex", i)
                val pName = rObj.optString("studentName", "")
                val pRoll = rObj.optString("roll", "")
                val pCode = rObj.optString("studentCode", "")
                val fieldsArr = rObj.optJSONArray("fields") ?: JSONArray()

                val matched = findBestStudentMatch(students, pCode, pRoll, pName)
                if (matched == null) continue

                val (studentRec, reason) = matched
                val writesArr = JSONArray()
                val writesMap = LinkedHashMap<String, String>()

                for (fi in 0 until fieldsArr.length()) {
                    val fObj = fieldsArr.optJSONObject(fi) ?: continue
                    val fieldIdx = fObj.optInt("fieldIdx", fi)
                    val label = fObj.optString("label", "Field ${fi + 1}")
                    val maxStr = fObj.optString("max", "").toDoubleOrNull()
                    val value = resolveValueForPortalField(
                        student = studentRec,
                        category = ctx.category,
                        pageSubject = ctx.subject,
                        pageTerm = ctx.term,
                        fieldLabel = label,
                        fieldIndex = fi
                    )
                    if (!value.isNullOrBlank()) {
                        val numVal = value.toDoubleOrNull()
                        if (maxStr != null && numVal != null && numVal > maxStr) {
                            continue
                        }
                        writesArr.put(JSONObject().put("fieldIdx", fieldIdx).put("value", value))
                        writesMap[label] = value
                    }
                }

                if (writesMap.isNotEmpty()) {
                    planArr.put(JSONObject().put("rowIndex", rowIdx).put("writes", writesArr))
                }

                previewList.add(
                    HprcFillPreviewRow(
                        studentLocalId = studentRec.localId,
                        scannedName = studentRec.studentName,
                        scannedRoll = studentRec.rollNo,
                        portalRowIndex = rowIdx,
                        portalStudentName = pName,
                        portalRoll = pRoll,
                        portalStudentCode = pCode,
                        matchReason = reason,
                        fieldsToFill = writesMap,
                        skippedReason = if (writesMap.isEmpty()) "No matching ${ctx.category} values scanned" else ""
                    )
                )
            }

            fillPreviewRows = previewList
            fillPlanJson = planArr.toString()
            showFillDialog = true
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(GT.pageBrush),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + Portal quick link
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (locale == AppLocale.BN) "HPRC স্ক্যান টুল" else "HPRC SCAN TOOL",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = GT.ink900
                    )
                    Text(
                        text = "Live continuous OCR scan → 6-sheet Excel & safe Portal fill",
                        fontSize = 11.sp,
                        color = GT.ink600
                    )
                }
                OutlinedButton(
                    onClick = onOpenPortal,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Portal", fontSize = 11.sp)
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importPortalStudents() }, modifier = Modifier.weight(1f)) {
                    Text("Import Students", fontSize = 11.sp)
                }
                OutlinedButton(onClick = {
                    registerScanMode = !registerScanMode
                    statusMessage = if (registerScanMode) "Register Scan mode: scan one complete register page; all detected sections will be merged into the selected student's row." else "Standard HPRC card scan mode selected."
                }, modifier = Modifier.weight(1f)) {
                    Text(if (registerScanMode) "Register Scan: ON" else "HPRC Register Scan", fontSize = 11.sp)
                }
            }
        }

        item {
            Surface(color = GT.card, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, GT.line), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("SCAN SETTINGS · Select before scanning", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("All Categories", "Formative", "Summative", "LPCD", "BCO", "DPLS").forEach { option ->
                            if (scanCategory == option) Button(onClick = { scanCategory = option }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) { Text(option, fontSize = 10.sp) }
                            else OutlinedButton(onClick = { scanCategory = option }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)) { Text(option, fontSize = 10.sp) }
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("All Terms", "Term I", "Term II", "Term III", "1st Phase", "2nd Phase", "3rd Phase").forEach { option ->
                            if (scanTerm == option) Button(onClick = { scanTerm = option }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp)) { Text(option, fontSize = 10.sp) }
                            else OutlinedButton(onClick = { scanTerm = option }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp)) { Text(option, fontSize = 10.sp) }
                        }
                    }
                    OutlinedTextField(value = scanSubject, onValueChange = { scanSubject = it }, label = { Text("Subject / Skill (blank = all)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(if (registerScanMode) "Register Scan reads the full page; category filters are bypassed." else "Only selected category / term / subject will be saved. OCR preview remains editable in the review queue.", fontSize = 10.sp, color = GT.ink600)
                }
            }
        }

        // Primary Action Bar: SCAN / STOP SCAN + FILL + NEXT STUDENT + EXPORT
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GT.card,
                border = BorderStroke(1.dp, GT.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!isScanning) {
                            Button(
                                onClick = {
                                    if (hasCameraPermission) {
                                        isScanning = true
                                        statusMessage = "Camera ready — place one ${if (registerScanMode) "complete HPRC Register page" else "HPRC page"} in view and tap CAPTURE PAGE."
                                    } else {
                                        onRequestCameraPermission { granted ->
                                            hasCameraPermission = granted
                                            if (granted) {
                                                isScanning = true
                                                statusMessage = "Camera ready — place one ${if (registerScanMode) "complete HPRC Register page" else "HPRC page"} in view and tap CAPTURE PAGE."
                                            } else {
                                                statusMessage = "Camera permission is required to scan HPRC cards."
                                            }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = accentGreen),
                                modifier = Modifier.weight(1.1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("SCAN", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            Button(
                                onClick = {
                                    isScanning = false
                                    statusMessage = "Scan paused. ${students.size} student(s) in session."
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626)),
                                modifier = Modifier.weight(1.1f),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("STOP SCAN", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Button(
                            enabled = !isFillInspecting && students.isNotEmpty(),
                            onClick = { inspectPortalAndPrepareFill() },
                            colors = ButtonDefaults.buttonColors(containerColor = accentPurple),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isFillInspecting) "..." else "FILL", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            enabled = students.isNotEmpty(),
                            onClick = { showExportDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = primaryBlue),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(".XLSX", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { startNewStudentSlot() },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Next Student", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            enabled = students.isNotEmpty(),
                            onClick = {
                                students = emptyList()
                                reviewQueue = emptyList()
                                activeStudentId = null
                                lastCapturedSignature = ""
                                statusMessage = "Started fresh HPRC scan session."
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Clear Session", fontSize = 11.sp, color = Color(0xFFDC2626))
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenIndividualScan,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (locale == AppLocale.BN) "ইন্ডিভিজুয়াল স্ক্যান (পোর্টালে সরাসরি ভরুন)" else "INDIVIDUAL SCAN (fill portal row directly)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Surface(
                        color = GT.soft,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusMessage,
                            fontSize = 11.sp,
                            color = GT.ink800,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        }

        // Review Queue Card (Uncertain OCR fields — never guessed)
        val unresolvedQueue = reviewQueue.filter { !it.resolved }
        if (unresolvedQueue.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Review Queue (${unresolvedQueue.size} uncertain item(s))",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF92400E)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        unresolvedQueue.take(6).forEach { q ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = GT.card,
                                border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${q.studentLabel} · ${q.section} (${q.fieldKey})",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = GT.ink900
                                        )
                                        Text(
                                            text = "OCR: ${q.rawOcrText}",
                                            fontSize = 10.sp,
                                            color = GT.ink500,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = q.reason,
                                            fontSize = 10.sp,
                                            color = Color(0xFFB45309)
                                        )
                                    }
                                    Row {
                                        IconButton(
                                            onClick = {
                                                editingQueueItem = q
                                                editingQueueValue = q.candidateValue
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Outlined.Edit, contentDescription = "Verify", tint = primaryBlue, modifier = Modifier.size(17.dp))
                                        }
                                        IconButton(
                                            onClick = {
                                                reviewQueue = reviewQueue.map {
                                                    if (it.id == q.id) it.copy(resolved = true) else it
                                                }
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Dismiss", tint = GT.ink400, modifier = Modifier.size(17.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth()) {
                Text("STUDENT SELECT (${students.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                if (students.isEmpty()) Text("Import portal students or add a student before scanning.", fontSize = 11.sp, color = GT.ink600)
                students.forEach { st ->
                    val selected = st.localId == activeStudentId
                    Surface(
                        color = if (selected) GT.soft else GT.card,
                        border = BorderStroke(1.dp, if (selected) primaryBlue else GT.line),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${st.rollNo} · ${st.studentName}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("Class ${st.className.ifBlank { "—" }} · ${st.section.ifBlank { "—" }}", fontSize = 10.sp, color = GT.ink600)
                            }
                            TextButton(onClick = { activeStudentId = st.localId; lastCapturedSignature = "" }) {
                                Text(if (selected) "Selected" else "Select", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }

        // Preview Mode Switcher (Student_Wise vs Original_Format)
        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GT.card,
                border = BorderStroke(1.dp, GT.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Scanned Records (${students.size})",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = GT.ink900
                        )
                        Text(
                            text = "7-Sheet Export Ready",
                            fontSize = 10.sp,
                            color = accentGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = previewMode == HprcPreviewMode.STUDENT_WISE,
                            onClick = { previewMode = HprcPreviewMode.STUDENT_WISE },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text("Student_Wise", fontSize = 12.sp)
                        }
                        SegmentedButton(
                            selected = previewMode == HprcPreviewMode.ORIGINAL_FORMAT,
                            onClick = { previewMode = HprcPreviewMode.ORIGINAL_FORMAT },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text("Original_Format", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (students.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = GT.card,
                    border = BorderStroke(1.dp, GT.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Outlined.TableChart, contentDescription = null, tint = GT.ink400, modifier = Modifier.size(34.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "No HPRC cards scanned yet.",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GT.ink700
                        )
                        Text(
                            text = "Tap SCAN above, then CAPTURE PAGE to photograph each Formative, Summative, LPCD & BCO page.",
                            fontSize = 11.sp,
                            color = GT.ink500
                        )
                    }
                }
            }
        } else if (previewMode == HprcPreviewMode.STUDENT_WISE) {
            items(students, key = { it.localId }) { st ->
                val isSelected = st.localId == activeStudentId
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = GT.card,
                    border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) primaryBlue else GT.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = st.displayTitle,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = primaryBlue
                                )
                                val metaLine = listOfNotNull(
                                    st.className.takeIf { it.isNotBlank() }?.let { "Class $it" },
                                    st.section.takeIf { it.isNotBlank() }?.let { "Sec $it" },
                                    st.studentCode.takeIf { it.isNotBlank() }?.let { "ID: $it" }
                                ).joinToString(" · ")
                                if (metaLine.isNotBlank()) {
                                    Text(metaLine, fontSize = 11.sp, color = GT.ink600)
                                }
                            }
                            Row {
                                TextButton(onClick = { activeStudentId = st.localId }) {
                                    Text(if (isSelected) "Active" else "Resume", fontSize = 11.sp)
                                }
                                IconButton(
                                    onClick = {
                                        students = students.filterNot { it.localId == st.localId }
                                        reviewQueue = reviewQueue.filterNot { it.studentLocalId == st.localId }
                                        if (activeStudentId == st.localId) activeStudentId = students.lastOrNull()?.localId
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = Color(0xFFDC2626), modifier = Modifier.size(17.dp))
                                }
                            }
                        }

                        if (st.summativeMarks.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Summative (${st.summativeMarks.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF047857))
                            Text(
                                text = st.summativeMarks.entries.joinToString("  |  ") { "${it.key}: ${it.value}" },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = GT.ink700
                            )
                        }
                        if (st.formativeMarks.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("Formative (${st.formativeMarks.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1D4ED8))
                            Text(
                                text = st.formativeMarks.entries.joinToString("  |  ") { "${it.key}: ${it.value}" },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = GT.ink700
                            )
                        }
                        if (st.lpcdResponses.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("LPCD (${st.lpcdResponses.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF6D28D9))
                            Text(
                                text = st.lpcdResponses.entries.joinToString("  |  ") { "${it.key}: ${it.value}" },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = GT.ink700
                            )
                        }
                        if (st.bcoResponses.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("BCO (${st.bcoResponses.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB45309))
                            Text(
                                text = st.bcoResponses.entries.joinToString("  |  ") { "${it.key}: ${it.value}" },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = GT.ink700
                            )
                        }
                        if (st.dplsResponses.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("DPLS (${st.dplsResponses.size}):", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F766E))
                            Text(
                                text = st.dplsResponses.entries.joinToString("  |  ") { "${it.key.substringBefore("|")}: ${it.value}" },
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = GT.ink700
                            )
                        }
                    }
                }
            }
        } else {
            // Original_Format preview table
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = GT.card,
                    border = BorderStroke(1.dp, GT.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val hScroll = rememberScrollState()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(hScroll)
                            .padding(10.dp)
                    ) {
                        Row(modifier = Modifier.background(primaryBlue)) {
                            HprcTableCell("ROLL", 56.dp, true)
                            HprcTableCell("STUDENT NAME", 140.dp, true)
                            HprcTableCell("SECTION", 84.dp, true)
                            HprcTableCell("SUBJECT / ITEM", 160.dp, true)
                            HprcTableCell("T1", 56.dp, true)
                            HprcTableCell("T2", 56.dp, true)
                            HprcTableCell("T3", 56.dp, true)
                            HprcTableCell("TOTAL", 64.dp, true)
                        }
                        students.forEach { st ->
                            val groupedItems = buildList {
                                val sumSubjs = st.summativeMarks.keys.map { it.substringBefore("|") }.distinct()
                                sumSubjs.forEach { s ->
                                    add(
                                        listOf(
                                            st.rollNo, st.studentName, "Summative", s,
                                            st.summativeMarks["$s|T1"].orEmpty(),
                                            st.summativeMarks["$s|T2"].orEmpty(),
                                            st.summativeMarks["$s|T3"].orEmpty(),
                                            st.summativeMarks["$s|TOTAL"].orEmpty()
                                        )
                                    )
                                }
                                val formItems = st.formativeMarks.keys.map { it.substringBefore("|") }.distinct()
                                formItems.forEach { f ->
                                    add(
                                        listOf(
                                            st.rollNo, st.studentName, "Formative", f,
                                            st.formativeMarks["$f|T1"].orEmpty(),
                                            st.formativeMarks["$f|T2"].orEmpty(),
                                            st.formativeMarks["$f|T3"].orEmpty(),
                                            ""
                                        )
                                    )
                                }
                                val lpcdItems = st.lpcdResponses.keys.map { it.substringBefore("|") }.distinct()
                                lpcdItems.forEach { l ->
                                    add(
                                        listOf(
                                            st.rollNo, st.studentName, "LPCD", l,
                                            st.lpcdResponses["$l|T1"].orEmpty(),
                                            st.lpcdResponses["$l|T2"].orEmpty(),
                                            st.lpcdResponses["$l|T3"].orEmpty(),
                                            ""
                                        )
                                    )
                                }
                                val bcoItems = st.bcoResponses.keys.map { it.substringBefore("|") }.distinct()
                                bcoItems.forEach { b ->
                                    add(
                                        listOf(
                                            st.rollNo, st.studentName, "BCO", b,
                                            st.bcoResponses["$b|T1"].orEmpty(),
                                            st.bcoResponses["$b|T2"].orEmpty(),
                                            st.bcoResponses["$b|T3"].orEmpty(),
                                            ""
                                        )
                                    )
                                }
                                val dplsItems = st.dplsResponses.keys.map { it.substringBefore("|") }.distinct()
                                dplsItems.forEach { skill ->
                                    add(listOf(st.rollNo, st.studentName, "DPLS", skill,
                                        st.dplsResponses["$skill|T1"].orEmpty(), "", "", ""))
                                }
                            }
                            groupedItems.forEach { row ->
                                HorizontalDivider(color = GT.line)
                                Row {
                                    HprcTableCell(row[0], 56.dp, false)
                                    HprcTableCell(row[1], 140.dp, false)
                                    HprcTableCell(row[2], 84.dp, false)
                                    HprcTableCell(row[3], 160.dp, false)
                                    HprcTableCell(row[4], 56.dp, false)
                                    HprcTableCell(row[5], 56.dp, false)
                                    HprcTableCell(row[6], 56.dp, false)
                                    HprcTableCell(row[7], 64.dp, false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isScanning && hasCameraPermission) {
        Dialog(
            onDismissRequest = { isScanning = false; statusMessage = "Camera closed. ${students.size} student(s) saved on this phone." },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
                Column(Modifier.fillMaxSize().padding(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(if (registerScanMode) "HPRC REGISTER SCAN" else "HPRC INDIVIDUAL PAGE SCAN", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("${students.firstOrNull { it.localId == activeStudentId }?.displayTitle ?: "Student not selected"} · ${scanCategory}", color = Color.LightGray, fontSize = 11.sp)
                        }
                        TextButton(onClick = { isScanning = false }) { Text("CLOSE", color = Color.White) }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp)) {
                        LiveCameraOcrView(
                            lifecycleOwner = lifecycleOwner,
                            activeStudentLocalId = activeStudentId ?: "pending",
                            activeStudentLabel = students.firstOrNull { it.localId == activeStudentId }?.displayTitle ?: "New Student",
                            registerScanMode = registerScanMode,
                            captureFlag = captureFlag,
                            onPageParsed = { parsed -> handleCapture(parsed) }
                        )
                    }
                    Button(onClick = { captureFlag.set(true); statusMessage = "Reading ${if (registerScanMode) "register" else "page"}…" }, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = accentGreen)) {
                        Icon(Icons.Outlined.CameraAlt, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("CAPTURE ${if (registerScanMode) "REGISTER PAGE" else "PAGE"}", fontWeight = FontWeight.Bold)
                    }
                    Text(statusMessage, color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
    }

    val reviewParsed = pendingParsed
    if (reviewParsed != null) {
        AlertDialog(
            onDismissRequest = { pendingParsed = null; pendingValues = emptyMap() },
            title = { Text("Review OCR Results · ${pendingValues.size} fields", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 540.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Check all detected student details and marks. Nothing is saved until you press Save Reviewed Data.", fontSize = 11.sp, color = GT.ink600)
                    pendingValues.entries.filter { it.key.startsWith("meta|") }.forEach { entry ->
                        OutlinedTextField(
                            value = entry.value,
                            onValueChange = { newValue -> pendingValues = pendingValues + (entry.key to newValue) },
                            label = { Text(entry.key.substringAfter("|")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    listOf("Formative", "Summative", "LPCD", "BCO", "DPLS").forEach { sectionName ->
                        val sectionEntries = pendingValues.entries.filter { it.key.startsWith("$sectionName|") }
                        if (sectionEntries.isNotEmpty()) {
                            Text("$sectionName (${sectionEntries.size})", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = GT.brand)
                            sectionEntries.forEach { entry ->
                                OutlinedTextField(
                                    value = entry.value,
                                    onValueChange = { newValue -> pendingValues = pendingValues + (entry.key to newValue) },
                                    label = { Text(entry.key.substringAfter("|")) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                    if (pendingValues.keys.none { it.substringBefore("|") in setOf("Formative", "Summative", "LPCD", "BCO", "DPLS") }) {
                        Text("No category marks were confidently detected. You can still save the student details or cancel and scan again.", fontSize = 11.sp, color = Color(0xFFB45309))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    fun sectionValues(name: String): Map<String, String> = pendingValues
                        .filterKeys { it.startsWith("$name|") }
                        .mapKeys { it.key.substringAfter("|") }
                    val edited = reviewParsed.copy(
                        studentName = pendingValues["meta|Student Name"].orEmpty().trim(),
                        rollNo = pendingValues["meta|Roll No"].orEmpty().trim(),
                        studentCode = pendingValues["meta|Student Code"].orEmpty().trim(),
                        className = pendingValues["meta|Class"].orEmpty().trim(),
                        section = pendingValues["meta|Section"].orEmpty().trim(),
                        academicYear = pendingValues["meta|Academic Year"].orEmpty().trim(),
                        medium = pendingValues["meta|Medium"].orEmpty().trim(),
                        formativeMarks = sectionValues("Formative"),
                        summativeMarks = sectionValues("Summative"),
                        lpcdResponses = sectionValues("LPCD"),
                        bcoResponses = sectionValues("BCO"),
                        dplsResponses = sectionValues("DPLS")
                    )
                    pendingParsed = null
                    pendingValues = emptyMap()
                    absorbParsedPage(edited)
                }) { Text("Save Reviewed Data") }
            },
            dismissButton = {
                TextButton(onClick = { pendingParsed = null; pendingValues = emptyMap() }) { Text("Cancel") }
            }
        )
    }

    // Review Queue Manual Verification Dialog
    val qEdit = editingQueueItem
    if (qEdit != null) {
        AlertDialog(
            onDismissRequest = { editingQueueItem = null },
            title = { Text("Verify OCR Field (${qEdit.section})", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${qEdit.studentLabel} · ${qEdit.fieldKey}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("Raw OCR: ${qEdit.rawOcrText}", fontSize = 11.sp, color = GT.ink600)
                    OutlinedTextField(
                        value = editingQueueValue,
                        onValueChange = { editingQueueValue = it },
                        label = { Text("Verified Mark / Grade") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanVal = editingQueueValue.trim()
                        if (cleanVal.isNotBlank()) {
                            students = students.map { st ->
                                if (st.localId != qEdit.studentLocalId) st
                                else when (qEdit.section.lowercase(Locale.US)) {
                                    "formative" -> st.copy(formativeMarks = st.formativeMarks + (qEdit.fieldKey to cleanVal))
                                    "lpcd" -> st.copy(lpcdResponses = st.lpcdResponses + (qEdit.fieldKey to cleanVal))
                                    "bco" -> st.copy(bcoResponses = st.bcoResponses + (qEdit.fieldKey to cleanVal))
                                    "dpls" -> st.copy(dplsResponses = st.dplsResponses + (qEdit.fieldKey to cleanVal))
                                    else -> st.copy(summativeMarks = st.summativeMarks + (qEdit.fieldKey to cleanVal))
                                }
                            }
                        }
                        reviewQueue = reviewQueue.map { if (it.id == qEdit.id) it.copy(resolved = true) else it }
                        editingQueueItem = null
                    }
                ) { Text("Save Value") }
            },
            dismissButton = {
                TextButton(onClick = { editingQueueItem = null }) { Text("Cancel") }
            }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Export HPRC Data") },
            text = { Text("Choose one combined Excel workbook, or a ZIP containing separate Excel workbooks for each scanned category." ) },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        showExportDialog = false
                        onCreateHprcExcel("HPRC_Combined_${System.currentTimeMillis() / 1000}.xlsx", students)
                    }, modifier = Modifier.fillMaxWidth()) { Text("COMBINED WORKBOOK (.XLSX)") }
                    OutlinedButton(onClick = {
                        showExportDialog = false
                        onCreateHprcSeparateZip("HPRC_Separate_${System.currentTimeMillis() / 1000}.zip", students)
                    }, modifier = Modifier.fillMaxWidth()) { Text("SEPARATE WORKBOOKS (.ZIP)") }
                }
            },
            dismissButton = { TextButton(onClick = { showExportDialog = false }) { Text("CANCEL") } }
        )
    }

    // Bottom-anchored Portal Fill panel. Filling is explicitly user-triggered and never submits the portal form.
    if (showFillDialog) {
        val ctx = fillContext
        val totalRows = fillPreviewRows.size
        val readyRows = fillPreviewRows.count { it.fieldsToFill.isNotEmpty() }
        val filledRows = fillCompletedRows.coerceAtMost(readyRows)
        val remainingRows = (readyRows - filledRows).coerceAtLeast(0)
        Dialog(
            onDismissRequest = { showFillDialog = false; fillPaused = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Surface(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = Color.White,
                    shadowElevation = 18.dp
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Box(Modifier.width(42.dp).height(4.dp).clip(RoundedCornerShape(4.dp)).background(GT.line).align(Alignment.CenterHorizontally))
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("HPRC PORTAL FILL", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
                                Text(when { fillPaused -> "Paused — Auto Fill is on hold"; fillRunning -> "Filling matched fields…"; filledRows > 0 -> "Fill completed — review the portal"; else -> "Review matched students before filling" }, fontSize = 10.sp, color = GT.ink600)
                            }
                            TextButton(onClick = { showFillDialog = false; fillPaused = false }) { Text("CLOSE") }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            HprcFillCountCard("TOTAL", totalRows.toString(), Modifier.weight(1f))
                            HprcFillCountCard("FILLED", filledRows.toString(), Modifier.weight(1f))
                            HprcFillCountCard("REMAINING", remainingRows.toString(), Modifier.weight(1f))
                        }
                        if (ctx != null) {
                            Text(
                                listOfNotNull(ctx.className.takeIf { it.isNotBlank() }?.let { "Class $it" }, ctx.subject.takeIf { it.isNotBlank() }, ctx.term.takeIf { it.isNotBlank() }, ctx.category.takeIf { it.isNotBlank() }).joinToString(" · "),
                                fontSize = 11.sp, color = GT.ink700, modifier = Modifier.padding(vertical = 7.dp)
                            )
                        }
                        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (fillPreviewRows.isEmpty()) {
                                Text("No matching writable student rows found. Open the correct marks-entry page first.", color = Color(0xFFDC2626), fontSize = 12.sp)
                            } else fillPreviewRows.forEach { pr ->
                                Surface(shape = RoundedCornerShape(8.dp), color = GT.soft, border = BorderStroke(1.dp, GT.line), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(8.dp)) {
                                        Text("Roll ${pr.portalRoll.ifBlank { pr.scannedRoll }} · ${pr.portalStudentName.ifBlank { pr.scannedName }}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        Text("${pr.matchReason} · ${if (pr.fieldsToFill.isNotEmpty()) "${pr.fieldsToFill.size} field(s) ready" else pr.skippedReason}", fontSize = 10.sp, color = if (pr.fieldsToFill.isNotEmpty()) accentGreen else Color(0xFFB45309))
                                        if (pr.fieldsToFill.isNotEmpty()) Text(pr.fieldsToFill.entries.joinToString("  •  ") { "${it.key}: ${it.value}" }, fontSize = 10.sp, color = GT.ink700)
                                    }
                                }
                            }
                        }
                        Text("Final Submit is never automatic. Check the portal after filling.", fontSize = 10.sp, color = Color(0xFF92400E), modifier = Modifier.padding(vertical = 7.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { if (!fillRunning && filledRows == 0) fillPaused = !fillPaused }, enabled = !fillRunning && filledRows == 0, modifier = Modifier.weight(1f)) {
                                Text(if (fillPaused) "RESUME" else "PAUSE")
                            }
                            Button(
                                enabled = readyRows > 0 && !fillPaused && !fillRunning && filledRows == 0,
                                onClick = {
                                    val wv = portalWebViewProvider()
                                    if (wv == null) {
                                        statusMessage = "Portal is not available. Reopen the portal and inspect again."
                                    } else {
                                        fillRunning = true
                                        fillPaused = false
                                        wv.evaluateJavascript(PortalHrpcDomScripts.applyHprcFillPlanJs(fillPlanJson)) { res ->
                                            val decoded = runCatching { if (res != null && res.startsWith("\"")) JSONArray("[$res]").getString(0) else res.orEmpty() }.getOrDefault("{}")
                                            val result = runCatching { JSONObject(decoded) }.getOrNull()
                                            val rows = result?.optInt("updatedRows", 0) ?: 0
                                            val fields = result?.optInt("filledFields", 0) ?: 0
                                            fillCompletedRows = rows
                                            fillRunning = false
                                            statusMessage = "Filled $fields field(s) in $rows row(s). Portal was NOT submitted; review it manually."
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1.5f),
                                colors = ButtonDefaults.buttonColors(containerColor = accentGreen)
                            ) { Text(if (filledRows > 0) "FILLED" else if (fillRunning) "FILLING…" else "AUTO FILL ($readyRows)") }
                        }
                    }
                }
            }
        }
    }

}


@Composable
private fun HprcFillCountCard(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(8.dp), color = GT.soft, border = BorderStroke(1.dp, GT.line)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = GT.ink900)
            Text(label, fontSize = 9.sp, color = GT.ink600)
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun LiveCameraOcrView(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    activeStudentLocalId: String,
    activeStudentLabel: String,
    registerScanMode: Boolean,
    captureFlag: java.util.concurrent.atomic.AtomicBoolean,
    onPageParsed: (HprcParsedPageResult?) -> Unit
) {
    val context = LocalContext.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            runCatching { recognizer.close() }
            runCatching { cameraExecutor.shutdown() }
        }
    }

    AndroidView(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(10.dp)),
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener(
                {
                    val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull() ?: return@addListener
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    // High-resolution frames: the default 640x480 is too blurry to read small marks reliably
                    val highRes = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(2560, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                        )
                        .build()
                    val analyzer = ImageAnalysis.Builder()
                        .setResolutionSelector(highRes)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { analysis ->
                            analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                // Only a deliberate tap on CAPTURE PAGE reads a frame; every other frame is dropped
                                if (!captureFlag.compareAndSet(true, false)) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val mediaImage = imageProxy.image
                                if (mediaImage == null) {
                                    imageProxy.close()
                                    mainExecutor.execute { onPageParsed(null) }
                                    return@setAnalyzer
                                }
                                val inputImg = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                recognizer.process(inputImg)
                                    .addOnSuccessListener(mainExecutor) { visionText ->
                                        val parsed = if (registerScanMode) {
                                            HprcRegisterOcrParser.parseMlKitText(visionText, activeStudentLocalId, activeStudentLabel)
                                        } else {
                                            HprcOcrParser.parseMlKitText(visionText, activeStudentLocalId, activeStudentLabel)
                                        }
                                        onPageParsed(parsed)
                                    }
                                    .addOnFailureListener(mainExecutor) {
                                        onPageParsed(null)
                                    }
                                    .addOnCompleteListener {
                                        imageProxy.close()
                                    }
                            }
                        }

                    runCatching {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analyzer
                        )
                    }
                },
                mainExecutor
            )
            previewView
        }
    )
}

@Composable
private fun HprcTableCell(text: String, width: androidx.compose.ui.unit.Dp, isHeader: Boolean) {
    Box(
        modifier = Modifier
            .width(width)
            .padding(horizontal = 5.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = text,
            fontSize = if (isHeader) 10.sp else 11.sp,
            fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
            color = if (isHeader) Color.White else GT.ink900,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun nameTokens(name: String): List<String> =
    name.lowercase(Locale.US)
        .replace(Regex("[^a-z ]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length >= 2 }

private fun editDistanceAtMostOne(a: String, b: String): Boolean {
    if (a == b) return true
    if (kotlin.math.abs(a.length - b.length) > 1) return false
    var i = 0
    var j = 0
    var edits = 0
    while (i < a.length && j < b.length) {
        if (a[i] == b[j]) {
            i++; j++
        } else {
            edits++
            if (edits > 1) return false
            when {
                a.length > b.length -> i++
                a.length < b.length -> j++
                else -> { i++; j++ }
            }
        }
    }
    edits += (a.length - i) + (b.length - j)
    return edits <= 1
}

private fun tokenSame(a: String, b: String): Boolean =
    a == b || (a.length >= 5 && b.length >= 5 && editDistanceAtMostOne(a, b))

/** Strict name comparison: word by word (order-free); one-letter OCR slips are tolerated on longer words only. */
private fun namesLikelySame(a: String, b: String): Boolean {
    val ta = nameTokens(a)
    val tb = nameTokens(b)
    if (ta.isEmpty() || tb.isEmpty()) return false
    val (shorter, longer) = if (ta.size <= tb.size) ta to tb else tb to ta
    val used = BooleanArray(longer.size)
    for (w in shorter) {
        val idx = longer.indices.firstOrNull { !used[it] && tokenSame(w, longer[it]) } ?: return false
        used[idx] = true
    }
    // A single short word (e.g. "Ali") must not match a longer name
    return shorter.size >= 2 || shorter.size == longer.size
}

private fun mergeScanMap(
    existing: Map<String, String>,
    incoming: Map<String, String>,
    section: String,
    conflicts: MutableList<HprcUncertainField>
): Map<String, String> {
    if (incoming.isEmpty()) return existing
    val out = LinkedHashMap(existing)
    for ((key, value) in incoming) {
        val old = out[key]
        if (old.isNullOrBlank()) {
            out[key] = value
        } else if (!old.equals(value, ignoreCase = true)) {
            // Keep the value already saved; let the teacher confirm which one is right
            conflicts.add(
                HprcUncertainField(
                    studentLocalId = "",
                    studentLabel = "",
                    section = section,
                    fieldKey = key,
                    rawOcrText = "OCR re-scan read: $value",
                    candidateValue = value,
                    reason = "Saved value is $old, a new scan read $value. Please confirm."
                )
            )
        }
    }
    return out
}

private fun findBestStudentMatch(
    students: List<HprcStudentScanRecord>,
    portalCode: String,
    portalRoll: String,
    portalName: String
): Pair<HprcStudentScanRecord, String>? {
    if (portalCode.isNotBlank()) {
        students.firstOrNull { it.studentCode.isNotBlank() && it.studentCode == portalCode }?.let {
            return it to "Exact Student Code ($portalCode)"
        }
    }
    if (portalRoll.isNotBlank() && portalName.isNotBlank()) {
        students.firstOrNull { it.rollNo == portalRoll && namesLikelySame(it.studentName, portalName) }?.let {
            return it to "Roll $portalRoll + Name"
        }
    }
    if (portalName.isNotBlank()) {
        val byName = students.filter { namesLikelySame(it.studentName, portalName) }
        // Only when exactly one scanned student fits, and the roll numbers do not contradict each other
        if (byName.size == 1) {
            val st = byName.first()
            if (portalRoll.isBlank() || st.rollNo.isBlank() || st.rollNo == portalRoll) {
                return st to "Name Match"
            }
        }
    }
    if (portalRoll.isNotBlank()) {
        // Roll alone is trusted only for a scanned card whose name could not be read
        val byRoll = students.filter { it.rollNo == portalRoll && it.studentName.isBlank() }
        if (byRoll.size == 1) return byRoll.first() to "Roll Match ($portalRoll, name unreadable)"
    }
    return null
}

private val SUBJECT_ALIASES: Map<String, List<String>> = mapOf(
    "mathematics" to listOf("math", "maths", "ganit"),
    "bengali" to listOf("bangla", "1stlanguage", "firstlanguage"),
    "english" to listOf("2ndlanguage", "secondlanguage"),
    "ourenvironment" to listOf("environment", "evs", "paribesh"),
    "healthphysicaled" to listOf("health", "physicaleducation"),
    "artworked" to listOf("art", "workeducation", "drawing")
)

private fun squash(text: String): String =
    text.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "")

/**
 * Picks a scanned value only when BOTH the subject/indicator and the term are identified with
 * certainty. If anything is ambiguous the field is left empty so no wrong mark is ever filled.
 */
private fun resolveValueForPortalField(
    student: HprcStudentScanRecord,
    category: String,
    pageSubject: String,
    pageTerm: String,
    fieldLabel: String,
    fieldIndex: Int
): String? {
    val map = when (category.lowercase(Locale.US)) {
        "formative" -> student.formativeMarks
        "lpcd" -> student.lpcdResponses
        "bco" -> student.bcoResponses
        else -> student.summativeMarks
    }
    if (map.isEmpty()) return null

    // 1) Which term does this portal column belong to? (column heading first, page term second)
    fun termOf(text: String): String? {
        val t = text.lowercase(Locale.US)
        return when {
            Regex("\\btotal\\b|\\bgrand\\b").containsMatchIn(t) -> "TOTAL"
            Regex("\\b1st\\b|\\bfirst\\b|term\\s*[-:]?\\s*(?:1|i)\\b|\\bt1\\b").containsMatchIn(t) -> "T1"
            Regex("\\b2nd\\b|\\bsecond\\b|term\\s*[-:]?\\s*(?:2|ii)\\b|\\bt2\\b").containsMatchIn(t) -> "T2"
            Regex("\\b3rd\\b|\\bthird\\b|term\\s*[-:]?\\s*(?:3|iii)\\b|\\bt3\\b").containsMatchIn(t) -> "T3"
            else -> null
        }
    }
    val wantedTerm = termOf(fieldLabel) ?: termOf(pageTerm) ?: return null

    // 2) Which subject / indicator? Longest name found in the page subject + column heading wins.
    val context = squash("$pageSubject $fieldLabel")
    if (context.isBlank()) return null
    val items = map.keys.map { it.substringBefore("|") }.distinct()
    val matchedItems = items.filter { item ->
        val sq = squash(item)
        sq.isNotBlank() && (context.contains(sq) ||
            (SUBJECT_ALIASES[sq] ?: emptyList()).any { alias -> context.contains(alias) })
    }
    if (matchedItems.isEmpty()) return null
    val bestItem = matchedItems.maxByOrNull { squash(it).length } ?: return null
    val sameLengthWinners = matchedItems.filter { squash(it).length == squash(bestItem).length }
    if (sameLengthWinners.size > 1) return null

    return map["$bestItem|$wantedTerm"]?.takeIf { it.isNotBlank() }
}
