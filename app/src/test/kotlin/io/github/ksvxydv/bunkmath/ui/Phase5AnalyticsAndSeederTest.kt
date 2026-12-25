package io.github.ksvxydv.bunkmath.ui

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.BuildConfig
import io.github.ksvxydv.bunkmath.data.debug.DebugSampleDataSeeder
import io.github.ksvxydv.bunkmath.data.local.BunkMathDatabase
import io.github.ksvxydv.bunkmath.data.repository.AlarmSyncTrigger
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.DateProvider
import io.github.ksvxydv.bunkmath.data.repository.EpochClock
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import kotlinx.coroutines.flow.MutableStateFlow
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.TrendGranularity
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.ui.analytics.AnalyticsViewModel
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class Phase5AnalyticsAndSeederTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var seeder: DebugSampleDataSeeder
    private lateinit var defaultBuildSeeder: DebugSampleDataSeeder
    private var fakeNow = 200_000L
    private var widgetTriggerCount = 0
    private var alarmTriggerCount = 0

    // 2026-12-14 -> today - 30d = 2026-11-14 (naturally spans November & December and ~5 weeks)
    private val today = LocalDate.of(2026, 12, 14).toEpochDay()
    private val dateProvider = object : DateProvider {
        override fun todayEpochDay(): Long = today
    }
    private val todayClock = object : TodayClock {
        private val flow = MutableStateFlow(today)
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

        val widgetTrigger = object : WidgetSyncTrigger {
            override suspend fun onAttendanceMutated() {
                widgetTriggerCount++
            }
        }
        val alarmTrigger = object : AlarmSyncTrigger {
            override suspend fun rescheduleNextAlarm() {
                alarmTriggerCount++
            }
        }
        val clock = object : EpochClock {
            override fun nowMillis(): Long = fakeNow++
        }

        repository = AttendanceRepository(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = widgetTrigger,
            alarmSyncTrigger = alarmTrigger,
            clock = clock,
        )

        defaultBuildSeeder = DebugSampleDataSeeder(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = widgetTrigger,
            alarmSyncTrigger = alarmTrigger,
            dateProvider = dateProvider,
            clock = clock,
        )

        seeder = DebugSampleDataSeeder(
            database = database,
            semesterDao = database.semesterDao(),
            subjectDao = database.subjectDao(),
            timetableSlotDao = database.timetableSlotDao(),
            attendanceRecordDao = database.attendanceRecordDao(),
            holidayDao = database.holidayDao(),
            widgetSyncTrigger = widgetTrigger,
            alarmSyncTrigger = alarmTrigger,
            dateProvider = dateProvider,
            clock = clock,
            isDebugBuild = true,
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
    fun analyticsViewModel_noSubjects_handlesEmptyStateCleanly() = runTest {
        repository.upsertSemester(
            Semester(
                id = "sem-empty",
                name = "Empty Sem",
                startDateEpochDay = today - 10L,
                endDateEpochDay = today + 30L,
            ),
        )

        val vm = AnalyticsViewModel(repository, todayClock)
        val state = vm.uiState.awaitState { !it.isLoading }

        assertTrue(state.subjects.isEmpty())
        assertNull(state.selectedSubject)
        assertEquals(AttendanceStanding.NoClasses, state.overallSummary.standing)
        assertNull(state.overallSummary.percentageHundredths)
    }

    @Test
    fun seederAndAnalyticsViewModel_populateTrendsProjectionsShortfallAndZeroLoggedEdgeCase() = runTest {
        if (!BuildConfig.DEBUG) {
            assertNull(defaultBuildSeeder.seed30DaysSampleData())
        }

        val firstSeed = seeder.seed30DaysSampleData()
        assertNotNull(firstSeed)
        assertEquals(4, firstSeed!!.subjectCount)
        assertEquals(2, firstSeed.holidayCount)
        assertTrue(firstSeed.recordCount > 20)
        assertEquals(1, widgetTriggerCount)
        assertEquals(1, alarmTriggerCount)

        // Idempotent re-seed replaces cleanly without duplicating subjects or records
        val secondSeed = seeder.seed30DaysSampleData()
        assertNotNull(secondSeed)
        assertEquals(firstSeed.recordCount, secondSeed!!.recordCount)

        val vm = AnalyticsViewModel(repository, todayClock)
        val weeklyState = vm.uiState.awaitState { !it.isLoading && it.subjects.size == 4 }

        val algo = weeklyState.subjects.first { it.subject.id == DebugSampleDataSeeder.SUB_ALGO_ID }
        assertTrue(algo.projection.canAchieveTarget)
        assertTrue(algo.projection.canSkipRemainingUnits > 0L)
        assertTrue(algo.trendPoints.size >= 4)

        val os = weeklyState.subjects.first { it.subject.id == DebugSampleDataSeeder.SUB_OS_ID }
        assertTrue(os.projection.canAchieveTarget)
        assertTrue(os.projection.mustAttendRemainingUnits > 0L)
        assertTrue(os.trendPoints.isNotEmpty())

        val networks = weeklyState.subjects.first { it.subject.id == DebugSampleDataSeeder.SUB_NETWORKS_ID }
        assertFalse(networks.projection.canAchieveTarget)
        assertEquals(85, networks.effectiveTargetPercent)

        val ethics = weeklyState.subjects.first { it.subject.id == DebugSampleDataSeeder.SUB_ETHICS_ID }
        assertEquals(0L, ethics.summary.totalCountedUnits)
        assertEquals(AttendanceStanding.NoClasses, ethics.summary.standing)
        assertNull(ethics.summary.percentageHundredths)
        assertTrue(ethics.trendPoints.isEmpty())
        assertEquals(0, ethics.loggedRecordCount)

        // Switch subject and granularity to monthly
        vm.selectSubject(DebugSampleDataSeeder.SUB_ALGO_ID)
        vm.setGranularity(TrendGranularity.MONTHLY)
        val monthlyState = vm.uiState.awaitState {
            it.granularity == TrendGranularity.MONTHLY &&
                it.selectedSubject?.subject?.id == DebugSampleDataSeeder.SUB_ALGO_ID &&
                it.selectedSubject?.trendPoints?.size == 2
        }
        val monthlySelected = monthlyState.selectedSubject!!
        assertEquals("Nov 26", monthlySelected.trendPoints[0].label)
        assertEquals("Dec 26", monthlySelected.trendPoints[1].label)
    }
}
