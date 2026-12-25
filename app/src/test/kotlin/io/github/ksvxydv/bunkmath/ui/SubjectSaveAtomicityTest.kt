package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectEditorViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SubjectSaveAtomicityTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private val viewModelStore = ViewModelStore()
    private var widgetSyncCount = 0
    private var alarmSyncCount = 0
    private var widgetSyncGate: CompletableDeferred<Unit>? = null
    private var now = 10_000L

    private val monday = LocalDate.of(2026, 2, 9).toEpochDay()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            BunkMathDatabase::class.java,
        )
            .allowMainThreadQueries()
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
        widgetSyncCount = 0
        alarmSyncCount = 0
        widgetSyncGate = null
        repository = AttendanceRepository(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() {
                    widgetSyncCount++
                    widgetSyncGate?.await()
                }
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() {
                    alarmSyncCount++
                }
            },
            clock = object : EpochClock {
                override fun nowMillis(): Long = now++
            },
        )
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun saveSubject_doubleTapWritesExactlyOnceAndTriggersSideEffectsOnce() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 90L,
            ),
        )
        widgetSyncCount = 0
        alarmSyncCount = 0

        val editorVm = SubjectEditorViewModel(repository, SavedStateHandle())
        val loaded = withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                editorVm.uiState.first { !it.isLoading && it.activeSemester != null }
            }
        }
        assertFalse(loaded.isSaving)

        var savedCallbacks = 0
        val savedSignal = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        widgetSyncGate = gate
        // Rapid double-tap: first call suspends mid-save while holding isSavingFlow lock
        editorVm.saveSubject(
            name = "Operating Systems",
            code = "CS301",
            instructorName = "Dr. Rao",
            meetingUrl = "https://meet.example.com/os",
            colorArgb = 0xFF00506E,
            targetPercentOverride = 80,
            baselines = mapOf(ComponentType.LECTURE to (4 to 5)),
            onSaved = {
                savedCallbacks++
                savedSignal.complete(Unit)
            },
        )
        val savingState = withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                editorVm.uiState.first { it.isSaving }
            }
        }
        assertTrue(savingState.isSaving)

        editorVm.saveSubject(
            name = "Operating Systems",
            code = "CS301",
            instructorName = "Dr. Rao",
            meetingUrl = "https://meet.example.com/os",
            colorArgb = 0xFF00506E,
            targetPercentOverride = 80,
            baselines = mapOf(ComponentType.LECTURE to (4 to 5)),
            onSaved = { savedCallbacks++ },
        )

        gate.complete(Unit)

        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                savedSignal.await()
                editorVm.uiState.first { !it.isSaving }
            }
        }

        assertEquals(1, savedCallbacks)
        assertFalse(editorVm.uiState.value.isSaving)
        assertEquals(1, database.subjectDao().getAll().size)
        assertEquals(1, database.subjectDao().getAllBaselines().size)
        assertEquals(1, widgetSyncCount)
        assertEquals(1, alarmSyncCount)
    }

    @Test
    fun saveSubject_failureRollsBackSubjectAndBaselinesAtomicallyAndSurfacesError() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 90L,
            ),
        )
        widgetSyncCount = 0
        alarmSyncCount = 0

        // Force baseline write to abort inside the single Room transaction
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER abort_baseline_insert BEFORE INSERT ON subject_baselines " +
                "BEGIN SELECT RAISE(ABORT, 'simulated baseline failure'); END;",
        )

        val editorVm = SubjectEditorViewModel(repository, SavedStateHandle())
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                editorVm.uiState.first { !it.isLoading && it.activeSemester != null }
            }
        }

        var savedCalled = false
        var errorMessage: String? = null
        val errorSignal = CompletableDeferred<Unit>()
        editorVm.saveSubject(
            name = "Networks",
            code = "CS302",
            instructorName = null,
            meetingUrl = null,
            colorArgb = 0xFF1565C0,
            targetPercentOverride = null,
            baselines = mapOf(ComponentType.LECTURE to (3 to 4)),
            onSaved = { savedCalled = true },
            onError = {
                errorMessage = it
                errorSignal.complete(Unit)
            },
        )

        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                errorSignal.await()
                editorVm.uiState.first { !it.isSaving }
            }
        }

        assertFalse(savedCalled)
        assertTrue(!errorMessage.isNullOrBlank())
        assertFalse(editorVm.uiState.value.isSaving)
        // Subject insert must be rolled back along with the aborted baseline insert
        assertTrue(database.subjectDao().getAll().isEmpty())
        assertTrue(database.subjectDao().getAllBaselines().isEmpty())
        assertEquals(0, widgetSyncCount)
        assertEquals(0, alarmSyncCount)
    }
}
