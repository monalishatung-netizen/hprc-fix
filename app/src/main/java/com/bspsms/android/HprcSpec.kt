package com.bspsms.android

import java.util.Locale

/** The five HPRC evaluation categories. */
enum class HCat(val label: String, val bn: String) {
    FORMATIVE("Formative", "ফর্মেটিভ"),
    SUMMATIVE("Summative", "সামেটিভ"),
    LPCD("LPCD", "LPCD"),
    BCO("BCO", "BCO"),
    DPLS("DPLS", "DPLS");

    /** LPCD / BCO / DPLS hold words or A-D grades, Formative / Summative hold numbers. */
    val isNumeric: Boolean get() = this == FORMATIVE || this == SUMMATIVE
}

/** One printed row of an HPRC page (a subject / item / skill). kind = 1 for Art & Work Ed / Health & PE (half marks). */
data class HRow(val key: String, val label: String, val rx: Regex, val kind: Int = 0)

/** One column of an HPRC page. term = 1..3 for phases/terms, 0 when the column has no term. */
data class HCol(val key: String, val label: String, val term: Int)

object HprcSpec {
    private val I = RegexOption.IGNORE_CASE

    val classes = listOf("I", "II", "III", "IV", "V", "VI", "VII", "VIII")

    fun isLower(cls: String) = cls.uppercase(Locale.ROOT) in setOf("I", "II", "III", "IV")

    /** "Class V", "5", "v" -> "V". Returns "" when unknown. */
    fun normalizeClass(raw: String): String {
        val t = raw.uppercase(Locale.ROOT).replace("CLASS", "").replace(Regex("[^IVX0-9]"), "")
        if (t.isEmpty()) return ""
        val num = t.toIntOrNull()
        if (num != null) return classes.getOrNull(num - 1) ?: ""
        return if (t in classes) t else ""
    }

    // ---------------------------------------------------------------- subjects (Formative / Summative)
    private val L1 = HRow("L1", "1st Language", Regex("1st\\s*lang|first\\s*lang|\\bbengali\\b", I))
    private val L2 = HRow("L2", "2nd Language", Regex("2nd\\s*lang|second\\s*lang|\\benglish\\b", I))
    private val L3 = HRow("L3", "3rd Language", Regex("3rd\\s*lang|third\\s*lang|hindi|sanskrit|santali|urdu|nepali", I))
    private val MATH = HRow("MATH", "Mathematics", Regex("mathem|\\bmaths?\\b", I))
    private val SCI = HRow("SCI", "Science", Regex("\\bscience\\b", I))
    private val GEO = HRow("GEO", "Geography", Regex("geograph", I))
    private val HIS = HRow("HIS", "History", Regex("histor", I))
    private val ENV = HRow("ENV", "Our Environment", Regex("our\\s*env|environ", I))
    private val ART = HRow("ART", "Art & Work Education", Regex("^\\s*art\\b|\\bart\\s*(&|and)|work\\s*ed", I), kind = 1)
    private val HEALTH = HRow("HEALTH", "Health & Physical Education", Regex("^\\s*health|health\\s*(&|and)", I), kind = 1)

    /** Subjects printed for a class. Class I-IV: Our Environment; Class V-VIII: Science, Geography, History. */
    fun subjectRows(cls: String, register: Boolean = false): List<HRow> = when {
        register -> listOf(L1, L2, L3, MATH, SCI, GEO, HIS, ENV, ART, HEALTH)
        isLower(cls) -> listOf(L1, L2, MATH, ENV, ART, HEALTH)
        else -> listOf(L1, L2, L3, MATH, SCI, GEO, HIS, ART, HEALTH)
    }

