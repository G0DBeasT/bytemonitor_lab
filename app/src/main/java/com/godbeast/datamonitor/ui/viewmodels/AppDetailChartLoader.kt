package com.godbeast.datamonitor.ui.viewmodels

import android.content.Context
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.data.network.NetworkStatsDataSource
import com.godbeast.datamonitor.data.network.UsageSplit
import com.godbeast.datamonitor.domain.chart.BucketUnit
import com.godbeast.datamonitor.domain.chart.ChartPeriodPolicy
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartSeriesData
import com.godbeast.datamonitor.domain.chart.ChartSkeletonBuilder

internal class AppDetailChartLoader(
    private val applicationContext: Context,
    private val networkStatsDataSource: NetworkStatsDataSource,
) {
    suspend fun buildChartData(
        uids: Set<Int>,
        range: ChartRange,
        customStart: Long,
        customEnd: Long,
        resetHour: Int,
        resetMinute: Int,
        currentTime: Long,
        todayStart: Long,
        monthStart: Long,
        periodOffset: Int,
    ): ChartSeriesData {
        val skeleton = ChartSkeletonBuilder.build(
            range = range,
            customStart = customStart,
            customEnd = customEnd,
            resetHour = resetHour,
            resetMinute = resetMinute,
            currentTime = currentTime,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = periodOffset,
            todayLabel = applicationContext.getString(R.string.label_today),
        )
        val starts = skeleton.starts
        val unit = skeleton.unit
        val windowStart = skeleton.windowStart
        val windowEnd = skeleton.windowEnd

        val bucketCount = starts.size
        val mobileBytes = LongArray(bucketCount)
        val wifiBytes = LongArray(bucketCount)
        val downBytes = LongArray(bucketCount)
        val upBytes = LongArray(bucketCount)
        val mobileDownBytes = LongArray(bucketCount)
        val mobileUpBytes = LongArray(bucketCount)
        val wifiDownBytes = LongArray(bucketCount)
        val wifiUpBytes = LongArray(bucketCount)
        val db = UsageHistoryDb.get(applicationContext)

        fun applySplit(index: Int, cRx: Long, cTx: Long, wRx: Long, wTx: Long) {
            mobileDownBytes[index] = cRx
            mobileUpBytes[index] = cTx
            wifiDownBytes[index] = wRx
            wifiUpBytes[index] = wTx
            mobileBytes[index] = cRx + cTx
            wifiBytes[index] = wRx + wTx
            downBytes[index] = cRx + wRx
            upBytes[index] = cTx + wTx
        }

        fun applyWinner(index: Int, candidate: LongArray) {
            val candTotal = candidate[0] + candidate[1] + candidate[2] + candidate[3]
            val curTotal = mobileBytes[index] + wifiBytes[index]
            if (candTotal > curTotal) {
                applySplit(index, candidate[0], candidate[1], candidate[2], candidate[3])
            }
        }

        var archiveComplete = false
        var periodTotalsOverride: UsageSplit? = null
        var hourlyUnavailable = false

        when (unit) {
            BucketUnit.HOURLY -> {
                val epochDay = UsageArchive.usageDayOf(starts[0], resetHour, resetMinute).toEpochDay()
                val mask = db.hourMask(epochDay)
                val hourlyMap = HashMap<Int, LongArray>()
                db.readAppHoursForUids(epochDay, uids).forEach { row ->
                    HourBlob.decode(row.hours).forEach { (h, v) ->
                        val acc = hourlyMap.getOrPut(h) { LongArray(4) }
                        for (k in 0..3) acc[k] += v[k]
                    }
                }
                for (h in 0 until bucketCount) {
                    hourlyMap[h]?.let { v -> applySplit(h, v[0], v[1], v[2], v[3]) }
                    val start = starts[h]
                    val nextStart = if (h + 1 < bucketCount) starts[h + 1] else windowEnd + 1
                    val endExclusive = minOf(nextStart, currentTime)
                    if (endExclusive > start && currentTime in start..endExclusive) {
                        val live = networkStatsDataSource.queryAppLiveSplit(start, endExclusive, uids)
                        applyWinner(h, live)
                    }
                }
                archiveComplete = windowEnd < todayStart && mask == 0xFFFFFFL
            }

            BucketUnit.DAILY -> {
                val todayEpoch = UsageArchive.usageDayOf(currentTime, resetHour, resetMinute).toEpochDay()
                val startDay = UsageArchive.usageDayOf(starts.first(), resetHour, resetMinute).toEpochDay()
                val endDay = minOf(
                    UsageArchive.usageDayOf(starts.last(), resetHour, resetMinute).toEpochDay(),
                    todayEpoch,
                )
                val dayMap = HashMap<Long, LongArray>()
                if (startDay <= endDay) {
                    db.readAppDaysForUids(startDay, endDay, uids).forEach { row ->
                        val acc = dayMap.getOrPut(row.day) { LongArray(4) }
                        acc[0] += row.cellularRx
                        acc[1] += row.cellularTx
                        acc[2] += row.wifiRx
                        acc[3] += row.wifiTx
                    }
                    if (dayMap.size.toLong() < endDay - startDay + 1) {
                        val dailyKeys = dayMap.keys.toSet()
                        db.forEachAppHour(startDay, endDay, uids) { day, _, blob ->
                            if (day !in dailyKeys) {
                                val acc = dayMap.getOrPut(day) { LongArray(4) }
                                HourBlob.decode(blob).values.forEach { values ->
                                    for (k in 0..3) acc[k] += values[k]
                                }
                            }
                        }
                    }
                }
                val recorded = db.appDays(startDay, endDay)
                var allClosedDaysPresent = windowEnd < todayStart
                for (i in 0 until bucketCount) {
                    val bDay = UsageArchive.usageDayOf(starts[i], resetHour, resetMinute).toEpochDay()
                    val v = dayMap[bDay]
                    if (v != null) {
                        applySplit(i, v[0], v[1], v[2], v[3])
                    } else if (bDay < todayEpoch && bDay !in recorded) {
                        allClosedDaysPresent = false
                    }
                    if (bDay == todayEpoch) {
                        allClosedDaysPresent = false
                        val start = starts[i]
                        val nextStart = if (i + 1 < bucketCount) starts[i + 1] else windowEnd + 1
                        val endExclusive = minOf(nextStart, currentTime)
                        if (endExclusive > start) {
                            val live = networkStatsDataSource.queryAppLiveSplit(start, endExclusive, uids)
                            applyWinner(i, live)
                        }
                    }
                }
                archiveComplete = allClosedDaysPresent
            }

            BucketUnit.WEEKLY, BucketUnit.MONTHLY -> {
                val firstDay = UsageArchive.usageDayOf(starts.first(), resetHour, resetMinute).toEpochDay()
                val lastDay = UsageArchive.usageDayOf(windowEnd, resetHour, resetMinute).toEpochDay()
                val daily = db.readAppDaysForUids(firstDay, lastDay, uids).groupBy { it.day }
                var allBucketsClosedAndArchived = windowEnd < todayStart
                for (i in 0 until bucketCount) {
                    val start = starts[i]
                    val nextStart = if (i + 1 < bucketCount) starts[i + 1] else windowEnd + 1
                    val endExclusive = minOf(nextStart, currentTime)
                    if (endExclusive <= start) continue

                    val startDay = UsageArchive.usageDayOf(start, resetHour, resetMinute).toEpochDay()
                    val endDay = UsageArchive.usageDayOf(endExclusive - 1L, resetHour, resetMinute).toEpochDay()
                    var cRx = 0L
                    var cTx = 0L
                    var wRx = 0L
                    var wTx = 0L
                    var hasRows = false
                    for (day in startDay..endDay) daily[day]?.forEach { row ->
                        hasRows = true
                        cRx += row.cellularRx
                        cTx += row.cellularTx
                        wRx += row.wifiRx
                        wTx += row.wifiTx
                    }
                    if (endExclusive >= currentTime) {
                        allBucketsClosedAndArchived = false
                        val live = networkStatsDataSource.queryAppLiveSplit(start, endExclusive, uids)
                        if (live[0] + live[1] + live[2] + live[3] > cRx + cTx + wRx + wTx) {
                            cRx = live[0]; cTx = live[1]; wRx = live[2]; wTx = live[3]
                        }
                    } else if (!hasRows) {
                        allBucketsClosedAndArchived = false
                    }
                    applySplit(i, cRx, cTx, wRx, wTx)
                }
                archiveComplete = allBucketsClosedAndArchived
            }
        }

        // Fill unarchived gaps from single-pass OS stats (skipping complete archived windows).
        if (uids.isNotEmpty() && !archiveComplete) {
            val endExclusive = minOf(windowEnd + 1L, currentTime)
            val maxSpan = if (unit == BucketUnit.HOURLY) 6L * 3_600_000L else UsageArchive.MAX_BUCKET_SPAN_MS
            val windowBuckets = networkStatsDataSource.queryAppWindowBuckets(
                starts = starts,
                windowStart = windowStart,
                windowEnd = endExclusive,
                uids = uids,
                maxBucketSpanMs = maxSpan,
            )
            for (i in 0 until bucketCount) {
                applyWinner(i, windowBuckets[i])
            }
        }

        if (unit == BucketUnit.HOURLY && starts.isNotEmpty() && windowEnd < todayStart) {
            val epochDay = UsageArchive.usageDayOf(starts[0], resetHour, resetMinute).toEpochDay()
            val hourlySum = (0 until bucketCount).sumOf { mobileBytes[it] + wifiBytes[it] }
            val dayRows = db.readAppDaysForUids(epochDay, epochDay, uids)
            if (dayRows.isNotEmpty()) {
                val authoritative = UsageSplit(
                    mobileDown = dayRows.sumOf { it.cellularRx },
                    mobileUp = dayRows.sumOf { it.cellularTx },
                    wifiDown = dayRows.sumOf { it.wifiRx },
                    wifiUp = dayRows.sumOf { it.wifiTx },
                )
                if (authoritative.grandTotal > hourlySum) {
                    periodTotalsOverride = authoritative
                }
                if (hourlySum == 0L && authoritative.grandTotal > 0L) {
                    hourlyUnavailable = true
                }
            }
        }

        val maxValue = (0 until bucketCount).maxOfOrNull { mobileBytes[it] + wifiBytes[it] } ?: 0L
        val (chartCeilingBytes, yLabels) = ChartPeriodPolicy.computeScale(
            maxValueBytes = maxValue,
            minCeilingBytes = 100L * 1000L,
            possibleCeilings = ChartPeriodPolicy.appDetailCeilings,
        )

        return ChartSeriesData(
            skeleton = skeleton,
            mobile = mobileBytes.map { (it.toDouble() / chartCeilingBytes).toFloat().coerceIn(0f, 1f) },
            wifi = wifiBytes.map { (it.toDouble() / chartCeilingBytes).toFloat().coerceIn(0f, 1f) },
            yLabels = yLabels,
            maxLabel = yLabels.first(),
            mobileBytes = mobileBytes,
            wifiBytes = wifiBytes,
            downBytes = downBytes,
            upBytes = upBytes,
            mobileDownBytes = mobileDownBytes,
            mobileUpBytes = mobileUpBytes,
            wifiDownBytes = wifiDownBytes,
            wifiUpBytes = wifiUpBytes,
            periodTotalsOverride = periodTotalsOverride,
            isHourlyUnavailable = hourlyUnavailable,
        )
    }
}
