package com.godbeast.datamonitor.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.godbeast.datamonitor.receiver.refreshAllWidgets
import com.godbeast.datamonitor.ui.theme.AppTheme
import com.godbeast.datamonitor.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.io.IOException

// --- User Preferences Storage (DataStore) ---

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "user_preferences"
)

data class ThemeSettings(
    val themeMode: String,
    val useAmoled: Boolean,
    val appTheme: String = AppTheme.DEFAULT.key,
)

class UserPreferencesRepository(private val context: Context) {

    private object PreferencesKeys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_AMOLED = booleanPreferencesKey("use_amoled")
        val APP_THEME = stringPreferencesKey("app_theme")
        val SYSTEM_THEME_PALETTE = stringPreferencesKey("system_theme_palette")
        val LIGHT_THEME_PALETTE = stringPreferencesKey("light_theme_palette")
        val DARK_THEME_PALETTE = stringPreferencesKey("dark_theme_palette")

        val USAGE_TIME_FILTER = stringPreferencesKey("usage_time_filter")
        val USAGE_NETWORK_FILTER = stringPreferencesKey("usage_network_filter")
        val USAGE_CUSTOM_START = longPreferencesKey("usage_custom_start")
        val USAGE_CUSTOM_END = longPreferencesKey("usage_custom_end")

        val LAST_VERSION_CODE = intPreferencesKey("last_version_code")
        val USAGE_CHART_TYPE = stringPreferencesKey("usage_chart_type")
        val CHART_RANGE = stringPreferencesKey("chart_range")
        val CHART_CUSTOM_START = longPreferencesKey("chart_custom_start")
        val CHART_CUSTOM_END = longPreferencesKey("chart_custom_end")


