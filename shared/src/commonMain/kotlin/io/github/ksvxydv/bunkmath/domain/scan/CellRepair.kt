package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.model.ComponentType

/** Optional document-derived vocabulary hints sent with `repair-cells` / `transcribe-crops`. */
data class RepairVocabulary(
    val subjects: List<String> = emptyList(),
    val sections: List<String> = emptyList(),
    val instructors: List<String> = emptyList(),
    val rooms: List<String> = emptyList(),
)

/** Text-only flagged `RED` cell sent to `repair-cells`. */
data class CellRepairInput(
    val cellRef: String,
    val rawText: String,
    val dayOfWeek: Int? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val reason: String? = null,
)

/** Lossless PNG or WebP crop of a failed/unparsed `RED` image cell sent to `transcribe-crops`. */
data class CropTranscribeInput(
    val cellRef: String,
    val mimeType: String,
    val base64Data: String,
    val dayOfWeek: Int? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val ocrHint: String? = null,
)

/** Metadata envelope returned alongside every successful Worker v2 / BYOK repair response. */
data class RepairMeta(
    val requestId: String,
    val provider: String,
    val model: String,
    val degraded: Boolean,
    val latencyMs: Long,
    val cached: Boolean = false,
    val schemaVersion: Int = 2,
)

/** One repaired slot candidate parsed from a Worker v2 / BYOK response. */
data class RepairedSlotCandidate(
    val subjectCode: String = "",
    val subjectName: String,
    val componentType: ComponentType,
    val dayOfWeek: Int? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val room: String = "",
    val section: String = "",
    val batch: String = "",
    val instructor: String = "",
)

/** Repair outcome for a single `cellRef`. */
data class RepairedCellResult(
    val cellRef: String,
    val rawText: String,
    val unparseable: Boolean = false,
    val note: String? = null,
    val slots: List<RepairedSlotCandidate> = emptyList(),
)

/** Typed outcome returned by the Worker v2 / BYOK repair client. */
sealed interface RepairOutcome {
    data class Success(
        val results: List<RepairedCellResult>,
        val meta: RepairMeta,
    ) : RepairOutcome

    data class Failure(
        val error: ScannerError,
        val meta: RepairMeta? = null,
    ) : RepairOutcome
}

/**
 * Pure helper enforcing the non-negotiable degraded-model confidence cap:
 * - When `degraded == true` (e.g., `flash-lite` or secondary provider fallback), repaired slots
 *   are ALWAYS capped at [Confidence.AMBER] and tagged with [ScanFlag.DEGRADED_MODEL].
 * - When `degraded == false` and the repaired slot has valid component type & time range, it is
 *   promoted to [Confidence.AMBER] (still visibly reviewable) or [Confidence.GREEN] when full
 *   metadata is present.
 */
object RepairConfidencePolicy {
    fun resolveConfidenceAndFlags(
        degraded: Boolean,
        existingFlags: Set<ScanFlag>,
        hasCompleteSchedule: Boolean,
    ): Pair<Confidence, Set<ScanFlag>> {
        return if (degraded) {
            Confidence.AMBER to (existingFlags + ScanFlag.DEGRADED_MODEL)
        } else if (hasCompleteSchedule) {
            Confidence.GREEN to (existingFlags - ScanFlag.DEGRADED_MODEL)
        } else {
            Confidence.AMBER to (existingFlags - ScanFlag.DEGRADED_MODEL)
        }
    }
}
