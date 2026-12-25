package io.github.ksvxydv.bunkmath.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bunkmath_settings",
)

/** User-selectable application appearance mode. */
enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

/** Snapshot of user preferences controlling reminders, permissions, theme mode, lab weightage, and pinned subjects. */
data class ReminderPreferences(
    val remindersEnabled: Boolean = true,
    val exactAlarmEnabled: Boolean = true,
    val notificationPromptShown: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val favoriteSubjectIds: Set<String> = emptySet(),
    val defaultLabUnits: Int = 1,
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
        val FAVORITE_SUBJECT_IDS = stringSetPreferencesKey("favorite_subject_ids")
        val DEFAULT_LAB_UNITS = intPreferencesKey("default_lab_units")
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
            favoriteSubjectIds = prefs[Keys.FAVORITE_SUBJECT_IDS] ?: emptySet(),
            defaultLabUnits = sanitizeDefaultLabUnits(prefs[Keys.DEFAULT_LAB_UNITS]),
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

    suspend fun toggleFavoriteSubject(subjectId: String) {
        context.settingsDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_SUBJECT_IDS] ?: emptySet()
            prefs[Keys.FAVORITE_SUBJECT_IDS] = if (subjectId in current) {
                current - subjectId
            } else {
                current + subjectId
            }
        }
    }

    suspend fun setDefaultLabUnits(units: Int) {
        val safeUnits = sanitizeDefaultLabUnits(units)
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.DEFAULT_LAB_UNITS] = safeUnits
        }
    }

    suspend fun restoreReminderPreferences(
        remindersEnabled: Boolean,
        exactAlarmEnabled: Boolean,
        themeMode: ThemeMode? = null,
        favoriteSubjectIds: Set<String>? = null,
        defaultLabUnits: Int? = null,
    ) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.REMINDERS_ENABLED] = remindersEnabled
            prefs[Keys.EXACT_ALARM_ENABLED] = exactAlarmEnabled
            if (themeMode != null) {
                prefs[Keys.THEME_MODE] = themeMode.name
            }
            if (favoriteSubjectIds != null) {
                prefs[Keys.FAVORITE_SUBJECT_IDS] = favoriteSubjectIds
            }
            if (defaultLabUnits != null) {
                prefs[Keys.DEFAULT_LAB_UNITS] = sanitizeDefaultLabUnits(defaultLabUnits)
            }
        }
    }

    companion object {
        fun sanitizeDefaultLabUnits(raw: Int?): Int = if (raw == 2) 2 else 1
    }
}
