package com.godbeast.datamonitor.domain.chart

import com.godbeast.datamonitor.utils.SizeFormatter
import java.util.concurrent.TimeUnit

/**
 * Period navigation bounds, retention gating, and Y-axis ceiling calculations
 * shared across Home and AppDetail chart ViewModels.
 */
object ChartPeriodPolicy {
    private val FIVE_YEARS_MS = TimeUnit.DAYS.toMillis(5L * 365L)

    private const val KILOBYTE = 1024L
    private const val MEGABYTE = 1024L * KILOBYTE
    private const val GIGABYTE = 1024L * MEGABYTE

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
        1 * GIGABYTE, 1536 * MEGABYTE, 2 * GIGABYTE, 3 * GIGABYTE, 4 * GIGABYTE, 5 * GIGABYTE,
        6 * GIGABYTE, 8 * GIGABYTE, 10 * GIGABYTE, 12 * GIGABYTE, 15 * GIGABYTE, 20 * GIGABYTE,
        25 * GIGABYTE, 30 * GIGABYTE, 40 * GIGABYTE, 50 * GIGABYTE, 75 * GIGABYTE, 100 * GIGABYTE,
        150 * GIGABYTE, 200 * GIGABYTE,
    )

    val appDetailCeilings: List<Long> = listOf(
        100 * KILOBYTE, 250 * KILOBYTE, 500 * KILOBYTE,
        1 * MEGABYTE, 2 * MEGABYTE, 5 * MEGABYTE, 10 * MEGABYTE, 25 * MEGABYTE, 50 * MEGABYTE,
        100 * MEGABYTE, 250 * MEGABYTE, 500 * MEGABYTE, 750 * MEGABYTE,
        1 * GIGABYTE, 2 * GIGABYTE, 4 * GIGABYTE, 8 * GIGABYTE, 16 * GIGABYTE, 32 * GIGABYTE,
    )

    fun canGoBack(range: ChartRange, offset: Int): Boolean =
        -offset < (maxBackByRange[range] ?: 0)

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
