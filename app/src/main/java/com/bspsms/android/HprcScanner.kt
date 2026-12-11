package com.bspsms.android

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Validates one scanned value; returns an error text or null. */
fun hprcValueError(spec: HprcReadSpec, rowKey: String, colKey: String, value: String): String? {
    if (value.isBlank()) return null
    val row = spec.allRows.firstOrNull { it.key == rowKey } ?: return null
    val col = spec.allCols.firstOrNull { it.key == colKey } ?: return null
    if (spec.cat.isNumeric) {
        if (value.equals("AB", true)) return null
        val n = value.toDoubleOrNull() ?: return "Not a number"
        val max = HprcSpec.fullMarks(spec.cat, spec.cls, row, col)
        if (max != null && n > max) return "More than full marks (${max.toInt()})"
        return null
    }
    val opts = HprcSpec.optionsFor(spec.cat, rowKey, colKey)
    if (opts.isNotEmpty() && opts.none { it.equals(value, true) }) return "Pick from list"
    return null
}

@OptIn(ExperimentalGetImage::class)
@Composable
fun HprcScannerDialog(
    spec: HprcReadSpec,
    title: String,
    subtitle: String,
    saveLabel: String,
    resetKey: Any,
    initialValues: Map<String, String> = emptyMap(),
    onRequestCameraPermission: ((Boolean) -> Unit) -> Unit,
    onSave: (Map<String, String>) -> Unit,
    onSkip: (() -> Unit)? = null,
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

    var live by remember { mutableStateOf<HprcReadResult?>(null) }
    var locked by remember { mutableStateOf<Map<String, String>?>(null) }
    var lockedUncertain by remember { mutableStateOf<Set<String>>(emptySet()) }
    var lastSig by remember { mutableStateOf("") }
    var stable by remember { mutableIntStateOf(0) }
    val votes = remember { HashMap<String, HashMap<String, Int>>() }
    var best by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var uncertainAcc by remember { mutableStateOf<Set<String>>(emptySet()) }
    var torch by remember { mutableStateOf(false) }
    val active = remember { AtomicBoolean(true) }
    val specRef = remember { AtomicReference(spec) }
    specRef.set(spec)

    LaunchedEffect(resetKey) {
        locked = null; live = null; lastSig = ""; stable = 0
        votes.clear(); best = emptyMap(); uncertainAcc = emptySet()
        lockedUncertain = emptySet()
        active.set(true)
    }

    fun lock(values: Map<String, String>, uncertain: Set<String>) {
        locked = spec.wantKeys.associateWith { values[it].orEmpty() }
        lockedUncertain = uncertain
        active.set(false)
    }

    fun onFrame(r: HprcReadResult) {
        if (locked != null) return
        live = r
        // every frame adds its readings; a cell is trusted once the same value was read twice (even in different frames)
        r.values.forEach { (k, v) ->
            val m = votes.getOrPut(k) { HashMap() }
            m[v] = (m[v] ?: 0) + 1
        }
        uncertainAcc = uncertainAcc + r.uncertain
        best = votes.mapValues { e -> e.value.maxByOrNull { it.value }!!.key }
        val want = spec.wantKeys
        stable = want.count { (votes[it]?.get(best[it]) ?: 0) >= 2 }
        if (want.isNotEmpty() && stable == want.size) lock(best, uncertainAcc)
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
                        Text(subtitle, color = Color.LightGray, fontSize = 11.sp)
                    }
                    TextButton(onClick = { torch = !torch }) { Text(if (torch) "LIGHT ON" else "LIGHT", color = Color.White, fontSize = 12.sp) }
                    TextButton(onClick = onClose) { Text("CLOSE", color = Color.White) }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(10.dp))) {
                    if (hasPermission) {
                        HprcCameraView(
                            lifecycleOwner = lifecycleOwner,
                            active = active,
                            deep = remember { AtomicBoolean(false) },
                            torch = torch,
                            analyze = { text, bmp, rec, _ -> HprcGridReader.read(text, bmp, specRef.get(), rec) },
                            onResult = { r, _ -> onFrame(r) }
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
                                locked != null -> "Detected - check the values below"
                                l == null -> "Point the camera at the page - it reads automatically"
                                !l.tableFound -> l.status
                                else -> "${l.status} · confirmed $stable/${spec.wantKeys.size}"
                            },
                            color = if (locked != null) Color(0xFF86EFAC) else Color.White,
                            fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                val lk = locked
                if (lk == null) {
                    if (best.isNotEmpty()) {
                        Text(
                            text = best.entries.joinToString("   ") { e ->
                                val rk = e.key.substringBefore("|"); val ck = e.key.substringAfter("|")
                                "${spec.allRows.firstOrNull { it.key == rk }?.label?.take(10) ?: rk}·${spec.allCols.firstOrNull { it.key == ck }?.label ?: ck}: ${e.value}"
                            },
                            color = Color(0xFFE2E8F0), fontSize = 11.sp, maxLines = 3, modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onSkip != null) {
                            OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f).height(50.dp)) { Text("SKIP", color = Color.White) }
                        }
                        Button(
                            onClick = { lock(best, uncertainAcc) },
                            modifier = Modifier.weight(2.2f).height(50.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))
                        ) { Text("CAPTURE NOW", fontWeight = FontWeight.Bold) }
                    }
                } else {
                    ReviewCard(spec, lk, lockedUncertain, initialValues,
                        onRescan = { locked = null; votes.clear(); best = emptyMap(); uncertainAcc = emptySet(); lastSig = ""; stable = 0; active.set(true) },
                        saveLabel = saveLabel,
                        onSave = onSave)
                }
            }
        }
    }
}

