package io.github.ksvxydv.attendx.data.backup

import androidx.room.withTransaction
import io.github.ksvxydv.attendx.data.local.AttendXDatabase
import io.github.ksvxydv.attendx.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.attendx.data.local.dao.HolidayDao
import io.github.ksvxydv.attendx.data.local.dao.SemesterDao
import io.github.ksvxydv.attendx.data.local.dao.SubjectDao
import io.github.ksvxydv.attendx.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.attendx.data.mapper.toEntity
import io.github.ksvxydv.attendx.data.preferences.SettingsPreferences
import io.github.ksvxydv.attendx.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.attendx.data.repository.EpochClock
import io.github.ksvxydv.attendx.data.repository.WidgetSyncTrigger
import javax.inject.Inject
import javax.inject.Singleton

/** Abstraction for backing up and restoring reminder preferences alongside Room data. */
interface BackupPreferencesStore {
    suspend fun snapshot(): BackupPreferences?
    suspend fun restore(preferences: BackupPreferences)
}

/** Production [BackupPreferencesStore] backed by [SettingsPreferences]. */
@Singleton
class SettingsPreferencesBackupStore @Inject constructor(
    private val settingsPreferences: SettingsPreferences,
) : BackupPreferencesStore {
    override suspend fun snapshot(): BackupPreferences {
        val current = settingsPreferences.getReminderPreferences()
        return BackupPreferences(
            remindersEnabled = current.remindersEnabled,
            exactAlarmEnabled = current.exactAlarmEnabled,
        )
    }

    override suspend fun restore(preferences: BackupPreferences) {
        settingsPreferences.restoreReminderPreferences(
            remindersEnabled = preferences.remindersEnabled,
            exactAlarmEnabled = preferences.exactAlarmEnabled,
        )
    }
}

/**
 * Coordinates versioned JSON backup export and validated atomic Room import.
 *
 * Imports validate the entire payload before opening any write transaction, replace all Room tables
 * inside a single [AttendXDatabase.withTransaction] block, and then fire [WidgetSyncTrigger] and
 * [AlarmSyncTrigger].
 */
