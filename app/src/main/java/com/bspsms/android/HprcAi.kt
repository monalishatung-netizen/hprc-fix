package com.bspsms.android

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.max
import kotlin.math.min

/** Settings of the optional online reader. The teacher's own API key is stored on this phone only. */
data class HprcAiConfig(
    val enabled: Boolean = false,
    val provider: String = "gemini",   // "gemini" (free key) | "claude" (paid key)
    val apiKey: String = "",
    val model: String = ""
) {
    val ready: Boolean get() = enabled && apiKey.isNotBlank()
    val effectiveModel: String get() = model.ifBlank { defaultModel(provider) }

    companion object {
        fun defaultModel(provider: String) = if (provider == "gemini") "gemini-3.5-flash" else "claude-sonnet-5-5"

        fun load(ctx: Context): HprcAiConfig {
            val p = ctx.getSharedPreferences("hprc_ai", Context.MODE_PRIVATE)
            return HprcAiConfig(
                enabled = p.getBoolean("enabled", false),
                provider = p.getString("provider", "gemini") ?: "gemini",
                apiKey = p.getString("apiKey", "") ?: "",
                model = p.getString("model", "") ?: ""
            )
        }

        fun save(ctx: Context, c: HprcAiConfig) {
            ctx.getSharedPreferences("hprc_ai", Context.MODE_PRIVATE).edit()
                .putBoolean("enabled", c.enabled).putString("provider", c.provider)
                .putString("apiKey", c.apiKey.trim()).putString("model", c.model.trim()).apply()
        }
    }
}

/** Sends the captured page photo to a vision model and turns its JSON answer into the same cells the OCR reader produces. */
object HprcAiReader {

    private fun jpegBase64(src: Bitmap): String {
        val maxEdge = 1500
        val scale = min(1f, maxEdge.toFloat() / max(src.width, src.height))
        val bm = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        val bos = ByteArrayOutputStream()
        bm.compress(Bitmap.CompressFormat.JPEG, 85, bos)
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }

    private fun prompt(cls: String, register: Boolean, hint: Set<HCat>): String {
        val sb = StringBuilder()
        sb.append("You read a photo of a page of a West Bengal school student's HPRC (Holistic Progress Report Card) book. ")
        sb.append("Values are HANDWRITTEN inside printed tables. Reply with ONLY one JSON object, no markdown, no explanation.\n")
        sb.append("The page may show several tables (for example FORMATIVE above SUMMATIVE). Recognise each visible table from its printed heading ")
        sb.append("and return only the tables that are visible. Use ONLY the row keys and column keys listed below; return only rows that are printed on the page.\n\n")
        // only describe the tables the quick offline pass saw on this page (Formative and Summative share a page)
        val cats = if (hint.isEmpty()) HCat.values().toList() else HCat.values().filter { c ->
            c in hint || ((c == HCat.FORMATIVE || c == HCat.SUMMATIVE) && (HCat.FORMATIVE in hint || HCat.SUMMATIVE in hint))
        }
        for (cat in cats) {
            sb.append("== ").append(cat.name).append(" ==\n")
            sb.append("row keys: ").append(HprcSpec.rows(cat, cls, true).joinToString("; ") { "${it.key}=${it.label}" }).append("\n")
            sb.append("column keys: ").append(HprcSpec.cols(cat, register).joinToString("; ") { "${it.key}=${it.label}" }).append("\n")
            when (cat) {
                HCat.FORMATIVE -> sb.append("values: handwritten marks (number, decimals allowed), \"AB\" if absent. OMIT empty boxes completely. ")
                    .append("In the Art & Work and Health & Physical Education rows each box ALSO has a PRINTED full-marks number such as 10(১০) or 15(১৫): that printed number is NOT a value - read only the handwriting below it.\n")
                HCat.SUMMATIVE -> sb.append("values: handwritten marks, \"AB\" if absent. OMIT empty boxes. Ignore the Total and Percentage columns and printed numbers like 15(১৫).\n")
                HCat.LPCD -> {
                    sb.append("values: handwritten words. For each row choose the closest option of that row, copied exactly, or \"\" if empty:\n")
                    HprcSpec.lpcdRows.forEach { r -> sb.append("  ").append(r.key).append(": ").append(HprcSpec.lpcdOptions[r.key].orEmpty().joinToString(" | ")).append("\n") }
                }
                HCat.BCO -> sb.append("values: a handwritten grade A, B, C or D, or \"\" if empty.\n")
                HCat.DPLS -> sb.append(if (register) "values: handwritten remark text, or \"\".\n" else "values: a handwritten grade A, B, C or D, or \"\" if empty. Columns are Class-V .. Class-VIII.\n")
            }
            sb.append("\n")
        }
        sb.append("Mark limits: classes I-IV: formative 20 (Art/Health 10); summative 20/30/50 (Art/Health 10/15/25). ")
        sb.append("Classes V-VIII: formative 30 (Art/Health 15); summative 30/50/70 (Art/Health 15/25/35). The column header prints \"Marks 20\" or \"Marks 30\". ")
        sb.append("The Excel is for class ").append(cls).append(". Look carefully at digits (1 vs 7, 0 vs 6, 4 vs 9, 3 vs 8, 2 vs 7). ")
        sb.append("If a value is above its limit or you are not sure, give your best reading and list it in \"unsure\".\n\n")
        sb.append("Reply with COMPACT JSON on one line (no spaces, no line breaks). Leave out every empty box, every unreadable-empty row and the \"unsure\" key when it is empty, so the answer stays short. JSON format:\n")
        sb.append("{\"header_marks\": 20 or 30 or null, \"tables\":[{\"category\":\"FORMATIVE\",\"rows\":{\"L1\":{\"F1A\":\"20\",\"F1B\":\"18\"}}}], \"unsure\":[\"FORMATIVE|L1|F1B\"]}\n")
        sb.append("\"header_marks\" is the number printed after \"Marks\" in the first marks column header. \"unsure\" entries are CATEGORY|rowKey|columnKey.")
        return sb.toString()
    }

