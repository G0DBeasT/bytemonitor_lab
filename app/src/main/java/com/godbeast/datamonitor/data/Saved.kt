package com.godbeast.datamonitor.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

// --- User Preferences Storage (DataStore) ---

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "user_preferences"
)

class UserPreferencesRepository(private val context: Context) {

    private object PreferencesKeys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val MONITORING_ENABLED = booleanPreferencesKey("monitoring_enabled")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_MATERIAL_YOU = booleanPreferencesKey("use_material_you")
        val USE_AMOLED = booleanPreferencesKey("use_amoled")
        val ACCENT_COLOR = longPreferencesKey("accent_color")
        val SHOW_NOTIFICATION = booleanPreferencesKey("show_notification")
        val NOTIFICATION_CONTENT_TYPE = stringPreferencesKey("notification_content_type")

        val NOTIFICATION_ICON_SCALE = floatPreferencesKey("notification_icon_scale")
        val HIGH_PRIORITY_NOTIFICATION = booleanPreferencesKey("high_priority_notification")
        val RESET_TIME_HOUR = intPreferencesKey("reset_time_hour")
        val RESET_TIME_MINUTE = intPreferencesKey("reset_time_minute")
        val SHOW_ONLY_WHEN_CONNECTED = booleanPreferencesKey("show_only_when_connected")

        val USAGE_TIME_FILTER = stringPreferencesKey("usage_time_filter")
        val USAGE_NETWORK_FILTER = stringPreferencesKey("usage_network_filter")
        val USAGE_CUSTOM_START = longPreferencesKey("usage_custom_start")
        val USAGE_CUSTOM_END = longPreferencesKey("usage_custom_end")

        val LAST_VERSION_CODE = intPreferencesKey("last_version_code")
        val USAGE_CHART_TYPE = stringPreferencesKey("usage_chart_type")
        val CHART_RANGE = stringPreferencesKey("chart_range")
        val CHART_CUSTOM_START = longPreferencesKey("chart_custom_start")
        val CHART_CUSTOM_END = longPreferencesKey("chart_custom_end")
        val MONTHLY_RESET_DAY = intPreferencesKey("monthly_reset_day")
        val LANGUAGE = stringPreferencesKey("language")

        val APP_LAUNCH_COUNT = intPreferencesKey("app_launch_count")
        val FIRST_INSTALL_TIME = longPreferencesKey("first_install_time")
        val LAST_REVIEW_PROMPT_TIME = longPreferencesKey("last_review_prompt_time")
        val USER_REVIEWED_RATED = booleanPreferencesKey("user_reviewed_rated")

