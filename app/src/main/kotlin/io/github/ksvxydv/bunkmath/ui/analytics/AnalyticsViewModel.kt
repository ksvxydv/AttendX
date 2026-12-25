package io.github.ksvxydv.bunkmath.ui.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import io.github.ksvxydv.bunkmath.domain.AttendanceCalculator
import io.github.ksvxydv.bunkmath.domain.AttendanceReportData
import io.github.ksvxydv.bunkmath.domain.AttendanceReportFormatter
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.AttendanceSummary
import io.github.ksvxydv.bunkmath.domain.AttendanceTrendCalculator
import io.github.ksvxydv.bunkmath.domain.AttendanceTrendPoint
import io.github.ksvxydv.bunkmath.domain.LeavePlanResult
import io.github.ksvxydv.bunkmath.domain.LeavePlanner
import io.github.ksvxydv.bunkmath.domain.OverallSummaryUseCase
import io.github.ksvxydv.bunkmath.domain.ProjectionEngine
import io.github.ksvxydv.bunkmath.domain.ProjectionSummary
import io.github.ksvxydv.bunkmath.domain.TrendGranularity
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Per-subject analytics bundle combining current standing, trend points, and semester-end projection. */
data class SubjectAnalyticsUiState(
    val subject: Subject,
    val effectiveTargetPercent: Int,
    val summary: AttendanceSummary,
    val projection: ProjectionSummary,
    val trendPoints: List<AttendanceTrendPoint>,
    val loggedRecordCount: Int,
)

/** Full UI state for [AnalyticsScreen]. */
data class AnalyticsUiState(
    val isLoading: Boolean = true,
    val activeSemester: Semester? = null,
    val todayEpochDay: Long = 0L,
    val granularity: TrendGranularity = TrendGranularity.WEEKLY,
    val overallSummary: AttendanceSummary = AttendanceSummary(
        presentUnits = 0L,
        absentUnits = 0L,
        totalCountedUnits = 0L,
        excusedUnits = 0L,
        cancelledUnits = 0L,
        targetPercent = 75,
        percentageHundredths = null,
        percentage = null,
        standing = AttendanceStanding.NoClasses,
    ),
    val subjects: List<SubjectAnalyticsUiState> = emptyList(),
    val selectedSubjectId: String? = null,
    val leaveFromEpochDay: Long = 0L,
    val leaveToEpochDay: Long = 0L,
    val leavePlan: LeavePlanResult? = null,
) {
    val selectedSubject: SubjectAnalyticsUiState?
        get() = subjects.firstOrNull { it.subject.id == selectedSubjectId } ?: subjects.firstOrNull()
}

