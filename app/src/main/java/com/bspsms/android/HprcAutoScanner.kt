package com.bspsms.android

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean

private val Amber = Color(0xFFF59E0B)
private val Red = Color(0xFFEF4444)

/** Cuts away the table-less background so the AI gets more handwriting detail from the same upload size. */
private fun cropToContent(src: Bitmap, text: com.google.mlkit.vision.text.Text): Bitmap {
    var l = Int.MAX_VALUE
    var t = Int.MAX_VALUE
    var r = 0
    var b = 0
    for (blk in text.textBlocks) {
        val bb = blk.boundingBox ?: continue
        l = minOf(l, bb.left); t = minOf(t, bb.top); r = maxOf(r, bb.right); b = maxOf(b, bb.bottom)
    }
    if (r <= l || b <= t) return src
    val mx = ((r - l) * 0.04f).toInt() + 8
    val my = ((b - t) * 0.04f).toInt() + 8
    val x0 = (l - mx).coerceIn(0, src.width - 1)
    val y0 = (t - my).coerceIn(0, src.height - 1)
    val x1 = (r + mx).coerceIn(x0 + 1, src.width)
    val y1 = (b + my).coerceIn(y0 + 1, src.height)
    if ((x1 - x0) > src.width * 0.95f && (y1 - y0) > src.height * 0.95f) return src
    return runCatching { Bitmap.createBitmap(src, x0, y0, x1 - x0, y1 - y0) }.getOrDefault(src)
}

private fun autoError(cat: HCat, cls: String, row: HRow?, col: HCol?, rk: String, ck: String, v: String): String? {
    if (v.isBlank()) return null
    if (cat.isNumeric) {
        if (v.equals("AB", true)) return null
        val n = v.toDoubleOrNull() ?: return "Not a number"
        val max = if (row != null && col != null) HprcSpec.fullMarks(cat, cls, row, col) else null
        return if (max != null && n > max) "Over full marks" else null
    }
    val opts = HprcSpec.optionsFor(cat, rk, ck)
    return if (opts.isNotEmpty() && opts.none { it.equals(v, true) }) "Pick from list" else null
}

/**
 * HPRC Scan: no category / term / subject is chosen. Every page the teacher shows is read, the printed headings decide
 * what it is (Formative, Summative, LPCD, BCO, DPLS), and the teacher checks everything before it is saved.
 * Several pages can be added for the same student before saving.
 */
