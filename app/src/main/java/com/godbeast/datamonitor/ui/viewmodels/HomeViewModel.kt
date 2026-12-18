package com.godbeast.datamonitor.ui.viewmodels

import android.content.Context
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
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.AppUsageResolver
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.data.network.NetworkStatsDataSource
import com.godbeast.datamonitor.domain.chart.ChartHeaderTitle
import com.godbeast.datamonitor.domain.chart.ChartPeriodPolicy
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartSeriesData
import com.godbeast.datamonitor.domain.chart.ChartSkeleton
import com.godbeast.datamonitor.domain.chart.ChartSkeletonBuilder
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.receiver.refreshAllWidgets
import com.godbeast.datamonitor.ui.components.charts.UsageBarBucket
import com.godbeast.datamonitor.utils.DateFormats
import com.godbeast.datamonitor.utils.SizeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import kotlin.time.Duration.Companion.milliseconds

/**
 * ViewModel for the Home screen, managing usage stats, period navigation, and chart data.
 * The bar chart supports Today / Week / Month / Year / Custom periods.
 */
class HomeViewModel(
    private val applicationContext: Context,
    private val repository: UserPreferencesRepository,
    private val networkStatsDataSource: NetworkStatsDataSource = NetworkStatsDataSource(applicationContext),
) : ViewModel() {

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
    private val chartLoader = HomeChartLoader(applicationContext, networkStatsDataSource)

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
    var prevChartBuckets by mutableStateOf<List<UsageBarBucket>>(emptyList())
        private set
    var nextChartBuckets by mutableStateOf<List<UsageBarBucket>>(emptyList())
        private set
    var isChartLoading by mutableStateOf(true)
        private set
    var isHourlyUnavailable by mutableStateOf(false)
        private set

    var chartSelectedIndex by mutableIntStateOf(-1)
        private set
    var chartAnimationEpoch by mutableIntStateOf(0)
        private set
    var chartPeriodOffset by mutableIntStateOf(0)
    var earliestDataDay by mutableStateOf<java.time.LocalDate?>(null)
        private set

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

    var homeApps by mutableStateOf<List<AppUsageInfo>>(emptyList())
        private set
    private var rankings by mutableStateOf(UsageRanking(emptyList()))
    internal val displayApps get() = rankings.forType(selectedChartType.value)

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

    private var cachedResetHour = 0
    private var cachedResetMinute = 0
    private var adjacentPrefetchJob: Job? = null
    private var appResolveJob: Job? = null
    private var updateJob: Job? = null
    private var lastChartData: ChartSeriesData? = null
    private var lastWidgetRefreshTime = 0L
    private var lastChartViewKey = ""

    private val periodBucketsCache = LinkedHashMap<String, List<UsageBarBucket>>(16, 0.75f, true)

    init {
        seedInitialChartSkeleton()

        viewModelScope.launch(Dispatchers.IO) {
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            val todayLocal = UsageArchive.usageDayOf(System.currentTimeMillis(), resetHour, resetMinute)
            val resolvedEarliest = UsageHistoryDb.get(applicationContext)
                .earliestUsageDay()
                ?.let { java.time.LocalDate.ofEpochDay(it) }
            withContext(Dispatchers.Main) {
                cachedResetHour = resetHour
                cachedResetMinute = resetMinute
                earliestDataDay = resolvedEarliest
                val maxBack = ChartPeriodPolicy.maxBackOffset(chartRange, resolvedEarliest, todayLocal)
                if (chartPeriodOffset < -maxBack) {
                    chartPeriodOffset = (-maxBack).coerceAtMost(0)
                }
            }
        }

        var initialCollected = false
        viewModelScope.launch {
            repository.chartPreferences.map { (typeStr, rangeName, customStart, customEnd) ->
                HomePrefSnapshot(
                    chartType = runCatching { ChartType.valueOf(typeStr) }.getOrDefault(ChartType.COMBINED),
                    chartRange = runCatching { ChartRange.valueOf(rangeName) }.getOrDefault(ChartRange.MONTH),
                    customStart = customStart ?: 0L,
                    customEnd = customEnd ?: 0L,
                )
            }.distinctUntilChanged().collectLatest { prefs ->
                val rangeChanged = prefs.chartRange != chartRange ||
                    prefs.customStart != chartCustomStartMillis ||
                    prefs.customEnd != chartCustomEndMillis
                val typeChanged = prefs.chartType != _selectedChartType.value

                _selectedChartType.value = prefs.chartType
                _chartRange = prefs.chartRange
                chartCustomStartMillis = prefs.customStart
                chartCustomEndMillis = prefs.customEnd

                if (rangeChanged || typeChanged || !initialCollected) {
                    initialCollected = true
                    if (rangeChanged) seedInitialChartSkeleton()
                    updateTotalUsage()
                }
            }
        }
    }

    private data class HomePrefSnapshot(
        val chartType: ChartType,
        val chartRange: ChartRange,
        val customStart: Long,
        val customEnd: Long,
    )

    fun updateChartType(type: ChartType) {
        if (_selectedChartType.value == type) return
        _selectedChartType.value = type
        viewModelScope.launch { repository.saveUsageChartType(type.name) }
        lastChartData?.let { data ->
            val index = if (chartSelectedIndex in data.dates.indices) chartSelectedIndex else -1
            val totals = data.totalsFor(index, type)
            periodDownBytes = totals.down
            periodUpBytes = totals.up
            periodWifiBytes = totals.wifi
            periodMobileBytes = totals.mobile
            periodTotalBytes = totals.total
            chartBuckets = data.toUiBuckets(type)
        }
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

    /** Selects (or deselects) one bar; the app list follows the selection. */
    fun selectChartBucket(index: Int) {
        val newIndex = if (chartSelectedIndex == index) -1 else index
        chartSelectedIndex = newIndex
        val data = lastChartData ?: return updateTotalUsage()

        val totals = data.totalsFor(newIndex, selectedChartType.value)
        periodDownBytes = totals.down
        periodUpBytes = totals.up
        periodWifiBytes = totals.wifi
        periodMobileBytes = totals.mobile
        periodTotalBytes = totals.total
        chartHeaderTitle = data.skeleton.headerTitleFor(chartRange, newIndex)
        homeAppsScope = formatAppScopeLabel(data, chartRange, newIndex)
        resolveAppsForCurrentSelection(data, newIndex)
    }

    private fun resolveAppsForCurrentSelection(chartData: ChartSeriesData, selectedIndex: Int) {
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
                resetMinute = resetMinute,
            )

            val ranked = UsageRanking(result.apps)
            withContext(Dispatchers.Main) {
                if (chartSelectedIndex != selectedIndex || chartData !== lastChartData) return@withContext
                rankings = ranked
                homeApps = result.apps
                isHomeAppsLoading = false
            }
        }
    }

    /** Walks to the previous (-1) or next (+1) period. */
    fun shiftChartPeriod(delta: Int, fromPan: Boolean = false) {
        val maxBack = currentMaxBack()
        val next = (chartPeriodOffset + delta).coerceIn(-maxBack, 0)
        if (next == chartPeriodOffset) return

        appResolveJob?.cancel()
        val promotedBuckets = when {
            fromPan && delta == -1 && prevChartBuckets.isNotEmpty() -> prevChartBuckets
            fromPan && delta == 1 && nextChartBuckets.isNotEmpty() -> nextChartBuckets
            else -> null
        }

        chartPeriodOffset = next
        chartSelectedIndex = -1
        isHourlyUnavailable = false

        if (promotedBuckets != null) {
            val oldCurrent = chartBuckets
            chartBuckets = promotedBuckets
            if (delta == -1) {
                nextChartBuckets = oldCurrent
                prevChartBuckets = emptyList()
            } else {
                prevChartBuckets = oldCurrent
                nextChartBuckets = emptyList()
            }
            applySkeletonHeaderOnly(buildCurrentSkeleton(resetHour = cachedResetHour, resetMinute = cachedResetMinute))
            lastChartViewKey = "$chartRange|$chartPeriodOffset|$chartCustomStartMillis|$chartCustomEndMillis|${_selectedChartType.value}"
        } else {
            prevChartBuckets = emptyList()
            nextChartBuckets = emptyList()
            seedInitialChartSkeleton()
        }
        updateTotalUsage()
    }

    private fun currentMaxBack(range: ChartRange = chartRange): Int {
        val today = UsageArchive.usageDayOf(System.currentTimeMillis(), cachedResetHour, cachedResetMinute)
        return ChartPeriodPolicy.maxBackOffset(range, earliestDataDay, today)
    }

    fun canGoBack(): Boolean {
        val today = UsageArchive.usageDayOf(System.currentTimeMillis(), cachedResetHour, cachedResetMinute)
        return ChartPeriodPolicy.canGoBack(chartRange, chartPeriodOffset, earliestDataDay, today)
    }

    fun canGoForward(): Boolean = ChartPeriodPolicy.canGoForward(chartPeriodOffset)

    /** Daily/Today granularity is disabled when the selected range starts >5 years ago. */
    fun isDailyEnabled(): Boolean {
        val cal = Calendar.getInstance()
        val startMillis = when (chartRange) {
            ChartRange.CUSTOM -> chartCustomStartMillis
            ChartRange.YEAR -> cal.apply { add(Calendar.YEAR, chartPeriodOffset); set(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
            ChartRange.MONTH -> cal.apply { add(Calendar.MONTH, chartPeriodOffset); set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
            ChartRange.WEEK -> cal.apply { add(Calendar.WEEK_OF_YEAR, chartPeriodOffset) }.timeInMillis
            ChartRange.TODAY -> cal.apply { add(Calendar.DAY_OF_YEAR, chartPeriodOffset) }.timeInMillis
        }
        return ChartPeriodPolicy.isDailyEnabled(startMillis)
    }

    /** Applies a user-picked date range and switches the chart to the CUSTOM period. */
    fun setChartCustomRange(startMillis: Long, endMillis: Long) {
        val start = minOf(startMillis, endMillis)
        val end = maxOf(startMillis, endMillis)
        chartCustomStartMillis = start
        chartCustomEndMillis = end
        _chartRange = ChartRange.CUSTOM
        chartSelectedIndex = -1
        seedInitialChartSkeleton()
        viewModelScope.launch {
            repository.selectCustomChartRange(start, end)
        }
        updateTotalUsage()
    }

    /** Invalidates cached periods & buckets after backup import, rescue, or catch-up. */
    fun invalidateArchiveCachesAndReload() {
        synchronized(periodBucketsCache) { periodBucketsCache.clear() }
        chartLoader.clear()
        UsageArchive.invalidateClosedWindows()
        updateTotalUsage()
    }

    /** Refreshes all usage statistics for the UI (full update, shows loading state). */
    fun updateTotalUsage() {
        launchUpdate(isSilent = false)
    }

    /** Refreshes chart, stats, and app list on app resume or returning from another screen. */
    fun refreshOnReturn() {
        if (chartPeriodOffset < 0) return
        if (updateJob?.isActive == true) return
        launchUpdate(isSilent = true)
    }

    private fun launchUpdate(isSilent: Boolean) {
        if (!isSilent) {
            updateJob?.cancel()
            appResolveJob?.cancel()
            adjacentPrefetchJob?.cancel()
            isHomeAppsLoading = true
            isChartLoading = true
            val viewKey = "$chartRange|$chartPeriodOffset|$chartCustomStartMillis|$chartCustomEndMillis|${_selectedChartType.value}"
            if (viewKey != lastChartViewKey) {
                lastChartViewKey = viewKey
                chartAnimationEpoch++
            }
        }

        val range = chartRange
        val customStart = chartCustomStartMillis
        val customEnd = chartCustomEndMillis

        val requestedOffset = chartPeriodOffset
        val metric = _selectedChartType.value
        val refreshWidgets = !isSilent && System.currentTimeMillis() - lastWidgetRefreshTime >= 5 * 60 * 1000L
        if (refreshWidgets) lastWidgetRefreshTime = System.currentTimeMillis()
        val job = viewModelScope.launch(Dispatchers.IO) {
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            val currentTime = System.currentTimeMillis()
            val earliestEpoch = UsageHistoryDb.get(applicationContext).earliestUsageDay()
            val resolvedEarliest = earliestEpoch?.let { java.time.LocalDate.ofEpochDay(it) }
            val todayLocal = UsageArchive.usageDayOf(currentTime, resetHour, resetMinute)
            val maxBackNow = ChartPeriodPolicy.maxBackOffset(range, resolvedEarliest, todayLocal)
            val clampedOffset = requestedOffset.coerceIn(-maxBackNow, 0)

            if (refreshWidgets) {
                viewModelScope.launch(Dispatchers.IO) {
                    val updated = AppUsageArchive.catchUp(applicationContext, resetHour, resetMinute)
                    if (updated) {
                        synchronized(periodBucketsCache) { periodBucketsCache.clear() }
                        chartLoader.clear()
                    }
                    refreshAllWidgets(applicationContext)
                }
            }

            val (startTimeDay, startTimeMonth) = chartLoader.resolveDayAndMonthStarts(currentTime, resetHour, resetMinute)
            val offset = clampedOffset

            val chartData = chartLoader.buildChartData(
                range = range,
                customStart = customStart,
                customEnd = customEnd,
                resetHour = resetHour,
                resetMinute = resetMinute,
                currentTime = currentTime,
                todayStart = startTimeDay,
                monthStart = startTimeMonth,
                periodOffset = offset,
            )

            val mappedBuckets = chartData.toUiBuckets(metric)
            val index = withContext(Dispatchers.Main) {
                lastChartData = chartData
                val index = chartSelectedIndex.takeIf { it in chartData.dates.indices } ?: -1
                val totals = chartData.totalsFor(index, metric)
                dailyUsage = SizeFormatter.format(totals.total)
                dailyMobileUsage = SizeFormatter.format(totals.mobile)
                dailyWifiUsage = SizeFormatter.format(totals.wifi)
                monthlyUsage = dailyUsage
                monthlyMobileUsage = dailyMobileUsage
                monthlyWifiUsage = dailyWifiUsage
                dailyMobileUsageBytes = totals.mobile
                dailyWifiUsageBytes = totals.wifi
                projectedDailyMobileBytes = 0L
                downloadReceived = SizeFormatter.format(totals.down)
                uploadSent = SizeFormatter.format(totals.up)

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
                chartHeaderTitle = chartData.skeleton.headerTitleFor(range, index)
                chartSubtitle = chartData.subtitle
                chartSelectedIndex = index

                chartBuckets = mappedBuckets
                isHourlyUnavailable = chartData.isHourlyUnavailable
                cachePeriodBuckets(
                    "$range|$offset|$metric|$startTimeDay|$customStart|$customEnd|$resetHour|$resetMinute",
                    mappedBuckets,
                )

                periodDownBytes = totals.down
                periodUpBytes = totals.up
                periodWifiBytes = totals.wifi
                periodMobileBytes = totals.mobile
                periodTotalBytes = totals.total
                cachedResetHour = resetHour
                cachedResetMinute = resetMinute
                earliestDataDay = resolvedEarliest
                if (chartPeriodOffset != clampedOffset) {
                    chartPeriodOffset = clampedOffset
                }
                isChartLoading = false
                if (!isSilent) {
                    prefetchAdjacentPeriods(
                        range = range,
                        customStart = customStart,
                        customEnd = customEnd,
                        resetHour = resetHour,
                        resetMinute = resetMinute,
                        currentTime = currentTime,
                        todayStart = startTimeDay,
                        monthStart = startTimeMonth,
                        centerOffset = offset,
                        metric = metric,
                        earliestDay = resolvedEarliest,
                    )
                }
                index
            }

            val appStart = if (index >= 0) chartData.bucketStart(index) else chartData.windowStart
            val appEnd = if (index >= 0) chartData.bucketEnd(index, currentTime) else chartData.windowEnd
            val apps = AppUsageResolver.resolveAppUsageList(
                context = applicationContext,
                startTime = appStart,
                endTime = appEnd,
                resetHour = resetHour,
                resetMinute = resetMinute,
            ).apps

            val ranked = UsageRanking(apps)
            withContext(Dispatchers.Main) {
                if (chartSelectedIndex != index || chartData !== lastChartData) return@withContext
                rankings = ranked
                homeApps = apps
                homeAppsScope = formatAppScopeLabel(chartData, range, index)
                if (!isSilent) isHomeAppsLoading = false
            }
        }
        updateJob = job
    }

    private fun prefetchAdjacentPeriods(
        range: ChartRange,
        customStart: Long,
        customEnd: Long,
        resetHour: Int,
        resetMinute: Int,
        currentTime: Long,
        todayStart: Long,
        monthStart: Long,
        centerOffset: Int,
        metric: ChartType,
        earliestDay: java.time.LocalDate?,
    ) {
        if (range == ChartRange.CUSTOM) {
            prevChartBuckets = emptyList()
            nextChartBuckets = emptyList()
            return
        }
        adjacentPrefetchJob?.cancel()
        adjacentPrefetchJob = viewModelScope.launch(Dispatchers.IO) {
            val todayLocal = UsageArchive.usageDayOf(currentTime, resetHour, resetMinute)
            val maxBack = ChartPeriodPolicy.maxBackOffset(range, earliestDay, todayLocal)
            val prevOffset = centerOffset - 1
            val nextOffset = centerOffset + 1

            suspend fun loadOffset(targetOffset: Int): List<UsageBarBucket> {
                val key = "$range|$targetOffset|$metric|$todayStart|$customStart|$customEnd|$resetHour|$resetMinute"
                synchronized(periodBucketsCache) { periodBucketsCache[key] }?.let { return it }
                val data = chartLoader.buildChartData(
                    range, customStart, customEnd, resetHour, resetMinute,
                    currentTime, todayStart, monthStart, targetOffset,
                )
                return data.toUiBuckets(metric).also { cachePeriodBuckets(key, it) }
            }

            val prevList = if (-prevOffset <= maxBack) loadOffset(prevOffset) else emptyList()
            val nextList = if (nextOffset <= 0) loadOffset(nextOffset) else emptyList()

            withContext(Dispatchers.Main) {
                if (chartPeriodOffset == centerOffset && chartRange == range) {
                    prevChartBuckets = prevList
                    nextChartBuckets = nextList
                }
            }
        }
    }

    private fun cachePeriodBuckets(key: String, buckets: List<UsageBarBucket>) {
        synchronized(periodBucketsCache) {
            if (periodBucketsCache.size > 12) periodBucketsCache.remove(periodBucketsCache.keys.first())
            periodBucketsCache[key] = buckets
        }
    }

    private fun formatAppScopeLabel(data: ChartSeriesData, range: ChartRange, index: Int): String {
        if (index < 0) return data.title
        return when (range) {
            ChartRange.TODAY -> data.skeleton.hourRangeLabel(index).ifBlank { data.title }
            ChartRange.YEAR -> data.dates.getOrNull(index)?.let { DateFormats.format(DateFormats.MONTH_FULL_YEAR, it) } ?: data.title
            else -> data.dates.getOrNull(index)?.let { DateFormats.format(DateFormats.DAY_MONTH, it) } ?: data.title
        }
    }

    private fun buildCurrentSkeleton(resetHour: Int, resetMinute: Int): ChartSkeleton {
        val now = System.currentTimeMillis()
        val (todayStart, monthStart) = chartLoader.resolveDayAndMonthStarts(now, resetHour, resetMinute)
        return ChartSkeletonBuilder.build(
            range = _chartRange,
            customStart = chartCustomStartMillis,
            customEnd = chartCustomEndMillis,
            resetHour = resetHour,
            resetMinute = resetMinute,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = chartPeriodOffset,
            todayLabel = applicationContext.getString(R.string.label_today),
        )
    }

    private fun applySkeletonHeaderOnly(skeleton: ChartSkeleton) {
        chartTitle = skeleton.title
        chartHeaderTitle = skeleton.headerTitleFor(_chartRange, chartSelectedIndex)
        chartSubtitle = skeleton.subtitle
        chartRangeCaption = skeleton.caption
        chartAxisLabels = skeleton.axisLabels
        chartLabels = skeleton.labels
        chartDates = skeleton.dates
    }

    private fun seedInitialChartSkeleton() {
        val skeleton = buildCurrentSkeleton(resetHour = cachedResetHour, resetMinute = cachedResetMinute)
        applySkeletonHeaderOnly(skeleton)
        isHourlyUnavailable = false
        chartMobileData = List(skeleton.starts.size) { 0f }
        chartWifiData = List(skeleton.starts.size) { 0f }
        chartHighlightIndex = skeleton.highlightIndex
        chartBuckets = skeleton.labels.indices.map { i ->
            UsageBarBucket(
                label = skeleton.axisLabels.getOrNull(i) ?: "",
                downloadBytes = 0L,
                uploadBytes = 0L,
            )
        }
    }

}