/**
 * ViewModel backing [AnalyticsScreen].
 *
 * Delegates all attendance, trend, and projection calculations directly to
 * [AttendanceCalculator], [AttendanceTrendCalculator], and [ProjectionEngine]
 * (which internally uses [io.github.ksvxydv.bunkmath.domain.TimetableExpander]).
 */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel @Inject constructor(
    private val repository: AttendanceRepository,
    private val todayClock: TodayClock,
) : ViewModel() {

    private val selectedSubjectIdFlow = MutableStateFlow<String?>(null)
    private val granularityFlow = MutableStateFlow(TrendGranularity.WEEKLY)
    private val leaveRangeFlow = MutableStateFlow<Pair<Long, Long>?>(null)

    val uiState: StateFlow<AnalyticsUiState> = todayClock.todayEpochDay
        .flatMapLatest { todayEpochDay ->
            combine(
                repository.observeActiveSemester(),
                granularityFlow,
                leaveRangeFlow,
            ) { semester, granularity, customRange -> Triple(semester, granularity, customRange) }
                .flatMapLatest { (semester, granularity, customRange) ->
                    if (semester == null) {
                        flowOf(
                            AnalyticsUiState(
                                isLoading = false,
                                activeSemester = null,
                                todayEpochDay = todayEpochDay,
                                granularity = granularity,
                            ),
                        )
                    } else {
                        combine(
                            repository.observeSubjects(semester.id),
                            repository.observeBaselines(semester.id),
                            repository.observeActiveSlots(semester.id),
                            repository.observeRecordsBySemester(semester.id),
                            repository.observeHolidays(semester.id),
                        ) { subjects, baselines, slots, records, holidays ->
                            val activeSubjects = subjects.filter { !it.isArchived }
                            val projectionFromDay = maxOf(todayEpochDay, semester.startDateEpochDay)
                            val defaultFrom = projectionFromDay.coerceAtMost(semester.endDateEpochDay)
                            val defaultTo = (defaultFrom + 6L).coerceAtMost(semester.endDateEpochDay)
                            val (leaveFrom, leaveTo) = customRange ?: (defaultFrom to defaultTo)

                            val overallSummary = OverallSummaryUseCase.calculate(
                                semester = semester,
                                subjects = subjects,
                                baselines = baselines,
                                records = records,
                            )

                            val leavePlan = LeavePlanner.plan(
                                semester = semester,
                                subjects = subjects,
                                baselines = baselines,
                                records = records,
                                slots = slots,
                                holidays = holidays,
                                fromEpochDay = leaveFrom,
                                toEpochDay = leaveTo,
                            )

                            val subjectItems = activeSubjects.map { subject ->
                                val summary = AttendanceCalculator.calculateForSubject(
                                    subject = subject,
                                    semester = semester,
                                    baselines = baselines,
                                    records = records,
                                )
                                val projection = ProjectionEngine.projectForSubject(
                                    subject = subject,
                                    semester = semester,
                                    baselines = baselines,
                                    records = records,
                                    slots = slots,
                                    holidays = holidays,
                                    fromEpochDay = projectionFromDay,
                                )
                                val trendPoints = AttendanceTrendCalculator.buildForSubject(
                                    subject = subject,
                                    semester = semester,
                                    baselines = baselines,
                                    records = records,
                                    granularity = granularity,
                                )
                                SubjectAnalyticsUiState(
                                    subject = subject,
                                    effectiveTargetPercent = subject.effectiveTargetPercent(semester),
                                    summary = summary,
                                    projection = projection,
                                    trendPoints = trendPoints,
                                    loggedRecordCount = records.count { it.subjectId == subject.id },
                                )
                            }

                            AnalyticsUiState(
                                isLoading = false,
                                activeSemester = semester,
                                todayEpochDay = todayEpochDay,
                                granularity = granularity,
                                overallSummary = overallSummary,
                                subjects = subjectItems,
                                leaveFromEpochDay = leaveFrom,
                                leaveToEpochDay = leaveTo,
                                leavePlan = leavePlan,
                            )
                        }
                    }
                }
        }
        .combine(selectedSubjectIdFlow) { state, requestedSubjectId ->
            val resolvedId = when {
                state.subjects.isEmpty() -> null
                requestedSubjectId != null && state.subjects.any { it.subject.id == requestedSubjectId } ->
                    requestedSubjectId
                else -> state.subjects.first().subject.id
            }
            state.copy(selectedSubjectId = resolvedId)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = AnalyticsUiState(isLoading = true, todayEpochDay = todayClock.todayEpochDay.value),
        )

    fun selectSubject(subjectId: String) {
        selectedSubjectIdFlow.value = subjectId
    }

    fun setGranularity(granularity: TrendGranularity) {
        granularityFlow.value = granularity
    }

    fun setLeaveDateRange(fromEpochDay: Long, toEpochDay: Long) {
        val normalizedTo = if (toEpochDay < fromEpochDay) fromEpochDay else toEpochDay
        leaveRangeFlow.value = fromEpochDay to normalizedTo
    }

    /** Builds a pure-Kotlin report snapshot for the currently active semester. */
    suspend fun buildReportData(): AttendanceReportData {
        val semester = repository.getActiveSemester()
        val subjects = if (semester != null) repository.getSubjects(semester.id) else emptyList()
        val baselines = if (semester != null) repository.getBaselines(semester.id) else emptyList()
        val records = if (semester != null) repository.getRecordsBySemester(semester.id) else emptyList()
        return AttendanceReportFormatter.format(
            semester = semester,
            subjects = subjects,
            baselines = baselines,
            records = records,
            generatedEpochDay = todayClock.todayEpochDay.value,
        )
    }
}