@Singleton
class BackupManager @Inject constructor(
    private val database: AttendXDatabase,
    private val semesterDao: SemesterDao,
    private val subjectDao: SubjectDao,
    private val timetableSlotDao: TimetableSlotDao,
    private val attendanceRecordDao: AttendanceRecordDao,
    private val holidayDao: HolidayDao,
    private val preferencesStore: BackupPreferencesStore,
    private val widgetSyncTrigger: WidgetSyncTrigger,
    private val alarmSyncTrigger: AlarmSyncTrigger,
    private val clock: EpochClock,
) {

    /** Captures a transactionally consistent snapshot of all local tables and serializes it to JSON. */
    suspend fun exportJson(): BackupExportResult {
        val now = clock.nowMillis()
        val snapshot = database.withTransaction {
            val semesters = semesterDao.getAll()
            val subjects = subjectDao.getAll()
            val baselines = subjectDao.getAllBaselines()
            val slots = timetableSlotDao.getAll()
            val records = attendanceRecordDao.getAll()
            val holidays = holidayDao.getAll()
            AttendXBackupPayload(
                schemaVersion = AttendXBackupPayload.CURRENT_SCHEMA_VERSION,
                exportedAtMillis = now,
                semesters = semesters.map {
                    BackupSemester(
                        id = it.id,
                        name = it.name,
                        startDateEpochDay = it.startDateEpochDay,
                        endDateEpochDay = it.endDateEpochDay,
                        defaultTargetPercent = it.defaultTargetPercent,
                        excusedPolicy = it.excusedPolicy.name,
                        isActive = it.isActive,
                        updatedAt = it.updatedAt,
                    )
                },
                subjects = subjects.map {
                    BackupSubject(
                        id = it.id,
                        semesterId = it.semesterId,
                        name = it.name,
                        code = it.code,
                        colorArgb = it.colorArgb,
                        targetPercentOverride = it.targetPercentOverride,
                        instructorName = it.instructorName,
                        meetingUrl = it.meetingUrl,
                        isArchived = it.isArchived,
                        updatedAt = it.updatedAt,
                    )
                },
                baselines = baselines.map {
                    BackupSubjectBaseline(
                        subjectId = it.subjectId,
                        componentType = it.componentType.name,
                        attendedUnits = it.attendedUnits,
                        totalUnits = it.totalUnits,
                        updatedAt = it.updatedAt,
                    )
                },
                timetableSlots = slots.map {
                    BackupTimetableSlot(
                        id = it.id,
                        subjectId = it.subjectId,
                        componentType = it.componentType.name,
                        units = it.units,
                        dayOfWeek = it.dayOfWeek,
                        startTimeMinutes = it.startTimeMinutes,
                        endTimeMinutes = it.endTimeMinutes,
                        roomNumber = it.roomNumber,
                        effectiveFromEpochDay = it.effectiveFromEpochDay,
                        effectiveToEpochDay = it.effectiveToEpochDay,
                        updatedAt = it.updatedAt,
                    )
                },
                attendanceRecords = records.map {
                    BackupAttendanceRecord(
                        id = it.id,
                        subjectId = it.subjectId,
                        componentType = it.componentType.name,
                        slotId = it.slotId,
                        dateEpochDay = it.dateEpochDay,
                        status = it.status.name,
                        unitsSnapshot = it.unitsSnapshot,
                        note = it.note,
                        updatedAt = it.updatedAt,
                    )
                },
                holidays = holidays.map {
                    BackupHoliday(
                        id = it.id,
                        semesterId = it.semesterId,
                        startDateEpochDay = it.startDateEpochDay,
                        endDateEpochDay = it.endDateEpochDay,
                        label = it.label,
                        updatedAt = it.updatedAt,
                    )
                },
                preferences = preferencesStore.snapshot(),
            )
        }

        val json = AttendXBackupCodec.encode(snapshot)
        val summary = BackupSummary(
            schemaVersion = snapshot.schemaVersion,
            exportedAtMillis = snapshot.exportedAtMillis,
            semesterCount = snapshot.semesters.size,
            subjectCount = snapshot.subjects.size,
            baselineCount = snapshot.baselines.size,
            timetableSlotCount = snapshot.timetableSlots.size,
            attendanceRecordCount = snapshot.attendanceRecords.size,
            holidayCount = snapshot.holidays.size,
        )
        return BackupExportResult(json = json, summary = summary)
    }

    /** Validates [rawJson] without modifying the database and returns its summary counts. */
    fun inspectJson(rawJson: String): BackupSummary =
        AttendXBackupCodec.decodeAndValidate(rawJson).summary

    /**
     * Validates [rawJson] completely before touching the database, replaces all local tables inside
     * a single [AttendXDatabase.withTransaction] block, restores preferences if included, and fires
     * both [WidgetSyncTrigger] and [AlarmSyncTrigger].
     */
    suspend fun importJson(rawJson: String): BackupSummary {
        val validated = AttendXBackupCodec.decodeAndValidate(rawJson)

        database.withTransaction {
            attendanceRecordDao.deleteAll()
            timetableSlotDao.deleteAll()
            subjectDao.deleteAllBaselines()
            holidayDao.deleteAll()
            subjectDao.deleteAll()
            semesterDao.deleteAll()

            if (validated.semesters.isNotEmpty()) {
                semesterDao.upsertAll(validated.semesters.map { it.toEntity() })
            }
            if (validated.subjects.isNotEmpty()) {
                subjectDao.upsertAll(validated.subjects.map { it.toEntity() })
            }
            if (validated.baselines.isNotEmpty()) {
                subjectDao.upsertAllBaselines(validated.baselines.map { it.toEntity() })
            }
            if (validated.timetableSlots.isNotEmpty()) {
                timetableSlotDao.upsertAll(validated.timetableSlots.map { it.toEntity() })
            }
            if (validated.holidays.isNotEmpty()) {
                holidayDao.upsertAll(validated.holidays.map { it.toEntity() })
            }
            if (validated.attendanceRecords.isNotEmpty()) {
                attendanceRecordDao.upsertAll(validated.attendanceRecords.map { it.toEntity() })
            }
        }

        validated.preferences?.let { prefs ->
            preferencesStore.restore(prefs)
        }

        widgetSyncTrigger.onAttendanceMutated()
        alarmSyncTrigger.rescheduleNextAlarm()

        return validated.summary
    }
}
