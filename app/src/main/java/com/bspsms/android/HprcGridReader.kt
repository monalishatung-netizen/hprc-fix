package com.bspsms.android

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * What to read from one page. allRows/allCols describe the whole printed table (needed to find the row/column
 * positions); wantRows/wantCols are the cells the teacher chose to scan.
 */
data class HprcReadSpec(
    val cat: HCat,
    val cls: String,
    val allRows: List<HRow>,
    val allCols: List<HCol>,
    val wantRows: List<HRow>,
    val wantCols: List<HCol>,
    val register: Boolean = false,
    val auto: Boolean = false,
    val dynamicRows: Boolean = false,
    val zoneRequired: Boolean = false
) {
    val wantKeys: List<String> get() = wantRows.flatMap { r -> wantCols.map { c -> "${r.key}|${c.key}" } }
}

data class HprcReadResult(
    val tableFound: Boolean,
    val status: String,
    val values: Map<String, String>,
    val uncertain: Set<String>,
    val complete: Boolean,
    val rowKeys: List<String> = emptyList(),
    val colKeys: List<String> = emptyList(),
    val lowerGuess: Boolean? = null
) {
    val signature: String get() = values.toSortedMap().entries.joinToString(";") { "${it.key}=${it.value}" }
}

/** Result of reading one page in "auto" mode: every category whose table was found on the page. */
data class HprcAutoResult(val cats: Map<HCat, HprcReadResult>, val note: String = "") {
    val values: Map<String, String>
        get() = cats.entries.flatMap { (c, r) -> r.values.entries.map { "${c.name}|${it.key}" to it.value } }.toMap()
    val signature: String get() = values.toSortedMap().entries.joinToString(";") { "${it.key}=${it.value}" }
    val lowerGuess: Boolean? get() = cats.values.firstNotNullOfOrNull { it.lowerGuess }
}

object HprcGridReader {
    private const val BIG = Int.MAX_VALUE / 2

    private class Tok(val text: String, val r: Rect, val line: String) {
        val cx: Float get() = r.exactCenterX()
        val cy: Float get() = r.exactCenterY()
    }

    private class Ln(val text: String, val r: Rect)

    private val I = RegexOption.IGNORE_CASE

