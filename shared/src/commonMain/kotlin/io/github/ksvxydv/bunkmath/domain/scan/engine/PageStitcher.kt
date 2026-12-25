package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.geometry.GeoWord

/**
 * Raw text lines for a single table cell before or after continuation-page stitching, carrying
 * source page/bounds metadata for accurate [io.github.ksvxydv.bunkmath.domain.scan.Provenance].
 */
data class RawCellDraft(
    val dayOfWeek: Int,
    val dayLabel: String,
    val columnIndex: Int,
    val cellRef: String,
    val page: Int,
    val pageWidth: Double,
    val pageHeight: Double,
    val x0: Double,
    val y0: Double,
    val x1: Double,
    val y1: Double,
    val lines: List<String>,
    val preBreakLineCount: Int = lines.size,
    val continuationLines: List<String> = emptyList(),
    val stitchedPageFlags: Map<Int, Set<ScanFlag>> = emptyMap(),
)

/**
 * Segment produced when splitting a cell's text lines at course-code tokens, used by [PageStitcher]
 * to pair orphan course codes FIFO with leading tails across a page break.
 */
data class RawBlockSegment(
    val courseTokenText: String,
    val tailLines: List<String>,
    val stitchFlags: Set<ScanFlag> = emptySet(),
    val fromContinuation: Boolean = false,
)

/**
 * Pure-Kotlin continuation-page stitcher.
 *
 * When a chart overflows across a page break without repeating the column time header, stitches
 * each continuation column's lines onto the preceding page's final day row:
 * - Orphan course codes (empty tail before page break) are paired FIFO with leading tails after
 *   the break -> flagged [ScanFlag.PAGE_BREAK_PAIRED_FIFO] (`AMBER`).
 * - If no orphans exist and a leading tail appears on the continuation page, it is appended to
 *   the last block in that column -> flagged [ScanFlag.TAIL_SPILLED_TO_NEXT_PAGE] (`AMBER`).
 * - Complete course blocks starting wholly on the continuation page -> flagged
 *   [ScanFlag.FROM_CONTINUATION_PAGE] (`AMBER`).
 */
object PageStitcher {

    /**
     * Regex detecting the start of a course-code token (e.g., `CSN13400(L)`, `CSN13400(L))`,
     * `AMN13250 (Elective1(L)`, `EEN13102` when `(P)` wraps onto the next line).
     */
    private val COURSE_START_REGEX = Regex("""^\s*[A-Z]{2,4}\d{5}\b""")
    private val SECTION_OR_ROOM_TAIL_START = Regex("""^[A-Z]{2,4}\s*[,;:\s]""")

    /**
     * Combines the pre-break cell lines (from the main page's final day row) and post-break cell
     * lines (from aligned continuation rows lacking a day label) into stitched [RawBlockSegment]s.
     */
    fun stitchColumnLines(
        preLines: List<String>,
        postLines: List<String>,
        splitIntoSegments: (List<String>) -> Pair<List<String>, List<RawBlockSegment>>,
    ): List<RawBlockSegment> {
        val (_, preSegmentsRaw) = splitIntoSegments(preLines)
        if (postLines.isEmpty()) return preSegmentsRaw

        val (leadingTailLines, postSegmentsRaw) = splitIntoSegments(postLines)
        val stitched = preSegmentsRaw.map { it.copy(tailLines = it.tailLines.toMutableList()) }.toMutableList()

        if (leadingTailLines.isNotEmpty()) {
            val orphanIndices = stitched.indices.filter { idx ->
                stitched[idx].tailLines.joinToString(" ").trim().isEmpty()
            }

            if (orphanIndices.isNotEmpty()) {
                val tailChunks = splitLeadingTailChunks(leadingTailLines, expectedCount = orphanIndices.size)
                val pairedCount = minOf(orphanIndices.size, tailChunks.size)
                for (i in 0 until pairedCount) {
                    val targetIdx = orphanIndices[i]
                    val current = stitched[targetIdx]
                    stitched[targetIdx] = current.copy(
                        tailLines = current.tailLines + tailChunks[i],
                        stitchFlags = current.stitchFlags + ScanFlag.PAGE_BREAK_PAIRED_FIFO,
                    )
                }
                // If extra tail chunks remain beyond orphan count, spill them onto the last block.
                if (tailChunks.size > orphanIndices.size && stitched.isNotEmpty()) {
                    val extraLines = tailChunks.drop(orphanIndices.size).flatten()
                    val lastIdx = stitched.lastIndex
                    val last = stitched[lastIdx]
                    stitched[lastIdx] = last.copy(
                        tailLines = last.tailLines + extraLines,
                        stitchFlags = last.stitchFlags + ScanFlag.TAIL_SPILLED_TO_NEXT_PAGE,
                    )
                }
            } else if (stitched.isNotEmpty()) {
                val lastIdx = stitched.lastIndex
                val last = stitched[lastIdx]
                stitched[lastIdx] = last.copy(
                    tailLines = last.tailLines + leadingTailLines,
                    stitchFlags = last.stitchFlags + ScanFlag.TAIL_SPILLED_TO_NEXT_PAGE,
                )
            }
        }

        // Complete course blocks appearing wholly on the continuation page.
        for (seg in postSegmentsRaw) {
            stitched.add(
                seg.copy(
                    stitchFlags = seg.stitchFlags + ScanFlag.FROM_CONTINUATION_PAGE,
                    fromContinuation = true,
                ),
            )
        }

        return stitched
    }

