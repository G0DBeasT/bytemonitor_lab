package com.godbeast.datamonitor.domain.chart

import com.godbeast.datamonitor.utils.SizeFormatter
import java.util.concurrent.TimeUnit

/**
 * Period navigation bounds, retention gating, and Y-axis ceiling calculations
 * shared across Home and AppDetail chart ViewModels.
 */
object ChartPeriodPolicy {
    private val FIVE_YEARS_MS = TimeUnit.DAYS.toMillis(5L * 365L)

    private const val KILOBYTE = 1000L
    private const val MEGABYTE = 1000L * KILOBYTE
    private const val GIGABYTE = 1000L * MEGABYTE
    private const val TERABYTE = 1000L * GIGABYTE

    /** How many periods back navigation arrows/swipes can walk, per [ChartRange]. */
    val maxBackByRange: Map<ChartRange, Int> = mapOf(
        ChartRange.TODAY to 1826,
        ChartRange.WEEK to 261,
        ChartRange.MONTH to 1200,
        ChartRange.YEAR to 100,
        ChartRange.CUSTOM to 0,
    )

    val homeCeilings: List<Long> = listOf(
        MEGABYTE, 2 * MEGABYTE, 5 * MEGABYTE, 10 * MEGABYTE, 25 * MEGABYTE, 50 * MEGABYTE,
        100 * MEGABYTE, 250 * MEGABYTE, 500 * MEGABYTE, 750 * MEGABYTE,
        1 * GIGABYTE, 1500 * MEGABYTE, 2 * GIGABYTE, 3 * GIGABYTE, 4 * GIGABYTE, 5 * GIGABYTE,
        6 * GIGABYTE, 8 * GIGABYTE, 10 * GIGABYTE, 12 * GIGABYTE, 15 * GIGABYTE, 20 * GIGABYTE,
        25 * GIGABYTE, 30 * GIGABYTE, 40 * GIGABYTE, 50 * GIGABYTE, 75 * GIGABYTE, 100 * GIGABYTE,
        150 * GIGABYTE, 200 * GIGABYTE, 250 * GIGABYTE, 300 * GIGABYTE, 400 * GIGABYTE,
        500 * GIGABYTE, 750 * GIGABYTE,
        1 * TERABYTE, 1500 * GIGABYTE, 2 * TERABYTE, 3 * TERABYTE, 5 * TERABYTE, 10 * TERABYTE,
    )

    val appDetailCeilings: List<Long> = listOf(
        100 * KILOBYTE, 250 * KILOBYTE, 500 * KILOBYTE,
        1 * MEGABYTE, 2 * MEGABYTE, 5 * MEGABYTE, 10 * MEGABYTE, 25 * MEGABYTE, 50 * MEGABYTE,
        100 * MEGABYTE, 250 * MEGABYTE, 500 * MEGABYTE, 750 * MEGABYTE,
        1 * GIGABYTE, 2 * GIGABYTE, 4 * GIGABYTE, 8 * GIGABYTE, 16 * GIGABYTE, 32 * GIGABYTE,
        64 * GIGABYTE, 128 * GIGABYTE, 256 * GIGABYTE, 512 * GIGABYTE, 1 * TERABYTE,
    )