    fun read(vt: Text, bitmapProvider: () -> Bitmap?, spec0: HprcReadSpec, recognizer: TextRecognizer?, crop: Boolean = true): HprcReadResult {
        var lines = ArrayList<Ln>()
        var toks = ArrayList<Tok>()
        for (b in vt.textBlocks) for (l in b.lines) {
            val lr = l.boundingBox ?: continue
            val lt = HprcText.normalizeDigits(l.text).replace(Regex("\\s+"), " ").trim()
            lines.add(Ln(lt, lr))
            for (e in l.elements) {
                val er = e.boundingBox ?: continue
                toks.add(Tok(HprcText.normalizeDigits(e.text).trim(), er, lt))
            }
        }
        if (spec0.auto) {
            val z = zoneAuto(spec0.cat, lines)
                ?: return HprcReadResult(false, "${spec0.cat.label}: not on this page", emptyMap(), emptySet(), false)
            lines = ArrayList(lines.filter { z.contains(it.r.centerX(), it.r.centerY()) })
            toks = ArrayList(toks.filter { z.contains(it.r.centerX(), it.r.centerY()) })
        } else if (spec0.register) {
            val z = zoneOf(spec0.cat, lines)
            if (z == null && spec0.zoneRequired) {
                return HprcReadResult(false, "${spec0.cat.label}: not on this page", emptyMap(), emptySet(), false)
            }
            if (z != null) {
                lines = ArrayList(lines.filter { z.contains(it.r.centerX(), it.r.centerY()) })
                toks = ArrayList(toks.filter { z.contains(it.r.centerX(), it.r.centerY()) })
            }
        }
        // auto mode: only the subjects really printed on this page are read
        val spec = if (spec0.dynamicRows) {
            val keep = spec0.allRows.filter { r -> lines.any { r.rx.containsMatchIn(it.text) } }
            spec0.copy(allRows = keep, wantRows = keep)
        } else spec0
        val rowCount = spec.allRows.size

        // ---- rows
        val rowFound = HashMap<Int, Ln>()
        spec.allRows.forEachIndexed { i, r ->
            val cand = lines.filter { r.rx.containsMatchIn(it.text) }
            val pick = cand.minByOrNull { it.r.left }
            if (pick != null) rowFound[i] = pick
        }
        val ys = interpolate(rowFound.mapValues { it.value.r.exactCenterY() }, rowCount)
        if (ys == null) {
            return HprcReadResult(false, "Page not recognised yet - show the full table with its printed row names.", emptyMap(), emptySet(), false)
        }
        val bounds = FloatArray(rowCount + 1)
        for (i in 1 until rowCount) bounds[i] = (ys[i - 1] + ys[i]) / 2f
        val firstGap = if (rowCount > 1) ys[1] - ys[0] else 80f
        val lastGap = if (rowCount > 1) ys[rowCount - 1] - ys[rowCount - 2] else 80f
        bounds[0] = ys[0] - firstGap / 2f
        bounds[rowCount] = ys[rowCount - 1] + lastGap / 2f

        // ---- columns
        val remarkMode = spec.cat == HCat.DPLS && spec.register
        var xs: FloatArray? = null
        var colW = 0f
        var colsFound = 0
        if (!remarkMode) {
            val found = colAnchors(spec, lines, toks)
            colsFound = found.size
            xs = interpolate(found, spec.allCols.size)
            if (xs == null) {
                return HprcReadResult(false, "Column headings not found (${found.size}/${spec.allCols.size}). Keep the page flat and fill the frame.", emptyMap(), emptySet(), false)
            }
            colW = if (xs.size > 1) abs(xs[1] - xs[0]) else 200f
            // use the spacing of the real fit when available
            if (found.size >= 2) {
                val k = found.keys.sorted()
                colW = abs((found[k.last()]!! - found[k.first()]!!) / (k.last() - k.first()))
            }
        }
        val gridLeft = if (xs != null) xs[0] - 0.5f * colW else 0f
        val gridTop = bounds[0]
        val gridBottom = bounds[rowCount] + 20f

        // ---- assign handwriting tokens to cells
        val cells = HashMap<String, ArrayList<Tok>>()
        for (t in toks) {
            if (t.text.isBlank()) continue
            if (t.text.contains('(') || t.text.contains(')')) continue
            if (t.cy < gridTop || t.cy > gridBottom) continue
            var ri = -1
            for (i in 0 until rowCount) if (t.cy >= bounds[i] && t.cy < bounds[i + 1]) { ri = i; break }
            if (ri < 0) continue
            if (spec.cat.isNumeric && spec.allRows[ri].kind == 1 && (t.line.contains('(') || t.line.contains(')'))) continue
            if (remarkMode) {
                val lab = rowFound[ri] ?: continue
                if (t.cx <= lab.r.right + 6 || t.cx > lab.r.right + 3.0f * lab.r.width()) continue
                cells.getOrPut("${spec.allRows[ri].key}|REM") { ArrayList() }.add(t)
                continue
            }
            val xsNN = xs ?: continue
            if (t.cx < gridLeft) continue
            var ci = -1
            var bestD = Float.MAX_VALUE
            for (c in xsNN.indices) {
                val d = abs(t.cx - xsNN[c])
                if (d < bestD) { bestD = d; ci = c }
            }
            if (ci < 0 || bestD > 0.55f * colW) continue
            cells.getOrPut("${spec.allRows[ri].key}|${spec.allCols[ci].key}") { ArrayList() }.add(t)
        }

        // ---- evaluate wanted cells
        val values = LinkedHashMap<String, String>()
        val uncertain = HashSet<String>()
        var bmp: Bitmap? = null
        var bmpTried = false
        for (r in spec.wantRows) {
            val ri = spec.allRows.indexOfFirst { it.key == r.key }
            if (ri < 0) continue
            val bandH = bounds[ri + 1] - bounds[ri]
            for (c in spec.wantCols) {
                val ci = spec.allCols.indexOfFirst { it.key == c.key }
                if (ci < 0) continue
                val key = "${r.key}|${c.key}"
                val toksHere = (cells[key] ?: ArrayList<Tok>()).sortedBy { it.cx }
                var v = evalCell(spec, r, c, toksHere, bounds[ri], bandH, uncertain, key)
                if (v.isNullOrBlank() && crop && xs != null && recognizer != null && spec.cat != HCat.LPCD) {
                    if (!bmpTried) { bmp = runCatching { bitmapProvider() }.getOrNull(); bmpTried = true }
                    val bm = bmp
                    if (bm != null) {
                        val pad = 0.14f
                        val rect = Rect(
                            (xs[ci] - 0.5f * colW + pad * colW).toInt(),
                            (bounds[ri] + pad * bandH).toInt(),
                            (xs[ci] + 0.5f * colW - pad * colW).toInt(),
                            (bounds[ri + 1] - pad * bandH).toInt()
                        )
                        v = cropValue(bm, rect, spec, r, c, recognizer)
                    }
                }
                if (!v.isNullOrBlank()) values[key] = v
            }
        }
        val want = spec.wantKeys
        val complete = want.isNotEmpty() && want.all { values[it]?.isNotBlank() == true }
        val ink = cells.values.sumOf { it.size }
        val status = if (remarkMode) "Rows ${rowFound.size}/$rowCount · Read ${values.size}/${want.size} · ink $ink"
        else "Cols $colsFound/${spec.allCols.size} · Rows ${rowFound.size}/$rowCount · Read ${values.size}/${want.size} · ink $ink"
        val marks = lines.mapNotNull { l -> Regex("marks\\s*(\\d{2,3})", I).find(l.text)?.let { l to it.groupValues[1].toInt() } }
            .minByOrNull { it.first.r.left }?.second
        val lower = when (marks) { 20 -> true; 30 -> false; else -> null }
        return HprcReadResult(true, status, values, uncertain, complete, spec.wantRows.map { it.key }, spec.wantCols.map { it.key }, if (spec.cat.isNumeric) lower else null)
    }

