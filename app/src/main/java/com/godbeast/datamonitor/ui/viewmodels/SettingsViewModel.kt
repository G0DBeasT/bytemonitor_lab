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

// ViewModel that exposes user settings and coordinates configuration modifications (Theme, Language).
class SettingsViewModel(
    private val repository: UserPreferencesRepository,
    initialTheme: String = ThemeMode.SYSTEM,
    initialMaterialYou: Boolean = true,
    initialAmoled: Boolean = false,
    initialAccent: Long? = null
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

    val monitoringEnabled: StateFlow<Boolean?> = repository.monitoringEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val accentColor: StateFlow<Long?> = repository.accentColor
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialAccent)

    val themeMode: StateFlow<String> = repository.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialTheme)

    val useMaterialYou: StateFlow<Boolean> = repository.useMaterialYou
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = initialMaterialYou)

    val useAmoled: StateFlow<Boolean> = repository.useAmoled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = initialAmoled)

    val themeTransitionKind: StateFlow<String> = repository.themeTransitionKind
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "WIPE_RIGHT")

    val screenTransitionKind: StateFlow<String> = repository.screenTransitionKind
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "FADE")

    val resetTimeHour: StateFlow<Int> = repository.resetTimeHour
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val resetTimeMinute: StateFlow<Int> = repository.resetTimeMinute
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val monthlyResetDay: StateFlow<Int> = repository.monthlyResetDay
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1)

    val language: StateFlow<String> = repository.language
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val widgetUsageType: StateFlow<String> = repository.widgetUsageType
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = "DAILY")

    val widgetUpdateInterval: StateFlow<Int> = repository.widgetUpdateInterval
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = 30)

    fun toggleMonitoring(enabled: Boolean) {
        viewModelScope.launch {
            repository.setMonitoringEnabled(enabled)
        }
    }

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

    fun setResetTime(hour: Int, minute: Int) {
        viewModelScope.launch { repository.setResetTime(hour, minute) }
    }

    fun setMonthlyResetDay(day: Int) {
        viewModelScope.launch { repository.setMonthlyResetDay(day) }
    }

    fun setLanguage(languageCode: String) {
        viewModelScope.launch {
            repository.setLanguage(languageCode)
        }
    }

    fun setWidgetUsageType(type: String) {
        viewModelScope.launch { repository.setWidgetUsageType(type) }
    }

    fun setWidgetUpdateInterval(interval: Int) {
        viewModelScope.launch { repository.setWidgetUpdateInterval(interval) }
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
