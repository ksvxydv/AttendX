package io.github.ksvxydv.bunkmath.data

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.backup.AppPrivateSafetyBackupWriter
import io.github.ksvxydv.bunkmath.data.backup.BackupManager
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferences
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferencesStore
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BackupUndoRestoreTest {

    private lateinit var database: BunkMathDatabase
    private lateinit var safetyStore: AppPrivateSafetyBackupWriter
    private lateinit var backupManager: BackupManager
    private var widgetTriggerCount = 0
    private var alarmTriggerCount = 0
    private var storedPrefs = BackupPreferences(remindersEnabled = true, exactAlarmEnabled = true)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        database = Room.inMemoryDatabaseBuilder(context, BunkMathDatabase::class.java)
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()

        safetyStore = AppPrivateSafetyBackupWriter(context)
        widgetTriggerCount = 0
        alarmTriggerCount = 0
        storedPrefs = BackupPreferences(remindersEnabled = true, exactAlarmEnabled = true)

        backupManager = BackupManager(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            preferencesStore = object : BackupPreferencesStore {
                override suspend fun snapshot(): BackupPreferences = storedPrefs
                override suspend fun restore(preferences: BackupPreferences) {
                    storedPrefs = preferences
                }
            },
            safetyBackupWriter = safetyStore,
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() {
                    widgetTriggerCount++
                }
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() {
                    alarmTriggerCount++
                }
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = 1_000_000L
            },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun undoLastRestore_restoresPriorSubjectsRecordsAndPreferences_andClearsSnapshot() = runTest {
        safetyStore.clearSafetyBackup()
        assertFalse(backupManager.hasSafetyBackup())

        val startDay = LocalDate.of(2026, 8, 1).toEpochDay()
        val endDay = LocalDate.of(2026, 12, 20).toEpochDay()

        // Seed state B (the backup we will import to overwrite state A)
        database.semesterDao().upsert(
            Semester(
                id = "sem-new",
                name = "Imported Semester",
                startDateEpochDay = startDay,
                endDateEpochDay = endDay,
                defaultTargetPercent = 85,
                excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT,
                isActive = true,
            ).toEntity(),
        )
        database.subjectDao().upsert(
            Subject(
                id = "sub-new",
                semesterId = "sem-new",
                name = "Distributed Systems",
                code = "CS401",
                colorArgb = 0xFF6366F1,
            ).toEntity(),
        )
        storedPrefs = BackupPreferences(remindersEnabled = false, exactAlarmEnabled = false)
        val importedBackupJson = backupManager.exportJson().json

        // Clear DB and seed state A (the user's live data before restoring)
        database.attendanceRecordDao().deleteAll()
        database.subjectDao().deleteAll()
        database.semesterDao().deleteAll()
        database.semesterDao().upsert(
            Semester(
                id = "sem-orig",
                name = "Original Semester",
                startDateEpochDay = startDay,
                endDateEpochDay = endDay,
                defaultTargetPercent = 75,
                excusedPolicy = ExcusedPolicy.EXCLUDE,
                isActive = true,
            ).toEntity(),
        )
        database.subjectDao().upsert(
            Subject(
                id = "sub-orig",
                semesterId = "sem-orig",
                name = "Compiler Design",
                code = "CS305",
                colorArgb = 0xFF34D399,
            ).toEntity(),
        )
        database.attendanceRecordDao().upsert(
            AttendanceRecord(
                id = "rec-orig",
                subjectId = "sub-orig",
                componentType = ComponentType.LECTURE,
                slotId = null,
                dateEpochDay = startDay + 2,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
            ).toEntity(),
        )
        storedPrefs = BackupPreferences(remindersEnabled = true, exactAlarmEnabled = true)

        // Step 1: Restore imported backup -> creates safety snapshot of state A
        backupManager.importJson(importedBackupJson)
        assertTrue(backupManager.hasSafetyBackup())
        val summary = backupManager.inspectSafetyBackup()
        assertNotNull(summary)
        assertEquals(1, summary?.subjectCount)
        assertEquals(1, summary?.attendanceRecordCount)
        assertEquals(listOf("sub-new"), database.subjectDao().getAll().map { it.id })
        assertTrue(database.attendanceRecordDao().getAll().isEmpty())
        assertFalse(storedPrefs.remindersEnabled)

        // Step 2: Undo last restore -> restores state A and clears safety snapshot
        widgetTriggerCount = 0
        alarmTriggerCount = 0
        val restoredSummary = backupManager.undoLastRestore()

        assertEquals(1, restoredSummary.subjectCount)
        assertEquals(1, restoredSummary.attendanceRecordCount)
        assertEquals(listOf("sem-orig"), database.semesterDao().getAll().map { it.id })
        assertEquals(listOf("sub-orig"), database.subjectDao().getAll().map { it.id })
        assertEquals(listOf("rec-orig"), database.attendanceRecordDao().getAll().map { it.id })
        assertTrue(storedPrefs.remindersEnabled)
        assertTrue(storedPrefs.exactAlarmEnabled)
        assertEquals(1, widgetTriggerCount)
        assertEquals(1, alarmTriggerCount)
        assertFalse(backupManager.hasSafetyBackup())
    }
}
