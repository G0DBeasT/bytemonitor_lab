package com.godbeast.datamonitor

import android.app.Application
import com.godbeast.datamonitor.di.AppContainer
import com.godbeast.datamonitor.utils.NotificationCleanup

/**
 * Application-wide entry point, including widget and WorkManager process startup.
 * Keep upgrade cleanup here so an old ongoing usage card cannot survive merely
 * because the user has not opened MainActivity yet.
 */
class ByteMonitorApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationCleanup.removeLegacyNotifications(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_MODERATE) {
            com.godbeast.datamonitor.data.history.AppUsageResolver.clearCache()
            com.godbeast.datamonitor.ui.viewmodels.AppDetailViewModel.clearUidsCache()
        }
    }
}
