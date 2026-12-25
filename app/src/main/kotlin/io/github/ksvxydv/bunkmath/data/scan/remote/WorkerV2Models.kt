package io.github.ksvxydv.bunkmath.data.scan.remote

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableColumn
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableFaculty
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetablePayload
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableSlot
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableSubject
import io.github.ksvxydv.bunkmath.domain.scan.QuotaScope
import io.github.ksvxydv.bunkmath.domain.scan.RepairMeta
import io.github.ksvxydv.bunkmath.domain.scan.RepairedCellResult
import io.github.ksvxydv.bunkmath.domain.scan.RepairedSlotCandidate
import kotlinx.serialization.Serializable

/** Worker v2 request envelope (`schemaVersion = 2`). Supports `transcribe-crops`, `repair-cells`, and `parse-timetable-image`. */
@Serializable
data class WorkerV2RequestDto(
    val schemaVersion: Int = SCHEMA_VERSION,
    val mode: String,
    val crops: List<WorkerV2CropDto>? = null,
    val images: List<WorkerV2FullImageDto>? = null,
    val cells: List<WorkerV2CellDto>? = null,
    val hint: String? = null,
    val vocabulary: WorkerV2VocabularyDto? = null,
) {
    companion object {
        const val SCHEMA_VERSION = 2
        const val MODE_TRANSCRIBE_CROPS = "transcribe-crops"
        const val MODE_REPAIR_CELLS = "repair-cells"
        const val MODE_PARSE_TIMETABLE_IMAGE = "parse-timetable-image"
        const val MAX_CROPS = 12
        const val MAX_FULL_IMAGES = 2
        const val MAX_CELLS = 40
        const val MAX_CROP_BASE64_LENGTH = 1_500_000
    }
}

@Serializable
data class WorkerV2FullImageDto(
    val mimeType: String,
    val base64Data: String,
    val pageHint: String? = null,
)

@Serializable
data class WorkerV2CropDto(
    val cellRef: String,
    val mimeType: String,
    val base64Data: String,
    val dayOfWeek: Int? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val ocrHint: String? = null,
)

@Serializable
data class WorkerV2CellDto(
    val cellRef: String,
    val rawText: String,
    val dayOfWeek: Int? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val reason: String? = null,
)

@Serializable
data class WorkerV2VocabularyDto(
    val subjects: List<String> = emptyList(),
    val sections: List<String> = emptyList(),
    val instructors: List<String> = emptyList(),
    val rooms: List<String> = emptyList(),
)

/** Worker v2 response envelope (`ok = true` with `data`, or `ok = false` with `error`). */
@Serializable
data class WorkerV2ResponseDto(
    val ok: Boolean,
    val data: WorkerV2DataDto? = null,
    val error: WorkerV2ErrorDto? = null,
    val meta: WorkerV2MetaDto? = null,
)

@Serializable
data class WorkerV2DataDto(
    val results: List<WorkerV2CellResultDto> = emptyList(),
)

@Serializable
data class WorkerV2FullImageResponseDto(
    val ok: Boolean,
    val data: WorkerV2ParsedTimetableDto? = null,
    val error: WorkerV2ErrorDto? = null,
    val meta: WorkerV2MetaDto? = null,
)

@Serializable
data class WorkerV2ParsedTimetableDto(
    val title: String = "",
    val columns: List<WorkerV2ParsedColumnDto> = emptyList(),
    val subjects: List<WorkerV2ParsedSubjectDto> = emptyList(),
    val faculty: List<WorkerV2ParsedFacultyDto> = emptyList(),
    val slots: List<WorkerV2ParsedSlotDto> = emptyList(),
)

@Serializable
data class WorkerV2ParsedColumnDto(
    val startMinutes: Int,
    val endMinutes: Int,
    val isLunch: Boolean = false,
)

@Serializable
data class WorkerV2ParsedSubjectDto(
    val code: String? = null,
    val name: String,
    val shortName: String? = null,
)

@Serializable
data class WorkerV2ParsedFacultyDto(
    val key: String,
    val fullName: String,
)

@Serializable
data class WorkerV2ParsedSlotDto(
    val dayOfWeek: Int,
    val startMinutes: Int,
    val endMinutes: Int,
    val subjectName: String,
    val subjectCode: String? = null,
    val componentType: String,
    val room: String? = null,
    val instructor: String? = null,
    val batch: String? = null,
    val rawText: String = "",
    val confidenceHint: String = "MEDIUM",
)