    /**
     * Computes how many periods back the user may navigate for [range] given [earliestDataDay].
     *
     * Rules:
     * - If [earliestDataDay] is null or after [today], returns 0 (locked to current period).
     * - Partial first periods (e.g., data starts mid-August or mid-week) include that entire
     *   calendar period so its full X-axis renders with bars only on days that have data.
     * - Empty gap periods strictly between [earliestDataDay] and [today] remain reachable.
     * - Respects the static retention hard cap [maxBackByRange].
     */
    fun maxBackOffset(
        range: ChartRange,
        earliestDataDay: java.time.LocalDate?,
        today: java.time.LocalDate = java.time.LocalDate.now(),
    ): Int {
        val hardCap = maxBackByRange[range] ?: 0
        if (hardCap == 0 || earliestDataDay == null || earliestDataDay.isAfter(today)) return 0

        val dynamic = when (range) {
            ChartRange.TODAY -> java.time.temporal.ChronoUnit.DAYS.between(earliestDataDay, today).toInt()
            ChartRange.WEEK -> {
                // Match ChartSkeletonBuilder's fixed Sunday–Saturday calendar week
                val earliestSun = earliestDataDay.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SUNDAY))
                val todaySun = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SUNDAY))
                java.time.temporal.ChronoUnit.WEEKS.between(earliestSun, todaySun).toInt()
            }
            ChartRange.MONTH -> {
                val earliestYm = java.time.YearMonth.from(earliestDataDay)
                val todayYm = java.time.YearMonth.from(today)
                java.time.temporal.ChronoUnit.MONTHS.between(earliestYm, todayYm).toInt()
            }
            ChartRange.YEAR -> today.year - earliestDataDay.year
            ChartRange.CUSTOM -> 0
        }
        return dynamic.coerceIn(0, hardCap)
    }

    fun minOffsetForEarliestDay(
        range: ChartRange,
        todayEpochDay: Long,
        earliestDataEpochDay: Long?,
    ): Int {
        if (earliestDataEpochDay == null || earliestDataEpochDay > todayEpochDay) return 0
        val today = java.time.LocalDate.ofEpochDay(todayEpochDay)
        val earliest = java.time.LocalDate.ofEpochDay(earliestDataEpochDay)
        return -maxBackOffset(range, earliest, today)
    }

    fun canGoBack(
        range: ChartRange,
        offset: Int,
        earliestDataDay: java.time.LocalDate?,
        today: java.time.LocalDate = java.time.LocalDate.now(),
    ): Boolean = -offset < maxBackOffset(range, earliestDataDay, today)

    fun canGoForward(offset: Int): Boolean = offset < 0

    fun isDailyEnabled(windowStartMillis: Long?, nowMillis: Long = System.currentTimeMillis()): Boolean =
        (windowStartMillis ?: nowMillis) >= (nowMillis - FIVE_YEARS_MS)

    fun homeMinCeiling(range: ChartRange, unit: BucketUnit): Long = when (range) {
        ChartRange.TODAY -> 10L * MEGABYTE
        ChartRange.WEEK -> 100L * MEGABYTE
        ChartRange.MONTH -> 500L * MEGABYTE
        ChartRange.YEAR -> 5L * GIGABYTE
        ChartRange.CUSTOM -> when (unit) {
            BucketUnit.HOURLY -> 10L * MEGABYTE
            BucketUnit.DAILY -> 100L * MEGABYTE
            BucketUnit.WEEKLY -> 500L * MEGABYTE
            BucketUnit.MONTHLY -> 5L * GIGABYTE
        }
    }

    /**
     * Computes a human-friendly chart ceiling and 5 Y-axis labels `[max, 75%, 50%, 25%, 0 B]`.
     */
    fun computeScale(
        maxValueBytes: Long,
        minCeilingBytes: Long = 100L * KILOBYTE,
        possibleCeilings: List<Long> = appDetailCeilings,
    ): Pair<Double, List<String>> {
        val rawCeiling = maxValueBytes.coerceAtLeast(minCeilingBytes)
        val ceilingBytes = possibleCeilings.firstOrNull { it >= rawCeiling }?.toDouble()
            ?: (rawCeiling * 1.2)
        val maxLabel = SizeFormatter.format(ceilingBytes.toLong())
        val yLabels = listOf(
            maxLabel,
            SizeFormatter.format((ceilingBytes * 0.75).toLong()),
            SizeFormatter.format((ceilingBytes * 0.50).toLong()),
            SizeFormatter.format((ceilingBytes * 0.25).toLong()),
            SizeFormatter.format(0L),
        )
        return ceilingBytes to yLabels
    }
}
