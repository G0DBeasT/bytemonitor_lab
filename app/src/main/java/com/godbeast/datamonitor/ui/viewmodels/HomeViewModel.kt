package com.godbeast.datamonitor.ui.viewmodels

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import android.net.NetworkCapabilities
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.AppIdentity
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.AppUsageResolver
import com.godbeast.datamonitor.data.history.DayUsage
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.ChartRange
import com.godbeast.datamonitor.ui.components.ChartType
import com.godbeast.datamonitor.ui.components.UsageBarBucket
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.LinkedHashMap
import java.util.Locale
import com.godbeast.datamonitor.utils.SizeFormatter
import com.godbeast.datamonitor.utils.DateFormats

/** How many periods back the ‹ arrow can walk, per range. */
private val CHART_MAX_BACK = mapOf(
    // Hourly detail is kept for five years; daily totals are kept indefinitely.
    ChartRange.TODAY to 1826,
    ChartRange.WEEK to 261,
    ChartRange.MONTH to 1200,
    ChartRange.YEAR to 100,
    ChartRange.CUSTOM to 0
)

/** One row of the Home app breakdown. */
data class HomeAppUsage(
    val packageName: String,
    val appName: String,
    val icon: ImageBitmap?,
    val totalBytes: Long,
    val downBytes: Long,
    val upBytes: Long,
    val wifiBytes: Long,
    val mobileBytes: Long
)

