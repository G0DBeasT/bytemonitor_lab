package com.godbeast.datamonitor.domain.chart

import com.godbeast.datamonitor.utils.DateFormats
import java.util.Calendar
import java.util.Locale

/**
 * Pure calendar-math builder that constructs chart bucket boundaries, axis labels,
 * titles, and highlight indices for any [ChartRange] and [periodOffset].
 *
 * Shared by HomeViewModel and AppDetailViewModel (eliminates ~550 lines of duplicate code).
 */
object ChartSkeletonBuilder {

    private const val HOUR_MILLIS = 60L * 60L * 1000L
    private const val DAY_MILLIS = 24L * HOUR_MILLIS

    fun build(
        range: ChartRange,
        customStart: Long,
        customEnd: Long,
        resetHour: Int,
        resetMinute: Int,
        currentTime: Long,
        todayStart: Long,
        monthStart: Long,
        periodOffset: Int,
        todayLabel: String = "Today",
    ): ChartSkeleton {
        val starts = mutableListOf<Long>()
        var unit = BucketUnit.DAILY
        var customRangeEndMillis: Long? = null
        var windowStart = todayStart
        var windowEnd = currentTime

        when (range) {
            ChartRange.TODAY -> {
                unit = BucketUnit.HOURLY
                val dayStartForOffset = todayStart + periodOffset * DAY_MILLIS
                for (hour in 0 until 24) {
                    starts.add(dayStartForOffset + hour * HOUR_MILLIS)
                }
                windowStart = dayStartForOffset
                windowEnd = (dayStartForOffset + DAY_MILLIS - 1).coerceAtMost(currentTime)
            }

            ChartRange.WEEK -> {
                unit = BucketUnit.DAILY
                val weekEnd = todayStart + periodOffset * 7L * DAY_MILLIS
                for (i in 6 downTo 0) {
                    starts.add(weekEnd - i * DAY_MILLIS)
                }
                windowStart = weekEnd - 6 * DAY_MILLIS
                windowEnd = (weekEnd + DAY_MILLIS - 1).coerceAtMost(currentTime)
            }

            ChartRange.MONTH -> {
                unit = BucketUnit.DAILY
                val monthCal = Calendar.getInstance().apply { timeInMillis = monthStart }
                monthCal.add(Calendar.MONTH, periodOffset)
                monthCal.set(Calendar.DAY_OF_MONTH, 1)
                val firstDay = monthCal.timeInMillis

                val lastDay = (monthCal.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
                }.timeInMillis

                var day = firstDay
                while (day <= lastDay) {
                    starts.add(day)
                    day += DAY_MILLIS
                }
                windowStart = firstDay
                windowEnd = (lastDay + DAY_MILLIS - 1).coerceAtMost(currentTime)
            }

            ChartRange.YEAR -> {
                unit = BucketUnit.MONTHLY
                val yearCal = Calendar.getInstance().apply {
                    timeInMillis = todayStart
                    add(Calendar.YEAR, periodOffset)
                    set(Calendar.MONTH, Calendar.JANUARY)
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val yearStart = yearCal.timeInMillis
                val lastMonth = if (periodOffset == 0) {
                    Calendar.getInstance().apply { timeInMillis = currentTime }.get(Calendar.MONTH)
                } else {
                    Calendar.DECEMBER
                }
                for (month in 0..lastMonth) {
                    val cal = (yearCal.clone() as Calendar).apply { set(Calendar.MONTH, month) }
                    starts.add(cal.timeInMillis)
                }
                windowStart = yearStart
                windowEnd = (yearCal.clone() as Calendar).apply {
                    set(Calendar.MONTH, Calendar.DECEMBER)
                    set(Calendar.DAY_OF_MONTH, 31)
                    add(Calendar.DAY_OF_YEAR, 1)
                }.timeInMillis.let { it - 1 }.coerceAtMost(currentTime)
            }

            ChartRange.CUSTOM -> {
                val fallbackStart = todayStart - 29L * DAY_MILLIS
                val initialStart = if (customStart > 0L) customStart else fallbackStart
                val initialEnd = if (customEnd > 0L) customEnd else currentTime

                val startCal = Calendar.getInstance().apply {
                    timeInMillis = minOf(initialStart, initialEnd)
                    set(Calendar.HOUR_OF_DAY, resetHour)
                    set(Calendar.MINUTE, resetMinute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val endCal = Calendar.getInstance().apply {
                    timeInMillis = maxOf(initialStart, initialEnd)
                    set(Calendar.HOUR_OF_DAY, resetHour)
                    set(Calendar.MINUTE, resetMinute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }

                val startMillis = startCal.timeInMillis
                val endDayStart = endCal.timeInMillis
                customRangeEndMillis = endDayStart
                windowStart = startMillis
                windowEnd = (endDayStart + DAY_MILLIS - 1).coerceAtMost(currentTime)
                val dayCount = (((endDayStart - startMillis) / DAY_MILLIS).toInt() + 1).coerceAtLeast(1)

                when {
                    dayCount <= 31 -> {
                        unit = BucketUnit.DAILY
                        var day = startCal.clone() as Calendar
                        while (day.timeInMillis <= endDayStart) {
                            starts.add(day.timeInMillis)
                            day = (day.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
                        }
                    }

                    dayCount <= 120 -> {
                        unit = BucketUnit.WEEKLY
                        var week = startCal.clone() as Calendar
                        while (week.timeInMillis <= endDayStart) {
                            starts.add(week.timeInMillis)
                            week = (week.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 7) }
                        }
                    }

                    else -> {
                        unit = BucketUnit.MONTHLY
                        var month = (startCal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
                        while (month.timeInMillis <= endDayStart) {
                            starts.add(month.timeInMillis)
                            month = (month.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
                        }
                    }
                }
            }
        }

        if (starts.isEmpty()) starts.add(todayStart)

        val locale = Locale.ENGLISH
        val dates = starts.map { millis ->
            Calendar.getInstance().apply { timeInMillis = millis }
        }

        val labels = dates.mapIndexed { index, cal ->
            when (range) {
                ChartRange.TODAY ->
                    DateFormats.format(DateFormats.HOUR, cal)
                        .replace(" ", "")
                        .removeSuffix("M")
                        .lowercase(locale)
                ChartRange.WEEK -> if (index == dates.lastIndex && periodOffset == 0) todayLabel
                else DateFormats.format(DateFormats.WEEKDAY, cal)
                ChartRange.MONTH -> if (index == 0) DateFormats.format(DateFormats.MONTH, cal)
                else DateFormats.format(DateFormats.DAY_NUMBER, cal)

                ChartRange.YEAR -> DateFormats.format(DateFormats.MONTH, cal)

                ChartRange.CUSTOM -> when (unit) {
                    BucketUnit.DAILY -> DateFormats.format(DateFormats.DAY_NUMBER, cal)
                    BucketUnit.WEEKLY -> DateFormats.format(DateFormats.DAY_MONTH, cal)
                    BucketUnit.MONTHLY -> DateFormats.format(DateFormats.MONTH, cal)
                    BucketUnit.HOURLY ->
                        DateFormats.format(DateFormats.HOUR, cal)
                            .replace(" ", "")
                            .removeSuffix("M")
                            .lowercase(locale)
                }
            }
        }

        val highlightIndex = when {
            range == ChartRange.TODAY && periodOffset == 0 -> {
                (((currentTime - todayStart) / HOUR_MILLIS).toInt()).coerceIn(0, dates.lastIndex)
            }
            periodOffset != 0 -> -1
            range == ChartRange.CUSTOM && dates.last().timeInMillis < todayStart -> -1
            else -> dates.lastIndex
        }

        val bucketCount = starts.size
        val step = when {
            bucketCount <= 14 -> 1
            range == ChartRange.TODAY -> 4
            bucketCount <= 18 -> 2
            bucketCount <= 26 -> 4
            bucketCount <= 32 -> 5
            else -> 8
        }
        val axisLabels = labels.mapIndexed { index, label ->
            val pinned = bucketCount <= 12 && index == highlightIndex
            if (index % step == 0 || pinned) label else ""
        }

        val firstDate = dates.first().time
        val lastDate = dates.last().time
        val currentYear = Calendar.getInstance().apply { timeInMillis = currentTime }.get(Calendar.YEAR)

        val title = when (range) {
            ChartRange.TODAY ->
                if (periodOffset == 0) todayLabel else DateFormats.format(DateFormats.DAY_MONTH, firstDate)
            ChartRange.WEEK -> "${DateFormats.format(DateFormats.DAY_MONTH, firstDate)} – ${DateFormats.format(DateFormats.DAY_MONTH, lastDate)}"
            ChartRange.MONTH ->
                if (dates.first().get(Calendar.YEAR) == currentYear) {
                    DateFormats.format(DateFormats.MONTH_NAME, firstDate)
                } else {
                    DateFormats.format(DateFormats.MONTH_NAME_YEAR, firstDate)
                }
            ChartRange.YEAR -> DateFormats.format(DateFormats.YEAR, firstDate)
            ChartRange.CUSTOM -> "${DateFormats.format(DateFormats.DAY_MONTH, firstDate)} – ${DateFormats.format(DateFormats.DAY_MONTH, lastDate)}"
        }

        val subtitle = when (range) {
            ChartRange.TODAY -> DateFormats.format(DateFormats.FULL, firstDate)
            ChartRange.WEEK -> "${DateFormats.format(DateFormats.DAY_MONTH, firstDate)} – ${DateFormats.format(DateFormats.FULL, lastDate)}"
            ChartRange.MONTH -> DateFormats.format(DateFormats.MONTH_NAME_YEAR, firstDate)
            ChartRange.YEAR -> if (dates.size < 12) {
                "${DateFormats.format(DateFormats.MONTH, firstDate)} – ${DateFormats.format(DateFormats.MONTH, lastDate)} ${DateFormats.format(DateFormats.YEAR, firstDate)}"
            } else {
                DateFormats.format(DateFormats.YEAR, firstDate)
            }
            ChartRange.CUSTOM -> "${DateFormats.format(DateFormats.FULL, firstDate)} – ${
                DateFormats.format(DateFormats.FULL, customRangeEndMillis ?: lastDate)
            }"
        }

        val caption = when (range) {
            ChartRange.TODAY -> DateFormats.format(DateFormats.FULL, firstDate)
            ChartRange.WEEK, ChartRange.MONTH ->
                "${DateFormats.format(DateFormats.DAY_MONTH, firstDate)} – ${DateFormats.format(DateFormats.FULL, lastDate)}"
            ChartRange.YEAR -> if (dates.size < 12) {
                "${DateFormats.format(DateFormats.MONTH, firstDate)} – ${DateFormats.format(DateFormats.MONTH, lastDate)} ${DateFormats.format(DateFormats.YEAR, firstDate)}"
            } else {
                "${DateFormats.format(DateFormats.MONTH_FULL_YEAR, firstDate)} – ${DateFormats.format(DateFormats.MONTH_FULL_YEAR, lastDate)}"
            }
            ChartRange.CUSTOM ->
                if (dates.size == 1) DateFormats.format(DateFormats.FULL, firstDate)
                else "${DateFormats.format(DateFormats.FULL, firstDate)} – ${
                    DateFormats.format(DateFormats.FULL, customRangeEndMillis ?: lastDate)
                }"
        }

        return ChartSkeleton(
            starts = starts,
            unit = unit,
            windowStart = windowStart,
            windowEnd = windowEnd,
            dates = dates,
            labels = labels,
            axisLabels = axisLabels,
            highlightIndex = highlightIndex,
            title = title,
            subtitle = subtitle,
            caption = caption,
            customRangeEndMillis = customRangeEndMillis,
        )
    }
}
