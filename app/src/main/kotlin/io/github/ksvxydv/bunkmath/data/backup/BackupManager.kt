package io.github.ksvxydv.bunkmath.data.backup

import android.content.Context
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.bunkmath.data.local.dao.HolidayDao
import io.github.ksvxydv.bunkmath.data.local.dao.SemesterDao
import io.github.ksvxydv.bunkmath.data.local.dao.SubjectDao
import io.github.ksvxydv.bunkmath.data.local.dao.TimetableSlotDao
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.preferences.ThemeMode
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Abstraction for backing up and restoring user preferences alongside Room data. */
interface BackupPreferencesStore {
    suspend fun snapshot(): BackupPreferences?
    suspend fun restore(preferences: BackupPreferences)
}

/** Abstraction for writing, reading, and clearing a pre-restore safety backup in app-private storage. */
interface SafetyBackupWriter {
    suspend fun writeSafetyBackup(json: String)
    suspend fun hasSafetyBackup(): Boolean = false
    suspend fun readSafetyBackup(): String? = null
    suspend fun clearSafetyBackup() = Unit
}

/** Production [SafetyBackupWriter] writing atomically to app-private files. */
@Singleton
class AppPrivateSafetyBackupWriter @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SafetyBackupWriter {
    private fun safetyFile(): File = File(File(context.filesDir, "backups"), "pre-restore-safety.json")

    override suspend fun writeSafetyBackup(json: String) {
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "backups")
            if (!dir.exists()) {
                dir.mkdirs()
            }
            val tmpFile = File(dir, "pre-restore-safety.json.tmp")
            val targetFile = File(dir, "pre-restore-safety.json")
            tmpFile.writeText(json, Charsets.UTF_8)
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
        }
    }

    override suspend fun hasSafetyBackup(): Boolean =
        withContext(Dispatchers.IO) {
            val file = safetyFile()
            file.exists() && file.length() > 0L
        }

    override suspend fun readSafetyBackup(): String? =
        withContext(Dispatchers.IO) {
            val file = safetyFile()
            if (!file.exists() || file.length() <= 0L) return@withContext null
            file.readText(Charsets.UTF_8)
        }

    override suspend fun clearSafetyBackup() {
        withContext(Dispatchers.IO) {
            val file = safetyFile()
            if (file.exists()) {
                file.delete()
            }
            val tmpFile = File(File(context.filesDir, "backups"), "pre-restore-safety.json.tmp")
            if (tmpFile.exists()) {
                tmpFile.delete()
            }
        }
    }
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
            themeMode = current.themeMode.name,
            favoriteSubjectIds = current.favoriteSubjectIds.sorted(),
            defaultLabUnits = current.defaultLabUnits,
        )
    }

    override suspend fun restore(preferences: BackupPreferences) {
        val resolvedTheme = runCatching { ThemeMode.valueOf(preferences.themeMode) }
            .getOrDefault(ThemeMode.DARK)
        settingsPreferences.restoreReminderPreferences(
            remindersEnabled = preferences.remindersEnabled,
            exactAlarmEnabled = preferences.exactAlarmEnabled,
            themeMode = resolvedTheme,
            favoriteSubjectIds = preferences.favoriteSubjectIds.toSet(),
            defaultLabUnits = preferences.defaultLabUnits,
        )
    }
}

/**
 * Coordinates versioned JSON backup export and atomic, fault-tolerant restore across DataStore
 * and Room.
 *
 * Restores:
 * 1. Validate the entire payload before mutating anything (including exact active semester check).
 * 2. Snapshot current DataStore preferences *before* starting any Room transaction.
 * 3. Write a pre-restore safety backup to app-private storage.
 * 4. Replace all Room tables inside a single [BunkMathDatabase.withTransaction] block.
 * 5. Apply incoming DataStore preferences *after* the Room transaction commits, so process death
 *    or a database failure cannot leave preferences and Room mismatched.
 * 6. Fire [WidgetSyncTrigger] and [AlarmSyncTrigger].
 */
