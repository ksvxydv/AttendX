package io.github.ksvxydv.bunkmath.data

import android.app.Application
import android.net.Uri
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.backup.BunkMathBackupCodec
import io.github.ksvxydv.bunkmath.data.backup.BunkMathBackupPayload
import io.github.ksvxydv.bunkmath.data.backup.BackupAttendanceRecord
import io.github.ksvxydv.bunkmath.data.backup.BackupHoliday
import io.github.ksvxydv.bunkmath.data.backup.BackupManager
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferences
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferencesStore
import io.github.ksvxydv.bunkmath.data.backup.BackupSemester
import io.github.ksvxydv.bunkmath.data.backup.BackupSubject
import io.github.ksvxydv.bunkmath.data.backup.BackupSubjectBaseline
import io.github.ksvxydv.bunkmath.data.backup.BackupTimetableSlot
import io.github.ksvxydv.bunkmath.data.backup.BackupValidationException
import io.github.ksvxydv.bunkmath.data.backup.ContentResolverBackupDocumentIO
import io.github.ksvxydv.bunkmath.data.backup.SafetyBackupWriter
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class BackupManagerTest {

    private lateinit var database: BunkMathDatabase
    private lateinit var backupManager: BackupManager
    private var widgetTriggerCount = 0
    private var alarmTriggerCount = 0
    private var currentNow = 500_000L
    private var storedPrefs = BackupPreferences(remindersEnabled = true, exactAlarmEnabled = true)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BunkMathDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()

        widgetTriggerCount = 0
        alarmTriggerCount = 0
        currentNow = 500_000L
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
            safetyBackupWriter = object : SafetyBackupWriter {
                override suspend fun writeSafetyBackup(json: String) = Unit
            },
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
                override fun nowMillis(): Long = currentNow
            },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roundTrip_exportClearDbImport_preservesFullDatabasePreferencesAndFiresTriggers() = runTest {
        val sem1Start = LocalDate.of(2026, 8, 1).toEpochDay()
        val sem1End = LocalDate.of(2026, 12, 20).toEpochDay()
        val sem0Start = LocalDate.of(2026, 1, 10).toEpochDay()
        val sem0End = LocalDate.of(2026, 5, 15).toEpochDay()

        val semesters = listOf(
            Semester(
                id = "sem-active",
                name = "Fall 2026",
                startDateEpochDay = sem1Start,
                endDateEpochDay = sem1End,
                defaultTargetPercent = 80,
                excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT,
                isActive = true,
                updatedAt = 1_000L,
            ),
            Semester(
                id = "sem-archived",
                name = "Spring 2026",
                startDateEpochDay = sem0Start,
                endDateEpochDay = sem0End,
                defaultTargetPercent = 75,
                excusedPolicy = ExcusedPolicy.EXCLUDE,
                isActive = false,
                updatedAt = 900L,
            ),
        )

        val subjects = listOf(
            Subject(
                id = "sub-algo",
                semesterId = "sem-active",
                name = "Algorithms",
                code = "CS301",
                colorArgb = 0xFF00506E,
                targetPercentOverride = 85,
                instructorName = "Dr. Rao",
                meetingUrl = "https://meet.example.com/cs301",
                isArchived = false,
                updatedAt = 1_100L,
            ),
            Subject(
                id = "sub-old",
                semesterId = "sem-archived",
                name = "Discrete Math",
                code = "MA102",
                colorArgb = 0xFF2E7D32,
                isArchived = true,
                updatedAt = 950L,
            ),
        )

        val baselines = listOf(
            SubjectBaseline(
                subjectId = "sub-algo",
                componentType = ComponentType.LECTURE,
                attendedUnits = 4,
                totalUnits = 5,
                updatedAt = 1_200L,
            ),
            SubjectBaseline(
                subjectId = "sub-algo",
                componentType = ComponentType.LAB,
                attendedUnits = 2,
                totalUnits = 4,
                updatedAt = 1_201L,
            ),
        )

        val slots = listOf(
            TimetableSlot(
                id = "slot-mon-closed",
                subjectId = "sub-algo",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.MONDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                roomNumber = "LH-101",
                effectiveFromEpochDay = sem1Start,
                effectiveToEpochDay = sem1Start + 14L,
                updatedAt = 1_300L,
            ),
            TimetableSlot(
                id = "slot-thu-lab",
                subjectId = "sub-algo",
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = DayOfWeek.THURSDAY.value,
                startTimeMinutes = 840,
                endTimeMinutes = 960,
                roomNumber = "Lab-2",
                effectiveFromEpochDay = sem1Start,
                effectiveToEpochDay = null,
                updatedAt = 1_301L,
            ),
        )

        val records = listOf(
            AttendanceRecord(
                id = "rec-1",
                subjectId = "sub-algo",
                componentType = ComponentType.LECTURE,
                slotId = "slot-mon-closed",
                dateEpochDay = sem1Start + 2L,
                status = AttendanceStatus.PRESENT,
                unitsSnapshot = 1,
                note = "First lecture",
                updatedAt = 1_400L,
            ),
            AttendanceRecord(
                id = "rec-2",
                subjectId = "sub-algo",
                componentType = ComponentType.LAB,
                slotId = "slot-thu-lab",
                dateEpochDay = sem1Start + 5L,
                status = AttendanceStatus.EXCUSED,
                unitsSnapshot = 2,
                note = "Hackathon duty",
                updatedAt = 1_401L,
            ),
            AttendanceRecord(
                id = "rec-extra",
                subjectId = "sub-algo",
                componentType = ComponentType.TUTORIAL,
                slotId = null,
                dateEpochDay = sem1Start + 6L,
                status = AttendanceStatus.ABSENT,
                unitsSnapshot = 1,
                note = "Extra remedial session",
                updatedAt = 1_402L,
            ),
        )

        val holidays = listOf(
            Holiday(
                id = "hol-1",
                semesterId = "sem-active",
                startDateEpochDay = sem1Start + 20L,
                endDateEpochDay = sem1Start + 24L,
                label = "Mid-Sem Break",
                updatedAt = 1_500L,
            ),
        )

        database.withTransaction {
            database.semesterDao().upsertAll(semesters.map { it.toEntity() })
            database.subjectDao().upsertAll(subjects.map { it.toEntity() })
            database.subjectDao().upsertAllBaselines(baselines.map { it.toEntity() })
            database.timetableSlotDao().upsertAll(slots.map { it.toEntity() })
            database.attendanceRecordDao().upsertAll(records.map { it.toEntity() })
            database.holidayDao().upsertAll(holidays.map { it.toEntity() })
        }
        storedPrefs = BackupPreferences(remindersEnabled = false, exactAlarmEnabled = false)

        val exported = backupManager.exportJson()
        assertEquals(BunkMathBackupPayload.CURRENT_SCHEMA_VERSION, exported.summary.schemaVersion)
        assertEquals(2, exported.summary.semesterCount)
        assertEquals(2, exported.summary.subjectCount)
        assertEquals(2, exported.summary.baselineCount)
        assertEquals(2, exported.summary.timetableSlotCount)
        assertEquals(3, exported.summary.attendanceRecordCount)
        assertEquals(1, exported.summary.holidayCount)

        // Clear the entire database and reset preferences before importing
        clearAllTables()
        storedPrefs = BackupPreferences(remindersEnabled = true, exactAlarmEnabled = true)
        assertTrue(database.semesterDao().getAll().isEmpty())
        assertTrue(database.subjectDao().getAll().isEmpty())
        assertTrue(database.attendanceRecordDao().getAll().isEmpty())

        val importedSummary = backupManager.importJson(exported.json)
        assertEquals(exported.summary, importedSummary)

        assertEquals(
            semesters.sortedBy { it.id }.map { it.toEntity() },
            database.semesterDao().getAll().sortedBy { it.id },
        )
        assertEquals(
            subjects.sortedBy { it.id }.map { it.toEntity() },
            database.subjectDao().getAll().sortedBy { it.id },
        )
        assertEquals(
            baselines.sortedBy { it.componentType.name }.map { it.toEntity() },
            database.subjectDao().getAllBaselines().sortedBy { it.componentType.name },
        )
        assertEquals(
            slots.sortedBy { it.id }.map { it.toEntity() },
            database.timetableSlotDao().getAll().sortedBy { it.id },
        )
        assertEquals(
            records.sortedBy { it.id }.map { it.toEntity() },
            database.attendanceRecordDao().getAll().sortedBy { it.id },
        )
        assertEquals(
            holidays.sortedBy { it.id }.map { it.toEntity() },
            database.holidayDao().getAll().sortedBy { it.id },
        )
        assertEquals(
            BackupPreferences(remindersEnabled = false, exactAlarmEnabled = false),
            storedPrefs,
        )
        assertEquals(1, widgetTriggerCount)
        assertEquals(1, alarmTriggerCount)
    }

    @Test
    fun importJson_rejectsMalformedAndUnsupportedJson_withoutMutatingExistingData() = runTest {
        seedBaselineDbForMutationGuard()

        val badInputs = listOf(
            "",
            "   ",
            "{broken json",
            "[]",
            """{"exportedAtMillis": 1000, "semesters": [], "subjects": []}""",
            """{"schemaVersion": "1", "exportedAtMillis": 1000, "semesters": [], "subjects": []}""",
            """{"schemaVersion": 2, "exportedAtMillis": 1000, "semesters": [], "subjects": [], "futureFlag": true}""",
            """{"schemaVersion": 0, "exportedAtMillis": 1000, "semesters": [], "subjects": []}""",
            """{"schemaVersion": 1, "exportedAtMillis": 1000, "semesters": [], "subjects": [], "unknownField": 42}""",
        )

        for (bad in badInputs) {
            assertImportRejectedPreservingExistingData(bad)
        }
    }

    @Test
    fun importJson_rejectsBrokenForeignKeysAndInvalidEnumsOrRanges_withoutMutatingExistingData() = runTest {
        seedBaselineDbForMutationGuard()
        val validPayload = sampleValidPayload()

        // Broken foreign keys
        val brokenFkPayloads = listOf(
            // Subject references missing semester
            validPayload.copy(
                subjects = validPayload.subjects.map { it.copy(semesterId = "missing-sem") },
            ),
            // Baseline references missing subject
            validPayload.copy(
                baselines = listOf(
                    BackupSubjectBaseline("missing-sub", "LECTURE", 1, 2, 100L),
                ),
            ),
            // Slot references missing subject
            validPayload.copy(
                timetableSlots = validPayload.timetableSlots.map { it.copy(subjectId = "missing-sub") },
            ),
            // Record references missing subject
            validPayload.copy(
                attendanceRecords = validPayload.attendanceRecords.map { it.copy(subjectId = "missing-sub") },
            ),
            // Record references missing slot
            validPayload.copy(
                attendanceRecords = validPayload.attendanceRecords.map { it.copy(slotId = "missing-slot") },
            ),
            // Holiday references missing semester
            validPayload.copy(
                holidays = validPayload.holidays.map { it.copy(semesterId = "missing-sem") },
            ),
        )

        for (payload in brokenFkPayloads) {
            assertImportRejectedPreservingExistingData(BunkMathBackupCodec.encode(payload))
        }

        // Invalid enums & ranges
        val invalidDomainPayloads = listOf(
            // Invalid ExcusedPolicy enum
            validPayload.copy(
                semesters = validPayload.semesters.map { it.copy(excusedPolicy = "IGNORE") },
            ),
            // Invalid ComponentType enum
            validPayload.copy(
                timetableSlots = validPayload.timetableSlots.map { it.copy(componentType = "SEMINAR") },
            ),
            // UNMARKED is strictly forbidden in persisted AttendanceStatus
            validPayload.copy(
                attendanceRecords = validPayload.attendanceRecords.map { it.copy(status = "UNMARKED") },
            ),
            // Target out of range 1..100
            validPayload.copy(
                semesters = validPayload.semesters.map { it.copy(defaultTargetPercent = 101) },
            ),
            validPayload.copy(
                subjects = validPayload.subjects.map { it.copy(targetPercentOverride = 0) },
            ),
            // Semester endDate < startDate
            validPayload.copy(
                semesters = validPayload.semesters.map {
                    it.copy(startDateEpochDay = 20_000L, endDateEpochDay = 19_999L)
                },
            ),
            // Multiple active semesters
            validPayload.copy(
                semesters = validPayload.semesters + validPayload.semesters.first().copy(
                    id = "sem-second-active",
                    isActive = true,
                ),
            ),
            // Baseline attended > total
            validPayload.copy(
                baselines = listOf(
                    BackupSubjectBaseline("sub-valid", "LECTURE", attendedUnits = 5, totalUnits = 4, 100L),
                ),
            ),
            // TimetableSlot invalid dayOfWeek
            validPayload.copy(
                timetableSlots = validPayload.timetableSlots.map { it.copy(dayOfWeek = 8) },
            ),
            // TimetableSlot endTime <= startTime
            validPayload.copy(
                timetableSlots = validPayload.timetableSlots.map {
                    it.copy(startTimeMinutes = 600, endTimeMinutes = 600)
                },
            ),
            // Duplicate (slotId, dateEpochDay) violating Room UNIQUE index
            validPayload.copy(
                attendanceRecords = validPayload.attendanceRecords + validPayload.attendanceRecords.first().copy(
                    id = "rec-dup-slot-date",
                ),
            ),
            // Holiday endDate < startDate
            validPayload.copy(
                holidays = validPayload.holidays.map {
                    it.copy(startDateEpochDay = 20_010L, endDateEpochDay = 20_005L)
                },
            ),
        )

        for (payload in invalidDomainPayloads) {
            assertImportRejectedPreservingExistingData(BunkMathBackupCodec.encode(payload))
        }
    }

    @Test
    fun decodeAndValidate_stripsUtf8Bom() {
        val validJson = BunkMathBackupCodec.encode(sampleValidPayload())
        val withBom = "\uFEFF$validJson"

        val validated = BunkMathBackupCodec.decodeAndValidate(withBom)
        assertEquals(1, validated.summary.semesterCount)
        assertEquals(1, validated.summary.subjectCount)
    }

    @Test
    fun writeText_overwritesLongerExistingFileWithoutTrailingBytes() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val io = ContentResolverBackupDocumentIO(context)
        val tempFile = File.createTempFile("bunkmath-backup-truncate-", ".json", context.cacheDir)
        try {
            val longerJson = """{"padding":"${"x".repeat(2_048)}"}"""
            tempFile.writeText(longerJson, Charsets.UTF_8)
            val shorterJson = BunkMathBackupCodec.encode(sampleValidPayload())
            assertTrue(shorterJson.length < longerJson.length)

            io.writeText(Uri.fromFile(tempFile), shorterJson)

            val written = tempFile.readText(Charsets.UTF_8)
            assertEquals(shorterJson, written)
            BunkMathBackupCodec.decodeAndValidate(written)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun importJson_whenRoomTransactionFails_leavesPreferencesUnchanged() = runTest {
        val initialPrefs = BackupPreferences(remindersEnabled = true, exactAlarmEnabled = true)
        val incomingPrefs = BackupPreferences(remindersEnabled = false, exactAlarmEnabled = false)
        var currentPrefs = initialPrefs
        val restoreCalls = mutableListOf<BackupPreferences>()

        val failingDbManager = BackupManager(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            preferencesStore = object : BackupPreferencesStore {
                override suspend fun snapshot(): BackupPreferences = currentPrefs
                override suspend fun restore(preferences: BackupPreferences) {
                    restoreCalls.add(preferences)
                    currentPrefs = preferences
                }
            },
            safetyBackupWriter = object : SafetyBackupWriter {
                override suspend fun writeSafetyBackup(json: String) = Unit
            },
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() = Unit
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() = Unit
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = currentNow
            },
        )

        // Force the Room restore transaction to abort on subject insert.
        database.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_subject_insert
            BEFORE INSERT ON subjects
            BEGIN
                SELECT RAISE(ABORT, 'simulated restore failure');
            END;
            """.trimIndent(),
        )

        val payloadJson = BunkMathBackupCodec.encode(sampleValidPayload().copy(preferences = incomingPrefs))
        var threw = false
        try {
            failingDbManager.importJson(payloadJson)
        } catch (_: Exception) {
            threw = true
        }

        assertTrue("Expected Room restore failure to propagate", threw)
        assertEquals(initialPrefs, currentPrefs)
        assertTrue(
            "Preferences must NOT be written before Room transaction commits, calls=$restoreCalls",
            restoreCalls.isEmpty(),
        )
    }

    private suspend fun seedBaselineDbForMutationGuard() {
        database.withTransaction {
            database.semesterDao().upsert(
                Semester(
                    id = "existing-sem",
                    name = "Existing Guard Semester",
                    startDateEpochDay = 20_000L,
                    endDateEpochDay = 20_100L,
                    isActive = true,
                    updatedAt = 1L,
                ).toEntity(),
            )
            database.subjectDao().upsert(
                Subject(
                    id = "existing-sub",
                    semesterId = "existing-sem",
                    name = "Existing Guard Subject",
                    colorArgb = 0xFF00506E,
                    updatedAt = 1L,
                ).toEntity(),
            )
        }
    }

    private suspend fun assertImportRejectedPreservingExistingData(rawJson: String) {
        try {
            backupManager.importJson(rawJson)
            fail("Expected BackupValidationException for payload: $rawJson")
        } catch (_: BackupValidationException) {
            // Expected
        }
        val semesters = database.semesterDao().getAll()
        val subjects = database.subjectDao().getAll()
        assertEquals(listOf("existing-sem"), semesters.map { it.id })
        assertEquals(listOf("existing-sub"), subjects.map { it.id })
        assertEquals(0, widgetTriggerCount)
        assertEquals(0, alarmTriggerCount)
    }

    private fun sampleValidPayload(): BunkMathBackupPayload {
        return BunkMathBackupPayload(
            schemaVersion = 1,
            exportedAtMillis = 123_456L,
            semesters = listOf(
                BackupSemester(
                    id = "sem-valid",
                    name = "Valid Sem",
                    startDateEpochDay = 20_000L,
                    endDateEpochDay = 20_100L,
                    defaultTargetPercent = 75,
                    excusedPolicy = "EXCLUDE",
                    isActive = true,
                    updatedAt = 100L,
                ),
            ),
            subjects = listOf(
                BackupSubject(
                    id = "sub-valid",
                    semesterId = "sem-valid",
                    name = "Operating Systems",
                    colorArgb = 0xFF00506E,
                    isArchived = false,
                    updatedAt = 100L,
                ),
            ),
            baselines = emptyList(),
            timetableSlots = listOf(
                BackupTimetableSlot(
                    id = "slot-valid",
                    subjectId = "sub-valid",
                    componentType = "LECTURE",
                    units = 1,
                    dayOfWeek = 1,
                    startTimeMinutes = 540,
                    endTimeMinutes = 600,
                    effectiveFromEpochDay = 20_000L,
                    updatedAt = 100L,
                ),
            ),
            attendanceRecords = listOf(
                BackupAttendanceRecord(
                    id = "rec-valid",
                    subjectId = "sub-valid",
                    componentType = "LECTURE",
                    slotId = "slot-valid",
                    dateEpochDay = 20_004L,
                    status = "PRESENT",
                    unitsSnapshot = 1,
                    updatedAt = 100L,
                ),
            ),
            holidays = listOf(
                BackupHoliday(
                    id = "hol-valid",
                    semesterId = "sem-valid",
                    startDateEpochDay = 20_010L,
                    endDateEpochDay = 20_011L,
                    label = "Holiday",
                    updatedAt = 100L,
                ),
            ),
        )
    }

    private suspend fun clearAllTables() {
        database.withTransaction {
            database.attendanceRecordDao().deleteAll()
            database.timetableSlotDao().deleteAll()
            database.subjectDao().deleteAllBaselines()
            database.holidayDao().deleteAll()
            database.subjectDao().deleteAll()
            database.semesterDao().deleteAll()
        }
    }
}
