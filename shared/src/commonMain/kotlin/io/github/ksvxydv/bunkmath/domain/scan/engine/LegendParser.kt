package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.LegendCourseEntry
import io.github.ksvxydv.bunkmath.domain.scan.SubjectNameNormalizer
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord

/** Output of coordinate-based legend and faculty-key parsing for a single chart. */
data class ParsedLegend(
    val courses: Map<String, LegendCourseEntry>,
    val facultyByInitials: Map<String, String>,
    val instructorBySubjectName: Map<String, String> = emptyMap(),
) {
    /** Exact then case-insensitive faculty lookup (supports mixed-case keys like `ShS`). */
    fun lookupFaculty(rawKey: String?): String? {
        val clean = rawKey?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        facultyByInitials[clean]?.let { return it }
        return facultyByInitials.entries.firstOrNull { (k, _) ->
            k.equals(clean, ignoreCase = true)
        }?.value
    }

    /** Returns the canonical key matching [rawKey] case-insensitively, or `null`. */
    fun findFacultyKey(rawKey: String?): String? {
        val clean = rawKey?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (clean in facultyByInitials) return clean
        return facultyByInitials.keys.firstOrNull { it.equals(clean, ignoreCase = true) }
    }

    /** Looks up a default instructor from a code-less `FACULTY DIRECTORY` by fuzzy subject name. */
    fun lookupInstructorForSubject(subjectName: String): String? {
        if (subjectName.isBlank() || instructorBySubjectName.isEmpty()) return null
        instructorBySubjectName[subjectName.trim()]?.let { return it }
        return instructorBySubjectName.entries.firstOrNull { (subj, _) ->
            SubjectNameNormalizer.areEquivalent(subj, subjectName)
        }?.value
    }
}

/**
 * Strictly coordinate-based legend and faculty-key parser.
 *
 * Supports:
 * - Two-column split legends (e.g. MNNIT CSE/EE/ECE and PIE Lectures-left / Practicals-right)
 *   split by interior vertical rules or large X-gaps so wrapped names never interleave.
 * - Mixed separators (`=`, ` = `, `= `, `:`).
 * - Mixed-case faculty keys (`ShS=Dr. Shantanu Srivastava`).
 * - `FACULTY DIRECTORY :` footers (`Automata Theory: Dr. Ranvijay (RAN)`,
 *   `Object Oriented Prog.: Dr. K. Sowjanya (KSO)`, `Computer Arch.: SHB`).
 * - Stops cleanly before trailing roll-number / student-count tables.
 */
object LegendParser {

    private val COURSE_CODE_START = Regex("""^([A-Z]{2,4}\d{5})\b""")
    private val ROLL_TABLE_HEADER = Regex("""\broll\s*number\b|\bs\.\s*no\.\b|\bsections?\b.*\broll\b""", RegexOption.IGNORE_CASE)
    private val ROLL_ROW_START = Regex("""^section\s+[a-z0-9]\b.*\bto\b""", RegexOption.IGNORE_CASE)

