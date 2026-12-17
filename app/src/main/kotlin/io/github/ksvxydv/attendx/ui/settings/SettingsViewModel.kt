package io.github.ksvxydv.attendx.ui.settings

import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.attendx.BuildConfig
import io.github.ksvxydv.attendx.data.backup.BackupDocumentIO
import io.github.ksvxydv.attendx.data.backup.BackupManager
import io.github.ksvxydv.attendx.data.backup.BackupSummary
import io.github.ksvxydv.attendx.data.debug.DebugSampleDataSeeder
import io.github.ksvxydv.attendx.data.preferences.ReminderPreferences
import io.github.ksvxydv.attendx.data.preferences.SettingsPreferences
import io.github.ksvxydv.attendx.data.preferences.ThemeMode
import io.github.ksvxydv.attendx.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.attendx.platform.alarm.AlarmScheduler
import io.github.ksvxydv.attendx.platform.alarm.ScheduledAlarmInfo
import io.github.ksvxydv.attendx.platform.notification.NotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

/** Status message displayed after exporting or importing a JSON backup. */
data class BackupStatusMessage(
    val text: String,
    val isError: Boolean = false,
)

/** Validated backup awaiting user confirmation before replacing local data. */
data class PendingImportPreview(
    val rawJson: String,
    val summary: BackupSummary,
)

/** UI state for reminder, notification permission, exact-alarm, widget, and backup controls in Settings. */
data class SettingsUiState(
    val isLoaded: Boolean = false,
    val remindersEnabled: Boolean = true,
    val exactAlarmEnabled: Boolean = true,
    val notificationPromptShown: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val favoriteSubjectIds: Set<String> = emptySet(),
    val requiresNotificationRuntimePermission: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    val hasNotificationPermission: Boolean = true,
    val areNotificationsAllowed: Boolean = true,
    val supportsExactAlarmPermissionSetting: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    val canScheduleExactAlarms: Boolean = true,
    val nextAlarmText: String = "No upcoming class alarm",
    val isBackupBusy: Boolean = false,
    val isExportBusy: Boolean = false,
    val isImportBusy: Boolean = false,
    val backupStatus: BackupStatusMessage? = null,
    val pendingImport: PendingImportPreview? = null,
    val isSeeding: Boolean = false,
    val debugSeedStatus: String? = null,
)

