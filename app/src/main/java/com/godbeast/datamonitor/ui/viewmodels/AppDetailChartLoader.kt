package com.godbeast.datamonitor.ui.viewmodels

import android.content.Context
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.ArchivedAppUsage
import com.godbeast.datamonitor.data.history.UsageArchive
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

        val splits = Array(bucketCount) { LongArray(4) }
        var unarchivedEnd: Long? = null
        fun addToBucket(time: Long, uid: Int, bytes: LongArray) {
            if (uid !in uids || (unarchivedEnd != null && time == windowStart)) return
            val index = starts.binarySearch(time).let { if (it >= 0) it else -it - 2 }
            if (index in splits.indices) for (k in 0..3) splits[index][k] += bytes[k]
        }

        // The list and detail screen must use the same day/hour precedence, UID
        // reconciliation and live window. Read the whole period in one paged pass.
        val hourly = unit == BucketUnit.HOURLY
        val slices = UsageArchive.appSlicesForWindow(
            applicationContext, windowStart, windowEnd, resetHour, resetMinute,
            onSlice = if (hourly) null else ::addToBucket,
        ) { start, end ->
            val result = AppUsageArchive.collectPerUid(applicationContext, start, end).orEmpty()
            // Before the initial backfill, the OS may return one summary spanning
            // several bars. Use it for the headline and fetch details for the bars.
            if (!hourly && start == windowStart && starts.size > 1 && end > starts[1] && result.isNotEmpty()) {
                unarchivedEnd = end
            }
            result
        }
        unarchivedEnd?.let { end ->
            val details = networkStatsDataSource.queryAppWindowBuckets(
                starts, windowStart, end, uids, UsageArchive.MAX_BUCKET_SPAN_MS,
            )
            for (i in splits.indices) for (k in 0..3) splits[i][k] += details[i][k]
        }
        val periodTotalsOverride = if ((hourly || unarchivedEnd != null) && slices.isNotEmpty()) {
            val selected = slices.filter { it.uid in uids }
            UsageSplit(
                selected.sumOf { it.cellularRx }, selected.sumOf { it.cellularTx },
                selected.sumOf { it.wifiRx }, selected.sumOf { it.wifiTx },
            )
        } else null
        var hourlyUnavailable = false
        if (hourly && starts.isNotEmpty()) {
            val day = UsageArchive.usageDayOf(windowStart, resetHour, resetMinute).toEpochDay()
            val hours = ArchivedAppUsage(applicationContext).hourlyTotals(day, uids)
            val end = minOf(windowEnd + 1, currentTime)
            val live = if (starts.indices.any { starts[it] < end && it !in hours }) {
                networkStatsDataSource.queryAppWindowBuckets(starts, windowStart, end, uids)
            } else null
            for (i in starts.indices) {
                if (starts[i] >= end) break
                splits[i] = hours[i] ?: live?.get(i) ?: continue
            }
            hourlyUnavailable = (periodTotalsOverride?.grandTotal ?: 0L) > 0L && splits.all { it.sum() == 0L }
        }

        for (i in starts.indices) {
            val (cRx, cTx, wRx, wTx) = splits[i]
            mobileDownBytes[i] = cRx
            mobileUpBytes[i] = cTx
            wifiDownBytes[i] = wRx
            wifiUpBytes[i] = wTx
            mobileBytes[i] = cRx + cTx
            wifiBytes[i] = wRx + wTx
            downBytes[i] = cRx + wRx
            upBytes[i] = cTx + wTx
        }

        val maxValue = (0 until bucketCount).maxOfOrNull { mobileBytes[it] + wifiBytes[it] } ?: 0L
        val (chartCeilingBytes, yLabels) = ChartPeriodPolicy.computeScale(
            maxValueBytes = maxValue,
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