@Composable
fun HprcAutoScannerDialog(
    cls: String,
    title: String,
    subtitle: String,
    saveLabel: String,
    resetKey: Any,
    onRequestCameraPermission: ((Boolean) -> Unit) -> Unit,
    onSave: (Map<String, String>) -> Unit,
    onSkip: (() -> Unit)? = null,
    register: Boolean = false,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    LaunchedEffect(Unit) {
        if (!hasPermission) onRequestCameraPermission { granted -> hasPermission = granted }
    }

    var live by remember { mutableStateOf<HprcAutoResult?>(null) }
    var captured by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var rowsMap by remember { mutableStateOf<Map<HCat, Pair<List<String>, List<String>>>>(emptyMap()) }
    var defaulted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var uncertain by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lowerGuess by remember { mutableStateOf<Boolean?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var torch by remember { mutableStateOf(false) }
    var lastSig by remember { mutableStateOf("") }
    var lastCapturedSig by remember { mutableStateOf("") }
    var stable by remember { mutableIntStateOf(0) }
    var busySecs by remember { mutableIntStateOf(0) }
    val active = remember { AtomicBoolean(true) }
    val deep = remember { AtomicBoolean(false) }
    val aiCfg = remember { HprcAiConfig.load(context) }
    var aiOn by remember { mutableStateOf(aiCfg.ready) }
    var aiNote by remember { mutableStateOf("") }

    LaunchedEffect(resetKey) {
        live = null; captured = emptyMap(); rowsMap = emptyMap(); defaulted = emptySet(); uncertain = emptySet()
        lowerGuess = null; reviewing = false; busy = false; msg = ""; aiNote = ""; lastSig = ""; lastCapturedSig = ""; stable = 0
        active.set(true)
    }
    LaunchedEffect(busy) {
        busySecs = 0
        while (busy) { delay(1000); busySecs += 1 }
    }
    LaunchedEffect(busy) {
        if (busy) {
            delay(if (aiOn) 130000 else 30000)
            if (busy) { busy = false; deep.set(false); msg = "Reading took too long - try again." }
        }
    }

    fun merge(result: HprcAutoResult) {
        aiNote = result.note
        if (result.cats.isEmpty()) {
            msg = if (result.note.isNotBlank()) result.note else "No table recognised. Fill the frame with the page, hold steady and tap the screen to focus."
            return
        }
        val m = LinkedHashMap(captured)
        val rm = LinkedHashMap(rowsMap)
        val def = HashSet(defaulted)
        val unc = HashSet(uncertain)
        for ((cat, r) in result.cats) {
            val prefix = cat.name + "|"
            m.keys.removeAll { it.startsWith(prefix) }
            def.removeAll { it.startsWith(prefix) }
            unc.removeAll { it.startsWith(prefix) }
            rm[cat] = r.rowKeys to r.colKeys
            for (rk in r.rowKeys) for (ck in r.colKeys) {
                val k = "$rk|$ck"
                val full = prefix + k
                val v = r.values[k]
                if (v != null) m[full] = v
                else if (cat.isNumeric) { m[full] = "0"; def.add(full) } // an empty box counts as 0
            }
            r.uncertain.forEach { unc.add(prefix + it) }
            r.lowerGuess?.let { lowerGuess = it }
        }
        captured = m; rowsMap = rm; defaulted = def; uncertain = unc
        lastCapturedSig = result.signature
        reviewing = true
        active.set(false)
        msg = ""
    }

    fun onResult(result: HprcAutoResult, wasDeep: Boolean) {
        if (reviewing) return
        if (wasDeep) { busy = false; merge(result); return }
        live = result
        val n = result.values.size
        val sig = result.signature
        stable = if (n >= 6 && sig == lastSig) stable + 1 else if (n >= 6) 1 else 0
        lastSig = sig
        // hands-free: the same readings three times in a row = the page is sharp, read it carefully now
        if (!aiOn && stable >= 3 && sig != lastCapturedSig && !busy) { busy = true; deep.set(true) }
    }

    val effCls = when (lowerGuess) { true -> "IV"; false -> "V"; null -> cls }
    val errors = captured.filter { (k, v) ->
        val p = k.split("|")
        if (p.size < 3) false else {
            val cat = HCat.valueOf(p[0])
            autoError(cat, effCls, HprcSpec.rows(cat, effCls, true).firstOrNull { it.key == p[1] }, HprcSpec.cols(cat).firstOrNull { it.key == p[2] }, p[1], p[2], v) != null
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().padding(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(subtitle, color = Color.LightGray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!reviewing && aiCfg.ready) TextButton(onClick = { aiOn = !aiOn }) { Text(if (aiOn) "AI ON" else "AI OFF", color = if (aiOn) Color(0xFF86EFAC) else Color.White, fontSize = 12.sp) }
                    if (!reviewing) TextButton(onClick = { torch = !torch }) { Text(if (torch) "LIGHT ON" else "LIGHT", color = Color.White, fontSize = 12.sp) }
                    TextButton(onClick = onClose) { Text("CLOSE", color = Color.White) }
                }

                if (!reviewing) {
                    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(10.dp))) {
                        if (hasPermission) {
                            HprcCameraView(
                                lifecycleOwner = lifecycleOwner,
                                active = active,
                                deep = deep,
                                torch = torch,
                                analyze = { text, bmp, rec, d ->
                                    val useAi = d && aiOn && aiCfg.ready
                                    // with AI the slow offline crop-reading is skipped: the AI result replaces it anyway
                                    val local = HprcGridReader.readAuto(text, bmp, cls, rec, d && !useAi, register)
                                    if (useAi) {
                                        // careful read: the captured photo is also read by the online AI; its values win
                                        val photo = runCatching { bmp() }.getOrNull()
                                        if (photo == null) local.copy(note = "AI: no photo available")
                                        else {
                                            val (m, err) = HprcAiReader.read(cropToContent(photo, text), cls, register, aiCfg, local.cats.keys)
                                            if (m.isEmpty()) local.copy(note = err)
                                            else HprcAutoResult(
                                                local.cats + m.mapValues { (c, r) -> r.copy(lowerGuess = local.cats[c]?.lowerGuess ?: r.lowerGuess) },
                                                "AI read ✓"
                                            )
                                        }
                                    } else local
                                },
                                onResult = { r, d -> onResult(r, d) }
                            )
                        } else {
                            Text("Camera permission is needed to scan.", color = Color.White, modifier = Modifier.align(Alignment.Center))
                        }
                        val l = live
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                            color = Color(0xCC000000), shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = when {
                                    busy -> (if (aiOn) "AI is reading your photo… ${busySecs}s" else "Reading the page carefully… ${busySecs}s") + " (keep the phone steady)"
                                    msg.isNotBlank() -> msg
                                    l == null -> if (aiOn) "Show a card page, tap to focus, then CAPTURE (AI reads the photo)" else "Show a card page. Tap the screen to focus."
                                    l.cats.isEmpty() -> "Page heading not recognised yet - fill the frame, tap to focus"
                                    else -> l.cats.entries.joinToString("  ·  ") { "${it.key.label} ✓ ${it.value.values.size}" } + "  (auto-reading…)"
                                },
                                color = if (busy) Color(0xFF86EFAC) else Color.White,
                                fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    if (rowsMap.isNotEmpty()) {
                        Text(
                            "Already read for this student: " + rowsMap.keys.joinToString(", ") { it.label },
                            color = Color(0xFF86EFAC), fontSize = 11.sp, modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onSkip != null) {
                            OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f).height(50.dp)) { Text("SKIP", color = Color.White) }
                        }
                        if (rowsMap.isNotEmpty()) {
                            OutlinedButton(onClick = { reviewing = true; active.set(false) }, modifier = Modifier.weight(1f).height(50.dp)) { Text("REVIEW", color = Color.White) }
                        }
                        Button(
                            onClick = { msg = ""; busy = true; deep.set(true) },
                            enabled = !busy && hasPermission,
                            modifier = Modifier.weight(2f).height(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))
                        ) { Text(if (busy) "READING…" else if (aiOn) "CAPTURE + AI READ" else "CAPTURE PAGE", fontWeight = FontWeight.Bold) }
                    }
                } else {
                    Surface(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp), color = Color(0xFF111827), border = BorderStroke(1.dp, Color(0xFF334155))
                    ) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp)) {
                            Text(
                                "Check every value. Empty marks boxes were set to 0 (amber). Red = wrong, fix it." + if (aiNote.isNotBlank()) "  [$aiNote]" else "",
                                color = Color(0xFFE2E8F0), fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp)
                            )
                            AutoReview(captured, rowsMap, defaulted, uncertain, effCls, register) { key, v -> captured = captured + (key to v) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { reviewing = false; msg = ""; stable = 0; lastSig = ""; active.set(true) },
                            modifier = Modifier.weight(1.1f).height(50.dp)
                        ) { Text("SCAN NEXT PAGE", color = Color.White, fontSize = 12.sp) }
                        Button(
                            onClick = { onSave(captured) },
                            enabled = errors.isEmpty() && captured.isNotEmpty(),
                            modifier = Modifier.weight(1.4f).height(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))
                        ) { Text(saveLabel, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoReview(
    captured: Map<String, String>,
    rowsMap: Map<HCat, Pair<List<String>, List<String>>>,
    defaulted: Set<String>,
    uncertain: Set<String>,
    effCls: String,
    register: Boolean,
    onChange: (String, String) -> Unit
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HCat.values().filter { rowsMap.containsKey(it) }.forEach { cat ->
            val (rowKeys, colKeys) = rowsMap[cat]!!
            val rows = HprcSpec.rows(cat, effCls, true)
            val cols = HprcSpec.cols(cat, register)
            val cw = if (cat == HCat.LPCD || (cat == HCat.DPLS && register)) 170.dp else 56.dp
            Text(cat.label, color = Color(0xFF93C5FD), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row {
                    Spacer(Modifier.width(96.dp))
                    colKeys.forEach { ck ->
                        Text(cols.firstOrNull { it.key == ck }?.label ?: ck, color = Color.LightGray, fontSize = 10.sp, modifier = Modifier.width(cw + 4.dp))
                    }
                }
                rowKeys.forEach { rk ->
                    val row = rows.firstOrNull { it.key == rk }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row?.label ?: rk, color = Color.White, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(96.dp))
                        colKeys.forEach { ck ->
                            val full = HprcSpec.cellKey(cat, rk, ck)
                            val v = captured[full].orEmpty()
                            val err = autoError(cat, effCls, row, cols.firstOrNull { it.key == ck }, rk, ck, v)
                            val border = when {
                                err != null -> Red
                                full in defaulted || full in uncertain -> Amber
                                else -> Color(0xFF475569)
                            }
                            val opts = HprcSpec.optionsFor(cat, rk, ck)
                            Box(Modifier.padding(end = 4.dp)) {
                                if (opts.isEmpty()) NumCell(v, cw, border) { onChange(full, it) }
                                else PickCell(v, opts, cw, border) { onChange(full, it) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NumCell(value: String, width: Dp, border: Color, onChange: (String) -> Unit) {
    Box(
        Modifier.width(width).height(36.dp).border(1.5.dp, border, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
            cursorBrush = SolidColor(Color.White)
        )
    }
}

@Composable
private fun PickCell(value: String, options: List<String>, width: Dp, border: Color, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.width(width).height(36.dp).border(1.5.dp, border, RoundedCornerShape(6.dp)).clickable { open = true }.padding(horizontal = 6.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(value.ifBlank { "—" }, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 320.dp)) {
            DropdownMenuItem(text = { Text("— (blank)", fontSize = 12.sp) }, onClick = { onPick(""); open = false })
            options.forEach { o -> DropdownMenuItem(text = { Text(o, fontSize = 12.sp) }, onClick = { onPick(o); open = false }) }
        }
    }
}
