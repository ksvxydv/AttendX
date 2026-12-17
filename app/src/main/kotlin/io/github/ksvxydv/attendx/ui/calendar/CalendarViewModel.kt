package io.github.ksvxydv.attendx.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.attendx.data.repository.AttendanceRepository
import io.github.ksvxydv.attendx.data.repository.DateProvider
import io.github.ksvxydv.attendx.domain.TimetableExpander
import io.github.ksvxydv.attendx.domain.model.AttendanceRecord
import io.github.ksvxydv.attendx.domain.model.AttendanceStatus
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Holiday
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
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
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import javax.inject.Inject

/** Summary marker for a single calendar date cell in the month grid. */
enum class CalendarDayTone {
    NONE,
    HOLIDAY,
    ALL_ATTENDED,
    HAS_ABSENT,
    CANCELLED,
    UNMARKED,
}

/** Scheduled slot occurrence on the selected calendar date. */
data class CalendarScheduledItem(
    val slot: TimetableSlot,
    val subject: Subject,
    val record: AttendanceRecord?,
)

/** Extra class record on the selected calendar date. */
data class CalendarExtraItem(
    val record: AttendanceRecord,
    val subject: Subject,
)

/** Full UI state for the Calendar history and holiday management screen. */
data class CalendarUiState(
    val isLoading: Boolean = true,
    val todayEpochDay: Long = 0L,
    val activeSemester: Semester? = null,
    val activeSubjects: List<Subject> = emptyList(),
    val displayedMonth: YearMonth = YearMonth.now(),
    val selectedEpochDay: Long = 0L,
    val dayTones: Map<Long, CalendarDayTone> = emptyMap(),
    val selectedHoliday: Holiday? = null,
    val selectedScheduledItems: List<CalendarScheduledItem> = emptyList(),
    val selectedExtraItems: List<CalendarExtraItem> = emptyList(),
    val holidays: List<Holiday> = emptyList(),
) {
    val canMarkWholeDayCancelled: Boolean
        get() = selectedHoliday == null && selectedScheduledItems.isNotEmpty()
}