        val WIDGET_USAGE_TYPE = stringPreferencesKey("widget_usage_type") // "DAILY", "MONTHLY"
        val WIDGET_BACKGROUND_OPACITY = intPreferencesKey("widget_background_opacity")
        val CHECK_UPDATES_AUTOMATICALLY = booleanPreferencesKey("check_updates_automatically")
        val LAST_UPDATE_CHECK_TIME = longPreferencesKey("last_update_check_time")
        val IGNORED_UPDATE_VERSION = stringPreferencesKey("ignored_update_version")
        val LAST_NOTIFIED_UPDATE_TAG = stringPreferencesKey("last_notified_update_tag")
        val UPDATE_NOTIFICATIONS_ENABLED = booleanPreferencesKey("update_notifications_enabled")
        val HAS_PROMPTED_UPDATE_NOTIFICATIONS = booleanPreferencesKey("has_prompted_update_notifications")
        val THEME_TRANSITION_KIND = stringPreferencesKey("theme_transition_kind")
        val SCREEN_TRANSITION_KIND = stringPreferencesKey("screen_transition_kind")
    }

    // DataStore owns the in-memory snapshot and serializes edits. Keep one shared
    // source of truth for initial reads and distinct per-setting projections.
    private val preferences = context.dataStore
    private val preferencesFlow = preferences.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }

    // --- Preferences Read Streams (Flows) ---

    val onboardingCompleted: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.ONBOARDING_COMPLETED] ?: false
        }.distinctUntilChanged()

    val rawThemeMode: Flow<String?> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.THEME_MODE]
        }.distinctUntilChanged()

    val themeMode: Flow<String> = preferencesFlow
        .map { preferences ->
            ThemeMode.normalize(preferences[PreferencesKeys.THEME_MODE])
        }.distinctUntilChanged()

    val useAmoled: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USE_AMOLED] ?: false
        }.distinctUntilChanged()

    private fun resolveAppTheme(preferences: Preferences): String {
        val explicit = preferences[PreferencesKeys.APP_THEME]
        if (explicit != null) return AppTheme.fromKey(explicit).key
        val rawMode = preferences[PreferencesKeys.THEME_MODE]
        if (rawMode.equals("Dynamic", ignoreCase = true)) return AppTheme.DYNAMIC.key
        val legacyKey = when (ThemeMode.normalize(rawMode)) {
            ThemeMode.LIGHT -> preferences[PreferencesKeys.LIGHT_THEME_PALETTE]
            ThemeMode.DARK -> preferences[PreferencesKeys.DARK_THEME_PALETTE]
            else -> preferences[PreferencesKeys.SYSTEM_THEME_PALETTE]
        }
        return AppTheme.fromKey(legacyKey).key
    }

    val appTheme: Flow<String> = preferencesFlow
        .map { preferences -> resolveAppTheme(preferences) }
        .distinctUntilChanged()

    val themeTransitionKind: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.THEME_TRANSITION_KIND] ?: "WIPE_RIGHT"
        }.distinctUntilChanged()

    val screenTransitionKind: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.SCREEN_TRANSITION_KIND] ?: "FADE"
        }.distinctUntilChanged()

    // Permanent product defaults: every day starts at 12:00 AM and every month
    // starts on the 1st. These are fixed constants, never user settings; the
    // flows are kept so existing consumers keep compiling and observing.
    val resetTimeHour: Flow<Int> = flowOf(0)

    val resetTimeMinute: Flow<Int> = flowOf(0)

    val monthlyResetDay: Flow<Int> = flowOf(1)

    val usageTimeFilter: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USAGE_TIME_FILTER] ?: "day"
        }.distinctUntilChanged()

    val usageNetworkFilter: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USAGE_NETWORK_FILTER] ?: "all"
        }.distinctUntilChanged()

    val usageCustomStart: Flow<Long?> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USAGE_CUSTOM_START]
        }.distinctUntilChanged()

    val usageCustomEnd: Flow<Long?> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USAGE_CUSTOM_END]
        }.distinctUntilChanged()

    val lastVersionCode: Flow<Int> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.LAST_VERSION_CODE] ?: 0
        }.distinctUntilChanged()

    internal data class ChartPreferences(val type: String, val range: String, val start: Long?, val end: Long?)

    internal val chartPreferences: Flow<ChartPreferences> = preferencesFlow.map { prefs ->
        ChartPreferences(
            prefs[PreferencesKeys.USAGE_CHART_TYPE] ?: "COMBINED",
            prefs[PreferencesKeys.CHART_RANGE] ?: "MONTH",
            prefs[PreferencesKeys.CHART_CUSTOM_START],
            prefs[PreferencesKeys.CHART_CUSTOM_END],
        )
    }.distinctUntilChanged()

    internal suspend fun selectCustomChartRange(start: Long, end: Long) {
        preferences.edit { prefs ->
            prefs[PreferencesKeys.CHART_CUSTOM_START] = start
            prefs[PreferencesKeys.CHART_CUSTOM_END] = end
            prefs[PreferencesKeys.CHART_RANGE] = "CUSTOM"
        }
    }

    val usageChartType: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USAGE_CHART_TYPE] ?: "COMBINED"
        }.distinctUntilChanged()

    // Selected bar-chart period for the Home screen (TODAY / WEEK / MONTH / YEAR / CUSTOM)
    val chartRange: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.CHART_RANGE] ?: "MONTH"
        }.distinctUntilChanged()

    val chartCustomStart: Flow<Long?> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.CHART_CUSTOM_START]
        }.distinctUntilChanged()

    val chartCustomEnd: Flow<Long?> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.CHART_CUSTOM_END]
        }.distinctUntilChanged()

    val widgetUsageType: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.WIDGET_USAGE_TYPE] ?: "DAILY"
        }.distinctUntilChanged()

    val widgetBackgroundOpacity: Flow<Int> = preferencesFlow
        .map { preferences ->
            (preferences[PreferencesKeys.WIDGET_BACKGROUND_OPACITY] ?: 100).coerceIn(0, 100)
        }.distinctUntilChanged()

    val checkUpdatesAutomatically: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.CHECK_UPDATES_AUTOMATICALLY] ?: true
        }.distinctUntilChanged()

    val lastUpdateCheckTime: Flow<Long> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.LAST_UPDATE_CHECK_TIME] ?: 0L
        }.distinctUntilChanged()

    val ignoredUpdateVersion: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.IGNORED_UPDATE_VERSION] ?: ""
        }.distinctUntilChanged()

    val lastNotifiedUpdateTag: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.LAST_NOTIFIED_UPDATE_TAG] ?: ""
        }.distinctUntilChanged()

    val updateNotificationsEnabled: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.UPDATE_NOTIFICATIONS_ENABLED] ?: true
        }.distinctUntilChanged()

    val hasPromptedUpdateNotifications: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.HAS_PROMPTED_UPDATE_NOTIFICATIONS] ?: false
        }.distinctUntilChanged()

    // --- Preferences Write Operations ---

    suspend fun getInitialThemeSettings(): ThemeSettings = themeSettings(preferences.data.first())

    internal suspend fun widgetThemeSettings(): Pair<ThemeSettings, Int> {
        val prefs = preferencesFlow.first()
        return themeSettings(prefs) to (prefs[PreferencesKeys.WIDGET_BACKGROUND_OPACITY] ?: 100).coerceIn(0, 100)
    }

    private fun themeSettings(prefs: Preferences): ThemeSettings {
        val rawMode = prefs[PreferencesKeys.THEME_MODE]
        return ThemeSettings(
            themeMode = ThemeMode.normalize(rawMode),
            useAmoled = prefs[PreferencesKeys.USE_AMOLED] ?: false,
            appTheme = resolveAppTheme(prefs),
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun saveThemeMode(mode: String) {
        preferences.edit { preferences ->
            if (preferences[PreferencesKeys.APP_THEME] == null) {
                preferences[PreferencesKeys.APP_THEME] = resolveAppTheme(preferences)
            }
            preferences[PreferencesKeys.THEME_MODE] = mode
        }
        refreshAllWidgets(context)
    }

    suspend fun setUseAmoled(enabled: Boolean) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.USE_AMOLED] = enabled
        }
        refreshAllWidgets(context)
    }

    suspend fun saveAppTheme(themeKey: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.APP_THEME] = AppTheme.fromKey(themeKey).key
        }
        refreshAllWidgets(context)
    }

    suspend fun setThemeTransitionKind(kind: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.THEME_TRANSITION_KIND] = kind
        }
    }

    suspend fun setScreenTransitionKind(kind: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.SCREEN_TRANSITION_KIND] = kind
        }
    }

    suspend fun saveUsageTimeFilter(filter: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.USAGE_TIME_FILTER] = filter
        }
    }

    suspend fun saveUsageNetworkFilter(filter: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.USAGE_NETWORK_FILTER] = filter
        }
    }

    suspend fun saveUsageCustomRange(start: Long, end: Long) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.USAGE_CUSTOM_START] = start
            preferences[PreferencesKeys.USAGE_CUSTOM_END] = end
        }
    }

    suspend fun updateLastVersionCode(versionCode: Int) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.LAST_VERSION_CODE] = versionCode
        }
    }

    suspend fun saveUsageChartType(type: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.USAGE_CHART_TYPE] = type
        }
    }

    suspend fun saveChartRange(range: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.CHART_RANGE] = range
        }
    }

    suspend fun saveChartCustomRange(start: Long, end: Long) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.CHART_CUSTOM_START] = start
            preferences[PreferencesKeys.CHART_CUSTOM_END] = end
        }
    }


    suspend fun setWidgetUsageType(type: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.WIDGET_USAGE_TYPE] = type
        }
    }

    suspend fun setWidgetBackgroundOpacity(opacityPercent: Int) {
        val clamped = opacityPercent.coerceIn(0, 100)
        preferences.edit { preferences ->
            preferences[PreferencesKeys.WIDGET_BACKGROUND_OPACITY] = clamped
        }
        refreshAllWidgets(context, force = true)
    }

    suspend fun setCheckUpdatesAutomatically(enabled: Boolean) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.CHECK_UPDATES_AUTOMATICALLY] = enabled
        }
    }

    suspend fun setLastUpdateCheckTime(time: Long) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.LAST_UPDATE_CHECK_TIME] = time
        }
    }

    suspend fun setIgnoredUpdateVersion(version: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.IGNORED_UPDATE_VERSION] = version
        }
    }

    suspend fun setLastNotifiedUpdateTag(tag: String) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.LAST_NOTIFIED_UPDATE_TAG] = tag
        }
    }

    suspend fun setUpdateNotificationsEnabled(enabled: Boolean) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.UPDATE_NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun setHasPromptedUpdateNotifications(prompted: Boolean) {
        preferences.edit { preferences ->
            preferences[PreferencesKeys.HAS_PROMPTED_UPDATE_NOTIFICATIONS] = prompted
        }
    }
}
