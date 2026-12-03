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

/**
 * Centralized [NetworkStatsManager] data source for device-level and per-UID queries.
 * Uses single-pass window queries and [AutoCloseable.use] to minimize Binder IPC and cursor leaks.
 */
class NetworkStatsDataSource(context: Context) {
    private val statsManager =
        context.applicationContext.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager

    /**
     * Queries rx/tx bytes for a single [transportType] over `[startTime, endTime]`.
     * Returns `[rx, tx]`.
     */
    fun querySummarySplit(
        transportType: Int,
        startTime: Long,
        endTime: Long,
        maxBucketSpanMs: Long = Long.MAX_VALUE,
    ): LongArray {
        if (endTime <= startTime) return longArrayOf(0L, 0L)
        var rx = 0L
        var tx = 0L
        runCatching {
            statsManager.querySummary(transportType, null, startTime, endTime).use { stats ->
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val span = bucket.endTimeStamp - bucket.startTimeStamp
                    if (span <= 0L || span > maxBucketSpanMs) continue
                    rx += bucket.rxBytes
                    tx += bucket.txBytes
                }
            }
        }
        return longArrayOf(rx, tx)
    }

    /**
     * Queries combined cellular + Wi-Fi device split over `[startTime, endTime]`.
     * Returns `[cellRx, cellTx, wifiRx, wifiTx]`.
     */
    fun queryDeviceSplitArray(
        startTime: Long,
        endTime: Long,
        maxBucketSpanMs: Long = Long.MAX_VALUE,
    ): LongArray {
        if (endTime <= startTime) return LongArray(4)
        val cellular = querySummarySplit(NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime, maxBucketSpanMs)
        val wifi = querySummarySplit(NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime, maxBucketSpanMs)
        return longArrayOf(cellular[0], cellular[1], wifi[0], wifi[1])
    }

    /** Suspend wrapper returning [UsageSplit] over `[startTime, endTime]`. */
    suspend fun queryDeviceSplit(startTime: Long, endTime: Long): UsageSplit = withContext(Dispatchers.IO) {
        val arr = queryDeviceSplitArray(startTime, endTime)
        UsageSplit(mobileDown = arr[0], mobileUp = arr[1], wifiDown = arr[2], wifiUp = arr[3])
    }

    /**
     * Queries live rx/tx split for [uids] over `[startTime, endTime]`.
     * Returns `[cellRx, cellTx, wifiRx, wifiTx]`.
     */
    fun queryAppLiveSplit(startTime: Long, endTime: Long, uids: Set<Int>): LongArray {
        val res = LongArray(4)
        if (endTime <= startTime || uids.isEmpty()) return res
        collectAppTransportSplit(NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime, uids, res, 0)
        collectAppTransportSplit(NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime, uids, res, 2)
        return res
    }

    /**
     * Queries [NetworkStatsManager] once per transport across `[windowStart, windowEnd]`
     * and pro-rates overlapping buckets into [starts] slots, cutting 48+ Binder IPC calls down to 2.
     * Returns `Array(starts.size) { [cellRx, cellTx, wifiRx, wifiTx] }`.
     */
    fun queryAppWindowBuckets(
        starts: List<Long>,
        windowStart: Long,
        windowEnd: Long,
        uids: Set<Int>,
    ): Array<LongArray> {
        val bucketCount = starts.size
        val result = Array(bucketCount) { LongArray(4) }
        if (windowEnd <= windowStart || uids.isEmpty() || bucketCount == 0) return result

        fun collectTransport(transport: Int, slotOffset: Int) {
            val bucket = NetworkStats.Bucket()
            for (uid in uids) {
                runCatching {
                    statsManager.queryDetailsForUid(transport, null, windowStart, windowEnd, uid).use { stats ->
                        while (stats.hasNextBucket()) {
                            stats.getNextBucket(bucket)
                            val bStart = bucket.startTimeStamp
                            val bEnd = bucket.endTimeStamp
                            if (bEnd <= windowStart || bStart >= windowEnd) continue

                            val span = (bEnd - bStart).coerceAtLeast(1L).toDouble()
                            for (i in 0 until bucketCount) {
                                val slotStart = starts[i]
                                if (slotStart >= windowEnd) break
                                val slotEnd = if (i + 1 < bucketCount) starts[i + 1] else windowEnd + 1
                                val overlap = minOf(bEnd, slotEnd) - maxOf(bStart, slotStart)
                                if (overlap > 0L) {
                                    val ratio = if (bStart >= slotStart && bEnd <= slotEnd) 1.0 else overlap / span
                                    result[i][slotOffset] += (bucket.rxBytes * ratio).toLong()
                                    result[i][slotOffset + 1] += (bucket.txBytes * ratio).toLong()
                                }
                            }
                        }
                    }
                }
            }
        }

        collectTransport(NetworkCapabilities.TRANSPORT_CELLULAR, 0)
        collectTransport(NetworkCapabilities.TRANSPORT_WIFI, 2)
        return result
    }

    private fun collectAppTransportSplit(
        transport: Int,
        start: Long,
        end: Long,
        uids: Set<Int>,
        out: LongArray,
        offset: Int,
    ) {
        val bucket = NetworkStats.Bucket()
        for (uid in uids) {
            runCatching {
                statsManager.queryDetailsForUid(transport, null, start, end, uid).use { stats ->
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        out[offset] += bucket.rxBytes
                        out[offset + 1] += bucket.txBytes
                    }
                }
            }
        }
    }
}
