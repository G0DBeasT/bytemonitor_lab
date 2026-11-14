package com.godbeast.datamonitor.ui.viewmodels

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.AppUsageResolver
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import kotlin.time.Duration.Companion.milliseconds
import java.util.Calendar
import java.util.Locale

data class AppUsageInfo(
    val packageName: String,
    val appName: String,
    val iconBitmap: ImageBitmap?,
    val totalUsage: Long,
    val downUsage: Long,
    val upUsage: Long,
    val wifiUsage: Long,
    val cellUsage: Long,
    val wifiDown: Long,
    val wifiUp: Long,
    val cellDown: Long,
    val cellUp: Long,
    val isSystemGroup: Boolean = false,
)

// ViewModel that processes and caches per-app traffic data and structures app categories.
class AppUsageViewModel(
    private val repository: UserPreferencesRepository,
    private val applicationContext: Context,
) : ViewModel() {

    private val _appUsageList = MutableStateFlow<List<AppUsageInfo>>(emptyList())
    private var monthlyResetDay = 1

    private val _systemAppUsageList = MutableStateFlow<List<AppUsageInfo>>(emptyList())

    val timeFilter: StateFlow<String> = repository.usageTimeFilter
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "day")

    val networkFilter: StateFlow<String> = repository.usageNetworkFilter
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "all")

    // Cadence (seconds) of the foreground live refresh; 0 disables it.
    val liveRefreshSeconds: StateFlow<Int> = repository.liveRefreshSeconds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 3)

    val filteredAppUsageList: StateFlow<List<AppUsageInfo>> = combine(
        _appUsageList,
        networkFilter,
    ) { list, filter ->
        filterAndSort(list, filter)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredSystemAppUsageList: StateFlow<List<AppUsageInfo>> = combine(
        _systemAppUsageList,
        networkFilter,
    ) { list, filter ->
        filterAndSort(list, filter)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Sorts the app list based on selected network transport filter and total usage.
    private fun filterAndSort(list: List<AppUsageInfo>, filter: String): List<AppUsageInfo> {
        return list.asSequence().filter { app ->
            when (filter) {
                "mobile" -> app.cellUsage > 0
                "wifi" -> app.wifiUsage > 0
                else -> true
            }
        }.sortedByDescending { app ->
            when (filter) {
                "mobile" -> app.cellUsage
                "wifi" -> app.wifiUsage
                else -> app.totalUsage
            }
        }.toList()
    }

    var globalWifiDown by mutableLongStateOf(0L)
    var globalWifiUp by mutableLongStateOf(0L)
    var globalCellDown by mutableLongStateOf(0L)
    var globalCellUp by mutableLongStateOf(0L)

    var isLoading by mutableStateOf(false)
    var isRefreshing by mutableStateOf(false)
    var selectedDateString by mutableStateOf("")
    var currentViewDate: Calendar by mutableStateOf(Calendar.getInstance())

    /** Daily granularity is disabled when the selected view range starts >5 years ago. */
    fun isDailyEnabled(): Boolean {
        val fiveYearsAgoMillis = System.currentTimeMillis() - 5L * 365L * 24L * 60L * 60L * 1000L
        return currentViewDate.timeInMillis >= fiveYearsAgoMillis
    }

    var isViewingSystemApps by mutableStateOf(false)

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            combine(
                repository.resetTimeHour,
                repository.resetTimeMinute,
                repository.usageTimeFilter,
                repository.monthlyResetDay
            ) { h, m, f, r -> Triple(h, m, f) to r }.collect { (triple, resetDay) ->
                val (resetHour, resetMinute, savedTime) = triple
                monthlyResetDay = resetDay
                val start: Long
                val end: Long
                val now = System.currentTimeMillis()

                when (savedTime) {
                    "month" -> {
                        val cal = Calendar.getInstance()
                        val clampedDay = monthlyResetDay.coerceAtMost(cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                        cal.set(Calendar.DAY_OF_MONTH, clampedDay)
                        cal.set(Calendar.HOUR_OF_DAY, resetHour)
                        cal.set(Calendar.MINUTE, resetMinute)
                        cal.set(Calendar.SECOND, 0)
                        cal.set(Calendar.MILLISECOND, 0)
                        
                        if (now < cal.timeInMillis) {
                            cal.add(Calendar.MONTH, -1)
                            val prevMaxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            cal.set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(prevMaxDay))
                        }
                        
                        start = cal.timeInMillis
                        end = now
                        currentViewDate = (cal.clone() as Calendar)
                        selectedDateString = ""
                    }
                    "custom" -> {
                        start = repository.usageCustomStart.first() ?: (now - 86400000L)
                        val rawEnd = repository.usageCustomEnd.first() ?: now
                        
                        val endCal = Calendar.getInstance().apply { timeInMillis = rawEnd }
                        endCal.set(Calendar.HOUR_OF_DAY, 23)
                        endCal.set(Calendar.MINUTE, 59)
                        endCal.set(Calendar.SECOND, 59)
                        endCal.set(Calendar.MILLISECOND, 999)
                        end = if (endCal.timeInMillis > now) now else endCal.timeInMillis
                        
                        selectedDateString = formatRange(start, rawEnd)
                    }
                    else -> {
                        val cal = Calendar.getInstance()
                        cal.set(Calendar.HOUR_OF_DAY, resetHour)
                        cal.set(Calendar.MINUTE, resetMinute)
                        cal.set(Calendar.SECOND, 0)
                        cal.set(Calendar.MILLISECOND, 0)
                        
                        if (now < cal.timeInMillis) {
                            cal.add(Calendar.DAY_OF_YEAR, -1)
                        }
                        
                        start = cal.timeInMillis
                        end = now
                        currentViewDate = (cal.clone() as Calendar)
                        selectedDateString = ""
                    }
                }
                loadDataInternal(start, end)
            }
        }
    }

    private fun loadDataInternal(start: Long, end: Long) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            isLoading = true
            _appUsageList.value = getAppUsageList(start, end)
            isLoading = false
        }
    }

    fun setTimeFilter(filter: String) {
        viewModelScope.launch {
            repository.saveUsageTimeFilter(filter)
        }
    }

    fun setNetworkFilter(filter: String) {
        viewModelScope.launch {
            repository.saveUsageNetworkFilter(filter)
        }
    }

    fun setSystemAppUsageList(list: List<AppUsageInfo>) {
        _systemAppUsageList.value = list
    }

    // Periodic foreground refresh. Only re-queries when the displayed window is
    // live (today / current month / a custom range ending today); past windows are
    // static and skipped. Never shows a spinner.
    fun refreshLive() {
        if (loadJob?.isActive == true) return
        refreshData(isManual = false, isLiveTick = true)
    }

    fun refreshData(isManual: Boolean = true, isLiveTick: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (isManual) isRefreshing = true
            else if (!isLiveTick && _appUsageList.value.isEmpty()) isLoading = true
            
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            
            val filter = repository.usageTimeFilter.first()
            val now = System.currentTimeMillis()
            val start: Long
            val end: Long

            when (filter) {
                "month" -> {
                    val cal = (currentViewDate.clone() as Calendar)
                    val clampedDay = monthlyResetDay.coerceAtMost(cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                    cal.set(Calendar.DAY_OF_MONTH, clampedDay)
                    cal.set(Calendar.HOUR_OF_DAY, resetHour)
                    cal.set(Calendar.MINUTE, resetMinute)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    
                    if (now < cal.timeInMillis) {
                        cal.add(Calendar.MONTH, -1)
                        val prevMaxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                        cal.set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(prevMaxDay))
                    }
                    start = cal.timeInMillis
                    
                    cal.add(Calendar.MONTH, 1)
                    val nextMaxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                    cal.set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(nextMaxDay))
                    cal.set(Calendar.MILLISECOND, -1) // End of month
                    end = if (cal.timeInMillis > now) now else cal.timeInMillis
                }
                "custom" -> {
                    start = repository.usageCustomStart.first() ?: (now - 86400000L)
                    val rawEnd = repository.usageCustomEnd.first() ?: now
                    
                    // Inclusive end of day for custom range
                    val endCal = Calendar.getInstance().apply { timeInMillis = rawEnd }
                    endCal.set(Calendar.HOUR_OF_DAY, 23)
                    endCal.set(Calendar.MINUTE, 59)
                    endCal.set(Calendar.SECOND, 59)
                    endCal.set(Calendar.MILLISECOND, 999)
                    end = if (endCal.timeInMillis > now) now else endCal.timeInMillis
                }
                else -> {
                    val cal = (currentViewDate.clone() as Calendar)
                    cal.set(Calendar.HOUR_OF_DAY, resetHour)
                    cal.set(Calendar.MINUTE, resetMinute)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    start = cal.timeInMillis
                    
                    val endCal = (cal.clone() as Calendar)
                    endCal.add(Calendar.DAY_OF_YEAR, 1)
                    endCal.set(Calendar.MILLISECOND, -1) // End of day
                    end = if (endCal.timeInMillis > now) now else endCal.timeInMillis
                }
            }
            // A window that ends before "now" is historical and never changes, so a
            // live tick skips the re-query entirely (no spinner, no binder calls).
            if (isLiveTick && end < now) {
                return@launch
            }
            _appUsageList.value = getAppUsageList(start, end)
            if (isManual) {
                delay(500.milliseconds)
                isRefreshing = false
            } else {
                isLoading = false
            }
        }
    }

    private fun loadAppUsageForDateInternal(millis: Long) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            isLoading = true
            val now = System.currentTimeMillis()
            
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            
            val cal = Calendar.getInstance()
            cal.timeInMillis = millis
            cal.set(Calendar.HOUR_OF_DAY, resetHour)
            cal.set(Calendar.MINUTE, resetMinute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            currentViewDate = (cal.clone() as Calendar)

            val todayStart = Calendar.getInstance()
            todayStart.set(Calendar.HOUR_OF_DAY, resetHour)
            todayStart.set(Calendar.MINUTE, resetMinute)
            todayStart.set(Calendar.SECOND, 0)
            todayStart.set(Calendar.MILLISECOND, 0)
            if (now < todayStart.timeInMillis) {
                todayStart.add(Calendar.DAY_OF_YEAR, -1)
            }

            selectedDateString = if (
                cal[Calendar.YEAR] == todayStart[Calendar.YEAR] &&
                cal[Calendar.DAY_OF_YEAR] == todayStart[Calendar.DAY_OF_YEAR]
            ) {
                ""
            } else {
                SimpleDateFormat("MMM d, yyyy", Locale.ENGLISH).format(cal.time)
            }

            val start = cal.timeInMillis
            val endCal = (cal.clone() as Calendar)
            endCal.add(Calendar.DAY_OF_YEAR, 1)
            endCal.set(Calendar.MILLISECOND, -1)
            val end = if (endCal.timeInMillis > now) now else endCal.timeInMillis

            _appUsageList.value = getAppUsageList(start, end)
            isLoading = false
        }
    }

    private fun updateCustomRangeFilterInternal(startMillis: Long, endMillis: Long) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            isLoading = true
            val now = System.currentTimeMillis()
            
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            
            repository.saveUsageCustomRange(startMillis, endMillis)
            selectedDateString = formatRange(startMillis, endMillis)
            
            val startCal = Calendar.getInstance().apply { timeInMillis = startMillis }
            startCal.set(Calendar.HOUR_OF_DAY, resetHour)
            startCal.set(Calendar.MINUTE, resetMinute)
            startCal.set(Calendar.SECOND, 0)
            startCal.set(Calendar.MILLISECOND, 0)
            
            val endCal = Calendar.getInstance().apply { timeInMillis = endMillis }
            endCal.set(Calendar.HOUR_OF_DAY, resetHour)
            endCal.set(Calendar.MINUTE, resetMinute)
            endCal.set(Calendar.SECOND, 0)
            endCal.set(Calendar.MILLISECOND, 0)
            endCal.add(Calendar.DAY_OF_YEAR, 1)
            endCal.add(Calendar.MILLISECOND, -1)
            
            val finalEnd = if (endCal.timeInMillis > now) now else endCal.timeInMillis
            
            _appUsageList.value = getAppUsageList(startCal.timeInMillis, finalEnd)
            isLoading = false
        }
    }

    fun updateToThisMonth() {
        viewModelScope.launch {
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            val now = System.currentTimeMillis()

            val cal = Calendar.getInstance()
            val clampedDay = monthlyResetDay.coerceAtMost(cal.getActualMaximum(Calendar.DAY_OF_MONTH))
            cal.set(Calendar.DAY_OF_MONTH, clampedDay)
            cal.set(Calendar.HOUR_OF_DAY, resetHour)
            cal.set(Calendar.MINUTE, resetMinute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            
            if (now < cal.timeInMillis) {
                cal.add(Calendar.MONTH, -1)
                val prevMaxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                cal.set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(prevMaxDay))
            }
            
            currentViewDate = cal
            selectedDateString = ""
            
            repository.saveUsageTimeFilter("month")
            refreshData(isManual = false)
        }
    }

    fun updateMonthFilter(year: Int, month: Int) {
        viewModelScope.launch {
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            val now = System.currentTimeMillis()

            val cal = Calendar.getInstance()
            cal.set(year, month, 1)
            val clampedDay = monthlyResetDay.coerceAtMost(cal.getActualMaximum(Calendar.DAY_OF_MONTH))
            cal.set(Calendar.DAY_OF_MONTH, clampedDay)
            cal.set(Calendar.HOUR_OF_DAY, resetHour)
            cal.set(Calendar.MINUTE, resetMinute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            currentViewDate = (cal.clone() as Calendar)

            val thisMonthStart = Calendar.getInstance()
            val clampedDayThis = monthlyResetDay.coerceAtMost(thisMonthStart.getActualMaximum(Calendar.DAY_OF_MONTH))
            thisMonthStart.set(Calendar.DAY_OF_MONTH, clampedDayThis)
            thisMonthStart.set(Calendar.HOUR_OF_DAY, resetHour)
            thisMonthStart.set(Calendar.MINUTE, resetMinute)
            thisMonthStart.set(Calendar.SECOND, 0)
            thisMonthStart.set(Calendar.MILLISECOND, 0)
            if (now < thisMonthStart.timeInMillis) {
                thisMonthStart.add(Calendar.MONTH, -1)
                val prevMaxDay = thisMonthStart.getActualMaximum(Calendar.DAY_OF_MONTH)
                thisMonthStart.set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(prevMaxDay))
            }

            selectedDateString = if (
                cal[Calendar.YEAR] == thisMonthStart[Calendar.YEAR] && 
                cal[Calendar.MONTH] == thisMonthStart[Calendar.MONTH]
            ) {
                ""
            } else {
                SimpleDateFormat("MMMM yyyy", Locale.ENGLISH).format(cal.time)
            }

            repository.saveUsageTimeFilter("month")
            refreshData(isManual = false)
        }
    }

    fun updateCustomRangeFilter(start: Long, end: Long) {
        viewModelScope.launch {
            repository.saveUsageTimeFilter("custom")
            updateCustomRangeFilterInternal(start, end)
        }
    }

    fun loadAppUsageForDate(millis: Long) {
        viewModelScope.launch {
            repository.saveUsageTimeFilter("day")
            loadAppUsageForDateInternal(millis)
        }
    }

    private fun formatRange(start: Long, end: Long): String {
        val sdf = SimpleDateFormat("MMM d", Locale.ENGLISH)
        return "${sdf.format(start)} - ${sdf.format(end)}"
    }

    fun moveDate(backwards: Boolean) {
        val filter = timeFilter.value
        val amount = if (backwards) -1 else 1
        if (filter == "month") {
            currentViewDate.add(Calendar.MONTH, amount)
            updateMonthFilter(currentViewDate[Calendar.YEAR], currentViewDate[Calendar.MONTH])
        } else {
            currentViewDate.add(Calendar.DAY_OF_YEAR, amount)
            loadAppUsageForDate(currentViewDate.timeInMillis)
        }
    }

    private suspend fun getAppUsageList(startTime: Long, endTime: Long): List<AppUsageInfo> = withContext(Dispatchers.IO) {
        val resetHour = repository.resetTimeHour.first()
        val resetMinute = repository.resetTimeMinute.first()
        // UsageArchive.appSlicesForWindow queries historical archives merged with live stats.
        val result = AppUsageResolver.resolveAppUsageList(
            context = applicationContext,
            startTime = startTime,
            endTime = endTime,
            resetHour = resetHour,
            resetMinute = resetMinute
        )

        withContext(Dispatchers.Main) {
            _systemAppUsageList.value = result.systemList
            globalWifiDown = result.wifiDown
            globalWifiUp = result.wifiUp
            globalCellDown = result.cellDown
            globalCellUp = result.cellUp
        }

        return@withContext result.userList
    }
}
