package io.github.ksvxydv.attendx.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.attendx.data.repository.AttendanceRepository
import io.github.ksvxydv.attendx.data.repository.DateProvider
import io.github.ksvxydv.attendx.domain.AttendanceCalculator
import io.github.ksvxydv.attendx.domain.AttendanceStanding
import io.github.ksvxydv.attendx.domain.AttendanceSummary
import io.github.ksvxydv.attendx.domain.TimetableExpander
import io.github.ksvxydv.attendx.domain.model.AttendanceRecord
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Holiday
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Scheduled slot occurrence for today paired with subject, existing record, and live subject standing. */
data class TodaySlotItem(
    val slot: TimetableSlot,
    val subject: Subject,
    val record: AttendanceRecord?,
    val subjectSummary: AttendanceSummary,
)

/** Unscheduled extra class logged today (`slotId == null`). */
data class TodayExtraClassItem(
    val record: AttendanceRecord,
    val subject: Subject,
    val subjectSummary: AttendanceSummary,
)

/** Unmarked past class occurrence shown in the catch-up banner and bottom sheet. */
data class UnmarkedPastOccurrenceItem(
    val epochDay: Long,
    val slot: TimetableSlot,
    val subject: Subject,
)

/** Full UI state for the Today Dashboard. */
data class TodayUiState(
    val isLoading: Boolean = true,
    val todayEpochDay: Long = 0L,
    val activeSemester: Semester? = null,
    val subjects: List<Subject> = emptyList(),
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
    val ringProgressFraction: Float = 0f,
    val todayHoliday: Holiday? = null,
    val todaySlots: List<TodaySlotItem> = emptyList(),
    val todayExtraClasses: List<TodayExtraClassItem> = emptyList(),
    val unmarkedPastItems: List<UnmarkedPastOccurrenceItem> = emptyList(),
)

