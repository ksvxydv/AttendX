package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.EpochDayCalendar
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning

/** Parsed time range for a single timetable column header before/after sequence resolution. */
data class ParsedColumnHeader(
    val index: Int,
    val headerText: String,
    val startMinutes: Int,
    val endMinutes: Int,
    val warnings: List<ScanWarning>,
) {
    val startTime: String get() = HeaderTimeParser.formatMinutes(startMinutes)
    val endTime: String get() = HeaderTimeParser.formatMinutes(endMinutes)
}

/**
 * Pure-Kotlin parser for timetable header time labels.
 *
 * Supports:
 * - 24h (`08:00-09:00 Hrs.`, `14:00 – 15:00 Hrs.`, `16:00 -17:00 Hrs.`)
 * - 12h AM/PM (`08:00 AM / 09:00 AM` stacked 2-line headers, `11:00 AM - 12:00 PM`, `02:00 PM`)
 * - En-dash, em-dash, minus, hyphen with arbitrary whitespace
 * - `Hrs.` / `Hrs` / `Hr.` / `Hr` suffixes and multi-line wrapped headers (`13:00- / 14:00 / Hrs.`)
 * - Non-hourly intervals (30, 45, 50, 55, 60, 90, 120 minutes)
 * - Lunch-column skipping so 1h/2h/30m lunch gaps never shift post-lunch column times
 *
 * When a printed header jumps out of sequence (e.g., `"18:00 -19:00 Hrs."` sitting immediately
 * after `"16:00-17:00"`), derives the positional time range (`17:00-18:00`) and emits
 * [ScanFlag.HEADER_GAP] (`AMBER`).
 */
object HeaderTimeParser {

    private val DASH_NORMALIZE = Regex("[–—−]")
    private val SPLIT_MINUTE_REGEX = Regex("""(\d{1,2}:\d)\s+(\d)\b""")
    private val HRS_SUFFIX_REGEX = Regex("""\bhrs?\.?\b""", RegexOption.IGNORE_CASE)
    private val RANGE_REGEX = Regex(
        """(\d{1,2})\s*[:.]\s*(\d{2})(?:\s*([AaPp])\.?[Mm]\.?)?\s*-\s*(\d{1,2})\s*[:.]\s*(\d{2})(?:\s*([AaPp])\.?[Mm]\.?)?""",
    )
    private val SINGLE_TIME_REGEX = Regex(
        """(\d{1,2})\s*[:.]\s*(\d{2})(?:\s*([AaPp])\.?[Mm]\.?)?""",
    )
    private val LUNCH_LABEL_REGEX = Regex("""\b(?:lunch|break|recess)\b""", RegexOption.IGNORE_CASE)

    /** Normalizes header text while preserving original readability. */
    fun normalizeHeaderText(raw: String): String =
        raw.replace(Regex("""\s+"""), " ").trim()

