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
import io.github.ksvxydv.bunkmath.ui.analytics.AnalyticsViewModel
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectsViewModel
import io.github.ksvxydv.bunkmath.ui.today.TodayViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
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
class TodayExtraClassQuickAddTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private var widgetSyncCount = 0
    private var alarmSyncCount = 0
    private var fakeNow = 10_000L

    private val today = LocalDate.of(2026, 12, 22).toEpochDay()
    private val todayClock = object : TodayClock {
        private val flow = MutableStateFlow(today)
        override val todayEpochDay: StateFlow<Long> = flow
        override fun refresh() = Unit
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        widgetSyncCount = 0
        alarmSyncCount = 0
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
                override suspend fun onAttendanceMutated() {
                    widgetSyncCount++
                }
            },
            alarmSyncTrigger = object : AlarmSyncTrigger {
                override suspend fun rescheduleNextAlarm() {
                    alarmSyncCount++
                }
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
    fun addExtraClass_persistsForToday_andUpdatesTodaySubjectsAnalyticsAndWidget() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-1",
                name = "Odd 2026",
                startDateEpochDay = today - 30,
                endDateEpochDay = today + 60,
                defaultTargetPercent = 75,
                isActive = true,
            ),
        )
        repository.upsertSubject(
            Subject(
                id = "sub-os",
                semesterId = "sem-1",
                name = "Operating Systems",
                code = "CS302",
                colorArgb = 0xFF38BDF8,
            ),
        )
        widgetSyncCount = 0
        alarmSyncCount = 0

        val todayVm = TodayViewModel(repository, todayClock)
        val subjectsVm = SubjectsViewModel(repository)
        val analyticsVm = AnalyticsViewModel(repository, todayClock)

        todayVm.uiState.awaitState { !it.isLoading && it.subjects.size == 1 }

        todayVm.addExtraClass(
            subjectId = "sub-os",
            componentType = ComponentType.LAB,
            units = 3,
            status = AttendanceStatus.PRESENT,
            note = "Makeup Lab",
        )

        val todayState = todayVm.uiState.awaitState { it.todayExtraClasses.size == 1 }
        val persisted = repository.getRecordsByDate(today)
        assertEquals(1, persisted.size)
        assertNull(persisted.single().slotId)
        assertEquals(ComponentType.LAB, persisted.single().componentType)
        assertEquals(3, persisted.single().unitsSnapshot)
        assertEquals(AttendanceStatus.PRESENT, persisted.single().status)
        assertEquals("Makeup Lab", persisted.single().note)

        assertEquals(3L, todayState.overallSummary.presentUnits)
        assertEquals(3L, todayState.overallSummary.totalCountedUnits)
        assertEquals(10_000, todayState.overallSummary.percentageHundredths)
        assertTrue(widgetSyncCount >= 1)
        assertTrue(alarmSyncCount >= 1)

        val subjectsState = subjectsVm.uiState.awaitState {
            !it.isLoading && it.activeSubjects.singleOrNull()?.summary?.presentUnits == 3L
        }
        assertEquals(3L, subjectsState.activeSubjects.single().summary.totalCountedUnits)

        val analyticsState = analyticsVm.uiState.awaitState {
            !it.isLoading && it.overallSummary.presentUnits == 3L
        }
        assertEquals(3L, analyticsState.overallSummary.totalCountedUnits)
    }
}
