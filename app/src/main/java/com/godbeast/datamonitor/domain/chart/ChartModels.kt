package com.godbeast.datamonitor.domain.chart

import com.godbeast.datamonitor.data.network.UsageSplit
import com.godbeast.datamonitor.ui.components.charts.UsageBarBucket
import java.util.Calendar

/** Transport filter applied to bar charts, summary counters, and app breakdown lists. */
enum class ChartType {
    COMBINED,
    WIFI,
    MOBILE,
}

/** Period displayed by the Home and AppDetail bar charts. */
enum class ChartRange {
    TODAY,
    WEEK,
    MONTH,
    YEAR,
    CUSTOM,
}

/** Time granularity of each bucket inside a [ChartSkeleton]. */
enum class BucketUnit {
    HOURLY,
    DAILY,
    WEEKLY,
    MONTHLY,
}

/** Aggregated traffic totals for a period or a single selected bar. */
data class ChartTotals(
    val down: Long = 0L,
    val up: Long = 0L,
    val wifi: Long = 0L,
    val mobile: Long = 0L,
    val total: Long = 0L,
)

/** Calendar bucket boundaries, axis labels, and header metadata for a chart period. */
data class ChartSkeleton(
    val starts: List<Long>,
    val unit: BucketUnit,
    val windowStart: Long,
    val windowEnd: Long,
    val dates: List<Calendar>,
    val labels: List<String>,
    val axisLabels: List<String>,
    val highlightIndex: Int,
    val title: String,
    val subtitle: String,
    val caption: String,
    val customRangeEndMillis: Long? = null,
)

/**
 * Shared chart dataset used by both HomeViewModel and AppDetailViewModel.
 */
