package io.github.ksvxydv.bunkmath.ui.subjects

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository
import io.github.ksvxydv.bunkmath.domain.AttendanceCalculator
import io.github.ksvxydv.bunkmath.domain.AttendanceSummary
import io.github.ksvxydv.bunkmath.domain.MeetingUrlParser
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Semester
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.SubjectBaseline
import io.github.ksvxydv.bunkmath.ui.components.SubjectColorPalette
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

/** Pre-computed subject row state for [SubjectsScreen]. */
data class SubjectListItemUiState(
    val subject: Subject,
    val summary: AttendanceSummary,
    val effectiveTargetPercent: Int,
    val hasCustomTarget: Boolean,
    val baselines: List<SubjectBaseline>,
)

/** Full UI state for the Subjects tab. */
data class SubjectsUiState(
    val isLoading: Boolean = true,
    val activeSemester: Semester? = null,
    val activeSubjects: List<SubjectListItemUiState> = emptyList(),
    val archivedSubjects: List<SubjectListItemUiState> = emptyList(),
    val showArchived: Boolean = false,
)

/** ViewModel for the Subjects list screen backed by [AttendanceRepository] and [AttendanceCalculator]. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class SubjectsViewModel @Inject constructor(
    private val repository: AttendanceRepository,
) : ViewModel() {

    private val showArchivedFlow = MutableStateFlow(false)
    private val optimisticArchiveOverrides = MutableStateFlow<Map<String, Pair<String, Boolean>>>(emptyMap())
    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    val uiState: StateFlow<SubjectsUiState> = combine(
        repository.observeActiveSemester().flatMapLatest { semester ->
            if (semester == null) {
                flowOf(SubjectsUiState(isLoading = false, activeSemester = null))
            } else {
                combine(
                    repository.observeSubjects(semester.id),
                    repository.observeBaselines(semester.id),
                    repository.observeRecordsBySemester(semester.id),
                    optimisticArchiveOverrides,
                ) { rawSubjects, baselines, records, archiveOverrides ->
                    val subjects = if (archiveOverrides.isEmpty()) {
                        rawSubjects
                    } else {
                        rawSubjects.map { subject ->
                            archiveOverrides[subject.id]?.let { (_, archived) ->
                                subject.copy(isArchived = archived)
                            } ?: subject
                        }
                    }
                    val items = subjects.map { subject ->
                        val subjectBaselines = baselines.filter { it.subjectId == subject.id }
                        val summary = AttendanceCalculator.calculateForSubject(
                            subject = subject,
                            semester = semester,
                            baselines = subjectBaselines,
                            records = records,
                        )
                        SubjectListItemUiState(
                            subject = subject,
                            summary = summary,
                            effectiveTargetPercent = subject.effectiveTargetPercent(semester),
                            hasCustomTarget = subject.targetPercentOverride != null,
                            baselines = subjectBaselines,
                        )
                    }
                    SubjectsUiState(
                        isLoading = false,
                        activeSemester = semester,
                        activeSubjects = items.filter { !it.subject.isArchived },
                        archivedSubjects = items.filter { it.subject.isArchived },
                    )
                }
            }
        },
        showArchivedFlow,
    ) { state, showArchived ->
        state.copy(showArchived = showArchived)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SubjectsUiState(isLoading = true),
    )

    fun setShowArchived(show: Boolean) {
        showArchivedFlow.value = show
    }

    fun setSubjectArchived(subjectId: String, archived: Boolean) {
        val opId = UUID.randomUUID().toString()
        optimisticArchiveOverrides.update { current ->
            current + (subjectId to (opId to archived))
        }
        viewModelScope.launch {
            try {
                repository.setSubjectArchived(subjectId, archived)
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit(
                    if (archived) "Couldn't archive subject. Reverted." else "Couldn't unarchive subject. Reverted.",
                )
            } finally {
                optimisticArchiveOverrides.update { current ->
                    if (current[subjectId]?.first == opId) current - subjectId else current
                }
            }
        }
    }
}

/** UI state for adding or editing a single subject and its per-component baselines. */
data class SubjectEditorUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val activeSemester: Semester? = null,
    val existingSubject: Subject? = null,
    val existingBaselines: Map<ComponentType, SubjectBaseline> = emptyMap(),
    val defaultColorArgb: Long = SubjectColorPalette.first(),
)