@Singleton
class BackupManager @Inject constructor(
    private val database: BunkMathDatabase,
    private val semesterDao: SemesterDao,
    private val subjectDao: SubjectDao,
    private val timetableSlotDao: TimetableSlotDao,
    private val attendanceRecordDao: AttendanceRecordDao,
    private val holidayDao: HolidayDao,
    private val preferencesStore: BackupPreferencesStore,
    private val safetyBackupWriter: SafetyBackupWriter,
    private val widgetSyncTrigger: WidgetSyncTrigger,
    private val alarmSyncTrigger: AlarmSyncTrigger,
    private val clock: EpochClock,
) {

    /**
     * Captures DataStore preferences *before* starting the Room transaction, then exports a
     * transactionally consistent snapshot of all local tables to JSON.
     */
    suspend fun exportJson(): BackupExportResult {
        val now = clock.nowMillis()
        val preferencesSnapshot = preferencesStore.snapshot()
        val snapshot = database.withTransaction {
            val semesters = semesterDao.getAll()
            val subjects = subjectDao.getAll()
            val baselines = subjectDao.getAllBaselines()
            val slots = timetableSlotDao.getAll()
            val records = attendanceRecordDao.getAll()
            val holidays = holidayDao.getAll()
            BunkMathBackupPayload(
                schemaVersion = BunkMathBackupPayload.CURRENT_SCHEMA_VERSION,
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
                preferences = preferencesSnapshot,
            )
        }

        val json = BunkMathBackupCodec.encode(snapshot)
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
        BunkMathBackupCodec.decodeAndValidate(rawJson).summary

    /** Returns true when a pre-restore safety snapshot exists on disk. */
    suspend fun hasSafetyBackup(): Boolean = safetyBackupWriter.hasSafetyBackup()

    /** Validates and returns summary counts of the pre-restore safety snapshot, or null if absent/invalid. */
    suspend fun inspectSafetyBackup(): BackupSummary? {
        val raw = safetyBackupWriter.readSafetyBackup() ?: return null
        return runCatching { BunkMathBackupCodec.decodeAndValidate(raw).summary }.getOrNull()
    }

    /**
     * Atomically restores validated [rawJson] to Room first (with a pre-restore safety backup) and
     * applies DataStore preferences only after the Room transaction commits.
     */
    suspend fun importJson(rawJson: String): BackupSummary {
        val validated = BunkMathBackupCodec.decodeAndValidate(rawJson)

        // Capture a pre-restore safety backup in app-private storage before mutating anything.
        val safetyBackup = exportJson()
        safetyBackupWriter.writeSafetyBackup(safetyBackup.json)

        return restoreValidatedPayload(validated)
    }

    /**
     * Restores the previously captured pre-restore safety snapshot through the exact same
     * transactional Room restore path, clears the snapshot once committed, then syncs alarms and widget.
     */
    suspend fun undoLastRestore(): BackupSummary {
        val rawSafetyJson = safetyBackupWriter.readSafetyBackup()
            ?: throw IllegalStateException("No pre-restore snapshot is available.")
        val validated = BunkMathBackupCodec.decodeAndValidate(rawSafetyJson)
        val summary = restoreValidatedPayload(validated)
        safetyBackupWriter.clearSafetyBackup()
        return summary
    }

    private suspend fun restoreValidatedPayload(validated: ValidatedBackup): BackupSummary {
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

        // Apply DataStore preferences only after Room commits so failures leave prefs untouched.
        // If preference restore fails after commit, still refresh side effects and report partial success.
        var preferencesWarning: String? = null
        validated.preferences?.let { targetPrefs ->
            try {
                preferencesStore.restore(targetPrefs)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                preferencesWarning = e.message?.takeIf { it.isNotBlank() }
                    ?: "Settings could not be restored."
            }
        }

        widgetSyncTrigger.onAttendanceMutated()
        alarmSyncTrigger.rescheduleNextAlarm()

        return validated.summary.copy(preferencesRestoreWarning = preferencesWarning)
    }
}
