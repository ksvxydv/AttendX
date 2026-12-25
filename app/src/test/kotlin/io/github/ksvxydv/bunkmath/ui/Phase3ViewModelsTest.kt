package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.scan.session.InMemoryScanSessionStore
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import kotlinx.coroutines.flow.MutableStateFlow
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.TimetableExpander
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.calendar.CalendarDayTone
import io.github.ksvxydv.bunkmath.ui.calendar.CalendarViewModel
import io.github.ksvxydv.bunkmath.ui.semester.SemesterViewModel
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectEditorViewModel
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectsViewModel
import io.github.ksvxydv.bunkmath.ui.timetable.TimetableViewModel
import io.github.ksvxydv.bunkmath.ui.today.TodayViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class Phase3ViewModelsTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private var fakeNow = 100_000L

    // Wednesday, 2026-02-11
    private val wednesday = LocalDate.of(2026, 2, 11).toEpochDay()
    private val monday = LocalDate.of(2026, 2, 9).toEpochDay()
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
    fun semesterViewModel_onboardsAndSwitchesSemesters() = runTest {
        val viewModel = SemesterViewModel(repository, todayClock)

        val initial = viewModel.uiState.awaitState { !it.isLoading }
        assertNull(initial.activeSemester)

        viewModel.saveSemester(
            existingId = null,
            name = "Spring 2026",
            startDateEpochDay = monday,
            endDateEpochDay = monday + 90,
            defaultTargetPercent = 75,
            excusedPolicy = ExcusedPolicy.EXCLUDE,
            makeActive = true,
        )

        val firstState = viewModel.uiState.awaitState { it.activeSemester?.name == "Spring 2026" }
        val firstActive = firstState.activeSemester
        assertNotNull(firstActive)

        viewModel.saveSemester(
            existingId = null,
            name = "Fall 2026",
            startDateEpochDay = monday + 120,
            endDateEpochDay = monday + 210,
            defaultTargetPercent = 80,
            excusedPolicy = ExcusedPolicy.COUNT_AS_PRESENT,
            makeActive = true,
        )

        viewModel.uiState.awaitState { it.activeSemester?.name == "Fall 2026" }
        viewModel.switchActiveSemester(firstActive!!.id)
        val switched = viewModel.uiState.awaitState { it.activeSemester?.name == "Spring 2026" }
        assertEquals(firstActive.id, switched.activeSemester?.id)
    }

    @Test
    fun subjectsAndEditorViewModels_persistSubjectAndBaselinesAndCalculateStanding() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 60,
                defaultTargetPercent = 75,
            ),
        )

        val editorVm = SubjectEditorViewModel(repository, SavedStateHandle())
        val listVm = SubjectsViewModel(repository)

        editorVm.uiState.awaitState { !it.isLoading && it.activeSemester != null }

        var savedCalled = false
        editorVm.saveSubject(
            name = "Algorithms",
            code = "CS301",
            instructorName = "Dr. Rao",
            meetingUrl = "https://meet.example.com/cs301",
            colorArgb = 0xFF00506E,
            targetPercentOverride = 80,
            baselines = mapOf(
                ComponentType.LECTURE to (8 to 10),
                ComponentType.LAB to (2 to 2),
            ),
            onSaved = { savedCalled = true },
        )

        val listState = listVm.uiState.awaitState { it.activeSubjects.isNotEmpty() }
        assertTrue(savedCalled)
        assertEquals(1, listState.activeSubjects.size)
        val item = listState.activeSubjects.single()
        assertEquals("Algorithms", item.subject.name)
        assertEquals(80, item.effectiveTargetPercent)
        // P = 10, Total = 12 => 83.33% => Safe(0) under 80% target ((10*100)/80 - 12 = 0)
        assertEquals(8333, item.summary.percentageHundredths)
        assertEquals(AttendanceStanding.Safe(0L), item.summary.standing)
    }

    @Test
    fun timetableViewModel_editUsesReplaceSlotAndDeleteUsesCloseSlotPreservingHistory() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 60,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Operating Systems",
                colorArgb = 0xFF00796B,
            ),
        )
        val oldSlot = TimetableSlot(
            id = "slot-old",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.WEDNESDAY.value,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            effectiveFromEpochDay = monday,
        )
        repository.upsertSlot(oldSlot)
        repository.mark(
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            slotId = "slot-old",
            dateEpochDay = monday,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        val timetableVm = TimetableViewModel(repository, todayClock, InMemoryScanSessionStore())
        val initialState = timetableVm.uiState.awaitState { it.selectedDaySlots.size == 1 }
        assertEquals("slot-old", initialState.selectedDaySlots.single().slot.id)

        timetableVm.editSlot(
            oldSlot = oldSlot,
            subjectId = "sub-1",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = DayOfWeek.WEDNESDAY.value,
            startTimeMinutes = 600,
            endTimeMinutes = 720,
            roomNumber = "Lab-2",
        )

        val editedState = timetableVm.uiState.awaitState { state ->
            state.selectedDaySlots.singleOrNull()?.slot?.componentType == ComponentType.LAB
        }
        val slotsAfterEdit = repository.observeActiveSlots("sem-1").first()
        assertEquals(2, slotsAfterEdit.size)
        val closedOld = slotsAfterEdit.first { it.id == "slot-old" }
        assertEquals(wednesday - 1L, closedOld.effectiveToEpochDay)
        assertEquals(2, editedState.selectedDaySlots.single().slot.units)

        // Same-day delete/close must work cleanly and keep attendance history intact
        timetableVm.deleteSlot(editedState.selectedDaySlots.single().slot)
        timetableVm.uiState.awaitState { it.selectedDaySlots.isEmpty() }
        assertEquals(1, repository.observeRecordsBySubject("sub-1").first().size)
    }

    @Test
    fun timetableViewModel_removingSlotCreatedTodayOrFutureClearsScheduleImmediatelyWhilePreservingOlderHistory() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 60,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Compilers",
                colorArgb = 0xFF38BDF8,
            ),
        )
        // Older slot with past attendance on Monday
        val pastSlot = TimetableSlot(
            id = "slot-past",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.WEDNESDAY.value,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            effectiveFromEpochDay = monday,
        )
        repository.upsertSlot(pastSlot)
        repository.mark(
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            slotId = "slot-past",
            dateEpochDay = monday,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        val timetableVm = TimetableViewModel(repository, todayClock, InMemoryScanSessionStore())
        timetableVm.uiState.awaitState { it.selectedDaySlots.size == 1 }

        // Add a brand new slot effective today (Wednesday) and a future-dated slot
        timetableVm.addSlot(
            subjectId = "sub-1",
            componentType = ComponentType.TUTORIAL,
            units = 1,
            dayOfWeek = DayOfWeek.WEDNESDAY.value,
            startTimeMinutes = 660,
            endTimeMinutes = 720,
            roomNumber = "TR-1",
            effectiveFromEpochDay = wednesday,
        )
        timetableVm.addSlot(
            subjectId = "sub-1",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = DayOfWeek.WEDNESDAY.value,
            startTimeMinutes = 780,
            endTimeMinutes = 900,
            roomNumber = "Lab-1",
            effectiveFromEpochDay = wednesday + 3L,
        )

        val populated = timetableVm.uiState.awaitState { it.selectedDaySlots.size == 3 }
        val todayCreatedSlot = populated.selectedDaySlots.first { it.slot.componentType == ComponentType.TUTORIAL }.slot
        val futureCreatedSlot = populated.selectedDaySlots.first { it.slot.componentType == ComponentType.LAB }.slot

        // Removing slots created today or for future dates immediately removes them from today & future schedules
        timetableVm.deleteSlot(todayCreatedSlot)
        timetableVm.deleteSlot(futureCreatedSlot)
        val afterNewDeletes = timetableVm.uiState.awaitState { it.selectedDaySlots.size == 1 }
        assertEquals("slot-past", afterNewDeletes.selectedDaySlots.single().slot.id)

        val activeAfterNewDeletes = repository.observeActiveSlots("sem-1").first()
        assertEquals(listOf("slot-past"), activeAfterNewDeletes.map { it.id })

        val futureOccurrences = TimetableExpander.expand(
            slots = activeAfterNewDeletes,
            holidays = emptyList(),
            fromEpochDay = wednesday,
            toEpochDay = wednesday + 21L,
        )
        assertTrue(futureOccurrences.all { it.slot.id == "slot-past" })

        // Removing the older slot closes it before today and preserves its past attendance record
        timetableVm.deleteSlot(pastSlot)
        timetableVm.uiState.awaitState { it.selectedDaySlots.isEmpty() }

        val closedPastSlot = repository.observeActiveSlots("sem-1").first().single { it.id == "slot-past" }
        assertEquals(wednesday - 1L, closedPastSlot.effectiveToEpochDay)
        val todayAndFuture = TimetableExpander.expand(
            slots = listOf(closedPastSlot),
            holidays = emptyList(),
            fromEpochDay = wednesday,
            toEpochDay = wednesday + 21L,
        )
        assertTrue(todayAndFuture.isEmpty())
        assertEquals(1, repository.observeRecordsBySubject("sub-1").first().size)
    }

    @Test
    fun todayViewModel_computesCatchUpMarkUnmarkAndExtraClass() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 60,
                defaultTargetPercent = 75,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Networks",
                colorArgb = 0xFF1565C0,
            ),
        )
        val monSlot = TimetableSlot(
            id = "slot-mon",
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = DayOfWeek.MONDAY.value,
            startTimeMinutes = 540,
            endTimeMinutes = 600,
            effectiveFromEpochDay = monday,
        )
        val wedSlot = TimetableSlot(
            id = "slot-wed",
            subjectId = "sub-1",
            componentType = ComponentType.LAB,
            units = 2,
            dayOfWeek = DayOfWeek.WEDNESDAY.value,
            startTimeMinutes = 600,
            endTimeMinutes = 720,
            effectiveFromEpochDay = monday,
        )
        repository.upsertSlot(monSlot)
        repository.upsertSlot(wedSlot)

        val todayVm = TodayViewModel(repository, todayClock)
        val initial = todayVm.uiState.awaitState { !it.isLoading && it.todaySlots.isNotEmpty() }

        assertEquals(1, initial.unmarkedPastItems.size)
        assertEquals(monday, initial.unmarkedPastItems.single().epochDay)
        assertEquals(1, initial.todaySlots.size)

        todayVm.markSlot(wedSlot, wednesday, AttendanceStatus.PRESENT)
        val marked = todayVm.uiState.awaitState {
            it.todaySlots.single().record?.status == AttendanceStatus.PRESENT
        }
        assertEquals(10000, marked.overallSummary.percentageHundredths)

        todayVm.addExtraClass(
            subjectId = "sub-1",
            componentType = ComponentType.TUTORIAL,
            units = 1,
            status = AttendanceStatus.ABSENT,
            note = "Makeup",
        )
        val withExtra = todayVm.uiState.awaitState { it.todayExtraClasses.size == 1 }
        assertEquals(2L, withExtra.overallSummary.presentUnits)
        assertEquals(1L, withExtra.overallSummary.absentUnits)

        todayVm.unmarkSlot(wedSlot.id, wednesday)
        val unmarked = todayVm.uiState.awaitState { it.todaySlots.single().record == null }
        assertNull(unmarked.todaySlots.single().record)
    }

    @Test
    fun calendarViewModel_managesHolidaysAndMarksWholeDayCancelled() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Spring 2026",
                startDateEpochDay = monday,
                endDateEpochDay = monday + 60,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Databases",
                colorArgb = 0xFF6A1B9A,
            ),
        )
        repository.upsertSlot(
            TimetableSlot(
                id = "slot-wed",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = DayOfWeek.WEDNESDAY.value,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = monday,
            ),
        )

        val calendarVm = CalendarViewModel(repository, todayClock)
        val initial = calendarVm.uiState.awaitState {
            !it.isLoading && it.selectedScheduledItems.isNotEmpty()
        }
        assertEquals(wednesday, initial.selectedEpochDay)
        assertTrue(initial.canMarkWholeDayCancelled)

        calendarVm.markWholeDayCancelled()
        val cancelledState = calendarVm.uiState.awaitState {
            it.selectedScheduledItems.singleOrNull()?.record?.status == AttendanceStatus.CANCELLED
        }
        assertEquals(CalendarDayTone.CANCELLED, cancelledState.dayTones[wednesday])

        // Adding a holiday on Thursday marks that date as a holiday and excludes classes
        val thursday = wednesday + 1L
        calendarVm.upsertHoliday("Founders Day", thursday, thursday)
        calendarVm.selectDate(thursday)
        val holidayState = calendarVm.uiState.awaitState {
            it.selectedEpochDay == thursday && it.selectedHoliday != null
        }
        assertEquals("Founders Day", holidayState.selectedHoliday?.label)
        assertEquals(CalendarDayTone.HOLIDAY, holidayState.dayTones[thursday])
    }
}
