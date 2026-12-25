package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.DetectedSection
import io.github.ksvxydv.bunkmath.domain.scan.NormalizedBBox
import io.github.ksvxydv.bunkmath.domain.scan.ParsedBlock
import io.github.ksvxydv.bunkmath.domain.scan.Provenance
import io.github.ksvxydv.bunkmath.domain.scan.RoomNameSanitizer
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.SubjectNameNormalizer

/** Chart-wide vocabulary discovered purely from the document's cells and legend. */
data class DocumentVocabulary(
    val sections: Set<String>,
    val batches: Set<String>,
    val batchPrefixes: Set<String>,
    val isSingleSection: Boolean,
) {
    fun toDetectedSections(): List<DetectedSection> {
        if (sections.isEmpty()) return emptyList()
        val sortedSections = sections.sorted()
        val sortedBatches = batches.sorted()
        return sortedSections.map { sec ->
            DetectedSection(
                label = sec,
                code = sec,
                batches = sortedBatches,
            )
        }
    }
}

/** A parsed block bound to its resolved grid cell coordinates and column time slot. */
data class PositionedBlock(
    val dayOfWeek: Int,
    val dayLabel: String,
    val columnIndex: Int,
    val startTime: String,
    val endTime: String,
    val cellRef: String,
    val rawTail: String,
    val block: ParsedBlock,
)

/**
 * Pure-Kotlin cell block parser powered strictly by document-derived vocabulary.
 *
 * ZERO hardcoded course codes, room names, instructor initials, section names, or branch regexes.
 * Handles:
 * - Multi-block stacked cells inside a single cell box.
 * - Optional elective qualifiers, wrapped `(L)`/`(T)`/`(P)` tokens, double closing parens
 *   (`CSN13400(L))`), and stray unclosed opening parens (`AMN13250 (Elective1(L) FN1`).
 * - Dynamic section and batch discovery (replacing any LLM `detect` call).
 * - Fused section+room splitting (`CSEGS6` -> `CSE` + `GS6`) flagged [ScanFlag.FUSED_TOKEN].
 * - Generic batch-only lab detection (`BATCH_LAB_NO_SECTION`) without hardcoded branch prefixes.
 * - Exact vs. 1-char fuzzy faculty matching (`RAMA -> RAM`, [ScanFlag.FUZZY_INSTRUCTOR]) and
 *   no-legend-key trailing uppercase initials inference ([ScanFlag.INSTRUCTOR_INFERRED_NO_LEGEND_KEY]).
 */
object CellBlockParser {

    /**
     * Matches a course token with:
     * - Optional stray unclosed `(` and optional `Elective-1` qualifier
     * - Component type `(L)`/`(T)`/`(P)` OR batch-only practical marker `(P1)`/`(P2)`
     * - Optional extra `)` (`CSN13400(L))`)
     * - Optional fused batch suffix (`PIN13301(P)P1`, `PIN13102 (P)P1`)
     */
    private val COURSE_BLOCK_REGEX = Regex(
        """([A-Z]{2,4}\d{5})(?:\s+(\(?)\s*Elective\s*-?\s*\d*)?\s*\(\s*([A-Z])(\d+)?\s*\)(\)+)?([A-Za-z]\d{1,2})?""",
        RegexOption.IGNORE_CASE,
    )