        val WIDGET_SHOW_SPEED = booleanPreferencesKey("widget_show_speed")
        val WIDGET_USAGE_TYPE = stringPreferencesKey("widget_usage_type") // "DAILY", "MONTHLY"
        val WIDGET_UPDATE_INTERVAL = intPreferencesKey("widget_update_interval")
        val SUPPORT_BANNER_DISMISSED = booleanPreferencesKey("support_banner_dismissed")
        val CHECK_UPDATES_AUTOMATICALLY = booleanPreferencesKey("check_updates_automatically")
        val LAST_UPDATE_CHECK_TIME = longPreferencesKey("last_update_check_time")
        val IGNORED_UPDATE_VERSION = stringPreferencesKey("ignored_update_version")
        val SPEED_UNIT = stringPreferencesKey("speed_unit")
        val THEME_TRANSITION_KIND = stringPreferencesKey("theme_transition_kind")
        val SCREEN_TRANSITION_KIND = stringPreferencesKey("screen_transition_kind")
    }

    private val preferencesFlow = context.dataStore.data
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

    val supportBannerDismissed: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.SUPPORT_BANNER_DISMISSED] ?: false
        }.distinctUntilChanged()

    val monitoringEnabled: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.MONITORING_ENABLED] ?: false
        }.distinctUntilChanged()

    val themeMode: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.THEME_MODE] ?: "System"
        }.distinctUntilChanged()

    val useMaterialYou: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USE_MATERIAL_YOU] ?: true
        }.distinctUntilChanged()

    val useAmoled: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USE_AMOLED] ?: false
        }.distinctUntilChanged()

    val accentColor: Flow<Long?> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.ACCENT_COLOR]
        }.distinctUntilChanged()

    val themeTransitionKind: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.THEME_TRANSITION_KIND] ?: "WIPE_RIGHT"
        }.distinctUntilChanged()

    val screenTransitionKind: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.SCREEN_TRANSITION_KIND] ?: "FADE"
        }.distinctUntilChanged()

    val showNotification: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.SHOW_NOTIFICATION] ?: true
        }.distinctUntilChanged()

    val notificationContentType: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.NOTIFICATION_CONTENT_TYPE] ?: "BOTH"
        }.distinctUntilChanged()

    val notificationIconScale: Flow<Float> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.NOTIFICATION_ICON_SCALE] ?: 1.28f
        }.distinctUntilChanged()

    val highPriorityNotification: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.HIGH_PRIORITY_NOTIFICATION] ?: true
        }.distinctUntilChanged()

    val resetTimeHour: Flow<Int> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.RESET_TIME_HOUR] ?: 0
        }.distinctUntilChanged()

    val resetTimeMinute: Flow<Int> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.RESET_TIME_MINUTE] ?: 0
        }.distinctUntilChanged()

    val monthlyResetDay: Flow<Int> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.MONTHLY_RESET_DAY] ?: 1
        }.distinctUntilChanged()

    val showOnlyWhenConnected: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.SHOW_ONLY_WHEN_CONNECTED] ?: false
        }.distinctUntilChanged()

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

    val language: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.LANGUAGE] ?: ""
        }.distinctUntilChanged()

    val appLaunchCount: Flow<Int> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.APP_LAUNCH_COUNT] ?: 0
        }.distinctUntilChanged()

    val firstInstallTime: Flow<Long> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.FIRST_INSTALL_TIME] ?: 0L
        }.distinctUntilChanged()

    val lastReviewPromptTime: Flow<Long> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.LAST_REVIEW_PROMPT_TIME] ?: 0L
        }.distinctUntilChanged()

    val userReviewedRated: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.USER_REVIEWED_RATED] ?: false
        }.distinctUntilChanged()

    val widgetShowSpeed: Flow<Boolean> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.WIDGET_SHOW_SPEED] ?: true
        }.distinctUntilChanged()

    val widgetUsageType: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.WIDGET_USAGE_TYPE] ?: "DAILY"
        }.distinctUntilChanged()

    val widgetUpdateInterval: Flow<Int> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.WIDGET_UPDATE_INTERVAL] ?: 30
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

    val speedUnit: Flow<String> = preferencesFlow
        .map { preferences ->
            preferences[PreferencesKeys.SPEED_UNIT] ?: "BYTES"
        }.distinctUntilChanged()

    // --- Preferences Write Operations ---

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun setMonitoringEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.MONITORING_ENABLED] = enabled
        }
    }

    suspend fun saveThemeMode(mode: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME_MODE] = mode
        }
    }

    suspend fun setUseMaterialYou(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_MATERIAL_YOU] = enabled
        }
    }

    suspend fun setUseAmoled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_AMOLED] = enabled
        }
    }

    suspend fun setAccentColor(color: Long?) {
        context.dataStore.edit { preferences ->
            if (color == null) {
                preferences.remove(PreferencesKeys.ACCENT_COLOR)
            } else {
                preferences[PreferencesKeys.ACCENT_COLOR] = color
            }
        }
    }

    suspend fun setThemeTransitionKind(kind: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME_TRANSITION_KIND] = kind
        }
    }

    suspend fun setScreenTransitionKind(kind: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SCREEN_TRANSITION_KIND] = kind
        }
    }

    suspend fun setShowNotification(show: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_NOTIFICATION] = show
        }
    }

    suspend fun setNotificationContentType(type: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.NOTIFICATION_CONTENT_TYPE] = type
        }
    }

    suspend fun setNotificationIconScale(scale: Float) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.NOTIFICATION_ICON_SCALE] = scale
        }
    }

    suspend fun setHighPriorityNotification(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.HIGH_PRIORITY_NOTIFICATION] = enabled
        }
    }

    suspend fun setResetTime(hour: Int, minute: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.RESET_TIME_HOUR] = hour
            preferences[PreferencesKeys.RESET_TIME_MINUTE] = minute
        }
    }

    suspend fun setMonthlyResetDay(day: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.MONTHLY_RESET_DAY] = day.coerceIn(1, 31)
        }
    }

    suspend fun setShowOnlyWhenConnected(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_ONLY_WHEN_CONNECTED] = enabled
        }
    }

    suspend fun saveUsageTimeFilter(filter: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USAGE_TIME_FILTER] = filter
        }
    }

    suspend fun saveUsageNetworkFilter(filter: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USAGE_NETWORK_FILTER] = filter
        }
    }

    suspend fun saveUsageCustomRange(start: Long, end: Long) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USAGE_CUSTOM_START] = start
            preferences[PreferencesKeys.USAGE_CUSTOM_END] = end
        }
    }

    suspend fun updateLastVersionCode(versionCode: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_VERSION_CODE] = versionCode
        }
    }

    suspend fun saveUsageChartType(type: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USAGE_CHART_TYPE] = type
        }
    }

    suspend fun saveChartRange(range: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.CHART_RANGE] = range
        }
    }

    suspend fun saveChartCustomRange(start: Long, end: Long) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.CHART_CUSTOM_START] = start
            preferences[PreferencesKeys.CHART_CUSTOM_END] = end
        }
    }

    suspend fun setLanguage(languageCode: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.LANGUAGE] = languageCode
        }
    }

    suspend fun incrementLaunchCount() {
        context.dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.APP_LAUNCH_COUNT] ?: 0
            preferences[PreferencesKeys.APP_LAUNCH_COUNT] = current + 1
            if (preferences[PreferencesKeys.FIRST_INSTALL_TIME] == null || preferences[PreferencesKeys.FIRST_INSTALL_TIME] == 0L) {
                preferences[PreferencesKeys.FIRST_INSTALL_TIME] = System.currentTimeMillis()
            }
        }
    }

    suspend fun setUserReviewedRated(reviewed: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.USER_REVIEWED_RATED] = reviewed
        }
    }

    suspend fun setLastReviewPromptTime(time: Long) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_REVIEW_PROMPT_TIME] = time
        }
    }

    suspend fun setWidgetShowSpeed(show: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.WIDGET_SHOW_SPEED] = show
        }
    }

    suspend fun setWidgetUsageType(type: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.WIDGET_USAGE_TYPE] = type
        }
    }

    suspend fun setWidgetUpdateInterval(intervalMinutes: Int) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.WIDGET_UPDATE_INTERVAL] = intervalMinutes
        }
    }

    suspend fun setSupportBannerDismissed(dismissed: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SUPPORT_BANNER_DISMISSED] = dismissed
        }
    }

    suspend fun setCheckUpdatesAutomatically(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.CHECK_UPDATES_AUTOMATICALLY] = enabled
        }
    }

    suspend fun setLastUpdateCheckTime(time: Long) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_UPDATE_CHECK_TIME] = time
        }
    }

    suspend fun setIgnoredUpdateVersion(version: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.IGNORED_UPDATE_VERSION] = version
        }
    }

    suspend fun setSpeedUnit(unit: String) {
        context.dataStore.edit { preferences ->
            preferences[PreferencesKeys.SPEED_UNIT] = unit
        }
    }
}
