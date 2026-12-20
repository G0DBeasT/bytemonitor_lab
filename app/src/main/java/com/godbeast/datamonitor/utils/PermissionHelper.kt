package com.godbeast.datamonitor.utils

import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri

/**
 * Permission checks and Settings intents for Usage Access (`PACKAGE_USAGE_STATS`)
 * and Android 15+ Enhanced Confirmation Mode (Restricted Settings) recovery.
 */
object PermissionHelper {
    private const val PLAY_STORE_PACKAGE = "com.android.vending"

    @Suppress("DEPRECATION")
    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName,
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    internal fun openLocationSettings(context: Context) =
        openSettings(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

    internal fun openSettings(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Some devices omit individual Settings pages.
        } catch (_: SecurityException) {
            // Device policy can restrict access to Settings.
        }
    }

    /**
     * Returns true on Android 15 (API 35)+ when the app was likely sideloaded
     * outside Google Play and may be blocked by Enhanced Confirmation Mode (ECM)
     * when granting Usage Access.
     */
    fun mayBeRestrictedByAndroid15Ecm(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
        return runCatching {
            val info = context.packageManager.getInstallSourceInfo(context.packageName)
            val installer = info.installingPackageName
            val source = info.packageSource
            installer != PLAY_STORE_PACKAGE ||
                source == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE ||
                source == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE
        }.getOrDefault(true)
    }

    /**
     * Opens ByteMonitor's Usage Access detail screen directly when supported by the OEM,
     * falling back to the general Usage Access app list otherwise.
     */
    fun buildUsageAccessIntent(context: Context): Intent {
        val direct = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = "package:${context.packageName}".toUri()
        }
        return if (direct.resolveActivity(context.packageManager) != null) {
            direct
        } else {
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        }
    }

    /**
     * Opens ByteMonitor's App Info screen where the user can tap
     * "⋮ → Allow restricted settings" after triggering the OS block once.
     */
    fun buildAppInfoIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${context.packageName}".toUri()
        }
}
