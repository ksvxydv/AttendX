package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.today.BulkCatchUpUndoEvent
import io.github.ksvxydv.bunkmath.ui.today.TodayViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TodayBulkCatchUpTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private var fakeNow = 50_000L

    private val monday = LocalDate.of(2026, 12, 14).toEpochDay()
    private val wednesday = LocalDate.of(2026, 12, 16).toEpochDay()
    private val todayClock = object : TodayClock {
        private val flow = MutableStateFlow(wednesday)
        override val todayEpochDay: StateFlow<Long> = flow
        override fun refresh() = Unit
    }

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
                override fun nowMillis(): Long = fakeNow++
            },
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun <T> StateFlow<T>.awaitState(predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) {
            withTimeout(5_000L) { first(predicate) }
        }

    @Test
    fun markDayGroupStatus_onlyMarksUnmarkedSlots_preservesExisting_andUndoRestores() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Odd 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 60,
                isActive = true,
            ),
        )
        repository.upsertSubject(
            Subject(id = "sub-1", semesterId = "sem-1", name = "Networks", colorArgb = 0xFF38BDF8),
        )
        repository.upsertSubject(
            Subject(id = "sub-2", semesterId = "sem-1", name = "Graphics", colorArgb = 0xFF6366F1),
        )
        repository.upsertSubject(
            Subject(id = "sub-3", semesterId = "sem-1", name = "ML Lab", colorArgb = 0xFF34D399),
        )
        val slot1 = TimetableSlot(
            id = "s-1",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.MONDAY.value,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            effectiveFromEpochDay = monday,
        )
        val slot2 = TimetableSlot(
            id = "s-2",
            subjectId = "sub-2",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.MONDAY.value,
            startTimeMinutes = 10 * 60,
            endTimeMinutes = 11 * 60,
            effectiveFromEpochDay = monday,
        )
        val slot3 = TimetableSlot(
            id = "s-3",
            subjectId = "sub-3",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = DayOfWeek.MONDAY.value,
            startTimeMinutes = 14 * 60,
            endTimeMinutes = 16 * 60,
            effectiveFromEpochDay = monday,
        )
        repository.upsertSlot(slot1)
        repository.upsertSlot(slot2)
        repository.upsertSlot(slot3)

        // Explicitly mark slot1 ABSENT beforehand; slot2 and slot3 remain unmarked.
        repository.mark(
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            slotId = "s-1",
            dateEpochDay = monday,
            status = AttendanceStatus.ABSENT,
            unitsSnapshot = 1,
        )

        val todayVm = TodayViewModel(repository, todayClock)
        // Keep WhileSubscribed(5_000L) active and subscribe to undoEvents eagerly on the test
        // dispatcher so neither Room invalidations nor replay=0 undo events can race or be dropped.
        val uiStateJob = backgroundScope.launch(testDispatcher) {
            todayVm.uiState.collect {}
        }
        val undoEventDeferred = CompletableDeferred<BulkCatchUpUndoEvent>()
        val undoEventsJob = backgroundScope.launch(testDispatcher) {
            todayVm.undoEvents.collect { event ->
                undoEventDeferred.complete(event)
            }
        }

        val initial = todayVm.uiState.awaitState { !it.isLoading && it.unmarkedPastItems.size == 2 }
        assertEquals(listOf("s-2", "s-3"), initial.unmarkedPastItems.map { it.slot.id })

        todayVm.markDayGroupStatus(monday, AttendanceStatus.PRESENT)
        val undoEvent = withContext(Dispatchers.Default) {
            withTimeout(5_000L) { undoEventDeferred.await() }
        }
        // Wait for Room invalidation to actually drop unmarkedPastItems to 0 before triggering undo;
        // otherwise awaiting size == 2 after undo can return immediately on the stale pre-bulk state.
        todayVm.uiState.awaitState { it.unmarkedPastItems.isEmpty() }

        assertEquals(2, undoEvent.snapshot.updatedCount)
        assertEquals("Marked 2 classes Present", undoEvent.message)
        assertEquals(AttendanceStatus.ABSENT, repository.getRecordBySlotAndDate("s-1", monday)?.status)
        assertEquals(AttendanceStatus.PRESENT, repository.getRecordBySlotAndDate("s-2", monday)?.status)
        assertEquals(AttendanceStatus.PRESENT, repository.getRecordBySlotAndDate("s-3", monday)?.status)

        // Undo reverts only the batch (s-2 and s-3 deleted); s-1 stays ABSENT.
        todayVm.undoBulkCatchUp(undoEvent.snapshot)
        todayVm.uiState.awaitState { it.unmarkedPastItems.size == 2 }

        assertEquals(AttendanceStatus.ABSENT, repository.getRecordBySlotAndDate("s-1", monday)?.status)
        assertNull(repository.getRecordBySlotAndDate("s-2", monday))
        assertNull(repository.getRecordBySlotAndDate("s-3", monday))

        undoEventsJob.cancel()
        uiStateJob.cancel()
    }
}
