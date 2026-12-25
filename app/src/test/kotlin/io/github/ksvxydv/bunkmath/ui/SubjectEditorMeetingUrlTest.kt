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
import org.junit.Assert.assertNull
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
class SubjectEditorMeetingUrlTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private val viewModelStore = ViewModelStore()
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
        repository = AttendanceRepository(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = object : WidgetSyncTrigger {
                override suspend fun onAttendanceMutated() = Unit
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() = Unit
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

    private suspend fun createLoadedEditor(): SubjectEditorViewModel {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 90L,
            ),
        )
        val editorVm = SubjectEditorViewModel(repository, SavedStateHandle())
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) {
                editorVm.uiState.first { !it.isLoading && it.activeSemester != null }
            }
        }
        return editorVm
    }

    @Test
    fun saveSubject_rejectsJavascriptSchemeWithoutWritingToRoom() = runTest {
        val editorVm = createLoadedEditor()
        var savedCalled = false
        var errorMessage: String? = null

        editorVm.saveSubject(
            name = "ManualAlgo",
            code = "CS101",
            instructorName = null,
            meetingUrl = "JavaScript:alert(1)",
            colorArgb = 0xFF111215,
            targetPercentOverride = null,
            baselines = emptyMap(),
            onSaved = { savedCalled = true },
            onError = { errorMessage = it },
        )

        assertFalse(savedCalled)
        assertTrue(!errorMessage.isNullOrBlank())
        assertEquals(0, database.subjectDao().getAll().size)
    }

    @Test
    fun saveSubject_rejectsHostlessHttpsWithoutWritingToRoom() = runTest {
        val editorVm = createLoadedEditor()
        var savedCalled = false
        var errorMessage: String? = null

        editorVm.saveSubject(
            name = "Networks",
            code = "CS302",
            instructorName = null,
            meetingUrl = "https://",
            colorArgb = 0xFF111215,
            targetPercentOverride = null,
            baselines = emptyMap(),
            onSaved = { savedCalled = true },
            onError = { errorMessage = it },
        )

        assertFalse(savedCalled)
        assertTrue(!errorMessage.isNullOrBlank())
        assertEquals(0, database.subjectDao().getAll().size)
    }

    @Test
    fun saveSubject_normalizesUppercaseSchemeMeetingUrl() = runTest {
        val editorVm = createLoadedEditor()
        val savedSignal = CompletableDeferred<Unit>()

        editorVm.saveSubject(
            name = "Operating Systems",
            code = "CS301",
            instructorName = null,
            meetingUrl = "HTTPS://meet.google.com/abc-defg-hij",
            colorArgb = 0xFF111215,
            targetPercentOverride = null,
            baselines = emptyMap(),
            onSaved = { savedSignal.complete(Unit) },
        )

        withContext(Dispatchers.Default) {
            withTimeout(5_000L) { savedSignal.await() }
        }
        val saved = database.subjectDao().getAll().single()
        assertEquals("https://meet.google.com/abc-defg-hij", saved.meetingUrl)
    }

    @Test
    fun saveSubject_allowsBlankMeetingUrlAsNull() = runTest {
        val editorVm = createLoadedEditor()
        val savedSignal = CompletableDeferred<Unit>()

        editorVm.saveSubject(
            name = "Algorithms",
            code = "CS201",
            instructorName = null,
            meetingUrl = "   ",
            colorArgb = 0xFF111215,
            targetPercentOverride = null,
            baselines = emptyMap(),
            onSaved = { savedSignal.complete(Unit) },
        )

        withContext(Dispatchers.Default) {
            withTimeout(5_000L) { savedSignal.await() }
        }
        val saved = database.subjectDao().getAll().single()
        assertNull(saved.meetingUrl)
    }
}