@Serializable
data class WorkerV2CellResultDto(
    val cellRef: String,
    val rawText: String = "",
    val unparseable: Boolean = false,
    val note: String? = null,
    val slots: List<WorkerV2SlotDto> = emptyList(),
)

@Serializable
data class WorkerV2SlotDto(
    val subjectCode: String = "",
    val subjectName: String,
    val componentType: String,
    val dayOfWeek: Int? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val room: String = "",
    val section: String = "",
    val batch: String = "",
    val instructor: String = "",
)

@Serializable
data class WorkerV2ErrorDto(
    val kind: String,
    val message: String,
    val quota: WorkerV2QuotaDto? = null,
    val retryAfterSec: Int? = null,
)

@Serializable
data class WorkerV2QuotaDto(
    val scope: String = "unknown",
)

@Serializable
data class WorkerV2MetaDto(
    val requestId: String,
    val provider: String,
    val model: String,
    val degraded: Boolean = false,
    val latencyMs: Long = 0L,
    val cached: Boolean = false,
    val schemaVersion: Int? = null,
)

// -----------------------------------------------------------------------------
// DTO -> Pure Domain mappers
// -----------------------------------------------------------------------------

fun WorkerV2MetaDto.toDomain(): RepairMeta = RepairMeta(
    requestId = requestId,
    provider = provider,
    model = model,
    degraded = degraded,
    latencyMs = latencyMs,
    cached = cached,
    schemaVersion = schemaVersion ?: 0,
)

fun WorkerV2QuotaDto?.toScope(): QuotaScope = when (this?.scope?.lowercase()) {
    "day" -> QuotaScope.DAY
    "minute" -> QuotaScope.MINUTE
    else -> QuotaScope.UNKNOWN
}

fun WorkerV2CellResultDto.toDomain(): RepairedCellResult? {
    val cleanRef = cellRef.trim()
    if (cleanRef.isEmpty()) return null
    val mappedSlots = slots.mapNotNull { it.toDomainOrNull() }
    return RepairedCellResult(
        cellRef = cleanRef,
        rawText = rawText.trim(),
        unparseable = unparseable,
        note = note?.trim()?.takeIf { it.isNotEmpty() },
        slots = mappedSlots,
    )
}

fun WorkerV2ParsedTimetableDto.toDomain(): AiTimetablePayload = AiTimetablePayload(
    title = title.trim(),
    columns = columns.map { AiTimetableColumn(it.startMinutes, it.endMinutes, it.isLunch) },
    subjects = subjects.map { AiTimetableSubject(it.code?.trim(), it.name.trim(), it.shortName?.trim()) },
    faculty = faculty.map { AiTimetableFaculty(it.key.trim(), it.fullName.trim()) },
    slots = slots.map {
        AiTimetableSlot(
            dayOfWeek = it.dayOfWeek,
            startMinutes = it.startMinutes,
            endMinutes = it.endMinutes,
            subjectName = it.subjectName.trim(),
            subjectCode = it.subjectCode?.trim(),
            componentTypeRaw = it.componentType.trim(),
            room = it.room?.trim(),
            instructor = it.instructor?.trim(),
            batch = it.batch?.trim(),
            rawText = it.rawText.trim(),
            confidenceHint = it.confidenceHint.trim(),
        )
    },
)

fun WorkerV2SlotDto.toDomainOrNull(): RepairedSlotCandidate? {
    val cleanName = subjectName.trim()
    if (cleanName.isEmpty()) return null
    val resolvedType = when (componentType.trim().uppercase()) {
        "LECTURE", "L" -> ComponentType.LECTURE
        "LAB", "PRACTICAL", "P" -> ComponentType.LAB
        "TUTORIAL", "T" -> ComponentType.TUTORIAL
        else -> return null
    }
    return RepairedSlotCandidate(
        subjectCode = subjectCode.trim(),
        subjectName = cleanName,
        componentType = resolvedType,
        dayOfWeek = dayOfWeek?.takeIf { it in 1..7 },
        startTime = startTime?.trim()?.takeIf { it.isNotEmpty() },
        endTime = endTime?.trim()?.takeIf { it.isNotEmpty() },
        room = room.trim(),
        section = section.trim(),
        batch = batch.trim(),
        instructor = instructor.trim(),
    )
}