    /** Parses `(startMinutes, endMinutes)` from a single column's header text, or `null`. */
    fun parseRangeMinutes(rawHeader: String): Pair<Int, Int>? {
        val cleaned = rawHeader
            .replace(DASH_NORMALIZE, "-")
            .replace(SPLIT_MINUTE_REGEX, "$1$2")
            .replace(HRS_SUFFIX_REGEX, " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isEmpty()) return null

        RANGE_REGEX.find(cleaned)?.let { m ->
            val sh = m.groupValues[1].toIntOrNull() ?: return null
            val sm = m.groupValues[2].toIntOrNull() ?: return null
            val sMer = m.groupValues[3].uppercase().ifEmpty { null }
            val eh = m.groupValues[4].toIntOrNull() ?: return null
            val em = m.groupValues[5].toIntOrNull() ?: return null
            val eMer = m.groupValues[6].uppercase().ifEmpty { null }
            resolvePair(sh, sm, sMer, eh, em, eMer)?.let { return it }
        }

        val singles = SINGLE_TIME_REGEX.findAll(cleaned).toList()
        if (singles.size >= 2) {
            val s = singles[0]
            val e = singles[1]
            val sh = s.groupValues[1].toIntOrNull() ?: return null
            val sm = s.groupValues[2].toIntOrNull() ?: return null
            val sMer = s.groupValues[3].uppercase().ifEmpty { null }
            val eh = e.groupValues[1].toIntOrNull() ?: return null
            val em = e.groupValues[2].toIntOrNull() ?: return null
            val eMer = e.groupValues[3].uppercase().ifEmpty { null }
            resolvePair(sh, sm, sMer, eh, em, eMer)?.let { return it }
        }

        if (singles.size == 1) {
            val s = singles[0]
            val sh = s.groupValues[1].toIntOrNull() ?: return null
            val sm = s.groupValues[2].toIntOrNull() ?: return null
            val sMer = s.groupValues[3].uppercase().ifEmpty { null }
            val start = toMinutes24(sh, sm, sMer) ?: return null
            return start to (start + 60).coerceAtMost(24 * 60)
        }

        return null
    }

    private fun resolvePair(
        sh: Int,
        sm: Int,
        sMer: String?,
        eh: Int,
        em: Int,
        eMer: String?,
    ): Pair<Int, Int>? {
        if (sm !in 0..59 || em !in 0..59) return null

        // If only end has AM/PM (e.g. "01:00 - 02:00 PM" or "11:00 - 12:00 PM"):
        if (sMer == null && eMer != null) {
            val end = toMinutes24(eh, em, eMer) ?: return null
            val candSameMer = toMinutes24(sh, sm, eMer)
            val candAm = toMinutes24(sh, sm, "A")
            val start = when {
                candSameMer != null && candSameMer < end && (end - candSameMer) <= 180 -> candSameMer
                candAm != null && candAm < end && (end - candAm) <= 180 -> candAm
                else -> toMinutes24(sh, sm, null)
            } ?: return null
            return if (end > start) start to end else null
        }

        // If only start has AM/PM (e.g. "02:00 PM - 03:00"):
        if (sMer != null && eMer == null) {
            val start = toMinutes24(sh, sm, sMer) ?: return null
            val candSameMer = toMinutes24(eh, em, sMer)
            val candPm = toMinutes24(eh, em, "P")
            val end = when {
                candSameMer != null && candSameMer > start && (candSameMer - start) <= 180 -> candSameMer
                candPm != null && candPm > start && (candPm - start) <= 180 -> candPm
                else -> toMinutes24(eh, em, null)
            } ?: return null
            return if (end > start) start to end else null
        }

        val start = toMinutes24(sh, sm, sMer) ?: return null
        val end = toMinutes24(eh, em, eMer) ?: return null
        return if (end > start) start to end else null
    }

    private fun toMinutes24(hour: Int, minute: Int, meridiem: String?): Int? {
        if (minute !in 0..59) return null
        val h = when (meridiem) {
            "A" -> {
                if (hour !in 1..12) return null
                if (hour == 12) 0 else hour
            }
            "P" -> {
                if (hour !in 1..12) return null
                if (hour == 12) 12 else hour + 12
            }
            else -> {
                if (hour !in 0..24) return null
                if (hour == 24 && minute > 0) return null
                hour
            }
        }
        return h * 60 + minute
    }

    /**
     * Resolves a full left-to-right list of column headers `(1-based index, rawHeaderText)` into
     * contiguous time ranges, flagging sequence breaks with [ScanFlag.HEADER_GAP] (`AMBER`) and
     * unparseable headers with [ScanFlag.HEADER_TIME_ANOMALY] (`AMBER`).
     *
     * Any column index in [lunchColumnIndices] is treated as a break column (its printed header may
     * be blank or say `"LUNCH"`/`"BREAK"` and its duration may be 30m, 1h, 2h, etc.). Post-lunch
     * columns are validated against their own contiguous block rather than shifted across the break.
     */
    fun resolveSequence(
        rawHeaders: List<Pair<Int, String>>,
        lunchColumnIndices: Set<Int> = emptySet(),
    ): Pair<List<ParsedColumnHeader>, List<ScanWarning>> {
        if (rawHeaders.isEmpty()) return emptyList<ParsedColumnHeader>() to emptyList()

        val parsed = rawHeaders.map { (idx, text) ->
            Triple(idx, normalizeHeaderText(text), parseRangeMinutes(text))
        }

        // Partition non-lunch columns into contiguous blocks split by lunchColumnIndices
        // (and by a column explicitly labeled "LUNCH"/"BREAK"/"RECESS" with no parseable time).
        val effectiveLunch = lunchColumnIndices.toMutableSet()
        for ((idx, text, range) in parsed) {
            if (range == null && LUNCH_LABEL_REGEX.containsMatchIn(text)) {
                effectiveLunch.add(idx)
            }
        }

        val slotPositions = parsed.indices.filter { parsed[it].first !in effectiveLunch }

        // Determine dominant step duration from individual valid column durations first,
        // then adjacent valid diffs (supports 30, 45, 50, 55, 60, 90, 120 min timetables).
        val durations = slotPositions.mapNotNull { pos ->
            val r = parsed[pos].third ?: return@mapNotNull null
            val d = r.second - r.first
            if (d in 20..120) d else null
        }
        val adjDiffs = slotPositions.zipWithNext().mapNotNull { (pa, pb) ->
            val sa = parsed[pa].third?.first ?: return@mapNotNull null
            val sb = parsed[pb].third?.first ?: return@mapNotNull null
            val diff = sb - sa
            if (diff in 20..120) diff else null
        }
        val stepMinutes = adjDiffs.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?: durations.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?: 60

        // Split slotPositions into contiguous segments separated by lunch columns.
        val segments = mutableListOf<MutableList<Int>>()
        for (pos in parsed.indices) {
            val colIdx = parsed[pos].first
            if (colIdx in effectiveLunch) {
                if (segments.isNotEmpty() && segments.last().isNotEmpty()) {
                    segments.add(mutableListOf())
                }
            } else {
                if (segments.isEmpty()) segments.add(mutableListOf())
                segments.last().add(pos)
            }
        }
        val nonEmptySegments = segments.filter { it.isNotEmpty() }

        val resolvedByPos = arrayOfNulls<ParsedColumnHeader>(parsed.size)
        val allWarnings = ArrayList<ScanWarning>()

        if (effectiveLunch.isEmpty()) {
            // Standard contiguous table (no lunch column detected): validate full sequence from mode anchor
            // so single typo jumps like ECE col10 (18:00 after 16:00-17:00) still emit HEADER_GAP.
            val anchorCandidates = slotPositions.mapIndexedNotNull { segIdx, pos ->
                val start = parsed[pos].third?.first ?: return@mapIndexedNotNull null
                start - segIdx * stepMinutes
            }
            val anchorStart = anchorCandidates
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                ?: parsed.firstNotNullOfOrNull { it.third?.first }
                ?: (8 * 60)

            slotPositions.forEachIndexed { segIdx, pos ->
                val (colIndex, headerText, range) = parsed[pos]
                val expectedStart = anchorStart + segIdx * stepMinutes
                val expectedEnd = expectedStart + stepMinutes
                val header = resolveSingleColumn(
                    colIndex = colIndex,
                    headerText = headerText,
                    range = range,
                    expectedStart = expectedStart,
                    expectedEnd = expectedEnd,
                )
                resolvedByPos[pos] = header
                allWarnings.addAll(header.warnings)
            }
        } else {
            // Check whether lunch column has a printed time AND whether post-lunch columns seamlessly
            // follow the pre-lunch sequence with the same step (1h lunch) or have a wider gap (2h lunch).
            for (seg in nonEmptySegments) {
                val segAnchorCandidates = seg.mapIndexedNotNull { i, pos ->
                    val start = parsed[pos].third?.first ?: return@mapIndexedNotNull null
                    start - i * stepMinutes
                }
                val segAnchor = segAnchorCandidates
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?: parsed.getOrNull(seg.first())?.third?.first
                    ?: (8 * 60)

                seg.forEachIndexed { i, pos ->
                    val (colIndex, headerText, range) = parsed[pos]
                    val expectedStart = segAnchor + i * stepMinutes
                    val expectedEnd = expectedStart + stepMinutes
                    val header = resolveSingleColumn(
                        colIndex = colIndex,
                        headerText = headerText,
                        range = range,
                        expectedStart = expectedStart,
                        expectedEnd = expectedEnd,
                    )
                    resolvedByPos[pos] = header
                    allWarnings.addAll(header.warnings)
                }
            }

            // Assign lunch column time ranges from flanking resolved slot columns (handles 30m, 1h, 2h lunch!).
            for (pos in parsed.indices) {
                if (resolvedByPos[pos] != null) continue
                val (colIndex, headerText, range) = parsed[pos]
                val prevEnd = (pos - 1 downTo 0).firstNotNullOfOrNull { resolvedByPos[it]?.endMinutes }
                val nextStart = (pos + 1 until parsed.size).firstNotNullOfOrNull { resolvedByPos[it]?.startMinutes }
                val (lStart, lEnd) = when {
                    prevEnd != null && nextStart != null && nextStart > prevEnd -> prevEnd to nextStart
                    range != null -> range
                    prevEnd != null -> prevEnd to (prevEnd + stepMinutes)
                    nextStart != null -> (nextStart - stepMinutes).coerceAtLeast(0) to nextStart
                    else -> (12 * 60) to (13 * 60)
                }
                resolvedByPos[pos] = ParsedColumnHeader(
                    index = colIndex,
                    headerText = headerText,
                    startMinutes = lStart,
                    endMinutes = lEnd,
                    warnings = emptyList(),
                )
            }
        }

        val resolvedHeaders = resolvedByPos.mapIndexed { pos, item ->
            item ?: ParsedColumnHeader(
                index = parsed[pos].first,
                headerText = parsed[pos].second,
                startMinutes = 8 * 60 + pos * stepMinutes,
                endMinutes = 8 * 60 + (pos + 1) * stepMinutes,
                warnings = emptyList(),
            )
        }
        return resolvedHeaders to allWarnings
    }

    private fun resolveSingleColumn(
        colIndex: Int,
        headerText: String,
        range: Pair<Int, Int>?,
        expectedStart: Int,
        expectedEnd: Int,
    ): ParsedColumnHeader {
        val colWarnings = ArrayList<ScanWarning>()
        val (finalStart, finalEnd) = if (range == null) {
            val warn = ScanWarning(
                flag = ScanFlag.HEADER_TIME_ANOMALY,
                message = "HEADER_TIME_ANOMALY col$colIndex: unparseable header '$headerText'; derived ${formatMinutes(expectedStart)}-${formatMinutes(expectedEnd)}",
                severity = Confidence.AMBER,
                cellRef = "col$colIndex",
            )
            colWarnings.add(warn)
            expectedStart to expectedEnd
        } else {
            val (parsedStart, parsedEnd) = range
            if (parsedStart != expectedStart) {
                val warn = ScanWarning(
                    flag = ScanFlag.HEADER_GAP,
                    message = "HEADER_GAP col$colIndex: label ${formatMinutes(parsedStart)} but positional ${formatMinutes(expectedStart)} (header text '$headerText')",
                    severity = Confidence.AMBER,
                    cellRef = "col$colIndex",
                )
                colWarnings.add(warn)
                expectedStart to expectedEnd
            } else {
                parsedStart to parsedEnd
            }
        }
        return ParsedColumnHeader(
            index = colIndex,
            headerText = headerText,
            startMinutes = finalStart,
            endMinutes = finalEnd,
            warnings = colWarnings,
        )
    }

    /** Formats minutes since midnight as `HH:mm`. */
    fun formatMinutes(minutes: Int): String {
        val h = (minutes / 60).coerceIn(0, 24)
        val m = (minutes % 60).coerceIn(0, 59)
        return EpochDayCalendar.formatTwoDigitTime(h, m)
    }
}