data class ChartSeriesData(
    val skeleton: ChartSkeleton,
    val mobile: List<Float>,
    val wifi: List<Float>,
    val yLabels: List<String>,
    val maxLabel: String,
    val mobileBytes: LongArray,
    val wifiBytes: LongArray,
    val downBytes: LongArray,
    val upBytes: LongArray,
    val mobileDownBytes: LongArray? = null,
    val mobileUpBytes: LongArray? = null,
    val wifiDownBytes: LongArray? = null,
    val wifiUpBytes: LongArray? = null,
    val periodTotalsOverride: UsageSplit? = null,
    val isHourlyUnavailable: Boolean = false,
) {
    val labels: List<String> get() = skeleton.labels
    val axisLabels: List<String> get() = skeleton.axisLabels
    val dates: List<Calendar> get() = skeleton.dates
    val highlightIndex: Int get() = skeleton.highlightIndex
    val caption: String get() = skeleton.caption
    val title: String get() = skeleton.title
    val subtitle: String get() = skeleton.subtitle
    val starts: List<Long> get() = skeleton.starts
    val windowStart: Long get() = skeleton.windowStart
    val windowEnd: Long get() = skeleton.windowEnd
    val unit: BucketUnit get() = skeleton.unit

    fun bucketStart(index: Int): Long = starts.getOrElse(index) { windowStart }

    fun bucketEnd(index: Int, now: Long): Long {
        val start = bucketStart(index)
        val next = starts.getOrNull(index + 1) ?: Calendar.getInstance().apply {
            timeInMillis = start
            when (unit) {
                BucketUnit.HOURLY -> add(Calendar.HOUR_OF_DAY, 1)
                BucketUnit.DAILY -> add(Calendar.DAY_OF_YEAR, 1)
                BucketUnit.WEEKLY -> add(Calendar.DAY_OF_YEAR, 7)
                BucketUnit.MONTHLY -> add(Calendar.MONTH, 1)
            }
        }.timeInMillis
        return (next - 1L).coerceAtMost(now)
    }

    private val hasExactTransportSplit: Boolean
        get() = mobileDownBytes != null &&
            mobileUpBytes != null &&
            wifiDownBytes != null &&
            wifiUpBytes != null

    /** Totals of the whole period, or of a single bucket when [index] is in bounds. */
    fun totalsFor(index: Int, metric: ChartType): ChartTotals {
        if (index !in starts.indices && periodTotalsOverride != null) {
            return when (metric) {
                ChartType.COMBINED -> ChartTotals(
                    down = periodTotalsOverride.totalDown,
                    up = periodTotalsOverride.totalUp,
                    wifi = periodTotalsOverride.wifiTotal,
                    mobile = periodTotalsOverride.mobileTotal,
                    total = periodTotalsOverride.grandTotal,
                )
                ChartType.WIFI -> ChartTotals(
                    down = periodTotalsOverride.wifiDown,
                    up = periodTotalsOverride.wifiUp,
                    wifi = periodTotalsOverride.wifiTotal,
                    mobile = 0L,
                    total = periodTotalsOverride.wifiTotal,
                )
                ChartType.MOBILE -> ChartTotals(
                    down = periodTotalsOverride.mobileDown,
                    up = periodTotalsOverride.mobileUp,
                    wifi = 0L,
                    mobile = periodTotalsOverride.mobileTotal,
                    total = periodTotalsOverride.mobileTotal,
                )
            }
        }

        val indices = if (index in starts.indices) index..index else starts.indices
        if (hasExactTransportSplit) {
            var mDown = 0L
            var mUp = 0L
            var wDown = 0L
            var wUp = 0L
            for (i in indices) {
                mDown += mobileDownBytes!![i]
                mUp += mobileUpBytes!![i]
                wDown += wifiDownBytes!![i]
                wUp += wifiUpBytes!![i]
            }
            return when (metric) {
                ChartType.COMBINED -> ChartTotals(
                    down = mDown + wDown,
                    up = mUp + wUp,
                    wifi = wDown + wUp,
                    mobile = mDown + mUp,
                    total = mDown + mUp + wDown + wUp,
                )
                ChartType.WIFI -> ChartTotals(
                    down = wDown,
                    up = wUp,
                    wifi = wDown + wUp,
                    mobile = 0L,
                    total = wDown + wUp,
                )
                ChartType.MOBILE -> ChartTotals(
                    down = mDown,
                    up = mUp,
                    wifi = 0L,
                    mobile = mDown + mUp,
                    total = mDown + mUp,
                )
            }
        }

        var down = 0L
        var up = 0L
        var wifi = 0L
        var mobile = 0L
        for (i in indices) {
            down += downBytes[i]
            up += upBytes[i]
            wifi += wifiBytes[i]
            mobile += mobileBytes[i]
        }
        val directionRatio = if (down + up > 0L) down.toDouble() / (down + up) else 1.0
        return when (metric) {
            ChartType.COMBINED -> ChartTotals(down, up, wifi, mobile, down + up)
            ChartType.WIFI -> {
                val estDown = (wifi * directionRatio).toLong()
                ChartTotals(estDown, wifi - estDown, wifi = wifi, mobile = 0L, total = wifi)
            }
            ChartType.MOBILE -> {
                val estDown = (mobile * directionRatio).toLong()
                ChartTotals(estDown, mobile - estDown, wifi = 0L, mobile = mobile, total = mobile)
            }
        }
    }

    /** Maps raw series arrays to dual-segment stacked UI buckets for InteractiveScrubBarChart. */
    fun toUiBuckets(metric: ChartType): List<UsageBarBucket> =
        starts.indices.map { i ->
            val down: Long
            val up: Long
            if (hasExactTransportSplit) {
                val mDown = mobileDownBytes!!.getOrElse(i) { 0L }
                val mUp = mobileUpBytes!!.getOrElse(i) { 0L }
                val wDown = wifiDownBytes!!.getOrElse(i) { 0L }
                val wUp = wifiUpBytes!!.getOrElse(i) { 0L }
                down = when (metric) {
                    ChartType.WIFI -> wDown
                    ChartType.MOBILE -> mDown
                    ChartType.COMBINED -> mDown + wDown
                }
                up = when (metric) {
                    ChartType.WIFI -> wUp
                    ChartType.MOBILE -> mUp
                    ChartType.COMBINED -> mUp + wUp
                }
            } else {
                val rawDown = downBytes.getOrElse(i) { 0L }
                val rawUp = upBytes.getOrElse(i) { 0L }
                val rawTotal = rawDown + rawUp
                val ratio = if (rawTotal > 0L) rawDown.toDouble() / rawTotal else 1.0
                down = when (metric) {
                    ChartType.WIFI -> (wifiBytes.getOrElse(i) { 0L } * ratio).toLong()
                    ChartType.MOBILE -> (mobileBytes.getOrElse(i) { 0L } * ratio).toLong()
                    ChartType.COMBINED -> rawDown
                }
                up = when (metric) {
                    ChartType.WIFI -> wifiBytes.getOrElse(i) { 0L } - down
                    ChartType.MOBILE -> mobileBytes.getOrElse(i) { 0L } - down
                    ChartType.COMBINED -> rawUp
                }
            }
            UsageBarBucket(
                label = axisLabels.getOrNull(i) ?: "",
                downloadBytes = down,
                uploadBytes = up,
            )
        }
}
