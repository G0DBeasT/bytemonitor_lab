// Upgrade cleanup only. ByteMonitor has no ongoing-notification feature.
// Remove the legacy usage service's notification and channels without touching
// unrelated alerts, including any ordinary alerts added by future features.
package com.godbeast.datamonitor.utils

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

object NotificationCleanup {

    private const val LEGACY_NOTIFICATION_ID = 1
    private const val LEGACY_SERVICE_CLASS =
        "com.godbeast.datamonitor.service.NetworkMonitoringService"

    private val LEGACY_CHANNELS = listOf(
        "USAGE_MONITOR_V1",
        "NetworkMonitoringActive",
        "NetworkMonitoringActive_HIGH",
        "NetworkMonitoringActive_LOW",
        "SPEED_METER_V2_HIGH", "SPEED_METER_V2_DEFAULT",
        "SPEED_METER_V3_HIGH", "SPEED_METER_V3_DEFAULT",
        "SPEED_METER_V4_HIGH", "SPEED_METER_V4_DEFAULT",
        "SPEED_METER_V5_HIGH", "SPEED_METER_V5_DEFAULT",
        "SPEED_METER_V6_HIGH", "SPEED_METER_V6_DEFAULT",
        "SPEED_METER_V7_HIGH", "SPEED_METER_V7_DEFAULT"
    )

    // Process startup, boot and package replacement can all request cleanup.
    // Do the work once per process, but retry on a later entry if it failed.
    private var cleanupSucceeded = false

    /**
     * Stops the removed service if an old installation left it running, cancels
     * its exact notification ID, and deletes only its known legacy channels.
     * Never calls cancelAll(): ordinary, dismissible alerts must remain usable.
     * No notification permission is needed to cancel/delete the app's own items.
     */
    @Synchronized
    fun removeLegacyNotifications(context: Context) {
        if (cleanupSucceeded) return

        val appContext = context.applicationContext ?: context
        var succeeded = true

        // The class is intentionally referenced by name: it no longer exists in
        // this project. This is a stop-only migration path, never a service start.
        try {
            appContext.stopService(
                Intent().setComponent(ComponentName(appContext, LEGACY_SERVICE_CLASS))
            )
        } catch (_: Exception) {
            succeeded = false
        }

        try {
            val manager = appContext.getSystemService(NotificationManager::class.java)
            if (manager != null) {
                manager.cancel(LEGACY_NOTIFICATION_ID)
                LEGACY_CHANNELS.forEach { channel ->
                    try {
                        manager.deleteNotificationChannel(channel)
                    } catch (_: Exception) {
                        succeeded = false
                    }
                }
            } else {
                succeeded = false
            }
        } catch (_: Exception) {
            succeeded = false
        }

        cleanupSucceeded = succeeded
    }
}
