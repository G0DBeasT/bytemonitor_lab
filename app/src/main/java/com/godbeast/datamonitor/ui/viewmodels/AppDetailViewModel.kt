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
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.data.network.NetworkStatsDataSource
import com.godbeast.datamonitor.domain.chart.ChartHeaderTitle
import com.godbeast.datamonitor.domain.chart.ChartPeriodPolicy
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartSeriesData
import com.godbeast.datamonitor.domain.chart.ChartSkeletonBuilder
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.components.charts.UsageBarBucket
import com.godbeast.datamonitor.utils.DateFormats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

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
    private val chartLoader = AppDetailChartLoader(applicationContext, networkStatsDataSource)
    private var resolvedUids: Set<Int>? = null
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
        val range = chartRange
        val offset = chartPeriodOffset
        val customStart = chartCustomStartMillis
        val customEnd = chartCustomEndMillis
        val knownUids = resolvedUids
        val metric = _selectedChartType.value
        loadJob = viewModelScope.launch(Dispatchers.IO) {
            val uids = knownUids ?: resolveUidsForApp(applicationContext, appUsage)
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            val currentTime = System.currentTimeMillis()
            val todayDay = UsageArchive.usageDayOf(currentTime, resetHour, resetMinute)
            val todayStart = UsageArchive.dayStart(todayDay, resetHour, resetMinute)
            val monthStart = UsageArchive.dayStart(todayDay.withDayOfMonth(1), resetHour, resetMinute)
            val db = UsageHistoryDb.get(applicationContext)
            val earliestEpoch = db.earliestAppUsageDay(uids) ?: db.earliestUsageDay()
            val resolvedEarliest = earliestEpoch?.let { java.time.LocalDate.ofEpochDay(it) }
            val maxBackNow = ChartPeriodPolicy.maxBackOffset(range, resolvedEarliest, todayDay)
            val clampedOffset = offset.coerceIn(-maxBackNow, 0)

            val chartData = chartLoader.buildChartData(
                uids = uids,
                range = range,
                customStart = customStart,
                customEnd = customEnd,
                resetHour = resetHour,
                resetMinute = resetMinute,
                currentTime = currentTime,
                todayStart = todayStart,
                monthStart = monthStart,
                periodOffset = clampedOffset,
            )

            val buckets = chartData.toUiBuckets(metric)
            withContext(Dispatchers.Main) {
                resolvedUids = uids
                this@AppDetailViewModel.resetHour = resetHour
                this@AppDetailViewModel.resetMinute = resetMinute
                currentChartData = chartData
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

                chartBuckets = if (metric == _selectedChartType.value) buckets else chartData.toUiBuckets(_selectedChartType.value)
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
                uids.addAll(UsageHistoryDb.get(context).uidsForPackage(pkg))
            } catch (_: Exception) {
            }

            appUidsCache.put(pkg, uids)
            return uids
        }
    }
}
