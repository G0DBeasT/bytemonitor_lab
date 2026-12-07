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
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.data.history.db.DayUsage
import com.godbeast.datamonitor.data.network.NetworkStatsDataSource
import com.godbeast.datamonitor.data.network.UsageSplit
import com.godbeast.datamonitor.domain.chart.BucketUnit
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
import java.util.Calendar
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private var monthlyResetDay = 1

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
    private val bucketCache = LinkedHashMap<String, LongArray>(64, 0.75f, true)
    private var bucketCachePeriodKey = ""

    init {
        seedInitialChartSkeleton()

        viewModelScope.launch(Dispatchers.IO) {
            cachedResetHour = repository.resetTimeHour.first()
            cachedResetMinute = repository.resetTimeMinute.first()
            val todayLocal = UsageArchive.usageDayOf(System.currentTimeMillis(), cachedResetHour, cachedResetMinute)
            val resolvedEarliest = UsageHistoryDb.get(applicationContext)
                .earliestUsageDay()
                ?.let { java.time.LocalDate.ofEpochDay(it) }
            withContext(Dispatchers.Main) {
                earliestDataDay = resolvedEarliest
                val maxBack = ChartPeriodPolicy.maxBackOffset(chartRange, resolvedEarliest, todayLocal)
                if (chartPeriodOffset < -maxBack) {
                    chartPeriodOffset = (-maxBack).coerceAtMost(0)
                }
            }
        }

        var initialCollected = false
        viewModelScope.launch {
            combine(
                repository.usageChartType,
                repository.chartRange,
                repository.chartCustomStart,
                repository.chartCustomEnd,
            ) { typeStr, rangeName, customStart, customEnd ->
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

            withContext(Dispatchers.Main) {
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
            repository.saveChartCustomRange(start, end)
            repository.saveChartRange(ChartRange.CUSTOM.name)
        }
        updateTotalUsage()
    }

    /** Invalidates cached periods & buckets after backup import, rescue, or catch-up. */
    fun invalidateArchiveCachesAndReload() {
        synchronized(periodBucketsCache) { periodBucketsCache.clear() }
        synchronized(bucketCache) { bucketCache.clear() }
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

        val job = viewModelScope.launch(Dispatchers.IO) {
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            cachedResetHour = resetHour
            cachedResetMinute = resetMinute
            val currentTime = System.currentTimeMillis()
            val earliestEpoch = UsageHistoryDb.get(applicationContext).earliestUsageDay()
            val resolvedEarliest = earliestEpoch?.let { java.time.LocalDate.ofEpochDay(it) }
            val todayLocal = UsageArchive.usageDayOf(currentTime, resetHour, resetMinute)
            val maxBackNow = ChartPeriodPolicy.maxBackOffset(range, resolvedEarliest, todayLocal)
            val clampedOffset = chartPeriodOffset.coerceIn(-maxBackNow, 0)

            if (!isSilent && currentTime - lastWidgetRefreshTime >= 5 * 60 * 1000L) {
                lastWidgetRefreshTime = currentTime
                viewModelScope.launch(Dispatchers.IO) {
                    val updated = AppUsageArchive.catchUp(applicationContext, resetHour, resetMinute)
                    if (updated) {
                        synchronized(periodBucketsCache) { periodBucketsCache.clear() }
                        synchronized(bucketCache) { bucketCache.clear() }
                    }
                    refreshAllWidgets(applicationContext)
                }
            }

            val (startTimeDay, startTimeMonth) = resolveDayAndMonthStarts(currentTime, resetHour, resetMinute)
            val offset = clampedOffset
            val selected = chartSelectedIndex
            val metric = _selectedChartType.value

            val chartData = buildChartData(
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

            lastChartData = chartData
            val index = if (selected in chartData.dates.indices) selected else -1
            val totals = chartData.totalsFor(index, metric)
            val mappedBuckets = chartData.toUiBuckets(metric)

            withContext(Dispatchers.Main) {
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
                earliestDataDay = resolvedEarliest
                if (chartPeriodOffset != clampedOffset) {
                    chartPeriodOffset = clampedOffset
                }
                isChartLoading = false
            }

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

            val appStart = if (index >= 0) chartData.bucketStart(index) else chartData.windowStart
            val appEnd = if (index >= 0) chartData.bucketEnd(index, currentTime) else chartData.windowEnd
            val apps = AppUsageResolver.resolveAppUsageList(
                context = applicationContext,
                startTime = appStart,
                endTime = appEnd,
                resetHour = resetHour,
                resetMinute = resetMinute,
            ).apps

            withContext(Dispatchers.Main) {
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
            viewModelScope.launch(Dispatchers.Main) {
                prevChartBuckets = emptyList()
                nextChartBuckets = emptyList()
            }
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
                val data = buildChartData(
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

    private fun resolveDayAndMonthStarts(currentTime: Long, resetHour: Int, resetMinute: Int): Pair<Long, Long> {
        val calendar = Calendar.getInstance().apply {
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

    private fun buildCurrentSkeleton(resetHour: Int, resetMinute: Int): ChartSkeleton {
        val now = System.currentTimeMillis()
        val (todayStart, monthStart) = resolveDayAndMonthStarts(now, resetHour, resetMinute)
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
                cachedBucketSplit(start, endExclusive, unit, resetHour, resetMinute, currentTime)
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

    private fun cachedBucketSplit(
        start: Long,
        endExclusive: Long,
        unit: BucketUnit,
        resetHour: Int,
        resetMinute: Int,
        now: Long,
    ): LongArray {
        if (endExclusive >= now) {
            return networkStatsDataSource.queryDeviceSplitArray(start, endExclusive)
        }

        val key = "$unit:$start:$endExclusive"
        synchronized(bucketCache) { bucketCache[key]?.let { return it } }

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
            if (bucketCache.size > 256) {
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
