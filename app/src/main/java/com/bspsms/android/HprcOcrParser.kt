package com.bspsms.android

import com.google.mlkit.vision.text.Text
import java.security.MessageDigest
import java.util.Locale

data class HprcParsedPageResult(
    val pageSignature: String,
    val detectedPageNumber: Int?,
    val detectedSections: Set<String>,
    val studentName: String,
    val rollNo: String,
    val studentCode: String,
    val className: String,
    val section: String,
    val academicYear: String,
    val medium: String,
    val formativeMarks: Map<String, String>,
    val summativeMarks: Map<String, String>,
    val lpcdResponses: Map<String, String>,
    val bcoResponses: Map<String, String>,
    val dplsResponses: Map<String, String>,
    val remarks: String,
    val uncertainFields: List<HprcUncertainField>
) {
    val hasUsefulData: Boolean
        get() = studentName.isNotBlank() ||
            rollNo.isNotBlank() ||
            studentCode.isNotBlank() ||
            formativeMarks.isNotEmpty() ||
            summativeMarks.isNotEmpty() ||
            lpcdResponses.isNotEmpty() ||
            bcoResponses.isNotEmpty() ||
            dplsResponses.isNotEmpty() ||
            remarks.isNotBlank() ||
            uncertainFields.isNotEmpty()
}

object HprcOcrParser {