/** ViewModel for Calendar history editing, holiday ranges, and whole-day cancellation. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel @Inject constructor(
    private val repository: AttendanceRepository,
    dateProvider: DateProvider,
) : ViewModel() {

    private val todayEpochDay: Long = dateProvider.todayEpochDay()
    private val initialDate: LocalDate = LocalDate.ofEpochDay(todayEpochDay)
    private val displayedMonthFlow = MutableStateFlow(YearMonth.of(initialDate.year, initialDate.month))
    private val selectedEpochDayFlow = MutableStateFlow(todayEpochDay)

    private sealed interface OptimisticCalendarMutation {
        val opId: String

        data class UpsertRecord(
            override val opId: String,
            val record: AttendanceRecord,
        ) : OptimisticCalendarMutation

        data class RemoveSlot(
            override val opId: String,
            val slotId: String,
            val epochDay: Long,
        ) : OptimisticCalendarMutation

        data class RemoveById(
            override val opId: String,
            val recordId: String,
        ) : OptimisticCalendarMutation

        data class CancelDay(
            override val opId: String,
            val epochDay: Long,
        ) : OptimisticCalendarMutation

        data class DeleteHoliday(
            override val opId: String,
            val holidayId: String,
        ) : OptimisticCalendarMutation
    }

    private val optimisticMutations = MutableStateFlow<Map<String, OptimisticCalendarMutation>>(emptyMap())
    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    val uiState: StateFlow<CalendarUiState> = combine(
        repository.observeActiveSemester().flatMapLatest { semester ->
            if (semester == null) {
                flowOf(null)
            } else {
                combine(
                    repository.observeSubjects(semester.id),
                    repository.observeActiveSlots(semester.id),
                    repository.observeRecordsBySemester(semester.id),
                    repository.observeHolidays(semester.id),
                ) { subjects, slots, records, holidays ->
                    SemesterBundle(semester, subjects, slots, records, holidays)
                }
            }
        },
        displayedMonthFlow,
        selectedEpochDayFlow,
        optimisticMutations,
    ) { rawBundle, month, selectedDay, pending ->
        if (rawBundle == null) {
            CalendarUiState(
                isLoading = false,
                todayEpochDay = todayEpochDay,
                displayedMonth = month,
                selectedEpochDay = selectedDay,
            )
        } else {
            val bundle = applyOptimisticBundle(rawBundle, pending.values)
            val allSubjectMap = bundle.subjects.associateBy { it.id }
            val activeSubjects = bundle.subjects.filter { !it.isArchived }

            val monthStart = month.atDay(1).toEpochDay()
            val monthEnd = month.atEndOfMonth().toEpochDay()
            val monthOccurrences = TimetableExpander.expand(
                slots = bundle.slots,
                holidays = bundle.holidays,
                fromEpochDay = monthStart,
                toEpochDay = monthEnd,
            ).groupBy { it.epochDay }
            val recordsByDay = bundle.records.groupBy { it.dateEpochDay }

            val dayTones = HashMap<Long, CalendarDayTone>(month.lengthOfMonth())
            for (epochDay in monthStart..monthEnd) {
                val isHoliday = TimetableExpander.isHoliday(epochDay, bundle.holidays)
                if (isHoliday) {
                    dayTones[epochDay] = CalendarDayTone.HOLIDAY
                    continue
                }
                val dayRecords = recordsByDay[epochDay].orEmpty()
                val scheduledCount = monthOccurrences[epochDay]?.size ?: 0
                val recordedScheduledCount = dayRecords.count { it.slotId != null }
                val tone = when {
                    dayRecords.any { it.status == AttendanceStatus.ABSENT } ->
                        CalendarDayTone.HAS_ABSENT
                    dayRecords.any {
                        it.status == AttendanceStatus.PRESENT || it.status == AttendanceStatus.EXCUSED
                    } -> CalendarDayTone.ALL_ATTENDED
                    dayRecords.isNotEmpty() &&
                        dayRecords.all { it.status == AttendanceStatus.CANCELLED } &&
                        (scheduledCount == 0 || recordedScheduledCount >= scheduledCount) ->
                        CalendarDayTone.CANCELLED
                    scheduledCount > 0 -> CalendarDayTone.UNMARKED
                    else -> CalendarDayTone.NONE
                }
                dayTones[epochDay] = tone
            }

            val selectedHoliday = bundle.holidays.firstOrNull { it.contains(selectedDay) }
            val selectedDayRecords = recordsByDay[selectedDay].orEmpty()
            val selectedRecordBySlot = selectedDayRecords
                .filter { it.slotId != null }
                .associateBy { it.slotId!! }

            val selectedOccurrences = TimetableExpander.expand(
                slots = bundle.slots,
                holidays = bundle.holidays,
                fromEpochDay = selectedDay,
                toEpochDay = selectedDay,
            )
            val scheduledItems = selectedOccurrences.mapNotNull { occ ->
                val subject = allSubjectMap[occ.slot.subjectId] ?: return@mapNotNull null
                CalendarScheduledItem(
                    slot = occ.slot,
                    subject = subject,
                    record = selectedRecordBySlot[occ.slot.id],
                )
            }
            val extraItems = selectedDayRecords
                .filter { it.slotId == null }
                .mapNotNull { rec ->
                    val subject = allSubjectMap[rec.subjectId] ?: return@mapNotNull null
                    CalendarExtraItem(record = rec, subject = subject)
                }

            CalendarUiState(
                isLoading = false,
                todayEpochDay = todayEpochDay,
                activeSemester = bundle.semester,
                activeSubjects = activeSubjects,
                displayedMonth = month,
                selectedEpochDay = selectedDay,
                dayTones = dayTones,
                selectedHoliday = selectedHoliday,
                selectedScheduledItems = scheduledItems,
                selectedExtraItems = extraItems,
                holidays = bundle.holidays,
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CalendarUiState(
            isLoading = true,
            todayEpochDay = todayEpochDay,
            displayedMonth = displayedMonthFlow.value,
            selectedEpochDay = selectedEpochDayFlow.value,
        ),
    )

    fun selectDate(epochDay: Long) {
        selectedEpochDayFlow.value = epochDay
        val date = LocalDate.ofEpochDay(epochDay)
        val month = YearMonth.of(date.year, date.month)
        if (displayedMonthFlow.value != month) {
            displayedMonthFlow.value = month
        }
    }

    fun previousMonth() {
        displayedMonthFlow.value = displayedMonthFlow.value.minusMonths(1)
    }

    fun nextMonth() {
        displayedMonthFlow.value = displayedMonthFlow.value.plusMonths(1)
    }

    fun jumpToToday() {
        selectDate(todayEpochDay)
    }

    fun markSlot(slot: TimetableSlot, status: AttendanceStatus) {
        val day = selectedEpochDayFlow.value
        val targetKey = "slot:${slot.id}:$day"
        val opId = UUID.randomUUID().toString()
        val optimisticRecord = AttendanceRecord(
            id = "optimistic_${slot.id}_$day",
            subjectId = slot.subjectId,
            componentType = slot.componentType,
            slotId = slot.id,
            dateEpochDay = day,
            status = status,
            unitsSnapshot = slot.units,
        )
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticCalendarMutation.UpsertRecord(opId, optimisticRecord))
        }
        viewModelScope.launch {
            try {
                repository.mark(
                    subjectId = slot.subjectId,
                    componentType = slot.componentType,
                    slotId = slot.id,
                    dateEpochDay = day,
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

    fun unmarkSlot(slotId: String) {
        val day = selectedEpochDayFlow.value
        val targetKey = "slot:$slotId:$day"
        val opId = UUID.randomUUID().toString()
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticCalendarMutation.RemoveSlot(opId, slotId, day))
        }
        viewModelScope.launch {
            try {
                repository.unmark(slotId = slotId, dateEpochDay = day)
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
            current + (targetKey to OptimisticCalendarMutation.UpsertRecord(opId, record.copy(status = status)))
        }
        viewModelScope.launch {
            try {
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
            current + (targetKey to OptimisticCalendarMutation.RemoveById(opId, recordId))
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
        val day = selectedEpochDayFlow.value
        val recordId = UUID.randomUUID().toString()
        val targetKey = "extra:$recordId"
        val opId = UUID.randomUUID().toString()
        val optimisticRecord = AttendanceRecord(
            id = recordId,
            subjectId = subjectId,
            componentType = componentType,
            slotId = null,
            dateEpochDay = day,
            status = status,
            unitsSnapshot = units,
            note = note,
        )
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticCalendarMutation.UpsertRecord(opId, optimisticRecord))
        }
        viewModelScope.launch {
            try {
                repository.mark(
                    subjectId = subjectId,
                    componentType = componentType,
                    slotId = null,
                    dateEpochDay = day,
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

    fun markWholeDayCancelled() {
        val semesterId = uiState.value.activeSemester?.id ?: return
        val day = selectedEpochDayFlow.value
        val targetKey = "cancel_day:$day"
        val opId = UUID.randomUUID().toString()
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticCalendarMutation.CancelDay(opId, day))
        }
        viewModelScope.launch {
            try {
                repository.markDayCancelled(semesterId = semesterId, dateEpochDay = day)
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't cancel day. Reverted.")
            } finally {
                clearOptimisticIfMatching(targetKey, opId)
            }
        }
    }

    fun upsertHoliday(label: String, startDateEpochDay: Long, endDateEpochDay: Long) {
        val semesterId = uiState.value.activeSemester?.id ?: return
        val trimmed = label.trim()
        if (trimmed.isEmpty() || endDateEpochDay < startDateEpochDay) return

        viewModelScope.launch {
            try {
                repository.upsertHoliday(
                    Holiday(
                        id = UUID.randomUUID().toString(),
                        semesterId = semesterId,
                        startDateEpochDay = startDateEpochDay,
                        endDateEpochDay = endDateEpochDay,
                        label = trimmed,
                    ),
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't save holiday.")
            }
        }
    }

    fun deleteHoliday(holidayId: String) {
        val targetKey = "holiday:$holidayId"
        val opId = UUID.randomUUID().toString()
        optimisticMutations.update { current ->
            current + (targetKey to OptimisticCalendarMutation.DeleteHoliday(opId, holidayId))
        }
        viewModelScope.launch {
            try {
                repository.deleteHoliday(holidayId)
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't delete holiday. Reverted.")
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

    private fun applyOptimisticBundle(
        bundle: SemesterBundle,
        mutations: Collection<OptimisticCalendarMutation>,
    ): SemesterBundle {
        if (mutations.isEmpty()) return bundle
        val mutableRecords = bundle.records.toMutableList()
        val mutableHolidays = bundle.holidays.toMutableList()
        mutations.forEach { mutation ->
            when (mutation) {
                is OptimisticCalendarMutation.UpsertRecord -> {
                    val rec = mutation.record
                    if (rec.slotId != null) {
                        mutableRecords.removeAll { it.slotId == rec.slotId && it.dateEpochDay == rec.dateEpochDay }
                    } else {
                        mutableRecords.removeAll { it.id == rec.id }
                    }
                    mutableRecords.add(rec)
                }
                is OptimisticCalendarMutation.RemoveSlot -> {
                    mutableRecords.removeAll {
                        it.slotId == mutation.slotId && it.dateEpochDay == mutation.epochDay
                    }
                }
                is OptimisticCalendarMutation.RemoveById -> {
                    mutableRecords.removeAll { it.id == mutation.recordId }
                }
                is OptimisticCalendarMutation.CancelDay -> {
                    val occurrences = TimetableExpander.expand(
                        slots = bundle.slots,
                        holidays = mutableHolidays,
                        fromEpochDay = mutation.epochDay,
                        toEpochDay = mutation.epochDay,
                    )
                    occurrences.forEach { occ ->
                        mutableRecords.removeAll {
                            it.slotId == occ.slot.id && it.dateEpochDay == mutation.epochDay
                        }
                        mutableRecords.add(
                            AttendanceRecord(
                                id = "optimistic_cancel_${occ.slot.id}_${mutation.epochDay}",
                                subjectId = occ.slot.subjectId,
                                componentType = occ.slot.componentType,
                                slotId = occ.slot.id,
                                dateEpochDay = mutation.epochDay,
                                status = AttendanceStatus.CANCELLED,
                                unitsSnapshot = occ.slot.units,
                            ),
                        )
                    }
                }
                is OptimisticCalendarMutation.DeleteHoliday -> {
                    mutableHolidays.removeAll { it.id == mutation.holidayId }
                }
            }
        }
        return bundle.copy(records = mutableRecords, holidays = mutableHolidays)
    }

    private data class SemesterBundle(
        val semester: Semester,
        val subjects: List<Subject>,
        val slots: List<TimetableSlot>,
        val records: List<AttendanceRecord>,
        val holidays: List<Holiday>,
    )
}
