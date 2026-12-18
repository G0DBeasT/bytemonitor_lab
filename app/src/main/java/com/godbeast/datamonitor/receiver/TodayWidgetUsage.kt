package com.godbeast.datamonitor.receiver

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb

internal class TodayUsage(
    val hourly: LongArray,
    val split: UsageSplit,
    val nowMs: Long,
    val queryStart: Long,
    val liveTotal: Long,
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
        val bars = if (all.combined.sum() > 0L) all else perUid
        val dial = if (all.rx.sum() + all.tx.sum() > 0L) all else perUid
        fullWindowBytes += if (all.fullWindowBytes > 0L) all.fullWindowBytes else perUid.fullWindowBytes
        for (hour in combined.indices) {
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
    val hourStarts = LongArray(25) { h -> UsageArchive.hourStart(today, h, 0, 0) }
    val currentHour = UsageArchive.hourIndexOf(nowMs, today, 0, 0)
    var coveredMask = 0L

    runCatching {
        val epochDay = today.toEpochDay()
        val db = UsageHistoryDb.get(context)
        coveredMask = db.hourMask(epochDay)
        for (row in db.readAppHours(epochDay)) {
            for ((hour, bytes) in HourBlob.decode(row.hours)) {
                if (hour in 0..23) {
                    // HourBlob layout: [cellularRx, cellularTx, wifiRx, wifiTx]
                    hourly[hour] += bytes[0] + bytes[1] + bytes[2] + bytes[3]
                    rxHours[hour] += bytes[0] + bytes[2]
                    txHours[hour] += bytes[1] + bytes[3]
                }
            }
        }
    }

    var firstUnarchivedHour = currentHour
    for (h in 0 until currentHour) {
        if ((coveredMask and (1L shl h)) == 0L) {
            firstUnarchivedHour = h
            break
        }
    }
    val queryStart = hourStarts[firstUnarchivedHour]

    val live = WidgetHourTotals()
    val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
    if (manager != null) {
        val bucket = NetworkStats.Bucket()
        for (transport in intArrayOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR)) {
            val all = WidgetHourTotals()
            val perUid = WidgetHourTotals()
            runCatching {
                manager.querySummary(transport, null, queryStart, nowMs).use { stats ->
                    while (stats.hasNextBucket()) {
                        if (!stats.getNextBucket(bucket)) break
                        val start = bucket.startTimeStamp
                        val end = bucket.endTimeStamp
                        val span = end - start
                        if (span <= 0L) continue
                        val target = if (bucket.uid == UsageArchive.UID_ALL_TOTALS) all else perUid
                        val fullOverlap = minOf(nowMs, end) - maxOf(queryStart, start)
                        val bytes = bucket.rxBytes + bucket.txBytes
                        if (fullOverlap > 0L) {
                            target.fullWindowBytes += (bytes * (fullOverlap.toDouble() / span)).toLong()
                        }
                        if (span > UsageArchive.MAX_BUCKET_SPAN_MS || bytes <= 0L) continue
                        for (hour in firstUnarchivedHour..currentHour) {
                            val overlap = minOf(end, hourStarts[hour + 1], nowMs) - maxOf(start, hourStarts[hour])
                            if (overlap > 0L) {
                                target.add(hour, bucket.rxBytes, bucket.txBytes, overlap.toDouble() / span)
                            }
                        }
                    }
                }
            }
            live.addTransport(all, perUid)
        }
    }

    for (hour in 0..currentHour) {
        val isArchived = (coveredMask and (1L shl hour)) != 0L
        if (hour == currentHour || !isArchived) {
            hourly[hour] = maxOf(hourly[hour], live.combined[hour])
            rxHours[hour] = maxOf(rxHours[hour], live.rx[hour])
            txHours[hour] = maxOf(txHours[hour], live.tx[hour])
        }
    }
    var download = 0L
    var upload = 0L
    for (hour in 0..currentHour) {
        download += rxHours[hour]
        upload += txHours[hour]
    }
    return TodayUsage(hourly, UsageSplit(download, upload), nowMs, queryStart, live.fullWindowBytes)
}
