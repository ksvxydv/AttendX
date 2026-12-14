package io.github.ksvxydv.attendx.ui.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.attendx.data.repository.AttendanceRepository
import io.github.ksvxydv.attendx.data.repository.DateProvider
import io.github.ksvxydv.attendx.domain.AttendanceCalculator
import io.github.ksvxydv.attendx.domain.AttendanceStanding
import io.github.ksvxydv.attendx.domain.AttendanceSummary
import io.github.ksvxydv.attendx.domain.AttendanceTrendCalculator
import io.github.ksvxydv.attendx.domain.AttendanceTrendPoint
import io.github.ksvxydv.attendx.domain.ProjectionEngine
import io.github.ksvxydv.attendx.domain.ProjectionSummary
import io.github.ksvxydv.attendx.domain.TrendGranularity
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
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
) {
    val selectedSubject: SubjectAnalyticsUiState?
        get() = subjects.firstOrNull { it.subject.id == selectedSubjectId } ?: subjects.firstOrNull()
}

/**
 * ViewModel backing [AnalyticsScreen].
 *
 * Delegates all attendance, trend, and projection calculations directly to
 * [AttendanceCalculator], [AttendanceTrendCalculator], and [ProjectionEngine]
 * (which internally uses [io.github.ksvxydv.attendx.domain.TimetableExpander]).
 */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModel @Inject constructor(
    private val repository: AttendanceRepository,
    dateProvider: DateProvider,
) : ViewModel() {

    private val todayEpochDay: Long = dateProvider.todayEpochDay()
    private val selectedSubjectIdFlow = MutableStateFlow<String?>(null)
    private val granularityFlow = MutableStateFlow(TrendGranularity.WEEKLY)

    val uiState: StateFlow<AnalyticsUiState> = combine(
        repository.observeActiveSemester(),
        granularityFlow,
    ) { semester, granularity -> semester to granularity }
        .flatMapLatest { (semester, granularity) ->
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

                    val overallSummary = AttendanceCalculator.calculate(
                        baselines = baselines,
                        records = records,
                        excusedPolicy = semester.excusedPolicy,
                        targetPercent = semester.defaultTargetPercent,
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
                    )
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
            initialValue = AnalyticsUiState(isLoading = true, todayEpochDay = todayEpochDay),
        )

    fun selectSubject(subjectId: String) {
        selectedSubjectIdFlow.value = subjectId
    }

    fun setGranularity(granularity: TrendGranularity) {
        granularityFlow.value = granularity
    }
}
