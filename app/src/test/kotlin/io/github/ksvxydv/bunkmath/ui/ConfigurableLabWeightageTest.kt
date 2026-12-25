package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import io.github.ksvxydv.bunkmath.data.backup.SettingsPreferencesBackupStore
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.mapper.toEntity
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathTheme
import io.github.ksvxydv.bunkmath.ui.timetable.SlotEditorBottomSheet
import io.github.ksvxydv.bunkmath.ui.timetable.defaultUnitsForComponent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w411dp-h891dp")
class ConfigurableLabWeightageTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: BunkMathDatabase
    private lateinit var settingsPreferences: SettingsPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "datastore").deleteRecursively()
        settingsPreferences = SettingsPreferences(context)
        database = Room.inMemoryDatabaseBuilder(context, BunkMathDatabase::class.java)
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun settingsPreferences_persistsDefaultLabUnitsAndRoundTripsViaBackup() = runTest {
        assertEquals(1, settingsPreferences.reminderPreferences.first().defaultLabUnits)

        settingsPreferences.setDefaultLabUnits(2)
        assertEquals(2, settingsPreferences.reminderPreferences.first().defaultLabUnits)

        val start = LocalDate.of(2026, 8, 1).toEpochDay()
        val end = LocalDate.of(2026, 12, 1).toEpochDay()
        database.semesterDao().upsert(Semester("sem-1", "Fall", start, end, isActive = true).toEntity())

        val backupManager = BackupManager(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            preferencesStore = SettingsPreferencesBackupStore(settingsPreferences),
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
                override fun nowMillis(): Long = 100_000L
            },
        )

        val exported = backupManager.exportJson()
        settingsPreferences.setDefaultLabUnits(1)
        assertEquals(1, settingsPreferences.reminderPreferences.first().defaultLabUnits)

        backupManager.importJson(exported.json)
        assertEquals(2, settingsPreferences.reminderPreferences.first().defaultLabUnits)
    }

    @Test
    fun backupCodec_legacyPreferencesDefaultLabUnitsToOneAndRejectOutOfRange() {
        val start = LocalDate.of(2026, 8, 1).toEpochDay()
        val end = LocalDate.of(2026, 12, 1).toEpochDay()
        val legacyJson = """
            {
              "schemaVersion": 1,
              "exportedAtMillis": 1000,
              "semesters": [
                {
                  "id": "sem-1",
                  "name": "Fall 2026",
                  "startDateEpochDay": $start,
                  "endDateEpochDay": $end,
                  "defaultTargetPercent": 75,
                  "excusedPolicy": "EXCLUDE",
                  "isActive": true,
                  "updatedAt": 10
                }
              ],
              "subjects": [],
              "preferences": {
                "remindersEnabled": true,
                "exactAlarmEnabled": true
              }
            }
        """.trimIndent()

        val decoded = BunkMathBackupCodec.decodeAndValidate(legacyJson)
        assertEquals(1, decoded.preferences?.defaultLabUnits)

        val invalidPayload = BunkMathBackupPayload(
            schemaVersion = 1,
            exportedAtMillis = 1000L,
            semesters = listOf(
                BackupSemester("sem-1", "Fall 2026", start, end, 75, "EXCLUDE", true, 10L),
            ),
            subjects = emptyList(),
            preferences = BackupPreferences(defaultLabUnits = 3),
        )
        try {
            BunkMathBackupCodec.decodeAndValidate(BunkMathBackupCodec.encode(invalidPayload))
            fail("Expected BackupValidationException for defaultLabUnits = 3")
        } catch (_: BackupValidationException) {
            // Expected
        }
    }

    @Test
    fun defaultUnitsHelper_mapsPracticalToConfiguredDefaultAndOthersToOne() {
        assertEquals(1, defaultUnitsForComponent(ComponentType.LECTURE, defaultLabUnits = 2))
        assertEquals(1, defaultUnitsForComponent(ComponentType.TUTORIAL, defaultLabUnits = 2))
        assertEquals(2, defaultUnitsForComponent(ComponentType.LAB, defaultLabUnits = 2))
        assertEquals(1, defaultUnitsForComponent(ComponentType.LAB, defaultLabUnits = 1))
    }

    @Test
    fun slotEditorBottomSheet_autoDefaultsLabAndAllowsManualWeightageOverride() {
        val semester = Semester(
            id = "sem-1",
            name = "Fall 2026",
            startDateEpochDay = 20_600L,
            endDateEpochDay = 20_720L,
        )
        val subject = Subject(
            id = "sub-1",
            semesterId = "sem-1",
            name = "Operating Systems",
            colorArgb = 0xFF00506E,
        )
        var savedComponent: ComponentType? = null
        var savedUnits: Int? = null

        composeRule.setContent {
            BunkMathTheme(darkTheme = true) {
                SlotEditorBottomSheet(
                    subjects = listOf(subject),
                    semester = semester,
                    todayEpochDay = 20_600L,
                    initialDayOfWeek = 1,
                    defaultLabUnits = 2,
                    existingSlot = null,
                    onDismiss = {},
                    onSave = { _, componentType, units, _, _, _, _, _ ->
                        savedComponent = componentType
                        savedUnits = units
                    },
                )
            }
        }

        // Selecting Practical auto-selects configured defaultLabUnits = 2
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Practical").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()

        // Selecting Lecture resets to 1, selecting Practical returns to 2
        composeRule.onNodeWithText("Lecture").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Practical").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()

        // Manual override to 3 classes before saving
        composeRule.onNodeWithTag("slot_weightage_3").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Add Slot").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(300)
        composeRule.waitForIdle()

        assertEquals(ComponentType.LAB, savedComponent)
        assertEquals(3, savedUnits)
    }
}