    // ---------------------------------------------------------------- LPCD / BCO / DPLS items
    val lpcdRows: List<HRow> = listOf(
        HRow("POI", "Pattern of intelligence", Regex("pattern|intellig", I)),
        HRow("AOI", "Area of interest", Regex("area\\s*of|interest", I)),
        HRow("PA", "Positive attitude", Regex("positive\\s*att|attitude", I)),
        HRow("EA", "Exceptional ability", Regex("exception|ability", I)),
        HRow("FOA", "Features of anxiety", Regex("feature|anxiety", I)),
        HRow("LG", "Learning gaps", Regex("learning\\s*gap|gaps", I)),
        HRow("SLD", "Specific learning difficulties", Regex("specific|difficult", I))
    )

    val bcoRows: List<HRow> = listOf(
        HRow("SA", "Self awareness", Regex("self\\s*aware", I)),
        HRow("CS", "Communication skill", Regex("communicat", I)),
        HRow("CT", "Collaborative thinking / Classification", Regex("collaborat|classif", I)),
        HRow("EL", "Experiential learning skill", Regex("experien", I)),
        HRow("CR", "Critical thinking", Regex("critical", I)),
        HRow("CA", "Computational / Analytical thinking", Regex("computat|analytic", I)),
        HRow("PS", "Problem solving ability / Drawing effective conclusion", Regex("problem\\s*solv|effective\\s*concl", I)),
        HRow("DM", "Decision making skills", Regex("decision", I)),
        HRow("CP", "Creative presentation skill", Regex("creative\\s*pres|presentation", I)),
        HRow("AA", "Aesthetic appreciation", Regex("aesthetic", I)),
        HRow("TP", "Teacher's perception (Overall)", Regex("teacher|perception|overall", I))
    )

    val dplsRows: List<HRow> = listOf(
        HRow("LIS", "Listening skill", Regex("listening", I)),
        HRow("COM", "Communication skill", Regex("communicat", I)),
        HRow("EMP", "Empathy skill", Regex("empath", I)),
        HRow("COO", "Co-operation skill", Regex("co-?\\s*operat", I)),
        HRow("CON", "Conversation skill", Regex("conversat", I)),
        HRow("FRI", "Friendship skill", Regex("friendship", I)),
        HRow("CRP", "Conflict resolution / Problem solving skills", Regex("conflict|resolution", I)),
        HRow("STR", "Stress coping skill", Regex("stress", I)),
        HRow("DEC", "Decision making skill", Regex("decision", I)),
        HRow("INT", "Interpersonal skill", Regex("interpers", I)),
        HRow("ORG", "Organisational skill", Regex("organi[sz]", I)),
        HRow("EMO", "Emotion control skill", Regex("emotion", I)),
        HRow("RES", "Respect skill", Regex("respect", I)),
        HRow("ASS", "Assertiveness skill / Positive attitude", Regex("assertive", I)),
        HRow("LEA", "Leadership", Regex("leader", I))
    )

    fun rows(cat: HCat, cls: String, register: Boolean = false): List<HRow> = when (cat) {
        HCat.FORMATIVE, HCat.SUMMATIVE -> subjectRows(cls, register)
        HCat.LPCD -> lpcdRows
        HCat.BCO -> bcoRows
        HCat.DPLS -> dplsRows
    }

    // ---------------------------------------------------------------- columns
    private val dplsClassCols = listOf(HCol("V", "Class V", 0), HCol("VI", "Class VI", 0), HCol("VII", "Class VII", 0), HCol("VIII", "Class VIII", 0))

    fun cols(cat: HCat, register: Boolean = false): List<HCol> = when (cat) {
        HCat.FORMATIVE -> (1..3).flatMap { t -> listOf("A", "B", "C").map { l -> HCol("F$t$l", "F$t$l", t) } }
        HCat.SUMMATIVE -> listOf(HCol("SE1", "1st S.E.", 1), HCol("SE2", "2nd S.E.", 2), HCol("SE3", "3rd S.E.", 3))
        HCat.LPCD, HCat.BCO -> listOf(HCol("P1", "1st Phase", 1), HCol("P2", "2nd Phase", 2), HCol("P3", "3rd Phase", 3))
        HCat.DPLS -> if (register) listOf(HCol("REM", "Remarks", 0)) else dplsClassCols
    }

