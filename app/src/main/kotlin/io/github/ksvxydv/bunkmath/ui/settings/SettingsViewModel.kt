package io.github.ksvxydv.bunkmath.ui.settings

import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.bunkmath.BuildConfig
import io.github.ksvxydv.bunkmath.data.backup.BackupDocumentIO
import io.github.ksvxydv.bunkmath.data.backup.BackupManager
import io.github.ksvxydv.bunkmath.data.backup.BackupSummary
import io.github.ksvxydv.bunkmath.data.debug.DebugSampleDataSeeder
import io.github.ksvxydv.bunkmath.data.preferences.ReminderPreferences
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import io.github.ksvxydv.bunkmath.data.preferences.ThemeMode
import io.github.ksvxydv.bunkmath.data.repository.TodayClock
import io.github.ksvxydv.bunkmath.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.bunkmath.data.scan.remote.ByokKeyStore
import io.github.ksvxydv.bunkmath.data.scan.remote.InMemoryByokKeyStore
import io.github.ksvxydv.bunkmath.platform.alarm.AlarmScheduler
import io.github.ksvxydv.bunkmath.platform.alarm.ScheduledAlarmInfo
import io.github.ksvxydv.bunkmath.platform.notification.NotificationHelper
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
    val defaultLabUnits: Int = 1,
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
    val hasSafetyBackup: Boolean = false,
    val safetyBackupSummary: BackupSummary? = null,
    val showUndoRestoreDialog: Boolean = false,
    val isSeeding: Boolean = false,
    val debugSeedStatus: String? = null,
    val hasByokApiKey: Boolean = false,
    val byokStatusMessage: String? = null,
)

