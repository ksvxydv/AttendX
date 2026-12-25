package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.EpochDayCalendar
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot

/** Output of [ReviewAnalyzer.analyze] containing recomputed slot states and live warnings. */
data class ReviewAnalysisResult(
    val slots: List<ImportedSlotDraft>,
    val warnings: List<ScanWarning>,
    val warningMessages: List<String>,
    val duplicateExistingCount: Int,
    val duplicateDraftCount: Int,
    val overlapCount: Int,
    val unknownTypeCount: Int,
)

/**
 * Pure-Kotlin live analyzer for Timetable Scanner review state.
 *
 * Deterministically recomputes duplicate-against-existing, duplicate-within-draft,
 * unknown-component-type, and included-only time-overlap warnings on every mutation so no
 * stale or hardcoded flags can persist after edits, toggles, additions, or removals.
 */
object ReviewAnalyzer {

    private val ANALYZER_MANAGED_FLAGS = setOf(
        ScanFlag.DUPLICATE_OF_EXISTING,
        ScanFlag.DUPLICATE_IN_DRAFT,
        ScanFlag.TIME_OVERLAP,
    )

    private val RED_PARSER_FLAGS = setOf(
        ScanFlag.UNKNOWN_COMPONENT_TYPE,
        ScanFlag.LEGEND_MISMATCH,
        ScanFlag.SECTION_MISSING,
        ScanFlag.PAGE_BREAK_ORPHAN_TAIL,
    )

    private val AMBER_PARSER_FLAGS = setOf(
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
        ScanFlag.AI_VISION_PARSED,
        ScanFlag.DEGRADED_MODEL,
    )

