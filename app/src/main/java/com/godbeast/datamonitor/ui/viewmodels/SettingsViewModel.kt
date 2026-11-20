package com.godbeast.datamonitor.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.data.UserPreferencesRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

object ThemeMode {
    const val SYSTEM = "System"
    const val LIGHT = "Light"
    const val DARK = "Dark"
}

// ViewModel that exposes user settings and coordinates configuration modifications (Theme, colours, refresh).
class SettingsViewModel(
    private val repository: UserPreferencesRepository,
    initialTheme: String = ThemeMode.SYSTEM,
    initialMaterialYou: Boolean = true,
    initialAmoled: Boolean = false,
    initialAccent: Long? = null,
    initialLightPalette: String = "DEFAULT",
    initialDarkPalette: String = "DEFAULT",
) : ViewModel() {

    init {
        // Migrate legacy configurations to modern options format where applicable.
        viewModelScope.launch {
            when (repository.themeMode.first()) {
                "Material" -> {
                    repository.saveThemeMode(ThemeMode.SYSTEM)
                    repository.setUseMaterialYou(enabled = true)
                }
                "Amoled" -> {
                    repository.saveThemeMode(ThemeMode.DARK)
                    repository.setUseAmoled(enabled = true)
                    repository.setUseMaterialYou(enabled = false)
                }
                "White" -> {
                    repository.saveThemeMode(ThemeMode.LIGHT)
                    repository.setUseMaterialYou(enabled = false)
                }
            }
        }
    }

    val accentColor: StateFlow<Long?> = repository.accentColor
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialAccent)

    val themeMode: StateFlow<String> = repository.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialTheme)

    val useMaterialYou: StateFlow<Boolean> = repository.useMaterialYou
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = initialMaterialYou)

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

    val widgetUpdateInterval: StateFlow<Int> = repository.widgetUpdateInterval
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = 30)

    val liveRefreshSeconds: StateFlow<Int> = repository.liveRefreshSeconds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = 3)

    fun setAccentColor(color: Long?) {
        viewModelScope.launch {
            repository.setAccentColor(color)
        }
    }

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

    fun setUseMaterialYou(enabled: Boolean) {
        viewModelScope.launch {
            repository.setUseMaterialYou(enabled)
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

    fun setWidgetUpdateInterval(interval: Int) {
        viewModelScope.launch { repository.setWidgetUpdateInterval(interval) }
    }

    fun setLiveRefreshSeconds(seconds: Int) {
        viewModelScope.launch { repository.setLiveRefreshSeconds(seconds) }
    }

    val checkUpdatesAutomatically: StateFlow<Boolean> = repository.checkUpdatesAutomatically
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    val lastUpdateCheckTime: StateFlow<Long> = repository.lastUpdateCheckTime
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val ignoredUpdateVersion: StateFlow<String> = repository.ignoredUpdateVersion
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    fun setCheckUpdatesAutomatically(enabled: Boolean) {
        viewModelScope.launch {
            repository.setCheckUpdatesAutomatically(enabled)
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
