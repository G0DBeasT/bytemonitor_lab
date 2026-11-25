package com.godbeast.datamonitor.domain.chart

import com.godbeast.datamonitor.utils.DateFormats
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Pure calendar-math builder that constructs chart bucket boundaries, axis labels,
 * titles, and highlight indices for any [ChartRange] and [periodOffset].
 *
 * Shared by HomeViewModel and AppDetailViewModel (eliminates ~550 lines of duplicate code).
 */
object ChartSkeletonBuilder {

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
        timeZone: TimeZone = TimeZone.getDefault(),
    ): ChartSkeleton {
        val zoneId = timeZone.toZoneId()
        val starts = mutableListOf<Long>()
        var unit = BucketUnit.DAILY
        var customRangeEndMillis: Long? = null
        var windowStart = todayStart
        var windowEnd = currentTime

        when (range) {
            ChartRange.TODAY -> {
                unit = BucketUnit.HOURLY
                val dayCal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = todayStart
                    add(Calendar.DAY_OF_YEAR, periodOffset)
                }
                val dayStartForOffset = dayCal.timeInMillis
                val baseDateTime = Instant.ofEpochMilli(dayStartForOffset).atZone(zoneId).toLocalDateTime()
                for (hour in 0 until 24) {
                    starts.add(baseDateTime.plusHours(hour.toLong()).atZone(zoneId).toInstant().toEpochMilli())
                }
                val nextDayStart = (dayCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
                windowStart = dayStartForOffset
                windowEnd = (nextDayStart - 1).coerceAtMost(currentTime)
            }

            ChartRange.WEEK -> {
                unit = BucketUnit.DAILY
                val weekEndCal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = todayStart
                    add(Calendar.DAY_OF_YEAR, periodOffset * 7)
                }
                for (i in 6 downTo 0) {
                    starts.add((weekEndCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -i) }.timeInMillis)
                }
                windowStart = starts.first()
                val weekAfterEnd = (weekEndCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
                windowEnd = (weekAfterEnd - 1).coerceAtMost(currentTime)
            }

            ChartRange.MONTH -> {
                unit = BucketUnit.DAILY
                val monthCal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = monthStart
                    add(Calendar.MONTH, periodOffset)
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                val daysInMonth = monthCal.getActualMaximum(Calendar.DAY_OF_MONTH)
                for (d in 0 until daysInMonth) {
                    starts.add((monthCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, d) }.timeInMillis)
                }
                windowStart = starts.first()
                val nextMonthStart = (monthCal.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis
                windowEnd = (nextMonthStart - 1).coerceAtMost(currentTime)
            }

            ChartRange.YEAR -> {
                unit = BucketUnit.MONTHLY
                val yearCal = Calendar.getInstance(timeZone).apply {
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
                    Calendar.getInstance(timeZone).apply { timeInMillis = currentTime }.get(Calendar.MONTH)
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
                val fallbackStart = Calendar.getInstance(timeZone).apply {
                    timeInMillis = todayStart
                    add(Calendar.DAY_OF_YEAR, -29)
                }.timeInMillis
                val initialStart = if (customStart > 0L) customStart else fallbackStart
                val initialEnd = if (customEnd > 0L) customEnd else currentTime

                val startCal = Calendar.getInstance(timeZone).apply {
                    timeInMillis = minOf(initialStart, initialEnd)
                    set(Calendar.HOUR_OF_DAY, resetHour)
                    set(Calendar.MINUTE, resetMinute)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val endCal = Calendar.getInstance(timeZone).apply {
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
                val dayAfterEnd = (endCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
                windowEnd = (dayAfterEnd - 1).coerceAtMost(currentTime)
                val startLocalDate = Instant.ofEpochMilli(startMillis).atZone(zoneId).toLocalDate()
                val endLocalDate = Instant.ofEpochMilli(endDayStart).atZone(zoneId).toLocalDate()
                val dayCount = (ChronoUnit.DAYS.between(startLocalDate, endLocalDate).toInt() + 1).coerceAtLeast(1)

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
            Calendar.getInstance(timeZone).apply { timeInMillis = millis }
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
                starts.indexOfLast { it <= currentTime }.coerceIn(0, dates.lastIndex)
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

        val firstDate = dates.first()
        val lastDate = dates.last()
        val customEndCal = customRangeEndMillis?.let {
            Calendar.getInstance(timeZone).apply { timeInMillis = it }
        } ?: lastDate
        val currentYear = Calendar.getInstance(timeZone).apply { timeInMillis = currentTime }.get(Calendar.YEAR)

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
                DateFormats.format(DateFormats.FULL, customEndCal)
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
                    DateFormats.format(DateFormats.FULL, customEndCal)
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