    /**
     * Collects continuation words belonging to [colX0]..[colX1] from every row band lacking a day
     * label on the provided continuation pages.
     */
    fun collectContinuationLinesForColumn(
        continuations: List<RawContinuationPage>,
        colX0: Double,
        colX1: Double,
        isFirstDataColumn: Boolean,
        isLastDataColumn: Boolean,
    ): List<String> {
        val allLines = mutableListOf<String>()
        val leftBound = if (isFirstDataColumn) colX0 - 2.0 else colX0
        val rightBound = if (isLastDataColumn) colX1 + 4.0 else colX1

        for (cont in continuations) {
            // Only rows with NO day label before the first labeled day row continue the previous page's final day.
            for (row in cont.rows) {
                if (row.dayLabel != null) break
                val words = cont.page.words.filter { w ->
                    w.cx >= leftBound && w.cx < rightBound &&
                        w.cy >= row.y0 && w.cy < row.y1
                }
                allLines.addAll(GridBuilder.joinWordsAsLines(words, yTolerance = 4.0))
            }
        }
        return allLines
    }

    /**
     * Helper to partition raw leading tail lines into [expectedCount] chunks for FIFO pairing.
     * When only 1 orphan exists, all leading tail lines belong to that orphan. When multiple
     * orphans exist, splits on natural boundaries (new leading section/room token after a complete
     * previous tail line) or evenly as a fallback.
     */
    private fun splitLeadingTailChunks(
        lines: List<String>,
        expectedCount: Int,
    ): List<List<String>> {
        if (expectedCount <= 1 || lines.size <= 1) return listOf(lines)
        val chunks = mutableListOf<MutableList<String>>()
        for (line in lines) {
            val trimmed = line.trim()
            val startsNewTail = chunks.isNotEmpty() &&
                chunks.size < expectedCount &&
                SECTION_OR_ROOM_TAIL_START.containsMatchIn(trimmed) &&
                !chunks.last().last().trimEnd().endsWith(",")
            if (startsNewTail) {
                chunks.add(mutableListOf(trimmed))
            } else {
                if (chunks.isEmpty()) chunks.add(mutableListOf())
                chunks.last().add(trimmed)
            }
        }
        return chunks
    }

    /**
     * Extracts reading-order text lines for a cell box `[x0, x1) x [y0, y1)` from [words].
     */
    fun extractCellLines(
        words: List<GeoWord>,
        x0: Double,
        y0: Double,
        x1: Double,
        y1: Double,
        isFirstDataColumn: Boolean,
        isLastDataColumn: Boolean,
    ): List<String> {
        val leftBound = if (isFirstDataColumn) x0 - 2.0 else x0
        val rightBound = if (isLastDataColumn) x1 + 4.0 else x1
        val cellWords = words.filter { w ->
            w.cx >= leftBound && w.cx < rightBound &&
                w.cy >= y0 && w.cy < y1
        }
        return GridBuilder.joinWordsAsLines(cellWords, yTolerance = 4.0)
    }

    /** True when [line] begins with a course-code token. */
    fun startsWithCourseCode(line: String): Boolean = COURSE_START_REGEX.containsMatchIn(line)
}
