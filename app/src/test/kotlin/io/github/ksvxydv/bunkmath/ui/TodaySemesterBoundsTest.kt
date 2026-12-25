package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.AttendanceSnapshotReader
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.platform.widget.WidgetSnapshotLoader
import io.github.ksvxydv.bunkmath.ui.today.TodayViewModel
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TodaySemesterBoundsTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val zone = ZoneOffset.UTC
    private val startDay = LocalDate.of(2026, 8, 10).toEpochDay() // Monday
    private val endDay = LocalDate.of(2027, 2, 18).toEpochDay() // Thursday

    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var snapshotReader: AttendanceSnapshotReader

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
        snapshotReader = AttendanceSnapshotReader(
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    private suspend fun seedWeeklySchedule() {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Autumn 2026",
                startDateEpochDay = startDay,
                endDateEpochDay = endDay,
                defaultTargetPercent = 75,
                isActive = true,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Signals",
                colorArgb = 0xFF111215,
            ),
        )
        // Schedule every day of the week so boundary dates always match a slot day-of-week.
        for (dayOfWeek in 1..7) {
            repository.upsertSlot(
                TimetableSlot(
                    id = "slot-$dayOfWeek",
                    subjectId = "sub-1",
                    componentType = ComponentType.LECTURE,
                    units = 1,
                    dayOfWeek = dayOfWeek,
                    startTimeMinutes = 9 * 60,
                    endTimeMinutes = 10 * 60,
                    effectiveFromEpochDay = startDay - 7L,
                ),
            )
        }
    }

    private fun fakeTodayClock(initialDay: Long): Pair<MutableStateFlow<Long>, TodayClock> {
        val flow = MutableStateFlow(initialDay)
        val clock = object : TodayClock {
            override val todayEpochDay: StateFlow<Long> = flow
            override fun refresh() = Unit
        }
        return flow to clock
    }

    private fun widgetLoaderFor(epochDay: Long): WidgetSnapshotLoader {
        val morningMillis = LocalDate.ofEpochDay(epochDay)
            .atTime(8, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        return WidgetSnapshotLoader(
            snapshotReader = snapshotReader,
            clock = object : EpochClock {
                override fun nowMillis(): Long = morningMillis
            },
        )
    }

    @Test
    fun todayViewModel_afterSemesterEnd_returnsZeroScheduledSessions_matchingWidget() = runTest {
        seedWeeklySchedule()
        val afterEnd = endDay + 1L
        val (_, clock) = fakeTodayClock(afterEnd)
        val vm = TodayViewModel(repository, clock)
        val job = backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }

        val state = vm.uiState.first { !it.isLoading && it.todayEpochDay == afterEnd }
        val widget = widgetLoaderFor(afterEnd).load(zoneId = zone)

        assertEquals(0, widget.remainingCount)
        assertEquals(0, state.todaySlots.size)

        job.cancel()
    }

    @Test
    fun todayViewModel_beforeSemesterStart_returnsZeroScheduledSessions_matchingWidget() = runTest {
        seedWeeklySchedule()
        val beforeStart = startDay - 1L
        val (_, clock) = fakeTodayClock(beforeStart)
        val vm = TodayViewModel(repository, clock)
        val job = backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }

        val state = vm.uiState.first { !it.isLoading && it.todayEpochDay == beforeStart }
        val widget = widgetLoaderFor(beforeStart).load(zoneId = zone)

        assertEquals(0, widget.remainingCount)
        assertEquals(0, state.todaySlots.size)

        job.cancel()
    }

    @Test
    fun todayViewModel_onInclusiveStartAndEndBounds_emitsScheduledSessions() = runTest {
        seedWeeklySchedule()
        val (clockFlow, clock) = fakeTodayClock(startDay)
        val vm = TodayViewModel(repository, clock)
        val job = backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }

        val onStart = vm.uiState.first { !it.isLoading && it.todayEpochDay == startDay }
        val widgetOnStart = widgetLoaderFor(startDay).load(zoneId = zone)
        assertEquals(1, onStart.todaySlots.size)
        assertEquals(1, widgetOnStart.remainingCount)

        clockFlow.value = endDay
        val onEnd = vm.uiState.first { !it.isLoading && it.todayEpochDay == endDay }
        val widgetOnEnd = widgetLoaderFor(endDay).load(zoneId = zone)
        assertEquals(1, onEnd.todaySlots.size)
        assertEquals(1, widgetOnEnd.remainingCount)

        job.cancel()
    }
}