    private fun post(url: String, headers: Map<String, String>, body: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 20000
            c.readTimeout = 55000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 429) throw Exception("Free limit reached for now (too many requests or daily limit). Wait a little or try tomorrow - OCR still works.")
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).let { o -> o.optJSONObject("error")?.optString("message") ?: text } }.getOrDefault(text)
                throw Exception("HTTP $code: ${msg.take(160)}")
            }
            return text
        } finally {
            c.disconnect()
        }
    }

    /** One request to the chosen provider; returns the model's text. imageB64 may be null for a text-only test. */
    fun callModel(cfg: HprcAiConfig, prompt: String, imageB64: String?): String {
        if (cfg.provider == "gemini") {
            fun send(fast: Boolean): String {
                val parts = JSONArray()
                if (imageB64 != null) parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", imageB64)))
                parts.put(JSONObject().put("text", prompt))
                val gen = JSONObject().put("responseMimeType", "application/json").put("temperature", 0).put("maxOutputTokens", 4000)
                if (fast) gen.put("thinkingConfig", JSONObject().put("thinkingLevel", "low"))
                val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts))).put("generationConfig", gen)
                val url = "https://generativelanguage.googleapis.com/v1beta/models/${cfg.effectiveModel}:generateContent?key=" + URLEncoder.encode(cfg.apiKey.trim(), "UTF-8")
                val res = JSONObject(post(url, emptyMap(), body.toString()))
                val ps = res.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                    ?: throw Exception("empty reply")
                return (0 until ps.length()).joinToString("") { ps.optJSONObject(it)?.optString("text").orEmpty() }
            }
            // "low" thinking makes newer Gemini models much faster; older models reject the field, so retry plainly
            return try { send(imageB64 != null) } catch (e: Exception) {
                if (imageB64 != null && e.message?.contains("HTTP 400") == true) send(false) else throw e
            }
        }
        val content = JSONArray()
        if (imageB64 != null) {
            content.put(JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", imageB64)))
        }
        content.put(JSONObject().put("type", "text").put("text", prompt))
        val body = JSONObject().put("model", cfg.effectiveModel).put("max_tokens", 6000)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", content)))
        val res = JSONObject(post("https://api.anthropic.com/v1/messages", mapOf("x-api-key" to cfg.apiKey.trim(), "anthropic-version" to "2023-06-01"), body.toString()))
        val arr = res.optJSONArray("content") ?: throw Exception("empty reply")
        return (0 until arr.length()).joinToString("") { arr.optJSONObject(it)?.optString("text").orEmpty() }
    }

    /** Quick key/model check for the settings screen. Returns "OK ..." or an error text. */
    fun test(cfg: HprcAiConfig): String = try {
        val t = callModel(cfg, "Reply with the single word OK.", null)
        "OK - " + t.trim().take(40)
    } catch (e: Exception) {
        "Error: ${e.message}"
    }

    fun read(bmp: Bitmap, cls: String, register: Boolean, cfg: HprcAiConfig, hint: Set<HCat> = emptySet()): Pair<Map<HCat, HprcReadResult>, String> = try {
        val text = callModel(cfg, prompt(cls, register, hint), jpegBase64(bmp))
        val m = parse(text, cls, register)
        m to (if (m.isEmpty()) "AI found no table on this photo" else "")
    } catch (e: Exception) {
        emptyMap<HCat, HprcReadResult>() to "AI error: ${e.message?.take(140)}"
    }

    private fun parse(raw: String, cls: String, register: Boolean): Map<HCat, HprcReadResult> {
        val a = raw.indexOf('{')
        val b = raw.lastIndexOf('}')
        if (a < 0 || b <= a) throw Exception("no JSON in the reply")
        val o = JSONObject(raw.substring(a, b + 1))
        val unsure = HashSet<String>()
        o.optJSONArray("unsure")?.let { arr -> for (i in 0 until arr.length()) unsure.add(arr.optString(i).uppercase()) }
        val lower = when (o.optInt("header_marks", 0)) { 20 -> true; 30 -> false; else -> null }
        val tables = o.optJSONArray("tables") ?: JSONArray()
        val out = LinkedHashMap<HCat, HprcReadResult>()
        for (i in 0 until tables.length()) {
            val t = tables.optJSONObject(i) ?: continue
            val cat = HCat.values().firstOrNull { it.name.equals(t.optString("category"), true) } ?: continue
            val specRows = HprcSpec.rows(cat, cls, true)
            val cols = HprcSpec.cols(cat, register)
            val rowsObj = t.optJSONObject("rows") ?: continue
            val rowKeys = ArrayList<String>()
            val values = LinkedHashMap<String, String>()
            val unc = HashSet<String>()
            val keyIt = rowsObj.keys()
            while (keyIt.hasNext()) {
                val rk = keyIt.next()
                val row = specRows.firstOrNull { it.key.equals(rk, true) } ?: continue
                rowKeys.add(row.key)
                val cells = rowsObj.optJSONObject(rk) ?: continue
                for (c in cols) {
                    val rawV = cells.optString(c.key, "").trim()
                    if (rawV.isEmpty() || rawV.equals("null", true)) continue
                    val cellId = "${row.key}|${c.key}"
                    var flag = unsure.contains("${cat.name}|${row.key}|${c.key}".uppercase())
                    val v: String? = when {
                        cat.isNumeric -> HprcText.fixNumber(rawV)
                        cat == HCat.LPCD -> {
                            val m = HprcText.matchOption(rawV, HprcSpec.lpcdOptions[row.key].orEmpty())
                            if (m != null && m.second >= 0.5) { if (m.second < 0.8) flag = true; m.first } else { flag = true; rawV }
                        }
                        cat == HCat.DPLS && register -> rawV
                        else -> HprcText.fixGrade(rawV)
                    }
                    if (v == null) continue
                    values[cellId] = v
                    if (flag) unc.add(cellId)
                }
            }
            if (rowKeys.isEmpty()) continue
            rowKeys.sortBy { k -> specRows.indexOfFirst { it.key == k } }
            out[cat] = HprcReadResult(true, "AI", values, unc, true, rowKeys, cols.map { it.key }, if (cat.isNumeric) lower else null)
        }
        return out
    }
}