    // ------------------------------------------------------------ anchors
    /** Least-squares line through the found anchor positions; missing indices are interpolated / extrapolated. */
    private fun interpolate(found: Map<Int, Float>, n: Int): FloatArray? {
        if (n <= 0) return null
        if (found.size < 2) return if (n == 1 && found.size == 1) floatArrayOf(found.values.first()) else null
        val idx = found.keys.sorted()
        val out = FloatArray(n)
        for (i in 0 until n) {
            val exact = found[i]
            if (exact != null) { out[i] = exact; continue }
            val lo = idx.lastOrNull { it < i }
            val hi = idx.firstOrNull { it > i }
            out[i] = when {
                lo != null && hi != null -> found[lo]!! + (found[hi]!! - found[lo]!!) * (i - lo) / (hi - lo).toFloat()
                lo != null -> {
                    val l2 = idx.last { it < lo }
                    val slope = (found[lo]!! - found[l2]!!) / (lo - l2).toFloat()
                    found[lo]!! + slope * (i - lo)
                }
                else -> {
                    val h1 = hi!!
                    val h2 = idx.first { it > h1 }
                    val slope = (found[h2]!! - found[h1]!!) / (h2 - h1).toFloat()
                    found[h1]!! - slope * (h1 - i)
                }
            }
        }
        return out
    }

