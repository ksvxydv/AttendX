package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.TimetableImportMapper
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.CellGrid
import io.github.ksvxydv.bunkmath.domain.scan.ChartMetadata
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSubject
import io.github.ksvxydv.bunkmath.domain.scan.Provenance
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.SubjectNameNormalizer

/**
 * Assembles validated hourly [PositionedBlock] entries into a pure-Kotlin [ScanResult].
 *
 * Keeps unmerged hourly blocks accessible for [HoursInvariantChecker] and golden hourly scorecard
 * tests, while merging contiguous identical `LECTURE` (`L`), `TUTORIAL` (`T`), and `LAB` (`P`)
 * hourly blocks into a single session slot with `units = null` (so downstream resolves weight via
 * `effectiveUnits(...)` without treating parser output as an explicit user override) and expanding
 * faculty initials via the coordinate-parsed legend dictionary.
 */
object SlotAssembler {

    fun assemble(
        hourlyBlocks: List<PositionedBlock>,
        cellGrid: CellGrid,
        legend: ParsedLegend,
        vocabulary: DocumentVocabulary,
        chartTitle: String = "",
        defaultLabUnits: Int = 1,
        extraWarnings: List<ScanWarning> = emptyList(),
    ): ScanResult {
        // Convert hourly blocks into ParsedSlot candidates with expanded faculty names.
        val rawSlots = hourlyBlocks.map { pos ->
            val b = pos.block
            val expandedInstructor = b.instructor?.let { key ->
                legend.lookupFaculty(key) ?: key
            }
            val typeRaw = when (b.componentType) {
                ComponentType.LECTURE -> "L"
                ComponentType.TUTORIAL -> "T"
                ComponentType.LAB -> "P"
                null -> b.rawComponentType.orEmpty()
            }
            val resolvedName = if (b.courseCode.isNotBlank()) {
                legend.courses[b.courseCode]?.name ?: b.courseName ?: b.courseCode
            } else {
                b.courseName ?: ""
            }
            ParsedSlot(
                subjectCode = b.courseCode,
                subjectName = resolvedName,
                componentTypeRaw = typeRaw,
                componentType = b.componentType,
                dayOfWeek = pos.dayOfWeek,
                startTime = pos.startTime,
                endTime = pos.endTime,
                room = b.room.orEmpty(),
                section = b.section,
                batch = b.batch,
                instructor = expandedInstructor,
                units = null,
                confidence = b.confidence,
                flags = b.flags,
                provenance = b.provenance,
            )
        }.sortedWith(
            compareBy(
                { it.dayOfWeek },
                { TimetableImportMapper.parseTimeToMinutes(it.startTime) ?: 0 },
                { TimetableImportMapper.parseTimeToMinutes(it.endTime) ?: 0 },
                { it.subjectCode },
                { it.section.orEmpty() },
                { it.batch.orEmpty() },
                { it.room },
            ),
        )

        val mergedSlots = mergeContiguousIdenticalSlots(rawSlots)

        // Build subject list from distinct course codes (or canonical subject names for code-less timetables).
        val seenCodes = LinkedHashSet<String>()
        val seenNameKeys = mutableListOf<String>()
        val subjects = ArrayList<ParsedSubject>()
        for (slot in mergedSlots) {
            if (slot.subjectCode.isNotBlank()) {
                if (!seenCodes.add(slot.subjectCode)) continue
            } else {
                val matchIdx = seenNameKeys.indexOfFirst { SubjectNameNormalizer.areEquivalent(it, slot.subjectName) }
                if (matchIdx >= 0) {
                    val existing = subjects[matchIdx]
                    val betterName = SubjectNameNormalizer.preferDisplayName(existing.name, slot.subjectName)
                    if (betterName != existing.name) {
                        subjects[matchIdx] = existing.copy(name = betterName)
                    }
                    continue
                }
                seenNameKeys.add(slot.subjectName)
            }
            val legendEntry = if (slot.subjectCode.isNotBlank()) legend.courses[slot.subjectCode] else null
            val instructorName = slot.instructor?.takeIf { it.isNotBlank() }.orEmpty()
            subjects.add(
                ParsedSubject(
                    code = slot.subjectCode,
                    name = legendEntry?.name ?: slot.subjectName,
                    instructor = instructorName,
                    flags = if (slot.componentType == null) setOf(ScanFlag.UNKNOWN_COMPONENT_TYPE) else emptySet(),
                    confidence = if (slot.componentType == null) Confidence.RED else Confidence.GREEN,
                ),
            )
        }

        val combinedWarnings = (cellGrid.headerWarnings + extraWarnings).distinctBy { it.flag to it.message }

        return ScanResult(
            metadata = ChartMetadata(
                chartTitle = chartTitle,
                isSingleSection = vocabulary.isSingleSection,
                pageCount = cellGrid.pageCount,
                sourceKind = "vector_pdf",
            ),
            sections = vocabulary.toDetectedSections(),
            subjects = subjects,
            slots = mergedSlots,
            draftSlots = emptyList(),
            cellGrid = cellGrid,
            warnings = combinedWarnings,
        )
    }

