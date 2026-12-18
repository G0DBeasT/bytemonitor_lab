package com.godbeast.datamonitor.ui.viewmodels

import android.content.Context
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.AppUsageResolver
import com.godbeast.datamonitor.domain.chart.ChartType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Calendar

/** Compute rankings once per resolved list so switching network tabs stays synchronous. */
internal class UsageRanking(private val apps: List<AppUsageInfo>) {
    private val wifi = filterAndSort(apps, "wifi")
    private val mobile = filterAndSort(apps, "mobile")

    fun forType(type: ChartType) = when (type) {
        ChartType.WIFI -> wifi
        ChartType.MOBILE -> mobile
        ChartType.COMBINED -> apps // Resolver already orders positive totals.
    }
}

// Sorts the app list based on selected network transport filter and total usage.
internal fun filterAndSort(list: List<AppUsageInfo>, filter: String): List<AppUsageInfo> {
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

internal class AppUsageLoader(
    private val repository: UserPreferencesRepository,
    private val applicationContext: Context,
) {
    suspend fun loadCurrent(currentViewDate: Calendar, monthlyResetDay: Int) =
        withContext(Dispatchers.IO) {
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
            load(start, end)
        }

    suspend fun load(startTime: Long, endTime: Long) = AppUsageResolver.resolveAppUsageList(
        context = applicationContext,
        startTime = startTime,
        endTime = endTime,
        resetHour = repository.resetTimeHour.first(),
        resetMinute = repository.resetTimeMinute.first(),
    )
}
