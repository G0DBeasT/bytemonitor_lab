// Utility class providing English data-size formatting for usage values.
package com.godbeast.datamonitor.utils

import java.util.Locale

object SizeFormatter {

    /** English-only byte formatting: B / KB / MB / GB / TB, 2 decimals unless whole. */
    fun format(bytes: Long): String {
        val locale = Locale.ENGLISH
        return when {
            (bytes >= (1024L * 1024L * 1024L * 1024L)) -> {
                val tb = bytes / (1024.0 * 1024.0 * 1024.0 * 1024.0)
                if (tb % 1.0 == 0.0) String.format(locale, "%.0f TB", tb)
                else String.format(locale, "%.2f TB", tb)
            }
            (bytes >= (1024L * 1024L * 1024L)) -> {
                val gb = bytes / (1024.0 * 1024.0 * 1024.0)
                if (gb % 1.0 == 0.0) String.format(locale, "%.0f GB", gb)
                else String.format(locale, "%.2f GB", gb)
            }
            (bytes >= (1024L * 1024L)) -> {
                val mb = bytes / (1024.0 * 1024.0)
                if (mb % 1.0 == 0.0) String.format(locale, "%.0f MB", mb)
                else String.format(locale, "%.2f MB", mb)
            }
            (bytes >= 1024L) -> {
                val kb = bytes / 1024.0
                if (kb % 1.0 == 0.0) String.format(locale, "%.0f KB", kb)
                else String.format(locale, "%.2f KB", kb)
            }
            else -> String.format(locale, "%d B", bytes)
        }
    }
}

object PermissionHelper {
    @Suppress("DEPRECATION")
    fun hasUsageAccess(context: android.content.Context): Boolean {
        val appOps = context.getSystemService(android.content.Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        val mode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName
            )
        } else {
            appOps.checkOpNoThrow(
                android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(),
                context.packageName
            )
        }
        return mode == android.app.AppOpsManager.MODE_ALLOWED
    }
}
