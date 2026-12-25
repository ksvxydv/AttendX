package io.github.ksvxydv.bunkmath.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.data.repository.CancelledDaySnapshot
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import io.github.ksvxydv.bunkmath.domain.AttendanceCalculator
import io.github.ksvxydv.bunkmath.domain.AttendanceStanding
import io.github.ksvxydv.bunkmath.domain.AttendanceSummary
import io.github.ksvxydv.bunkmath.domain.OverallSummaryUseCase
import io.github.ksvxydv.bunkmath.domain.TimetableExpander
import io.github.ksvxydv.bunkmath.domain.model.AttendanceRecord
import io.github.ksvxydv.bunkmath.domain.model.AttendanceStatus
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Holiday
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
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

/** Snackbar Undo payload emitted after bulk-marking unmarked classes in a day group. */
data class BulkCatchUpUndoEvent(
    val message: String,
    val snapshot: CancelledDaySnapshot,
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
    private val todayClock: TodayClock,
) : ViewModel() {

    private sealed interface OptimisticRecordMutation {
        val opId: String

        data class Upsert(
            override val opId: String,
            val record: AttendanceRecord,
        ) : OptimisticRecordMutation

        data class RemoveSlot(
            override val opId: String,
            val slotId: String,
            val epochDay: Long,
        ) : OptimisticRecordMutation

        data class RemoveById(
            override val opId: String,
            val recordId: String,
        ) : OptimisticRecordMutation
    }

    private val optimisticMutations = MutableStateFlow<Map<String, OptimisticRecordMutation>>(emptyMap())
    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()
    private val _undoEvents = MutableSharedFlow<BulkCatchUpUndoEvent>(extraBufferCapacity = 4)
    val undoEvents: SharedFlow<BulkCatchUpUndoEvent> = _undoEvents.asSharedFlow()

    val uiState: StateFlow<TodayUiState> = todayClock.todayEpochDay
        .flatMapLatest { todayEpochDay ->
            repository.observeActiveSemester()
                .flatMapLatest { semester ->
                    if (semester == null) {
                        flowOf(TodayUiState(isLoading = false, todayEpochDay = todayEpochDay))
                    } else {
                        val baseFlow = combine(
                            repository.observeSubjects(semester.id),
                            repository.observeBaselines(semester.id),
                            repository.observeActiveSlots(semester.id),
                            repository.observeRecordsBySemester(semester.id),
                            repository.observeHolidays(semester.id),
                        ) { subjects, baselines, slots, records, holidays ->
                            SemesterSnapshot(subjects, baselines, slots, records, holidays)
                        }

                        combine(baseFlow, optimisticMutations) { snapshot, pending ->
                            val subjects = snapshot.subjects
                            val baselines = snapshot.baselines
                            val slots = snapshot.slots
                            val holidays = snapshot.holidays
                            val records = applyOptimisticMutations(snapshot.records, pending.values)
                            val activeSubjects = subjects.filter { !it.isArchived }
                            val allSubjectMap = subjects.associateBy { it.id }

                            val overallSummary = OverallSummaryUseCase.calculate(
                                semester = semester,
                                subjects = subjects,
                                baselines = baselines,
                                records = records,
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

                            val inSemesterToday = semester.containsEpochDay(todayEpochDay)
                            val todayOccurrences = if (inSemesterToday && todayHoliday == null) {
                                TimetableExpander.expand(
                                    slots = slots,
                                    holidays = holidays,
                                    fromEpochDay = todayEpochDay,
                                    toEpochDay = todayEpochDay,
                                )
                            } else {
                                emptyList()
                            }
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

                            val scheduledSlotIds = todayOccurrences.mapTo(HashSet(todayOccurrences.size)) { it.slot.id }
                            val todayExtraItems = records
                                .filter {
                                    it.dateEpochDay == todayEpochDay &&
                                        (it.slotId == null || it.slotId !in scheduledSlotIds)
                                }
                                .mapNotNull { record ->
                                    val subject = allSubjectMap[record.subjectId]
                                        ?.takeIf { !it.isArchived }
                                        ?: return@mapNotNull null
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
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = TodayUiState(isLoading = true, todayEpochDay = todayClock.todayEpochDay.value),
        )

    fun markSlot(slot: TimetableSlot, epochDay: Long, status: AttendanceStatus) {
        val targetKey = "slot:${slot.id}:$epochDay"
        val opId = UUID.randomUUID().toString()
        val optimisticRecord = AttendanceRecord(
            id = "optimistic_${slot.id}_$epochDay",
            subjectId = slot.subjectId,
            componentType = slot.componentType,
            slotId = slot.id,
            dateEpochDay = epochDay,
            status = status,
            unitsSnapshot = slot.units,
        )
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticRecordMutation.Upsert(opId, optimisticRecord))
        }
        viewModelScope.launch {
            try {
                repository.mark(
                    subjectId = slot.subjectId,
                    componentType = slot.componentType,
                    slotId = slot.id,
                    dateEpochDay = epochDay,
                    status = status,
                    unitsSnapshot = slot.units,
                )
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't save attendance. Reverted.")
            } finally {
                clearOptimisticIfMatching(targetKey, opId)
            }
        }
    }

    /**
     * Bulk-marks only unmarked scheduled slots on [epochDay] with [status], preserving all
     * existing explicit marks and emitting an Undo event for the exact batch.
     */
    fun markDayGroupStatus(epochDay: Long, status: AttendanceStatus) {
        val semesterId = uiState.value.activeSemester?.id ?: return
        viewModelScope.launch {
            try {
                val snapshot = repository.markDayStatusWithSnapshot(
                    semesterId = semesterId,
                    dateEpochDay = epochDay,
                    status = status,
                    overwriteExisting = false,
                )
                if (snapshot.updatedCount > 0) {
                    val statusLabel = when (status) {
                        AttendanceStatus.PRESENT -> "Present"
                        AttendanceStatus.ABSENT -> "Absent"
                        AttendanceStatus.CANCELLED -> "Cancelled"
                        AttendanceStatus.EXCUSED -> "Excused"
                    }
                    val count = snapshot.updatedCount
                    _undoEvents.tryEmit(
                        BulkCatchUpUndoEvent(
                            message = "Marked $count ${if (count == 1) "class" else "classes"} $statusLabel",
                            snapshot = snapshot,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't mark day group. Try again.")
            }
        }
    }

    /** Atomically reverts a previously applied bulk catch-up batch. */
    fun undoBulkCatchUp(snapshot: CancelledDaySnapshot) {
        viewModelScope.launch {
            try {
                repository.restoreDaySnapshot(snapshot)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't undo bulk catch-up.")
            }
        }
    }

    fun unmarkSlot(slotId: String, epochDay: Long) {
        val targetKey = "slot:$slotId:$epochDay"
        val opId = UUID.randomUUID().toString()
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticRecordMutation.RemoveSlot(opId, slotId, epochDay))
        }
        viewModelScope.launch {
            try {
                repository.unmark(slotId = slotId, dateEpochDay = epochDay)
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't clear attendance. Reverted.")
            } finally {
                clearOptimisticIfMatching(targetKey, opId)
            }
        }
    }

    fun updateExtraClassStatus(record: AttendanceRecord, status: AttendanceStatus) {
        val targetKey = "extra:${record.id}"
        val opId = UUID.randomUUID().toString()
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticRecordMutation.Upsert(opId, record.copy(status = status)))
        }
        viewModelScope.launch {
            try {
                repository.mark(
                    subjectId = record.subjectId,
                    componentType = record.componentType,
                    slotId = record.slotId,
                    dateEpochDay = record.dateEpochDay,
                    status = status,
                    unitsSnapshot = record.unitsSnapshot,
                    note = record.note,
                    recordId = record.id,
                )
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't update extra class. Reverted.")
            } finally {
                clearOptimisticIfMatching(targetKey, opId)
            }
        }
    }

    fun deleteExtraClass(recordId: String) {
        val targetKey = "extra:$recordId"
        val opId = UUID.randomUUID().toString()
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticRecordMutation.RemoveById(opId, recordId))
        }
        viewModelScope.launch {
            try {
                repository.unmarkById(recordId)
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't delete extra class. Reverted.")
            } finally {
                clearOptimisticIfMatching(targetKey, opId)
            }
        }
    }

    fun addExtraClass(
        subjectId: String,
        componentType: ComponentType,
        units: Int,
        status: AttendanceStatus,
        note: String?,
    ) {
        val todayEpochDay = todayClock.todayEpochDay.value
        val recordId = UUID.randomUUID().toString()
        val targetKey = "extra:$recordId"
        val opId = UUID.randomUUID().toString()
        val optimisticRecord = AttendanceRecord(
            id = recordId,
            subjectId = subjectId,
            componentType = componentType,
            slotId = null,
            dateEpochDay = todayEpochDay,
            status = status,
            unitsSnapshot = units,
            note = note,
        )
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticRecordMutation.Upsert(opId, optimisticRecord))
        }
        viewModelScope.launch {
            try {
                repository.mark(
                    subjectId = subjectId,
                    componentType = componentType,
                    slotId = null,
                    dateEpochDay = todayEpochDay,
                    status = status,
                    unitsSnapshot = units,
                    note = note,
                    recordId = recordId,
                )
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't save extra class. Reverted.")
            } finally {
                clearOptimisticIfMatching(targetKey, opId)
            }
        }
    }

    private fun clearOptimisticIfMatching(targetKey: String, opId: String) {
        optimisticMutations.update { current ->
            if (current[targetKey]?.opId == opId) current - targetKey else current
        }
    }

    private fun applyOptimisticMutations(
        records: List<AttendanceRecord>,
        mutations: Collection<OptimisticRecordMutation>,
    ): List<AttendanceRecord> {
        if (mutations.isEmpty()) return records
        val mutable = records.toMutableList()
        mutations.forEach { mutation ->
            when (mutation) {
                is OptimisticRecordMutation.RemoveSlot -> {
                    mutable.removeAll { it.slotId == mutation.slotId && it.dateEpochDay == mutation.epochDay }
                }
                is OptimisticRecordMutation.RemoveById -> {
                    mutable.removeAll { it.id == mutation.recordId }
                }
                is OptimisticRecordMutation.Upsert -> {
                    val rec = mutation.record
                    if (rec.slotId != null) {
                        mutable.removeAll { it.slotId == rec.slotId && it.dateEpochDay == rec.dateEpochDay }
                    } else {
                        mutable.removeAll { it.id == rec.id }
                    }
                    mutable.add(rec)
                }
            }
        }
        return mutable
    }

    private data class SemesterSnapshot(
        val subjects: List<Subject>,
        val baselines: List<io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline>,
        val slots: List<TimetableSlot>,
        val records: List<AttendanceRecord>,
        val holidays: List<Holiday>,
    )
}
