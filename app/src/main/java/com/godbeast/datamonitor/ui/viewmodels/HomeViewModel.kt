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
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.ChartRange
import com.godbeast.datamonitor.ui.components.ChartType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import com.godbeast.datamonitor.utils.SpeedFormatter

// ViewModel for the Home screen, managing usage stats and chart data.
// The bar chart supports Today / Week / Month / Year / Custom periods.
class HomeViewModel(
    private val applicationContext: Context,
    private val repository: UserPreferencesRepository,
) : ViewModel() {
    var isWidgetsOpen by mutableStateOf(false)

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
    var dailyMobileLimitBytes by mutableLongStateOf(0L)
    var isDataLimitEnabled by mutableStateOf(value = false)
    private var monthlyResetDay = 1

    // --- Bar chart state (bucket based, so any period can be rendered) ---
    var chartLabels by mutableStateOf<List<String>>(emptyList())
    var chartDates by mutableStateOf<List<Calendar>>(emptyList())
    var chartMobileData by mutableStateOf<List<Float>>(emptyList())
    var chartWifiData by mutableStateOf<List<Float>>(emptyList())
    var chartYAxisLabels by mutableStateOf(listOf("2 GB", "1.5 GB", "1 GB", "0.5 GB", "0 GB"))
    var chartHighlightIndex by mutableIntStateOf(-1)
    var chartRangeCaption by mutableStateOf("")

    var chartRange by mutableStateOf(ChartRange.WEEK)
        private set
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
                    ChartRange.WEEK
                }
                val changed = parsed != chartRange ||
                        customStart != chartCustomStartMillis ||
                        customEnd != chartCustomEndMillis
                chartRange = parsed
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
    }

    fun updateChartType(type: ChartType) {
        _selectedChartType.value = type
        viewModelScope.launch {
            repository.saveUsageChartType(type.name)
        }
    }

    /** Changes the period of the bar chart and reloads its buckets. */
    fun setChartRange(range: ChartRange) {
        if (chartRange == range) return
        chartRange = range
        viewModelScope.launch { repository.saveChartRange(range.name) }
        updateTotalUsage()
    }

    /** Applies a user picked date range and switches the chart to the CUSTOM period. */
    fun setChartCustomRange(startMillis: Long, endMillis: Long) {
        val start = minOf(startMillis, endMillis)
        val end = maxOf(startMillis, endMillis)
        chartCustomStartMillis = start
        chartCustomEndMillis = end
        chartRange = ChartRange.CUSTOM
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

            val dataLimitEnabled = repository.dataDailyLimitEnabled.first()
            val dataLimit = repository.dataDailyLimit.first()

            val monthlyBytesArray = getDeviceUsage(networkStatsManager, startTimeMonth, currentTime)
            val monthlyBytes = monthlyBytesArray[0] + monthlyBytesArray[1]

            val mMonthly = getSumUsageForTransport(networkStatsManager, NetworkCapabilities.TRANSPORT_CELLULAR, startTimeMonth, currentTime)
            val wMonthly = getSumUsageForTransport(networkStatsManager, NetworkCapabilities.TRANSPORT_WIFI, startTimeMonth, currentTime)

            val chartData = buildChartData(
                manager = networkStatsManager,
                range = range,
                customStart = customStart,
                customEnd = customEnd,
                resetHour = resetHour,
                resetMinute = resetMinute,
                currentTime = currentTime,
                todayStart = startTimeDay,
                monthStart = startTimeMonth
            )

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
                dailyMobileLimitBytes = dataLimit
                isDataLimitEnabled = dataLimitEnabled

                downloadReceived = formatDataUsage(dailyBytesArray[0])
                uploadSent = formatDataUsage(dailyBytesArray[1])

                chartLabels = chartData.labels
                chartDates = chartData.dates
                chartMobileData = chartData.mobile
                chartWifiData = chartData.wifi
                chartYAxisLabels = chartData.yLabels
                chartHighlightIndex = chartData.highlightIndex
                chartRangeCaption = chartData.caption
            }
        }
    }

    // --- Chart bucket construction ---

    private data class ChartData(
        val labels: List<String>,
        val dates: List<Calendar>,
        val mobile: List<Float>,
        val wifi: List<Float>,
        val yLabels: List<String>,
        val highlightIndex: Int,
        val caption: String
    )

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
        monthStart: Long
    ): ChartData {
        val starts = mutableListOf<Long>()
        var unit = BucketUnit.DAILY
        var customRangeEndMillis: Long? = null

        when (range) {
            ChartRange.TODAY -> {
                unit = BucketUnit.HOURLY
                // Always plot the whole day so the shape of the day is readable;
                // hours that have not happened yet simply stay empty.
                val hourMillis = 60 * 60 * 1000L
                for (hour in 0 until 24) {
                    starts.add(todayStart + hour * hourMillis)
                }
            }

            ChartRange.WEEK -> {
                unit = BucketUnit.DAILY
                for (i in 6 downTo 0) {
                    val day = Calendar.getInstance().apply {
                        timeInMillis = todayStart
                        add(Calendar.DAY_OF_YEAR, -i)
                    }
                    starts.add(day.timeInMillis)
                }
            }

            ChartRange.MONTH -> {
                unit = BucketUnit.DAILY
                var day = Calendar.getInstance().apply { timeInMillis = monthStart }
                while (day.timeInMillis <= currentTime) {
                    starts.add(day.timeInMillis)
                    day = (day.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
                }
            }

            ChartRange.YEAR -> {
                unit = BucketUnit.MONTHLY
                for (i in 11 downTo 0) {
                    val month = Calendar.getInstance().apply {
                        timeInMillis = monthStart
                        add(Calendar.MONTH, -i)
                    }
                    starts.add(month.timeInMillis)
                }
            }

            ChartRange.CUSTOM -> {
                val fallbackStart = todayStart - 29L * 24L * 60L * 60L * 1000L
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
                val dayMillis = 24 * 60 * 60 * 1000L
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

        for (i in 0 until bucketCount) {
            val start = starts[i]
            val nextStart = if (i + 1 < bucketCount) starts[i + 1] else currentTime + 1
            val end = minOf(nextStart - 1, currentTime)
            if (end <= start) continue

            mobileBytes[i] = getSumUsageForTransport(manager, NetworkCapabilities.TRANSPORT_CELLULAR, start, end)
            wifiBytes[i] = getSumUsageForTransport(manager, NetworkCapabilities.TRANSPORT_WIFI, start, end)
        }

        // Pick a round ceiling that fits the busiest bucket of the selected period.
        val maxValue = (0 until bucketCount).maxOfOrNull { maxOf(mobileBytes[it], wifiBytes[it]) } ?: 0L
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

        val yLabels = listOf(
            formatDataUsage(chartCeilingBytes.toLong()),
            formatDataUsage((chartCeilingBytes * 0.75).toLong()),
            formatDataUsage((chartCeilingBytes * 0.5).toLong()),
            formatDataUsage((chartCeilingBytes * 0.25).toLong()),
            formatDataUsage(0L)
        )

        // --- Axis labels & caption ---
        val locale = Locale.getDefault()
        val hourFormat = SimpleDateFormat("h a", locale)
        val weekdayFormat = SimpleDateFormat("EEE", locale)
        val dayNumberFormat = SimpleDateFormat("d", locale)
        val dayMonthFormat = SimpleDateFormat("d MMM", locale)
        val monthFormat = SimpleDateFormat("MMM", locale)
        val monthYearFormat = SimpleDateFormat("MMM yy", locale)
        val monthFullYearFormat = SimpleDateFormat("MMM yyyy", locale)
        val fullFormat = SimpleDateFormat("d MMM yyyy", locale)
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
                ChartRange.WEEK -> if (index == dates.lastIndex) todayLabel else weekdayFormat.format(cal.time)
                ChartRange.MONTH -> dayNumberFormat.format(cal.time)
                ChartRange.YEAR ->
                    if (cal[Calendar.MONTH] == Calendar.JANUARY) monthYearFormat.format(cal.time)
                    else monthFormat.format(cal.time)

                ChartRange.CUSTOM -> when (unit) {
                    BucketUnit.DAILY -> dayNumberFormat.format(cal.time)
                    BucketUnit.WEEKLY -> dayMonthFormat.format(cal.time)
                    BucketUnit.MONTHLY ->
                        if (cal[Calendar.MONTH] == Calendar.JANUARY) monthYearFormat.format(cal.time)
                        else monthFormat.format(cal.time)

                    BucketUnit.HOURLY ->
                        hourFormat.format(cal.time)
                            .replace(" ", "")
                            .removeSuffix("M")
                            .lowercase(locale)
                }
            }
        }

        val firstDate = dates.first().time
        val lastDate = dates.last().time
        val caption = when (range) {
            ChartRange.TODAY -> fullFormat.format(firstDate)
            ChartRange.WEEK, ChartRange.MONTH ->
                "${dayMonthFormat.format(firstDate)} – ${fullFormat.format(lastDate)}"

            ChartRange.YEAR ->
                "${monthFullYearFormat.format(firstDate)} – ${monthFullYearFormat.format(lastDate)}"

            ChartRange.CUSTOM ->
                if (dates.size == 1) fullFormat.format(firstDate)
                else "${fullFormat.format(firstDate)} – ${
                    fullFormat.format(customRangeEndMillis ?: lastDate)
                }"
        }

        val highlightIndex = when {
            range == ChartRange.TODAY -> {
                val hourMillis = 60 * 60 * 1000L
                (((currentTime - todayStart) / hourMillis).toInt()).coerceIn(0, dates.lastIndex)
            }

            range == ChartRange.CUSTOM && dates.last().timeInMillis < todayStart -> -1
            else -> dates.lastIndex
        }

        return ChartData(
            labels = labels,
            dates = dates,
            mobile = mobileList,
            wifi = wifiList,
            yLabels = yLabels,
            highlightIndex = highlightIndex,
            caption = caption
        )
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

    private fun formatDataUsage(bytes: Long): String = SpeedFormatter.formatUsage(bytes)
}
