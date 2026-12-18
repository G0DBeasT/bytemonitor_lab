package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.utils.toSquareAppIconBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

data class AppUsageResult(
    val apps: List<AppUsageInfo>,
    val wifiDown: Long,
    val wifiUp: Long,
    val cellDown: Long,
    val cellUp: Long,
)

object AppUsageResolver {
    // Coalesce duplicate cache misses without serializing unrelated packages.
    private val lookupDispatcher = Dispatchers.IO.limitedParallelism(4)
    private val uidLocks = Array(32) { Any() }
    private val iconLocks = Array(32) { Any() }
    private val iconCache = LruCache<String, ImageBitmap>(100)
    private val resolvedUidCache = LruCache<Int, ResolvedInfo>(256)
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun clearCache() {
        iconCache.evictAll()
        resolvedUidCache.evictAll()
    }

    private data class ResolvedInfo(
        val packageName: String,
        val appName: String,
        val icon: ImageBitmap?,
    )

    private fun getAppInfoCompat(packageManager: PackageManager, pkg: String): ApplicationInfo {
        val flags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(pkg, flags)
            }
        } catch (_: Exception) {
            packageManager.getApplicationInfo(pkg, 0)
        }
    }

    fun cleanAppName(name: String): String {
        return name.replace(WHITESPACE_REGEX, " ").trim()
    }

    private fun resolveUidToInfo(
        context: Context,
        uid: Int,
        packageManager: PackageManager,
        systemIcon: ImageBitmap?
    ): ResolvedInfo {
        resolvedUidCache.get(uid)?.let { return it }
        return synchronized(uidLocks[uid and 31]) {
            resolvedUidCache.get(uid) ?: resolveUidToInfoInternal(context, uid, packageManager, systemIcon)
                .also { resolvedUidCache.put(uid, it) }
        }
    }

    private inline fun cachedIcon(pkg: String, load: () -> ImageBitmap): ImageBitmap {
        iconCache.get(pkg)?.let { return it }
        return synchronized(iconLocks[pkg.hashCode() and 31]) {
            iconCache.get(pkg) ?: load().also { iconCache.put(pkg, it) }
        }
    }

    private fun resolveUidToInfoInternal(
        context: Context,
        uid: Int,
        packageManager: PackageManager,
        systemIcon: ImageBitmap?
    ): ResolvedInfo {
        when (uid) {
            -2, -4 -> return ResolvedInfo("removed_apps", context.getString(R.string.label_removed_apps), null)
            -3, -5 -> return ResolvedInfo("tethering", context.getString(R.string.label_tethering), null)
            0 -> return ResolvedInfo("root_0", context.getString(R.string.label_root), systemIcon)
            1000 -> return ResolvedInfo("android.system", context.getString(R.string.label_android_system), systemIcon)
            1051, 1052 -> return ResolvedInfo("android.dns", context.getString(R.string.label_dns_resolver), systemIcon)
            1020 -> return ResolvedInfo("android.mdns", context.getString(R.string.label_mdns_responder), systemIcon)
            1021 -> return ResolvedInfo("android.gps", context.getString(R.string.label_gps_service), systemIcon)
            1013 -> return ResolvedInfo("android.media", context.getString(R.string.label_media_service), systemIcon)
            1061, 2904 -> return ResolvedInfo("android.ota", context.getString(R.string.label_system_update), systemIcon)
        }

        val packages = try {
            packageManager.getPackagesForUid(uid)
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }

        if (packages.isNullOrEmpty()) {
            val nameForUid = try {
                packageManager.getNameForUid(uid)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            }

            val lower = nameForUid?.lowercase() ?: ""
            if (lower.contains("tethering") || lower.contains("hotspot") || lower.contains("nat")) {
                return ResolvedInfo("tethering", context.getString(R.string.label_tethering), null)
            }
            if (lower.contains("removed") || lower.contains("deleted")) {
                return ResolvedInfo("removed_apps", context.getString(R.string.label_removed_apps), null)
            }

            // UIDs >= 10000 belong to user-installed apps. If no package is present, the app was uninstalled.
            if (uid >= 10000) {
                return ResolvedInfo("removed_apps", context.getString(R.string.label_removed_apps), null)
            }

            // Merge all unnamed OS/kernel/OEM UIDs (< 10000) into a single "System processes" row
            // so their bytes and UIDs accumulate into one row and one combined AppDetailScreen graph.
            return if (!nameForUid.isNullOrBlank()) {
                ResolvedInfo("sys_$uid", nameForUid, systemIcon)
            } else {
                ResolvedInfo("sys_processes", context.getString(R.string.label_system_processes), systemIcon)
            }
        }

        val orderedPackages = if (packages.size > 1) {
            packages.sortedByDescending { pkg ->
                try { packageManager.getLaunchIntentForPackage(pkg) != null } catch (_: Exception) { false }
            }
        } else {
            packages.toList()
        }

        for (pkg in orderedPackages) {
            val info = try {
                val appInfo = getAppInfoCompat(packageManager, pkg)
                val name = packageManager.getApplicationLabel(appInfo).toString()

                val icon = cachedIcon(pkg) {
                    packageManager.getApplicationIcon(appInfo).toSquareAppIconBitmap(96).asImageBitmap()
                }
                ResolvedInfo(pkg, name, icon)
            } catch (_: Exception) {
                null
            }
            info?.let { return it }
        }

        return ResolvedInfo(orderedPackages[0], orderedPackages[0], if (uid < 10000) systemIcon else null)
    }

    private fun collectLiveDetailed(
        manager: NetworkStatsManager,
        startTime: Long,
        endTime: Long
    ): Map<Int, LongArray> {
        val result = HashMap<Int, LongArray>()

        fun collect(transportType: Int, slot: Int) {
            var stats: NetworkStats? = null
            try {
                stats = manager.querySummary(transportType, null, startTime, endTime)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    if (bucket.uid == -1) continue
                    val entry = result.getOrPut(bucket.uid) { LongArray(4) }
                    entry[slot * 2] += bucket.rxBytes
                    entry[slot * 2 + 1] += bucket.txBytes
                }
            } catch (_: Exception) {
            } finally {
                try { stats?.close() } catch (_: Exception) {}
            }
        }

        collect(NetworkCapabilities.TRANSPORT_CELLULAR, 0)
        collect(NetworkCapabilities.TRANSPORT_WIFI, 1)
        return result
    }

    suspend fun resolveAppUsageList(
        context: Context,
        startTime: Long,
        endTime: Long,
        resetHour: Int,
        resetMinute: Int
    ): AppUsageResult = withContext(Dispatchers.IO) {
        if (endTime <= startTime || endTime <= 0L) {
            return@withContext AppUsageResult(emptyList(), 0L, 0L, 0L, 0L)
        }

        val networkStatsManager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val packageManager = context.packageManager

        val slices = UsageArchive.appSlicesForWindow(
            context, startTime, endTime, resetHour, resetMinute
        ) { liveStart, liveEnd -> collectLiveDetailed(networkStatsManager, liveStart, liveEnd) }

        if (slices.isEmpty()) return@withContext AppUsageResult(emptyList(), 0L, 0L, 0L, 0L)

        val systemIcon = try {
            cachedIcon("android") {
                val info = packageManager.getApplicationInfo("android", 0)
                packageManager.getApplicationIcon(info).toSquareAppIconBitmap(96).asImageBitmap()
            }
        } catch (_: Exception) {
            null
        }

        val knownApps by lazy { UsageHistoryDb.get(context).knownApps() }
        val resolvedInfos = coroutineScope {
            slices.map { slice ->
                async(lookupDispatcher) {
                    val uid = slice.uid
                    val current = resolveUidToInfo(context, uid, packageManager, systemIcon)
                    val remembered = if (current.packageName.startsWith("sys_") &&
                        current.packageName != "sys_processes"
                    ) knownApps[uid] else null
                    if (remembered != null) {
                        current.copy(
                            packageName = remembered.packageName,
                            appName = remembered.label ?: remembered.packageName,
                        )
                    } else current
                }
            }.awaitAll()
        }
        val allAppsMap = mutableMapOf<String, AppUsageInfo>()

        var totalWifiDown = 0L
        var totalWifiUp = 0L
        var totalCellDown = 0L
        var totalCellUp = 0L
        slices.forEachIndexed { index, slice ->
            val uid = slice.uid
            val wifiDown = slice.wifiRx.coerceAtLeast(0L)
            val wifiUp = slice.wifiTx.coerceAtLeast(0L)
            val cellDown = slice.cellularRx.coerceAtLeast(0L)
            val cellUp = slice.cellularTx.coerceAtLeast(0L)
            totalWifiDown += wifiDown
            totalWifiUp += wifiUp
            totalCellDown += cellDown
            totalCellUp += cellUp

            val totalDownForApp = wifiDown + cellDown
            val totalUpForApp = wifiUp + cellUp
            val totalWifi = wifiDown + wifiUp
            val totalCell = cellDown + cellUp
            val absoluteTotal = totalWifi + totalCell

            if (absoluteTotal > 0) {
                val info = resolvedInfos[index]
                val existing = allAppsMap[info.packageName]
                allAppsMap[info.packageName] = if (existing == null) {
                    AppUsageInfo(
                        packageName = info.packageName,
                        appName = cleanAppName(info.appName),
                        iconBitmap = info.icon,
                        totalUsage = absoluteTotal,
                        downUsage = totalDownForApp,
                        upUsage = totalUpForApp,
                        wifiUsage = totalWifi,
                        cellUsage = totalCell,
                        wifiDown = wifiDown,
                        wifiUp = wifiUp,
                        cellDown = cellDown,
                        cellUp = cellUp,
                        uids = setOf(uid),
                    )
                } else {
                    existing.copy(
                        totalUsage = existing.totalUsage + absoluteTotal,
                        downUsage = existing.downUsage + totalDownForApp,
                        upUsage = existing.upUsage + totalUpForApp,
                        wifiUsage = existing.wifiUsage + totalWifi,
                        cellUsage = existing.cellUsage + totalCell,
                        wifiDown = existing.wifiDown + wifiDown,
                        wifiUp = existing.wifiUp + wifiUp,
                        cellDown = existing.cellDown + cellDown,
                        cellUp = existing.cellUp + cellUp,
                        iconBitmap = existing.iconBitmap ?: info.icon,
                        uids = existing.uids + uid,
                    )
                }
            }
        }

        val unifiedList = allAppsMap.values.sortedByDescending { it.totalUsage }

        AppUsageResult(
            apps = unifiedList,
            wifiDown = totalWifiDown,
            wifiUp = totalWifiUp,
            cellDown = totalCellDown,
            cellUp = totalCellUp
        )
    }
}