    private fun colAnchors(spec: HprcReadSpec, lines: List<Ln>, toks: List<Tok>): Map<Int, Float> {
        val out = HashMap<Int, Float>()
        fun fTokens(): Map<Int, Float> {
            val rx = Regex("^F\\s*([1-3IL|!])\\s*([ABC])\\W*$")
            val best = HashMap<Int, Tok>()
            for (t in toks) {
                val m = rx.find(t.text.trim().uppercase()) ?: continue
                val d = when (m.groupValues[1]) { "1", "I", "L", "|" -> 1; "2" -> 2; else -> 3 }
                val idx = (d - 1) * 3 + (m.groupValues[2][0] - 'A')
                val prev = best[idx]
                if (prev == null || t.r.top < prev.r.top) best[idx] = t
            }
            return best.mapValues { it.value.cx }
        }
        when (spec.cat) {
            HCat.FORMATIVE -> out.putAll(fTokens())
            HCat.SUMMATIVE -> listOf("1st", "2nd", "3rd").forEachIndexed { i, ord ->
                val rx = Regex("\\b$ord\\b.*\\bs\\.?\\s*e", I)
                val l = lines.filter { rx.containsMatchIn(it.text) && !it.text.contains("lang", true) }.minByOrNull { it.r.top }
                if (l != null) out[i] = l.r.exactCenterX()
            }
            HCat.LPCD, HCat.BCO -> {
                listOf("1st", "2nd", "3rd").forEachIndexed { i, ord ->
                    val rx = Regex("\\b$ord\\b.*phase", I)
                    val l = lines.filter { rx.containsMatchIn(it.text) }.minByOrNull { it.r.top }
                    if (l != null) out[i] = l.r.exactCenterX()
                }
                if (out.size < 2 && spec.cat == HCat.BCO) {
                    fTokens().forEach { (i, x) -> if (i in 0..2) out[i] = x }
                }
            }
            HCat.DPLS -> {
                val rx = Regex("class\\s*[-\u2013\u2014]?\\s*(viii|vii|vi|v)\\b", I)
                for (l in lines) {
                    val m = rx.find(l.text) ?: continue
                    val idx = listOf("V", "VI", "VII", "VIII").indexOf(m.groupValues[1].uppercase())
                    if (idx >= 0 && (out[idx] == null)) out[idx] = l.r.exactCenterX()
                }
            }
        }
        if (out.size < 2) {
            val n = spec.allCols.size
            val key = when (spec.cat) {
                HCat.FORMATIVE, HCat.SUMMATIVE -> "marks"
                HCat.LPCD, HCat.BCO -> "phase"
                HCat.DPLS -> "class"
            }
            val hits = toks.filter { it.text.lowercase(java.util.Locale.ROOT).startsWith(key) }
            if (hits.isNotEmpty()) {
                val minTop = hits.minOf { it.r.top }
                val hh = hits.maxOf { it.r.height() }
                val headerRow = hits.filter { it.r.top - minTop < 1.5f * hh }.sortedBy { it.cx }
                if (headerRow.size == n) { out.clear(); headerRow.forEachIndexed { i, t -> out[i] = t.cx } }
            }
        }
        return out
    }

    private fun below(top: Int, vararg c: Int?): Int = c.filterNotNull().filter { it > top }.minOrNull() ?: BIG

    /** Page region of one category, found from the printed section banners. Null when the category is not on this page. */
    private fun zoneAuto(cat: HCat, lines: List<Ln>): Rect? {
        fun find(rx: Regex): Ln? = lines.filter { rx.containsMatchIn(it.text) }.minByOrNull { it.r.top }
        val form = find(Regex("formative\\s*e|formative\\s*\\S*valuat", I))
        val sum = find(Regex("summative\\s*e|summative\\s*\\S*valuat", I))
        val seLine = lines.filter { Regex("\\b1st\\b.*s\\.?\\s*e\\b|\\bs\\.\\s*e\\.?", I).containsMatchIn(it.text) && !it.text.contains("lang", true) }
            .minByOrNull { it.r.top }
        val sumTop: Int? = sum?.r?.top ?: seLine?.let { it.r.top - 120 }
        val lp = find(Regex("learning\\s*perspective|identified\\s*condition|cognitive\\s*domain", I))
        val bco = find(Regex("behavio|cognitive\\s*outcome", I))
        val dp = find(Regex("development\\s*of\\s*personality|life\\s*skills|personality", I))
        return when (cat) {
            HCat.FORMATIVE -> { val top = form?.r?.top ?: 0; Rect(0, top, BIG, below(top, sumTop, lp?.r?.top, bco?.r?.top, dp?.r?.top)) }
            HCat.SUMMATIVE -> sumTop?.let { Rect(0, it, BIG, below(it, lp?.r?.top, bco?.r?.top, dp?.r?.top)) }
            HCat.LPCD -> lp?.let { Rect(0, it.r.top, BIG, below(it.r.top, bco?.r?.top, dp?.r?.top, sumTop)) }
            HCat.BCO -> bco?.let { Rect(0, it.r.top, BIG, below(it.r.top, dp?.r?.top, lp?.r?.top, sumTop)) }
            HCat.DPLS -> dp?.let { Rect(0, it.r.top, BIG, BIG) }
        }
    }