    // ---------------------------------------------------------------- marks
    /** Full marks of one numeric cell, or null when not numeric. */
    fun fullMarks(cat: HCat, cls: String, row: HRow, col: HCol): Double? {
        val lower = isLower(cls)
        return when (cat) {
            HCat.FORMATIVE -> if (row.kind == 1) (if (lower) 10.0 else 15.0) else (if (lower) 20.0 else 30.0)
            HCat.SUMMATIVE -> {
                val i = (col.term - 1).coerceIn(0, 2)
                val base = if (lower) listOf(20.0, 30.0, 50.0) else listOf(30.0, 50.0, 70.0)
                val art = if (lower) listOf(10.0, 15.0, 25.0) else listOf(15.0, 25.0, 35.0)
                if (row.kind == 1) art[i] else base[i]
            }
            else -> null
        }
    }

    fun summativeGrandMax(cls: String, rows: List<HRow>): Double =
        rows.sumOf { r -> (1..3).sumOf { t -> fullMarks(HCat.SUMMATIVE, cls, r, HCol("SE$t", "", t)) ?: 0.0 } }

    // ---------------------------------------------------------------- LPCD dropdown vocabulary (from the LPCD tool)
    val lpcdOptions: Map<String, List<String>> = mapOf(
        "POI" to listOf("Word Smart", "Number Smart", "Picture Smart", "Music Smart", "Body Smart", "People Smart", "Self Smart"),
        "AOI" to listOf(
            "Music - Instrumental, Vocal", "Clay modelling, pottery", "Drawing, Painting, sketching, Animation", "Dancing",
            "Gardening", "Acting /Playing in a drama", "Knitting, Sewing", "Woodwork", "Photography", "Quiz", "Creative writing",
            "Recitation/Declamation", "Interest in specific topic of any subject", "Games / Sports / Yoga", "Reading fiction",
            "Debate/Extempore", "Nature study/Travelling", "Philately", "Cooking", "Sculpting/ Calligraphy",
            "Learning Foreign Language", "Any other area of interest explored"
        ),
        "PA" to listOf(
            "Self-disciplined/organised", "Open minded", "Cooperative with classmates, Supportive/ Helpful to friends.",
            "Very good listener", "Punctual", "Responsible for work done", "Curious / Inquisitive", "Respectful to others",
            "Goal oriented attitude", "Critical thinker", "Attentive during lessons", "Friendly attitude", "Interested in learning",
            "Sincere in work", "Hard working/Diligent in learning", "Persevering", "Motivating others", "Exploring possibilities",
            "Honest", "Effective note taker", "Collaborative and communicative", "Resilient", "Innovative and Creative",
            "Shows leadership & skills", "Compassionate & courteous"
        ),
        "EA" to listOf(
            "Adaptable in difficult situation", "Any manifested ability of CWSN", "Empathetic/empathic", "Self-motivated",
            "Gifted children / Needs academic challenges", "Effectively manages time, resource and energy"
        ),
        "FOA" to listOf(
            "NA", "Academic anxiety in English/ Mathematics /History etc.", "Anxiety to attend school regularly",
            "Anxiety to appear test/ examination /evaluation", "Anxiety to interact with friends/classmates."
        ),
        "LG" to listOf(
            "Writing habit", "Handwriting", "Spelling & punctuation marks", "Pronunciation", "Reading comprehension",
            "Conceptual understanding of Mathematical problem", "Practice of Mathematics", "Calculation of +ve & -ve number",
            "Syntax in English", "Understanding historical events by time and place",
            "Drawing pictures of L.SC/P.SC/ Geometry / Geography", "Map pointing", "Awareness about Health & Sanitation",
            "Remembering mathematical formula", "Sequence of chronological events"
        ),
        "SLD" to listOf(
            "NA", "Dyslexia: Learning disorder in reading", "Dysgraphia: Learning disorder in writing",
            "Dyscalculia: Learning disorder in math."
        )
    )