    fun analyze(
        draftSubjects: List<ImportedSubjectDraft>,
        draftSlots: List<ImportedSlotDraft>,
        existingSubjects: List<Subject>,
        existingSlots: List<TimetableSlot>,
        referenceEpochDay: Long? = null,
        baseWarnings: List<ScanWarning> = emptyList(),
    ): ReviewAnalysisResult {
        val subjectByDraftId = draftSubjects.associateBy { it.draftId }
        val activeExistingSubjects = existingSubjects.filter { !it.isArchived }
        val activeExistingById = activeExistingSubjects.associateBy { it.id }

        val activeExistingSlots = existingSlots.filter { slot ->
            slot.subjectId in activeExistingById && isSlotActive(slot, referenceEpochDay)
        }
        val existingSlotKeys = activeExistingSlots.mapTo(HashSet()) { SlotKey.forExisting(it) }

        val seenIncludedDraftKeys = HashSet<SlotKey>()
        var duplicateExistingCount = 0
        var duplicateDraftCount = 0
        var unknownTypeCount = 0

        // Pass 1: Recompute static unknown-type, duplicate-against-existing, and duplicate-within-draft flags.
        val pass1Slots = draftSlots.map { slot ->
            val owner = subjectByDraftId[slot.subjectDraftId]
            val slotKey = SlotKey.forDraft(slot, owner)
            val cleanedFlags = slot.flags.toMutableSet().apply {
                removeAll(ANALYZER_MANAGED_FLAGS)
                if (slot.componentType != null) {
                    remove(ScanFlag.UNKNOWN_COMPONENT_TYPE)
                }
            }

            val isUnknownType = slot.componentType == null
            val isDupExisting = !isUnknownType && slotKey in existingSlotKeys
            if (isDupExisting) {
                cleanedFlags.add(ScanFlag.DUPLICATE_OF_EXISTING)
                duplicateExistingCount++
            }

            val isSubjectIncluded = owner?.isIncluded == true
            val isEffectivelyIncluded = !isUnknownType && isSubjectIncluded && slot.isIncluded

            val isDupInDraft = if (isEffectivelyIncluded && !seenIncludedDraftKeys.add(slotKey)) {
                cleanedFlags.add(ScanFlag.DUPLICATE_IN_DRAFT)
                duplicateDraftCount++
                true
            } else {
                false
            }

            val resolvedConfidence = when {
                isUnknownType -> {
                    cleanedFlags.add(ScanFlag.UNKNOWN_COMPONENT_TYPE)
                    unknownTypeCount++
                    Confidence.RED
                }
                cleanedFlags.any { it in RED_PARSER_FLAGS } -> Confidence.RED
                slot.confidence == Confidence.RED && ScanFlag.UNKNOWN_COMPONENT_TYPE !in slot.flags -> Confidence.RED
                cleanedFlags.any { it in AMBER_PARSER_FLAGS } -> Confidence.AMBER
                slot.confidence == Confidence.AMBER -> Confidence.AMBER
                else -> Confidence.GREEN
            }

            val resolvedWarningMessage = when {
                isUnknownType -> buildUnknownTypeWarning(slot.rawComponentType)
                isDupInDraft -> "Duplicate of another included class in this review."
                else -> null
            }

            val resolvedIsIncluded = when {
                isUnknownType -> false
                isDupExisting && !slot.isDuplicateOfExisting -> false
                else -> slot.isIncluded
            }

            slot.copy(
                confidence = resolvedConfidence,
                flags = cleanedFlags,
                isDuplicateOfExisting = isDupExisting,
                isDuplicateInDraft = isDupInDraft,
                overlapWarning = null,
                warningMessage = resolvedWarningMessage,
                isIncluded = resolvedIsIncluded,
            )
        }

        // Pass 2: Evaluate time overlaps strictly among effectively included slots.
        val includedSlots = pass1Slots.filter { slot ->
            isEffectivelyIncluded(slot, subjectByDraftId[slot.subjectDraftId])
        }

        var overlapCount = 0
        val finalSlots = pass1Slots.map { candidate ->
            val owner = subjectByDraftId[candidate.subjectDraftId]
            if (!isEffectivelyIncluded(candidate, owner)) {
                return@map candidate
            }

            val candidateKey = SlotKey.forDraft(candidate, owner)
            val existingOverlap = activeExistingSlots.firstOrNull { existing ->
                existing.dayOfWeek == candidate.dayOfWeek &&
                    SlotKey.forExisting(existing) != candidateKey &&
                    rangesOverlap(
                        candidate.startTimeMinutes,
                        candidate.endTimeMinutes,
                        existing.startTimeMinutes,
                        existing.endTimeMinutes,
                    )
            }
            val siblingOverlap = includedSlots.firstOrNull { other ->
                other.draftId != candidate.draftId &&
                    other.dayOfWeek == candidate.dayOfWeek &&
                    rangesOverlap(
                        candidate.startTimeMinutes,
                        candidate.endTimeMinutes,
                        other.startTimeMinutes,
                        other.endTimeMinutes,
                    )
            }

            val overlapReason = when {
                existingOverlap != null -> {
                    val existingName = activeExistingById[existingOverlap.subjectId]?.name ?: "Existing class"
                    "Overlaps with $existingName (${formatMinutes(existingOverlap.startTimeMinutes)}–${formatMinutes(existingOverlap.endTimeMinutes)})"
                }
                siblingOverlap != null -> {
                    "Overlaps with ${siblingOverlap.subjectName} (${formatMinutes(siblingOverlap.startTimeMinutes)}–${formatMinutes(siblingOverlap.endTimeMinutes)})"
                }
                else -> null
            }

            if (overlapReason != null) {
                overlapCount++
                candidate.copy(
                    overlapWarning = overlapReason,
                    flags = candidate.flags + ScanFlag.TIME_OVERLAP,
                )
            } else {
                candidate
            }
        }

        val recomputedWarnings = ArrayList<ScanWarning>()
        baseWarnings
            .filter { it.flag !in ANALYZER_MANAGED_FLAGS && it.flag != ScanFlag.UNKNOWN_COMPONENT_TYPE }
            .forEach { recomputedWarnings.add(it) }

        if (unknownTypeCount > 0) {
            recomputedWarnings.add(
                ScanWarning(
                    flag = ScanFlag.UNKNOWN_COMPONENT_TYPE,
                    message = "$unknownTypeCount scanned ${if (unknownTypeCount == 1) "class has" else "classes have"} an unknown component type and ${if (unknownTypeCount == 1) "was" else "were"} excluded by default. Pick L, T, or P to include.",
                    severity = Confidence.RED,
                ),
            )
        }
        if (duplicateExistingCount > 0) {
            recomputedWarnings.add(
                ScanWarning(
                    flag = ScanFlag.DUPLICATE_OF_EXISTING,
                    message = "$duplicateExistingCount scanned ${if (duplicateExistingCount == 1) "class matches" else "classes match"} your current timetable and ${if (duplicateExistingCount == 1) "was" else "were"} unchecked by default.",
                    severity = Confidence.AMBER,
                ),
            )
        }
        if (duplicateDraftCount > 0) {
            recomputedWarnings.add(
                ScanWarning(
                    flag = ScanFlag.DUPLICATE_IN_DRAFT,
                    message = "$duplicateDraftCount duplicate ${if (duplicateDraftCount == 1) "class appears" else "classes appear"} more than once in your included review list.",
                    severity = Confidence.AMBER,
                ),
            )
        }
        if (overlapCount > 0) {
            val days = finalSlots
                .filter { it.overlapWarning != null && it.dayOfWeek in 1..7 }
                .map { EpochDayCalendar.shortWeekdayName(it.dayOfWeek) }
                .distinct()
                .joinToString(", ")
            recomputedWarnings.add(
                ScanWarning(
                    flag = ScanFlag.TIME_OVERLAP,
                    message = "Detected overlapping class times on $days. Review and toggle off any alternate batch or elective slots.",
                    severity = Confidence.AMBER,
                ),
            )
        }

        val distinctWarnings = recomputedWarnings.distinctBy { it.flag to it.message }
        return ReviewAnalysisResult(
            slots = finalSlots,
            warnings = distinctWarnings,
            warningMessages = distinctWarnings.map { it.message }.distinct(),
            duplicateExistingCount = duplicateExistingCount,
            duplicateDraftCount = duplicateDraftCount,
            overlapCount = overlapCount,
            unknownTypeCount = unknownTypeCount,
        )
    }

    private fun isSlotActive(slot: TimetableSlot, referenceEpochDay: Long?): Boolean {
        val endDay = slot.effectiveToEpochDay
        return if (referenceEpochDay != null) {
            endDay == null || (endDay >= referenceEpochDay && endDay >= slot.effectiveFromEpochDay)
        } else {
            endDay == null
        }
    }

    private fun isEffectivelyIncluded(
        slot: ImportedSlotDraft,
        subject: ImportedSubjectDraft?,
    ): Boolean = subject != null && subject.isIncluded && slot.isIncluded && slot.componentType != null

    private fun rangesOverlap(
        startA: Int,
        endA: Int,
        startB: Int,
        endB: Int,
    ): Boolean = startA < endB && startB < endA

    private fun buildUnknownTypeWarning(rawType: String?): String {
        val display = rawType?.trim()?.takeIf { it.isNotEmpty() } ?: "(blank)"
        return "Unknown type '$display' — select L, T, or P to include."
    }

    private fun formatMinutes(minutes: Int): String {
        val h = (minutes / 60).coerceIn(0, 24)
        val m = (minutes % 60).coerceIn(0, 59)
        return EpochDayCalendar.formatTwoDigitTime(h, m)
    }
}