@Composable
private fun ReviewCard(
    spec: HprcReadSpec,
    values: Map<String, String>,
    uncertain: Set<String>,
    initial: Map<String, String>,
    saveLabel: String,
    onRescan: () -> Unit,
    onSave: (Map<String, String>) -> Unit
) {
    var edited by remember(values) { mutableStateOf(values) }
    val errors = edited.mapNotNull { (k, v) ->
        hprcValueError(spec, k.substringBefore("|"), k.substringAfter("|"), v)?.let { k to it }
    }.toMap()
    Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFF111827), border = BorderStroke(1.dp, Color(0xFF334155))) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                spec.wantRows.forEach { r ->
                    spec.wantCols.forEach { c ->
                        val key = "${r.key}|${c.key}"
                        CellEditor(
                            label = "${r.label} · ${c.label}",
                            value = edited[key].orEmpty(),
                            options = HprcSpec.optionsFor(spec.cat, r.key, c.key),
                            error = errors[key] ?: if (key in uncertain) "Low confidence - please check" else null,
                            previous = initial[key].orEmpty(),
                            onChange = { nv -> edited = edited + (key to nv) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRescan, modifier = Modifier.weight(1f)) { Text("RESCAN", color = Color.White) }
                Button(
                    onClick = { onSave(edited) },
                    enabled = errors.isEmpty(),
                    modifier = Modifier.weight(1.6f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))
                ) { Text(saveLabel, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun CellEditor(
    label: String, value: String, options: List<String>, error: String?, previous: String, onChange: (String) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                label = { Text(label, fontSize = 11.sp) },
                singleLine = options.size <= 4,
                isError = error != null,
                modifier = Modifier.weight(1f),
                supportingText = {
                    val msg = error ?: if (previous.isNotBlank() && previous != value) "Saved before: $previous" else null
                    if (msg != null) Text(msg, fontSize = 10.sp)
                }
            )
            if (options.isNotEmpty() && options.size <= 4) {
                options.forEach { o ->
                    Spacer(Modifier.width(4.dp))
                    if (value.equals(o, true)) Button(onClick = { onChange(o) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(38.dp)) { Text(o) }
                    else OutlinedButton(onClick = { onChange(o) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(38.dp)) { Text(o, color = Color.White) }
                }
            } else if (options.isNotEmpty()) {
                Box {
                    OutlinedButton(onClick = { menu = true }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("PICK", color = Color.White, fontSize = 11.sp) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.heightIn(max = 320.dp)) {
                        options.forEach { o ->
                            DropdownMenuItem(text = { Text(o, fontSize = 12.sp) }, onClick = { onChange(o); menu = false })
                        }
                    }
                }
            }
        }
    }
}

private fun frameBitmap(proxy: ImageProxy, rotation: Int): Bitmap? {
    val raw = proxy.toBitmap()
    return when (rotation) {
        90, 270 -> if (raw.width == proxy.height) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        180 -> Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(180f) }, true)
        else -> raw
    }
}

/**
 * Shared camera preview + analyzer. [analyze] runs on the analyzer thread for every processed frame
 * (deep = true when a careful read was requested); its result goes to [onResult] on the main thread.
 * Tap the preview to focus. [torch] switches the flashlight.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
internal fun <T> HprcCameraView(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    active: AtomicBoolean,
    deep: AtomicBoolean,
    torch: Boolean,
    analyze: (com.google.mlkit.vision.text.Text, () -> Bitmap?, com.google.mlkit.vision.text.TextRecognizer, Boolean) -> T,
    onResult: (T, Boolean) -> Unit
) {
    val context = LocalContext.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val lastRun = remember { AtomicLong(0L) }
    val camRef = remember { AtomicReference<androidx.camera.core.Camera?>(null) }
    val analyzeState = androidx.compose.runtime.rememberUpdatedState(analyze)
    val resultState = androidx.compose.runtime.rememberUpdatedState(onResult)

    LaunchedEffect(torch) {
        runCatching { camRef.get()?.cameraControl?.enableTorch(torch) }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            runCatching { cameraExecutor.shutdown() }
            runCatching { recognizer.close() }
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            previewView.setOnTouchListener { v, ev ->
                if (ev.action == android.view.MotionEvent.ACTION_UP) {
                    runCatching {
                        val pt = previewView.meteringPointFactory.createPoint(ev.x, ev.y)
                        camRef.get()?.cameraControl?.startFocusAndMetering(androidx.camera.core.FocusMeteringAction.Builder(pt).build())
                    }
                    v.performClick()
                }
                true
            }
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val highRes = ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(2560, 1440), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(highRes)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(cameraExecutor) { proxy ->
                    val media = proxy.image
                    val now = SystemClock.elapsedRealtime()
                    val wantDeep = deep.get()
                    if (!active.get() || media == null || (!wantDeep && now - lastRun.get() < 450L)) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    deep.set(false)
                    lastRun.set(now)
                    try {
                        val rot = proxy.imageInfo.rotationDegrees
                        val input = InputImage.fromMediaImage(media, rot)
                        val text = Tasks.await(recognizer.process(input), 8, TimeUnit.SECONDS)
                        val result = analyzeState.value(text, { frameBitmap(proxy, rot) }, recognizer, wantDeep)
                        mainExecutor.execute { resultState.value(result, wantDeep) }
                    } catch (e: Exception) {
                        if (wantDeep) mainExecutor.execute { deep.set(false) }
                    } finally {
                        proxy.close()
                    }
                }
                runCatching {
                    provider.unbindAll()
                    camRef.set(provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis))
                }
            }, mainExecutor)
            previewView
        }
    )
}
