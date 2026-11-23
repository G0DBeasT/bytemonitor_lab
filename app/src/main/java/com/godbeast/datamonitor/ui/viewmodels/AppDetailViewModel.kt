package com.godbeast.datamonitor.ui.viewmodels

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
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
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.ui.components.ChartRange
import com.godbeast.datamonitor.ui.components.ChartType
import com.godbeast.datamonitor.ui.components.UsageBarBucket
import com.godbeast.datamonitor.utils.SizeFormatter
import com.godbeast.datamonitor.utils.DateFormats
import java.time.LocalDate
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.godbeast.datamonitor.R

private val CHART_MAX_BACK = mapOf(
    ChartRange.TODAY to 1826,
    ChartRange.WEEK to 260,
    ChartRange.MONTH to 60,
    ChartRange.YEAR to 5,
    ChartRange.CUSTOM to 0
)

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
) : ViewModel() {

    private val repository = UserPreferencesRepository(applicationContext)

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
    var chartSubtitle by mutableStateOf("")

    /** Dual-colored interactive scrub buckets for the GlassWire-style bar chart. */
    var chartBuckets by mutableStateOf<List<UsageBarBucket>>(emptyList())
        private set

    /** Active selected bucket time/date label when a bar is focused. */
    var selectedBucketLabel by mutableStateOf("")
        private set

    // 1. Pre-seed summary counters immediately from the tapped AppUsageInfo row
    //    so the 5 stat cells + semi-gauge are populated on Frame 1 (zero blank state).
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

    private var resetHour = 0
    private var resetMinute = 0
    private var uids: Set<Int> = emptySet()
    private var uidsResolved = false
    private var currentChartData: AppChartData? = null
    private var loadJob: Job? = null

    init {
        // 2. Pre-build empty chart axis skeleton synchronously (< 0.5ms in-memory Calendar math)
        //    so the chart grid, title, subtitle, and 24/30 pill tracks appear on Frame 1.
        seedInitialChartSkeleton()

        // 3. Resolve UIDs and query DB + single-pass OS stats on Dispatchers.IO
        loadData()
    }

    fun isDailyEnabled(): Boolean {
        val fiveYearsAgoMillis = System.currentTimeMillis() - 5L * 365L * 24L * 60L * 60L * 1000L
        val currentStart = currentChartData?.windowStart ?: System.currentTimeMillis()
        return currentStart >= fiveYearsAgoMillis
    }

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
        currentChartData?.let { updateChartBuckets(it) }
        applyChartTotals()
    }

    fun shiftChartPeriod(delta: Int) {
        chartPeriodOffset += delta
        chartSelectedIndex = -1
        chartAnimationEpoch++
        seedInitialChartSkeleton()
        loadData()
    }

    fun canGoBack(): Boolean = -chartPeriodOffset < (CHART_MAX_BACK[chartRange] ?: 60)

    fun canGoForward(): Boolean = chartPeriodOffset < 0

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

        selectedBucketLabel = if (index >= 0) {
            if (_chartRange == ChartRange.TODAY) {
                data.labels.getOrNull(index) ?: ""
            } else {
                data.dates.getOrNull(index)?.let { DateFormats.format(DateFormats.DAY_MONTH, it) } ?: ""
            }
        } else {
            ""
        }
    }

    private fun updateChartBuckets(chartData: AppChartData) {
        val metric = _selectedChartType.value
        chartBuckets = chartData.labels.indices.map { i ->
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

    fun loadData() {
        loadJob?.cancel()
        isChartLoading = true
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

            val manager = applicationContext.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val chartData = buildChartData(
                manager = manager,
                range = chartRange,
                customStart = chartCustomStartMillis,
                customEnd = chartCustomEndMillis,
                resetHour = resetHour,
                resetMinute = resetMinute,
                currentTime = currentTime,
                todayStart = todayStart,
                monthStart = monthStart,
                periodOffset = chartPeriodOffset
            )

            currentChartData = chartData

            withContext(Dispatchers.Main) {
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

                updateChartBuckets(chartData)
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

        val skeleton = buildSkeleton(
            range = _chartRange,
            customStart = chartCustomStartMillis,
            customEnd = chartCustomEndMillis,
            resetHour = resetHour,
            resetMinute = resetMinute,
            currentTime = currentTime,
            todayStart = todayStart,
            monthStart = monthStart,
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

        val kilobyte = 1024L
        val megabyte = 1024L * kilobyte
        val gigabyte = 1024L * megabyte
        val possibleCeilings = listOf(
            100 * kilobyte, 250 * kilobyte, 500 * kilobyte,
            1 * megabyte, 2 * megabyte, 5 * megabyte, 10 * megabyte, 25 * megabyte, 50 * megabyte,
            100 * megabyte, 250 * megabyte, 500 * megabyte, 750 * megabyte,
            1 * gigabyte, 2 * gigabyte, 4 * gigabyte, 8 * gigabyte, 16 * gigabyte, 32 * gigabyte
        )
        val rawCeiling = appUsage.totalUsage.coerceAtLeast(100 * kilobyte)
        val chartCeilingBytes = possibleCeilings.firstOrNull { it >= rawCeiling }?.toDouble()
            ?: (rawCeiling * 1.2)
        val maxLabel = SizeFormatter.format(chartCeilingBytes.toLong())
        chartMaxLabel = maxLabel
        chartYAxisLabels = listOf(
            maxLabel,
            SizeFormatter.format((chartCeilingBytes * 0.75).toLong()),
            SizeFormatter.format((chartCeilingBytes * 0.50).toLong()),
            SizeFormatter.format((chartCeilingBytes * 0.25).toLong()),
            "0 B"
        )
    }

    private data class AppChartSkeleton(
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
        val customRangeEndMillis: Long?
    )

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
    ): AppChartSkeleton {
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
            ChartRange.WEEK, ChartRange.MONTH -> "${DateFormats.format(DateFormats.DAY_MONTH, firstDate)} – ${DateFormats.format(DateFormats.FULL, lastDate)}"
            ChartRange.YEAR -> if (dates.size < 12) {
                "${DateFormats.format(DateFormats.MONTH, firstDate)} – ${DateFormats.format(DateFormats.MONTH, lastDate)} ${DateFormats.format(DateFormats.YEAR, firstDate)}"
            } else {
                "${DateFormats.format(DateFormats.MONTH_FULL_YEAR, firstDate)} – ${DateFormats.format(DateFormats.MONTH_FULL_YEAR, lastDate)}"
            }

            ChartRange.CUSTOM -> "${DateFormats.format(DateFormats.FULL, firstDate)} – ${
                DateFormats.format(DateFormats.FULL, customRangeEndMillis ?: lastDate)
            }"
        }

        return AppChartSkeleton(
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
            customRangeEndMillis = customRangeEndMillis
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
    ): AppChartData {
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
        val dayMillis = 24L * 60L * 60L * 1000L
        val hourMillis = 60L * 60L * 1000L

        val bucketCount = starts.size
        val mobileBytes = LongArray(bucketCount)
        val wifiBytes = LongArray(bucketCount)
        val downBytes = LongArray(bucketCount)
        val upBytes = LongArray(bucketCount)

        val db = UsageHistoryDb.get(applicationContext)

        // Query per-bucket traffic for the app's UIDs
        if (unit == BucketUnit.HOURLY) {
            val epochDay = UsageArchive.usageDayOf(starts[0], resetHour, resetMinute).toEpochDay()
            val hourRows = db.readAppHoursForUids(epochDay, uids)
            val hourlyMap = HashMap<Int, LongArray>()
            hourRows.forEach { row ->
                val decoded = HourBlob.decode(row.hours)
                decoded.forEach { (h, v) ->
                    val acc = hourlyMap.getOrPut(h) { LongArray(4) }
                    for (k in 0..3) acc[k] += v[k]
                }
            }
            for (h in 0 until bucketCount) {
                val v = hourlyMap[h]
                if (v != null) {
                    mobileBytes[h] = v[0] + v[1]
                    wifiBytes[h] = v[2] + v[3]
                    downBytes[h] = v[0] + v[2]
                    upBytes[h] = v[1] + v[3]
                }
                // Live current hour tail
                val start = starts[h]
                val end = minOf(start + hourMillis - 1, currentTime)
                if (currentTime in start..end) {
                    val live = queryAppLiveSplit(manager, start, end, uids)
                    if (live[0] + live[1] + live[2] + live[3] > 0L) {
                        mobileBytes[h] = maxOf(mobileBytes[h], live[0] + live[1])
                        wifiBytes[h] = maxOf(wifiBytes[h], live[2] + live[3])
                        downBytes[h] = maxOf(downBytes[h], live[0] + live[2])
                        upBytes[h] = maxOf(upBytes[h], live[1] + live[3])
                    }
                }
            }
        } else if (unit == BucketUnit.DAILY) {
            val startDay = UsageArchive.usageDayOf(starts.first(), resetHour, resetMinute).toEpochDay()
            val endDay = UsageArchive.usageDayOf(starts.last(), resetHour, resetMinute).toEpochDay()
            val dayRows = db.readAppDaysForUids(startDay, endDay, uids)
            val dayMap = HashMap<Long, LongArray>()
            dayRows.forEach { row ->
                val acc = dayMap.getOrPut(row.day) { LongArray(4) }
                acc[0] += row.cellularRx
                acc[1] += row.cellularTx
                acc[2] += row.wifiRx
                acc[3] += row.wifiTx
            }
            // For any days in the range that weren't in tier_day, read from tier_hour!
            for (d in startDay..endDay) {
                if (!dayMap.containsKey(d)) {
                    val hourRows = db.readAppHoursForUids(d, uids)
                    if (hourRows.isNotEmpty()) {
                        val acc = dayMap.getOrPut(d) { LongArray(4) }
                        hourRows.forEach { row ->
                            for (v in HourBlob.decode(row.hours).values) {
                                acc[0] += v[0]
                                acc[1] += v[1]
                                acc[2] += v[2]
                                acc[3] += v[3]
                            }
                        }
                    }
                }
            }
            val todayEpoch = UsageArchive.usageDayOf(currentTime, resetHour, resetMinute).toEpochDay()
            for (i in 0 until bucketCount) {
                val bDay = UsageArchive.usageDayOf(starts[i], resetHour, resetMinute).toEpochDay()
                val v = dayMap[bDay]
                if (v != null) {
                    mobileBytes[i] = v[0] + v[1]
                    wifiBytes[i] = v[2] + v[3]
                    downBytes[i] = v[0] + v[2]
                    upBytes[i] = v[1] + v[3]
                }
                if (bDay == todayEpoch) {
                    val start = starts[i]
                    val end = minOf(start + dayMillis - 1, currentTime)
                    val live = queryAppLiveSplit(manager, start, end, uids)
                    mobileBytes[i] = maxOf(mobileBytes[i], live[0] + live[1])
                    wifiBytes[i] = maxOf(wifiBytes[i], live[2] + live[3])
                    downBytes[i] = maxOf(downBytes[i], live[0] + live[2])
                    upBytes[i] = maxOf(upBytes[i], live[1] + live[3])
                }
            }
        } else {
            // Weekly / Monthly buckets
            for (i in 0 until bucketCount) {
                val start = starts[i]
                val nextStart = if (i + 1 < bucketCount) starts[i + 1] else windowEnd + 1
                val end = minOf(nextStart - 1, currentTime)
                if (end <= start) continue

                val startDay = UsageArchive.usageDayOf(start, resetHour, resetMinute).toEpochDay()
                val endDay = UsageArchive.usageDayOf(end, resetHour, resetMinute).toEpochDay()
                val dayRows = db.readAppDaysForUids(startDay, endDay, uids)
                var cRx = 0L; var cTx = 0L; var wRx = 0L; var wTx = 0L
                dayRows.forEach { row ->
                    cRx += row.cellularRx; cTx += row.cellularTx
                    wRx += row.wifiRx; wTx += row.wifiTx
                }
                if (end >= currentTime) {
                    val live = queryAppLiveSplit(manager, start, end, uids)
                    cRx = maxOf(cRx, live[0]); cTx = maxOf(cTx, live[1])
                    wRx = maxOf(wRx, live[2]); wTx = maxOf(wTx, live[3])
                }
                mobileBytes[i] = cRx + cTx
                wifiBytes[i] = wRx + wTx
                downBytes[i] = cRx + wRx
                upBytes[i] = cTx + wTx
            }
        }

        // Query OS stats directly for the window to fill in any gaps (authoritative OS data)
        if (uids.isNotEmpty() && (!appUsage.isSystemGroup || mobileBytes.sum() + wifiBytes.sum() == 0L)) {
            val windowBuckets = queryAppWindowBuckets(manager, skeleton.starts, skeleton.windowStart, skeleton.windowEnd, uids)
            for (i in 0 until bucketCount) {
                val live = windowBuckets[i]
                mobileBytes[i] = maxOf(mobileBytes[i], live[0] + live[1])
                wifiBytes[i] = maxOf(wifiBytes[i], live[2] + live[3])
                downBytes[i] = maxOf(downBytes[i], live[0] + live[2])
                upBytes[i] = maxOf(upBytes[i], live[1] + live[3])
            }
        }

        val maxValue = (0 until bucketCount).maxOfOrNull { mobileBytes[it] + wifiBytes[it] } ?: 0L
        val kilobyte = 1024L
        val megabyte = 1024L * kilobyte
        val gigabyte = 1024L * megabyte

        val possibleCeilings = listOf(
            100 * kilobyte, 250 * kilobyte, 500 * kilobyte,
            1 * megabyte, 2 * megabyte, 5 * megabyte, 10 * megabyte, 25 * megabyte, 50 * megabyte,
            100 * megabyte, 250 * megabyte, 500 * megabyte, 750 * megabyte,
            1 * gigabyte, 2 * gigabyte, 4 * gigabyte, 8 * gigabyte, 16 * gigabyte, 32 * gigabyte
        )
        val rawCeiling = maxValue.coerceAtLeast(100 * kilobyte)
        val chartCeilingBytes = possibleCeilings.firstOrNull { it >= rawCeiling }?.toDouble()
            ?: (rawCeiling * 1.2)

        val mobileList = mobileBytes.map {
            (it.toDouble() / chartCeilingBytes).toFloat().coerceIn(0f, 1f)
        }
        val wifiList = wifiBytes.map {
            (it.toDouble() / chartCeilingBytes).toFloat().coerceIn(0f, 1f)
        }

        val maxLabel = SizeFormatter.format(chartCeilingBytes.toLong())
        val yLabels = listOf(
            maxLabel,
            SizeFormatter.format((chartCeilingBytes * 0.75).toLong()),
            SizeFormatter.format((chartCeilingBytes * 0.50).toLong()),
            SizeFormatter.format((chartCeilingBytes * 0.25).toLong()),
            "0 B"
        )

        return AppChartData(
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
            starts = skeleton.starts,
            windowStart = skeleton.windowStart,
            windowEnd = skeleton.windowEnd,
            unit = skeleton.unit,
            mobileBytes = mobileBytes,
            wifiBytes = wifiBytes,
            downBytes = downBytes,
            upBytes = upBytes
        )
    }

    /**
     * Queries NetworkStatsManager ONCE per transport across [windowStart, windowEnd]
     * instead of 24-31 times per bucket, cutting 48+ Binder IPC calls down to 2.
     */
    private fun queryAppWindowBuckets(
        manager: NetworkStatsManager,
        starts: List<Long>,
        windowStart: Long,
        windowEnd: Long,
        uids: Set<Int>
    ): Array<LongArray> {
        val bucketCount = starts.size
        // result[i] = [cellRx, cellTx, wifiRx, wifiTx] for bucket i
        val result = Array(bucketCount) { LongArray(4) }
        if (windowEnd <= windowStart || uids.isEmpty() || bucketCount == 0) return result

        fun collectTransport(transport: Int, slotOffset: Int) {
            for (uid in uids) {
                var stats: NetworkStats? = null
                try {
                    stats = manager.queryDetailsForUid(transport, null, windowStart, windowEnd, uid)
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        val bStart = bucket.startTimeStamp
                        val bEnd = bucket.endTimeStamp
                        if (bEnd <= windowStart || bStart >= windowEnd) continue

                        // Attribute bucket bytes across overlapping chart buckets
                        val span = (bEnd - bStart).coerceAtLeast(1L).toDouble()
                        for (i in 0 until bucketCount) {
                            val slotStart = starts[i]
                            val slotEnd = if (i + 1 < bucketCount) starts[i + 1] else windowEnd + 1
                            val overlap = minOf(bEnd, slotEnd) - maxOf(bStart, slotStart)
                            if (overlap > 0L) {
                                val ratio = if (bStart >= slotStart && bEnd <= slotEnd) 1.0 else overlap / span
                                result[i][slotOffset] += (bucket.rxBytes * ratio).toLong()
                                result[i][slotOffset + 1] += (bucket.txBytes * ratio).toLong()
                            }
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try { stats?.close() } catch (_: Exception) {}
                }
            }
        }

        collectTransport(NetworkCapabilities.TRANSPORT_CELLULAR, 0)
        collectTransport(NetworkCapabilities.TRANSPORT_WIFI, 2)
        return result
    }

    private fun queryAppLiveSplit(
        manager: NetworkStatsManager,
        start: Long,
        end: Long,
        uids: Set<Int>
    ): LongArray {
        val res = LongArray(4) // cellRx, cellTx, wifiRx, wifiTx
        if (end <= start || uids.isEmpty()) return res

        fun query(transport: Int, slot: Int) {
            uids.forEach { uid ->
                var stats: NetworkStats? = null
                try {
                    stats = manager.queryDetailsForUid(transport, null, start, end, uid)
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        res[slot * 2] += bucket.rxBytes
                        res[slot * 2 + 1] += bucket.txBytes
                    }
                } catch (_: Exception) {
                } finally {
                    try { stats?.close() } catch (_: Exception) {}
                }
            }
        }

        query(NetworkCapabilities.TRANSPORT_CELLULAR, 0)
        query(NetworkCapabilities.TRANSPORT_WIFI, 1)
        return res
    }

    private enum class BucketUnit { HOURLY, DAILY, WEEKLY, MONTHLY }

    private data class AppChartTotals(
        val down: Long,
        val up: Long,
        val wifi: Long,
        val mobile: Long,
        val total: Long
    )

    private data class AppChartData(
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
        fun totalsFor(index: Int, metric: ChartType): AppChartTotals {
            var down = 0L; var up = 0L; var wifi = 0L; var mobile = 0L
            val indices = if (index in starts.indices) index..index else starts.indices
            for (i in indices) {
                down += downBytes[i]
                up += upBytes[i]
                wifi += wifiBytes[i]
                mobile += mobileBytes[i]
            }
            val directionRatio = if (down + up > 0) down.toDouble() / (down + up) else 1.0
            return when (metric) {
                ChartType.COMBINED -> AppChartTotals(down, up, wifi, mobile, down + up)
                ChartType.WIFI -> AppChartTotals(
                    down = (wifi * directionRatio).toLong(),
                    up = wifi - (wifi * directionRatio).toLong(),
                    wifi = wifi,
                    mobile = 0L,
                    total = wifi
                )
                ChartType.MOBILE -> AppChartTotals(
                    down = (mobile * directionRatio).toLong(),
                    up = mobile - (mobile * directionRatio).toLong(),
                    wifi = 0L,
                    mobile = mobile,
                    total = mobile
                )
            }
        }
    }

    companion object {
        private val appUidsCache = java.util.concurrent.ConcurrentHashMap<String, Set<Int>>()

        fun clearUidsCache() {
            appUidsCache.clear()
        }

        fun resolveUidsForApp(context: Context, appUsage: AppUsageInfo): Set<Int> {
            val pkg = appUsage.packageName
            val cacheKey = if (appUsage.isSystemGroup) "system_group" else pkg
            appUidsCache[cacheKey]?.let { return it }

            val uids = mutableSetOf<Int>()

            when (pkg) {
                "tethering" -> uids.add(NetworkStats.Bucket.UID_TETHERING)
                "removed_apps" -> uids.add(NetworkStats.Bucket.UID_REMOVED)
                "root_0" -> uids.add(0)
                "android.system" -> uids.add(1000)
                "android.dns" -> { uids.add(1051); uids.add(1052) }
                "android.mdns" -> uids.add(1020)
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
                val pm = context.packageManager
                val uid = pm.getPackageUid(pkg, 0)
                uids.add(uid)
            } catch (_: Exception) {}

            try {
                val known = UsageHistoryDb.get(context).knownApps()
                if (appUsage.isSystemGroup) {
                    known.forEach { (uid, _) ->
                        if (uid < 10000) uids.add(uid)
                    }
                }
                known.forEach { (uid, remembered) ->
                    if (remembered.packageName == pkg) {
                        uids.add(uid)
                    }
                }
            } catch (_: Exception) {}

            appUidsCache[cacheKey] = uids
            return uids
        }
    }
}
