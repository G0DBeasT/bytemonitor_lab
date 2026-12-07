package com.godbeast.datamonitor.ui.viewmodels

import android.app.usage.NetworkStats
import android.content.Context
import android.util.LruCache
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.data.network.NetworkStatsDataSource
import com.godbeast.datamonitor.data.network.UsageSplit
import com.godbeast.datamonitor.domain.chart.BucketUnit
import com.godbeast.datamonitor.domain.chart.ChartHeaderTitle
import com.godbeast.datamonitor.domain.chart.ChartPeriodPolicy
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartSeriesData
import com.godbeast.datamonitor.domain.chart.ChartSkeletonBuilder
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.components.charts.UsageBarBucket
import com.godbeast.datamonitor.utils.DateFormats
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel managing data usage graphs, range navigation, and summary statistics
 * for a single specific application or system service.
 */
class AppDetailViewModel(
    private val applicationContext: Context,
    val appUsage: AppUsageInfo,
    initialRange: ChartRange = ChartRange.TODAY,
    initialChartType: ChartType = ChartType.COMBINED,
    initialPeriodOffset: Int = 0,
    private val repository: UserPreferencesRepository = UserPreferencesRepository(applicationContext),
    private val networkStatsDataSource: NetworkStatsDataSource = NetworkStatsDataSource(applicationContext),
) : ViewModel() {

    private var _chartRange by mutableStateOf(initialRange)
    val chartRange: ChartRange get() = _chartRange
    var chartCustomStartMillis by mutableLongStateOf(0L)
        private set
    var chartCustomEndMillis by mutableLongStateOf(0L)
        private set

    private var _selectedChartType = mutableStateOf(initialChartType)
    val selectedChartType: State<ChartType> = _selectedChartType

    var chartPeriodOffset by mutableIntStateOf(initialPeriodOffset)
        private set
    var earliestDataDay by mutableStateOf<java.time.LocalDate?>(null)
        private set
    var chartSelectedIndex by mutableIntStateOf(-1)
        private set

    var chartLabels by mutableStateOf<List<String>>(emptyList())
    var chartAxisLabels by mutableStateOf<List<String>>(emptyList())
    var chartDates by mutableStateOf<List<Calendar>>(emptyList())
    var chartMobileData by mutableStateOf<List<Float>>(emptyList())
    var chartWifiData by mutableStateOf<List<Float>>(emptyList())
    var chartYAxisLabels by mutableStateOf(listOf("2 GB", "1.5 GB", "1 GB", "0.5 GB", "0 GB"))
    var chartMaxLabel by mutableStateOf("0 B")
    var chartHighlightIndex by mutableIntStateOf(-1)
    var chartRangeCaption by mutableStateOf("")
    var chartTitle by mutableStateOf("")
    var chartHeaderTitle by mutableStateOf(ChartHeaderTitle(""))
        private set
    var chartSubtitle by mutableStateOf("")

    var chartBuckets by mutableStateOf<List<UsageBarBucket>>(emptyList())
        private set
    var selectedBucketLabel by mutableStateOf("")
        private set

    // Pre-seed summary counters immediately from the tapped AppUsageInfo row on Frame 1.
    var periodDownBytes by mutableLongStateOf(appUsage.downUsage)
        private set
    var periodUpBytes by mutableLongStateOf(appUsage.upUsage)
        private set
    var periodWifiBytes by mutableLongStateOf(appUsage.wifiUsage)
        private set
    var periodMobileBytes by mutableLongStateOf(appUsage.cellUsage)
        private set
    var periodTotalBytes by mutableLongStateOf(appUsage.totalUsage)
        private set

    var chartAnimationEpoch by mutableIntStateOf(0)
        private set
    var isChartLoading by mutableStateOf(true)
        private set
    var isHourlyUnavailable by mutableStateOf(false)
        private set

    private var resetHour = 0
    private var resetMinute = 0
    private var uids: Set<Int> = emptySet()
    private var uidsResolved = false
    private var currentChartData: ChartSeriesData? = null
    private var loadJob: Job? = null

    init {
        seedInitialChartSkeleton()
        loadData()
    }

    fun isDailyEnabled(): Boolean = ChartPeriodPolicy.isDailyEnabled(currentChartData?.windowStart)

    fun setChartRange(range: ChartRange) {
        if (_chartRange == range && range != ChartRange.CUSTOM) return
        _chartRange = range
        chartPeriodOffset = 0
        chartSelectedIndex = -1
        chartAnimationEpoch++
        seedInitialChartSkeleton()
        loadData()
    }

    fun updateChartType(type: ChartType) {
        if (_selectedChartType.value == type) return
        _selectedChartType.value = type
        chartSelectedIndex = -1
        chartAnimationEpoch++
        currentChartData?.let { chartBuckets = it.toUiBuckets(type) }
        applyChartTotals()
    }

    fun shiftChartPeriod(delta: Int) {
        val today = UsageArchive.usageDayOf(System.currentTimeMillis(), resetHour, resetMinute)
        val maxBack = ChartPeriodPolicy.maxBackOffset(chartRange, earliestDataDay, today)
        val next = (chartPeriodOffset + delta).coerceIn(-maxBack, 0)
        if (next == chartPeriodOffset) return
        chartPeriodOffset = next
        chartSelectedIndex = -1
        chartAnimationEpoch++
        seedInitialChartSkeleton()
        loadData()
    }

    fun canGoBack(): Boolean {
        val today = UsageArchive.usageDayOf(System.currentTimeMillis(), resetHour, resetMinute)
        return ChartPeriodPolicy.canGoBack(chartRange, chartPeriodOffset, earliestDataDay, today)
    }

    fun canGoForward(): Boolean = ChartPeriodPolicy.canGoForward(chartPeriodOffset)

    fun selectChartBucket(index: Int) {
        chartSelectedIndex = if (chartSelectedIndex == index) -1 else index
        applyChartTotals()
    }

    fun setChartCustomRange(start: Long, end: Long) {
        chartCustomStartMillis = minOf(start, end)
        chartCustomEndMillis = maxOf(start, end)
        chartPeriodOffset = 0
        chartSelectedIndex = -1
        chartAnimationEpoch++
        seedInitialChartSkeleton()
        loadData()
    }

    private fun applyChartTotals() {
        val data = currentChartData ?: return
        val metric = _selectedChartType.value
        val index = if (chartSelectedIndex in data.dates.indices) chartSelectedIndex else -1
        val totals = data.totalsFor(index, metric)

        periodDownBytes = totals.down
        periodUpBytes = totals.up
        periodWifiBytes = totals.wifi
        periodMobileBytes = totals.mobile
        periodTotalBytes = totals.total

        chartHeaderTitle = data.skeleton.headerTitleFor(_chartRange, index)
        selectedBucketLabel = if (index >= 0) {
            when (_chartRange) {
                ChartRange.TODAY -> data.skeleton.hourRangeLabel(index)
                ChartRange.YEAR -> data.dates.getOrNull(index)?.let { DateFormats.format(DateFormats.MONTH_FULL_YEAR, it) } ?: ""
                else -> data.dates.getOrNull(index)?.let { DateFormats.format(DateFormats.DAY_MONTH, it) } ?: ""
            }
        } else {
            ""
        }
    }

    /** Refreshes chart and totals silently when returning to AppDetail or resuming from background. */
    fun refreshOnReturn() {
        if (chartPeriodOffset < 0) return
        loadData(silent = true)
    }

    fun loadData(silent: Boolean = false) {
        loadJob?.cancel()
        if (!silent) {
            isChartLoading = true
        }
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            if (!uidsResolved) {
                uids = resolveUidsForApp(applicationContext, appUsage)
                uidsResolved = true
            }
            resetHour = repository.resetTimeHour.first()
            resetMinute = repository.resetTimeMinute.first()
            val currentTime = System.currentTimeMillis()
            val todayDay = UsageArchive.usageDayOf(currentTime, resetHour, resetMinute)
            val todayStart = UsageArchive.dayStart(todayDay, resetHour, resetMinute)
            val monthStart = UsageArchive.dayStart(todayDay.withDayOfMonth(1), resetHour, resetMinute)
            val db = UsageHistoryDb.get(applicationContext)
            val earliestEpoch = db.earliestAppUsageDay(uids) ?: db.earliestUsageDay()
            val resolvedEarliest = earliestEpoch?.let { java.time.LocalDate.ofEpochDay(it) }
            val maxBackNow = ChartPeriodPolicy.maxBackOffset(chartRange, resolvedEarliest, todayDay)
            val clampedOffset = chartPeriodOffset.coerceIn(-maxBackNow, 0)

            val chartData = buildChartData(
                range = chartRange,
                customStart = chartCustomStartMillis,
                customEnd = chartCustomEndMillis,
                resetHour = resetHour,
                resetMinute = resetMinute,
                currentTime = currentTime,
                todayStart = todayStart,
                monthStart = monthStart,
                periodOffset = clampedOffset,
            )

            currentChartData = chartData

            withContext(Dispatchers.Main) {
                earliestDataDay = resolvedEarliest
                if (chartPeriodOffset != clampedOffset) {
                    chartPeriodOffset = clampedOffset
                }
                chartLabels = chartData.labels
                chartAxisLabels = chartData.axisLabels
                chartDates = chartData.dates
                chartMobileData = chartData.mobile
                chartWifiData = chartData.wifi
                chartYAxisLabels = chartData.yLabels
                chartMaxLabel = chartData.maxLabel
                chartHighlightIndex = chartData.highlightIndex
                chartRangeCaption = chartData.caption
                chartTitle = chartData.title
                chartSubtitle = chartData.subtitle

                chartBuckets = chartData.toUiBuckets(_selectedChartType.value)
                isHourlyUnavailable = chartData.isHourlyUnavailable
                applyChartTotals()
                isChartLoading = false
            }
        }
    }

    private fun seedInitialChartSkeleton() {
        val currentTime = System.currentTimeMillis()
        val todayDay = UsageArchive.usageDayOf(currentTime, resetHour, resetMinute)
        val todayStart = UsageArchive.dayStart(todayDay, resetHour, resetMinute)
        val monthStart = UsageArchive.dayStart(todayDay.withDayOfMonth(1), resetHour, resetMinute)

        val skeleton = ChartSkeletonBuilder.build(
            range = _chartRange,
            customStart = chartCustomStartMillis,
            customEnd = chartCustomEndMillis,
            resetHour = resetHour,
            resetMinute = resetMinute,
            currentTime = currentTime,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = chartPeriodOffset,
            todayLabel = applicationContext.getString(R.string.label_today),
        )

        chartLabels = skeleton.labels
        chartAxisLabels = skeleton.axisLabels
        chartDates = skeleton.dates
        isHourlyUnavailable = false
        chartMobileData = List(skeleton.starts.size) { 0f }
        chartWifiData = List(skeleton.starts.size) { 0f }
        chartHighlightIndex = skeleton.highlightIndex
        chartRangeCaption = skeleton.caption
        chartTitle = skeleton.title
        chartHeaderTitle = skeleton.headerTitleFor(_chartRange, chartSelectedIndex)
        chartSubtitle = skeleton.subtitle
        chartBuckets = skeleton.labels.indices.map { i ->
            UsageBarBucket(
                label = skeleton.axisLabels.getOrNull(i) ?: "",
                downloadBytes = 0L,
                uploadBytes = 0L,
            )
        }

        val (_, yLabels) = ChartPeriodPolicy.computeScale(
            maxValueBytes = appUsage.totalUsage,
            minCeilingBytes = 100L * 1000L,
            possibleCeilings = ChartPeriodPolicy.appDetailCeilings,
        )
        chartMaxLabel = yLabels.first()
        chartYAxisLabels = yLabels
    }

    private fun buildChartData(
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
                    for (d in startDay..endDay) {
                        if (!dayMap.containsKey(d)) {
                            val hourRows = db.readAppHoursForUids(d, uids)
                            if (hourRows.isNotEmpty()) {
                                val acc = dayMap.getOrPut(d) { LongArray(4) }
                                hourRows.forEach { row ->
                                    HourBlob.decode(row.hours).values.forEach { v ->
                                        for (k in 0..3) acc[k] += v[k]
                                    }
                                }
                            }
                        }
                    }
                }
                var allClosedDaysPresent = windowEnd < todayStart
                for (i in 0 until bucketCount) {
                    val bDay = UsageArchive.usageDayOf(starts[i], resetHour, resetMinute).toEpochDay()
                    val v = dayMap[bDay]
                    if (v != null) {
                        applySplit(i, v[0], v[1], v[2], v[3])
                    } else if (bDay < todayEpoch && !db.hasAppDaysFor(bDay)) {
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
                    val rows = db.readAppDaysForUids(startDay, endDay, uids)
                    rows.forEach { row ->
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
                    } else if (rows.isEmpty()) {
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

    companion object {
        private val appUidsCache = LruCache<String, Set<Int>>(256)

        fun clearUidsCache() {
            appUidsCache.evictAll()
        }

        fun resolveUidsForApp(context: Context, appUsage: AppUsageInfo): Set<Int> {
            if (appUsage.uids.isNotEmpty()) return appUsage.uids
            val pkg = appUsage.packageName
            appUidsCache.get(pkg)?.let { return it }

            val uids = mutableSetOf<Int>()

            when (pkg) {
                "tethering" -> uids.add(NetworkStats.Bucket.UID_TETHERING)
                "removed_apps" -> uids.add(NetworkStats.Bucket.UID_REMOVED)
                "root_0" -> uids.add(0)
                "android.system" -> uids.add(1000)
                "android.dns" -> { uids.add(1051); uids.add(1052) }
                "android.mdns" -> uids.add(1020)
                "android.gps" -> uids.add(1021)
                "android.media" -> uids.add(1013)
                "android.ota" -> { uids.add(1061); uids.add(2904) }
            }
            if (pkg.startsWith("tethering")) {
                uids.add(NetworkStats.Bucket.UID_TETHERING)
            }
            if (pkg.startsWith("removed")) {
                uids.add(NetworkStats.Bucket.UID_REMOVED)
            }
            if (pkg.startsWith("sys_")) {
                pkg.removePrefix("sys_").toIntOrNull()?.let { uids.add(it) }
            }

            try {
                val uid = context.packageManager.getPackageUid(pkg, 0)
                uids.add(uid)
            } catch (_: Exception) {
            }

            try {
                UsageHistoryDb.get(context).knownApps().forEach { (uid, remembered) ->
                    if (remembered.packageName == pkg) uids.add(uid)
                }
            } catch (_: Exception) {
            }

            appUidsCache.put(pkg, uids)
            return uids
        }
    }
}
