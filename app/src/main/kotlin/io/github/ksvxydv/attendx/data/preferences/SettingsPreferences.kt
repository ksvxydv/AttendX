package io.github.ksvxydv.attendx.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "attendx_settings",
)

/** User-selectable application appearance mode. */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/** Snapshot of user preferences controlling reminders, permissions, and theme mode. */
data class ReminderPreferences(
    val remindersEnabled: Boolean = true,
    val exactAlarmEnabled: Boolean = true,
    val notificationPromptShown: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
)

/** DataStore-backed preferences repository for reminder and notification settings. */
@Singleton
class SettingsPreferences @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private object Keys {
        val REMINDERS_ENABLED = booleanPreferencesKey("reminders_enabled")
        val EXACT_ALARM_ENABLED = booleanPreferencesKey("exact_alarm_enabled")
        val NOTIFICATION_PROMPT_SHOWN = booleanPreferencesKey("notification_prompt_shown")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val reminderPreferences: Flow<ReminderPreferences> = context.settingsDataStore.data.map { prefs ->
        val storedTheme = prefs[Keys.THEME_MODE]?.let { raw ->
            runCatching { ThemeMode.valueOf(raw) }.getOrNull()
        } ?: ThemeMode.DARK
        ReminderPreferences(
            remindersEnabled = prefs[Keys.REMINDERS_ENABLED] ?: true,
            exactAlarmEnabled = prefs[Keys.EXACT_ALARM_ENABLED] ?: true,
            notificationPromptShown = prefs[Keys.NOTIFICATION_PROMPT_SHOWN] ?: false,
            themeMode = storedTheme,
        )
    }

    suspend fun getReminderPreferences(): ReminderPreferences = reminderPreferences.first()

    suspend fun setRemindersEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.REMINDERS_ENABLED] = enabled
        }
    }

    suspend fun setExactAlarmEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.EXACT_ALARM_ENABLED] = enabled
        }
    }

    suspend fun markNotificationPromptShown() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.NOTIFICATION_PROMPT_SHOWN] = true
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun restoreReminderPreferences(
        remindersEnabled: Boolean,
        exactAlarmEnabled: Boolean,
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.REMINDERS_ENABLED] = remindersEnabled
            prefs[Keys.EXACT_ALARM_ENABLED] = exactAlarmEnabled
        }
    }
}