    private val PURE_UPPER_ALPHA = Regex("""^[A-Z]{2,4}$""")
    private val PURE_UPPER_ALPHA_2_3 = Regex("""^[A-Z]{2,3}$""")
    private val PURE_ALPHA_2_5 = Regex("""^[A-Za-z]{2,5}$""")
    private val ALPHA_DIGIT_BATCH = Regex("""^([A-Z]{2,4})(\d{1,2})$""")
    private val RESERVED_NON_SECTIONS = setOf("LAB", "TUT", "LEC", "ROOM", "HRS", "TBA", "ALL")
    private val ROOM_PREFIX_LINE = Regex("""^(?:room|rm)\s*[:.]?\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val PROF_PREFIX_LINE = Regex("""^(?:prof|professor|dr|mr|ms|mrs|faculty|instructor)\s*[:.]?\s*(.+)$""", RegexOption.IGNORE_CASE)
    private val CODELESS_TYPE_SUFFIX = Regex("""\(\s*([LTP])\s*\)\s*$""", RegexOption.IGNORE_CASE)

    /**
     * Splits a cell's reading-order lines into `(leadingTailLines, courseSegments)` at course tokens.
     */
    fun splitCellLinesIntoSegments(lines: List<String>): Pair<List<String>, List<RawBlockSegment>> {
        if (lines.isEmpty()) return emptyList<String>() to emptyList()

        val joined = lines.joinToString("\n")
        val matches = COURSE_BLOCK_REGEX.findAll(joined).toList()
        if (matches.isEmpty()) {
            return lines to emptyList()
        }

        val leadingText = joined.substring(0, matches.first().range.first).trim()
        val leadingLines = leadingText
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val segments = ArrayList<RawBlockSegment>(matches.size)
        for (i in matches.indices) {
            val match = matches[i]
            val tokenText = joined.substring(match.range.first, match.range.last + 1)
            val tailStart = match.range.last + 1
            val tailEnd = if (i + 1 < matches.size) matches[i + 1].range.first else joined.length
            val tailLines = joined.substring(tailStart, tailEnd)
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            segments.add(RawBlockSegment(courseTokenText = tokenText, tailLines = tailLines))
        }

        return leadingLines to segments
    }

    /**
     * Pass 1: Dynamically discovers the chart's section and batch vocabulary from parsed legend
     * entries and stitched cell tails (never from roll-number tables or hardcoded lists).
     */
    fun discoverVocabulary(
        allSegments: List<RawBlockSegment>,
        legend: ParsedLegend,
    ): DocumentVocabulary {
        val sections = LinkedHashSet<String>()

        // 1. Seed from legend section-to-instructor mappings.
        for (course in legend.courses.values) {
            for (sec in course.instructorBySection.keys) {
                val up = sec.uppercase()
                if (isCandidateSectionToken(up, legend.facultyByInitials)) {
                    sections.add(up)
                }
            }
        }

        // 2. Discover from leading token of multi-token cell tails across the chart.
        val leadingCounts = LinkedHashMap<String, Int>()
        for (seg in allSegments) {
            val normalizedTail = normalizeTailSpacing(seg.tailLines.joinToString(" "))
            if (normalizedTail.isEmpty()) continue
            val rawTokens = tokenizeTail(normalizedTail)
            if (rawTokens.size >= 2) {
                val first = rawTokens[0].text.trimEnd(',', ';', '.').uppercase()
                if (isCandidateSectionToken(first, legend.facultyByInitials)) {
                    leadingCounts[first] = (leadingCounts[first] ?: 0) + 1
                }
            }
        }
        for ((tok, count) in leadingCounts) {
            if (count >= 2) {
                sections.add(tok)
            }
        }

        // Compute common alpha prefixes shared by >= 2 discovered sections (e.g., CS for CSA/CSB/CSC, EC for ECA/ECB).
        val batchPrefixes = LinkedHashSet<String>()
        if (sections.size >= 2) {
            val prefixCounts = LinkedHashMap<String, Int>()
            for (sec in sections) {
                if (sec.length >= 3) {
                    val p = sec.substring(0, sec.length - 1)
                    prefixCounts[p] = (prefixCounts[p] ?: 0) + 1
                }
            }
            for ((prefix, count) in prefixCounts) {
                if (count >= 2 && prefix.length >= 2) {
                    batchPrefixes.add(prefix)
                }
            }
        }

        // Collect lecture room tokens (so a room token on a lecture is never misclassified as a batch).
        val lectureRoomTokens = HashSet<String>()
        for (seg in allSegments) {
            val m = COURSE_BLOCK_REGEX.find(seg.courseTokenText) ?: continue
            if (m.groupValues[3].uppercase() == "L") {
                val tail = normalizeTailSpacing(seg.tailLines.joinToString(" "))
                for (tok in tokenizeTail(tail)) {
                    val clean = tok.text.trimEnd(',', ';', '.').uppercase()
                    if (clean.any { it.isDigit() }) {
                        lectureRoomTokens.add(clean)
                    }
                }
            }
        }

        // Discover batch tokens on LAB blocks in multi-section charts sharing a discovered section prefix.
        val batches = LinkedHashSet<String>()
        if (sections.size >= 2 && batchPrefixes.isNotEmpty()) {
            for (seg in allSegments) {
                val m = COURSE_BLOCK_REGEX.find(seg.courseTokenText) ?: continue
                if (m.groupValues[3].uppercase() != "P") continue
                val tail = normalizeTailSpacing(seg.tailLines.joinToString(" "))
                val rawTokens = tokenizeTail(tail)
                if (rawTokens.size == 1) {
                    val clean = rawTokens[0].text.trimEnd(',', ';', '.').uppercase()
                    val bm = ALPHA_DIGIT_BATCH.matchEntire(clean)
                    if (bm != null && bm.groupValues[1] in batchPrefixes && clean !in lectureRoomTokens) {
                        batches.add(clean)
                    }
                }
            }
        }

        return DocumentVocabulary(
            sections = sections,
            batches = batches,
            batchPrefixes = batchPrefixes,
            isSingleSection = sections.size <= 1,
        )
    }

    /**
     * Pass 2: Parses a single stitched [RawBlockSegment] into a [PositionedBlock] using the
     * chart's discovered [vocabulary] and coordinate-parsed [legend].
     */
    fun parseSegment(
        segment: RawBlockSegment,
        cell: RawCellDraft,
        startTime: String,
        endTime: String,
        vocabulary: DocumentVocabulary,
        legend: ParsedLegend,
        tableFlags: Set<ScanFlag> = emptySet(),
    ): PositionedBlock? {
        val m = COURSE_BLOCK_REGEX.find(segment.courseTokenText) ?: return null

        val courseCode = m.groupValues[1].uppercase()
        val hasStrayOpenParen = m.groupValues[2].contains('(')
        val rawTypeChar = m.groupValues[3].uppercase()
        val parenBatchDigits = m.groupValues[4].trim()
        val hasExtraCloseParen = m.groupValues[5].isNotEmpty()
        val trailingFusedBatch = m.groupValues[6].trim().uppercase()

        val componentType = when (rawTypeChar) {
            "L" -> ComponentType.LECTURE
            "T" -> ComponentType.TUTORIAL
            "P" -> ComponentType.LAB
            else -> null
        }

        val flags = LinkedHashSet<ScanFlag>()
        flags.addAll(tableFlags)
        flags.addAll(segment.stitchFlags)
        if (hasStrayOpenParen) flags.add(ScanFlag.STRAY_OPEN_PAREN)
        if (hasExtraCloseParen) flags.add(ScanFlag.EXTRA_CLOSE_PAREN)
        if (componentType == null) flags.add(ScanFlag.UNKNOWN_COMPONENT_TYPE)

        val rawTail = normalizeTailSpacing(segment.tailLines.joinToString(" "))
        val tokens = tokenizeTail(rawTail).toMutableList()

        var section: String? = null
        var batch: String? = when {
            parenBatchDigits.isNotEmpty() -> rawTypeChar + parenBatchDigits
            trailingFusedBatch.isNotEmpty() -> trailingFusedBatch
            else -> null
        }
        var instructor: String? = null
        val sortedSectionsByLength = vocabulary.sections.sortedByDescending { it.length }

        // 1. Section / fused section+room / batch extraction.
        if (tokens.isNotEmpty() && vocabulary.sections.isNotEmpty()) {
            val firstRaw = tokens[0].text
            val firstClean = firstRaw.trimEnd(',', ';', '.').uppercase()

            if (firstClean in vocabulary.sections) {
                section = firstClean
                tokens.removeAt(0)
            } else {
                // Check fused section+room token (e.g. CSEGS6 -> CSE + GS6, ECASEW10 -> ECA + SEW10).
                val fusedPrefix = sortedSectionsByLength.firstOrNull { sec ->
                    firstClean.length > sec.length &&
                        firstClean.startsWith(sec) &&
                        firstClean.substring(sec.length).any { it.isDigit() }
                }
                if (fusedPrefix != null) {
                    val remainder = firstRaw.substring(fusedPrefix.length)
                    section = fusedPrefix
                    tokens[0] = tokens[0].copy(text = remainder)
                    flags.add(ScanFlag.FUSED_TOKEN)
                } else if (
                    componentType == ComponentType.LAB &&
                    tokens.size == 1 &&
                    isBatchToken(firstClean, vocabulary)
                ) {
                    batch = firstClean
                    tokens.removeAt(0)
                    flags.add(ScanFlag.BATCH_LAB_NO_SECTION)
                }
            }
        }

        // 2. Trailing instructor extraction (exact / case-insensitive -> 1-char fuzzy -> inferred if no legend key).
        if (tokens.isNotEmpty()) {
            val lastTok = tokens.last()
            val lastRawClean = lastTok.text.trimEnd(',', ';', '.')
            val lastClean = lastRawClean.uppercase()
            val precededByComma = lastTok.precededByComma

            if (legend.facultyByInitials.isNotEmpty()) {
                val exactKey = legend.findFacultyKey(lastRawClean)
                if (exactKey != null) {
                    instructor = exactKey
                    tokens.removeAt(tokens.lastIndex)
                } else if (lastClean !in RESERVED_NON_SECTIONS && PURE_ALPHA_2_5.matches(lastRawClean)) {
                    val fuzzy = LegendParser.resolveFacultyInitial(lastRawClean, legend.facultyByInitials)
                    if (fuzzy != null) {
                        instructor = fuzzy
                        tokens.removeAt(tokens.lastIndex)
                        flags.add(ScanFlag.FUZZY_INSTRUCTOR)
                    } else if (precededByComma && PURE_UPPER_ALPHA.matches(lastClean)) {
                        instructor = lastClean
                        tokens.removeAt(tokens.lastIndex)
                        flags.add(ScanFlag.INSTRUCTOR_INFERRED_NO_LEGEND_KEY)
                    }
                }
            } else {
                // No faculty legend on this chart: infer trailing uppercase initials without swallowing multi-word room tokens.
                val hasRoomBefore = tokens.size >= 2
                val isNonReserved = lastClean !in RESERVED_NON_SECTIONS && lastClean !in vocabulary.sections
                val inferredMatch = when {
                    precededByComma && PURE_UPPER_ALPHA.matches(lastClean) && isNonReserved -> true
                    hasRoomBefore && PURE_UPPER_ALPHA_2_3.matches(lastClean) && isNonReserved -> true
                    else -> false
                }
                if (inferredMatch) {
                    instructor = lastClean
                    tokens.removeAt(tokens.lastIndex)
                    flags.add(ScanFlag.INSTRUCTOR_INFERRED_NO_LEGEND_KEY)
                }
            }
        }

        // 3. Remaining tokens form the room label.
        var room: String? = null
        if (tokens.isNotEmpty()) {
            val rawRoom = tokens.joinToString(" ") { tok ->
                tok.text.trimStart(',', ';').trimEnd(',', ';')
            }.replace(Regex("""\s+"""), " ").trim()
            if (rawRoom.endsWith(".")) {
                flags.add(ScanFlag.PUNCTUATION_TAIL)
                room = RoomNameSanitizer.sanitize(rawRoom.trimEnd('.'))
            } else {
                room = RoomNameSanitizer.sanitize(rawRoom)
            }
        }

        val confidence = computeConfidence(flags, componentType)
        val normBox = buildNormalizedBBox(cell)
        val verbatim = buildString {
            append(segment.courseTokenText)
            if (rawTail.isNotEmpty()) {
                append(' ')
                append(rawTail)
            }
        }

        val block = ParsedBlock(
            courseCode = courseCode,
            courseName = legend.courses[courseCode]?.name,
            componentType = componentType,
            rawComponentType = rawTypeChar,
            section = section,
            batch = batch,
            room = room,
            instructor = instructor,
            flags = flags,
            confidence = confidence,
            provenance = Provenance(
                page = cell.page,
                cellRef = cell.cellRef,
                bbox = normBox,
                rawText = verbatim,
            ),
        )

        return PositionedBlock(
            dayOfWeek = cell.dayOfWeek,
            dayLabel = cell.dayLabel,
            columnIndex = cell.columnIndex,
            startTime = startTime,
            endTime = endTime,
            cellRef = cell.cellRef,
            rawTail = rawTail,
            block = block,
        )
    }

    /**
     * Parses a code-less name-based timetable cell (e.g. pastel web-card timetables like CSA/CSD):
     * ```
     * Object Oriented Prog. Lab (P)
     * Room: L3 Lab, CSED
     * Prof. KSO
     * ```
     * Returns `null` when the cell is empty or a non-academic activity (e.g. `(EAA-B)`, `Lunch`).
     */
    fun parseCodelessCell(
        lines: List<String>,
        cell: RawCellDraft,
        startTime: String,
        endTime: String,
        legend: ParsedLegend,
        tableFlags: Set<ScanFlag> = emptySet(),
    ): PositionedBlock? {
        val cleanLines = lines.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanLines.isEmpty()) return null
        val joined = cleanLines.joinToString(" ").trim()
        if (SubjectNameNormalizer.isNonAcademicActivity(joined)) return null

        val subjectParts = mutableListOf<String>()
        var room: String? = null
        var instructorRaw: String? = null

        for (line in cleanLines) {
            when {
                ROOM_PREFIX_LINE.matches(line) -> {
                    room = RoomNameSanitizer.sanitize(line)
                }
                PROF_PREFIX_LINE.matches(line) -> {
                    val stripped = RoomNameSanitizer.sanitizeInstructorCellPrefix(line)
                    instructorRaw = stripped ?: line
                }
                else -> {
                    subjectParts.add(line)
                }
            }
        }

        val rawTitle = subjectParts.joinToString(" ").replace(Regex("""\s+"""), " ").trim()
        if (rawTitle.isEmpty() || SubjectNameNormalizer.isNonAcademicActivity(rawTitle)) return null

        val parenMatch = CODELESS_TYPE_SUFFIX.find(rawTitle)
        val (componentType, rawTypeChar) = when {
            parenMatch != null -> when (parenMatch.groupValues[1].uppercase()) {
                "P" -> ComponentType.LAB to "P"
                "T" -> ComponentType.TUTORIAL to "T"
                "L" -> ComponentType.LECTURE to "L"
                else -> null to parenMatch.groupValues[1].uppercase()
            }
            Regex("""\b(?:lab|laboratory|practical)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle) ->
                ComponentType.LAB to "P"
            Regex("""\b(?:tutorial|tut)\b""", RegexOption.IGNORE_CASE).containsMatchIn(rawTitle) ->
                ComponentType.TUTORIAL to "T"
            else -> ComponentType.LECTURE to "L"
        }

        val cleanSubjectName = SubjectNameNormalizer.stripComponentSuffix(rawTitle)
            .ifEmpty { rawTitle }

        val resolvedInstructor = when {
            instructorRaw != null -> {
                val keyMatch = legend.findFacultyKey(instructorRaw)
                if (keyMatch != null) keyMatch else instructorRaw
            }
            else -> legend.lookupInstructorForSubject(cleanSubjectName)
        }

        val flags = LinkedHashSet<ScanFlag>(tableFlags)
        // Code-less cells rely on card/text heuristics and never self-verify via course-code hours,
        // so cap at AMBER unless a strict ruling + legend verification explicitly promotes them.
        if (flags.isEmpty()) flags.add(ScanFlag.NO_RULING_LINES_FALLBACK)
        val confidence = computeConfidence(flags, componentType)
        val normBox = buildNormalizedBBox(cell)

        val block = ParsedBlock(
            courseCode = "",
            courseName = cleanSubjectName,
            componentType = componentType,
            rawComponentType = rawTypeChar,
            section = null,
            batch = null,
            room = room,
            instructor = resolvedInstructor,
            flags = flags,
            confidence = confidence,
            provenance = Provenance(
                page = cell.page,
                cellRef = cell.cellRef,
                bbox = normBox,
                rawText = cleanLines.joinToString("\n"),
            ),
        )

        return PositionedBlock(
            dayOfWeek = cell.dayOfWeek,
            dayLabel = cell.dayLabel,
            columnIndex = cell.columnIndex,
            startTime = startTime,
            endTime = endTime,
            cellRef = cell.cellRef,
            rawTail = listOfNotNull(room, instructorRaw).joinToString(" "),
            block = block,
        )
    }

    private fun computeConfidence(flags: Set<ScanFlag>, componentType: ComponentType?): Confidence = when {
        componentType == null -> Confidence.RED
        flags.any { it in RED_FLAGS } -> Confidence.RED
        flags.any { it in AMBER_FLAGS } -> Confidence.AMBER
        else -> Confidence.GREEN
    }

    private val RED_FLAGS = setOf(
        ScanFlag.UNKNOWN_COMPONENT_TYPE,
        ScanFlag.LEGEND_MISMATCH,
        ScanFlag.SECTION_MISSING,
        ScanFlag.PAGE_BREAK_ORPHAN_TAIL,
    )

    private val AMBER_FLAGS = setOf(
        ScanFlag.HEADER_GAP,
        ScanFlag.HEADER_TIME_ANOMALY,
        ScanFlag.FUSED_TOKEN,
        ScanFlag.FUZZY_INSTRUCTOR,
        ScanFlag.PAGE_BREAK_PAIRED,
        ScanFlag.PAGE_BREAK_PAIRED_FIFO,
        ScanFlag.TAIL_SPILLED_TO_NEXT_PAGE,
        ScanFlag.FROM_CONTINUATION_PAGE,
        ScanFlag.STRAY_OPEN_PAREN,
        ScanFlag.EXTRA_CLOSE_PAREN,
        ScanFlag.PUNCTUATION_TAIL,
        ScanFlag.HOURS_MISMATCH,
        ScanFlag.INSTRUCTOR_INFERRED_NO_LEGEND_KEY,
        ScanFlag.NO_RULING_LINES_FALLBACK,
        ScanFlag.OCR_DEGRADED,
    )

    private fun isCandidateSectionToken(token: String, faculty: Map<String, String>): Boolean =
        PURE_UPPER_ALPHA.matches(token) &&
            token !in RESERVED_NON_SECTIONS &&
            faculty.keys.none { it.equals(token, ignoreCase = true) }

    private fun isBatchToken(token: String, vocabulary: DocumentVocabulary): Boolean {
        if (token in vocabulary.batches) return true
        val bm = ALPHA_DIGIT_BATCH.matchEntire(token) ?: return false
        return bm.groupValues[1] in vocabulary.batchPrefixes
    }

    private fun normalizeTailSpacing(raw: String): String =
        raw.replace(Regex("""\s+"""), " ")
            .replace(Regex("""\s+([,;])"""), "$1")
            .trim()

    private data class TailToken(
        val text: String,
        val precededByComma: Boolean,
    )

    private fun tokenizeTail(normalizedTail: String): List<TailToken> {
        if (normalizedTail.isEmpty()) return emptyList()
        val parts = normalizedTail.split(' ').filter { it.isNotEmpty() }
        val tokens = ArrayList<TailToken>(parts.size)
        var nextPrecededByComma = false

        for (raw in parts) {
            var part = raw
            var precededByComma = nextPrecededByComma
            if (part.startsWith(",") || part.startsWith(";")) {
                precededByComma = true
                part = part.trimStart(',', ';')
            }
            if (part.isEmpty()) {
                nextPrecededByComma = true
                continue
            }
            val endsWithComma = part.endsWith(",") || part.endsWith(";")
            val clean = part.trimEnd(',', ';')
            if (clean.isNotEmpty()) {
                tokens.add(TailToken(text = clean, precededByComma = precededByComma))
            }
            nextPrecededByComma = endsWithComma
        }
        return tokens
    }

    private fun buildNormalizedBBox(cell: RawCellDraft): NormalizedBBox? {
        if (cell.pageWidth <= 0.0 || cell.pageHeight <= 0.0) return null
        return NormalizedBBox(
            x0 = (cell.x0 / cell.pageWidth).toFloat().coerceIn(0f, 1f),
            y0 = (cell.y0 / cell.pageHeight).toFloat().coerceIn(0f, 1f),
            x1 = (cell.x1 / cell.pageWidth).toFloat().coerceIn(0f, 1f),
            y1 = (cell.y1 / cell.pageHeight).toFloat().coerceIn(0f, 1f),
        )
    }
}
