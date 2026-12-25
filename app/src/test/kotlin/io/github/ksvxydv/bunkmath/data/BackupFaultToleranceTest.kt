package io.github.ksvxydv.bunkmath.data

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.backup.BunkMathBackupCodec
import io.github.ksvxydv.bunkmath.data.backup.BunkMathBackupPayload
import io.github.ksvxydv.bunkmath.data.backup.BackupManager
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferences
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferencesStore
import io.github.ksvxydv.bunkmath.data.backup.BackupSemester
import io.github.ksvxydv.bunkmath.data.backup.BackupValidationException
import io.github.ksvxydv.bunkmath.data.backup.SafetyBackupWriter
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.Semester
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BackupFaultToleranceTest {

    private lateinit var database: BunkMathDatabase
    private var storedPrefs = BackupPreferences(
        remindersEnabled = true,
        exactAlarmEnabled = true,
        themeMode = "DARK",
        favoriteSubjectIds = listOf("orig-fav"),
    )
    private var safetyBackupWritten: String? = null
    private var failNextPrefsWrite = false

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BunkMathDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        storedPrefs = BackupPreferences(
            remindersEnabled = true,
            exactAlarmEnabled = true,
            themeMode = "DARK",
            favoriteSubjectIds = listOf("orig-fav"),
        )
        safetyBackupWritten = null
        failNextPrefsWrite = false
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun createManager(db: BunkMathDatabase = database): BackupManager = BackupManager(
        database = db,
        semesterDao = db.semesterDao(),
        subjectDao = db.subjectDao(),
        timetableSlotDao = db.timetableSlotDao(),
        attendanceRecordDao = db.attendanceRecordDao(),
        holidayDao = db.holidayDao(),
        preferencesStore = object : BackupPreferencesStore {
            override suspend fun snapshot(): BackupPreferences = storedPrefs
            override suspend fun restore(preferences: BackupPreferences) {
                if (failNextPrefsWrite) {
                    failNextPrefsWrite = false
                    throw IOException("Simulated DataStore write failure")
                }
                storedPrefs = preferences
            }
        },
        safetyBackupWriter = object : SafetyBackupWriter {
            override suspend fun writeSafetyBackup(json: String) {
                safetyBackupWritten = json
            }
        },
        widgetSyncTrigger = object : WidgetSyncTrigger {
            override suspend fun onAttendanceMutated() = Unit
        },
        alarmSyncTrigger = object : AlarmSyncTrigger {
            override suspend fun rescheduleNextAlarm() = Unit
        },
        clock = object : EpochClock {
            override fun nowMillis(): Long = 100_000L
        },
    )

    private fun validPayload(
        themeMode: String = "LIGHT",
        favorites: List<String> = listOf("sub-1", "sub-2"),
        isActive: Boolean = true,
    ): BunkMathBackupPayload {
        val start = LocalDate.of(2026, 8, 1).toEpochDay()
        val end = LocalDate.of(2026, 12, 1).toEpochDay()
        return BunkMathBackupPayload(
            schemaVersion = 1,
            exportedAtMillis = 100_000L,
            semesters = listOf(
                BackupSemester("sem-new", "Spring 2027", start, end, 75, "EXCLUDE", isActive, 100L),
            ),
            subjects = emptyList(),
            preferences = BackupPreferences(
                remindersEnabled = false,
                exactAlarmEnabled = false,
                themeMode = themeMode,
                favoriteSubjectIds = favorites,
            ),
        )
    }

    @Test
    fun decodeAndValidate_ignoresUnknownKeysAndRejectsZeroActiveSemesters() {
        val start = LocalDate.of(2026, 8, 1).toEpochDay()
        val end = LocalDate.of(2026, 12, 1).toEpochDay()
        val withUnknownField = """
            {
              "schemaVersion": 1,
              "exportedAtMillis": 1000,
              "futureTopLevelKey": "ignored",
              "semesters": [
                {
                  "id": "sem-1",
                  "name": "Fall 2026",
                  "startDateEpochDay": $start,
                  "endDateEpochDay": $end,
                  "defaultTargetPercent": 75,
                  "excusedPolicy": "EXCLUDE",
                  "isActive": true,
                  "updatedAt": 10,
                  "futureNestedField": 123
                }
              ],
              "subjects": []
            }
        """.trimIndent()
        val decoded = BunkMathBackupCodec.decodeAndValidate(withUnknownField)
        assertEquals(1, decoded.semesters.size)

        val zeroActiveJson = BunkMathBackupCodec.encode(validPayload(isActive = false))
        try {
            BunkMathBackupCodec.decodeAndValidate(zeroActiveJson)
            fail("Expected BackupValidationException for 0 active semesters")
        } catch (_: BackupValidationException) {
            // Expected
        }
    }

    @Test
    fun importJson_prefsWriteFailureAfterRoomCommit_refreshesSideEffectsAndReportsPartialSuccess() = runTest {
        val start = LocalDate.of(2026, 8, 1).toEpochDay()
        val end = LocalDate.of(2026, 12, 1).toEpochDay()
        database.semesterDao().upsert(Semester("sem-orig", "Original", start, end, isActive = true).toEntity())

        var widgetCalls = 0
        var alarmCalls = 0
        val manager = BackupManager(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            preferencesStore = object : BackupPreferencesStore {
                override suspend fun snapshot(): BackupPreferences = storedPrefs
                override suspend fun restore(preferences: BackupPreferences) {
                    throw IOException("Simulated DataStore write failure")
                }
            },
            safetyBackupWriter = object : SafetyBackupWriter {
                override suspend fun writeSafetyBackup(json: String) {
                    safetyBackupWritten = json
                }
            },
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() {
                    widgetCalls++
                }
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() {
                    alarmCalls++
                }
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = 100_000L
            },
        )
        val incoming = BunkMathBackupCodec.encode(validPayload())

        val summary = manager.importJson(incoming)

        assertEquals(listOf("sem-new"), database.semesterDao().getAll().map { it.id })
        assertNotNull(safetyBackupWritten)
        assertEquals(1, widgetCalls)
        assertEquals(1, alarmCalls)
        assertNotNull(
            "Partial success must report a preferencesRestoreWarning",
            summary.preferencesRestoreWarning,
        )
    }

    @Test
    fun importJson_roomFailureLeavesPreferencesUntouched() = runTest {
        val originalPrefs = storedPrefs
        var prefsAppliedBeforeFailure = false
        val start = LocalDate.of(2026, 8, 1).toEpochDay()
        val end = LocalDate.of(2026, 12, 1).toEpochDay()
        database.semesterDao().upsert(Semester("sem-orig", "Original", start, end, isActive = true).toEntity())

        val manager = BackupManager(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            preferencesStore = object : BackupPreferencesStore {
                override suspend fun snapshot(): BackupPreferences = storedPrefs
                override suspend fun restore(preferences: BackupPreferences) {
                    if (preferences.themeMode == "LIGHT") {
                        prefsAppliedBeforeFailure = true
                    }
                    storedPrefs = preferences
                }
            },
            safetyBackupWriter = object : SafetyBackupWriter {
                override suspend fun writeSafetyBackup(json: String) {
                    safetyBackupWritten = json
                    // Close DB after safety backup succeeds so Room restore transaction fails.
                    database.close()
                }
            },
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() = Unit
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() = Unit
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = 100_000L
            },
        )
        val incoming = BunkMathBackupCodec.encode(validPayload(themeMode = "LIGHT", favorites = listOf("new-fav")))

        try {
            manager.importJson(incoming)
            fail("Expected Room failure on closed database")
        } catch (_: Exception) {
            // Expected
        }

        // Prefs are applied only after Room commits, so they must never be touched on failure.
        assertEquals(false, prefsAppliedBeforeFailure)
        assertEquals(originalPrefs, storedPrefs)
    }

    @Test
    fun exportAndImport_roundTripsThemeModeAndFavorites() = runTest {
        val start = LocalDate.of(2026, 8, 1).toEpochDay()
        val end = LocalDate.of(2026, 12, 1).toEpochDay()
        database.semesterDao().upsert(Semester("sem-1", "Fall", start, end, isActive = true).toEntity())
        storedPrefs = BackupPreferences(
            remindersEnabled = false,
            exactAlarmEnabled = true,
            themeMode = "LIGHT",
            favoriteSubjectIds = listOf("fav-a", "fav-b"),
        )

        val manager = createManager()
        val exported = manager.exportJson()

        storedPrefs = BackupPreferences(
            remindersEnabled = true,
            exactAlarmEnabled = false,
            themeMode = "DARK",
            favoriteSubjectIds = emptyList(),
        )
        manager.importJson(exported.json)

        assertEquals("LIGHT", storedPrefs.themeMode)
        assertEquals(listOf("fav-a", "fav-b"), storedPrefs.favoriteSubjectIds)
        assertEquals(false, storedPrefs.remindersEnabled)
        assertEquals(true, storedPrefs.exactAlarmEnabled)
        assertNotNull(safetyBackupWritten)
    }
}
