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
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.calendar.CalendarDayTone
import io.github.ksvxydv.bunkmath.ui.calendar.CalendarViewModel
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
class CalendarDayToneViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val semStart = LocalDate.of(2026, 12, 1).toEpochDay()
    private val semEnd = LocalDate.of(2027, 2, 18).toEpochDay()
    private val archivedAbsentDay = LocalDate.of(2026, 12, 13).toEpochDay()
    private val excusedDay = LocalDate.of(2026, 12, 16).toEpochDay() // Wednesday
    private val mixedDay = LocalDate.of(2026, 12, 17).toEpochDay()
    private val cancelledDay = LocalDate.of(2026, 12, 18).toEpochDay() // Friday
    private val holidayDay = LocalDate.of(2026, 12, 25).toEpochDay()

    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var todayClock: TodayClock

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
                override fun nowMillis(): Long = 10_000L
            },
        )
        val clockFlow = MutableStateFlow(excusedDay)
        todayClock = object : TodayClock {
            override val todayEpochDay: StateFlow<Long> = clockFlow
            override fun refresh() = Unit
        }
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun archivedSubjectAbsentRecord_doesNotPaintCalendarDayAbsent() = runTest {
        repository.upsertSemester(
            Semester("sem-1", "Autumn", semStart, semEnd, excusedPolicy = ExcusedPolicy.EXCLUDE),
        )
        repository.upsertSubject(Subject("sub-active", "sem-1", "Signals", colorArgb = 0xFF111215, isArchived = false))
        repository.upsertSubject(Subject("sub-arch", "sem-1", "AR101", colorArgb = 0xFF64748B, isArchived = true))

        repository.mark("sub-arch", ComponentType.LECTURE, null, archivedAbsentDay, AttendanceStatus.ABSENT, 1, recordId = "r-arch")

        val vm = CalendarViewModel(repository, todayClock)
        val job = backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }
        val state = vm.uiState.first { !it.isLoading }

        assertEquals(CalendarDayTone.NONE, state.dayTones[archivedAbsentDay])

        job.cancel()
    }

    @Test
    fun excusedRecord_respectsAllThreeExcusedPolicies() = runTest {
        val semester = Semester("sem-1", "Autumn", semStart, semEnd, excusedPolicy = ExcusedPolicy.EXCLUDE)
        repository.upsertSemester(semester)
        repository.upsertSubject(Subject("sub-active", "sem-1", "Signals", colorArgb = 0xFF111215))
        repository.upsertSlot(
            TimetableSlot(
                id = "slot-wed",
                subjectId = "sub-active",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.WEDNESDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = semStart,
            ),
        )
        repository.mark("sub-active", ComponentType.LECTURE, "slot-wed", excusedDay, AttendanceStatus.EXCUSED, 1)

        val vm = CalendarViewModel(repository, todayClock)
        val job = backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }

        // EXCLUDE: must NOT be painted green (ALL_ATTENDED) or red (HAS_ABSENT)
        val excludedState = vm.uiState.first { !it.isLoading && it.activeSemester?.excusedPolicy == ExcusedPolicy.EXCLUDE }
        assertNotEquals(CalendarDayTone.ALL_ATTENDED, excludedState.dayTones[excusedDay])
        assertNotEquals(CalendarDayTone.HAS_ABSENT, excludedState.dayTones[excusedDay])

        // COUNT_AS_ABSENT: must be HAS_ABSENT
        repository.upsertSemester(semester.copy(excusedPolicy = ExcusedPolicy.COUNT_AS_ABSENT))
        val absentState = vm.uiState.first { it.activeSemester?.excusedPolicy == ExcusedPolicy.COUNT_AS_ABSENT }
        assertEquals(CalendarDayTone.HAS_ABSENT, absentState.dayTones[excusedDay])

        // COUNT_AS_PRESENT: must be ALL_ATTENDED
        repository.upsertSemester(semester.copy(excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT))
        val presentState = vm.uiState.first { it.activeSemester?.excusedPolicy == ExcusedPolicy.COUNT_AS_PRESENT }
        assertEquals(CalendarDayTone.ALL_ATTENDED, presentState.dayTones[excusedDay])

        job.cancel()
    }

    @Test
    fun activeSubject_mixedCancelledAndHolidayTones_remainAccurate() = runTest {
        repository.upsertSemester(
            Semester("sem-1", "Autumn", semStart, semEnd, excusedPolicy = ExcusedPolicy.EXCLUDE),
        )
        repository.upsertSubject(Subject("sub-active", "sem-1", "Signals", colorArgb = 0xFF111215))
        repository.upsertSlot(
            TimetableSlot(
                id = "slot-fri",
                subjectId = "sub-active",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.FRIDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = semStart,
            ),
        )
        repository.mark("sub-active", ComponentType.LECTURE, null, mixedDay, AttendanceStatus.PRESENT, 1, recordId = "r-p")
        repository.mark("sub-active", ComponentType.LECTURE, null, mixedDay, AttendanceStatus.ABSENT, 1, recordId = "r-a")
        repository.mark("sub-active", ComponentType.LECTURE, "slot-fri", cancelledDay, AttendanceStatus.CANCELLED, 1)
        repository.upsertHoliday(Holiday("hol-1", "sem-1", holidayDay, holidayDay, "Winter Fest"))

        val vm = CalendarViewModel(repository, todayClock)
        val job = backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }
        val state = vm.uiState.first { !it.isLoading && it.holidays.isNotEmpty() }

        assertEquals(CalendarDayTone.HAS_ABSENT, state.dayTones[mixedDay])
        assertEquals(CalendarDayTone.CANCELLED, state.dayTones[cancelledDay])
        assertEquals(CalendarDayTone.HOLIDAY, state.dayTones[holidayDay])

        job.cancel()
    }

    @Test
    fun orphanedRecordOnClosedSlot_surfacesAsExtraItemOnCalendar() = runTest {
        repository.upsertSemester(
            Semester("sem-1", "Autumn", semStart, semEnd, excusedPolicy = ExcusedPolicy.EXCLUDE),
        )
        repository.upsertSubject(Subject("sub-active", "sem-1", "Signals", colorArgb = 0xFF111215))
        repository.upsertSlot(
            TimetableSlot(
                id = "slot-closed",
                subjectId = "sub-active",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.WEDNESDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = semStart,
                effectiveToEpochDay = excusedDay - 1L,
            ),
        )
        val orphan = repository.mark(
            subjectId = "sub-active",
            componentType = ComponentType.LECTURE,
            slotId = "slot-closed",
            dateEpochDay = excusedDay,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        val vm = CalendarViewModel(repository, todayClock)
        val job = backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }
        vm.selectDate(excusedDay)
        val state = vm.uiState.first { !it.isLoading && it.selectedEpochDay == excusedDay }

        assertEquals(0, state.selectedScheduledItems.size)
        assertEquals(1, state.selectedExtraItems.size)
        assertEquals(orphan.id, state.selectedExtraItems.single().record.id)

        job.cancel()
    }

    @Test
    fun archivedSubjectRecord_isHiddenFromCalendarExtraItems() = runTest {
        repository.upsertSemester(
            Semester("sem-1", "Autumn", semStart, semEnd, excusedPolicy = ExcusedPolicy.EXCLUDE),
        )
        repository.upsertSubject(Subject("sub-active", "sem-1", "Signals", colorArgb = 0xFF111215, isArchived = false))
        repository.upsertSubject(Subject("sub-arch", "sem-1", "AR101", colorArgb = 0xFF64748B, isArchived = true))
        repository.mark("sub-arch", ComponentType.LECTURE, null, excusedDay, AttendanceStatus.ABSENT, 1, recordId = "arch-extra")

        val vm = CalendarViewModel(repository, todayClock)
        val job = backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }
        vm.selectDate(excusedDay)
        val state = vm.uiState.first { !it.isLoading && it.selectedEpochDay == excusedDay }

        assertEquals(0, state.selectedExtraItems.size)

        job.cancel()
    }
}
