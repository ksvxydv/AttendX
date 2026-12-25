package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.model.ComponentType

/** A detected class section / branch / cohort inside a scanned timetable chart. */
data class DetectedSection(
    val label: String,
    val code: String = "",
    val batches: List<String> = emptyList(),
)

/** Pass-1 section detection domain model. */
data class SectionDetection(
    val chartTitle: String = "",
    val isSingleSection: Boolean = true,
    val sections: List<DetectedSection> = emptyList(),
)

/** Metadata about the scanned timetable chart or document. */
data class ChartMetadata(
    val chartTitle: String = "",
    val isSingleSection: Boolean = true,
    val pageCount: Int = 1,
    val sourceKind: String = "",
)

/** Parsed subject candidate produced before matching/deduplication against semester subjects. */
data class ParsedSubject(
    val code: String = "",
    val name: String,
    val instructor: String = "",
    val flags: Set<ScanFlag> = emptySet(),
    val confidence: Confidence = Confidence.GREEN,
)

/**
 * Parsed raw slot candidate emitted by a scanner source (deterministic parser or Worker DTO mapper)
 * before mapping, lab merging, and review analysis.
 */
data class ParsedSlot(
    val subjectCode: String = "",
    val subjectName: String,
    val componentTypeRaw: String,
    val componentType: ComponentType? = null,
    val dayOfWeek: Int,
    val startTime: String,
    val endTime: String,
    val room: String = "",
    val section: String? = null,
    val batch: String? = null,
    val instructor: String? = null,
    val units: Int? = null,
    val confidence: Confidence = Confidence.GREEN,
    val flags: Set<ScanFlag> = emptySet(),
    val provenance: Provenance? = null,
)

/** Whether an extracted subject matches an existing subject in the active semester or is new. */
sealed interface SubjectMatchStatus {
    data class MatchedExisting(val existingId: String) : SubjectMatchStatus
    data object NewSubject : SubjectMatchStatus
}

/** Editable draft representation of a scanned subject ready for user review before import. */
data class ImportedSubjectDraft(
    val draftId: String,
    val code: String?,
    val name: String,
    val instructorName: String?,
    val colorArgb: Long,
    val matchStatus: SubjectMatchStatus,
    val isIncluded: Boolean = true,
)

/** Editable draft representation of a scanned weekly slot ready for review before import. */
data class ImportedSlotDraft(
    val draftId: String,
    val subjectDraftId: String,
    val subjectName: String,
    val componentType: ComponentType?,
    val rawComponentType: String? = null,
    val units: Int = 1,
    val hasExplicitUnitsOverride: Boolean = false,
    val dayOfWeek: Int,
    val startTimeMinutes: Int,
    val endTimeMinutes: Int,
    val roomNumber: String?,
    val section: String? = null,
    val batch: String? = null,
    val instructor: String? = null,
    val confidence: Confidence = Confidence.GREEN,
    val flags: Set<ScanFlag> = emptySet(),
    val provenance: Provenance? = null,
    val isDuplicateOfExisting: Boolean = false,
    val isDuplicateInDraft: Boolean = false,
    val overlapWarning: String? = null,
    val warningMessage: String? = null,
    val isIncluded: Boolean = !isDuplicateOfExisting && componentType != null && confidence != Confidence.RED,
)

/** Validated, deduplicated import plan produced by [io.github.ksvxydv.bunkmath.domain.TimetableImportMapper]. */
data class TimetableImportPlan(
    val subjects: List<ImportedSubjectDraft>,
    val slots: List<ImportedSlotDraft>,
    val warnings: List<String>,
    val structuredWarnings: List<ScanWarning> = emptyList(),
)

/**
 * Pure-Kotlin scan output contract produced by geometry/OCR parsers or mapped from Worker DTOs.
 */
data class ScanResult(
    val metadata: ChartMetadata = ChartMetadata(),
    val sections: List<DetectedSection> = emptyList(),
    val subjects: List<ParsedSubject> = emptyList(),
    val slots: List<ParsedSlot> = emptyList(),
    val draftSlots: List<ImportedSlotDraft> = emptyList(),
    val cellGrid: CellGrid? = null,
    val warnings: List<ScanWarning> = emptyList(),
)

/**
 * Single source of truth for resolving a timetable slot's effective unit weight.
 *
 * Explicit per-slot overrides (`1..3`) always win when present. Otherwise, lab slots inherit
 * [defaultLabUnits] (clamped to `1..2`) and non-lab slots default to `1`.
 */
fun effectiveUnits(
    componentType: ComponentType?,
    explicitUnits: Int?,
    defaultLabUnits: Int,
): Int {
    if (explicitUnits != null) return explicitUnits.coerceIn(1, 3)
    return if (componentType == ComponentType.LAB) {
        defaultLabUnits.coerceIn(1, 2)
    } else {
        1
    }
}

/** Resolves an [ImportedSlotDraft]'s effective unit weight under [defaultLabUnits]. */
fun effectiveUnits(slot: ImportedSlotDraft, defaultLabUnits: Int): Int =
    effectiveUnits(
        componentType = slot.componentType,
        explicitUnits = if (slot.hasExplicitUnitsOverride) slot.units else null,
        defaultLabUnits = defaultLabUnits,
    )
