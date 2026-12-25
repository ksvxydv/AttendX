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
import io.github.ksvxydv.bunkmath.domain.AttendanceCalculator
import io.github.ksvxydv.bunkmath.domain.AttendanceTrendCalculator
import io.github.ksvxydv.bunkmath.domain.OverallSummaryUseCase
import io.github.ksvxydv.bunkmath.domain.PercentFormatter
import io.github.ksvxydv.bunkmath.domain.TrendGranularity
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.ExcusedPolicy
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.platform.widget.WidgetSnapshotLoader
import io.github.ksvxydv.bunkmath.ui.analytics.AnalyticsViewModel
import io.github.ksvxydv.bunkmath.ui.subjects.SubjectsViewModel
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
class SemesterBoundsParityTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val zone = ZoneOffset.UTC
    private val startDay = LocalDate.of(2026, 8, 10).toEpochDay()
    private val midDay = LocalDate.of(2026, 10, 15).toEpochDay()
    private val endDay = LocalDate.of(2026, 12, 20).toEpochDay()

    private lateinit var database: BunkMathDatabase
    private lateinit var repository: AttendanceRepository
    private lateinit var snapshotReader: AttendanceSnapshotReader

    private val semester = Semester(
        id = "sem-1",
        name = "Autumn 2026",
        startDateEpochDay = startDay,
        endDateEpochDay = endDay,
        defaultTargetPercent = 75,
        excusedPolicy = ExcusedPolicy.EXCLUDE,
        isActive = true,
    )
    private val activeA = Subject(
        id = "sub-a",
        semesterId = "sem-1",
        name = "Data Structures",
        colorArgb = 0xFF111215,
        isArchived = false,
    )
    private val activeB = Subject(
        id = "sub-b",
        semesterId = "sem-1",
        name = "Algorithms",
        colorArgb = 0xFF3F4652,
        isArchived = false,
    )
    private val archived = Subject(
        id = "sub-arch",
        semesterId = "sem-1",
        name = "Old Elective",
        colorArgb = 0xFF64748B,
        isArchived = true,
    )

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

    @Test
    fun perSubjectAndOverallTotals_matchAcrossAllSurfaces_excludingOutOfSemesterAndArchivedRecords() = runTest {
        val subjects = listOf(activeA, activeB, archived)
        val baselines = listOf(
            SubjectBaseline(activeA.id, ComponentType.LECTURE, attendedUnits = 2, totalUnits = 3),
            SubjectBaseline(activeB.id, ComponentType.LECTURE, attendedUnits = 1, totalUnits = 2),
            SubjectBaseline(archived.id, ComponentType.LECTURE, attendedUnits = 10, totalUnits = 10),
        )
        val records = listOf(
            // Active A: in-bounds on startDay (P=1) and endDay (A=1) -> +1/+2 -> total 3/5
            rec("r-a-start", activeA.id, startDay, AttendanceStatus.PRESENT, 1),
            rec("r-a-end", activeA.id, endDay, AttendanceStatus.ABSENT, 1),
            // Active A: out-of-bounds before start and after end -> MUST be excluded everywhere
            rec("r-a-before", activeA.id, startDay - 1L, AttendanceStatus.ABSENT, 5),
            rec("r-a-after", activeA.id, endDay + 1L, AttendanceStatus.PRESENT, 4),
            // Active B: in-bounds midDay (P=2, A=1) -> +2/+3 -> total 3/5
            rec("r-b-mid-p", activeB.id, midDay, AttendanceStatus.PRESENT, 2),
            rec("r-b-mid-a", activeB.id, midDay + 1L, AttendanceStatus.ABSENT, 1),
            // Active B: out-of-bounds -> MUST be excluded everywhere
            rec("r-b-before", activeB.id, startDay - 3L, AttendanceStatus.PRESENT, 6),
            rec("r-b-after", activeB.id, endDay + 2L, AttendanceStatus.ABSENT, 7),
            // Archived: in-bounds -> MUST be excluded from overall
            rec("r-arch-in", archived.id, midDay, AttendanceStatus.ABSENT, 9),
        )

        // Expected active totals: A=(3, 5), B=(3, 5) -> overall=(6, 10) = 60%
        val overall = OverallSummaryUseCase.calculate(semester, subjects, baselines, records)
        val activeSummaries = listOf(activeA, activeB).map { subject ->
            AttendanceCalculator.calculateForSubject(subject, semester, baselines, records)
        }
        assertEquals(6L, overall.presentUnits)
        assertEquals(10L, overall.totalCountedUnits)
        assertEquals(overall.presentUnits, activeSummaries.sumOf { it.presentUnits })
        assertEquals(overall.totalCountedUnits, activeSummaries.sumOf { it.totalCountedUnits })

        // Trend cumulative final point must also match subject summary (no out-of-bounds drift)
        for ((subject, summary) in listOf(activeA, activeB).zip(activeSummaries)) {
            val trend = AttendanceTrendCalculator.buildForSubject(
                subject = subject,
                semester = semester,
                baselines = baselines,
                records = records,
                granularity = TrendGranularity.WEEKLY,
            )
            assertEquals(summary.presentUnits, trend.last().cumulativeSummary.presentUnits)
            assertEquals(summary.totalCountedUnits, trend.last().cumulativeSummary.totalCountedUnits)
        }

        // Seed Room and verify SubjectsViewModel, AnalyticsViewModel, TodayViewModel, and WidgetSnapshotLoader
        repository.upsertSemester(semester)
        repository.upsertSubject(activeA)
        repository.upsertSubject(activeB)
        repository.upsertSubject(archived)
        baselines.forEach { repository.upsertBaseline(it) }
        records.forEach { r ->
            repository.mark(
                subjectId = r.subjectId,
                componentType = r.componentType,
                slotId = null,
                dateEpochDay = r.dateEpochDay,
                status = r.status,
                unitsSnapshot = r.unitsSnapshot,
                recordId = r.id,
            )
        }

        val clockFlow = MutableStateFlow(midDay)
        val todayClock = object : TodayClock {
            override val todayEpochDay: StateFlow<Long> = clockFlow
            override fun refresh() = Unit
        }
        val subjectsVm = SubjectsViewModel(repository)
        val analyticsVm = AnalyticsViewModel(repository, todayClock)
        val todayVm = TodayViewModel(repository, todayClock)

        val j1 = backgroundScope.launch(testDispatcher) { subjectsVm.uiState.collect {} }
        val j2 = backgroundScope.launch(testDispatcher) { analyticsVm.uiState.collect {} }
        val j3 = backgroundScope.launch(testDispatcher) { todayVm.uiState.collect {} }

        val subjectsState = subjectsVm.uiState.first { !it.isLoading && it.activeSubjects.size == 2 }
        val analyticsState = analyticsVm.uiState.first { !it.isLoading && it.subjects.size == 2 }
        val todayState = todayVm.uiState.first { !it.isLoading && it.subjects.size == 2 }
        val widgetSnapshot = WidgetSnapshotLoader(
            snapshotReader = snapshotReader,
            clock = object : EpochClock {
                override fun nowMillis(): Long =
                    LocalDate.ofEpochDay(midDay).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            },
        ).load(zoneId = zone)

        assertEquals(overall.presentUnits, subjectsState.activeSubjects.sumOf { it.summary.presentUnits })
        assertEquals(overall.totalCountedUnits, subjectsState.activeSubjects.sumOf { it.summary.totalCountedUnits })

        assertEquals(overall.presentUnits, analyticsState.overallSummary.presentUnits)
        assertEquals(overall.totalCountedUnits, analyticsState.overallSummary.totalCountedUnits)
        assertEquals(overall.presentUnits, analyticsState.subjects.sumOf { it.summary.presentUnits })
        assertEquals(overall.totalCountedUnits, analyticsState.subjects.sumOf { it.summary.totalCountedUnits })

        assertEquals(overall.presentUnits, todayState.overallSummary.presentUnits)
        assertEquals(overall.totalCountedUnits, todayState.overallSummary.totalCountedUnits)
        assertEquals(PercentFormatter.format(overall.percentageHundredths), widgetSnapshot.percentageText)

        j1.cancel()
        j2.cancel()
        j3.cancel()
    }

    private fun rec(
        id: String,
        subjectId: String,
        epochDay: Long,
        status: AttendanceStatus,
        units: Int,
    ) = AttendanceRecord(
        id = id,
        subjectId = subjectId,
        componentType = ComponentType.LECTURE,
        slotId = null,
        dateEpochDay = epochDay,
        status = status,
        unitsSnapshot = units,
    )
}
