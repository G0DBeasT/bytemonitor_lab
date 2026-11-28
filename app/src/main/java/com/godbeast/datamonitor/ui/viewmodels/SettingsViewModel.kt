package com.godbeast.datamonitor.ui.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.update.UpdateCheckScheduler
import com.godbeast.datamonitor.ui.theme.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ViewModel that exposes user settings and coordinates configuration modifications (Theme, colours, refresh).
class SettingsViewModel(
    private val repository: UserPreferencesRepository,
    initialTheme: String = ThemeMode.SYSTEM,
    initialAmoled: Boolean = false,
    initialLightPalette: String = "DEFAULT",
    initialDarkPalette: String = "DEFAULT",
) : ViewModel() {

    init {
        // Migrate legacy configurations to modern options format where applicable.
        viewModelScope.launch {
            when (repository.themeMode.first()) {
                "Material" -> repository.saveThemeMode(ThemeMode.SYSTEM)
                "Amoled" -> {
                    repository.saveThemeMode(ThemeMode.DARK)
                    repository.setUseAmoled(enabled = true)
                }
                "White" -> repository.saveThemeMode(ThemeMode.LIGHT)
            }
        }
    }

    val themeMode: StateFlow<String> = repository.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialTheme)

    val useAmoled: StateFlow<Boolean> = repository.useAmoled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = initialAmoled)

    val lightThemePalette: StateFlow<String> = repository.lightThemePalette
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialLightPalette)

    val darkThemePalette: StateFlow<String> = repository.darkThemePalette
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialDarkPalette)

    val themeTransitionKind: StateFlow<String> = repository.themeTransitionKind
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "WIPE_RIGHT")

    val screenTransitionKind: StateFlow<String> = repository.screenTransitionKind
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "FADE")

    val widgetUsageType: StateFlow<String> = repository.widgetUsageType
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = "DAILY")

    fun setThemeMode(mode: String) {
        viewModelScope.launch {
            repository.saveThemeMode(mode)
        }
    }

    fun setLightThemePalette(paletteKey: String) {
        viewModelScope.launch {
            repository.saveLightThemePalette(paletteKey)
        }
    }

    fun setDarkThemePalette(paletteKey: String) {
        viewModelScope.launch {
            repository.saveDarkThemePalette(paletteKey)
        }
    }

    fun setUseAmoled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setUseAmoled(enabled)
        }
    }

    fun setThemeTransitionKind(kind: String) {
        viewModelScope.launch {
            repository.setThemeTransitionKind(kind)
        }
    }

    fun setScreenTransitionKind(kind: String) {
        viewModelScope.launch {
            repository.setScreenTransitionKind(kind)
        }
    }


    fun setWidgetUsageType(type: String) {
        viewModelScope.launch { repository.setWidgetUsageType(type) }
    }

    val checkUpdatesAutomatically: StateFlow<Boolean> = repository.checkUpdatesAutomatically
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val lastUpdateCheckTime: StateFlow<Long> = repository.lastUpdateCheckTime
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val ignoredUpdateVersion: StateFlow<String> = repository.ignoredUpdateVersion
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val updateNotificationsEnabled: StateFlow<Boolean> = repository.updateNotificationsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val includePreReleases: StateFlow<Boolean> = repository.includePreReleases
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    fun setCheckUpdatesAutomatically(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            repository.setCheckUpdatesAutomatically(enabled)
            UpdateCheckScheduler.schedule(context.applicationContext, enabled && updateNotificationsEnabled.value)
        }
    }

    fun setUpdateNotificationsEnabled(context: Context, enabled: Boolean) {
        viewModelScope.launch {
            repository.setUpdateNotificationsEnabled(enabled)
            UpdateCheckScheduler.schedule(context.applicationContext, enabled && checkUpdatesAutomatically.value)
        }
    }

    fun setIncludePreReleases(enabled: Boolean) {
        viewModelScope.launch {
            repository.setIncludePreReleases(enabled)
        }
    }

    fun setLastUpdateCheckTime(time: Long) {
        viewModelScope.launch {
            repository.setLastUpdateCheckTime(time)
        }
    }

    fun setIgnoredUpdateVersion(version: String) {
        viewModelScope.launch {
            repository.setIgnoredUpdateVersion(version)
        }
    }
}