    /** Reads every category found on the page (Formative + Summative can share one page; LPCD / BCO / DPLS have their own). */
    fun readAuto(vt: Text, bitmapProvider: () -> Bitmap?, cls: String, recognizer: TextRecognizer?, deep: Boolean, register: Boolean = false): HprcAutoResult {
        val out = LinkedHashMap<HCat, HprcReadResult>()
        for (cat in HCat.values()) {
            val rows = HprcSpec.rows(cat, cls, true)
            val cols = HprcSpec.cols(cat, register)
            val spec = if (register) HprcReadSpec(cat, cls, rows, cols, rows, cols, register = true, auto = false, dynamicRows = cat.isNumeric, zoneRequired = true)
            else HprcReadSpec(cat, cls, rows, cols, rows, cols, register = false, auto = true, dynamicRows = cat.isNumeric)
            val r = read(vt, bitmapProvider, spec, recognizer, crop = deep)
            if (r.tableFound) out[cat] = r
        }
        return HprcAutoResult(out)
    }

    private fun zoneOf(cat: HCat, lines: List<Ln>): Rect? {
        fun find(rx: Regex): Ln? = lines.filter { rx.containsMatchIn(it.text) }.minByOrNull { it.r.top }
        val form = find(Regex("formative\\s*evaluation", I))
        val sum = find(Regex("summative\\s*evaluation", I))
        val lp = find(Regex("identified\\s*condition|learning\\s*perspective", I))
        val bco = find(Regex("behavio", I))
        val dp = find(Regex("development\\s*of\\s*personality|life\\s*skills", I))
        return when (cat) {
            HCat.FORMATIVE -> form?.let { Rect(0, it.r.top, sum?.r?.left ?: BIG, lp?.r?.top ?: BIG) }
            HCat.SUMMATIVE -> sum?.let { Rect(it.r.left - 8, it.r.top, BIG, lp?.r?.top ?: BIG) }
            HCat.LPCD -> lp?.let { Rect(0, it.r.top, BIG, bco?.r?.top ?: BIG) }
            HCat.BCO -> bco?.let { Rect(0, it.r.top, dp?.r?.left ?: BIG, BIG) }
            HCat.DPLS -> dp?.let { Rect((it.r.left - 8).coerceAtLeast(0), it.r.top, BIG, BIG) }
        }
    }

    private fun Rect.contains(x: Int, y: Int) = x >= left && x < right && y >= top && y < bottom

    // ------------------------------------------------------------ cell values
    private fun evalCell(
        spec: HprcReadSpec, row: HRow, col: HCol, toks: List<Tok>,
        bandTop: Float, bandH: Float, uncertain: MutableSet<String>, key: String
    ): String? {
        if (toks.isEmpty()) return null
        return when {
            spec.cat.isNumeric -> {
                var nums = toks.mapNotNull { t -> HprcText.fixNumber(t.text)?.let { t to it } }
                if (nums.isEmpty()) return null
                if (row.kind == 1 && spec.cat.isNumeric) {
                    if (nums.size > 1) nums = listOf(nums.maxByOrNull { it.first.cy }!!)
                    else {
                        val fm = HprcSpec.fullMarks(spec.cat, spec.cls, row, col)
                        val only = nums[0]
                        if (fm != null && only.second.toDoubleOrNull() == fm && only.first.cy < bandTop + 0.5f * bandH) return null
                    }
                }
                if (nums.size > 1 && nums.all { it.second.length == 1 && it.second[0].isDigit() }) {
                    val h = nums.maxOf { it.first.r.height() }
                    val sorted = nums.sortedBy { it.first.cx }
                    var close = true
                    for (i in 1 until sorted.size) if (sorted[i].first.r.left - sorted[i - 1].first.r.right > 1.2f * h) close = false
                    if (close) return sorted.joinToString("") { it.second }
                }
                nums.maxByOrNull { it.first.r.height() * it.first.r.width() }?.second
            }
            spec.cat == HCat.LPCD -> {
                val text = toks.sortedWith(compareBy({ (it.cy / 30f).toInt() }, { it.cx })).joinToString(" ") { it.text }.trim()
                if (text.length < 2) return null
                val m = HprcText.matchOption(text, HprcSpec.lpcdOptions[row.key].orEmpty())
                if (m != null && m.second >= 0.5) { if (m.second < 0.75) uncertain.add(key); m.first }
                else { uncertain.add(key); text }
            }
            spec.cat == HCat.DPLS && spec.register -> {
                toks.sortedWith(compareBy({ (it.cy / 30f).toInt() }, { it.cx })).joinToString(" ") { it.text }.trim().ifBlank { null }
            }
            else -> toks.firstNotNullOfOrNull { HprcText.fixGrade(it.text) }
        }
    }

