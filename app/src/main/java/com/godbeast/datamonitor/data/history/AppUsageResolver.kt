package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.NetworkCapabilities
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class AppUsageResult(
    val userList: List<AppUsageInfo>,
    val systemList: List<AppUsageInfo>,
    val wifiDown: Long,
    val wifiUp: Long,
    val cellDown: Long,
    val cellUp: Long,
)

object AppUsageResolver {
    private val iconCache = ConcurrentHashMap<String, ImageBitmap>()

    private data class ResolvedInfo(
        val packageName: String,
        val appName: String,
        val icon: ImageBitmap?,
        val isSystem: Boolean,
        val isProcess: Boolean = false,
    )

    fun cleanAppName(name: String): String {
        return name.replace(Regex("\\s+"), " ").trim()
    }

    private fun resolveUidToInfo(
        context: Context,
        uid: Int,
        packageManager: PackageManager,
        systemIcon: ImageBitmap?
    ): ResolvedInfo {
        when (uid) {
            -2, -4 -> return ResolvedInfo("removed_$uid", context.getString(R.string.label_removed_apps), null, isSystem = true, isProcess = true)
            -3, -5 -> return ResolvedInfo("tethering_$uid", context.getString(R.string.label_tethering), null, isSystem = true, isProcess = true)
            0 -> return ResolvedInfo("root_0", context.getString(R.string.label_root), systemIcon, isSystem = true, isProcess = true)
            1000 -> return ResolvedInfo("android.system_$uid", context.getString(R.string.label_android_system), systemIcon, isSystem = true, isProcess = true)
            1051, 1052 -> return ResolvedInfo("android.dns_$uid", context.getString(R.string.label_dns_resolver), systemIcon, isSystem = true, isProcess = true)
            1020 -> return ResolvedInfo("android.mdns_$uid", context.getString(R.string.label_mdns_responder), systemIcon, isSystem = true, isProcess = true)
            1013 -> return ResolvedInfo("android.media_$uid", context.getString(R.string.label_media_service), systemIcon, isSystem = true, isProcess = true)
            1061, 2904 -> return ResolvedInfo("android.ota_$uid", context.getString(R.string.label_system_update), systemIcon, isSystem = true, isProcess = true)
        }

        val packages = try {
            packageManager.getPackagesForUid(uid)
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }

        if (packages.isNullOrEmpty()) {
            val systemName = try {
                packageManager.getNameForUid(uid)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            } ?: (context.getString(R.string.label_system_processes) + " ($uid)")
            val icon = if (uid < 10000) systemIcon else null
            return ResolvedInfo("uid_$uid", systemName, icon, isSystem = true, isProcess = true)
        }

        var isSystem = uid < 10000
        if (!isSystem) {
            var isUserApp = false
            for (pkg in packages) {
                try {
                    val appInfo = packageManager.getApplicationInfo(pkg, 0)
                    val isSystemPkg = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    val isUpdatedSystem = (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                    val hasLaunchIntent = packageManager.getLaunchIntentForPackage(pkg) != null

                    if (!isSystemPkg || isUpdatedSystem || hasLaunchIntent) {
                        isUserApp = true
                        break
                    }
                } catch (_: Exception) {}
            }
            isSystem = !isUserApp
        }

        for (pkg in packages) {
            val info = try {
                val appInfo = packageManager.getApplicationInfo(pkg, 0)
                val name = packageManager.getApplicationLabel(appInfo).toString()

                val icon = iconCache.getOrPut(pkg) {
                    packageManager.getApplicationIcon(appInfo).toBitmap(width = 96, height = 96).asImageBitmap()
                }

                ResolvedInfo("${pkg}_$uid", name, icon, isSystem)
            } catch (_: Exception) {
                null
            }
            info?.let { return it }
        }

        return ResolvedInfo("${packages[0]}_$uid", packages[0], if (uid < 10000) systemIcon else null, isSystem)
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
            return@withContext AppUsageResult(emptyList(), emptyList(), 0L, 0L, 0L, 0L)
        }

        val networkStatsManager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val packageManager = context.packageManager

        val slices = UsageArchive.appSlicesForWindow(
            context, startTime, endTime, resetHour, resetMinute
        ) { liveStart, liveEnd -> collectLiveDetailed(networkStatsManager, liveStart, liveEnd) }

        val wifiDownMap = mutableMapOf<Int, Long>()
        val wifiUpMap = mutableMapOf<Int, Long>()
        val cellDownMap = mutableMapOf<Int, Long>()
        val cellUpMap = mutableMapOf<Int, Long>()
        slices.forEach { slice ->
            if (slice.wifiRx > 0) wifiDownMap[slice.uid] = slice.wifiRx
            if (slice.wifiTx > 0) wifiUpMap[slice.uid] = slice.wifiTx
            if (slice.cellularRx > 0) cellDownMap[slice.uid] = slice.cellularRx
            if (slice.cellularTx > 0) cellUpMap[slice.uid] = slice.cellularTx
        }

        val allUids = slices.map { it.uid }.toSet()

        val systemIcon = try {
            val appInfo = packageManager.getApplicationInfo("android", 0)
            iconCache.getOrPut("android") {
                packageManager.getApplicationIcon(appInfo).toBitmap(width = 96, height = 96).asImageBitmap()
            }
        } catch (_: Exception) {
            null
        }

        val knownApps = UsageHistoryDb.get(context).knownApps()
        val resolvedInfos = coroutineScope {
            allUids.map { uid ->
                async {
                    val current = resolveUidToInfo(context, uid, packageManager, systemIcon)
                    val remembered = knownApps[uid]
                    val resolved = if (current.packageName == "uid_$uid" && remembered != null) {
                        current.copy(
                            packageName = "${remembered.packageName}_$uid",
                            appName = remembered.label ?: remembered.packageName
                        )
                    } else {
                        current
                    }
                    uid to resolved
                }
            }.awaitAll().toMap()
        }

        val systemApps = mutableListOf<AppUsageInfo>()
        val systemProcesses = mutableListOf<AppUsageInfo>()
        val userList = mutableListOf<AppUsageInfo>()

        allUids.forEach { uid ->
            val wifiDown = wifiDownMap[uid] ?: 0L
            val wifiUp = wifiUpMap[uid] ?: 0L
            val cellDown = cellDownMap[uid] ?: 0L
            val cellUp = cellUpMap[uid] ?: 0L

            val totalDownForApp = wifiDown + cellDown
            val totalUpForApp = wifiUp + cellUp

            val totalWifi = wifiDown + wifiUp
            val totalCell = cellDown + cellUp
            val absoluteTotal = totalWifi + totalCell

            if (absoluteTotal > 0) {
                val info = resolvedInfos[uid] ?: return@forEach

                val appUsage = AppUsageInfo(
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
                    isSystemGroup = false,
                )

                if (info.isSystem) {
                    if (info.isProcess) {
                        systemProcesses.add(appUsage)
                    } else {
                        systemApps.add(appUsage)
                    }
                } else {
                    userList.add(appUsage)
                }
            }
        }

        val finalSystemList = mutableListOf<AppUsageInfo>()
        finalSystemList.addAll(systemApps)

        if (systemProcesses.isNotEmpty()) {
            val totalProcessUsage = systemProcesses.sumOf { it.totalUsage }
            if (totalProcessUsage > 0) {
                val sysIcon = try {
                    val appInfo = packageManager.getApplicationInfo("android", 0)
                    packageManager.getApplicationIcon(appInfo).toBitmap(width = 96, height = 96).asImageBitmap()
                } catch (_: Exception) { null }

                val processGroup = AppUsageInfo(
                    packageName = "system_processes_group",
                    appName = context.getString(R.string.label_system_processes),
                    iconBitmap = sysIcon,
                    totalUsage = totalProcessUsage,
                    downUsage = systemProcesses.sumOf { it.downUsage },
                    upUsage = systemProcesses.sumOf { it.upUsage },
                    wifiUsage = systemProcesses.sumOf { it.wifiUsage },
                    cellUsage = systemProcesses.sumOf { it.cellUsage },
                    wifiDown = systemProcesses.sumOf { it.wifiDown },
                    wifiUp = systemProcesses.sumOf { it.wifiUp },
                    cellDown = systemProcesses.sumOf { it.cellDown },
                    cellUp = systemProcesses.sumOf { it.cellUp },
                    isSystemGroup = false,
                )
                finalSystemList.add(processGroup)
            }
        }

        val totalSystemUsage = finalSystemList.sumOf { it.totalUsage }
        if (totalSystemUsage > 0) {
            val sysIcon = try {
                val appInfo = packageManager.getApplicationInfo("android", 0)
                packageManager.getApplicationIcon(appInfo).toBitmap(width = 96, height = 96).asImageBitmap()
            } catch (_: Exception) { null }

            val systemGroup = AppUsageInfo(
                packageName = "system_group",
                appName = context.getString(R.string.label_system_apps),
                iconBitmap = sysIcon,
                totalUsage = totalSystemUsage,
                downUsage = finalSystemList.sumOf { it.downUsage },
                upUsage = finalSystemList.sumOf { it.upUsage },
                wifiUsage = finalSystemList.sumOf { it.wifiUsage },
                cellUsage = finalSystemList.sumOf { it.cellUsage },
                wifiDown = finalSystemList.sumOf { it.wifiDown },
                wifiUp = finalSystemList.sumOf { it.wifiUp },
                cellDown = finalSystemList.sumOf { it.cellDown },
                cellUp = finalSystemList.sumOf { it.cellUp },
                isSystemGroup = true,
            )
            userList.add(systemGroup)
        }

        val sumWifiDown = wifiDownMap.values.sum()
        val sumWifiUp = wifiUpMap.values.sum()
        val sumCellDown = cellDownMap.values.sum()
        val sumCellUp = cellUpMap.values.sum()

        AppUsageResult(
            userList = userList,
            systemList = finalSystemList,
            wifiDown = sumWifiDown,
            wifiUp = sumWifiUp,
            cellDown = sumCellDown,
            cellUp = sumCellUp
        )
    }
}