/** ViewModel backing [SettingsScreen], SAF JSON backup export/import, and permission prompting. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModel @Inject constructor(
    private val settingsPreferences: SettingsPreferences,
    private val alarmScheduler: AlarmScheduler,
    private val notificationHelper: NotificationHelper,
    private val widgetSyncTrigger: WidgetSyncTrigger,
    private val backupManager: BackupManager,
    private val backupDocumentIO: BackupDocumentIO,
    private val debugSampleDataSeeder: DebugSampleDataSeeder,
    private val todayClock: TodayClock,
    private val byokKeyStore: ByokKeyStore = InMemoryByokKeyStore(),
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
        val hasSafetyBackup: Boolean = false,
        val safetyBackupSummary: BackupSummary? = null,
        val showUndoRestoreDialog: Boolean = false,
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
        val defaultLabUnits: Pair<String, Int>? = null,
        val favoriteToggles: Map<String, String> = emptyMap(),
    )

    private val systemStatus = MutableStateFlow(SystemStatus())
    private val backupUiState = MutableStateFlow(BackupUiState())
    private val debugSeedState = MutableStateFlow(DebugSeedUiState())
    private val byokStatusMessage = MutableStateFlow<String?>(null)
    private val optimisticPrefs = MutableStateFlow(OptimisticPrefsOverlay())
    private val _errorEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errorEvents: SharedFlow<String> = _errorEvents.asSharedFlow()

    val uiState: StateFlow<SettingsUiState> = todayClock.todayEpochDay
        .flatMapLatest { todayEpochDay ->
            val baseFlow = combine(
                settingsPreferences.reminderPreferences,
                systemStatus,
                backupUiState,
                debugSeedState,
                optimisticPrefs,
            ) { prefs: ReminderPreferences, system: SystemStatus, backup: BackupUiState, seed: DebugSeedUiState, overlay: OptimisticPrefsOverlay ->
                val effectiveReminders = overlay.remindersEnabled?.second ?: prefs.remindersEnabled
                val effectiveExact = overlay.exactAlarmEnabled?.second ?: prefs.exactAlarmEnabled
                val effectiveTheme = overlay.themeMode?.second ?: prefs.themeMode
                val effectiveLabUnits = overlay.defaultLabUnits?.second ?: prefs.defaultLabUnits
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
                    defaultLabUnits = effectiveLabUnits,
                    hasNotificationPermission = system.hasNotificationPermission,
                    areNotificationsAllowed = system.areNotificationsAllowed,
                    canScheduleExactAlarms = system.canScheduleExactAlarms,
                    nextAlarmText = formatNextAlarm(effectiveReminders, system.nextAlarm, todayEpochDay),
                    isBackupBusy = backup.isBusy,
                    isExportBusy = backup.isExportBusy,
                    isImportBusy = backup.isImportBusy,
                    backupStatus = backup.status,
                    pendingImport = backup.pendingImport,
                    hasSafetyBackup = backup.hasSafetyBackup,
                    safetyBackupSummary = backup.safetyBackupSummary,
                    showUndoRestoreDialog = backup.showUndoRestoreDialog,
                    isSeeding = seed.isSeeding,
                    debugSeedStatus = seed.status,
                )
            }
            combine(
                baseFlow,
                byokKeyStore.isKeyConfigured,
                byokStatusMessage,
            ) { base, configured, statusMsg ->
                base.copy(
                    hasByokApiKey = configured,
                    byokStatusMessage = statusMsg,
                )
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = SettingsUiState(),
        )

    init {
        refreshSystemStatus(reschedule = false)
        refreshSafetyBackupState()
    }

    private fun refreshSafetyBackupState() {
        viewModelScope.launch {
            val exists = runCatching { backupManager.hasSafetyBackup() }.getOrDefault(false)
            val summary = if (exists) {
                runCatching { backupManager.inspectSafetyBackup() }.getOrNull()
            } else {
                null
            }
            backupUiState.update {
                it.copy(
                    hasSafetyBackup = exists && summary != null,
                    safetyBackupSummary = summary,
                )
            }
        }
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
                try {
                    widgetSyncTrigger.onAttendanceMutated()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Widget refresh failure must not revert the persisted theme mode.
                }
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

    fun setDefaultLabUnits(units: Int) {
        val normalized = SettingsPreferences.sanitizeDefaultLabUnits(units)
        val opId = UUID.randomUUID().toString()
        optimisticPrefs.update { it.copy(defaultLabUnits = opId to normalized) }
        viewModelScope.launch {
            try {
                settingsPreferences.setDefaultLabUnits(normalized)
                delay(80L)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _errorEvents.tryEmit("Couldn't update default lab weightage. Reverted.")
            } finally {
                optimisticPrefs.update {
                    if (it.defaultLabUnits?.first == opId) it.copy(defaultLabUnits = null) else it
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
        "bunkmath-backup-${LocalDate.ofEpochDay(todayClock.todayEpochDay.value)}.json"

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
                val prefsWarning = summary.preferencesRestoreWarning
                val statusMessage = if (prefsWarning != null) {
                    BackupStatusMessage(
                        text = "Restored ${summary.semesterCount} semesters, ${summary.subjectCount} subjects, and ${summary.attendanceRecordCount} records, but settings couldn't be restored: $prefsWarning",
                        isError = true,
                    )
                } else {
                    BackupStatusMessage(
                        text = "Restored ${summary.semesterCount} semesters, ${summary.subjectCount} subjects, and ${summary.attendanceRecordCount} records.",
                    )
                }
                backupUiState.update {
                    it.copy(
                        isImportBusy = false,
                        status = statusMessage,
                    )
                }
                refreshSafetyBackupState()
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

    fun requestUndoLastRestore() {
        if (!backupUiState.value.hasSafetyBackup) return
        backupUiState.update { it.copy(showUndoRestoreDialog = true) }
    }

    fun cancelUndoLastRestore() {
        backupUiState.update { it.copy(showUndoRestoreDialog = false) }
    }

    fun confirmUndoLastRestore() {
        backupUiState.update {
            it.copy(showUndoRestoreDialog = false, isImportBusy = true, status = null)
        }
        viewModelScope.launch {
            try {
                val summary = backupManager.undoLastRestore()
                refreshSystemStatus(reschedule = false)
                val prefsWarning = summary.preferencesRestoreWarning
                val statusMessage = if (prefsWarning != null) {
                    BackupStatusMessage(
                        text = "Reverted to pre-restore snapshot (${summary.subjectCount} subjects, ${summary.attendanceRecordCount} records), but settings couldn't be restored: $prefsWarning",
                        isError = true,
                    )
                } else {
                    BackupStatusMessage(
                        text = "Undid last restore: ${summary.semesterCount} semesters, ${summary.subjectCount} subjects, and ${summary.attendanceRecordCount} records restored.",
                    )
                }
                backupUiState.update {
                    it.copy(
                        isImportBusy = false,
                        status = statusMessage,
                        hasSafetyBackup = false,
                        safetyBackupSummary = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                backupUiState.update {
                    it.copy(
                        isImportBusy = false,
                        status = BackupStatusMessage(
                            text = e.message ?: "Failed to undo last restore.",
                            isError = true,
                        ),
                    )
                }
                refreshSafetyBackupState()
            }
        }
    }

    /** Stores an optional personal Gemini API key encrypted via Android Keystore (never backed up). */
    fun saveByokApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            byokStatusMessage.value = "Enter a valid Gemini API key before saving."
            return
        }
        runCatching {
            byokKeyStore.setKey(trimmed)
        }.onSuccess {
            byokStatusMessage.value = "API key encrypted and stored on-device. Requests go directly to Google Gemini."
        }.onFailure {
            byokStatusMessage.value = "Could not store API key securely on this device."
        }
    }

    /** Removes any stored personal Gemini API key from encrypted local storage. */
    fun clearByokApiKey() {
        byokKeyStore.clearKey()
        byokStatusMessage.value = "Personal API key cleared."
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
        todayEpochDay: Long,
    ): String {
        if (!remindersEnabled) return "Reminders are paused"
        if (info == null) return "No upcoming unmarked classes scheduled"

        val zone = ZoneId.systemDefault()
        val zdt = Instant.ofEpochMilli(info.triggerAtMillis).atZone(zone)
        val today = LocalDate.ofEpochDay(todayEpochDay)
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