/** ViewModel for the Today Dashboard backed by [AttendanceRepository], [AttendanceCalculator], and [TimetableExpander]. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModel @Inject constructor(
    private val repository: AttendanceRepository,
    dateProvider: DateProvider,
) : ViewModel() {

    private val todayEpochDay: Long = dateProvider.todayEpochDay()

    val uiState: StateFlow<TodayUiState> = repository.observeActiveSemester()
        .flatMapLatest { semester ->
            if (semester == null) {
                flowOf(TodayUiState(isLoading = false, todayEpochDay = todayEpochDay))
            } else {
                combine(
                    repository.observeSubjects(semester.id),
                    repository.observeBaselines(semester.id),
                    repository.observeActiveSlots(semester.id),
                    repository.observeRecordsBySemester(semester.id),
                    repository.observeHolidays(semester.id),
                ) { subjects, baselines, slots, records, holidays ->
                    val activeSubjects = subjects.filter { !it.isArchived }
                    val allSubjectMap = subjects.associateBy { it.id }

                    val overallSummary = AttendanceCalculator.calculate(
                        baselines = baselines,
                        records = records,
                        excusedPolicy = semester.excusedPolicy,
                        targetPercent = semester.defaultTargetPercent,
                    )
                    val ringProgress = (overallSummary.percentageHundredths ?: 0) / 10_000f

                    val subjectSummaries = subjects.associate { subject ->
                        subject.id to AttendanceCalculator.calculateForSubject(
                            subject = subject,
                            semester = semester,
                            baselines = baselines,
                            records = records,
                        )
                    }

                    val todayHoliday = holidays.firstOrNull { it.contains(todayEpochDay) }
                    val todayRecordBySlotId = records
                        .filter { it.dateEpochDay == todayEpochDay && it.slotId != null }
                        .associateBy { it.slotId!! }

                    val todayOccurrences = TimetableExpander.expand(
                        slots = slots,
                        holidays = holidays,
                        fromEpochDay = todayEpochDay,
                        toEpochDay = todayEpochDay,
                    )
                    val todaySlotItems = todayOccurrences.mapNotNull { occurrence ->
                        val subject = allSubjectMap[occurrence.slot.subjectId] ?: return@mapNotNull null
                        val summary = subjectSummaries[subject.id] ?: return@mapNotNull null
                        TodaySlotItem(
                            slot = occurrence.slot,
                            subject = subject,
                            record = todayRecordBySlotId[occurrence.slot.id],
                            subjectSummary = summary,
                        )
                    }

                    val todayExtraItems = records
                        .filter { it.dateEpochDay == todayEpochDay && it.slotId == null }
                        .mapNotNull { record ->
                            val subject = allSubjectMap[record.subjectId] ?: return@mapNotNull null
                            val summary = subjectSummaries[subject.id] ?: return@mapNotNull null
                            TodayExtraClassItem(
                                record = record,
                                subject = subject,
                                subjectSummary = summary,
                            )
                        }

                    val recordedSlotDays = HashSet<Pair<String, Long>>(records.size)
                    records.forEach { rec ->
                        val sId = rec.slotId ?: return@forEach
                        recordedSlotDays.add(sId to rec.dateEpochDay)
                    }

                    val catchUpEndDay = minOf(todayEpochDay - 1L, semester.endDateEpochDay)
                    val unmarkedPast = if (catchUpEndDay >= semester.startDateEpochDay) {
                        TimetableExpander.expand(
                            slots = slots,
                            holidays = holidays,
                            fromEpochDay = semester.startDateEpochDay,
                            toEpochDay = catchUpEndDay,
                        )
                            .filter { (it.slot.id to it.epochDay) !in recordedSlotDays }
                            .mapNotNull { occ ->
                                val subject = allSubjectMap[occ.slot.subjectId] ?: return@mapNotNull null
                                UnmarkedPastOccurrenceItem(
                                    epochDay = occ.epochDay,
                                    slot = occ.slot,
                                    subject = subject,
                                )
                            }
                            .sortedWith(
                                compareByDescending<UnmarkedPastOccurrenceItem> { it.epochDay }
                                    .thenBy { it.slot.startTimeMinutes },
                            )
                    } else {
                        emptyList()
                    }

                    TodayUiState(
                        isLoading = false,
                        todayEpochDay = todayEpochDay,
                        activeSemester = semester,
                        subjects = activeSubjects,
                        overallSummary = overallSummary,
                        ringProgressFraction = ringProgress.coerceIn(0f, 1f),
                        todayHoliday = todayHoliday,
                        todaySlots = todaySlotItems,
                        todayExtraClasses = todayExtraItems,
                        unmarkedPastItems = unmarkedPast,
                    )
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = TodayUiState(isLoading = true, todayEpochDay = todayEpochDay),
        )

    fun markSlot(slot: TimetableSlot, epochDay: Long, status: AttendanceStatus) {
        viewModelScope.launch {
            repository.mark(
                subjectId = slot.subjectId,
                componentType = slot.componentType,
                slotId = slot.id,
                dateEpochDay = epochDay,
                status = status,
                unitsSnapshot = slot.units,
            )
        }
    }

    fun unmarkSlot(slotId: String, epochDay: Long) {
        viewModelScope.launch {
            repository.unmark(slotId = slotId, dateEpochDay = epochDay)
        }
    }

    fun updateExtraClassStatus(record: AttendanceRecord, status: AttendanceStatus) {
        viewModelScope.launch {
            repository.mark(
                subjectId = record.subjectId,
                componentType = record.componentType,
                slotId = null,
                dateEpochDay = record.dateEpochDay,
                status = status,
                unitsSnapshot = record.unitsSnapshot,
                note = record.note,
                recordId = record.id,
            )
        }
    }

    fun deleteExtraClass(recordId: String) {
        viewModelScope.launch {
            repository.unmarkById(recordId)
        }
    }

    fun addExtraClass(
        subjectId: String,
        componentType: ComponentType,
        units: Int,
        status: AttendanceStatus,
        note: String?,
    ) {
        viewModelScope.launch {
            repository.mark(
                subjectId = subjectId,
                componentType = componentType,
                slotId = null,
                dateEpochDay = todayEpochDay,
                status = status,
                unitsSnapshot = units,
                note = note,
            )
        }
    }
}
