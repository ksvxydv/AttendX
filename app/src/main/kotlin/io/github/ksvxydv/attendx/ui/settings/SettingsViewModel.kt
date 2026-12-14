package io.github.ksvxydv.attendx.ui.settings

import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ksvxydv.attendx.BuildConfig
import io.github.ksvxydv.attendx.data.debug.DebugSampleDataSeeder
import io.github.ksvxydv.attendx.data.preferences.ReminderPreferences
import io.github.ksvxydv.attendx.data.preferences.SettingsPreferences
import io.github.ksvxydv.attendx.data.repository.WidgetSyncTrigger
import io.github.ksvxydv.attendx.platform.alarm.AlarmScheduler
import io.github.ksvxydv.attendx.platform.alarm.ScheduledAlarmInfo
import io.github.ksvxydv.attendx.platform.notification.NotificationHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/** UI state for reminder, notification permission, exact-alarm, and widget controls in Settings. */
data class SettingsUiState(
    val isLoaded: Boolean = false,
    val remindersEnabled: Boolean = true,
    val exactAlarmEnabled: Boolean = true,
    val notificationPromptShown: Boolean = false,
    val requiresNotificationRuntimePermission: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
    val hasNotificationPermission: Boolean = true,
    val areNotificationsAllowed: Boolean = true,
    val supportsExactAlarmPermissionSetting: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    val canScheduleExactAlarms: Boolean = true,
    val nextAlarmText: String = "No upcoming class alarm",
    val debugSeedStatus: String? = null,
)

/** ViewModel backing [SettingsScreen] and one-time notification permission prompting. */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsPreferences: SettingsPreferences,
    private val alarmScheduler: AlarmScheduler,
    private val notificationHelper: NotificationHelper,
    private val widgetSyncTrigger: WidgetSyncTrigger,
    private val debugSampleDataSeeder: DebugSampleDataSeeder,
) : ViewModel() {

    private data class SystemStatus(
        val hasNotificationPermission: Boolean = true,
        val areNotificationsAllowed: Boolean = true,
        val canScheduleExactAlarms: Boolean = true,
        val nextAlarm: ScheduledAlarmInfo? = null,
    )

    private val systemStatus = MutableStateFlow(SystemStatus())
    private val debugSeedStatusFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsPreferences.reminderPreferences,
        systemStatus,
        debugSeedStatusFlow,
    ) { prefs: ReminderPreferences, system: SystemStatus, seedStatus: String? ->
        SettingsUiState(
            isLoaded = true,
            remindersEnabled = prefs.remindersEnabled,
            exactAlarmEnabled = prefs.exactAlarmEnabled,
            notificationPromptShown = prefs.notificationPromptShown,
            hasNotificationPermission = system.hasNotificationPermission,
            areNotificationsAllowed = system.areNotificationsAllowed,
            canScheduleExactAlarms = system.canScheduleExactAlarms,
            nextAlarmText = formatNextAlarm(prefs.remindersEnabled, system.nextAlarm),
            debugSeedStatus = seedStatus,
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
        viewModelScope.launch {
            settingsPreferences.setRemindersEnabled(enabled)
            val next = alarmScheduler.scheduleNextAlarm()
            systemStatus.value = systemStatus.value.copy(
                hasNotificationPermission = notificationHelper.hasNotificationPermission(),
                areNotificationsAllowed = notificationHelper.areNotificationsAllowed(),
                nextAlarm = next,
            )
        }
    }

    fun setExactAlarmEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsPreferences.setExactAlarmEnabled(enabled)
            val next = alarmScheduler.scheduleNextAlarm()
            systemStatus.value = systemStatus.value.copy(
                canScheduleExactAlarms = alarmScheduler.canScheduleExactAlarms(),
                nextAlarm = next,
            )
        }
    }

    fun markNotificationPromptShown() {
        viewModelScope.launch {
            settingsPreferences.markNotificationPromptShown()
        }
    }

    fun refreshWidgetNow() {
        viewModelScope.launch {
            widgetSyncTrigger.onAttendanceMutated()
        }
    }

    fun seed30DaysSampleData() {
        if (!BuildConfig.DEBUG) return
        viewModelScope.launch {
            val result = debugSampleDataSeeder.seed30DaysSampleData()
            debugSeedStatusFlow.value = if (result != null) {
                "Seeded \"${result.semesterName}\" (${result.subjectCount} subjects, ${result.recordCount} records, ${result.holidayCount} holidays)."
            } else {
                null
            }
            refreshSystemStatus(reschedule = false)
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