    /** Contrast-stretches (and optionally binarises) a cell crop so faint pen strokes become clear dark ink on white. */
    private fun prep(src: Bitmap, binarize: Boolean): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val g = IntArray(w * h)
        val hist = IntArray(256)
        for (i in px.indices) {
            val c = px[i]
            val v = (((c shr 16) and 255) * 299 + ((c shr 8) and 255) * 587 + (c and 255) * 114) / 1000
            g[i] = v
            hist[v]++
        }
        val total = w * h
        var acc = 0
        var lo = 0
        while (lo < 255 && acc + hist[lo] < total * 0.03) { acc += hist[lo]; lo++ }
        acc = 0
        var hi = 255
        while (hi > 0 && acc + hist[hi] < total * 0.5) { acc += hist[hi]; hi-- }
        if (hi - lo < 20) hi = (lo + 20).coerceAtMost(255)
        val out = IntArray(w * h)
        for (i in g.indices) {
            var v = ((g[i] - lo) * 255 / (hi - lo)).coerceIn(0, 255)
            if (binarize) v = if (v < 150) 0 else 255
            out[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val pad = 40
        val bm = Bitmap.createBitmap(w + 2 * pad, h + 2 * pad, Bitmap.Config.ARGB_8888)
        bm.eraseColor(android.graphics.Color.WHITE)
        bm.setPixels(out, 0, w, pad, pad, w, h)
        return bm
    }

    private fun cropValue(bm: Bitmap, rect: Rect, spec: HprcReadSpec, row: HRow, col: HCol, recognizer: TextRecognizer): String? {
        val l = rect.left.coerceIn(0, bm.width - 1)
        val t = rect.top.coerceIn(0, bm.height - 1)
        val r = rect.right.coerceIn(l + 1, bm.width)
        val b = rect.bottom.coerceIn(t + 1, bm.height)
        val w = r - l
        val h = b - t
        if (w < 24 || h < 24) return null
        return try {
            val crop = Bitmap.createBitmap(bm, l, t, w, h)
            val scale = (220f / h).coerceIn(1f, 3f)
            val scaled = Bitmap.createScaledBitmap(crop, (w * scale).toInt(), (h * scale).toInt(), true)
            for (binarize in listOf(false, true)) {
                val img = prep(scaled, binarize)
                val res = Tasks.await(recognizer.process(InputImage.fromBitmap(img, 0)), 4, TimeUnit.SECONDS)
                val words = res.textBlocks.flatMap { it.lines }
                    .filter { !it.text.contains('(') && !it.text.contains(')') }
                    .flatMap { it.elements }
                    .map { HprcText.normalizeDigits(it.text).trim() }
                val v: String? = if (spec.cat.isNumeric) {
                    val nums = words.mapNotNull { HprcText.fixNumber(it) }
                    val joined = if (nums.size >= 2 && nums.all { it.length == 1 && it[0].isDigit() }) nums.joinToString("") else nums.lastOrNull()
                    val fm = HprcSpec.fullMarks(spec.cat, spec.cls, row, col)
                    if (joined != null && row.kind == 1 && fm != null && joined.toDoubleOrNull() == fm && nums.size == 1) null else joined
                } else {
                    words.firstNotNullOfOrNull { HprcText.fixGrade(it) }
                }
                if (v != null) return v
            }
            null
        } catch (e: Exception) {
            null
        }
    }
}
