package com.godbeast.datamonitor.data.network

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Aggregated rx/tx byte split across cellular and Wi-Fi transports.
 */
data class UsageSplit(
    val mobileDown: Long = 0L,
    val mobileUp: Long = 0L,
    val wifiDown: Long = 0L,
    val wifiUp: Long = 0L,
) {
    val mobileTotal: Long get() = mobileDown + mobileUp
    val wifiTotal: Long get() = wifiDown + wifiUp
    val totalDown: Long get() = mobileDown + wifiDown
    val totalUp: Long get() = mobileUp + wifiUp
    val grandTotal: Long get() = mobileTotal + wifiTotal
}

data class SplitBucketArrays(
    val mobileDown: LongArray,
    val mobileUp: LongArray,
    val wifiDown: LongArray,
    val wifiUp: LongArray,
)

/**
 * Centralized [NetworkStatsManager] data source for device-level and per-UID queries.
 * Uses single-pass window queries and [AutoCloseable.use] to minimize Binder IPC and cursor leaks.
 */
class NetworkStatsDataSource(context: Context) {
    private val appContext = context.applicationContext
    private val statsManager by lazy {
        appContext.getSystemService(NetworkStatsManager::class.java)
    }

    suspend fun queryDeviceSplitArray(startTime: Long, endTime: Long): LongArray = withContext(Dispatchers.IO) {
        val cellular = statsManager?.deviceSummary(NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime)
        val wifi = statsManager?.deviceSummary(NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime)
        longArrayOf(cellular?.get(0) ?: 0, cellular?.get(1) ?: 0, wifi?.get(0) ?: 0, wifi?.get(1) ?: 0)
    }

    /** Suspend wrapper returning [UsageSplit] over `[startTime, endTime]`. */
    suspend fun queryDeviceSplit(startTime: Long, endTime: Long): UsageSplit = withContext(Dispatchers.IO) {
        val arr = queryDeviceSplitArray(startTime, endTime)
        UsageSplit(mobileDown = arr[0], mobileUp = arr[1], wifiDown = arr[2], wifiUp = arr[3])
    }

    /**
     * Queries [NetworkStatsManager.queryDetails] once per transport across `[windowStart, windowEndExclusive)`
     * and pro-rates overlapping buckets into [starts] slots (2 Binder calls instead of 48).
     * Prefers [NetworkStats.Bucket.UID_ALL] when emitted by the OS, and skips coarse aggregates `> maxBucketSpanMs`.
     */
    suspend fun queryDeviceWindowBuckets(
        starts: List<Long>,
        windowStart: Long,
        windowEndExclusive: Long,
        maxBucketSpanMs: Long = HOURLY_BUCKET_LIMIT_MS,
    ): SplitBucketArrays = withContext(Dispatchers.IO) {
        val manager = statsManager
        val count = starts.size
        val mobileDown = LongArray(count)
        val mobileUp = LongArray(count)
        val wifiDown = LongArray(count)
        val wifiUp = LongArray(count)
        if (manager == null || count == 0 || windowEndExclusive <= windowStart) {
            return@withContext SplitBucketArrays(mobileDown, mobileUp, wifiDown, wifiUp)
        }

        fun accumulateTransport(transport: Int, downOut: LongArray, upOut: LongArray) {
            val uidAllDown = LongArray(count)
            val uidAllUp = LongArray(count)
            val sumUidDown = LongArray(count)
            val sumUidUp = LongArray(count)
            try {
                manager.queryDetails(
                    transport, null, (windowStart - maxBucketSpanMs).coerceAtLeast(0), windowEndExclusive + maxBucketSpanMs,
                ).use { stats ->
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket() && stats.getNextBucket(bucket)) {
                        val all = bucket.uid == NetworkStats.Bucket.UID_ALL
                        bucket.forEachSlot(starts, windowStart, windowEndExclusive, maxBucketSpanMs) { i, rx, tx ->
                            if (all) {
                                uidAllDown[i] += rx
                                uidAllUp[i] += tx
                            } else {
                                sumUidDown[i] += rx
                                sumUidUp[i] += tx
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                return
            }
            for (i in 0 until count) {
                val all = uidAllDown[i] + uidAllUp[i] > 0L
                downOut[i] = if (all) uidAllDown[i] else sumUidDown[i]
                upOut[i] = if (all) uidAllUp[i] else sumUidUp[i]
            }
        }

        accumulateTransport(NetworkCapabilities.TRANSPORT_CELLULAR, mobileDown, mobileUp)
        accumulateTransport(NetworkCapabilities.TRANSPORT_WIFI, wifiDown, wifiUp)
        return@withContext SplitBucketArrays(mobileDown, mobileUp, wifiDown, wifiUp)
    }

    /** Use the same padded time bounds for per-app hourly bars as for Home. */
    suspend fun queryAppWindowBuckets(
        starts: List<Long>,
        windowStart: Long,
        windowEnd: Long,
        uids: Set<Int>,
        maxBucketSpanMs: Long = HOURLY_BUCKET_LIMIT_MS,
    ): Array<LongArray> = withContext(Dispatchers.IO) {
        val result = Array(starts.size) { LongArray(4) }
        if (windowEnd <= windowStart || uids.isEmpty() || starts.isEmpty()) return@withContext result
        val manager = statsManager ?: return@withContext result
        val pad = maxBucketSpanMs
        fun collectTransport(transport: Int, offset: Int) {
            val bucket = NetworkStats.Bucket()
            try {
                val from = (windowStart - pad).coerceAtLeast(0)
                val until = windowEnd + pad
                val query = if (uids.size == 1) {
                    manager.queryDetailsForUid(transport, null, from, until, uids.first())
                } else {
                    manager.queryDetails(transport, null, from, until)
                }
                query.use { stats ->
                    while (stats.hasNextBucket() && stats.getNextBucket(bucket)) {
                        if (bucket.uid !in uids) continue
                        bucket.forEachSlot(starts, windowStart, windowEnd, pad) { i, rx, tx ->
                            result[i][offset] += rx
                            result[i][offset + 1] += tx
                        }
                    }
                }
            } catch (_: Exception) {
                // Keep any buckets already received and query the other transport independently.
                return
            }
        }
        collectTransport(NetworkCapabilities.TRANSPORT_CELLULAR, 0)
        collectTransport(NetworkCapabilities.TRANSPORT_WIFI, 2)
        result
    }
}
