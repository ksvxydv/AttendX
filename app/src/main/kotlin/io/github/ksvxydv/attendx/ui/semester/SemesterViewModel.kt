package io.github.ksvxydv.attendx.ui.semester

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.attendx.data.repository.AttendanceRepository
import io.github.ksvxydv.attendx.data.repository.DateProvider
import io.github.ksvxydv.attendx.domain.model.ExcusedPolicy
import io.github.ksvxydv.attendx.domain.model.Semester
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/** UI state for semester onboarding, switching, and configuration. */
data class SemesterUiState(
    val isLoading: Boolean = true,
    val semesters: List<Semester> = emptyList(),
    val activeSemester: Semester? = null,
    val todayEpochDay: Long = 0L,
)

/** ViewModel managing active semester selection, onboarding, and retroactive policy edits. */
@HiltViewModel
class SemesterViewModel @Inject constructor(
    private val repository: AttendanceRepository,
    dateProvider: DateProvider,
) : ViewModel() {

    private val todayEpochDay: Long = dateProvider.todayEpochDay()

    val uiState: StateFlow<SemesterUiState> = combine(
        repository.observeSemesters(),
        repository.observeActiveSemester(),
    ) { semesters, activeSemester ->
        SemesterUiState(
            isLoading = false,
            semesters = semesters,
            activeSemester = activeSemester,
            todayEpochDay = todayEpochDay,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SemesterUiState(isLoading = true, todayEpochDay = todayEpochDay),
    )

    fun saveSemester(
        existingId: String?,
        name: String,
        startDateEpochDay: Long,
        endDateEpochDay: Long,
        defaultTargetPercent: Int,
        excusedPolicy: ExcusedPolicy,
        makeActive: Boolean = true,
    ) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        if (endDateEpochDay < startDateEpochDay) return
        val clampedTarget = defaultTargetPercent.coerceIn(1, 100)

        viewModelScope.launch {
            val semester = Semester(
                id = existingId ?: UUID.randomUUID().toString(),
                name = trimmedName,
                startDateEpochDay = startDateEpochDay,
                endDateEpochDay = endDateEpochDay,
                defaultTargetPercent = clampedTarget,
                excusedPolicy = excusedPolicy,
                isActive = makeActive,
            )
            repository.upsertSemester(semester)
        }
    }

    fun switchActiveSemester(semesterId: String) {
        viewModelScope.launch {
            repository.setActiveSemester(semesterId)
        }
    }
}
