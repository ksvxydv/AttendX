package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.local.dao.AttendanceRecordDao
import io.github.ksvxydv.bunkmath.data.local.dao.SubjectDao
import io.github.ksvxydv.bunkmath.data.local.entity.AttendanceRecordEntity
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.DateProvider
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.calendar.CalendarDayTone
import io.github.ksvxydv.bunkmath.ui.calendar.CalendarViewModel
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectsViewModel
import io.github.ksvxydv.bunkmath.ui.today.TodayViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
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
import org.junit.Assert.assertTrue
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
class OptimisticUiResponseTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: BunkMathDatabase
    private lateinit var controllableRecordDao: ControllableRecordDao
    private lateinit var controllableSubjectDao: ControllableSubjectDao
    private lateinit var repository: AttendanceRepository
    private var fakeNow = 500_000L

    private val monday = LocalDate.of(2026, 2, 9).toEpochDay()
    private val wednesday = LocalDate.of(2026, 2, 11).toEpochDay()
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

        controllableRecordDao = ControllableRecordDao(database.attendanceRecordDao())
        controllableSubjectDao = ControllableSubjectDao(database.subjectDao())

        repository = AttendanceRepository(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = controllableSubjectDao,
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = controllableRecordDao,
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

    private suspend fun <T> Flow<T>.awaitValue(timeoutMs: Long = 5_000L, predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) {
            withTimeout(timeoutMs) { first(predicate) }
        }

    private suspend fun seedSingleSlot(): TimetableSlot {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 60L,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Operating Systems",
                colorArgb = 0xFF38BDF8,
            ),
        )
        val slot = TimetableSlot(
            id = "slot-wed",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.WEDNESDAY.value,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            effectiveFromEpochDay = monday,
        )
        repository.upsertSlot(slot)
        return slot
    }

    @Test
    fun todayViewModel_updatesOptimisticallyUnder400msEvenWhenPersistenceIsBlockedAndRollsBackOnError() = runTest {
        val slot = seedSingleSlot()
        val vm = TodayViewModel(repository, todayClock)
        val keepAlive = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.uiState.awaitValue { !it.isLoading && it.todaySlots.size == 1 }

        val writeGate = CompletableDeferred<Unit>()
        val writeCompleted = CompletableDeferred<Unit>()
        controllableRecordDao.gate = writeGate
        controllableRecordDao.onWriteFinished = writeCompleted

        val startNanos = System.nanoTime()
        try {
            vm.markSlot(slot, wednesday, AttendanceStatus.PRESENT)
            val optimistic = vm.uiState.awaitValue(timeoutMs = 350L) {
                it.todaySlots.singleOrNull()?.record?.status == AttendanceStatus.PRESENT
            }
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            assertTrue("Expected < 400ms optimistic response, took ${elapsedMs}ms", elapsedMs < 400L)
            assertEquals(10000, optimistic.overallSummary.percentageHundredths)
        } finally {
            writeGate.complete(Unit)
        }
        withContext(Dispatchers.Default) { withTimeout(3_000L) { writeCompleted.await() } }

        controllableRecordDao.gate = null
        controllableRecordDao.onWriteFinished = null
        controllableRecordDao.shouldFail = true
        val errors = mutableListOf<String>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.errorEvents.collect { errors.add(it) }
        }

        vm.unmarkSlot(slot.id, wednesday)
        val rolledBack = vm.uiState.awaitValue {
            it.todaySlots.singleOrNull()?.record?.status == AttendanceStatus.PRESENT &&
                errors.isNotEmpty()
        }
        assertEquals(AttendanceStatus.PRESENT, rolledBack.todaySlots.single().record?.status)
        assertTrue(errors.isNotEmpty())
        collector.cancel()
        keepAlive.cancel()
    }

    @Test
    fun calendarViewModel_updatesOptimisticallyUnder400msAndRollsBackOnError() = runTest {
        val slot = seedSingleSlot()
        val vm = CalendarViewModel(repository, todayClock)
        val keepAlive = launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
        vm.uiState.awaitValue { !it.isLoading && it.selectedScheduledItems.size == 1 }

        val writeGate = CompletableDeferred<Unit>()
        val writeCompleted = CompletableDeferred<Unit>()
        controllableRecordDao.gate = writeGate
        controllableRecordDao.onWriteFinished = writeCompleted

        val startNanos = System.nanoTime()
        try {
            vm.markSlot(slot, AttendanceStatus.ABSENT)
            val optimistic = vm.uiState.awaitValue(timeoutMs = 350L) {
                it.selectedScheduledItems.singleOrNull()?.record?.status == AttendanceStatus.ABSENT
            }
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            assertTrue("Expected < 400ms optimistic response, took ${elapsedMs}ms", elapsedMs < 400L)
            assertEquals(CalendarDayTone.HAS_ABSENT, optimistic.dayTones[wednesday])
        } finally {
            writeGate.complete(Unit)
        }
        withContext(Dispatchers.Default) { withTimeout(3_000L) { writeCompleted.await() } }

        controllableRecordDao.gate = null
        controllableRecordDao.onWriteFinished = null
        controllableRecordDao.shouldFail = true
        val errors = mutableListOf<String>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.errorEvents.collect { errors.add(it) }
        }

        vm.markSlot(slot, AttendanceStatus.PRESENT)
        val rolledBack = vm.uiState.awaitValue {
            it.selectedScheduledItems.singleOrNull()?.record?.status == AttendanceStatus.ABSENT &&
                errors.isNotEmpty()
        }
        assertEquals(AttendanceStatus.ABSENT, rolledBack.selectedScheduledItems.single().record?.status)
        assertTrue(errors.isNotEmpty())
        collector.cancel()
        keepAlive.cancel()
    }

    @Test
    fun subjectsViewModel_archivesOptimisticallyUnder400msAndRollsBackOnError() = runTest {
        seedSingleSlot()
        val vm = SubjectsViewModel(repository)
        vm.uiState.awaitValue { !it.isLoading && it.activeSubjects.size == 1 }

        val writeGate = CompletableDeferred<Unit>()
        val writeCompleted = CompletableDeferred<Unit>()
        controllableSubjectDao.gate = writeGate
        controllableSubjectDao.onWriteFinished = writeCompleted

        val startNanos = System.nanoTime()
        try {
            vm.setSubjectArchived("sub-1", true)
            val optimistic = vm.uiState.awaitValue(timeoutMs = 350L) {
                it.activeSubjects.isEmpty() && it.archivedSubjects.size == 1
            }
            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
            assertTrue("Expected < 400ms optimistic response, took ${elapsedMs}ms", elapsedMs < 400L)
            assertEquals("sub-1", optimistic.archivedSubjects.single().subject.id)
        } finally {
            writeGate.complete(Unit)
        }
        withContext(Dispatchers.Default) { withTimeout(3_000L) { writeCompleted.await() } }

        controllableSubjectDao.gate = null
        controllableSubjectDao.onWriteFinished = null
        controllableSubjectDao.shouldFail = true
        val errors = mutableListOf<String>()
        val collector = launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.errorEvents.collect { errors.add(it) }
        }

        vm.setSubjectArchived("sub-1", false)
        val rolledBack = vm.uiState.awaitValue {
            it.archivedSubjects.size == 1 && errors.isNotEmpty()
        }
        assertNull(rolledBack.activeSubjects.firstOrNull())
        assertTrue(errors.isNotEmpty())
        collector.cancel()
    }

    private class ControllableRecordDao(
        private val delegate: AttendanceRecordDao,
    ) : AttendanceRecordDao by delegate {
        @Volatile var gate: CompletableDeferred<Unit>? = null
        @Volatile var onWriteFinished: CompletableDeferred<Unit>? = null
        @Volatile var shouldFail: Boolean = false

        override suspend fun upsert(record: AttendanceRecordEntity) {
            gate?.await()
            if (shouldFail) throw IllegalStateException("Simulated disk error")
            delegate.upsert(record)
            onWriteFinished?.complete(Unit)
        }

        override suspend fun deleteBySlotAndDate(slotId: String, dateEpochDay: Long): Int {
            gate?.await()
            if (shouldFail) throw IllegalStateException("Simulated disk error")
            return delegate.deleteBySlotAndDate(slotId, dateEpochDay).also {
                onWriteFinished?.complete(Unit)
            }
        }
    }

    private class ControllableSubjectDao(
        private val delegate: SubjectDao,
    ) : SubjectDao by delegate {
        @Volatile var gate: CompletableDeferred<Unit>? = null
        @Volatile var onWriteFinished: CompletableDeferred<Unit>? = null
        @Volatile var shouldFail: Boolean = false

        override suspend fun setArchived(subjectId: String, isArchived: Boolean, updatedAt: Long) {
            gate?.await()
            if (shouldFail) throw IllegalStateException("Simulated archive error")
            delegate.setArchived(subjectId, isArchived, updatedAt)
            onWriteFinished?.complete(Unit)
        }
    }
}