/** ViewModel for adding or editing a subject, its target override, and mid-semester baselines. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class SubjectEditorViewModel @Inject constructor(
    private val repository: AttendanceRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val subjectIdArg: String? = savedStateHandle.get<String>("subjectId")
        ?.takeIf { it.isNotBlank() }

    private val isSavingFlow = MutableStateFlow(false)
    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    val uiState: StateFlow<SubjectEditorUiState> = combine(
        repository.observeActiveSemester()
            .flatMapLatest { semester ->
                if (semester == null) {
                    flowOf(SubjectEditorUiState(isLoading = false, activeSemester = null))
                } else {
                    combine(
                        repository.observeSubjects(semester.id),
                        repository.observeBaselines(semester.id),
                    ) { subjects, baselines ->
                        val subject = subjectIdArg?.let { id -> subjects.firstOrNull { it.id == id } }
                        val subjectBaselines = if (subject != null) {
                            baselines.filter { it.subjectId == subject.id }
                                .associateBy { it.componentType }
                        } else {
                            emptyMap()
                        }
                        val nextColor = SubjectColorPalette[subjects.size % SubjectColorPalette.size]
                        SubjectEditorUiState(
                            isLoading = false,
                            activeSemester = semester,
                            existingSubject = subject,
                            existingBaselines = subjectBaselines,
                            defaultColorArgb = subject?.colorArgb ?: nextColor,
                        )
                    }
                }
            },
        isSavingFlow,
    ) { state, isSaving ->
        state.copy(isSaving = isSaving)
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = SubjectEditorUiState(isLoading = true),
        )

    fun saveSubject(
        name: String,
        code: String?,
        instructorName: String?,
        meetingUrl: String?,
        colorArgb: Long,
        targetPercentOverride: Int?,
        baselines: Map<ComponentType, Pair<Int, Int>>,
        onSaved: () -> Unit,
        onError: (String) -> Unit = {},
    ) {
        val semester = uiState.value.activeSemester ?: return
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) return
        val rawMeetingUrl = meetingUrl?.trim().orEmpty()
        val normalizedMeetingUrl = if (rawMeetingUrl.isEmpty()) {
            null
        } else {
            MeetingUrlParser.parse(rawMeetingUrl) ?: run {
                _errorEvents.tryEmit(INVALID_MEETING_URL_ERROR)
                onError(INVALID_MEETING_URL_ERROR)
                return
            }
        }
        if (!isSavingFlow.compareAndSet(expect = false, update = true)) return

        val existing = uiState.value.existingSubject
        val existingBaselines = uiState.value.existingBaselines
        val subjectId = existing?.id ?: UUID.randomUUID().toString()

        val subject = Subject(
            id = subjectId,
            semesterId = semester.id,
            name = trimmedName,
            code = code?.trim()?.ifEmpty { null },
            colorArgb = colorArgb,
            targetPercentOverride = targetPercentOverride?.coerceIn(1, 100),
            instructorName = instructorName?.trim()?.ifEmpty { null },
            meetingUrl = normalizedMeetingUrl,
            isArchived = existing?.isArchived ?: false,
        )

        val baselineEntities = ComponentType.entries.mapNotNull { type ->
            val (attended, total) = baselines[type] ?: (0 to 0)
            val hadExisting = existingBaselines.containsKey(type)
            if (total > 0 || attended > 0 || hadExisting) {
                val safeAttended = attended.coerceAtLeast(0)
                val safeTotal = total.coerceAtLeast(safeAttended)
                SubjectBaseline(
                    subjectId = subjectId,
                    componentType = type,
                    attendedUnits = safeAttended,
                    totalUnits = safeTotal,
                )
            } else {
                null
            }
        }

        viewModelScope.launch {
            try {
                repository.saveSubjectWithBaselines(
                    subject = subject,
                    baselines = baselineEntities,
                )
                onSaved()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                val message = "Couldn't save subject. Please try again."
                _errorEvents.tryEmit(message)
                onError(message)
            } finally {
                isSavingFlow.value = false
            }
        }
    }

    fun toggleArchive(onDone: () -> Unit) {
        val existing = uiState.value.existingSubject ?: return
        if (!isSavingFlow.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                repository.setSubjectArchived(existing.id, !existing.isArchived)
                onDone()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't update subject archive state.")
            } finally {
                isSavingFlow.value = false
            }
        }
    }

    companion object {
        const val INVALID_MEETING_URL_ERROR = "Enter a valid http:// or https:// meeting link"
    }
}
