package com.bspsms.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Size
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import com.google.mlkit.vision.text.Text as MlText

private enum class CellMode { MENU, KEYBOARD, TALK, SCAN }

private val COL_CLASS = 64.dp
private val COL_ROLL = 52.dp
private val COL_NAME = 168.dp
private val COL_CUSTOM = 100.dp
private val ROW_H = 44.dp

/**
 * "Excel Create": students (class, roll, name) are read from the portal into an editable sheet.
 * Add your own columns (e.g. Bangla) and fill any cell by Scan (camera), Talk (voice) or Keyboard.
 */
@Composable
fun ExcelCreateScreen(
    locale: AppLocale,
    portalWebViewProvider: () -> WebView?,
    onOpenPortal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun t(en: String, bn: String) = if (locale == AppLocale.BN) bn else en

    var sheet by remember { mutableStateOf(ExcelCreateStore.load(context)) }
    fun update(newSheet: CreateSheet) {
        sheet = newSheet
        ExcelCreateStore.save(context, newSheet)
    }

    var status by remember { mutableStateOf("") }
    var activeStudent by remember { mutableStateOf(-1) }
    var activeColumn by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf<CellMode?>(null) }
    var showAddColumn by remember { mutableStateOf(false) }
    var editColumn by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        if (uri != null) {
            val snapshot = sheet
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val os = context.contentResolver.openOutputStream(uri) ?: error("no stream")
                        os.use { CreateXlsxWriter.write(snapshot, it) }
                    }.isSuccess
                }
                status = if (ok) t("Excel file saved ✓", "এক্সেল ফাইল সেভ হয়েছে ✓")
                else t("Could not save the file.", "ফাইল সেভ করা যায়নি।")
            }
        }
    }

    fun fetchFromPortal() {
        val wv = portalWebViewProvider()
        if (wv == null) {
            status = t("Portal is not available.", "পোর্টাল পাওয়া যায়নি।")
            return
        }
        status = t("Reading students from the portal page…", "পোর্টাল পাতা থেকে ছাত্র পড়া হচ্ছে…")
        wv.evaluateJavascript(ExcelCreateJs.extractStudentsJs()) { raw ->
            try {
                val o = JSONObject(JSONArray("[$raw]").getString(0))
                if (!o.optBoolean("ok")) {
                    status = o.optString("error", t("No students found.", "কোনো ছাত্র পাওয়া যায়নি।"))
                    return@evaluateJavascript
                }
                val cls = o.optString("cls")
                val sec = o.optString("section")
                val label = if (cls.isNotBlank() && sec.isNotBlank()) "$cls-$sec" else cls
                val arr = o.optJSONArray("students") ?: JSONArray()
                val list = ArrayList<CreateStudent>()
                for (i in 0 until arr.length()) {
                    val so = arr.getJSONObject(i)
                    list.add(CreateStudent(label, so.optString("roll"), so.optString("name")))
                }
                val wasEmpty = sheet.students.isEmpty()
                val (merged, added) = sheet.mergeStudents(list)
                val titled = if (wasEmpty && label.isNotBlank()) merged.copy(title = "Class $label") else merged
                update(titled)
                status = t(
                    "Added $added students (total ${titled.students.size}).",
                    "$added জন ছাত্র যোগ হয়েছে (মোট ${titled.students.size})।"
                )
            } catch (e: Exception) {
                status = t("Could not read the portal page.", "পোর্টাল পাতা পড়া যায়নি।")
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(10.dp)
    ) {
        Text(
            text = sheet.title,
            color = GT.ink900,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = t(
                "${sheet.students.size} students · ${sheet.columns.size} columns · saved automatically",
                "${sheet.students.size} জন ছাত্র · ${sheet.columns.size} কলাম · নিজে থেকে সেভ হয়"
            ),
            color = GT.ink500,
            fontSize = 11.sp
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { fetchFromPortal() },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = GT.brand)
            ) { Text(t("Get students from portal", "পোর্টাল থেকে ছাত্র আনুন"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            Button(
                onClick = { showAddColumn = true },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
            ) { Text(t("+ Column", "+ কলাম"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            Button(
                onClick = {
                    if (sheet.students.isEmpty()) {
                        status = t("Add students first.", "আগে ছাত্র যোগ করুন।")
                    } else {
                        exportLauncher.launch("${sheet.title.replace(Regex("[^A-Za-z0-9_-]+"), "_")}.xlsx")
                    }
                },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB))
            ) { Text(t("Export .xlsx", "এক্সেল সেভ"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            OutlinedButton(
                onClick = onOpenPortal,
                shape = RoundedCornerShape(50)
            ) { Text(t("Show portal", "পোর্টাল দেখুন"), fontSize = 12.sp, color = GT.ink800) }
            OutlinedButton(
                onClick = { confirmClear = true },
                shape = RoundedCornerShape(50)
            ) { Text(t("Clear", "মুছুন"), fontSize = 12.sp, color = Color(0xFFDC2626)) }
        }

        if (status.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = status, color = GT.ink700, fontSize = 12.sp)
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (sheet.students.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(GT.card)
                    .border(1.dp, GT.line, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Text(
                    text = t("How it works", "কীভাবে কাজ করে"),
                    color = GT.brand,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = t(
                        "1. Open the student list page of a class in the portal.\n2. Tap \"Get students from portal\" (class, roll and name are collected).\n3. Tap \"+ Column\" (for example Bangla).\n4. Tap any cell in that column and choose Scan, Talk or Keyboard.",
                        "১. পোর্টালে ক্লাসের ছাত্র-তালিকার পাতা খুলুন।\n২. \"পোর্টাল থেকে ছাত্র আনুন\" চাপুন (ক্লাস, রোল ও নাম আসবে)।\n৩. \"+ কলাম\" চাপুন (যেমন Bangla)।\n৪. ওই কলামের যেকোনো ঘরে চাপ দিয়ে Scan, Talk বা Keyboard বাছুন।"
                    ),
                    color = GT.ink700,
                    fontSize = 12.sp
                )
            }
        } else {
            val hScroll = rememberScrollState()
            val totalWidth: Dp = COL_CLASS + COL_ROLL + COL_NAME + COL_CUSTOM * sheet.columns.size
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, GT.line, RoundedCornerShape(12.dp))
                    .horizontalScroll(hScroll)
            ) {
                Column(modifier = Modifier.width(totalWidth).fillMaxHeight()) {
                    Row {
                        TableCell("Class", COL_CLASS, header = true)
                        TableCell("Roll", COL_ROLL, header = true)
                        TableCell("Name", COL_NAME, header = true)
                        sheet.columns.forEach { col ->
                            TableCell(col, COL_CUSTOM, header = true, onClick = { editColumn = col })
                        }
                    }
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        itemsIndexed(sheet.students) { index, s ->
                            Row {
                                TableCell(s.cls, COL_CLASS)
                                TableCell(s.roll, COL_ROLL, bold = true)
                                TableCell(s.name, COL_NAME)
                                sheet.columns.forEach { col ->
                                    val v = s.values[col].orEmpty()
                                    TableCell(
                                        text = v.ifEmpty { "·" },
                                        width = COL_CUSTOM,
                                        dim = v.isEmpty(),
                                        highlight = index == activeStudent && col == activeColumn,
                                        onClick = {
                                            activeStudent = index
                                            activeColumn = col
                                            mode = CellMode.MENU
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- dialogs

    if (showAddColumn) {
        var colName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddColumn = false },
            title = { Text(t("Add column", "কলাম যোগ করুন")) },
            text = {
                Column {
                    OutlinedTextField(
                        value = colName,
                        onValueChange = { colName = it },
                        singleLine = true,
                        label = { Text(t("Column name (e.g. Bangla)", "কলামের নাম (যেমন Bangla)")) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Bangla", "English", "Math", "EVS", "Art", "Health", "Total").forEach { s ->
                            OutlinedButton(onClick = { colName = s }, shape = RoundedCornerShape(50)) {
                                Text(s, fontSize = 12.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = colName.isNotBlank(),
                    onClick = {
                        update(sheet.withColumn(colName))
                        showAddColumn = false
                        status = t("Column \"${colName.trim()}\" added. Tap a cell to fill it.", "কলাম \"${colName.trim()}\" যোগ হয়েছে। ঘরে চাপ দিয়ে ভরুন।")
                    }
                ) { Text(t("Add", "যোগ করুন")) }
            },
            dismissButton = { TextButton(onClick = { showAddColumn = false }) { Text(t("Cancel", "বাতিল")) } }
        )
    }

    editColumn?.let { oldName ->
        var newName by remember(oldName) { mutableStateOf(oldName) }
        AlertDialog(
            onDismissRequest = { editColumn = null },
            title = { Text(t("Edit column", "কলাম এডিট")) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text(t("Column name", "কলামের নাম")) }
                )
            },
            confirmButton = {
                Button(onClick = {
                    update(sheet.renameColumn(oldName, newName))
                    editColumn = null
                }) { Text(t("Save", "সেভ")) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        update(sheet.removeColumn(oldName))
                        editColumn = null
                    }) { Text(t("Delete", "মুছুন"), color = Color(0xFFDC2626)) }
                    TextButton(onClick = { editColumn = null }) { Text(t("Cancel", "বাতিল")) }
                }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(t("Clear the sheet?", "শিট মুছবেন?")) },
            text = { Text(t("All students, columns and typed values will be removed.", "সব ছাত্র, কলাম ও লেখা নম্বর মুছে যাবে।")) },
            confirmButton = {
                Button(
                    onClick = {
                        update(CreateSheet())
                        activeStudent = -1
                        activeColumn = ""
                        status = ""
                        confirmClear = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) { Text(t("Clear", "মুছুন")) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(t("Cancel", "বাতিল")) } }
        )
    }

    val cellStudent = sheet.students.getOrNull(activeStudent)
    val cellTitle = if (cellStudent != null) "${t("Roll", "রোল")} ${cellStudent.roll} · ${cellStudent.name}" else ""
    val cellValue = if (cellStudent != null) cellStudent.values[activeColumn].orEmpty() else ""

    when (mode) {
        CellMode.MENU -> if (cellStudent != null) {
            AlertDialog(
                onDismissRequest = { mode = null },
                title = { Text(cellTitle, fontSize = 16.sp) },
                text = {
                    Column {
                        Text(
                            text = "$activeColumn = ${cellValue.ifEmpty { "—" }}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = { mode = CellMode.SCAN },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFBE185D))
                        ) { Text(t("📷  Scan (handwritten number)", "📷  স্ক্যান (হাতে লেখা নম্বর)")) }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { mode = CellMode.TALK },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0E7490))
                        ) { Text(t("🎤  Talk (say the number)", "🎤  টক (মুখে বলুন)")) }
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { mode = CellMode.KEYBOARD },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4338CA))
                        ) { Text(t("⌨  Keyboard (type)", "⌨  কিবোর্ড (টাইপ করুন)")) }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { mode = null }) { Text(t("Cancel", "বাতিল")) } }
            )
        } else {
            mode = null
        }

        CellMode.KEYBOARD -> if (cellStudent != null) {
            var typed by remember(activeStudent, activeColumn) { mutableStateOf(cellValue) }
            AlertDialog(
                onDismissRequest = { mode = null },
                title = { Text("$cellTitle\n$activeColumn", fontSize = 15.sp) },
                text = {
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        label = { Text(t("Value", "মান")) }
                    )
                },
                confirmButton = {
                    Row {
                        TextButton(onClick = {
                            update(sheet.setValue(activeStudent, activeColumn, CreateNumbers.cleanValue(typed)))
                            mode = null
                        }) { Text(t("Save", "সেভ")) }
                        Button(onClick = {
                            update(sheet.setValue(activeStudent, activeColumn, CreateNumbers.cleanValue(typed)))
                            if (activeStudent + 1 < sheet.students.size) {
                                activeStudent += 1
                                mode = CellMode.KEYBOARD
                            } else {
                                mode = null
                            }
                        }) { Text(t("Save & next", "সেভ ও পরেরজন")) }
                    }
                },
                dismissButton = { TextButton(onClick = { mode = null }) { Text(t("Cancel", "বাতিল")) } }
            )
        } else {
            mode = null
        }

        CellMode.SCAN -> if (cellStudent != null) {
            ScanNumberDialog(
                locale = locale,
                title = "$cellTitle · $activeColumn",
                onUse = { value ->
                    update(sheet.setValue(activeStudent, activeColumn, CreateNumbers.cleanValue(value)))
                    mode = null
                },
                onDismiss = { mode = null }
            )
        } else {
            mode = null
        }

        CellMode.TALK -> if (cellStudent != null) {
            TalkDialog(
                locale = locale,
                sheet = sheet,
                activeStudent = activeStudent,
                activeColumn = activeColumn,
                onApply = { idx, col, value, usedActiveCell ->
                    update(sheet.setValue(idx, col, value))
                    if (usedActiveCell && idx + 1 < sheet.students.size) activeStudent = idx + 1
                },
                onDismiss = { mode = null }
            )
        } else {
            mode = null
        }

        null -> Unit
    }
}

@Composable
private fun TableCell(
    text: String,
    width: Dp,
    header: Boolean = false,
    bold: Boolean = false,
    dim: Boolean = false,
    highlight: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .width(width)
            .height(ROW_H)
            .border(0.5.dp, GT.line)
            .background(
                when {
                    header -> GT.selectedBg
                    highlight -> GT.selectedBg
                    else -> Color.Transparent
                }
            )
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (header || bold) FontWeight.Bold else FontWeight.Normal,
            color = if (dim) GT.ink400 else if (header) GT.brand else GT.ink900,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ------------------------------------------------------------------ Talk (voice)

@Composable
private fun TalkDialog(
    locale: AppLocale,
    sheet: CreateSheet,
    activeStudent: Int,
    activeColumn: String,
    onApply: (studentIndex: Int, column: String, value: String, usedActiveCell: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    fun t(en: String, bn: String) = if (locale == AppLocale.BN) bn else en

    var lang by remember { mutableStateOf("bn-IN") }
    var heard by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var listening by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }

    val sheetNow by rememberUpdatedState(sheet)
    val activeStudentNow by rememberUpdatedState(activeStudent)
    val activeColumnNow by rememberUpdatedState(activeColumn)
    val onApplyNow by rememberUpdatedState(onApply)

    var hasMic by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMic = granted
    }
    LaunchedEffect(Unit) {
        if (!hasMic) micLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    DisposableEffect(hasMic, lang) {
        if (!hasMic) {
            problem = t("Microphone permission is needed.", "মাইক্রোফোনের অনুমতি দরকার।")
            onDispose { }
        } else if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            problem = t("Voice recognition is not available on this phone.", "এই ফোনে ভয়েস রিকগনিশন নেই।")
            onDispose { }
        } else {
            problem = ""
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            val handler = Handler(Looper.getMainLooper())
            var stopped = false

            fun handleSpoken(alternatives: List<String>) {
                val current = sheetNow
                for (alt in alternatives) {
                    val cmd = CreateVoiceParser.parse(alt, current.columns)
                    if (cmd.value == null) continue
                    val usedActive = cmd.roll == null
                    val idx = if (cmd.roll != null) current.findStudentByRoll(cmd.roll) else activeStudentNow
                    heard = alt
                    if (cmd.roll != null && idx < 0) {
                        result = t("Roll ${cmd.roll} not found in this sheet.", "রোল ${cmd.roll} এই শিটে নেই।")
                        return
                    }
                    if (idx < 0 || idx >= current.students.size) {
                        result = t("Select a student first.", "আগে একটি ছাত্র বাছুন।")
                        return
                    }
                    val col = cmd.column ?: activeColumnNow
                    if (col.isBlank() || col !in current.columns) {
                        result = t("Which column? Say the column name.", "কোন কলাম? কলামের নাম বলুন।")
                        return
                    }
                    onApplyNow(idx, col, cmd.value, usedActive)
                    result = t(
                        "Roll ${current.students[idx].roll} · $col = ${cmd.value} ✓",
                        "রোল ${current.students[idx].roll} · $col = ${cmd.value} ✓"
                    )
                    return
                }
                heard = alternatives.firstOrNull().orEmpty()
                result = t("Could not find a number. Try again.", "নম্বর বোঝা যায়নি। আবার বলুন।")
            }

            fun listen() {
                if (stopped) return
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                }
                listening = true
                runCatching { recognizer.startListening(intent) }
            }

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
                    if (list.isNotEmpty()) handleSpoken(list)
                    listening = false
                    if (!stopped) handler.postDelayed({ listen() }, 350)
                }

                override fun onError(error: Int) {
                    listening = false
                    when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            problem = t("Microphone permission is needed.", "মাইক্রোফোনের অনুমতি দরকার।")
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER -> {
                            problem = t(
                                "Voice recognition needs internet (or an offline language pack).",
                                "ভয়েস রিকগনিশনের জন্য ইন্টারনেট (বা অফলাইন ভাষা প্যাক) লাগবে।"
                            )
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            if (!stopped) handler.postDelayed({ listen() }, 300)
                        }
                        else -> {
                            if (!stopped) handler.postDelayed({ listen() }, 900)
                        }
                    }
                }
            })
            listen()
            onDispose {
                stopped = true
                handler.removeCallbacksAndMessages(null)
                runCatching { recognizer.cancel() }
                runCatching { recognizer.destroy() }
            }
        }
    }

    val target = sheet.students.getOrNull(activeStudent)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("Talk", "টক"), fontSize = 16.sp) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("bn-IN" to "বাংলা", "en-IN" to "English").forEach { (code, label) ->
                        if (lang == code) {
                            Button(onClick = { }, shape = RoundedCornerShape(50)) { Text(label, fontSize = 12.sp) }
                        } else {
                            OutlinedButton(onClick = { lang = code; heard = ""; result = "" }, shape = RoundedCornerShape(50)) {
                                Text(label, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (listening) t("🎤 Listening… speak now", "🎤 শুনছি… বলুন") else t("…", "…"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                if (target != null) {
                    Text(
                        text = t(
                            "Selected: Roll ${target.roll} · ${target.name} · $activeColumn",
                            "সিলেক্ট: রোল ${target.roll} · ${target.name} · $activeColumn"
                        ),
                        fontSize = 12.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = t(
                        "Say:  \"roll 18, atharo, Bangla te 20\"  — or just a number (\"20\") to fill the selected cell; it then moves to the next student.",
                        "বলুন:  \"রোল ১৮, আঠারো, বাংলা তে ২০\"  — অথবা শুধু নম্বর (\"২০\") বললে সিলেক্ট করা ঘরে বসবে, তারপর পরের ছাত্রে যাবে।"
                    ),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Start
                )
                if (heard.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(t("Heard: $heard", "শুনেছি: $heard"), fontSize = 12.sp)
                }
                if (result.isNotBlank()) {
                    Text(result, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                if (problem.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(problem, fontSize = 12.sp, color = Color(0xFFDC2626))
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text(t("Stop", "বন্ধ")) }
        }
    )
}

// ------------------------------------------------------------------ Scan (camera OCR)

@Composable
private fun ScanNumberDialog(
    locale: AppLocale,
    title: String,
    onUse: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    fun t(en: String, bn: String) = if (locale == AppLocale.BN) bn else en

    var hasCam by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCam = granted
    }
    LaunchedEffect(Unit) {
        if (!hasCam) camLauncher.launch(Manifest.permission.CAMERA)
    }

    val captureFlag = remember { AtomicBoolean(false) }
    var number by remember { mutableStateOf("") }
    var info by remember {
        mutableStateOf(t("Point the camera at the number, then press SCAN.", "ক্যামেরা নম্বরের দিকে ধরে SCAN চাপুন।"))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 15.sp) },
        text = {
            Column {
                if (hasCam) {
                    CreateScanCameraView(captureFlag) { mlText ->
                        if (mlText == null) {
                            info = t("Could not read. Try again.", "পড়া যায়নি। আবার চেষ্টা করুন।")
                        } else {
                            val n = CreateNumbers.numberFromOcr(mlText.text)
                            if (n != null) {
                                number = n
                                info = t("Detected — check and press USE.", "পাওয়া গেছে — দেখে নিয়ে USE চাপুন।")
                            } else {
                                info = t("No number found. Move closer and try again.", "নম্বর পাওয়া যায়নি। কাছে এনে আবার চেষ্টা করুন।")
                            }
                        }
                    }
                } else {
                    Text(t("Camera permission is needed.", "ক্যামেরার অনুমতি দরকার।"), color = Color(0xFFDC2626))
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        info = t("Reading…", "পড়া হচ্ছে…")
                        captureFlag.set(true)
                    },
                    enabled = hasCam,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("SCAN", fontWeight = FontWeight.Bold) }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = CreateNumbers.cleanValue(it) },
                    singleLine = true,
                    label = { Text(t("Number (you can correct it)", "নম্বর (ঠিক করতে পারেন)")) }
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(info, fontSize = 12.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = t(
                        "Tip: English digits are read best. Bengali handwriting may be misread — always check the number.",
                        "টিপ: ইংরেজি সংখ্যা সবচেয়ে ভালো পড়া যায়। বাংলা হাতের লেখা ভুল পড়তে পারে — নম্বর দেখে নিন।"
                    ),
                    fontSize = 10.sp
                )
            }
        },
        confirmButton = {
            Button(enabled = number.isNotBlank(), onClick = { onUse(number) }) { Text("USE") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("Cancel", "বাতিল")) } }
    )
}

/** Small camera preview. One frame is read each time [captureFlag] is set; nothing is saved. */
@OptIn(ExperimentalGetImage::class)
@Composable
private fun CreateScanCameraView(
    captureFlag: AtomicBoolean,
    onText: (MlText?) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnText by rememberUpdatedState(onText)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            executor.shutdown()
        }
    }

    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(12.dp)),
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val highRes = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    )
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(highRes)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { imageProxy ->
                    if (!captureFlag.compareAndSet(true, false)) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val mediaImage = imageProxy.image
                    if (mediaImage == null) {
                        imageProxy.close()
                        mainExecutor.execute { latestOnText(null) }
                        return@setAnalyzer
                    }
                    val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                    recognizer.process(input)
                        .addOnSuccessListener(mainExecutor) { visionText -> latestOnText(visionText) }
                        .addOnFailureListener(mainExecutor) { latestOnText(null) }
                        .addOnCompleteListener { imageProxy.close() }
                }
                runCatching {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }
            }, ContextCompat.getMainExecutor(ctx))
            previewView
        }
    )
}
