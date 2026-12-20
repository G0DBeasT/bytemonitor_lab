package com.godbeast.datamonitor.receiver

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import com.godbeast.datamonitor.data.history.ArchivedAppUsage
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.network.HOURLY_BUCKET_LIMIT_MS
import com.godbeast.datamonitor.data.network.forEachSlot
import com.godbeast.datamonitor.data.network.deviceSummary

internal class TodayUsage(
    val hourly: LongArray,
    val split: UsageSplit,
    val nowMs: Long,
)

/** The bar chart rounds combined bytes, while the dial rounds each direction separately. */
internal class WidgetHourTotals {
    val combined = LongArray(24)
    val rx = LongArray(24)
    val tx = LongArray(24)
    var fullWindowBytes = 0L

    fun add(hour: Int, down: Long, up: Long, fraction: Double) {
        combined[hour] += ((down + up).toDouble() * fraction).toLong()
        rx[hour] += (down.toDouble() * fraction).toLong()
        tx[hour] += (up.toDouble() * fraction).toLong()
    }

    fun addTransport(all: WidgetHourTotals, perUid: WidgetHourTotals) {
        fullWindowBytes += if (all.fullWindowBytes > 0L) all.fullWindowBytes else perUid.fullWindowBytes
        for (hour in combined.indices) {
            val bars = if (all.combined[hour] > 0L) all else perUid
            val dial = if (all.rx[hour] + all.tx[hour] > 0L) all else perUid
            combined[hour] += bars.combined[hour]
            rx[hour] += dial.rx[hour]
            tx[hour] += dial.tx[hour]
        }
    }
}

internal fun readTodayUsage(context: Context): TodayUsage {
    val hourly = LongArray(24)
    val rxHours = LongArray(24)
    val txHours = LongArray(24)
    val nowMs = System.currentTimeMillis()
    val today = UsageArchive.usageDayOf(nowMs, 0, 0)
    val hourStarts = List(24) { h -> UsageArchive.hourStart(today, h, 0, 0) }
    val currentHour = UsageArchive.hourIndexOf(nowMs, today, 0, 0)
    val saved = runCatching { ArchivedAppUsage(context).hourlyTotals(today.toEpochDay()) }.getOrDefault(emptyMap())
    val firstUnarchivedHour = (0 until currentHour).firstOrNull { it !in saved } ?: currentHour
    val queryStart = hourStarts[firstUnarchivedHour]
    val pad = HOURLY_BUCKET_LIMIT_MS
    var deviceDown = 0L
    var deviceUp = 0L
    var complete = true
    val live = WidgetHourTotals()
    val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
    if (manager != null) {
        val bucket = NetworkStats.Bucket()
        for (transport in intArrayOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR)) {
            val device = manager.deviceSummary(transport, hourStarts[0], nowMs)
            if (device == null) {
                complete = false
            } else {
                deviceDown += device[0]
                deviceUp += device[1]
            }
            val all = WidgetHourTotals()
            val perUid = WidgetHourTotals()
            try {
                manager.queryDetails(transport, null, queryStart - pad, nowMs + pad).use { stats ->
                    while (stats.hasNextBucket()) {
                        if (!stats.getNextBucket(bucket)) break
                        val target = if (bucket.uid == UsageArchive.UID_ALL_TOTALS) all else perUid
                        bucket.forEachSlot(hourStarts, queryStart, nowMs) { hour, down, up ->
                            target.add(hour, down, up, 1.0)
                        }
                    }
                }
            } catch (_: Exception) {
                // Keep any partial buckets. The device summary can still supply the total.
            }
            live.addTransport(all, perUid)
        }
    }

    for (hour in 0..currentHour) {
        val slot = saved[hour]
        if (slot != null) {
            hourly[hour] = slot.sum()
            rxHours[hour] = slot[0] + slot[2]
            txHours[hour] = slot[1] + slot[3]
        } else {
            hourly[hour] = live.combined[hour]
            rxHours[hour] = live.rx[hour]
            txHours[hour] = live.tx[hour]
        }
    }
    val split = if (complete && deviceDown + deviceUp > 0L) {
        UsageSplit(deviceDown, deviceUp)
    } else {
        UsageSplit(rxHours.sum(), txHours.sum())
    }
    return TodayUsage(hourly, split, nowMs)
}
