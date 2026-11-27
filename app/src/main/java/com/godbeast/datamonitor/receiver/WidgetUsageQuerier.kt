package com.godbeast.datamonitor.receiver

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.net.NetworkCapabilities
import android.os.Bundle
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import java.time.LocalDate
import java.util.Calendar

object WidgetUsageQuerier {
    fun combinedUsageBetween(context: Context, startTime: Long, endTime: Long): Long =
        getUsageBetween(context, NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime) +
            getUsageBetween(context, NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime)

    fun getUsageBetween(context: Context, transportType: Int, startTime: Long, endTime: Long): Long {
        if (endTime <= startTime) return 0L
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return 0L
        var total = 0L
        var allTotal = 0L
        var hasUidAll = false
        runCatching {
            manager.querySummary(transportType, null, startTime, endTime).use { stats ->
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val span = (bucket.endTimeStamp - bucket.startTimeStamp).coerceAtLeast(1L)
                    val overlap = (minOf(endTime, bucket.endTimeStamp) - maxOf(startTime, bucket.startTimeStamp)).coerceAtLeast(0L)
                    if (overlap <= 0L) continue
                    val fraction = overlap.toDouble() / span.toDouble()
                    val bytes = ((bucket.rxBytes + bucket.txBytes) * fraction).toLong()
                    if (bucket.uid == UsageArchive.UID_ALL_TOTALS) {
                        hasUidAll = true
                        allTotal += bytes
                    } else {
                        total += bytes
                    }
                }
            }
        }
        return if (hasUidAll && allTotal > 0L) allTotal else total
    }

    fun getUsageBytes(
        context: Context,
        transportType: Int,
        period: String,
        resetHour: Int,
        resetMinute: Int,
        monthlyResetDay: Int,
    ): Long {
        val currentTime = System.currentTimeMillis()
        val calendar = Calendar.getInstance().apply {
            timeInMillis = currentTime
            if (period == "monthly") {
                val clampedDay = monthlyResetDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH))
                set(Calendar.DAY_OF_MONTH, clampedDay)
            }
            set(Calendar.HOUR_OF_DAY, resetHour)
            set(Calendar.MINUTE, resetMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        var startTime = calendar.timeInMillis
        if (currentTime < startTime) {
            if (period == "monthly") {
                calendar.add(Calendar.MONTH, -1)
                val prevMaxDay = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
                calendar.set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(prevMaxDay))
            } else {
                calendar.add(Calendar.DAY_OF_YEAR, -1)
            }
            startTime = calendar.timeInMillis
        }

        return getUsageBetween(context, transportType, startTime, currentTime)
    }
}

/**
 * Combined Wi-Fi + mobile totals split into 24 hourly buckets for today.
 * Reads archived hour blobs from UsageHistoryDb and pro-rates live/uncaptured hours
 * from NetworkStatsManager without double-counting multi-hour OS buckets.
 */
internal fun todayHourlyTotals(context: Context): LongArray {
    val values = LongArray(24)
    val nowMs = System.currentTimeMillis()
    val today = LocalDate.now()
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
                    values[hour] += bytes[0] + bytes[1] + bytes[2] + bytes[3]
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

    val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return values
    val liveHours = LongArray(24)

    for (transport in intArrayOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR)) {
        val uidAllHours = LongArray(24)
        val perUidHours = LongArray(24)
        var hasUidAll = false
        runCatching {
            manager.querySummary(transport, null, queryStart, nowMs).use { stats ->
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val bStart = bucket.startTimeStamp
                    val bEnd = bucket.endTimeStamp
                    val span = bEnd - bStart
                    if (span <= 0L || span > UsageArchive.MAX_BUCKET_SPAN_MS) continue
                    val totalBytes = bucket.rxBytes + bucket.txBytes
                    if (totalBytes <= 0L) continue

                    val target = if (bucket.uid == UsageArchive.UID_ALL_TOTALS) {
                        hasUidAll = true
                        uidAllHours
                    } else {
                        perUidHours
                    }

                    for (hour in firstUnarchivedHour..currentHour) {
                        val hStart = hourStarts[hour]
                        val hEnd = minOf(hourStarts[hour + 1], nowMs)
                        val overlap = minOf(bEnd, hEnd) - maxOf(bStart, hStart)
                        if (overlap > 0L) {
                            target[hour] += (totalBytes.toDouble() * (overlap.toDouble() / span.toDouble())).toLong()
                        }
                    }
                }
            }
        }

        val chosen = if (hasUidAll && uidAllHours.sum() > 0L) uidAllHours else perUidHours
        for (hour in firstUnarchivedHour..currentHour) {
            liveHours[hour] += chosen[hour]
        }
    }

    for (hour in 0..currentHour) {
        val isArchived = (coveredMask and (1L shl hour)) != 0L
        if (hour == currentHour || !isArchived) {
            values[hour] = maxOf(values[hour], liveHours[hour])
        }
    }

    return values
}

/**
 * Per-day combined totals for the current calendar month, plus elapsed day count.
 * Reads archived days from UsageHistoryDb and falls back to overlap-pro-rated NetworkStatsManager
 * buckets for any missing day in the month.
 */