    /**
     * Merges adjacent identical `LECTURE` (`L`), `TUTORIAL` (`T`), and `LAB` (`P`) hourly slots
     * into one combined session slot while keeping `units = null` so downstream resolves weight
     * via `effectiveUnits(...)` (`defaultLabUnits` for `LAB`, default `1` for `L`/`T`, editable
     * by the user to `1`/`2`/`3`).
     */
    fun mergeContiguousIdenticalSlots(
        sortedSlots: List<ParsedSlot>,
        @Suppress("UNUSED_PARAMETER") defaultLabUnits: Int = 1,
    ): List<ParsedSlot> {
        if (sortedSlots.size <= 1) return sortedSlots
        val merged = ArrayList<ParsedSlot>(sortedSlots.size)

        for (candidate in sortedSlots) {
            val matchIndex = merged.indexOfLast { existing ->
                canMergeContiguous(existing, candidate)
            }
            if (matchIndex >= 0) {
                val prev = merged[matchIndex]
                merged[matchIndex] = prev.copy(
                    endTime = candidate.endTime,
                    units = null,
                    instructor = prev.instructor ?: candidate.instructor,
                    confidence = worstConfidence(prev.confidence, candidate.confidence),
                    flags = prev.flags + candidate.flags,
                    provenance = mergeProvenance(prev.provenance, candidate.provenance),
                )
            } else {
                merged.add(candidate)
            }
        }

        return merged
    }

    /** Backwards-compatible alias for [mergeContiguousIdenticalSlots]. */
    fun mergeContiguousLabSlots(
        sortedSlots: List<ParsedSlot>,
        defaultLabUnits: Int = 1,
    ): List<ParsedSlot> = mergeContiguousIdenticalSlots(sortedSlots, defaultLabUnits)

    private fun canMergeContiguous(earlier: ParsedSlot, later: ParsedSlot): Boolean {
        val earlierType = earlier.componentType ?: return false
        if (earlierType != later.componentType) return false
        if (earlier.dayOfWeek != later.dayOfWeek) return false

        val earlierEndMinutes = TimetableImportMapper.parseTimeToMinutes(earlier.endTime, allow2400 = true)
        val laterStartMinutes = TimetableImportMapper.parseTimeToMinutes(later.startTime, allow2400 = false)
        if (earlierEndMinutes == null || laterStartMinutes == null || earlierEndMinutes != laterStartMinutes) {
            return false
        }

        val sameSubject = if (earlier.subjectCode.isNotBlank() || later.subjectCode.isNotBlank()) {
            normOpt(earlier.subjectCode) == normOpt(later.subjectCode)
        } else {
            SubjectNameNormalizer.areEquivalent(earlier.subjectName, later.subjectName)
        }
        if (!sameSubject) return false
        if (normOpt(earlier.section) != normOpt(later.section)) return false
        if (normOpt(earlier.batch) != normOpt(later.batch)) return false
        if (normOpt(earlier.room) != normOpt(later.room)) return false
        if (normOpt(earlier.instructor) != normOpt(later.instructor)) return false
        return true
    }

    private fun mergeProvenance(first: Provenance?, second: Provenance?): Provenance? {
        if (first == null) return second
        if (second == null) return first
        val refs = listOf(first.cellRef, second.cellRef).filter { it.isNotBlank() }.distinct()
        val texts = listOf(first.rawText, second.rawText).filter { it.isNotBlank() }.distinct()
        val bbox = if (first.bbox != null && second.bbox != null && first.page == second.page) {
            first.bbox.copy(
                x0 = minOf(first.bbox.x0, second.bbox.x0),
                y0 = minOf(first.bbox.y0, second.bbox.y0),
                x1 = maxOf(first.bbox.x1, second.bbox.x1),
                y1 = maxOf(first.bbox.y1, second.bbox.y1),
            )
        } else {
            first.bbox ?: second.bbox
        }
        return first.copy(
            cellRef = refs.joinToString("+"),
            bbox = bbox,
            rawText = texts.joinToString("\n"),
        )
    }

    private fun worstConfidence(a: Confidence, b: Confidence): Confidence = when {
        a == Confidence.RED || b == Confidence.RED -> Confidence.RED
        a == Confidence.AMBER || b == Confidence.AMBER -> Confidence.AMBER
        else -> Confidence.GREEN
    }

    private fun normOpt(raw: String?): String =
        raw.orEmpty().trim().replace(Regex("""\s+"""), " ").uppercase()
}
