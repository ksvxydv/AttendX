package io.github.ksvxydv.attendx.ui.timetable

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.attendx.data.repository.AttendanceRepository
import io.github.ksvxydv.attendx.data.repository.DateProvider
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Semester
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/** Slot paired with its owning [Subject] for display in [TimetableScreen]. */
data class TimetableSlotItem(
    val slot: TimetableSlot,
    val subject: Subject,
)

/** Full UI state for the weekly Timetable editor. */
data class TimetableUiState(
    val isLoading: Boolean = true,
    val activeSemester: Semester? = null,
    val subjects: List<Subject> = emptyList(),
    val selectedDayOfWeek: Int = 1,
    val slotsByDay: Map<Int, List<TimetableSlotItem>> = emptyMap(),
    val todayEpochDay: Long = 0L,
) {
    val selectedDaySlots: List<TimetableSlotItem>
        get() = slotsByDay[selectedDayOfWeek].orEmpty()
}

/**
 * ViewModel for the weekly Timetable editor.
 *
 * Editing an existing slot uses [AttendanceRepository.replaceSlot] and removing uses
 * [AttendanceRepository.closeSlot] so historical attendance records remain preserved.
 */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class TimetableViewModel @Inject constructor(
    private val repository: AttendanceRepository,
    dateProvider: DateProvider,
) : ViewModel() {

    private val todayEpochDay: Long = dateProvider.todayEpochDay()
    private val selectedDayFlow = MutableStateFlow(
        LocalDate.ofEpochDay(todayEpochDay).dayOfWeek.value,
    )

    val uiState: StateFlow<TimetableUiState> = combine(
        repository.observeActiveSemester().flatMapLatest { semester ->
            if (semester == null) {
                flowOf(
                    TimetableUiState(
                        isLoading = false,
                        activeSemester = null,
                        todayEpochDay = todayEpochDay,
                    ),
                )
            } else {
                combine(
                    repository.observeSubjects(semester.id),
                    repository.observeActiveSlots(semester.id),
                ) { subjects, slots ->
                    val activeSubjects = subjects.filter { !it.isArchived }
                    val subjectMap = activeSubjects.associateBy { it.id }
                    val currentSlots = slots.filter { slot ->
                        slot.effectiveToEpochDay == null || slot.effectiveToEpochDay >= todayEpochDay
                    }
                    val grouped = currentSlots
                        .mapNotNull { slot ->
                            val subject = subjectMap[slot.subjectId] ?: return@mapNotNull null
                            TimetableSlotItem(slot = slot, subject = subject)
                        }
                        .sortedWith(
                            compareBy<TimetableSlotItem>(
                                { it.slot.startTimeMinutes },
                                { it.slot.endTimeMinutes },
                                { it.subject.name },
                            ),
                        )
                        .groupBy { it.slot.dayOfWeek }

                    TimetableUiState(
                        isLoading = false,
                        activeSemester = semester,
                        subjects = activeSubjects,
                        slotsByDay = grouped,
                        todayEpochDay = todayEpochDay,
                    )
                }
            }
        },
        selectedDayFlow,
    ) { state, selectedDay ->
        state.copy(selectedDayOfWeek = selectedDay)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TimetableUiState(
            isLoading = true,
            selectedDayOfWeek = selectedDayFlow.value,
            todayEpochDay = todayEpochDay,
        ),
    )

    fun selectDayOfWeek(dayOfWeek: Int) {
        if (dayOfWeek in 1..7) {
            selectedDayFlow.value = dayOfWeek
        }
    }

    fun addSlot(
        subjectId: String,
        componentType: ComponentType,
        units: Int,
        dayOfWeek: Int,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        roomNumber: String?,
        effectiveFromEpochDay: Long,
    ) {
        if (units < 1 || dayOfWeek !in 1..7 || endTimeMinutes <= startTimeMinutes) return

        viewModelScope.launch {
            val slot = TimetableSlot(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = componentType,
                units = units,
                dayOfWeek = dayOfWeek,
                startTimeMinutes = startTimeMinutes,
                endTimeMinutes = endTimeMinutes,
                roomNumber = roomNumber?.trim()?.ifEmpty { null },
                effectiveFromEpochDay = effectiveFromEpochDay,
            )
            repository.upsertSlot(slot)
        }
    }

    fun editSlot(
        oldSlot: TimetableSlot,
        subjectId: String,
        componentType: ComponentType,
        units: Int,
        dayOfWeek: Int,
        startTimeMinutes: Int,
        endTimeMinutes: Int,
        roomNumber: String?,
    ) {
        if (units < 1 || dayOfWeek !in 1..7 || endTimeMinutes <= startTimeMinutes) return

        val effectiveFrom = maxOf(todayEpochDay, oldSlot.effectiveFromEpochDay)
        viewModelScope.launch {
            val replacement = TimetableSlot(
                id = UUID.randomUUID().toString(),
                subjectId = subjectId,
                componentType = componentType,
                units = units,
                dayOfWeek = dayOfWeek,
                startTimeMinutes = startTimeMinutes,
                endTimeMinutes = endTimeMinutes,
                roomNumber = roomNumber?.trim()?.ifEmpty { null },
                effectiveFromEpochDay = effectiveFrom,
            )
            repository.replaceSlot(oldSlotId = oldSlot.id, newSlot = replacement)
        }
    }

    fun deleteSlot(slot: TimetableSlot) {
        val closeEpochDay = if (todayEpochDay > slot.effectiveFromEpochDay) {
            todayEpochDay - 1L
        } else {
            slot.effectiveFromEpochDay - 1L
        }
        viewModelScope.launch {
            repository.closeSlot(slotId = slot.id, effectiveToEpochDay = closeEpochDay)
        }
    }
}