internal fun currentMonthDailyTotals(context: Context): Pair<LongArray, Int> {
    val now = Calendar.getInstance()
    val daysInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH)
    val elapsedDay = now.get(Calendar.DAY_OF_MONTH)
    val year = now.get(Calendar.YEAR)
    val month = now.get(Calendar.MONTH) + 1
    val values = LongArray(daysInMonth)
    val archivedDays = BooleanArray(daysInMonth)

    val startEpoch = LocalDate.of(year, month, 1).toEpochDay()
    val endEpoch = LocalDate.of(year, month, elapsedDay).toEpochDay()

    runCatching {
        val db = UsageHistoryDb.get(context)
        for (dayUsage in db.read(startEpoch, endEpoch)) {
            val dom = LocalDate.ofEpochDay(dayUsage.day).dayOfMonth
            if (dom in 1..daysInMonth) {
                values[dom - 1] = maxOf(values[dom - 1], dayUsage.total)
                archivedDays[dom - 1] = true
            }
        }
        val appDays = db.readAppDays(startEpoch, endEpoch).groupBy { it.day }
        for ((epochDay, rows) in appDays) {
            val dom = LocalDate.ofEpochDay(epochDay).dayOfMonth
            if (dom in 1..daysInMonth) {
                val sum = rows.sumOf { it.total }
                if (sum > values[dom - 1]) values[dom - 1] = sum
                archivedDays[dom - 1] = true
            }
        }
    }

    val nowMs = System.currentTimeMillis()
    for (dayIndex in 0 until elapsedDay) {
        if (dayIndex == elapsedDay - 1 || !archivedDays[dayIndex]) {
            val dayCal = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, dayIndex + 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val dStart = dayCal.timeInMillis
            dayCal.add(Calendar.DAY_OF_MONTH, 1)
            val dEnd = minOf(dayCal.timeInMillis, nowMs)
            if (dEnd > dStart) {
                val live = WidgetUsageQuerier.combinedUsageBetween(context, dStart, dEnd)
                if (live > values[dayIndex]) values[dayIndex] = live
            }
        }
    }

    return values to elapsedDay
}

/**
 * Physical pixel size of the bitmap ImageViews inside the widget container.
 */
internal fun widgetImageSizePx(context: Context, options: Bundle): Pair<Int, Int> {
    val isPortrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
    val widthKey = if (isPortrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
    val heightKey = if (isPortrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT

    val rawWidth = options.getInt(widthKey).takeIf { it > 0 }
        ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }
        ?: 200
    val rawHeight = options.getInt(heightKey).takeIf { it > 0 }
        ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it > 0 }
        ?: 75

    val density = context.resources.displayMetrics.density
    val widthPx = maxOf(1, (rawWidth.coerceAtLeast(60) * density).toInt())
    val heightPx = maxOf(1, (rawHeight.coerceAtLeast(40) * density).toInt())
    return widthPx to heightPx
}

data class UsageSplit(
    val downloadBytes: Long,
    val uploadBytes: Long,
) {
    val totalBytes: Long get() = downloadBytes + uploadBytes
}

/**
 * Today's combined Wi-Fi + Cellular Download (rx) and Upload (tx) byte totals.
 * Reuses archived hourly blobs from UsageHistoryDb and queries NetworkStatsManager
 * only for unarchived hours plus the current live hour to minimize binder/CPU overhead.
 */
internal fun todayDownloadUploadTotals(context: Context): UsageSplit {
    val rxHours = LongArray(24)
    val txHours = LongArray(24)
    val nowMs = System.currentTimeMillis()
    val today = LocalDate.now()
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

    val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
    if (manager != null) {
        val liveRx = LongArray(24)
        val liveTx = LongArray(24)

        for (transport in intArrayOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR)) {
            val uidAllRx = LongArray(24)
            val uidAllTx = LongArray(24)
            val perUidRx = LongArray(24)
            val perUidTx = LongArray(24)
            var hasUidAll = false

            runCatching {
                manager.querySummary(transport, null, queryStart, nowMs).use { stats ->
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        val bStart = bucket.startTimeStamp
                        val bEnd = bucket.endTimeStamp
                        val span = bEnd - bStart
                        if (span <= 0L || span > UsageArchive.MAX_BUCKET_SPAN_MS) continue
                        if (bucket.rxBytes <= 0L && bucket.txBytes <= 0L) continue

                        val targetRx: LongArray
                        val targetTx: LongArray
                        if (bucket.uid == UsageArchive.UID_ALL_TOTALS) {
                            hasUidAll = true
                            targetRx = uidAllRx
                            targetTx = uidAllTx
                        } else {
                            targetRx = perUidRx
                            targetTx = perUidTx
                        }

                        for (hour in firstUnarchivedHour..currentHour) {
                            val hStart = hourStarts[hour]
                            val hEnd = minOf(hourStarts[hour + 1], nowMs)
                            val overlap = minOf(bEnd, hEnd) - maxOf(bStart, hStart)
                            if (overlap > 0L) {
                                val fraction = overlap.toDouble() / span.toDouble()
                                targetRx[hour] += (bucket.rxBytes.toDouble() * fraction).toLong()
                                targetTx[hour] += (bucket.txBytes.toDouble() * fraction).toLong()
                            }
                        }
                    }
                }
            }

            val useUidAll = hasUidAll && (uidAllRx.sum() + uidAllTx.sum() > 0L)
            val chosenRx = if (useUidAll) uidAllRx else perUidRx
            val chosenTx = if (useUidAll) uidAllTx else perUidTx
            for (hour in firstUnarchivedHour..currentHour) {
                liveRx[hour] += chosenRx[hour]
                liveTx[hour] += chosenTx[hour]
            }
        }

        for (hour in 0..currentHour) {
            val isArchived = (coveredMask and (1L shl hour)) != 0L
            if (hour == currentHour || !isArchived) {
                rxHours[hour] = maxOf(rxHours[hour], liveRx[hour])
                txHours[hour] = maxOf(txHours[hour], liveTx[hour])
            }
        }
    }

    var totalDownload = 0L
    var totalUpload = 0L
    for (hour in 0..currentHour) {
        totalDownload += rxHours[hour]
        totalUpload += txHours[hour]
    }
    return UsageSplit(downloadBytes = totalDownload, uploadBytes = totalUpload)
}
