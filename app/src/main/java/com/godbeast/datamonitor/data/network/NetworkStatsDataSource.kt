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
        appContext.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
    }

    /**
     * Queries rx/tx bytes for a single [transportType] over `[startTime, endTime]`.
     * Returns `[rx, tx]`.
     */
    suspend fun querySummarySplit(
        transportType: Int,
        startTime: Long,
        endTime: Long,
        maxBucketSpanMs: Long = Long.MAX_VALUE,
    ): LongArray = withContext(Dispatchers.IO) {
        if (endTime <= startTime) return@withContext longArrayOf(0L, 0L)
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
        return@withContext longArrayOf(rx, tx)
    }

    /**
     * Queries combined cellular + Wi-Fi device split over `[startTime, endTime]`.
     * Returns `[cellRx, cellTx, wifiRx, wifiTx]`.
     */
    suspend fun queryDeviceSplitArray(
        startTime: Long,
        endTime: Long,
        maxBucketSpanMs: Long = Long.MAX_VALUE,
    ): LongArray = withContext(Dispatchers.IO) {
        if (endTime <= startTime) return@withContext LongArray(4)
        val cellular = querySummarySplit(NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime, maxBucketSpanMs)
        val wifi = querySummarySplit(NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime, maxBucketSpanMs)
        return@withContext longArrayOf(cellular[0], cellular[1], wifi[0], wifi[1])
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
        maxBucketSpanMs: Long = 6L * 3_600_000L,
    ): SplitBucketArrays = withContext(Dispatchers.IO) {
        val count = starts.size
        val mobileDown = LongArray(count)
        val mobileUp = LongArray(count)
        val wifiDown = LongArray(count)
        val wifiUp = LongArray(count)
        if (count == 0 || windowEndExclusive <= windowStart) {
            return@withContext SplitBucketArrays(mobileDown, mobileUp, wifiDown, wifiUp)
        }

        fun accumulateTransport(transport: Int, downOut: LongArray, upOut: LongArray) {
            val uidAllDown = LongArray(count)
            val uidAllUp = LongArray(count)
            val sumUidDown = LongArray(count)
            val sumUidUp = LongArray(count)
            var sawUidAll = false

            runCatching {
                statsManager.queryDetails(transport, null, windowStart, windowEndExclusive).use { stats ->
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        val bStart = bucket.startTimeStamp
                        val bEnd = bucket.endTimeStamp
                        val span = bEnd - bStart
                        if (span <= 0L || span > maxBucketSpanMs) continue
                        val rx = bucket.rxBytes
                        val tx = bucket.txBytes
                        if (rx <= 0L && tx <= 0L) continue

                        val isUidAll = bucket.uid == NetworkStats.Bucket.UID_ALL
                        if (isUidAll) sawUidAll = true
                        val targetDown = if (isUidAll) uidAllDown else sumUidDown
                        val targetUp = if (isUidAll) uidAllUp else sumUidUp

                        for (i in 0 until count) {
                            val slotStart = starts[i]
                            if (slotStart >= windowEndExclusive) break
                            val slotEnd = if (i + 1 < count) minOf(starts[i + 1], windowEndExclusive) else windowEndExclusive
                            if (slotEnd <= slotStart) continue
                            val overlap = minOf(bEnd, slotEnd) - maxOf(bStart, slotStart)
                            if (overlap > 0L) {
                                val ratio = overlap.toDouble() / span.toDouble()
                                targetDown[i] += (rx * ratio).toLong()
                                targetUp[i] += (tx * ratio).toLong()
                            }
                        }
                    }
                }
            }

            val useUidAll = sawUidAll && (uidAllDown.sum() + uidAllUp.sum() > 0L)
            val chosenDown = if (useUidAll) uidAllDown else sumUidDown
            val chosenUp = if (useUidAll) uidAllUp else sumUidUp
            for (i in 0 until count) {
                downOut[i] += chosenDown[i]
                upOut[i] += chosenUp[i]
            }
        }

        accumulateTransport(NetworkCapabilities.TRANSPORT_CELLULAR, mobileDown, mobileUp)
        accumulateTransport(NetworkCapabilities.TRANSPORT_WIFI, wifiDown, wifiUp)
        return@withContext SplitBucketArrays(mobileDown, mobileUp, wifiDown, wifiUp)
    }

    /**
     * Queries live rx/tx split for [uids] over `[startTime, endTime]`.
     * Returns `[cellRx, cellTx, wifiRx, wifiTx]`.
     */
    suspend fun queryAppLiveSplit(startTime: Long, endTime: Long, uids: Set<Int>): LongArray = withContext(Dispatchers.IO) {
        val res = LongArray(4)
        if (endTime <= startTime || uids.isEmpty()) return@withContext res
        collectAppTransportSplit(NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime, uids, res, 0)
        collectAppTransportSplit(NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime, uids, res, 2)
        return@withContext res
    }

    /**
     * Queries [NetworkStatsManager] once per transport across `[windowStart, windowEnd]`
     * and pro-rates overlapping buckets into [starts] slots, cutting 48+ Binder IPC calls down to 2.
     * Returns `Array(starts.size) { [cellRx, cellTx, wifiRx, wifiTx] }`.
     */
    suspend fun queryAppWindowBuckets(
        starts: List<Long>,
        windowStart: Long,
        windowEnd: Long,
        uids: Set<Int>,
        maxBucketSpanMs: Long = Long.MAX_VALUE,
    ): Array<LongArray> = withContext(Dispatchers.IO) {
        val bucketCount = starts.size
        val result = Array(bucketCount) { LongArray(4) }
        if (windowEnd <= windowStart || uids.isEmpty() || bucketCount == 0) return@withContext result

        fun collectTransport(transport: Int, slotOffset: Int) {
            val bucket = NetworkStats.Bucket()
            for (uid in uids) {
                runCatching {
                    statsManager.queryDetailsForUid(transport, null, windowStart, windowEnd, uid).use { stats ->
                        while (stats.hasNextBucket()) {
                            stats.getNextBucket(bucket)
                            val bStart = bucket.startTimeStamp
                            val bEnd = bucket.endTimeStamp
                            val rawSpan = bEnd - bStart
                            if (rawSpan <= 0L || rawSpan > maxBucketSpanMs) continue
                            if (bEnd <= windowStart || bStart >= windowEnd) continue

                            val span = rawSpan.toDouble()
                            for (i in 0 until bucketCount) {
                                val slotStart = starts[i]
                                if (slotStart >= windowEnd) break
                                val slotEnd = if (i + 1 < bucketCount) starts[i + 1] else windowEnd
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
        return@withContext result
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