    private val SUBJECT_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("\\bbengali\\b|\\b1st\\s*lang(?:uage)?\\b|\\bfirst\\s*lang(?:uage)?\\b|\\bben\\b|বাংলা", RegexOption.IGNORE_CASE) to "Bengali",
        Regex("\\benglish\\b|\\b2nd\\s*lang(?:uage)?\\b|\\bsecond\\s*lang(?:uage)?\\b|\\beng\\b", RegexOption.IGNORE_CASE) to "English",
        Regex("environment\\s*(?:&|and)\\s*geo|\\bgeography\\b", RegexOption.IGNORE_CASE) to "Geography",
        Regex("environment\\s*(?:&|and)\\s*hist|\\bhistory\\b", RegexOption.IGNORE_CASE) to "History",
        Regex("\\bour\\s*env\\w*|\\benvironment\\b|\\bevs\\b|\\bparibesh\\b|পরিবেশ", RegexOption.IGNORE_CASE) to "Our Environment",
        Regex("\\bphysical\\s*sci\\w*|\\bphys\\.?\\s*sci\\w*", RegexOption.IGNORE_CASE) to "Physical Science",
        Regex("\\blife\\s*sci\\w*", RegexOption.IGNORE_CASE) to "Life Science",
        Regex("\\bscience\\b", RegexOption.IGNORE_CASE) to "Science",
        Regex("\\bmath(?:s|ematics)?\\b|\\bganit\\b|\\barithmetic\\b|গণিত", RegexOption.IGNORE_CASE) to "Mathematics",
        Regex("\\bhealth\\b|\\bphysical\\s*ed\\w*|\\bswasthya\\b", RegexOption.IGNORE_CASE) to "Health & Physical Ed.",
        Regex("\\bart\\b|\\bwork\\s*ed\\w*|\\bdrawing\\b|\\bcraft\\b|\\bmusic\\b", RegexOption.IGNORE_CASE) to "Art & Work Ed.",
        Regex("\\bsanskrit\\b", RegexOption.IGNORE_CASE) to "Sanskrit",
        Regex("\\bhindi\\b", RegexOption.IGNORE_CASE) to "Hindi",
        Regex("\\bcomputer\\b|\\bict\\b", RegexOption.IGNORE_CASE) to "Computer",
        Regex("\\bability\\s*to\\s*communicat\\w*", RegexOption.IGNORE_CASE) to "Ability to Communicate",
        Regex("\\bability\\s*to\\s*correlat\\w*", RegexOption.IGNORE_CASE) to "Ability to Correlate",
        Regex("\\bproblem\\s*solv\\w*", RegexOption.IGNORE_CASE) to "Problem Solving"
    )

    private val FORMATIVE_INDICATORS: List<Pair<Regex, String>> = listOf(
        Regex("participation|participat", RegexOption.IGNORE_CASE) to "Participation",
        Regex("question|experiment|inquiry|curiosity", RegexOption.IGNORE_CASE) to "Questioning & Experimentation",
        Regex("interpret|applicat|understand", RegexOption.IGNORE_CASE) to "Interpretation & Application",
        Regex("empathy|co[-\\s]?operat|teamwork", RegexOption.IGNORE_CASE) to "Empathy & Cooperation",
        Regex("aesthetic|creative|expression", RegexOption.IGNORE_CASE) to "Aesthetic & Creative Expression"
    )

    private val LPCD_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("literacy|reading|writing|listen", RegexOption.IGNORE_CASE) to "Literacy & Comprehension",
        Regex("problem|critical|reason", RegexOption.IGNORE_CASE) to "Problem Solving",
        Regex("co[-\\s]?operat|collaborat|team", RegexOption.IGNORE_CASE) to "Cooperation & Sharing",
        Regex("discipline|punctual|regular|clean|hygiene", RegexOption.IGNORE_CASE) to "Discipline & Cleanliness",
        Regex("creativ|curios|initiative", RegexOption.IGNORE_CASE) to "Creativity & Curiosity"
    )

    private val BCO_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("part\\s*[-:]?\\s*a|self\\s*awareness|emotional|social\\s*skill", RegexOption.IGNORE_CASE) to "Part A (Social & Emotional)",
        Regex("part\\s*[-:]?\\s*b|co[-\\s]?curricular|sports|cultural|library|club", RegexOption.IGNORE_CASE) to "Part B (Co-Curricular)",
        Regex("attendance|working\\s*days|present", RegexOption.IGNORE_CASE) to "Attendance Observation",
        Regex("conduct|behaviour|behavior|attitude", RegexOption.IGNORE_CASE) to "Behaviour & Conduct"
    )

    fun normalizeDigits(input: String): String {
        val bn = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val idx = bn.indexOf(ch)
            if (idx >= 0) sb.append(('0'.code + idx).toChar()) else sb.append(ch)
        }
        return sb.toString()
    }

    fun parseMlKitText(
        visionText: Text,
        currentStudentLocalId: String,
        currentStudentLabel: String
    ): HprcParsedPageResult {
        val rawFull = visionText.text.orEmpty()
        val normalizedFull = normalizeDigits(rawFull)

        // Rebuild spatially ordered horizontal lines using bounding boxes so multi-column tables stay row-aligned
        val lineEntries = visionText.textBlocks
            .flatMap { it.lines }
            .mapNotNull { line ->
                val txt = normalizeDigits(line.text).replace(Regex("\\s+"), " ").trim()
                if (txt.isBlank()) null else Triple(line.boundingBox?.top ?: 0, line.boundingBox?.left ?: 0, txt)
            }
            .sortedWith(compareBy<Triple<Int, Int, String>> { it.first / 26 }.thenBy { it.second })

        val mergedRows = mutableListOf<String>()
        var currentBand = Int.MIN_VALUE
        val currentRowParts = mutableListOf<String>()
        for ((top, _, txt) in lineEntries) {
            if (currentBand == Int.MIN_VALUE || kotlin.math.abs(top - currentBand) <= 22) {
                if (currentBand == Int.MIN_VALUE) currentBand = top
                currentRowParts.add(txt)
            } else {
                mergedRows.add(currentRowParts.joinToString(" | "))
                currentRowParts.clear()
                currentRowParts.add(txt)
                currentBand = top
            }
        }
        if (currentRowParts.isNotEmpty()) mergedRows.add(currentRowParts.joinToString(" | "))

        val sections = linkedSetOf<String>()
        if (Regex("summative", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull)) sections.add("Summative")
        if (Regex("formative", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull)) sections.add("Formative")
        if (Regex("\\blpcd\\b|literacy.*problem|qualitative\\s+indicator", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull)) {
            sections.add("LPCD")
        }
        val dplsPage = Regex("\\bdpls\\b|developmental\\s+profile|life\\s+skills", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull)
        val lpcdPage = Regex("\\blpcd\\b|(?<![A-Za-z])(?:POI|AOI|PA|EA|FOA|LG|SLD)(?![A-Za-z])", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull)
        val bcoPage = Regex("\\bbco\\b|co[-\\s]?curricular|teacher.?s?\\s+overall\\s+perception", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull)
        val registerPage = Regex("\\bhprc\\b|holistic.*progress|progress.*register", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull)
        if (Regex("\\bbco\\b|co[-\\s]?curricular|part\\s*[-:]?\\s*a.*part\\s*[-:]?\\s*b", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull)) {
            sections.add("BCO")
        }

        // Student metadata extraction (father/mother/school names are never accepted as the student name)
        val studentName = extractStudentName(normalizedFull)

        val rollNo = extractRegexGroup(
            normalizedFull,
            listOf(
                Regex("(?<![A-Za-z])Roll\\s*(?:No\\.?|Number|#)?\\s*[:\\-]?\\s*([0-9]{1,3})(?![0-9])", RegexOption.IGNORE_CASE),
                Regex("(?<![A-Za-z])Roll(?![A-Za-z])\\s*[:\\-]\\s*([0-9A-Za-z\\-]{1,8})", RegexOption.IGNORE_CASE)
            )
        ).trim()

        val studentCode = extractRegexGroup(
            normalizedFull,
            listOf(
                Regex("(?:Student\\s*(?:Code|ID)|BSP\\s*ID|Unique\\s*ID)\\s*[:\\-]\\s*([0-9]{6,18})", RegexOption.IGNORE_CASE)
            )
        ).trim()

        val className = extractRegexGroup(
            normalizedFull,
            listOf(
                Regex("\\bClass\\b\\s*[:\\-]\\s*([IVX]{1,4}|PP|Pre[-\\s]?Primary|[0-9]{1,2})", RegexOption.IGNORE_CASE)
            )
        ).trim().uppercase(Locale.US)

        val section = extractRegexGroup(
            normalizedFull,
            listOf(
                Regex("\\bSection\\b\\s*[:\\-]\\s*([A-Za-z0-9]{1,4})\\b", RegexOption.IGNORE_CASE)
            )
        ).trim().uppercase(Locale.US)

        val academicYear = extractRegexGroup(
            normalizedFull,
            listOf(
                Regex("(?:Academic\\s*Year|Session)\\s*[:\\-]\\s*(20\\d{2})", RegexOption.IGNORE_CASE)
            )
        ).trim()

        val medium = extractRegexGroup(
            normalizedFull,
            listOf(
                Regex("\\bMedium\\b\\s*[:\\-]\\s*(Bengali|English|Hindi|Urdu|Nepali|Santhali)", RegexOption.IGNORE_CASE)
            )
        ).trim()

        val detectedPageNumber = extractRegexGroup(
            normalizedFull,
            listOf(Regex("\\bPage\\s*[:\\-#]?\\s*([1-6])\\b", RegexOption.IGNORE_CASE))
        ).toIntOrNull()

        val summativeMarks = LinkedHashMap<String, String>()
        val formativeMarks = LinkedHashMap<String, String>()
        val lpcdResponses = LinkedHashMap<String, String>()
        val bcoResponses = LinkedHashMap<String, String>()
        val dplsResponses = LinkedHashMap<String, String>()
        val uncertainFields = mutableListOf<HprcUncertainField>()

        // Zone is tracked row by row (headings switch the zone) instead of once per page
        var zone: String? = if (sections.size == 1) sections.first() else null
        val metaLabelRow = Regex(
            "\\b(?:student(?:'s)?\\s*name|name|roll(?:\\s*(?:no|number))?|class|section|session|academic\\s*year|medium|father|mother|guardian|d\\.?o\\.?b|date\\s*of\\s*birth|school|udise|student\\s*(?:code|id))\\b\\s*[:\\-]",
            RegexOption.IGNORE_CASE
        )

        for (rowText in mergedRows) {
            val cleanRow = rowText.replace("|", " ").replace(Regex("\\s+"), " ").trim()
            if (cleanRow.length < 3) continue
            if (Regex("grand\\s*total|full\\s*marks|\\bf\\.?m\\.?\\b|signature|headmaster", RegexOption.IGNORE_CASE).containsMatchIn(cleanRow)) {
                continue
            }

            val lowerRow = cleanRow.lowercase(Locale.US)
            when {
                Regex("\\bsummative\\b").containsMatchIn(lowerRow) -> zone = "Summative"
                Regex("\\bformative\\b").containsMatchIn(lowerRow) -> zone = "Formative"
                Regex("\\blpcd\\b|qualitative\\s+indicator").containsMatchIn(lowerRow) -> zone = "LPCD"
                Regex("\\bbco\\b|co[-\\s]?curricular").containsMatchIn(lowerRow) -> zone = "BCO"
            }
            // Student detail rows (Name:, Roll:, Class:, Father:, ...) never contain marks
            if (metaLabelRow.containsMatchIn(cleanRow)) continue

            val summativeOk = zone == null || zone == "Summative"
            val formativeOk = zone == null || zone == "Formative"
            var recorded = false

            // 1. Subject row (Summative numeric marks or Formative grades)
            val matchedSubjPair = SUBJECT_PATTERNS.firstOrNull { it.first.containsMatchIn(cleanRow) }
            if (matchedSubjPair != null) {
                val matchedSubj = matchedSubjPair.second
                val tail = cleanRow.replace(matchedSubjPair.first, " ").trim()
                val rawTokens = tail.split(Regex("\\s+")).filter { it.isNotBlank() }

                val validNums = mutableListOf<String>()
                val uncertainTokens = mutableListOf<String>()
                val gradeTokens = mutableListOf<String>()

                for (tok in rawTokens) {
                    val cleanTok = tok.trim(',', ';', ':', '.', '(', ')', '[', ']')
                    if (cleanTok.isBlank()) continue
                    when {
                        Regex("^\\d{1,2}(?:\\.\\d)?$").matches(cleanTok) -> {
                            val v = cleanTok.toDoubleOrNull()
                            if (v != null && v <= 100.0) {
                                validNums.add(cleanTok)
                            } else {
                                uncertainTokens.add(cleanTok)
                            }
                        }
                        // Grades are printed in capitals; lowercase letters are ordinary words
                        Regex("^[A-D][+]?$").matches(cleanTok) -> {
                            gradeTokens.add(cleanTok)
                        }
                        // Typical OCR confusion like 1O, l8, O5, I2, 2O, ?
                        Regex("^(?:[0-9]+[OIlSBG]|[OIl]+[0-9]+|\\?+|--\\?|\\d{3,})$").matches(cleanTok) -> {
                            uncertainTokens.add(cleanTok)
                        }
                    }
                }

                // Do NOT guess when ambiguous tokens appear on a subject row
                if (uncertainTokens.isNotEmpty() && summativeOk) {
                    uncertainFields.add(
                        HprcUncertainField(
                            studentLocalId = currentStudentLocalId,
                            studentLabel = currentStudentLabel,
                            section = "Summative",
                            fieldKey = "$matchedSubj|T1",
                            rawOcrText = cleanRow,
                            candidateValue = validNums.firstOrNull() ?: "",
                            reason = "Unclear OCR token(s): ${uncertainTokens.joinToString(", ")}"
                        )
                    )
                }

                if (validNums.isNotEmpty() && summativeOk) {
                    // Filter out repeated F.M. pairs if 6+ numbers like [20, 17, 30, 26, 50, 44]
                    val obtNums = if (validNums.size >= 6 &&
                        validNums[0] in setOf("15", "20") &&
                        validNums[2] in setOf("25", "30") &&
                        validNums[4] in setOf("50", "70")
                    ) {
                        listOfNotNull(validNums.getOrNull(1), validNums.getOrNull(3), validNums.getOrNull(5), validNums.getOrNull(6))
                    } else {
                        validNums
                    }
                    obtNums.getOrNull(0)?.let { summativeMarks["$matchedSubj|T1"] = it }
                    obtNums.getOrNull(1)?.let { summativeMarks["$matchedSubj|T2"] = it }
                    obtNums.getOrNull(2)?.let { summativeMarks["$matchedSubj|T3"] = it }
                    obtNums.getOrNull(3)?.let { summativeMarks["$matchedSubj|TOTAL"] = it }
                    sections.add("Summative")
                    recorded = true
                } else if (formativeOk) {
                    val slotMatches = Regex("(?i)F([1-3])([ABC])\\s*[|:=\\-]?\\s*([ABCD])").findAll(cleanRow).toList()
                    if (slotMatches.isNotEmpty()) {
                        slotMatches.forEach { m -> formativeMarks["$matchedSubj|F${m.groupValues[1]}${m.groupValues[2].uppercase(Locale.US)}"] = m.groupValues[3].uppercase(Locale.US) }
                        sections.add("Formative")
                        recorded = true
                    } else if (gradeTokens.isNotEmpty()) {
                        gradeTokens.getOrNull(0)?.let { formativeMarks["$matchedSubj|T1"] = it }
                        gradeTokens.getOrNull(1)?.let { formativeMarks["$matchedSubj|T2"] = it }
                        gradeTokens.getOrNull(2)?.let { formativeMarks["$matchedSubj|T3"] = it }
                        sections.add("Formative")
                        recorded = true
                    }
                }
            }
            // A row that already produced a subject value must not also feed other sections
            if (recorded) continue

            // 2. Formative indicators
            val matchedFormPair = FORMATIVE_INDICATORS.firstOrNull { it.first.containsMatchIn(cleanRow) }
            if (matchedFormPair != null && formativeOk) {
                val matchedForm = matchedFormPair.second
                val tokens = extractGradesOrMarks(stripLabel(cleanRow, matchedFormPair.first))
                if (tokens.isNotEmpty()) {
                    tokens.getOrNull(0)?.let { formativeMarks["$matchedForm|T1"] = it }
                    tokens.getOrNull(1)?.let { formativeMarks["$matchedForm|T2"] = it }
                    tokens.getOrNull(2)?.let { formativeMarks["$matchedForm|T3"] = it }
                    sections.add("Formative")
                    continue
                } else if (zone == "Formative") {
                    uncertainFields.add(
                        HprcUncertainField(
                            studentLocalId = currentStudentLocalId,
                            studentLabel = currentStudentLabel,
                            section = "Formative",
                            fieldKey = "$matchedForm|T1",
                            rawOcrText = cleanRow,
                            reason = "Indicator found without clear A/B/C/D grade or numeric score"
                        )
                    )
                }
            }


        }

        // DPLS uses a different skill-grid layout: preserve the printed skill label and
        // the A/B/C/D grade instead of forcing it into the LPCD/BCO indicator list.
        if (dplsPage || (registerPage && Regex("developmental|life skills", RegexOption.IGNORE_CASE).containsMatchIn(normalizedFull))) {
            for (row in mergedRows) {
                val clean = row.replace(Regex("\\s+"), " ").trim()
                if (clean.isBlank() || Regex("signature|class teacher|head teacher|parent|date|dpls|developmental profile", RegexOption.IGNORE_CASE).containsMatchIn(clean)) continue
                val grade = Regex("(?<![A-Za-z])([ABCD])(?:\\+)?(?![A-Za-z])", RegexOption.IGNORE_CASE).findAll(clean).lastOrNull()?.groupValues?.get(1)?.uppercase(Locale.US) ?: continue
                val normalizedRow = clean.lowercase(Locale.US).replace(Regex("[^a-z]"), "")
                val canonicalSkill = HprcDplsSkills.ordered.firstOrNull { skill ->
                    val alternatives = when (skill) {
                        "Conflict Resolution / Problem Solving Skills" -> listOf("conflictresolution", "problemsolving")
                        "Assertiveness Skill / Positive Attitude" -> listOf("assertiveness", "positiveattitude")
                        else -> listOf(skill.lowercase(Locale.US).replace(Regex("[^a-z]"), ""))
                    }
                    alternatives.any { it.length >= 6 && normalizedRow.contains(it) }
                }
                if (canonicalSkill != null) dplsResponses["$canonicalSkill|T1"] = grade
            }
            if (dplsResponses.isNotEmpty()) sections.add("DPLS")
        }

        // LPCD's seven printed codes are retained verbatim. Where OCR preserves table
        // cell boundaries ("|"), each following cell maps to the corresponding phase.
        if (lpcdPage) {
            val lpcdCodes = listOf("POI", "AOI", "PA", "EA", "FOA", "LG", "SLD")
            for (row in mergedRows) {
                val code = lpcdCodes.firstOrNull { Regex("(?<![A-Za-z])${it}(?![A-Za-z])", RegexOption.IGNORE_CASE).containsMatchIn(row) } ?: continue
                val cells = row.split("|").map { it.trim() }.filter { it.isNotBlank() }
                val labelIndex = cells.indexOfFirst { Regex("(?<![A-Za-z])${code}(?![A-Za-z])", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                val values = if (labelIndex >= 0) cells.drop(labelIndex + 1) else emptyList()
                val cleanValues = values.filterNot { Regex("^(POI|AOI|PA|EA|FOA|LG|SLD)$", RegexOption.IGNORE_CASE).matches(it) }
                when {
                    cleanValues.size >= 3 -> cleanValues.take(3).forEachIndexed { i, value -> lpcdResponses["$code|T${i + 1}"] = value }
                    cleanValues.size == 1 -> {
                        val phase = when {
                            Regex("1st|first|phase\\s*1", RegexOption.IGNORE_CASE).containsMatchIn(row) -> "T1"
                            Regex("2nd|second|phase\\s*2", RegexOption.IGNORE_CASE).containsMatchIn(row) -> "T2"
                            Regex("3rd|third|phase\\s*3", RegexOption.IGNORE_CASE).containsMatchIn(row) -> "T3"
                            else -> "T1"
                        }
                        lpcdResponses["$code|$phase"] = cleanValues.first()
                    }
                    else -> {
                        val tail = row.replace(Regex("(?<![A-Za-z])${code}(?![A-Za-z])", RegexOption.IGNORE_CASE), " ").trim(' ', ':', '-')
                        if (tail.isNotBlank()) lpcdResponses["$code|T1"] = tail
                    }
                }
            }
            if (lpcdResponses.keys.any { it.substringBefore("|") in setOf("POI", "AOI", "PA", "EA", "FOA", "LG", "SLD") }) sections.add("LPCD")
        }

        // BCO's ten item labels are not hard-coded: preserve the actual printed label
        // found in each row, map A/B/C/D grades to three phases, and keep the overall
        // teacher perception as its own field. This avoids inventing unknown item names.
        if (bcoPage) {
            var insideBcoSection = false
            for (row in mergedRows) {
                if (Regex("\\bbco\\b|co[-\\s]?curricular", RegexOption.IGNORE_CASE).containsMatchIn(row)) {
                    insideBcoSection = true
                    if (Regex("^\\s*(bco|co[-\\s]?curricular)\\s*$", RegexOption.IGNORE_CASE).matches(row.trim())) continue
                } else if (Regex("\\b(formative|summative|lpcd|dpls)\\b", RegexOption.IGNORE_CASE).containsMatchIn(row)) {
                    insideBcoSection = false
                }
                val overall = Regex("teacher.?s?\\s+overall\\s+perception|overall\\s+perception", RegexOption.IGNORE_CASE).containsMatchIn(row)
                if (!insideBcoSection && !overall) continue
                if (Regex("signature|class teacher|head teacher|parent", RegexOption.IGNORE_CASE).containsMatchIn(row) && !overall) continue
                val grades = Regex("(?<![A-Za-z])([ABCD])(?![A-Za-z])", RegexOption.IGNORE_CASE).findAll(row).map { it.groupValues[1].uppercase(Locale.US) }.toList()
                if (grades.isEmpty()) continue
                val label = if (overall) "Teacher's Overall Perception" else {
                    row.split("|").map { it.trim() }.firstOrNull { cell ->
                        cell.length >= 3 && !Regex("(?<![A-Za-z])([ABCD])(?![A-Za-z])", RegexOption.IGNORE_CASE).containsMatchIn(cell) &&
                            !Regex("1st|2nd|3rd|phase|grade", RegexOption.IGNORE_CASE).containsMatchIn(cell)
                    }?.replace(Regex("\\s+"), " ")?.trim(' ', ':', '-') ?: ""
                }
                if (label.isBlank()) continue
                if (overall) {
                    bcoResponses["Teacher's Overall Perception|T1"] = grades.last()
                } else if (grades.size >= 3) {
                    grades.take(3).forEachIndexed { i, grade -> bcoResponses["$label|T${i + 1}"] = grade }
                } else {
                    val phase = when {
                        Regex("1st|first|phase\\s*1", RegexOption.IGNORE_CASE).containsMatchIn(row) -> "T1"
                        Regex("2nd|second|phase\\s*2", RegexOption.IGNORE_CASE).containsMatchIn(row) -> "T2"
                        Regex("3rd|third|phase\\s*3", RegexOption.IGNORE_CASE).containsMatchIn(row) -> "T3"
                        else -> "T1"
                    }
                    bcoResponses["$label|$phase"] = grades.last()
                }
            }
            if (bcoResponses.isNotEmpty()) sections.add("BCO")
        }

        val remarks = extractRegexGroup(
            normalizedFull,
            listOf(
                Regex("(?:Teacher(?:'s)?\\s*Remarks?|General\\s*Remarks?|Observation)\\s*[:\\-]\\s*([^\n\r]{4,140})", RegexOption.IGNORE_CASE)
            )
        ).trim()

        val sigInput = "$studentName|$rollNo|$detectedPageNumber|${summativeMarks.entries}|${formativeMarks.entries}|${lpcdResponses.entries}|${bcoResponses.entries}|${dplsResponses.entries}"
        val signature = sha256Short(sigInput)

        return HprcParsedPageResult(
            pageSignature = signature,
            detectedPageNumber = detectedPageNumber,
            detectedSections = sections,
            studentName = studentName,
            rollNo = rollNo,
            studentCode = studentCode,
            className = className,
            section = section,
            academicYear = academicYear,
            medium = medium,
            formativeMarks = formativeMarks,
            summativeMarks = summativeMarks,
            lpcdResponses = lpcdResponses,
            bcoResponses = bcoResponses,
            dplsResponses = dplsResponses,
            remarks = remarks,
            uncertainFields = uncertainFields
        )
    }

    private fun extractRegexGroup(text: String, patterns: List<Regex>): String {
        for (rx in patterns) {
            val m = rx.find(text)
            if (m != null && m.groupValues.size > 1) {
                val valStr = m.groupValues[1].trim()
                if (valStr.isNotBlank()) return valStr
            }
        }
        return ""
    }

    private val NAME_EXCLUDE_LINE = Regex(
        "father|mother|guardian|parent|school|teacher|head\\s*master|headmistress|principal",
        RegexOption.IGNORE_CASE
    )
    private val NAME_CUT = Regex(
        "(?i)\\b(?:father|mother|guardian|roll|class|section|session|medium|dob|date|code)\\b"
    )

    private fun cutName(raw: String): String =
        raw.split(NAME_CUT)[0].trim().trimEnd('.', '-', ':', ' ')

    /** Student name only: lines about father/mother/guardian/school/teacher are ignored. */
    private fun extractStudentName(fullText: String): String {
        val lines = fullText.split('\n', '\r').map { it.trim() }.filter { it.isNotBlank() }
        val primary = Regex(
            "(?:Student(?:'s|\u2019s)?\\s*Name|Name\\s*of\\s*(?:the\\s*)?Student)\\s*[:\\-]?\\s*([A-Za-z][A-Za-z .'\u2019]{2,48})",
            RegexOption.IGNORE_CASE
        )
        val secondary = Regex(
            "(?<![\\w'\u2019])Name\\s*[:\\-]\\s*([A-Za-z][A-Za-z .'\u2019]{2,48})",
            RegexOption.IGNORE_CASE
        )
        for (line in lines) {
            val m = primary.find(line) ?: continue
            val cleaned = cutName(m.groupValues[1])
            if (cleaned.length >= 3) return cleaned
        }
        for (line in lines) {
            if (NAME_EXCLUDE_LINE.containsMatchIn(line)) continue
            val m = secondary.find(line) ?: continue
            val cleaned = cutName(m.groupValues[1])
            if (cleaned.length >= 3) return cleaned
        }
        return ""
    }

    /** Removes the matched row label (and "Part A/B") so label letters are never read as grades. */
    private fun stripLabel(row: String, labelRegex: Regex): String =
        row.replace(labelRegex, " ")
            .replace(Regex("(?i)\\bpart\\s*[-:]?\\s*[ab]\\b"), " ")

    private fun extractGradesOrMarks(line: String): List<String> {
        val tokens = line.split(Regex("[\\s,;:|]+")).filter { it.isNotBlank() }
        val result = mutableListOf<String>()
        for (t in tokens) {
            val clean = t.trim('(', ')', '[', ']', '.')
            when {
                // Grades are capital letters; lowercase "a", "b", "c", "d" are ordinary words
                Regex("^[A-D][+]?$").matches(clean) -> result.add(clean)
                Regex("^\\d{1,2}(?:\\.\\d)?$").matches(clean) -> {
                    val v = clean.toDoubleOrNull()
                    if (v != null && v <= 100.0) result.add(clean)
                }
            }
        }
        return result
    }

    private fun sha256Short(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest(input.toByteArray())
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }
}


/** Dedicated entry point for the full-page HPRC Register layout. It deliberately parses
 * the whole page in one pass and retains every detected section; it does not reuse the
 * individual-card selection/filtering path. The shared low-level recognizers keep field
 * naming consistent across both workflows. */
object HprcRegisterOcrParser {
    /**
     * Register pages are processed as a full-page document, not as a selected category.
     * A register-specific preflight requires multiple section anchors before accepting the
     * shared low-level field extraction result. This avoids treating an ordinary single
     * HPRC card as a whole-register scan. Exact cell geometry remains form-version dependent.
     */
    fun parseMlKitText(
        visionText: Text,
        currentStudentLocalId: String,
        currentStudentLabel: String
    ): HprcParsedPageResult? {
        val raw = HprcOcrParser.normalizeDigits(visionText.text.orEmpty())
        val anchors = listOf(
            Regex("""formative""", RegexOption.IGNORE_CASE),
            Regex("""summative""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:lpcd|poi|aoi|pa|ea|foa|lg|sld)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bbco\b|teacher.?s\s+overall\s+perception""", RegexOption.IGNORE_CASE),
            Regex("""\bdpls\b|developmental\s+profile|life\s+skills""", RegexOption.IGNORE_CASE),
            Regex("""roll\s*(?:no|number)|student\s*name|class""", RegexOption.IGNORE_CASE)
        )
        val matchedAnchors = anchors.count { it.containsMatchIn(raw) }
        if (matchedAnchors < 2) return null

        val parsed = HprcOcrParser.parseMlKitText(visionText, currentStudentLocalId, currentStudentLabel)
        val detectedSections = parsed.detectedSections
        val categoryCount = listOf("Formative", "Summative", "LPCD", "BCO", "DPLS").count { it in detectedSections }
        // A register may omit a category for a particular class; it must nevertheless show
        // at least two distinct section families or a student identity plus one family.
        val hasIdentity = parsed.rollNo.isNotBlank() || parsed.studentName.isNotBlank() || parsed.studentCode.isNotBlank()
        if (categoryCount < 2 && !(hasIdentity && categoryCount >= 1)) return null
        return parsed.copy(detectedSections = detectedSections + "HPRC Register")
    }
}
