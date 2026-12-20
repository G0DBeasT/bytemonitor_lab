package com.godbeast.datamonitor

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.godbeast.datamonitor.data.history.AppUsageResolver
import com.godbeast.datamonitor.data.history.ArchiveIdentityCache
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.di.AppContainer
import com.godbeast.datamonitor.ui.viewmodels.AppDetailViewModel
import com.godbeast.datamonitor.utils.NotificationCleanup

/**
 * Application-wide entry point, including widget and WorkManager process startup.
 * Keep upgrade cleanup here so an old ongoing usage card cannot survive merely
 * because the user has not opened MainActivity yet.
 */
class ByteMonitorApplication : Application() {
    lateinit var container: AppContainer
        private set

    private var startedActivityCount = 0

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationCleanup.removeLegacyNotifications(this)

        // Android can reattribute historical traffic on uninstall and reuse the UID later.
        ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                ArchiveIdentityCache.clear()
                AppUsageResolver.clearCache()
                AppDetailViewModel.clearUidsCache()
                UsageArchive.invalidateClosedWindows()
            }
        }, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }, ContextCompat.RECEIVER_NOT_EXPORTED)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivityCount++
                isAppInForeground = true
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
                // A configuration change briefly stops the old activity before its replacement starts.
                isAppInForeground = startedActivityCount > 0 || activity.isChangingConfigurations
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Older Android releases still send this level. Keep the original eviction threshold.
        @Suppress("DEPRECATION")
        if (level >= TRIM_MEMORY_MODERATE) {
            AppUsageResolver.clearCache()
            AppDetailViewModel.clearUidsCache()
        }
    }

    companion object {
        @Volatile
        var isAppInForeground: Boolean = false
            private set
    }
}
