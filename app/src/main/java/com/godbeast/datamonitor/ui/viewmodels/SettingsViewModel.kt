package com.godbeast.datamonitor.ui.viewmodels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.update.UpdateCheckScheduler
import com.godbeast.datamonitor.ui.theme.AppTheme
import com.godbeast.datamonitor.ui.theme.ThemeMode
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// ViewModel that exposes user settings and coordinates configuration modifications (Theme, colours, refresh).
class SettingsViewModel(
    private val repository: UserPreferencesRepository,
    initialTheme: String = ThemeMode.SYSTEM,
    initialAmoled: Boolean = false,
    initialAppTheme: String = AppTheme.DEFAULT.key,
) : ViewModel() {

    init {
        // Migrate legacy configurations to modern options format where applicable.
        viewModelScope.launch {
            when (repository.rawThemeMode.first()) {
                "Material" -> repository.saveThemeMode(ThemeMode.SYSTEM)
                "Dynamic" -> {
                    repository.saveThemeMode(ThemeMode.SYSTEM)
                    repository.saveAppTheme(AppTheme.DYNAMIC.key)
                }
                "Amoled" -> {
                    repository.saveThemeMode(ThemeMode.DARK)
                    repository.setUseAmoled(enabled = true)
                }
                "White" -> repository.saveThemeMode(ThemeMode.LIGHT)
            }
        }
    }

    private val mode = ThemePreference(viewModelScope, initialTheme, repository.themeMode, repository::saveThemeMode)
    private val amoled = ThemePreference(viewModelScope, initialAmoled, repository.useAmoled, repository::setUseAmoled)
    private val palette = ThemePreference(viewModelScope, initialAppTheme, repository.appTheme, repository::saveAppTheme)

    val themeMode: StateFlow<String> = mode.state
    val useAmoled: StateFlow<Boolean> = amoled.state
    val appTheme: StateFlow<String> = palette.state

    val themeTransitionKind: StateFlow<String> = repository.themeTransitionKind
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "WIPE_RIGHT")

    val screenTransitionKind: StateFlow<String> = repository.screenTransitionKind
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "FADE")

    val widgetUsageType: StateFlow<String> = repository.widgetUsageType
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), initialValue = "DAILY")

    fun setThemeMode(mode: String) = this.mode.set(ThemeMode.normalize(mode))

    fun setAppTheme(themeKey: String) = palette.set(AppTheme.fromKey(themeKey).key)

    fun setUseAmoled(enabled: Boolean) = amoled.set(enabled)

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

/** Main-thread state for a theme option. Older DataStore emissions must never undo a newer tap. */
internal class ThemePreference<T>(
    private val scope: CoroutineScope,
    initial: T,
    private val stored: Flow<T>,
    private val save: suspend (T) -> Unit,
) {
    private val current = MutableStateFlow(initial)
    val state = current.asStateFlow()
    private var pendingWrites = 0
    private var observer = observe()

    private fun observe() = scope.launch {
        stored.collect { current.value = it }
    }

    fun set(value: T) {
        current.value = value
        if (pendingWrites++ == 0) observer.cancel()
        scope.launch {
            try {
                save(value)
            } catch (_: IOException) {
                // Resubscribing below restores the persisted value if writing failed.
            } finally {
                if (--pendingWrites == 0) observer = observe()
            }
        }
    }
}