/** ViewModel backing [SettingsScreen], SAF JSON backup export/import, and permission prompting. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsPreferences: SettingsPreferences,
    private val alarmScheduler: AlarmScheduler,
    private val notificationHelper: NotificationHelper,
    private val widgetSyncTrigger: WidgetSyncTrigger,
    private val backupManager: BackupManager,
    private val backupDocumentIO: BackupDocumentIO,
    private val debugSampleDataSeeder: DebugSampleDataSeeder,
) : ViewModel() {

    private data class SystemStatus(
        val hasNotificationPermission: Boolean = true,
        val areNotificationsAllowed: Boolean = true,
        val canScheduleExactAlarms: Boolean = true,
        val nextAlarm: ScheduledAlarmInfo? = null,
    )

    private data class BackupUiState(
        val isExportBusy: Boolean = false,
        val isImportBusy: Boolean = false,
        val status: BackupStatusMessage? = null,
        val pendingImport: PendingImportPreview? = null,
    ) {
        val isBusy: Boolean get() = isExportBusy || isImportBusy
    }

    private data class DebugSeedUiState(
        val isSeeding: Boolean = false,
        val status: String? = null,
    )

    private data class OptimisticPrefsOverlay(
        val remindersEnabled: Pair<String, Boolean>? = null,
        val exactAlarmEnabled: Pair<String, Boolean>? = null,
        val themeMode: Pair<String, ThemeMode>? = null,
        val favoriteToggles: Map<String, String> = emptyMap(),
    )

    private val systemStatus = MutableStateFlow(SystemStatus())
    private val backupUiState = MutableStateFlow(BackupUiState())
    private val debugSeedState = MutableStateFlow(DebugSeedUiState())
    private val optimisticPrefs = MutableStateFlow(OptimisticPrefsOverlay())
    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsPreferences.reminderPreferences,
        systemStatus,
        backupUiState,
        debugSeedState,
        optimisticPrefs,
    ) { prefs: ReminderPreferences, system: SystemStatus, backup: BackupUiState, seed: DebugSeedUiState, overlay: OptimisticPrefsOverlay ->
        val effectiveReminders = overlay.remindersEnabled?.second ?: prefs.remindersEnabled
        val effectiveExact = overlay.exactAlarmEnabled?.second ?: prefs.exactAlarmEnabled
        val effectiveTheme = overlay.themeMode?.second ?: prefs.themeMode
        val effectiveFavorites = if (overlay.favoriteToggles.isEmpty()) {
            prefs.favoriteSubjectIds
        } else {
            overlay.favoriteToggles.keys.fold(prefs.favoriteSubjectIds) { acc, id ->
                if (id in acc) acc - id else acc + id
            }
        }
        SettingsUiState(
            isLoaded = true,
            remindersEnabled = effectiveReminders,
            exactAlarmEnabled = effectiveExact,
            notificationPromptShown = prefs.notificationPromptShown,
            themeMode = effectiveTheme,
            favoriteSubjectIds = effectiveFavorites,
            hasNotificationPermission = system.hasNotificationPermission,
            areNotificationsAllowed = system.areNotificationsAllowed,
            canScheduleExactAlarms = system.canScheduleExactAlarms,
            nextAlarmText = formatNextAlarm(effectiveReminders, system.nextAlarm),
            isBackupBusy = backup.isBusy,
            isExportBusy = backup.isExportBusy,
            isImportBusy = backup.isImportBusy,
            backupStatus = backup.status,
            pendingImport = backup.pendingImport,
            isSeeding = seed.isSeeding,
            debugSeedStatus = seed.status,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(),
    )

    init {
        refreshSystemStatus(reschedule = false)
    }

    fun refreshSystemStatus(reschedule: Boolean = true) {
        viewModelScope.launch {
            val next = if (reschedule) {
                alarmScheduler.scheduleNextAlarm()
            } else {
                alarmScheduler.peekNextAlarm()
            }
            systemStatus.value = SystemStatus(
                hasNotificationPermission = notificationHelper.hasNotificationPermission(),
                areNotificationsAllowed = notificationHelper.areNotificationsAllowed(),
                canScheduleExactAlarms = alarmScheduler.canScheduleExactAlarms(),
                nextAlarm = next,
            )
        }
    }

    fun setRemindersEnabled(enabled: Boolean) {
        val opId = UUID.randomUUID().toString()
        optimisticPrefs.update { it.copy(remindersEnabled = opId to enabled) }
        viewModelScope.launch {
            try {
                settingsPreferences.setRemindersEnabled(enabled)
                val next = alarmScheduler.scheduleNextAlarm()
                systemStatus.value = systemStatus.value.copy(
                    hasNotificationPermission = notificationHelper.hasNotificationPermission(),
                    areNotificationsAllowed = notificationHelper.areNotificationsAllowed(),
                    nextAlarm = next,
                )
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't update reminder preference. Reverted.")
            } finally {
                optimisticPrefs.update {
                    if (it.remindersEnabled?.first == opId) it.copy(remindersEnabled = null) else it
                }
            }
        }
    }

    fun setExactAlarmEnabled(enabled: Boolean) {
        val opId = UUID.randomUUID().toString()
        optimisticPrefs.update { it.copy(exactAlarmEnabled = opId to enabled) }
        viewModelScope.launch {
            try {
                settingsPreferences.setExactAlarmEnabled(enabled)
                val next = alarmScheduler.scheduleNextAlarm()
                systemStatus.value = systemStatus.value.copy(
                    canScheduleExactAlarms = alarmScheduler.canScheduleExactAlarms(),
                    nextAlarm = next,
                )
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't update exact alarm setting. Reverted.")
            } finally {
                optimisticPrefs.update {
                    if (it.exactAlarmEnabled?.first == opId) it.copy(exactAlarmEnabled = null) else it
                }
            }
        }
    }

    fun markNotificationPromptShown() {
        viewModelScope.launch {
            settingsPreferences.markNotificationPromptShown()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        val opId = UUID.randomUUID().toString()
        optimisticPrefs.update { it.copy(themeMode = opId to mode) }
        viewModelScope.launch {
            try {
                settingsPreferences.setThemeMode(mode)
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't change theme mode. Reverted.")
            } finally {
                optimisticPrefs.update {
                    if (it.themeMode?.first == opId) it.copy(themeMode = null) else it
                }
            }
        }
    }

    fun toggleFavoriteSubject(subjectId: String) {
        val opId = UUID.randomUUID().toString()
        optimisticPrefs.update { current ->
            current.copy(favoriteToggles = current.favoriteToggles + (subjectId to opId))
        }
        viewModelScope.launch {
            try {
                settingsPreferences.toggleFavoriteSubject(subjectId)
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't update pinned subject. Reverted.")
            } finally {
                optimisticPrefs.update { current ->
                    if (current.favoriteToggles[subjectId] == opId) {
                        current.copy(favoriteToggles = current.favoriteToggles - subjectId)
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun refreshWidgetNow() {
        viewModelScope.launch {
            widgetSyncTrigger.onAttendanceMutated()
        }
    }

    fun suggestedBackupFileName(): String =
        "attendx-backup-${LocalDate.now()}.json"

    fun exportBackupToUri(uri: Uri) {
        backupUiState.update { it.copy(isExportBusy = true, status = null) }
        viewModelScope.launch {
            try {
                val export = backupManager.exportJson()
                backupDocumentIO.writeText(uri, export.json)
                backupUiState.update {
                    it.copy(
                        isExportBusy = false,
                        status = BackupStatusMessage(
                            text = "Exported ${export.summary.semesterCount} semesters, ${export.summary.subjectCount} subjects, and ${export.summary.attendanceRecordCount} records.",
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                backupUiState.update {
                    it.copy(
                        isExportBusy = false,
                        status = BackupStatusMessage(
                            text = e.message ?: "Failed to export backup.",
                            isError = true,
                        ),
                    )
                }
            }
        }
    }

    fun prepareImportFromUri(uri: Uri) {
        backupUiState.update { it.copy(isImportBusy = true, status = null, pendingImport = null) }
        viewModelScope.launch {
            try {
                val rawJson = backupDocumentIO.readText(uri)
                val summary = backupManager.inspectJson(rawJson)
                backupUiState.update {
                    it.copy(
                        isImportBusy = false,
                        pendingImport = PendingImportPreview(
                            rawJson = rawJson,
                            summary = summary,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                backupUiState.update {
                    it.copy(
                        isImportBusy = false,
                        status = BackupStatusMessage(
                            text = e.message ?: "Unable to read or validate backup file.",
                            isError = true,
                        ),
                    )
                }
            }
        }
    }

    fun confirmPendingImport() {
        val pending = backupUiState.value.pendingImport ?: return
        backupUiState.update { it.copy(isImportBusy = true, pendingImport = null, status = null) }
        viewModelScope.launch {
            try {
                val summary = backupManager.importJson(pending.rawJson)
                refreshSystemStatus(reschedule = false)
                backupUiState.update {
                    it.copy(
                        isImportBusy = false,
                        status = BackupStatusMessage(
                            text = "Restored ${summary.semesterCount} semesters, ${summary.subjectCount} subjects, and ${summary.attendanceRecordCount} records.",
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                backupUiState.update {
                    it.copy(
                        isImportBusy = false,
                        status = BackupStatusMessage(
                            text = e.message ?: "Failed to restore backup.",
                            isError = true,
                        ),
                    )
                }
            }
        }
    }

    fun cancelPendingImport() {
        backupUiState.update { it.copy(pendingImport = null) }
    }

    fun seed30DaysSampleData() {
        if (!BuildConfig.DEBUG) return
        debugSeedState.update { it.copy(isSeeding = true) }
        viewModelScope.launch {
            try {
                val result = debugSampleDataSeeder.seed30DaysSampleData()
                debugSeedState.value = DebugSeedUiState(
                    isSeeding = false,
                    status = if (result != null) {
                        "Seeded \"${result.semesterName}\" (${result.subjectCount} subjects, ${result.recordCount} records, ${result.holidayCount} holidays)."
                    } else {
                        null
                    },
                )
                refreshSystemStatus(reschedule = false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                debugSeedState.update { it.copy(isSeeding = false) }
            }
        }
    }

    private fun formatNextAlarm(
        remindersEnabled: Boolean,
        info: ScheduledAlarmInfo?,
    ): String {
        if (!remindersEnabled) return "Reminders are paused"
        if (info == null) return "No upcoming unmarked classes scheduled"

        val zone = ZoneId.systemDefault()
        val zdt = Instant.ofEpochMilli(info.triggerAtMillis).atZone(zone)
        val today = LocalDate.now(zone)
        val dayLabel = when (zdt.toLocalDate()) {
            today -> "Today"
            today.plusDays(1) -> "Tomorrow"
            else -> zdt.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US))
        }
        val timeLabel = zdt.format(DateTimeFormatter.ofPattern("h:mm a", Locale.US))
        val modeLabel = if (info.isExact) "Exact" else "Inexact fallback"
        return "Next: ${info.subjectName} · $dayLabel at $timeLabel ($modeLabel)"
    }
}
