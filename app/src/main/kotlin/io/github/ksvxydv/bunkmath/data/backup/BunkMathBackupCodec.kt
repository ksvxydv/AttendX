package io.github.ksvxydv.bunkmath.data.backup

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull

/**
 * Versioned JSON serializer and strict integrity validator for BunkMath backups (`schemaVersion = 1`).
 */
object BunkMathBackupCodec {

    private val json = Json {
        encodeDefaults = true
        prettyPrint = true
        ignoreUnknownKeys = true
        isLenient = false
    }

    fun encode(payload: BunkMathBackupPayload): String = json.encodeToString(payload)

    /**
     * Parses [rawJson] and validates schema version, JSON structure, enum values, numeric ranges,
     * primary-key uniqueness, and foreign-key references before any database mutation occurs.
     *
     * @throws BackupValidationException if any validation check fails.
     */
    fun decodeAndValidate(rawJson: String): ValidatedBackup {
        val normalizedJson = rawJson.removePrefix("\uFEFF")
        if (normalizedJson.isBlank()) {
            throw BackupValidationException("Backup file is empty.")
        }

        val rootElement = try {
            json.parseToJsonElement(normalizedJson)
        } catch (e: SerializationException) {
            throw BackupValidationException("Malformed JSON backup file.", e)
        } catch (e: IllegalArgumentException) {
            throw BackupValidationException("Malformed JSON backup file.", e)
        }

        val rootObject = rootElement as? JsonObject
            ?: throw BackupValidationException("Backup root must be a JSON object.")

        val versionElement = rootObject["schemaVersion"] as? JsonPrimitive
            ?: throw BackupValidationException("Missing required field: schemaVersion.")
        if (versionElement.isString) {
            throw BackupValidationException("Field schemaVersion must be an integer.")
        }
        val schemaVersion = versionElement.intOrNull
            ?: throw BackupValidationException("Field schemaVersion must be an integer.")
        if (schemaVersion != BunkMathBackupPayload.CURRENT_SCHEMA_VERSION) {
            throw BackupValidationException(
                "Unsupported backup schema version: $schemaVersion (expected ${BunkMathBackupPayload.CURRENT_SCHEMA_VERSION}).",
            )
        }

        val payload = try {
            json.decodeFromJsonElement<BunkMathBackupPayload>(rootObject)
        } catch (e: SerializationException) {
            throw BackupValidationException("Invalid backup structure: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw BackupValidationException("Invalid backup structure: ${e.message}", e)
        }

        return validatePayload(payload)
    }

    private fun validatePayload(payload: BunkMathBackupPayload): ValidatedBackup {
        if (payload.exportedAtMillis < 0L) {
            throw BackupValidationException("exportedAtMillis must be >= 0.")
        }

        val semesterIds = HashSet<String>(payload.semesters.size)
        var activeSemesterCount = 0
        val semesters = payload.semesters.map { dto ->
            requireNonBlankId(dto.id, "semester")
            if (!semesterIds.add(dto.id)) {
                throw BackupValidationException("Duplicate semester id: ${dto.id}")
            }
            if (dto.name.isBlank()) {
                throw BackupValidationException("Semester ${dto.id} has a blank name.")
            }
            requireNonNegativeTimestamp(dto.updatedAt, "semester ${dto.id}")
            if (dto.isActive) {
                activeSemesterCount++
                if (activeSemesterCount > 1) {
                    throw BackupValidationException("Backup cannot have more than one active semester.")
                }
            }
            val policy = parseEnum<ExcusedPolicy>(dto.excusedPolicy, "semester ${dto.id} excusedPolicy")
            buildDomain("semester ${dto.id}") {
                Semester(
                    id = dto.id,
                    name = dto.name,
                    startDateEpochDay = dto.startDateEpochDay,
                    endDateEpochDay = dto.endDateEpochDay,
                    defaultTargetPercent = dto.defaultTargetPercent,
                    excusedPolicy = policy,
                    isActive = dto.isActive,
                    updatedAt = dto.updatedAt,
                )
            }
        }

        if (semesters.isNotEmpty() && activeSemesterCount != 1) {
            throw BackupValidationException(
                "Backup must contain exactly one active semester (found $activeSemesterCount).",
            )
        }
        if (semesters.isEmpty()) {
            throw BackupValidationException(
                "Backup must contain exactly one active semester (found 0).",
            )
        }

        val subjectIds = HashSet<String>(payload.subjects.size)
        val subjects = payload.subjects.map { dto ->
            requireNonBlankId(dto.id, "subject")
            if (!subjectIds.add(dto.id)) {
                throw BackupValidationException("Duplicate subject id: ${dto.id}")
            }
            if (dto.semesterId !in semesterIds) {
                throw BackupValidationException(
                    "Subject ${dto.id} references missing semesterId: ${dto.semesterId}",
                )
            }
            if (dto.name.isBlank()) {
                throw BackupValidationException("Subject ${dto.id} has a blank name.")
            }
            requireNonNegativeTimestamp(dto.updatedAt, "subject ${dto.id}")
            buildDomain("subject ${dto.id}") {
                Subject(
                    id = dto.id,
                    semesterId = dto.semesterId,
                    name = dto.name,
                    code = dto.code,
                    colorArgb = dto.colorArgb,
                    targetPercentOverride = dto.targetPercentOverride,
                    instructorName = dto.instructorName,
                    meetingUrl = dto.meetingUrl,
                    isArchived = dto.isArchived,
                    updatedAt = dto.updatedAt,
                )
            }
        }

        val baselineKeys = HashSet<Pair<String, ComponentType>>(payload.baselines.size)
        val baselines = payload.baselines.map { dto ->
            if (dto.subjectId !in subjectIds) {
                throw BackupValidationException(
                    "Baseline references missing subjectId: ${dto.subjectId}",
                )
            }
            val componentType = parseEnum<ComponentType>(
                dto.componentType,
                "baseline (${dto.subjectId}) componentType",
            )
            if (!baselineKeys.add(dto.subjectId to componentType)) {
                throw BackupValidationException(
                    "Duplicate baseline for subjectId=${dto.subjectId}, componentType=$componentType",
                )
            }
            requireNonNegativeTimestamp(dto.updatedAt, "baseline (${dto.subjectId}, $componentType)")
            buildDomain("baseline (${dto.subjectId}, $componentType)") {
                SubjectBaseline(
                    subjectId = dto.subjectId,
                    componentType = componentType,
                    attendedUnits = dto.attendedUnits,
                    totalUnits = dto.totalUnits,
                    updatedAt = dto.updatedAt,
                )
            }
        }

        val slotById = HashMap<String, TimetableSlot>(payload.timetableSlots.size)
        val slots = payload.timetableSlots.map { dto ->
            requireNonBlankId(dto.id, "timetableSlot")
            if (dto.id in slotById) {
                throw BackupValidationException("Duplicate timetableSlot id: ${dto.id}")
            }
            if (dto.subjectId !in subjectIds) {
                throw BackupValidationException(
                    "TimetableSlot ${dto.id} references missing subjectId: ${dto.subjectId}",
                )
            }
            val componentType = parseEnum<ComponentType>(
                dto.componentType,
                "timetableSlot ${dto.id} componentType",
            )
            requireNonNegativeTimestamp(dto.updatedAt, "timetableSlot ${dto.id}")
            val slot = buildDomain("timetableSlot ${dto.id}") {
                TimetableSlot(
                    id = dto.id,
                    subjectId = dto.subjectId,
                    componentType = componentType,
                    units = dto.units,
                    dayOfWeek = dto.dayOfWeek,
                    startTimeMinutes = dto.startTimeMinutes,
                    endTimeMinutes = dto.endTimeMinutes,
                    roomNumber = dto.roomNumber,
                    effectiveFromEpochDay = dto.effectiveFromEpochDay,
                    effectiveToEpochDay = dto.effectiveToEpochDay,
                    updatedAt = dto.updatedAt,
                )
            }
            slotById[slot.id] = slot
            slot
        }

        val recordIds = HashSet<String>(payload.attendanceRecords.size)
        val slotDateKeys = HashSet<Pair<String, Long>>(payload.attendanceRecords.size)
        val records = payload.attendanceRecords.map { dto ->
            requireNonBlankId(dto.id, "attendanceRecord")
            if (!recordIds.add(dto.id)) {
                throw BackupValidationException("Duplicate attendanceRecord id: ${dto.id}")
            }
            if (dto.subjectId !in subjectIds) {
                throw BackupValidationException(
                    "AttendanceRecord ${dto.id} references missing subjectId: ${dto.subjectId}",
                )
            }
            val slotId = dto.slotId
            if (slotId != null) {
                if (slotId.isBlank()) {
                    throw BackupValidationException("AttendanceRecord ${dto.id} has a blank slotId.")
                }
                val referencedSlot = slotById[slotId]
                    ?: throw BackupValidationException(
                        "AttendanceRecord ${dto.id} references missing slotId: $slotId",
                    )
                if (referencedSlot.subjectId != dto.subjectId) {
                    throw BackupValidationException(
                        "AttendanceRecord ${dto.id} subjectId (${dto.subjectId}) does not match slot $slotId subjectId (${referencedSlot.subjectId}).",
                    )
                }
                if (!slotDateKeys.add(slotId to dto.dateEpochDay)) {
                    throw BackupValidationException(
                        "Duplicate attendanceRecord for slotId=$slotId, dateEpochDay=${dto.dateEpochDay}",
                    )
                }
            }
            val componentType = parseEnum<ComponentType>(
                dto.componentType,
                "attendanceRecord ${dto.id} componentType",
            )
            val status = parseEnum<AttendanceStatus>(
                dto.status,
                "attendanceRecord ${dto.id} status",
            )
            requireNonNegativeTimestamp(dto.updatedAt, "attendanceRecord ${dto.id}")
            buildDomain("attendanceRecord ${dto.id}") {
                AttendanceRecord(
                    id = dto.id,
                    subjectId = dto.subjectId,
                    componentType = componentType,
                    slotId = slotId,
                    dateEpochDay = dto.dateEpochDay,
                    status = status,
                    unitsSnapshot = dto.unitsSnapshot,
                    note = dto.note,
                    updatedAt = dto.updatedAt,
                )
            }
        }

        val holidayIds = HashSet<String>(payload.holidays.size)
        val holidays = payload.holidays.map { dto ->
            requireNonBlankId(dto.id, "holiday")
            if (!holidayIds.add(dto.id)) {
                throw BackupValidationException("Duplicate holiday id: ${dto.id}")
            }
            if (dto.semesterId !in semesterIds) {
                throw BackupValidationException(
                    "Holiday ${dto.id} references missing semesterId: ${dto.semesterId}",
                )
            }
            if (dto.label.isBlank()) {
                throw BackupValidationException("Holiday ${dto.id} has a blank label.")
            }
            requireNonNegativeTimestamp(dto.updatedAt, "holiday ${dto.id}")
            buildDomain("holiday ${dto.id}") {
                Holiday(
                    id = dto.id,
                    semesterId = dto.semesterId,
                    startDateEpochDay = dto.startDateEpochDay,
                    endDateEpochDay = dto.endDateEpochDay,
                    label = dto.label,
                    updatedAt = dto.updatedAt,
                )
            }
        }

        payload.preferences?.let { prefs ->
            if (prefs.defaultLabUnits !in 1..2) {
                throw BackupValidationException(
                    "Invalid preferences.defaultLabUnits: ${prefs.defaultLabUnits} (expected 1 or 2).",
                )
            }
        }

        return ValidatedBackup(
            semesters = semesters,
            subjects = subjects,
            baselines = baselines,
            timetableSlots = slots,
            attendanceRecords = records,
            holidays = holidays,
            preferences = payload.preferences,
            summary = BackupSummary(
                schemaVersion = payload.schemaVersion,
                exportedAtMillis = payload.exportedAtMillis,
                semesterCount = semesters.size,
                subjectCount = subjects.size,
                baselineCount = baselines.size,
                timetableSlotCount = slots.size,
                attendanceRecordCount = records.size,
                holidayCount = holidays.size,
            ),
        )
    }

    private fun requireNonBlankId(id: String, entityLabel: String) {
        if (id.isBlank()) {
            throw BackupValidationException("Found $entityLabel with blank id.")
        }
    }

    private fun requireNonNegativeTimestamp(updatedAt: Long, entityLabel: String) {
        if (updatedAt < 0L) {
            throw BackupValidationException("Invalid updatedAt ($updatedAt) on $entityLabel.")
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String, fieldLabel: String): T {
        return enumValues<T>().firstOrNull { it.name == raw }
            ?: throw BackupValidationException("Invalid value '$raw' for $fieldLabel.")
    }

    private inline fun <T> buildDomain(label: String, block: () -> T): T {
        return try {
            block()
        } catch (e: IllegalArgumentException) {
            throw BackupValidationException("Invalid $label: ${e.message}", e)
        }
    }
}
