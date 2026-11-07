package com.godbeast.datamonitor

import android.app.Application
import com.godbeast.datamonitor.utils.NotificationCleanup

/**
 * Application-wide entry point, including widget and WorkManager process startup.
 * Keep upgrade cleanup here so an old ongoing usage card cannot survive merely
 * because the user has not opened MainActivity yet.
 */
class ByteMonitorApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationCleanup.removeLegacyNotifications(this)
    }
}
