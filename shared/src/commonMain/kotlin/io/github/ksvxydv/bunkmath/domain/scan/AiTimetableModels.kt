package io.github.ksvxydv.bunkmath.domain.scan

/** Lossless PNG/WebP full-timetable image submitted to opt-in Worker v2 / BYOK `parse-timetable-image`. */
data class FullImageParseInput(
    val mimeType: String,
    val base64Data: String,
    val pageHint: String? = null,
)

data class AiTimetableColumn(
    val startMinutes: Int,
    val endMinutes: Int,
    val isLunch: Boolean,
)

data class AiTimetableSubject(
    val code: String? = null,
    val name: String,
    val shortName: String? = null,
)

data class AiTimetableFaculty(
    val key: String,
    val fullName: String,
)

data class AiTimetableSlot(
    val dayOfWeek: Int,
    val startMinutes: Int,
    val endMinutes: Int,
    val subjectName: String,
    val subjectCode: String? = null,
    val componentTypeRaw: String,
    val room: String? = null,
    val instructor: String? = null,
    val batch: String? = null,
    val rawText: String,
    val confidenceHint: String = "MEDIUM",
)

data class AiTimetablePayload(
    val title: String,
    val columns: List<AiTimetableColumn>,
    val subjects: List<AiTimetableSubject>,
    val faculty: List<AiTimetableFaculty>,
    val slots: List<AiTimetableSlot>,
)

sealed interface AiTimetableOutcome {
    data class Success(
        val payload: AiTimetablePayload,
        val meta: RepairMeta,
    ) : AiTimetableOutcome

    data class Failure(
        val error: ScannerError,
        val meta: RepairMeta? = null,
    ) : AiTimetableOutcome
}