// ViewModel for the Home screen, managing usage stats and chart data.
// The bar chart supports Today / Week / Month / Year / Custom periods.
class HomeViewModel(
    private val applicationContext: Context,
    private val repository: UserPreferencesRepository,
) : ViewModel() {
    // Cadence (seconds) of the foreground live refresh; 0 disables it.
    val liveRefreshSeconds: StateFlow<Int> = repository.liveRefreshSeconds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 3)

    var downloadReceived by mutableStateOf("0 B")
    var uploadSent by mutableStateOf("0 B")

    var dailyUsage by mutableStateOf("0 B")
    var dailyMobileUsage by mutableStateOf("0 B")
    var dailyWifiUsage by mutableStateOf("0 B")
    var monthlyUsage by mutableStateOf("0 B")
    var monthlyMobileUsage by mutableStateOf("0 B")
    var monthlyWifiUsage by mutableStateOf("0 B")

    var dailyMobileUsageBytes by mutableLongStateOf(0L)
    var dailyWifiUsageBytes by mutableLongStateOf(0L)
    var projectedDailyMobileBytes by mutableLongStateOf(0L)
    private var monthlyResetDay = 1

    // --- Bar chart state (bucket based, so any period can be rendered) ---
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
    var chartSubtitle by mutableStateOf("")

    /** Dual-colored interactive scrub buckets for the GlassWire-style bar chart. */
    var chartBuckets by mutableStateOf<List<UsageBarBucket>>(emptyList())
        private set

    var prevChartBuckets by mutableStateOf<List<UsageBarBucket>>(emptyList())
        private set
    var nextChartBuckets by mutableStateOf<List<UsageBarBucket>>(emptyList())
        private set
    var isChartLoading by mutableStateOf(true)
        private set

    private var adjacentPrefetchJob: Job? = null
    private val periodBucketsCache = LinkedHashMap<String, List<UsageBarBucket>>(16, 0.75f, true)

    /** Index of the tapped bar, -1 when the whole period is shown. */
    var chartSelectedIndex by mutableIntStateOf(-1)
        private set

    /**
     * Bumped only by FULL updates (app open, period / network-source change) —
     * never by live ticks. The chart and gauge key their entrance animation on
     * this, so the grow-from-zero animation plays exactly when the user opens
     * the app or changes what is displayed, and live refreshes just move the
     * existing bars / arc quietly to their new values.
     */
    var chartAnimationEpoch by mutableIntStateOf(0)
        private set

    /** 0 = current period, -1 = previous one, … */
    var chartPeriodOffset by mutableIntStateOf(0)

    // Totals of the current period (or of the selected bar).
    var periodDownBytes by mutableLongStateOf(0L)
        private set
    var periodUpBytes by mutableLongStateOf(0L)
        private set
    var periodWifiBytes by mutableLongStateOf(0L)
        private set
    var periodMobileBytes by mutableLongStateOf(0L)
        private set
    var periodTotalBytes by mutableLongStateOf(0L)
        private set

    // App breakdown that follows the selected period / bar.
    var homeApps by mutableStateOf<List<AppUsageInfo>>(emptyList())
        private set
    var systemApps by mutableStateOf<List<AppUsageInfo>>(emptyList())
        private set
    var homeAppsScope by mutableStateOf("")
        private set
    var isHomeAppsLoading by mutableStateOf(false)
        private set

    private var _chartRange by mutableStateOf(ChartRange.MONTH)
    val chartRange: ChartRange get() = _chartRange
    var chartCustomStartMillis by mutableLongStateOf(0L)
        private set
    var chartCustomEndMillis by mutableLongStateOf(0L)
        private set

    private var _selectedChartType = mutableStateOf(ChartType.COMBINED)
    val selectedChartType: State<ChartType> = _selectedChartType

    init {
        // Pre-build empty chart axis skeleton synchronously (< 0.5ms in-memory Calendar math)
        // so the chart grid, title, subtitle, and pill tracks appear on Frame 1.
        seedInitialChartSkeleton()

        viewModelScope.launch {
            repository.usageChartType.collectLatest { typeStr ->
                _selectedChartType.value = try {
                    ChartType.valueOf(typeStr)
                } catch (_: Exception) {
                    ChartType.COMBINED
                }
            }
        }

        // Restore the selected chart period (and the custom range, when used).
        var initialCollected = false
        viewModelScope.launch {
            combine(
                repository.chartRange,
                repository.chartCustomStart,
                repository.chartCustomEnd
            ) { rangeName, customStart, customEnd ->
                Triple(rangeName, customStart ?: 0L, customEnd ?: 0L)
            }.collectLatest { (rangeName, customStart, customEnd) ->
                val parsed = try {
                    ChartRange.valueOf(rangeName)
                } catch (_: Exception) {
                    ChartRange.MONTH
                }
                val changed = parsed != chartRange ||
                        customStart != chartCustomStartMillis ||
                        customEnd != chartCustomEndMillis
                _chartRange = parsed
                chartCustomStartMillis = customStart
                chartCustomEndMillis = customEnd
                if (changed || !initialCollected) {
                    initialCollected = true
                    if (changed) seedInitialChartSkeleton()
                    updateTotalUsage()
                }
            }
        }
    }

    fun updateChartType(type: ChartType) {
        if (_selectedChartType.value == type) return
        _selectedChartType.value = type
        viewModelScope.launch {
            repository.saveUsageChartType(type.name)
        }
        val data = lastChartData
        if (data != null) {
            val index = if (chartSelectedIndex in data.dates.indices) chartSelectedIndex else -1
            val totals = data.totalsFor(index, type)
            periodDownBytes = totals.down
            periodUpBytes = totals.up
            periodWifiBytes = totals.wifi
            periodMobileBytes = totals.mobile
            periodTotalBytes = totals.total
            chartBuckets = mapChartBuckets(data, type)
        }
        // The summary row and the app list follow the network filter too.
        updateTotalUsage()
    }

    /** Changes the period of the bar chart and reloads its buckets. */
    fun setChartRange(range: ChartRange) {
        if (chartRange == range) return
        _chartRange = range
        chartPeriodOffset = 0
        chartSelectedIndex = -1
        seedInitialChartSkeleton()
        viewModelScope.launch { repository.saveChartRange(range.name) }
        updateTotalUsage()
    }

    private var appResolveJob: Job? = null

    /** Selects (or deselects) one bar; the app list follows the selection. */
    fun selectChartBucket(index: Int) {
        val newIndex = if (chartSelectedIndex == index) -1 else index
        chartSelectedIndex = newIndex
        val data = lastChartData
        if (data != null) {
            val totals = data.totalsFor(newIndex, selectedChartType.value)
            periodDownBytes = totals.down
            periodUpBytes = totals.up
            periodWifiBytes = totals.wifi
            periodMobileBytes = totals.mobile
            periodTotalBytes = totals.total
            homeAppsScope = if (newIndex >= 0) {
                if (chartRange == ChartRange.TODAY) data.labels.getOrNull(newIndex) ?: data.title
                else {
                    data.dates.getOrNull(newIndex)?.let { DateFormats.format(DateFormats.DAY_MONTH, it) } ?: data.title
                }
            } else {
                data.title
            }
            resolveAppsForCurrentSelection(data, newIndex)
        } else {
            updateTotalUsage()
        }
    }

    private fun resolveAppsForCurrentSelection(chartData: ChartData, selectedIndex: Int) {
        appResolveJob?.cancel()
        appResolveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(150.milliseconds)
            val currentTime = System.currentTimeMillis()
            val appStart = if (selectedIndex >= 0) chartData.bucketStart(selectedIndex) else chartData.windowStart
            val appEnd = if (selectedIndex >= 0) chartData.bucketEnd(selectedIndex, currentTime) else chartData.windowEnd
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()

            val result = AppUsageResolver.resolveAppUsageList(
                context = applicationContext,
                startTime = appStart,
                endTime = appEnd,
                resetHour = resetHour,
                resetMinute = resetMinute
            )

            withContext(Dispatchers.Main) {
                homeApps = result.userList
                systemApps = result.systemList
                isHomeAppsLoading = false
            }
        }
    }

    /** Walks to the previous (-1) or next (+1) period. */
    fun shiftChartPeriod(delta: Int, fromPan: Boolean = false) {
        val maxBack = CHART_MAX_BACK[chartRange] ?: 0
        val next = (chartPeriodOffset + delta).coerceIn(-maxBack, 0)
        if (next == chartPeriodOffset) return

        val promotedBuckets = when {
            fromPan && delta == -1 && prevChartBuckets.isNotEmpty() -> prevChartBuckets
            fromPan && delta == 1 && nextChartBuckets.isNotEmpty() -> nextChartBuckets
            else -> null
        }

        chartPeriodOffset = next
        chartSelectedIndex = -1

        if (promotedBuckets != null) {
            // Seamless swap: keep the slid-in bars on screen with zero blank flash
            val oldCurrent = chartBuckets
            chartBuckets = promotedBuckets
            if (delta == -1) {
                nextChartBuckets = oldCurrent
                prevChartBuckets = emptyList()
            } else {
                prevChartBuckets = oldCurrent
                nextChartBuckets = emptyList()
            }
            // Update header title/subtitle synchronously without zeroing chartBuckets
            updateHeaderSkeletonOnly()
            // Mark viewKey as already revealed so bars don't collapse back to 0 after panning
            lastChartViewKey = "$chartRange|$chartPeriodOffset|$chartCustomStartMillis|$chartCustomEndMillis|${_selectedChartType.value}"
        } else {
            prevChartBuckets = emptyList()
            nextChartBuckets = emptyList()
            seedInitialChartSkeleton()
        }
        updateTotalUsage()
    }

    private fun updateHeaderSkeletonOnly() {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val now = System.currentTimeMillis()
        var startDay = calendar.timeInMillis
        if (now < startDay) { calendar.add(Calendar.DAY_OF_YEAR, -1); startDay = calendar.timeInMillis }
        val monthCal = (calendar.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH)))
            if (now < timeInMillis) {
                add(Calendar.MONTH, -1)
                set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH)))
            }
        }
        val skeleton = buildSkeleton(
            range = _chartRange,
            customStart = chartCustomStartMillis,
            customEnd = chartCustomEndMillis,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = startDay,
            monthStart = monthCal.timeInMillis,
            periodOffset = chartPeriodOffset
        )
        chartTitle = skeleton.title
        chartSubtitle = skeleton.subtitle
        chartRangeCaption = skeleton.caption
        chartAxisLabels = skeleton.axisLabels
        chartLabels = skeleton.labels
        chartDates = skeleton.dates
    }

    fun canGoBack(): Boolean = -chartPeriodOffset < (CHART_MAX_BACK[chartRange] ?: 0)
    fun canGoForward(): Boolean = chartPeriodOffset < 0

    /** Daily/Today granularity is disabled when the selected range starts >5 years ago. */
    fun isDailyEnabled(): Boolean {
        val fiveYearsAgoMillis = System.currentTimeMillis() - 5L * 365L * 24L * 60L * 60L * 1000L
        val startMillis = when (chartRange) {
            ChartRange.CUSTOM -> chartCustomStartMillis
            ChartRange.YEAR -> {
                val cal = Calendar.getInstance()
                cal.add(Calendar.YEAR, chartPeriodOffset)
                cal.set(Calendar.DAY_OF_YEAR, 1)
                cal.timeInMillis
            }
            ChartRange.MONTH -> {
                val cal = Calendar.getInstance()
                cal.add(Calendar.MONTH, chartPeriodOffset)
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.timeInMillis
            }
            ChartRange.WEEK -> {
                val cal = Calendar.getInstance()
                cal.add(Calendar.WEEK_OF_YEAR, chartPeriodOffset)
                cal.timeInMillis
            }
            ChartRange.TODAY -> {
                val cal = Calendar.getInstance()
                cal.add(Calendar.DAY_OF_YEAR, chartPeriodOffset)
                cal.timeInMillis
            }
        }
        return startMillis >= fiveYearsAgoMillis
    }

    /** Applies a user picked date range and switches the chart to the CUSTOM period. */
    fun setChartCustomRange(startMillis: Long, endMillis: Long) {
        val start = minOf(startMillis, endMillis)
        val end = maxOf(startMillis, endMillis)
        chartCustomStartMillis = start
        chartCustomEndMillis = end
        _chartRange = ChartRange.CUSTOM
        seedInitialChartSkeleton()
        viewModelScope.launch {
            repository.saveChartCustomRange(start, end)
            repository.saveChartRange(ChartRange.CUSTOM.name)
        }
        updateTotalUsage()
    }

    private var updateJob: Job? = null
    private var liveJob: Job? = null
    private var lastChartData: ChartData? = null

    // Historical chart buckets never change, so cache them and only re-query the
    // live bucket on each refresh. This keeps a multi-second cadence cheap.
    private val bucketCache = LinkedHashMap<String, LongArray>(64, 0.75f, true)
    private var bucketCachePeriodKey = ""

    // Cooldown trackers to prevent excessive background widget updates and app-list resolutions
    private var lastWidgetRefreshTime = 0L
    private var lastAppListResolveTime = 0L

    // Refresh all usage statistics for the UI (full update, shows loading state).
    fun updateTotalUsage() {
        launchUpdate(isLive = false)
    }

    // Lightweight periodic refresh driven by LiveRefreshEffect while the screen is
    // visible. Never flashes a loading state, skips re-querying app lists for static
    // (past) windows, and relies on the bucket cache so only the live bucket and the
    // summary counters are re-read. Skipped while another update is in flight.
    fun refreshLive() {
        if (chartPeriodOffset < 0) return
        if (updateJob?.isActive == true || liveJob?.isActive == true) return
        launchUpdate(isLive = true)
    }

    // Identity of the currently displayed chart view. The entrance animation is
    // keyed on this, so it replays only when the view actually changes.
    private var lastChartViewKey = ""

    private fun launchUpdate(isLive: Boolean) {
        if (!isLive) {
            liveJob?.cancel()
            updateJob?.cancel()
            isHomeAppsLoading = true
            isChartLoading = true
            // Play the grow-from-zero entrance only when the displayed view changes
            // (first open, period / offset / custom-range / network-source change).
            // Tapping a bar or refreshing the same view must NOT re-animate it.
            val viewKey = "$chartRange|$chartPeriodOffset|$chartCustomStartMillis|$chartCustomEndMillis|${_selectedChartType.value}"
            if (viewKey != lastChartViewKey) {
                lastChartViewKey = viewKey
                chartAnimationEpoch++
            }
        }

        // Snapshot the current period selection before switching to the IO dispatcher.
        val range = chartRange
        val customStart = chartCustomStartMillis
        val customEnd = chartCustomEndMillis

        val job = viewModelScope.launch(Dispatchers.IO) {
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()

            val currentTime = System.currentTimeMillis()

            // A full open/period change heals recent closed hours asynchronously in the background.
            // Live ticks skip this; the periodic WorkManager recorder owns background ticks.
            // Throttled to 5 minutes so filter taps and swiping don't spam widget re-renders.
            if (!isLive) {
                if (currentTime - lastWidgetRefreshTime >= 5 * 60 * 1000L) {
                    lastWidgetRefreshTime = currentTime
                    viewModelScope.launch(Dispatchers.IO) {
                        AppUsageArchive.catchUp(applicationContext, resetHour, resetMinute)
                        com.godbeast.datamonitor.receiver.refreshAllWidgets(applicationContext)
                    }
                }
            }

            val networkStatsManager = applicationContext.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val calendar = Calendar.getInstance()

            calendar[Calendar.HOUR_OF_DAY] = resetHour
            calendar[Calendar.MINUTE] = resetMinute
            calendar[Calendar.SECOND] = 0
            calendar[Calendar.MILLISECOND] = 0

            var startTimeDay = calendar.timeInMillis
            if (currentTime < startTimeDay) {
                calendar.add(Calendar.DAY_OF_YEAR, -1)
                startTimeDay = calendar.timeInMillis
            }

            // Correct Monthly Start Time based on Reset Time and Custom Reset Day
            val monthCalendar = (calendar.clone() as Calendar)
            val clampedDay = monthlyResetDay.coerceAtMost(monthCalendar.getActualMaximum(Calendar.DAY_OF_MONTH))
            monthCalendar[Calendar.DAY_OF_MONTH] = clampedDay
            if (currentTime < monthCalendar.timeInMillis) {
                monthCalendar.add(Calendar.MONTH, -1)
                val prevMaxDay = monthCalendar.getActualMaximum(Calendar.DAY_OF_MONTH)
                monthCalendar[Calendar.DAY_OF_MONTH] = monthlyResetDay.coerceAtMost(prevMaxDay)
            }
            val startTimeMonth = monthCalendar.timeInMillis

            val offset = chartPeriodOffset
            val selected = chartSelectedIndex
            val metric = _selectedChartType.value

            val chartData = buildChartData(
                manager = networkStatsManager,
                range = range,
                customStart = customStart,
                customEnd = customEnd,
                resetHour = resetHour,
                resetMinute = resetMinute,
                currentTime = currentTime,
                todayStart = startTimeDay,
                monthStart = startTimeMonth,
                periodOffset = offset
            )

            lastChartData = chartData

            // Totals of the whole period, or of the selected bar only.
            val index = if (selected in chartData.dates.indices) selected else -1
            val totals = chartData.totalsFor(index, metric)

            // Stage 1: Commit chart data and summary counters immediately so the graph and cards appear instantly
            withContext(Dispatchers.Main) {
                dailyUsage = formatDataUsage(totals.total)
                dailyMobileUsage = formatDataUsage(totals.mobile)
                dailyWifiUsage = formatDataUsage(totals.wifi)
                monthlyUsage = formatDataUsage(totals.total)
                monthlyMobileUsage = formatDataUsage(totals.mobile)
                monthlyWifiUsage = formatDataUsage(totals.wifi)

                dailyMobileUsageBytes = totals.mobile
                dailyWifiUsageBytes = totals.wifi
                projectedDailyMobileBytes = 0L

                downloadReceived = formatDataUsage(totals.down)
                uploadSent = formatDataUsage(totals.up)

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
                chartSelectedIndex = index

                chartBuckets = mapChartBuckets(chartData, metric)
                val currentKey = "$range|$offset|$metric"
                synchronized(periodBucketsCache) {
                    if (periodBucketsCache.size > 12) periodBucketsCache.remove(periodBucketsCache.keys.first())
                    periodBucketsCache[currentKey] = chartBuckets
                }

                periodDownBytes = totals.down
                periodUpBytes = totals.up
                periodWifiBytes = totals.wifi
                periodMobileBytes = totals.mobile
                periodTotalBytes = totals.total
                isChartLoading = false
            }

            // Adjacent-period pre-fetch for seamless 3-pane swiping (skip during live ticks)
            if (!isLive) {
                prefetchAdjacentPeriods(
                    manager = networkStatsManager,
                    range = range,
                    customStart = customStart,
                    customEnd = customEnd,
                    resetHour = resetHour,
                    resetMinute = resetMinute,
                    currentTime = currentTime,
                    todayStart = startTimeDay,
                    monthStart = startTimeMonth,
                    centerOffset = offset,
                    metric = metric
                )
            }

            // Stage 2: Resolve app breakdown list (PackageManager icon/label resolution)
            val appStart = if (index >= 0) chartData.bucketStart(index) else chartData.windowStart
            val appEnd = if (index >= 0) chartData.bucketEnd(index, currentTime) else chartData.windowEnd
            // A window that ends before "now" is historical and never changes, so a
            // live tick keeps the already-loaded list instead of re-querying it.
            // Throttle live app-list resolution to every 15 seconds to avoid CPU/IPC churn.
            val (apps, resolvedSystemApps) = if (isLive && (appEnd < currentTime || (currentTime - lastAppListResolveTime < 15_000L)) && homeApps.isNotEmpty()) {
                homeApps to systemApps
            } else {
                lastAppListResolveTime = currentTime
                val result = AppUsageResolver.resolveAppUsageList(
                    context = applicationContext,
                    startTime = appStart,
                    endTime = appEnd,
                    resetHour = resetHour,
                    resetMinute = resetMinute
                )
                result.userList to result.systemList
            }

            withContext(Dispatchers.Main) {
                homeApps = apps
                systemApps = resolvedSystemApps
                homeAppsScope = if (index >= 0) {
                    if (range == ChartRange.TODAY) chartData.labels.getOrNull(index) ?: chartData.title
                    else {
                        chartData.dates.getOrNull(index)?.let { DateFormats.format(DateFormats.DAY_MONTH, it) } ?: chartData.title
                    }
                } else {
                    chartData.title
                }
                if (!isLive) isHomeAppsLoading = false
            }
        }
        if (isLive) liveJob = job else updateJob = job
    }

    private fun prefetchAdjacentPeriods(
        manager: NetworkStatsManager,
        range: ChartRange,
        customStart: Long,
        customEnd: Long,
        resetHour: Int,
        resetMinute: Int,
        currentTime: Long,
        todayStart: Long,
        monthStart: Long,
        centerOffset: Int,
        metric: ChartType
    ) {
        if (range == ChartRange.CUSTOM) {
            viewModelScope.launch(Dispatchers.Main) {
                prevChartBuckets = emptyList()
                nextChartBuckets = emptyList()
            }
            return
        }
        adjacentPrefetchJob?.cancel()
        adjacentPrefetchJob = viewModelScope.launch(Dispatchers.IO) {
            val maxBack = CHART_MAX_BACK[range] ?: 0
            val prevOffset = centerOffset - 1
            val nextOffset = centerOffset + 1

            val prevList = if (-prevOffset <= maxBack) {
                val key = "$range|$prevOffset|$metric"
                synchronized(periodBucketsCache) { periodBucketsCache[key] } ?: run {
                    val d = buildChartData(manager, range, customStart, customEnd, resetHour, resetMinute, currentTime, todayStart, monthStart, prevOffset)
                    val mapped = mapChartBuckets(d, metric)
                    synchronized(periodBucketsCache) {
                        if (periodBucketsCache.size > 12) periodBucketsCache.remove(periodBucketsCache.keys.first())
                        periodBucketsCache[key] = mapped
                    }
                    mapped
                }
            } else emptyList()

            val nextList = if (nextOffset <= 0) {
                val key = "$range|$nextOffset|$metric"
                synchronized(periodBucketsCache) { periodBucketsCache[key] } ?: run {
                    val d = buildChartData(manager, range, customStart, customEnd, resetHour, resetMinute, currentTime, todayStart, monthStart, nextOffset)
                    val mapped = mapChartBuckets(d, metric)
                    synchronized(periodBucketsCache) {
                        if (periodBucketsCache.size > 12) periodBucketsCache.remove(periodBucketsCache.keys.first())
                        periodBucketsCache[key] = mapped
                    }
                    mapped
                }
            } else emptyList()

            withContext(Dispatchers.Main) {
                if (chartPeriodOffset == centerOffset && chartRange == range) {
                    prevChartBuckets = prevList
                    nextChartBuckets = nextList
                }
            }
        }
    }

    private fun mapChartBuckets(chartData: ChartData, metric: ChartType): List<UsageBarBucket> {
        return chartData.labels.indices.map { i ->
            val down = when (metric) {
                ChartType.WIFI -> {
                    val w = chartData.wifiBytes.getOrElse(i) { 0L }
                    val tot = chartData.downBytes.getOrElse(i) { 0L } + chartData.upBytes.getOrElse(i) { 0L }
                    val ratio = if (tot > 0) chartData.downBytes.getOrElse(i) { 0L }.toDouble() / tot else 1.0
                    (w * ratio).toLong()
                }
                ChartType.MOBILE -> {
                    val m = chartData.mobileBytes.getOrElse(i) { 0L }
                    val tot = chartData.downBytes.getOrElse(i) { 0L } + chartData.upBytes.getOrElse(i) { 0L }
                    val ratio = if (tot > 0) chartData.downBytes.getOrElse(i) { 0L }.toDouble() / tot else 1.0
                    (m * ratio).toLong()
                }
                ChartType.COMBINED -> chartData.downBytes.getOrElse(i) { 0L }
            }
            val up = when (metric) {
                ChartType.WIFI -> chartData.wifiBytes.getOrElse(i) { 0L } - down
                ChartType.MOBILE -> chartData.mobileBytes.getOrElse(i) { 0L } - down
                ChartType.COMBINED -> chartData.upBytes.getOrElse(i) { 0L }
            }
            UsageBarBucket(
                label = chartData.axisLabels.getOrNull(i) ?: "",
                downloadBytes = down,
                uploadBytes = up
            )
        }
    }

    // --- Chart bucket construction ---

    private data class ChartTotals(
        val down: Long,
        val up: Long,
        val wifi: Long,
        val mobile: Long,
        val total: Long
    )

    private data class ChartData(
        val labels: List<String>,
        val axisLabels: List<String>,
        val dates: List<Calendar>,
        val mobile: List<Float>,
        val wifi: List<Float>,
        val yLabels: List<String>,
        val maxLabel: String,
        val highlightIndex: Int,
        val caption: String,
        val title: String,
        val subtitle: String,
        val starts: List<Long>,
        val windowStart: Long,
        val windowEnd: Long,
        val unit: BucketUnit,
        val mobileBytes: LongArray,
        val wifiBytes: LongArray,
        val downBytes: LongArray,
        val upBytes: LongArray
    ) {
        fun bucketStart(index: Int): Long = starts.getOrElse(index) { windowStart }

        fun bucketEnd(index: Int, now: Long): Long {
            val start = bucketStart(index)
            val next = starts.getOrNull(index + 1) ?: run {
                val cal = Calendar.getInstance().apply { timeInMillis = start }
                when (unit) {
                    BucketUnit.HOURLY -> cal.add(Calendar.HOUR_OF_DAY, 1)
                    BucketUnit.DAILY -> cal.add(Calendar.DAY_OF_YEAR, 1)
                    BucketUnit.WEEKLY -> cal.add(Calendar.DAY_OF_YEAR, 7)
                    BucketUnit.MONTHLY -> cal.add(Calendar.MONTH, 1)
                }
                cal.timeInMillis
            }
            return (next - 1).coerceAtMost(now)
        }

        /** Totals of the whole period, or of a single bucket when [index] >= 0. */
        fun totalsFor(index: Int, metric: ChartType): ChartTotals {
            var down = 0L
            var up = 0L
            var wifi = 0L
            var mobile = 0L
            val indices = if (index in starts.indices) index..index else starts.indices
            for (i in indices) {
                down += downBytes[i]
                up += upBytes[i]
                wifi += wifiBytes[i]
                mobile += mobileBytes[i]
            }
            val directionRatio = if (down + up > 0) down.toDouble() / (down + up) else 1.0
            return when (metric) {
                ChartType.COMBINED -> ChartTotals(down, up, wifi, mobile, down + up)
                ChartType.WIFI -> ChartTotals(
                    down = (wifi * directionRatio).toLong(),
                    up = wifi - (wifi * directionRatio).toLong(),
                    wifi = wifi,
                    mobile = 0L,
                    total = wifi
                )
                ChartType.MOBILE -> ChartTotals(
                    down = (mobile * directionRatio).toLong(),
                    up = mobile - (mobile * directionRatio).toLong(),
                    wifi = 0L,
                    mobile = mobile,
                    total = mobile
                )
            }
        }
    }

    private enum class BucketUnit { HOURLY, DAILY, WEEKLY, MONTHLY }

    private data class ChartSkeleton(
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
        val caption: String
    )

    private fun seedInitialChartSkeleton() {
        val calendar = Calendar.getInstance()
        val resetHour = 0
        val resetMinute = 0
        calendar[Calendar.HOUR_OF_DAY] = resetHour
        calendar[Calendar.MINUTE] = resetMinute
        calendar[Calendar.SECOND] = 0
        calendar[Calendar.MILLISECOND] = 0
        val currentTime = System.currentTimeMillis()
        var startTimeDay = calendar.timeInMillis
        if (currentTime < startTimeDay) {
            calendar.add(Calendar.DAY_OF_YEAR, -1)
            startTimeDay = calendar.timeInMillis
        }
        val monthCalendar = (calendar.clone() as Calendar)
        val clampedDay = monthlyResetDay.coerceAtMost(monthCalendar.getActualMaximum(Calendar.DAY_OF_MONTH))
        monthCalendar[Calendar.DAY_OF_MONTH] = clampedDay
        if (currentTime < monthCalendar.timeInMillis) {
            monthCalendar.add(Calendar.MONTH, -1)
            val prevMaxDay = monthCalendar.getActualMaximum(Calendar.DAY_OF_MONTH)
            monthCalendar[Calendar.DAY_OF_MONTH] = monthlyResetDay.coerceAtMost(prevMaxDay)
        }
        val startTimeMonth = monthCalendar.timeInMillis

        val skeleton = buildSkeleton(
            range = _chartRange,
            customStart = chartCustomStartMillis,
            customEnd = chartCustomEndMillis,
            resetHour = resetHour,
            resetMinute = resetMinute,
            currentTime = currentTime,
            todayStart = startTimeDay,
            monthStart = startTimeMonth,
            periodOffset = chartPeriodOffset
        )

        chartLabels = skeleton.labels
        chartAxisLabels = skeleton.axisLabels
        chartDates = skeleton.dates
        chartMobileData = List(skeleton.starts.size) { 0f }
        chartWifiData = List(skeleton.starts.size) { 0f }
        chartHighlightIndex = skeleton.highlightIndex
        chartRangeCaption = skeleton.caption
        chartTitle = skeleton.title
        chartSubtitle = skeleton.subtitle
        chartBuckets = skeleton.labels.indices.map { i ->
            UsageBarBucket(
                label = skeleton.axisLabels.getOrNull(i) ?: "",
                downloadBytes = 0L,
                uploadBytes = 0L
            )
        }
    }

    private fun buildSkeleton(
        range: ChartRange,
        customStart: Long,
        customEnd: Long,
        resetHour: Int,
        resetMinute: Int,
        currentTime: Long,
        todayStart: Long,
        monthStart: Long,
        periodOffset: Int
    ): ChartSkeleton {
        val starts = mutableListOf<Long>()
        var unit = BucketUnit.DAILY
        var customRangeEndMillis: Long? = null
        var windowStart = todayStart
        var windowEnd = currentTime

        val dayMillis = 24L * 60L * 60L * 1000L
        val hourMillis = 60L * 60L * 1000L

        when (range) {
            ChartRange.TODAY -> {
                unit = BucketUnit.HOURLY
                val dayStartForOffset = todayStart + periodOffset * dayMillis
                // The whole day is plotted; hours that have not happened stay empty.
                for (hour in 0 until 24) {
                    starts.add(dayStartForOffset + hour * hourMillis)
                }
                windowStart = dayStartForOffset
                windowEnd = (dayStartForOffset + dayMillis - 1).coerceAtMost(currentTime)
            }

            ChartRange.WEEK -> {
                unit = BucketUnit.DAILY
                val weekEnd = todayStart + periodOffset * 7L * dayMillis
                for (i in 6 downTo 0) {
                    starts.add(weekEnd - i * dayMillis)
                }
                windowStart = weekEnd - 6 * dayMillis
                windowEnd = (weekEnd + dayMillis - 1).coerceAtMost(currentTime)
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
                    day += dayMillis
                }
                windowStart = firstDay
                windowEnd = (lastDay + dayMillis - 1).coerceAtMost(currentTime)
            }

            ChartRange.YEAR -> {
                // Calendar year: January → December. A brand new year therefore
                // starts a new graph whose very first bar is January.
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
                val fallbackStart = todayStart - 29L * dayMillis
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
                windowEnd = (endDayStart + dayMillis - 1).coerceAtMost(currentTime)
                val dayCount = (((endDayStart - startMillis) / dayMillis).toInt() + 1).coerceAtLeast(1)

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
        val todayLabel = applicationContext.getString(R.string.label_today)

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
                (((currentTime - todayStart) / hourMillis).toInt()).coerceIn(0, dates.lastIndex)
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
        val title = when (range) {
            ChartRange.TODAY ->
                if (periodOffset == 0) todayLabel else DateFormats.format(DateFormats.DAY_MONTH, firstDate)

            ChartRange.WEEK -> "${DateFormats.format(DateFormats.DAY_MONTH, firstDate)} – ${DateFormats.format(DateFormats.DAY_MONTH, lastDate)}"

            ChartRange.MONTH ->
                if (dates.first().get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)) {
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
            caption = caption
        )
    }

    private fun buildChartData(
        manager: NetworkStatsManager,
        range: ChartRange,
        customStart: Long,
        customEnd: Long,
        resetHour: Int,
        resetMinute: Int,
        currentTime: Long,
        todayStart: Long,
        monthStart: Long,
        periodOffset: Int
    ): ChartData {
        val skeleton = buildSkeleton(
            range = range,
            customStart = customStart,
            customEnd = customEnd,
            resetHour = resetHour,
            resetMinute = resetMinute,
            currentTime = currentTime,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = periodOffset
        )
        val starts = skeleton.starts
        val unit = skeleton.unit
        val windowStart = skeleton.windowStart
        val windowEnd = skeleton.windowEnd

        val periodBaseKey = "$range|$customStart|$customEnd|$resetHour|$resetMinute|$todayStart"
        if (periodBaseKey != bucketCachePeriodKey) {
            synchronized(bucketCache) { bucketCache.clear() }
            bucketCachePeriodKey = periodBaseKey
        }
        val bucketCount = starts.size
        val mobileBytes = LongArray(bucketCount)
        val wifiBytes = LongArray(bucketCount)
        val downBytes = LongArray(bucketCount)
        val upBytes = LongArray(bucketCount)

        val hourlyMap = if (unit == BucketUnit.HOURLY && starts.isNotEmpty()) {
            val epochDay = UsageArchive.usageDayOf(starts[0], resetHour, resetMinute).toEpochDay()
            val db = UsageHistoryDb.get(applicationContext)
            val mask = db.hourMask(epochDay)
            val map = HashMap<Int, LongArray>()
            if (mask != 0L) {
                db.readAppHours(epochDay).forEach { row ->
                    HourBlob.decode(row.hours).forEach { (h, v) ->
                        val acc = map.getOrPut(h) { LongArray(4) }
                        for (k in 0..3) acc[k] += v[k]
                    }
                }
                for (h in 0..23) {
                    if ((mask and (1L shl h)) != 0L) {
                        map.getOrPut(h) { LongArray(4) }
                    }
                }
            }
            map
        } else null

        for (i in 0 until bucketCount) {
            val start = starts[i]
            val nextStart = if (i + 1 < bucketCount) starts[i + 1] else windowEnd + 1
            val end = minOf(nextStart - 1, currentTime)
            if (end <= start) continue

            val split = if (hourlyMap != null && i in hourlyMap && end < currentTime) {
                hourlyMap[i] ?: LongArray(4)
            } else {
                cachedBucketSplit(manager, start, end, unit, resetHour, resetMinute, currentTime)
            }
            mobileBytes[i] = split[0] + split[1]
            wifiBytes[i] = split[2] + split[3]
            downBytes[i] = split[0] + split[2]
            upBytes[i] = split[1] + split[3]
        }

        val maxValue = (0 until bucketCount).maxOfOrNull { mobileBytes[it] + wifiBytes[it] } ?: 0L
        val megabyte = 1024L * 1024L
        val gigabyte = 1024L * megabyte
        val minCeiling = when (range) {
            ChartRange.TODAY -> 10L * megabyte
            ChartRange.WEEK -> 100L * megabyte
            ChartRange.MONTH -> 500L * megabyte
            ChartRange.YEAR -> 5L * gigabyte
            ChartRange.CUSTOM -> when (unit) {
                BucketUnit.HOURLY -> 10L * megabyte
                BucketUnit.DAILY -> 100L * megabyte
                BucketUnit.WEEKLY -> 500L * megabyte
                BucketUnit.MONTHLY -> 5L * gigabyte
            }
        }

        val possibleCeilings = listOf(
            megabyte, 2 * megabyte, 5 * megabyte, 10 * megabyte, 25 * megabyte, 50 * megabyte,
            100 * megabyte, 250 * megabyte, 500 * megabyte, 750 * megabyte,
            1 * gigabyte, 1536 * megabyte, 2 * gigabyte, 3 * gigabyte, 4 * gigabyte, 5 * gigabyte,
            6 * gigabyte, 8 * gigabyte, 10 * gigabyte, 12 * gigabyte, 15 * gigabyte, 20 * gigabyte,
            25 * gigabyte, 30 * gigabyte, 40 * gigabyte, 50 * gigabyte, 75 * gigabyte, 100 * gigabyte,
            150 * gigabyte, 200 * gigabyte
        )
        val rawCeiling = maxValue.coerceAtLeast(minCeiling)
        val chartCeilingBytes = possibleCeilings.firstOrNull { it >= rawCeiling }?.toDouble()
            ?: (rawCeiling * 1.2)

        val mobileList = mobileBytes.map {
            (it.toDouble() / chartCeilingBytes).toFloat().coerceIn(0f, 1f)
        }
        val wifiList = wifiBytes.map {
            (it.toDouble() / chartCeilingBytes).toFloat().coerceIn(0f, 1f)
        }

        val maxLabel = formatDataUsage(chartCeilingBytes.toLong())
        val yLabels = listOf(
            maxLabel,
            formatDataUsage((chartCeilingBytes * 0.75).toLong()),
            formatDataUsage((chartCeilingBytes * 0.5).toLong()),
            formatDataUsage((chartCeilingBytes * 0.25).toLong()),
            formatDataUsage(0L)
        )

        return ChartData(
            labels = skeleton.labels,
            axisLabels = skeleton.axisLabels,
            dates = skeleton.dates,
            mobile = mobileList,
            wifi = wifiList,
            yLabels = yLabels,
            maxLabel = maxLabel,
            highlightIndex = skeleton.highlightIndex,
            caption = skeleton.caption,
            title = skeleton.title,
            subtitle = skeleton.subtitle,
            starts = starts,
            windowStart = windowStart,
            windowEnd = windowEnd,
            unit = unit,
            mobileBytes = mobileBytes,
            wifiBytes = wifiBytes,
            downBytes = downBytes,
            upBytes = upBytes
        )
    }

    /**
     * Closed buckets are archive-first and cached; a missing historical capture is
     * not replaced by pruned OS data. Only the live bucket queries Android.
     * Returns [cellRx, cellTx, wifiRx, wifiTx].
     */
    private fun cachedBucketSplit(
        manager: NetworkStatsManager,
        start: Long,
        end: Long,
        unit: BucketUnit,
        resetHour: Int,
        resetMinute: Int,
        now: Long
    ): LongArray {
        if (end >= now) {
            val cellular = getUsageSplit(manager, NetworkCapabilities.TRANSPORT_CELLULAR, start, end)
            val wifi = getUsageSplit(manager, NetworkCapabilities.TRANSPORT_WIFI, start, end)
            return longArrayOf(cellular[0], cellular[1], wifi[0], wifi[1])
        }

        val key = "$unit:$start:$end"
        synchronized(bucketCache) {
            bucketCache[key]?.let { return it }
        }
        val archived = archiveBucketSplit(start, end, unit, resetHour, resetMinute)
        val value = if (archived != null) {
            archived
        } else {
            val cellular = getUsageSplit(manager, NetworkCapabilities.TRANSPORT_CELLULAR, start, end)
            val wifi = getUsageSplit(manager, NetworkCapabilities.TRANSPORT_WIFI, start, end)
            val split = longArrayOf(cellular[0], cellular[1], wifi[0], wifi[1])
            if (split[0] + split[1] + split[2] + split[3] > 0L && unit == BucketUnit.DAILY) {
                val epochDay = UsageArchive.usageDayOf(start, resetHour, resetMinute).toEpochDay()
                UsageHistoryDb.get(applicationContext).upsert(DayUsage(epochDay, split[0], split[1], split[2], split[3]))
            }
            split
        }
        synchronized(bucketCache) {
            if (bucketCache.size > 256) {
                val eldest = bucketCache.keys.firstOrNull()
                if (eldest != null) bucketCache.remove(eldest)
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
        resetMinute: Int
    ): LongArray? {
        if (unit != BucketUnit.HOURLY) {
            UsageArchive.readClosedWindow(applicationContext, start, end, resetHour, resetMinute)?.let { day ->
                return longArrayOf(day.cellularRx, day.cellularTx, day.wifiRx, day.wifiTx)
            }
        }
        val slices = AppUsageArchive.appsForWindow(
            applicationContext, start, end, resetHour, resetMinute, Int.MAX_VALUE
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

    // Queries rx / tx bytes for a transport path: [0] = received, [1] = sent.
    private fun getUsageSplit(
        manager: NetworkStatsManager,
        transportType: Int,
        startTime: Long,
        endTime: Long
    ): LongArray {
        var rx = 0L
        var tx = 0L
        try {
            val stats = manager.querySummary(transportType, null, startTime, endTime)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                rx += bucket.rxBytes
                tx += bucket.txBytes
            }
            stats.close()
        } catch (_: Exception) {
        }
        return longArrayOf(rx, tx)
    }

    private fun formatDataUsage(bytes: Long): String = SizeFormatter.format(bytes)
}
