package io.github.ksvxydv.bunkmath.data

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.ReactiveTodayClock
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.analytics.AnalyticsViewModel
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
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TodayClockAndViewModelsTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository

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
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun reactiveTodayClock_updatesAcrossMidnightAndTimezoneChange() {
        // 2026-12-19 23:30 UTC
        var currentInstant = Instant.parse("2026-12-19T23:30:00Z")
        var currentZone: ZoneId = ZoneOffset.UTC
        val clock = ReactiveTodayClock(
            clockProvider = { Clock.fixed(currentInstant, currentZone) },
            zoneIdProvider = { currentZone },
        )

        assertEquals(LocalDate.of(2026, 12, 19).toEpochDay(), clock.todayEpochDay.value)

        // Advance past midnight UTC -> 2026-12-20
        currentInstant = Instant.parse("2026-12-20T00:05:00Z")
        clock.refresh()
        assertEquals(LocalDate.of(2026, 12, 20).toEpochDay(), clock.todayEpochDay.value)

        // Switch timezone to UTC-5 (2026-12-19 19:05 EST) -> back to Dec 19
        currentZone = ZoneId.of("America/New_York")
        clock.refresh()
        assertEquals(LocalDate.of(2026, 12, 19).toEpochDay(), clock.todayEpochDay.value)

        // Switch timezone to UTC+9 (2026-12-20 09:05 JST) -> Dec 20
        currentZone = ZoneId.of("Asia/Tokyo")
        clock.refresh()
        assertEquals(LocalDate.of(2026, 12, 20).toEpochDay(), clock.todayEpochDay.value)

        clock.stopMidnightTick()
    }

    @Test
    fun todayAndAnalyticsViewModels_reactToTodayClockUpdates() = runTest {
        val day1 = LocalDate.of(2026, 12, 19).toEpochDay()
        val day2 = day1 + 1L
        val clockFlow = MutableStateFlow(day1)
        val fakeClock = object : TodayClock {
            override val todayEpochDay: StateFlow<Long> = clockFlow
            override fun refresh() = Unit
        }

        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Fall 2026",
                startDateEpochDay = day1 - 10L,
                endDateEpochDay = day1 + 30L,
                isActive = true,
            ),
        )

        val todayVm = TodayViewModel(repository, fakeClock)
        val analyticsVm = AnalyticsViewModel(repository, fakeClock)

        val j1 = backgroundScope.launch(testDispatcher) { todayVm.uiState.collect {} }
        val j2 = backgroundScope.launch(testDispatcher) { analyticsVm.uiState.collect {} }

        assertEquals(day1, todayVm.uiState.first { !it.isLoading }.todayEpochDay)
        assertEquals(day1, analyticsVm.uiState.first { !it.isLoading }.todayEpochDay)

        clockFlow.value = day2

        assertEquals(day2, todayVm.uiState.first { it.todayEpochDay == day2 }.todayEpochDay)
        assertEquals(day2, analyticsVm.uiState.first { it.todayEpochDay == day2 }.todayEpochDay)

        j1.cancel()
        j2.cancel()
    }

    @Test
    fun todayViewModel_orphanedRecordOnClosedSlot_surfacesAsExtraClass() = runTest {
        val day = LocalDate.of(2026, 12, 21).toEpochDay() // Monday
        val clockFlow = MutableStateFlow(day)
        val fakeClock = object : TodayClock {
            override val todayEpochDay: StateFlow<Long> = clockFlow
            override fun refresh() = Unit
        }

        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Fall 2026",
                startDateEpochDay = day - 10L,
                endDateEpochDay = day + 30L,
                isActive = true,
            ),
        )
        repository.upsertSubject(Subject("sub-1", "sem-1", "OS", colorArgb = 0xFF111215))
        repository.upsertSlot(
            TimetableSlot(
                id = "slot-closed",
                subjectId = "sub-1",
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                effectiveFromEpochDay = day - 7L,
                effectiveToEpochDay = day - 1L,
            ),
        )
        val orphan = repository.mark(
            subjectId = "sub-1",
            componentType = ComponentType.LECTURE,
            slotId = "slot-closed",
            dateEpochDay = day,
            status = AttendanceStatus.PRESENT,
            unitsSnapshot = 1,
        )

        val todayVm = TodayViewModel(repository, fakeClock)
        val job = backgroundScope.launch(testDispatcher) { todayVm.uiState.collect {} }
        val state = todayVm.uiState.first { !it.isLoading && it.todayEpochDay == day }

        assertEquals(0, state.todaySlots.size)
        assertEquals(1, state.todayExtraClasses.size)
        assertEquals(orphan.id, state.todayExtraClasses.single().record.id)

        job.cancel()
    }

    @Test
    fun todayViewModel_hidesArchivedSubjectRecordsFromExtraClasses() = runTest {
        val day = LocalDate.of(2026, 12, 21).toEpochDay()
        val clockFlow = MutableStateFlow(day)
        val fakeClock = object : TodayClock {
            override val todayEpochDay: StateFlow<Long> = clockFlow
            override fun refresh() = Unit
        }

        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Fall 2026",
                startDateEpochDay = day - 10L,
                endDateEpochDay = day + 30L,
                isActive = true,
            ),
        )
        repository.upsertSubject(Subject("sub-active", "sem-1", "OS", colorArgb = 0xFF111215, isArchived = false))
        repository.upsertSubject(Subject("sub-arch", "sem-1", "Old Elec", colorArgb = 0xFF64748B, isArchived = true))
        repository.mark("sub-arch", ComponentType.LECTURE, null, day, AttendanceStatus.PRESENT, 1, recordId = "arch-extra")

        val todayVm = TodayViewModel(repository, fakeClock)
        val job = backgroundScope.launch(testDispatcher) { todayVm.uiState.collect {} }
        val state = todayVm.uiState.first { !it.isLoading && it.todayEpochDay == day }

        assertEquals(0, state.todayExtraClasses.size)

        job.cancel()
    }
}