    val grades = listOf("A", "B", "C", "D")

    /** Allowed values for a pick-list cell, or empty when the cell is free (marks / remarks). */
    fun optionsFor(cat: HCat, rowKey: String, colKey: String): List<String> = when (cat) {
        HCat.LPCD -> lpcdOptions[rowKey].orEmpty()
        HCat.BCO -> grades
        HCat.DPLS -> if (colKey == "REM") emptyList() else grades
        else -> emptyList()
    }

    /** Portal subject text ("Bengali", "Mathematics") -> printed row, or null. */
    fun matchSubject(text: String, cls: String, register: Boolean = false): HRow? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val rows = subjectRows(cls, register)
        return rows.firstOrNull { it.rx.containsMatchIn(t) }
            ?: rows.firstOrNull { it.label.equals(t, true) }
    }

    fun cellKey(cat: HCat, rowKey: String, colKey: String) = "${cat.name}|$rowKey|$colKey"
}

/** Text clean-up helpers shared by the scanner and the portal mapping. */
object HprcText {
    fun normalizeDigits(input: String): String {
        val bn = charArrayOf('০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯')
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val idx = bn.indexOf(ch)
            if (idx >= 0) sb.append(('0'.code + idx).toChar()) else sb.append(ch)
        }
        return sb.toString()
    }

    /** Handwritten mark -> "27", "12.5" or "AB"; null when it does not look like a mark. */
    fun fixNumber(raw: String): String? {
        val t = normalizeDigits(raw).trim().trim { !it.isLetterOrDigit() && it != '.' }
        if (t.isEmpty() || t.length > 6) return null
        if (t.equals("AB", true) || t.equals("ABS", true)) return "AB"
        val sb = StringBuilder()
        var digits = 0
        for (c in t) {
            when (c) {
                in '0'..'9' -> { sb.append(c); digits++ }
                '.' -> sb.append('.')
                'O', 'o', 'D', 'Q' -> { sb.append('0'); digits++ }
                'l', 'I', '|', 'i' -> { sb.append('1'); digits++ }
                'S', 's' -> { sb.append('5'); digits++ }
                'B' -> { sb.append('8'); digits++ }
                'Z', 'z' -> { sb.append('2'); digits++ }
                else -> return null
            }
        }
        val s = sb.toString()
        return if (digits >= 1 && Regex("^\\d{1,3}(\\.\\d{1,2})?$").matches(s)) s else null
    }

    /** Handwritten grade -> "A".."D" or null. */
    fun fixGrade(raw: String): String? {
        val t = raw.trim().trim('.', ',', ':', ';', '-', '_', '|').uppercase(Locale.ROOT)
        return when (t) {
            "A", "4" -> "A"
            "B", "8", "13", "3" -> "B"
            "C", "(", "<", "G" -> "C"
            "D", "0", "O", "P" -> "D"
            else -> null
        }
    }

    private fun squash(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")

    private fun lev(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val tmp = prev; prev = cur; cur = tmp
        }
        return prev[b.length]
    }

    /** Best vocabulary entry for handwritten text, with a 0..1 score. */
    fun matchOption(raw: String, options: List<String>): Pair<String, Double>? {
        val q = squash(raw)
        if (q.length < 3 || options.isEmpty()) return null
        var best: Pair<String, Double>? = null
        for (o in options) {
            val s = squash(o)
            val score = when {
                s == q -> 1.0
                s.contains(q) || q.contains(s) -> 0.85 * minOf(q.length, s.length).toDouble() / maxOf(q.length, s.length)
                else -> 1.0 - lev(q, s).toDouble() / maxOf(q.length, s.length)
            }
            if (best == null || score > best.second) best = o to score
        }
        return best
    }
}
