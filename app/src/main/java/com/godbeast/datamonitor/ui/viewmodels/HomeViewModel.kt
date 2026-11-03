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
import com.godbeast.datamonitor.data.LiveUsage
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.ChartRange
import com.godbeast.datamonitor.ui.components.ChartType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import com.godbeast.datamonitor.utils.SizeFormatter

/** How many periods back the ‹ arrow can walk, per range. */
private val CHART_MAX_BACK = mapOf(
    ChartRange.TODAY to 90,
    ChartRange.WEEK to 52,
    ChartRange.MONTH to 36,
    ChartRange.YEAR to 20,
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

    /** Index of the tapped bar, -1 when the whole period is shown. */
    var chartSelectedIndex by mutableIntStateOf(-1)
        private set

    /** 0 = current period, -1 = previous one, … */
    var chartPeriodOffset by mutableIntStateOf(0)
        private set

    /** The chart as last built, so one bar can be refreshed without rebuilding it. */
    @Volatile private var lastChart: ChartData? = null
    private var liveChartActive = false
    private var liveTailIndex = -1
    private var liveTickerJob: Job? = null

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
    var homeApps by mutableStateOf<List<HomeAppUsage>>(emptyList())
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
                if (changed) updateTotalUsage()
            }
        }

        viewModelScope.launch {
            repository.resetTimeHour.collect { updateTotalUsage() }
        }
        viewModelScope.launch {
            repository.resetTimeMinute.collect { updateTotalUsage() }
        }
        viewModelScope.launch {
            repository.monthlyResetDay.collect {
                monthlyResetDay = it
                updateTotalUsage()
            }
        }
        viewModelScope.launch {
            repository.language.collect {
                updateTotalUsage()
            }
        }

        // The service recalculates every couple of seconds; follow it so the headline
        // figures move while they are on screen, without a second query per tick.
        viewModelScope.launch {
            LiveUsage.totals.collect { live ->
                if (live.stamp == 0L) return@collect
                dailyMobileUsage = formatDataUsage(live.dailyMobile)
                dailyWifiUsage = formatDataUsage(live.dailyWifi)
                dailyUsage = formatDataUsage(live.daily)
                monthlyMobileUsage = formatDataUsage(live.monthlyMobile)
                monthlyWifiUsage = formatDataUsage(live.monthlyWifi)
                monthlyUsage = formatDataUsage(live.monthly)
                dailyMobileUsageBytes = live.dailyMobile
                dailyWifiUsageBytes = live.dailyWifi
            }
        }
    }

    // --- live chart tail ------------------------------------------------------

    /**
     * How often the bar that is still growing is re-read. Five seconds is quick
     * enough to watch a download move and slow enough that the whole app costs two
     * queries per tick instead of the forty-eight a full rebuild needs.
     */
    private val liveTickMs = 5_000L

    /** Called by the Home screen while it is actually on screen. */
    fun setLiveChartActive(active: Boolean) {
        liveChartActive = active
        if (active) {
            if (liveTickerJob?.isActive == true) return
            liveTickerJob = viewModelScope.launch {
                while (isActive) {
                    delay(liveTickMs)
                    if (liveChartActive) refreshLiveTail()
                }
            }
        } else {
            liveTickerJob?.cancel()
            liveTickerJob = null
        }
    }

    /**
     * Refreshes only the bar that is still growing, instead of rebuilding the chart.
     *
     * A rebuild walks every bucket — 24 buckets times two transports for today — and
     * would cost ~48 system queries each tick. This asks for the one open bucket, so
     * a tick costs two. A finished period has nothing to add and returns immediately.
     */
    private suspend fun refreshLiveTail() {
        val data = lastChart ?: return
        if (data.starts.isEmpty()) return

        val now = System.currentTimeMillis()
        // The bar that is still growing is the last one whose window has begun —
        // today's chart is pre-populated, so its last bucket is 11 pm, not now.
        val index = data.starts.indexOfLast { it <= now }
        if (index < 0) return

        // The hour (or day) rolled over while this was on screen: the chart's shape,
        // highlight and labels are all a bucket behind, so rebuild once.
        if (index != liveTailIndex) {
            liveTailIndex = index
            updateTotalUsage()
            return
        }

        val end = minOf(data.bucketEnd(index, now), now)
        if (end < now - liveTickMs) return
        val start = data.bucketStart(index)
        if (end <= start) return

        val manager = applicationContext.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return

        val (cellular, wifi) = withContext(Dispatchers.IO) {
            getUsageSplit(manager, NetworkCapabilities.TRANSPORT_CELLULAR, start, end) to
                getUsageSplit(manager, NetworkCapabilities.TRANSPORT_WIFI, start, end)
        }

        // A full rebuild may have landed while those two queries were in flight; its
        // chart is newer than ours, so drop this tick rather than overwrite it.
        if (lastChart !== data) return

        val mobile = cellular[0] + cellular[1]
        val wifiTotal = wifi[0] + wifi[1]
        if (mobile == data.mobileBytes[index] && wifiTotal == data.wifiBytes[index]) return

        // Outgrown the axis: rebuild, so the bar stops clipping at the top.
        if (mobile + wifiTotal > data.ceilingBytes) {
            updateTotalUsage()
            return
        }

        val ceiling = data.ceilingBytes.toDouble()
        chartMobileData = chartMobileData.toMutableList().also {
            if (index in it.indices) it[index] = (mobile / ceiling).toFloat().coerceIn(0f, 1f)
        }
        chartWifiData = chartWifiData.toMutableList().also {
            if (index in it.indices) it[index] = (wifiTotal / ceiling).toFloat().coerceIn(0f, 1f)
        }

        lastChart = data.copy(
            mobileBytes = data.mobileBytes.copyOf().also { it[index] = mobile },
            wifiBytes = data.wifiBytes.copyOf().also { it[index] = wifiTotal },
            downBytes = data.downBytes.copyOf().also { it[index] = cellular[0] + wifi[0] },
            upBytes = data.upBytes.copyOf().also { it[index] = cellular[1] + wifi[1] }
        )

        // A selected live bar shows its own figure; keep that number moving too.
        if (chartSelectedIndex == index) {
            val totals = lastChart?.totalsFor(index, _selectedChartType.value) ?: return
            periodDownBytes = totals.down
            periodUpBytes = totals.up
            periodWifiBytes = totals.wifi
            periodMobileBytes = totals.mobile
            periodTotalBytes = totals.total
        }
    }

    fun updateChartType(type: ChartType) {
        if (_selectedChartType.value == type) return
        _selectedChartType.value = type
        viewModelScope.launch {
            repository.saveUsageChartType(type.name)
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
        viewModelScope.launch { repository.saveChartRange(range.name) }
        updateTotalUsage()
    }

    /** Selects (or deselects) one bar; the app list follows the selection. */
    fun selectChartBucket(index: Int) {
        chartSelectedIndex = if (chartSelectedIndex == index) -1 else index
        updateTotalUsage()
    }

    /** Walks to the previous (-1) or next (+1) period. */
    fun shiftChartPeriod(delta: Int) {
        val maxBack = CHART_MAX_BACK[chartRange] ?: 0
        val next = (chartPeriodOffset + delta).coerceIn(-maxBack, 0)
        if (next == chartPeriodOffset) return
        chartPeriodOffset = next
        chartSelectedIndex = -1
        updateTotalUsage()
    }

    fun canGoBack(): Boolean = -chartPeriodOffset < (CHART_MAX_BACK[chartRange] ?: 0)
    fun canGoForward(): Boolean = chartPeriodOffset < 0

    /** Applies a user picked date range and switches the chart to the CUSTOM period. */
    fun setChartCustomRange(startMillis: Long, endMillis: Long) {
        val start = minOf(startMillis, endMillis)
        val end = maxOf(startMillis, endMillis)
        chartCustomStartMillis = start
        chartCustomEndMillis = end
        _chartRange = ChartRange.CUSTOM
        viewModelScope.launch {
            repository.saveChartCustomRange(start, end)
            repository.saveChartRange(ChartRange.CUSTOM.name)
        }
        updateTotalUsage()
    }

    private var updateJob: Job? = null

    // Refresh all usage statistics for the UI
    fun updateTotalUsage() {
        updateJob?.cancel()

        // Snapshot the current period selection before switching to the IO dispatcher.
        val range = chartRange
        val customStart = chartCustomStartMillis
        val customEnd = chartCustomEndMillis

        isHomeAppsLoading = true

        updateJob = viewModelScope.launch(Dispatchers.IO) {
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()

            val networkStatsManager = applicationContext.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val calendar = Calendar.getInstance()

            val currentTime = System.currentTimeMillis()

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

            val dailyBytesArray = getDeviceUsage(networkStatsManager, startTimeDay, currentTime)
            val dailyBytes = dailyBytesArray[0] + dailyBytesArray[1]

            val mDaily = getSumUsageForTransport(networkStatsManager, NetworkCapabilities.TRANSPORT_CELLULAR, startTimeDay, currentTime)
            val wDaily = getSumUsageForTransport(networkStatsManager, NetworkCapabilities.TRANSPORT_WIFI, startTimeDay, currentTime)

            val timeElapsedMillis = (currentTime - startTimeDay).coerceAtLeast(1000L)
            val dayMillis = 24 * 60 * 60 * 1000L
            val projectedM = ((mDaily.toDouble() / timeElapsedMillis) * dayMillis).toLong()

            val monthlyBytesArray = getDeviceUsage(networkStatsManager, startTimeMonth, currentTime)
            val monthlyBytes = monthlyBytesArray[0] + monthlyBytesArray[1]

            val mMonthly = getSumUsageForTransport(networkStatsManager, NetworkCapabilities.TRANSPORT_CELLULAR, startTimeMonth, currentTime)
            val wMonthly = getSumUsageForTransport(networkStatsManager, NetworkCapabilities.TRANSPORT_WIFI, startTimeMonth, currentTime)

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

            // Totals of the whole period, or of the selected bar only.
            val index = if (selected in chartData.dates.indices) selected else -1
            val totals = chartData.totalsFor(index, metric)

            val apps = loadHomeApps(
                manager = networkStatsManager,
                start = if (index >= 0) chartData.bucketStart(index) else chartData.windowStart,
                end = if (index >= 0) chartData.bucketEnd(index, currentTime) else chartData.windowEnd,
                metric = metric,
                resetHour = resetHour,
                resetMinute = resetMinute
            )

            lastChart = chartData

            withContext(Dispatchers.Main) {
                dailyUsage = formatDataUsage(dailyBytes)
                dailyMobileUsage = formatDataUsage(mDaily)
                dailyWifiUsage = formatDataUsage(wDaily)
                monthlyUsage = formatDataUsage(monthlyBytes)
                monthlyMobileUsage = formatDataUsage(mMonthly)
                monthlyWifiUsage = formatDataUsage(wMonthly)

                dailyMobileUsageBytes = mDaily
                dailyWifiUsageBytes = wDaily
                projectedDailyMobileBytes = projectedM

                downloadReceived = formatDataUsage(dailyBytesArray[0])
                uploadSent = formatDataUsage(dailyBytesArray[1])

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

                // The bar that is growing is already known, so the first live tick
                // patches it instead of triggering a redundant rebuild.
                liveTailIndex = chartData.starts.indexOfLast { it <= currentTime }

                periodDownBytes = totals.down
                periodUpBytes = totals.up
                periodWifiBytes = totals.wifi
                periodMobileBytes = totals.mobile
                periodTotalBytes = totals.total

                homeApps = apps
                homeAppsScope = if (index >= 0) {
                    if (range == ChartRange.TODAY) chartData.labels.getOrNull(index) ?: chartData.title
                    else {
                        val scopeFormat = SimpleDateFormat("d MMM", Locale.getDefault())
                        chartData.dates.getOrNull(index)?.let { scopeFormat.format(it.time) } ?: chartData.title
                    }
                } else {
                    chartData.title
                }
                isHomeAppsLoading = false
            }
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
        val upBytes: LongArray,
        val ceilingBytes: Long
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
            return next.coerceAtMost(now)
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
                windowEnd = (dayStartForOffset + dayMillis).coerceAtMost(currentTime)
            }

            ChartRange.WEEK -> {
                unit = BucketUnit.DAILY
                val weekEnd = todayStart + periodOffset * 7L * dayMillis
                for (i in 6 downTo 0) {
                    starts.add(weekEnd - i * dayMillis)
                }
                windowStart = weekEnd - 6 * dayMillis
                windowEnd = (weekEnd + dayMillis).coerceAtMost(currentTime)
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
                windowEnd = (lastDay + dayMillis).coerceAtMost(currentTime)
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
                }.timeInMillis.coerceAtMost(currentTime)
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
                windowEnd = currentTime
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

        // Sum both transports for every bucket. The last bucket always ends "now".
        val bucketCount = starts.size
        val mobileBytes = LongArray(bucketCount)
        val wifiBytes = LongArray(bucketCount)
        val downBytes = LongArray(bucketCount)
        val upBytes = LongArray(bucketCount)

        for (i in 0 until bucketCount) {
            val start = starts[i]
            val nextStart = if (i + 1 < bucketCount) starts[i + 1] else currentTime + 1
            val end = minOf(nextStart - 1, currentTime)
            if (end <= start) continue

            // Closed days come from the local archive when it can answer them, so the
            // chart keeps showing periods the OS has already pruned. Anything touching
            // today, or a window the archive cannot cover exactly, stays a live query.
            val archived = UsageArchive.splitForWindow(applicationContext, start, end, resetHour, resetMinute)
            if (archived != null) {
                val cellularRx = archived[0]
                val cellularTx = archived[1]
                val wifiRx = archived[2]
                val wifiTx = archived[3]

                mobileBytes[i] = cellularRx + cellularTx
                wifiBytes[i] = wifiRx + wifiTx
                downBytes[i] = cellularRx + wifiRx
                upBytes[i] = cellularTx + wifiTx
            } else {
                val cellular = getUsageSplit(manager, NetworkCapabilities.TRANSPORT_CELLULAR, start, end)
                val wifi = getUsageSplit(manager, NetworkCapabilities.TRANSPORT_WIFI, start, end)

                mobileBytes[i] = cellular[0] + cellular[1]
                wifiBytes[i] = wifi[0] + wifi[1]
                downBytes[i] = cellular[0] + wifi[0]
                upBytes[i] = cellular[1] + wifi[1]
            }
        }

        // Pick a round ceiling that fits the busiest bucket of the selected period.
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

        // --- Axis labels, titles & captions ---
        val locale = Locale.getDefault()
        val hourFormat = SimpleDateFormat("h a", locale)
        val weekdayFormat = SimpleDateFormat("EEE", locale)
        val dayNumberFormat = SimpleDateFormat("d", locale)
        val dayMonthFormat = SimpleDateFormat("d MMM", locale)
        val monthFormat = SimpleDateFormat("MMM", locale)
        val monthNameFormat = SimpleDateFormat("MMMM", locale)
        val monthFullYearFormat = SimpleDateFormat("MMM yyyy", locale)
        val monthNameYearFormat = SimpleDateFormat("MMMM yyyy", locale)
        val fullFormat = SimpleDateFormat("d MMM yyyy", locale)
        val yearFormat = SimpleDateFormat("yyyy", locale)
        val todayLabel = applicationContext.getString(R.string.label_today)

        val dates = starts.map { millis ->
            Calendar.getInstance().apply { timeInMillis = millis }
        }

        val labels = dates.mapIndexed { index, cal ->
            when (range) {
                ChartRange.TODAY ->
                    hourFormat.format(cal.time)
                        .replace(" ", "")
                        .removeSuffix("M")
                        .lowercase(locale)
                ChartRange.WEEK -> if (index == dates.lastIndex && periodOffset == 0) todayLabel
                else weekdayFormat.format(cal.time)
                ChartRange.MONTH -> if (index == 0) monthFormat.format(cal.time)
                else dayNumberFormat.format(cal.time)

                ChartRange.YEAR -> monthFormat.format(cal.time)

                ChartRange.CUSTOM -> when (unit) {
                    BucketUnit.DAILY -> dayNumberFormat.format(cal.time)
                    BucketUnit.WEEKLY -> dayMonthFormat.format(cal.time)
                    BucketUnit.MONTHLY -> monthFormat.format(cal.time)

                    BucketUnit.HOURLY ->
                        hourFormat.format(cal.time)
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
                if (periodOffset == 0) todayLabel else dayMonthFormat.format(firstDate)

            ChartRange.WEEK -> "${dayMonthFormat.format(firstDate)} – ${dayMonthFormat.format(lastDate)}"

            ChartRange.MONTH ->
                if (dates.first().get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)) {
                    monthNameFormat.format(firstDate)
                } else {
                    monthNameYearFormat.format(firstDate)
                }

            ChartRange.YEAR -> yearFormat.format(firstDate)

            ChartRange.CUSTOM -> "${dayMonthFormat.format(firstDate)} – ${dayMonthFormat.format(lastDate)}"
        }

        val subtitle = when (range) {
            ChartRange.TODAY -> fullFormat.format(firstDate)
            ChartRange.WEEK -> "${dayMonthFormat.format(firstDate)} – ${fullFormat.format(lastDate)}"
            ChartRange.MONTH -> monthNameYearFormat.format(firstDate)
            ChartRange.YEAR -> if (dates.size < 12) {
                "${monthFormat.format(firstDate)} – ${monthFormat.format(lastDate)} ${yearFormat.format(firstDate)}"
            } else {
                yearFormat.format(firstDate)
            }

            ChartRange.CUSTOM -> "${fullFormat.format(firstDate)} – ${
                fullFormat.format(customRangeEndMillis ?: lastDate)
            }"
        }

        val caption = when (range) {
            ChartRange.TODAY -> fullFormat.format(firstDate)
            ChartRange.WEEK, ChartRange.MONTH ->
                "${dayMonthFormat.format(firstDate)} – ${fullFormat.format(lastDate)}"

            ChartRange.YEAR -> if (dates.size < 12) {
                "${monthFormat.format(firstDate)} – ${monthFormat.format(lastDate)} ${yearFormat.format(firstDate)}"
            } else {
                "${monthFullYearFormat.format(firstDate)} – ${monthFullYearFormat.format(lastDate)}"
            }

            ChartRange.CUSTOM ->
                if (dates.size == 1) fullFormat.format(firstDate)
                else "${fullFormat.format(firstDate)} – ${
                    fullFormat.format(customRangeEndMillis ?: lastDate)
                }"
        }

        return ChartData(
            labels = labels,
            axisLabels = axisLabels,
            dates = dates,
            mobile = mobileList,
            wifi = wifiList,
            yLabels = yLabels,
            maxLabel = maxLabel,
            highlightIndex = highlightIndex,
            caption = caption,
            title = title,
            subtitle = subtitle,
            starts = starts,
            windowStart = windowStart,
            windowEnd = windowEnd,
            unit = unit,
            mobileBytes = mobileBytes,
            wifiBytes = wifiBytes,
            downBytes = downBytes,
            upBytes = upBytes,
            ceilingBytes = chartCeilingBytes.toLong()
        )
    }

    // --- App breakdown for the selected period / bar ---

    private fun loadHomeApps(
        manager: NetworkStatsManager,
        start: Long,
        end: Long,
        metric: ChartType,
        resetHour: Int,
        resetMinute: Int
    ): List<HomeAppUsage> {
        if (end <= start || end <= 0L) return emptyList()

        val wifiDown = mutableMapOf<Int, Long>()
        val wifiUp = mutableMapOf<Int, Long>()
        val cellDown = mutableMapOf<Int, Long>()
        val cellUp = mutableMapOf<Int, Long>()

        // A bar from a past day is answered from the archive, so tapping 4 pm five
        // months ago still lists apps the OS has long since forgotten. Today, and any
        // window the archive cannot cover, stays a live query.
        val archived = AppUsageArchive.appsForWindow(
            applicationContext, start, end, resetHour, resetMinute, limit = 10
        )
        if (archived != null) {
            archived.forEach { slice ->
                if (slice.cellularRx > 0) cellDown[slice.uid] = (cellDown[slice.uid] ?: 0L) + slice.cellularRx
                if (slice.cellularTx > 0) cellUp[slice.uid] = (cellUp[slice.uid] ?: 0L) + slice.cellularTx
                if (slice.wifiRx > 0) wifiDown[slice.uid] = (wifiDown[slice.uid] ?: 0L) + slice.wifiRx
                if (slice.wifiTx > 0) wifiUp[slice.uid] = (wifiUp[slice.uid] ?: 0L) + slice.wifiTx
            }
        } else {
            collectPerUidUsage(manager, NetworkCapabilities.TRANSPORT_WIFI, start, end, wifiDown, wifiUp)
            collectPerUidUsage(manager, NetworkCapabilities.TRANSPORT_CELLULAR, start, end, cellDown, cellUp)
        }

        val uids = (wifiDown.keys + wifiUp.keys + cellDown.keys + cellUp.keys).toSet()
        if (uids.isEmpty()) return emptyList()

        val packageManager = applicationContext.packageManager
        // For an archived day, the archive's uid → package map is the better authority:
        // PackageManager no longer knows who held a uid if the app has been removed.
        val archivedPackages = if (archived != null) {
            AppUsageArchive.knownPackages(applicationContext)
        } else {
            emptyMap()
        }
        val rows = mutableListOf<HomeAppUsage>()

        uids.forEach { uid ->
            val wDown = wifiDown[uid] ?: 0L
            val wUp = wifiUp[uid] ?: 0L
            val cDown = cellDown[uid] ?: 0L
            val cUp = cellUp[uid] ?: 0L

            val wifiTotal = wDown + wUp
            val mobileTotal = cDown + cUp
            val total = when (metric) {
                ChartType.COMBINED -> wifiTotal + mobileTotal
                ChartType.WIFI -> wifiTotal
                ChartType.MOBILE -> mobileTotal
            }
            if (total <= 0L) return@forEach

            val resolved = resolveAppInfo(uid, packageManager, archivedPackages)
            rows.add(
                HomeAppUsage(
                    packageName = resolved.first,
                    appName = resolved.second,
                    icon = resolved.third,
                    totalBytes = total,
                    downBytes = if (metric == ChartType.MOBILE) cDown else if (metric == ChartType.WIFI) wDown else wDown + cDown,
                    upBytes = if (metric == ChartType.MOBILE) cUp else if (metric == ChartType.WIFI) wUp else wUp + cUp,
                    wifiBytes = if (metric == ChartType.MOBILE) 0L else wifiTotal,
                    mobileBytes = if (metric == ChartType.WIFI) 0L else mobileTotal
                )
            )
        }

        return rows.sortedByDescending { it.totalBytes }.take(10)
    }

    private fun collectPerUidUsage(
        manager: NetworkStatsManager,
        transportType: Int,
        start: Long,
        end: Long,
        downMap: MutableMap<Int, Long>,
        upMap: MutableMap<Int, Long>
    ) {
        try {
            val stats = manager.querySummary(transportType, null, start, end)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val uid = bucket.uid
                downMap[uid] = (downMap[uid] ?: 0L) + bucket.rxBytes
                upMap[uid] = (upMap[uid] ?: 0L) + bucket.txBytes
            }
            stats.close()
        } catch (_: Exception) {
        }
    }

    private fun resolveAppInfo(
        uid: Int,
        packageManager: PackageManager,
        archivedPackages: Map<Int, String> = emptyMap()
    ): Triple<String, String, ImageBitmap?> {
        if (uid <= 0) {
            val label = applicationContext.getString(R.string.label_system_processes)
            return Triple("system_$uid", label, null)
        }
        return try {
            val pkg = packageManager.getPackagesForUid(uid)?.firstOrNull()
                ?: archivedPackages[uid]
            if (pkg == null) {
                Triple("uid_$uid", "UID $uid", null)
            } else {
                val info = try {
                    packageManager.getApplicationInfo(pkg, 0)
                } catch (_: Exception) {
                    null
                }
                if (info == null) {
                    // Uninstalled since: the package name is all the archive kept.
                    Triple(pkg, pkg, null)
                } else {
                    val name = packageManager.getApplicationLabel(info).toString()
                    val icon = try {
                        packageManager.getApplicationIcon(info)
                            .toBitmap(width = 72, height = 72)
                            .asImageBitmap()
                    } catch (_: Exception) {
                        null
                    }
                    Triple(pkg, name, icon)
                }
            }
        } catch (_: Exception) {
            Triple("uid_$uid", "UID $uid", null)
        }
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

    // Queries and sums total network usage bytes for a specific transport path.
    private fun getSumUsageForTransport(manager: NetworkStatsManager, transportType: Int, startTime: Long, endTime: Long): Long {
        var total = 0L
        try {
            val stats = manager.querySummary(transportType, null, startTime, endTime)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                total += bucket.rxBytes + bucket.txBytes
            }
            stats.close()
        } catch (_: Exception) {}
        return total
    }

    private fun getDeviceUsage(manager: NetworkStatsManager, startTime: Long, endTime: Long): LongArray {
        var rxTotal = 0L
        var txTotal = 0L

        fun sumTransportUsage(transportType: Int) {
            try {
                val stats = manager.querySummary(transportType, null, startTime, endTime)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    rxTotal += bucket.rxBytes
                    txTotal += bucket.txBytes
                }
                stats.close()
            } catch (_: Exception) {}
        }

        sumTransportUsage(NetworkCapabilities.TRANSPORT_WIFI)
        sumTransportUsage(NetworkCapabilities.TRANSPORT_CELLULAR)

        return longArrayOf(rxTotal, txTotal)
    }

    private fun formatDataUsage(bytes: Long): String = SizeFormatter.format(bytes)
}
