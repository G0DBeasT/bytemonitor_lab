package com.godbeast.datamonitor.di

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.data.network.NetworkStatsDataSource
import com.godbeast.datamonitor.data.speedtest.SpeedTestHistoryStore

/**
 * Lightweight application-scoped dependency container.
 * Keeps startup fast and contributor setup simple without code-gen DI frameworks.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val preferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(appContext)
    }

    val historyDb: UsageHistoryDb by lazy {
        UsageHistoryDb.get(appContext)
    }

    val networkStatsDataSource: NetworkStatsDataSource by lazy {
        NetworkStatsDataSource(appContext)
    }

    val speedTestHistoryStore: SpeedTestHistoryStore by lazy {
        SpeedTestHistoryStore(appContext)
    }
}

/**
 * Concise factory helper to eliminate repetitive anonymous [ViewModelProvider.Factory] blocks.
 */
inline fun <reified VM : ViewModel> viewModelFactory(
    crossinline creator: () -> VM,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(VM::class.java)) {
            "Unexpected ViewModel class: ${modelClass.name}"
        }
        return creator() as T
    }
}
