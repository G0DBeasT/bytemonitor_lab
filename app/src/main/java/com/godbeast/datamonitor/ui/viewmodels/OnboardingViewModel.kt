package com.godbeast.datamonitor.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.data.UserPreferencesRepository
import kotlinx.coroutines.launch

// ViewModel managing the onboarding setup sequence and baseline configuration.
class OnboardingViewModel(
    private val repository: UserPreferencesRepository,
) : ViewModel() {
    
    // Completes onboarding by saving state and logging the baseline version code.
    // Monitoring itself is permanent and starts automatically; there is nothing to enable.
    fun completeOnboarding() {
        viewModelScope.launch {
            repository.setOnboardingCompleted(completed = true)
            repository.updateLastVersionCode(com.godbeast.datamonitor.BuildConfig.VERSION_CODE)
        }
    }
}
