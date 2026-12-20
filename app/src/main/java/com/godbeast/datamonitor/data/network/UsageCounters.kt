package com.godbeast.datamonitor.data.network

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager

/** Android detail queries return whole buckets. Subtract cumulative positions so
 * adjacent clipped intervals share the very same boundary, even for odd byte counts.
 * Callers reject coarse buckets before splitting (at most two days in milliseconds).
 */
internal fun bytesInWindow(bytes: Long, start: Long, end: Long, from: Long, until: Long): Long {
    if (bytes <= 0 || end <= start || until <= from || start >= until || end <= from) return 0
    val span = end - start
    fun through(time: Long): Long {
        val offset = time.coerceIn(start, end) - start
        return bytes / span * offset + (bytes % span) * offset / span
    }
    return through(until) - through(from)
}

/** Device accounting is independent of UID attribution. A summary represents the
 * requested interval, so the size limit for individual detail buckets doesn't apply.
 * Null distinguishes an unavailable service from a successful zero-byte query.
 */
internal fun NetworkStatsManager.deviceSummary(transport: Int, start: Long, end: Long): LongArray? {
    if (end <= start) return LongArray(2)
    try {
        querySummaryForDevice(transport, null, start, end)?.let {
            return longArrayOf(it.rxBytes, it.txBytes)
        }
    } catch (_: Exception) {
        // Some ROMs expose UID summaries but restrict the device query.
    }
    return try {
        querySummary(transport, null, start, end).use { stats ->
            val bucket = NetworkStats.Bucket()
            val totals = LongArray(2)
            var all: LongArray? = null
            while (stats.hasNextBucket() && stats.getNextBucket(bucket)) {
                if (bucket.tag != NetworkStats.Bucket.TAG_NONE) continue
                val target = if (bucket.uid == NetworkStats.Bucket.UID_ALL) {
                    all ?: LongArray(2).also { all = it }
                } else totals
                target[0] += bucket.rxBytes
                target[1] += bucket.txBytes
            }
            all ?: totals
        }
    } catch (_: Exception) {
        null
    }
}

internal const val HOURLY_BUCKET_LIMIT_MS = 6L * 3_600_000L

/** A padded query can return a bucket on either side of the requested range. */
internal inline fun NetworkStats.Bucket.forEachSlot(
    starts: List<Long>,
    from: Long,
    until: Long,
    maxSpan: Long = HOURLY_BUCKET_LIMIT_MS,
    add: (index: Int, rx: Long, tx: Long) -> Unit,
) {
    val start = startTimeStamp
    val end = endTimeStamp
    if (tag != NetworkStats.Bucket.TAG_NONE || end - start !in 1..maxSpan || end <= from || start >= until) return
    if (rxBytes <= 0L && txBytes <= 0L) return
    for (i in starts.indices) {
        val left = maxOf(from, starts[i])
        if (left >= until || left >= end) break
        val right = minOf(starts.getOrNull(i + 1) ?: until, until)
        if (right <= left || right <= start) continue
        add(i, bytesInWindow(rxBytes, start, end, left, right), bytesInWindow(txBytes, start, end, left, right))
    }
}
