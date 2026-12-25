package io.github.ksvxydv.bunkmath.data.backup

import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.serialization.Serializable

/** Versioned JSON backup container (`schemaVersion = 1`). */
@Serializable
data class BunkMathBackupPayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long,
    val semesters: List<BackupSemester>,
    val subjects: List<BackupSubject>,
    val baselines: List<BackupSubjectBaseline> = emptyList(),
    val timetableSlots: List<BackupTimetableSlot> = emptyList(),
    val attendanceRecords: List<BackupAttendanceRecord> = emptyList(),
    val holidays: List<BackupHoliday> = emptyList(),
    val preferences: BackupPreferences? = null,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

@Serializable
data class BackupSemester(
    val id: String,
    val name: String,
    val startDateEpochDay: Long,
    val endDateEpochDay: Long,
    val defaultTargetPercent: Int,
    val excusedPolicy: String,
    val isActive: Boolean,
    val updatedAt: Long,
)

@Serializable
data class BackupSubject(
    val id: String,
    val semesterId: String,
    val name: String,
    val code: String? = null,
    val colorArgb: Long,
    val targetPercentOverride: Int? = null,
    val instructorName: String? = null,
    val meetingUrl: String? = null,
    val isArchived: Boolean,
    val updatedAt: Long,
)

@Serializable
data class BackupSubjectBaseline(
    val subjectId: String,
    val componentType: String,
    val attendedUnits: Int,
    val totalUnits: Int,
    val updatedAt: Long,
)

@Serializable
data class BackupTimetableSlot(
    val id: String,
    val subjectId: String,
    val componentType: String,
    val units: Int,
    val dayOfWeek: Int,
    val startTimeMinutes: Int,
    val endTimeMinutes: Int,
    val roomNumber: String? = null,
    val effectiveFromEpochDay: Long,
    val effectiveToEpochDay: Long? = null,
    val updatedAt: Long,
)

@Serializable
data class BackupAttendanceRecord(
    val id: String,
    val subjectId: String,
    val componentType: String,
    val slotId: String? = null,
    val dateEpochDay: Long,
    val status: String,
    val unitsSnapshot: Int,
    val note: String? = null,
    val updatedAt: Long,
)

@Serializable
data class BackupHoliday(
    val id: String,
    val semesterId: String,
    val startDateEpochDay: Long,
    val endDateEpochDay: Long,
    val label: String,
    val updatedAt: Long,
)

@Serializable
data class BackupPreferences(
    val remindersEnabled: Boolean = true,
    val exactAlarmEnabled: Boolean = true,
    val themeMode: String = "DARK",
    val favoriteSubjectIds: List<String> = emptyList(),
    val defaultLabUnits: Int = 1,
)

/** Summary counts for a validated or exported backup payload. */
data class BackupSummary(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val semesterCount: Int,
    val subjectCount: Int,
    val baselineCount: Int,
    val timetableSlotCount: Int,
    val attendanceRecordCount: Int,
    val holidayCount: Int,
    val preferencesRestoreWarning: String? = null,
)

/** Validated domain-level backup snapshot ready for atomic Room replacement. */
data class ValidatedBackup(
    val semesters: List<Semester>,
    val subjects: List<Subject>,
    val baselines: List<SubjectBaseline>,
    val timetableSlots: List<TimetableSlot>,
    val attendanceRecords: List<AttendanceRecord>,
    val holidays: List<Holiday>,
    val preferences: BackupPreferences?,
    val summary: BackupSummary,
)

/** Result returned by exporting local data to JSON. */
data class BackupExportResult(
    val json: String,
    val summary: BackupSummary,
)

/** Thrown when a backup JSON file fails syntax, schema-version, range, enum, or FK checks. */
class BackupValidationException(
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)