    /** Matches a faculty key declaration such as `KSO: Dr. K. Sowjanya` or `ShS=Dr. Shantanu Srivastava`. */
    private val FACULTY_ENTRY_START = Regex(
        """\b([A-Z][A-Za-z]{1,3})\s*[:=]\s*((?:Dr|Prof|Mr|Ms|Mrs|Er|Sh|Smt)\.?\b)""",
    )
    private val FACULTY_LINE_START = Regex(
        """^[A-Z][A-Za-z]{1,3}\s*[:=]\s*(?:Dr|Prof|Mr|Ms|Mrs|Er|Sh|Smt)\.?\b""",
    )
    private val FACULTY_DIRECTORY_HEADER = Regex(
        """^\s*faculty\s+directory\s*:?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val SUBJECT_DIR_ENTRY = Regex(
        """^([A-Za-z][A-Za-z0-9 .&/-]{2,60}?)\s*:\s*(.+)$""",
    )
    private val PAREN_KEY_SUFFIX = Regex("""\(([A-Z][A-Za-z]{1,4})\)\s*$""")

    /** Matches weekly hour specs inside parens like `(4L, 2P)`, `(3L,1T)`, `(4L)`, `(2P)`. */
    private val HOURS_PAREN_REGEX = Regex("""\(\s*(\d+\s*[LTP](?:\s*,\s*\d+\s*[LTP])*)\s*\)""", RegexOption.IGNORE_CASE)
    private val HOURS_ITEM_REGEX = Regex("""(\d+)\s*([LTP])""", RegexOption.IGNORE_CASE)

    /** Matches section-to-instructor group entries inside or after legend parentheses. */
    private val SECTION_TOKEN_REGEX = Regex("""^[A-Z]{2,4}$""")

    /**
     * Parses all [regions] (below `tableBottom` on main/continuation pages and trailing legend-only
     * pages) into merged course legend entries, faculty dictionary, and optional subject-instructor map.
     */
    fun parse(regions: List<LegendRegion>): ParsedLegend {
        val rawCourses = LinkedHashMap<String, MutableLegendCourse>()
        val facultyMap = LinkedHashMap<String, String>()
        val subjectInstructorMap = LinkedHashMap<String, String>()

        for (region in regions) {
            val filteredWords = excludeRollNumberTables(region.words)
            if (filteredWords.isEmpty()) continue

            // Check if this region is a "FACULTY DIRECTORY" footer banner spanning horizontally.
            val fullLines = GridBuilder.joinWordsAsLines(filteredWords, yTolerance = 6.0)
            if (fullLines.any { FACULTY_DIRECTORY_HEADER.matches(it) }) {
                parseFacultyDirectoryRegion(filteredWords, facultyMap, subjectInstructorMap)
                continue
            }

            val columns = splitIntoCoordinateColumns(filteredWords, region)
            for (colWords in columns) {
                val lines = GridBuilder.joinWordsAsLines(colWords, yTolerance = 4.5)
                parseColumnLines(lines, rawCourses, facultyMap)
            }
        }

        // Normalize section-to-instructor maps using parsed faculty dictionary (including 1-char fuzzy match like RAMA->RAM).
        val courses = rawCourses.mapValues { (code, entry) ->
            val normalizedInstructors = entry.instructorBySection.mapValues { (_, rawInst) ->
                resolveFacultyInitial(rawInst, facultyMap) ?: rawInst
            }
            LegendCourseEntry(
                courseCode = code,
                name = entry.name?.trim()?.takeIf { it.isNotEmpty() },
                hoursByType = entry.hoursByType.toMap(),
                instructorBySection = normalizedInstructors,
            )
        }

        return ParsedLegend(
            courses = courses,
            facultyByInitials = facultyMap,
            instructorBySubjectName = subjectInstructorMap,
        )
    }

    /**
     * Parses a horizontal `FACULTY DIRECTORY :` footer strip where entries look like:
     * `Automata Theory: Dr. Ranvijay (RAN)`   `Computer Arch.: SHB`   `Object Oriented Prog.: Dr. K. Sowjanya (KSO)`
     */
    private fun parseFacultyDirectoryRegion(
        words: List<GeoWord>,
        facultyMap: MutableMap<String, String>,
        subjectInstructorMap: MutableMap<String, String>,
    ) {
        val lines = GridBuilder.groupWordsIntoLines(words, yTolerance = 6.0)
        val bodyWords = mutableListOf<GeoWord>()
        var sawHeader = false
        for (line in lines) {
            val text = line.joinToString(" ") { it.text }.trim()
            if (FACULTY_DIRECTORY_HEADER.matches(text)) {
                sawHeader = true
                continue
            }
            if (sawHeader || text.contains(":")) {
                bodyWords.addAll(line)
            }
        }
        if (bodyWords.isEmpty()) return

        // Cluster horizontally spaced directory items by large X-gap between words.
        val sortedByX = bodyWords.sortedBy { it.x0 }
        val medianGap = sortedByX.zipWithNext().map { (a, b) -> (b.x0 - a.x1).coerceAtLeast(0.0) }
            .sorted().let { if (it.isEmpty()) 8.0 else it[it.size / 2] }
        val splitGap = maxOf(18.0, medianGap * 2.8)

        val chunks = mutableListOf<MutableList<GeoWord>>()
        for (w in sortedByX) {
            val last = chunks.lastOrNull()
            val prevEnd = last?.maxOfOrNull { it.x1 } ?: 0.0
            if (last == null || w.x0 - prevEnd > splitGap) {
                chunks.add(mutableListOf(w))
            } else {
                last.add(w)
            }
        }

        for (chunk in chunks) {
            val entryText = GridBuilder.joinWordsAsLines(chunk, yTolerance = 5.0)
                .joinToString(" ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            val m = SUBJECT_DIR_ENTRY.matchEntire(entryText) ?: continue
            val subjectName = m.groupValues[1].trim()
            val rhsRaw = m.groupValues[2].trim().trimEnd(';', ',')
            if (subjectName.isEmpty() || rhsRaw.isEmpty()) continue

            val keyMatch = PAREN_KEY_SUFFIX.find(rhsRaw)
            if (keyMatch != null) {
                val key = keyMatch.groupValues[1].trim()
                val fullName = rhsRaw.substring(0, keyMatch.range.first).trim().trimEnd(';', ',')
                if (fullName.isNotEmpty()) {
                    facultyMap[key] = fullName
                    subjectInstructorMap[subjectName] = fullName
                }
            } else {
                subjectInstructorMap[subjectName] = rhsRaw
            }
        }
    }

    /** Stops scanning downward once a trailing roll-number / student-count table begins. */
    private fun excludeRollNumberTables(words: List<GeoWord>): List<GeoWord> {
        val lines = GridBuilder.groupWordsIntoLines(words, yTolerance = 4.5)
        var cutoffY = Double.MAX_VALUE
        for (line in lines) {
            val text = line.joinToString(" ") { it.text }.trim()
            if (ROLL_TABLE_HEADER.containsMatchIn(text) || ROLL_ROW_START.containsMatchIn(text)) {
                cutoffY = line.minOf { it.y0 } - 2.0
                break
            }
        }
        return if (cutoffY < Double.MAX_VALUE) {
            words.filter { it.cy < cutoffY }
        } else {
            words
        }
    }

    /**
     * Clusters legend words into vertical reading columns using interior vertical rules when
     * present, or the largest horizontal whitespace gap near the center of the region otherwise.
     */
    private fun splitIntoCoordinateColumns(
        words: List<GeoWord>,
        region: LegendRegion,
    ): List<List<GeoWord>> {
        val minX = words.minOf { it.x0 }
        val maxX = words.maxOf { it.x1 }
        val span = maxX - minX
        if (span < 120.0) return listOf(words)

        val minY = words.minOf { it.y0 }
        val maxY = words.maxOf { it.y1 }

        // Prefer an interior vertical ruling line spanning at least 45% of the legend height.
        val interiorXs = GridBuilder.snapValues(
            region.verticalSegments
                .filter { seg ->
                    val x = (seg.x0 + seg.x1) / 2.0
                    x > minX + 40.0 && x < maxX - 40.0 &&
                        seg.y0 <= maxY && seg.y1 >= minY &&
                        seg.dy >= maxOf(15.0, (maxY - minY) * 0.45)
                }
                .map { (it.x0 + it.x1) / 2.0 },
            tolerance = 3.0,
        )

        if (interiorXs.isNotEmpty()) {
            val boundaries = listOf(Double.NEGATIVE_INFINITY) + interiorXs + listOf(Double.POSITIVE_INFINITY)
            return (0 until boundaries.size - 1).mapNotNull { i ->
                val group = words.filter { w -> w.cx >= boundaries[i] && w.cx < boundaries[i + 1] }
                group.takeIf { it.isNotEmpty() }
            }
        }

        // No vertical rule: cluster X-intervals of words to find the largest gap near the middle (25%..75%).
        val intervals = words.map { it.x0 to it.x1 }.sortedBy { it.first }
        val merged = mutableListOf<Pair<Double, Double>>()
        for ((s, e) in intervals) {
            val last = merged.lastOrNull()
            if (last == null || s > last.second + 8.0) {
                merged.add(s to e)
            } else {
                merged[merged.lastIndex] = last.first to maxOf(last.second, e)
            }
        }

        var bestGap = 0.0
        var splitX: Double? = null
        for (i in 0 until merged.size - 1) {
            val gapStart = merged[i].second
            val gapEnd = merged[i + 1].first
            val gap = gapEnd - gapStart
            val mid = (gapStart + gapEnd) / 2.0
            if (gap > bestGap && mid in (minX + span * 0.25)..(minX + span * 0.75)) {
                bestGap = gap
                splitX = mid
            }
        }

        return if (splitX != null && bestGap >= 50.0) {
            val left = words.filter { it.cx < splitX }
            val right = words.filter { it.cx >= splitX }
            listOfNotNull(left.takeIf { it.isNotEmpty() }, right.takeIf { it.isNotEmpty() })
        } else {
            listOf(words)
        }
    }

    private fun parseColumnLines(
        lines: List<String>,
        courses: MutableMap<String, MutableLegendCourse>,
        faculty: MutableMap<String, String>,
    ) {
        val facultyBuffer = StringBuilder()
        var inFacultyBlock = false

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            // Handle a single line that contains multiple course entries side-by-side (e.g. unruled 2-col PIE legend).
            val courseMatches = Regex("""\b([A-Z]{2,4}\d{5})\s*[=:-]""").findAll(line).toList()
            if (courseMatches.size >= 2) {
                inFacultyBlock = false
                for (i in courseMatches.indices) {
                    val m = courseMatches[i]
                    val start = m.range.first
                    val end = if (i + 1 < courseMatches.size) courseMatches[i + 1].range.first else line.length
                    val sub = line.substring(start, end).trim()
                    parseCourseLine(sub, m.groupValues[1], courses)
                }
                continue
            }

            val courseMatch = COURSE_CODE_START.find(line)
            if (courseMatch != null) {
                inFacultyBlock = false
                parseCourseLine(line, courseMatch.groupValues[1], courses)
                continue
            }

            if (FACULTY_LINE_START.containsMatchIn(line) || FACULTY_ENTRY_START.containsMatchIn(line)) {
                inFacultyBlock = true
                if (facultyBuffer.isNotEmpty()) facultyBuffer.append(' ')
                facultyBuffer.append(line)
                continue
            }

            if (inFacultyBlock) {
                // Wrapped continuation of a faculty entry (e.g. "Dr. Aditya Anshul;" or "Dohare;").
                if (facultyBuffer.isNotEmpty()) facultyBuffer.append(' ')
                facultyBuffer.append(line)
            }
        }

        if (facultyBuffer.isNotEmpty()) {
            parseFacultyEntries(facultyBuffer.toString(), faculty)
        }
    }

    private fun parseFacultyEntries(
        text: String,
        target: MutableMap<String, String>,
    ) {
        // Normalize spaces and split strictly at `<INITIALS>:` or `<INITIALS>=` boundaries so wrapped names stay intact.
        // Supports mixed-case keys like `ShS=Dr. Shantanu Srivastava`.
        val normalized = text.replace(Regex("""\s+"""), " ").trim()
        val keyRegex = Regex("""\b([A-Z][A-Za-z]{1,3})\s*[:=]\s*""")
        val matches = keyRegex.findAll(normalized).toList()
        if (matches.isEmpty()) return

        for (i in matches.indices) {
            val m = matches[i]
            val rawKey = m.groupValues[1].trim()
            val key = if (rawKey.all { it.isUpperCase() }) rawKey.uppercase() else rawKey
            val valStart = m.range.last + 1
            val valEnd = if (i + 1 < matches.size) matches[i + 1].range.first else normalized.length
            val rawName = normalized.substring(valStart, valEnd)
                .trim()
                .trimEnd(';', ',', '.', ' ')
                .replace(Regex("""\s+"""), " ")
            if (rawName.isNotEmpty()) {
                target[key] = rawName
            }
        }
    }

    private fun parseCourseLine(
        line: String,
        courseCode: String,
        courses: MutableMap<String, MutableLegendCourse>,
    ) {
        val code = courseCode.uppercase()
        val entry = courses.getOrPut(code) { MutableLegendCourse() }

        // Extract text after the course code and optional '=', ':', or '-' separator.
        var remainder = line.substring(courseCode.length).trim()
        if (remainder.startsWith("=") || remainder.startsWith("-") || remainder.startsWith(":")) {
            remainder = remainder.substring(1).trim()
        }

        // Extract weekly hours from any `(4L, 2P)`, `(3L,1T)`, `(4L)`, `(2P)` parenthetical.
        val hoursMatch = HOURS_PAREN_REGEX.find(remainder)
        val hoursMap = if (hoursMatch != null) {
            HOURS_ITEM_REGEX.findAll(hoursMatch.groupValues[1]).mapNotNull { hm ->
                val count = hm.groupValues[1].toIntOrNull() ?: return@mapNotNull null
                val type = when (hm.groupValues[2].uppercase()) {
                    "L" -> ComponentType.LECTURE
                    "T" -> ComponentType.TUTORIAL
                    "P" -> ComponentType.LAB
                    else -> null
                } ?: return@mapNotNull null
                type to count
            }.toMap()
        } else {
            emptyMap()
        }

        for ((type, count) in hoursMap) {
            if (type !in entry.hoursByType) entry.hoursByType[type] = count
        }

        // Course title is the substring before the hours paren (or first '(' / trailing section block).
        val nameEnd = hoursMatch?.range?.first
            ?: remainder.indexOf('(').takeIf { it >= 0 }
            ?: remainder.length
        val candidateName = remainder.substring(0, nameEnd)
            .trim()
            .trimEnd('-', ' ')
            .replace(Regex("""\s+"""), " ")
        if (candidateName.isNotEmpty()) {
            // Prefer the non-"Lab" lecture name when both L and P entries exist in a split legend.
            val existingName = entry.name
            if (existingName == null || (existingName.endsWith("Lab", ignoreCase = true) && !candidateName.endsWith("Lab", ignoreCase = true))) {
                entry.name = candidateName
            }
        }

        // Parse section-to-instructor mapping strictly from the portion after the hours paren.
        val afterHours = if (hoursMatch != null) {
            remainder.substring(hoursMatch.range.last + 1).trim()
        } else {
            val openIdx = remainder.indexOf('(')
            if (openIdx >= 0) remainder.substring(openIdx).trim() else ""
        }
        if (afterHours.isNotEmpty()) {
            parseSectionInstructorMap(afterHours, entry.instructorBySection)
        }
    }

    /**
     * Parses section-to-instructor mappings like:
     * - `(CSA, CSB: VPS, CSC - SSH,)`
     * - `(CSA, CSB-SHB, CSC-SSS)`
     * - `(CSA, CSB, CSC-KK;)`
     * - `CSD-: KSO; CSE, CSF: RAM)`
     * - `CSD- PD, CSE, CSF: IND)`
     */
    private fun parseSectionInstructorMap(
        rawTail: String,
        target: MutableMap<String, String>,
    ) {
        val cleaned = rawTail
            .replace('(', ' ')
            .replace(')', ' ')
            .replace(';', ',')
            .replace(Regex("""[-:]+"""), " : ")
            .replace(Regex("""\s*,\s*"""), " , ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (!cleaned.contains(':')) return

        val tokens = cleaned.split(' ').filter { it.isNotEmpty() }
        val pendingSections = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val tok = tokens[i]
            when {
                tok == "," -> {
                    i++
                }
                tok == ":" -> {
                    val next = tokens.getOrNull(i + 1)
                    if (next != null && next != "," && next != ":" && SECTION_TOKEN_REGEX.matches(next.uppercase())) {
                        val instructor = next.uppercase()
                        for (sec in pendingSections) {
                            if (sec !in target) target[sec] = instructor
                        }
                        pendingSections.clear()
                        i += 2
                    } else if (next != null && next.matches(Regex("""^[A-Za-z]{2,5}$"""))) {
                        val instructor = next.uppercase()
                        for (sec in pendingSections) {
                            if (sec !in target) target[sec] = instructor
                        }
                        pendingSections.clear()
                        i += 2
                    } else {
                        i++
                    }
                }
                SECTION_TOKEN_REGEX.matches(tok.uppercase()) -> {
                    pendingSections.add(tok.uppercase())
                    i++
                }
                else -> {
                    i++
                }
            }
        }
    }

    /**
     * Exact match, case-insensitive match (e.g. `ShS`), or 1-character prefix/suffix fuzzy match
     * (e.g. `RAMA -> RAM`) against [faculty].
     */
    fun resolveFacultyInitial(raw: String, faculty: Map<String, String>): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed in faculty) return trimmed
        val ciExact = faculty.keys.firstOrNull { it.equals(trimmed, ignoreCase = true) }
        if (ciExact != null) return ciExact

        val up = trimmed.uppercase()
        if (up.length in 2..5) {
            val fuzzy = faculty.keys.filter { key ->
                val ku = key.uppercase()
                val lenDiff = kotlin.math.abs(ku.length - up.length)
                lenDiff == 1 && (up.startsWith(ku) || ku.startsWith(up) || up.endsWith(ku) || ku.endsWith(up))
            }
            if (fuzzy.size == 1) return fuzzy.single()
        }
        return null
    }

    private class MutableLegendCourse(
        var name: String? = null,
        val hoursByType: LinkedHashMap<ComponentType, Int> = LinkedHashMap(),
        val instructorBySection: LinkedHashMap<String, String> = LinkedHashMap(),
    )
}
