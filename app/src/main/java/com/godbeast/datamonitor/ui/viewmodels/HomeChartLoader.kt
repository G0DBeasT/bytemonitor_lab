package com.godbeast.datamonitor.ui.viewmodels

import android.content.Context
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.data.history.db.DayUsage
import com.godbeast.datamonitor.data.network.NetworkStatsDataSource
import com.godbeast.datamonitor.data.network.UsageSplit
import com.godbeast.datamonitor.domain.chart.BucketUnit
import com.godbeast.datamonitor.domain.chart.ChartPeriodPolicy
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartSeriesData
import com.godbeast.datamonitor.domain.chart.ChartSkeletonBuilder
import java.util.Calendar

internal class HomeChartLoader(
    private val applicationContext: Context,
    private val networkStatsDataSource: NetworkStatsDataSource,
) {
    private val monthlyResetDay = 1
    private val bucketCache = LinkedHashMap<String, LongArray>(64, 0.75f, true)
    private var bucketCachePeriodKey = ""
    private var cacheGeneration = 0L

    fun clear() = synchronized(bucketCache) {
        cacheGeneration++
        bucketCache.clear()
    }

    fun resolveDayAndMonthStarts(currentTime: Long, resetHour: Int, resetMinute: Int): Pair<Long, Long> {
        val calendar = Calendar.getInstance().apply {
            timeInMillis = currentTime
            set(Calendar.HOUR_OF_DAY, resetHour)
            set(Calendar.MINUTE, resetMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var startTimeDay = calendar.timeInMillis
        if (currentTime < startTimeDay) {
            calendar.add(Calendar.DAY_OF_YEAR, -1)
            startTimeDay = calendar.timeInMillis
        }

        val monthCalendar = (calendar.clone() as Calendar).apply {
            val clampedDay = monthlyResetDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH))
            set(Calendar.DAY_OF_MONTH, clampedDay)
            if (currentTime < timeInMillis) {
                add(Calendar.MONTH, -1)
                val prevMaxDay = getActualMaximum(Calendar.DAY_OF_MONTH)
                set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(prevMaxDay))
            }
        }
        return startTimeDay to monthCalendar.timeInMillis
    }

    suspend fun buildChartData(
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

        val periodBaseKey = "$range|$customStart|$customEnd|$resetHour|$resetMinute|$todayStart"
        val generation = synchronized(bucketCache) {
            if (periodBaseKey != bucketCachePeriodKey) {
                clear()
                bucketCachePeriodKey = periodBaseKey
            }
            cacheGeneration
        }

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
        val hourlyMap = if (unit == BucketUnit.HOURLY && starts.isNotEmpty()) {
            val epochDay = UsageArchive.usageDayOf(starts[0], resetHour, resetMinute).toEpochDay()
            val mask = db.hourMask(epochDay)
            HashMap<Int, LongArray>().apply {
                if (mask != 0L) {
                    db.readAppHours(epochDay).forEach { row ->
                        HourBlob.decode(row.hours).forEach { (h, v) ->
                            val acc = getOrPut(h) { LongArray(4) }
                            for (k in 0..3) acc[k] += v[k]
                        }
                    }
                    for (h in 0..23) {
                        if ((mask and (1L shl h)) != 0L) getOrPut(h) { LongArray(4) }
                    }
                }
            }
        } else {
            null
        }

        // Single-pass queryDetails fallback when any hourly slot is unarchived or live (2 Binder calls vs 48)
        val osHourlyBuckets = if (unit == BucketUnit.HOURLY && starts.isNotEmpty()) {
            val needsOsLookup = (0 until bucketCount).any { i ->
                val start = starts[i]
                val nextStart = if (i + 1 < bucketCount) starts[i + 1] else windowEnd + 1
                val endExclusive = minOf(nextStart, currentTime)
                endExclusive > start && (hourlyMap == null || i !in hourlyMap || endExclusive >= currentTime)
            }
            if (needsOsLookup) {
                networkStatsDataSource.queryDeviceWindowBuckets(
                    starts = starts,
                    windowStart = windowStart,
                    windowEndExclusive = minOf(windowEnd + 1L, currentTime),
                )
            } else {
                null
            }
        } else {
            null
        }

        for (i in 0 until bucketCount) {
            val start = starts[i]
            val nextStart = if (i + 1 < bucketCount) starts[i + 1] else windowEnd + 1
            val endExclusive = minOf(nextStart, currentTime)
            if (endExclusive <= start) continue

            val split = if (hourlyMap != null && i in hourlyMap && endExclusive < currentTime) {
                hourlyMap[i] ?: LongArray(4)
            } else if (osHourlyBuckets != null) {
                longArrayOf(
                    osHourlyBuckets.mobileDown[i],
                    osHourlyBuckets.mobileUp[i],
                    osHourlyBuckets.wifiDown[i],
                    osHourlyBuckets.wifiUp[i],
                )
            } else {
                cachedBucketSplit(start, endExclusive, unit, resetHour, resetMinute, currentTime, generation)
            }
            mobileDownBytes[i] = split[0]
            mobileUpBytes[i] = split[1]
            wifiDownBytes[i] = split[2]
            wifiUpBytes[i] = split[3]
            mobileBytes[i] = split[0] + split[1]
            wifiBytes[i] = split[2] + split[3]
            downBytes[i] = split[0] + split[2]
            upBytes[i] = split[1] + split[3]
        }

        var periodTotalsOverride: UsageSplit? = null
        var hourlyUnavailable = false
        if (unit == BucketUnit.HOURLY && starts.isNotEmpty() && windowEnd < todayStart) {
            val hourlySum = (0 until bucketCount).sumOf { mobileBytes[it] + wifiBytes[it] }
            val closedDay = UsageArchive.readClosedWindow(
                applicationContext, windowStart, windowEnd, resetHour, resetMinute
            )
            val authoritative = if (closedDay != null) {
                UsageSplit(
                    mobileDown = closedDay.cellularRx,
                    mobileUp = closedDay.cellularTx,
                    wifiDown = closedDay.wifiRx,
                    wifiUp = closedDay.wifiTx,
                )
            } else {
                val epochDay = UsageArchive.usageDayOf(starts[0], resetHour, resetMinute).toEpochDay()
                val appDays = db.readAppDays(epochDay, epochDay)
                if (appDays.isNotEmpty()) {
                    UsageSplit(
                        mobileDown = appDays.sumOf { it.cellularRx },
                        mobileUp = appDays.sumOf { it.cellularTx },
                        wifiDown = appDays.sumOf { it.wifiRx },
                        wifiUp = appDays.sumOf { it.wifiTx },
                    )
                } else {
                    null
                }
            }
            if (authoritative != null && authoritative.grandTotal > hourlySum) {
                periodTotalsOverride = authoritative
            }
            if (hourlySum == 0L && (authoritative?.grandTotal ?: 0L) > 0L) {
                hourlyUnavailable = true
            }
        }

        val maxValue = (0 until bucketCount).maxOfOrNull { mobileBytes[it] + wifiBytes[it] } ?: 0L
        val (chartCeilingBytes, yLabels) = ChartPeriodPolicy.computeScale(
            maxValueBytes = maxValue,
            minCeilingBytes = ChartPeriodPolicy.homeMinCeiling(range, unit),
            possibleCeilings = ChartPeriodPolicy.homeCeilings,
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

    private suspend fun cachedBucketSplit(
        start: Long,
        endExclusive: Long,
        unit: BucketUnit,
        resetHour: Int,
        resetMinute: Int,
        now: Long,
        generation: Long,
    ): LongArray {
        if (endExclusive >= now) {
            return networkStatsDataSource.queryDeviceSplitArray(start, endExclusive)
        }

        val key = "$unit:$start:$endExclusive"
        synchronized(bucketCache) {
            if (generation == cacheGeneration) bucketCache[key]?.let { return it }
        }

        val closedEndInclusive = endExclusive - 1L
        val archived = archiveBucketSplit(start, closedEndInclusive, unit, resetHour, resetMinute)
        val value = archived ?: networkStatsDataSource.queryDeviceSplitArray(
            startTime = start,
            endTime = endExclusive,
            maxBucketSpanMs = UsageArchive.MAX_BUCKET_SPAN_MS,
        ).also { split ->
            if (split[0] + split[1] + split[2] + split[3] > 0L && unit == BucketUnit.DAILY) {
                val epochDay = UsageArchive.usageDayOf(start, resetHour, resetMinute).toEpochDay()
                UsageHistoryDb.get(applicationContext)
                    .upsert(DayUsage(epochDay, split[0], split[1], split[2], split[3]))
            }
        }
        synchronized(bucketCache) {
            if (generation != cacheGeneration) return value
            if (bucketCache.size >= 256) {
                bucketCache.keys.firstOrNull()?.let { bucketCache.remove(it) }
            }
            bucketCache[key] = value
        }
        return value
    }

    private fun archiveBucketSplit(
        start: Long,
        end: Long,
        unit: BucketUnit,
        resetHour: Int,
        resetMinute: Int,
    ): LongArray? {
        if (unit != BucketUnit.HOURLY) {
            UsageArchive.readClosedWindow(applicationContext, start, end, resetHour, resetMinute)?.let { day ->
                return longArrayOf(day.cellularRx, day.cellularTx, day.wifiRx, day.wifiTx)
            }
        }
        val slices = AppUsageArchive.appsForWindow(
            applicationContext, start, end, resetHour, resetMinute, Int.MAX_VALUE,
        ) ?: return null
        val split = LongArray(4)
        slices.forEach { slice ->
            split[0] += slice.cellularRx
            split[1] += slice.cellularTx
            split[2] += slice.wifiRx
            split[3] += slice.wifiTx
        }
        return split
    }
}
