package com.godbeast.datamonitor.receiver

import android.util.Log
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import com.godbeast.datamonitor.MainActivity
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.utils.SizeFormatter
import com.godbeast.datamonitor.utils.WidgetBitmaps
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.net.NetworkCapabilities
import android.graphics.Bitmap
import java.util.Calendar

// AppWidgetProvider that handles rendering and real-time updates of the home screen widget,
// displaying the hour-by-hour bar graph of daily network data usage.
class DailyUsageWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        try {
            for (appWidgetId in appWidgetIds) {
                updateAppWidget(context, appWidgetManager, appWidgetId)
            }
        } catch (e: Exception) {
            Log.e("DailyUsageWidget", "Error in onUpdate", e)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        try {
            super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
            updateAppWidget(context, appWidgetManager, appWidgetId)
        } catch (e: Exception) {
            Log.e("DailyUsageWidget", "Error in onAppWidgetOptionsChanged", e)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            super.onReceive(context, intent)
            if (intent.action == ACTION_UPDATE_WIDGET) {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val componentName = ComponentName(context, DailyUsageWidget::class.java)
                val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
                
                for (appWidgetId in appWidgetIds) {
                    updateAppWidget(context, appWidgetManager, appWidgetId)
                }
            }
        } catch (e: Exception) {
            Log.e("DailyUsageWidget", "Error in onReceive", e)
        }
    }

    companion object {
        const val ACTION_UPDATE_WIDGET = "com.godbeast.datamonitor.ACTION_UPDATE_WIDGET"

        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val views = RemoteViews(context.packageName, R.layout.widget_daily)
                
                val intent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repository = UserPreferencesRepository(context)
                        val resetHour = repository.resetTimeHour.first()
                        val resetMinute = repository.resetTimeMinute.first()
                        val monthlyResetDay = repository.monthlyResetDay.first()

                        val wifiUsage = WidgetUsageQuerier.getUsageBytes(context, NetworkCapabilities.TRANSPORT_WIFI, "daily", resetHour, resetMinute, monthlyResetDay)
                        val mobileUsage = WidgetUsageQuerier.getUsageBytes(context, NetworkCapabilities.TRANSPORT_CELLULAR, "daily", resetHour, resetMinute, monthlyResetDay)
                        var totalUsage = wifiUsage + mobileUsage

                        var barsBitmap: Bitmap? = null
                        try {
                            val hourly = todayHourlyTotals(context)
                            val hourlySum = hourly.sum()
                            if (hourlySum > totalUsage) totalUsage = hourlySum
                            val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                            val (barWidth, barHeight) = widgetImageSizePx(context, options, 32f)
                            barsBitmap = WidgetBitmaps.hourlyBars(hourly, currentHour, barWidth, barHeight)
                        } catch (e: Exception) {
                            Log.w("DailyUsageWidget", "Could not render the hourly graph", e)
                        }

                        withContext(Dispatchers.Main) {
                            try {
                                views.setTextViewText(R.id.widget_text_usage, SizeFormatter.format(totalUsage))
                                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_todays_usage_caps))
                                barsBitmap?.let { views.setImageViewBitmap(R.id.widget_bars, it) }
                                appWidgetManager.updateAppWidget(appWidgetId, views)
                            } catch (e: Exception) {
                                Log.e("DailyUsageWidget", "Error updating widget views", e)
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("DailyUsageWidget", "Error in Coroutine updateAppWidget", e)
                    }
                }
            } catch (e: Exception) {
                Log.e("DailyUsageWidget", "Error in updateAppWidget", e)
            }
        }
    }
}

// AppWidgetProvider that handles rendering and real-time updates of the home screen widget,
// displaying a LeetCode/GitHub-style activity heatmap of cumulative monthly network data usage.
class MonthlyUsageWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        try {
            for (appWidgetId in appWidgetIds) {
                updateAppWidget(context, appWidgetManager, appWidgetId)
            }
        } catch (e: Exception) {
            Log.e("MonthlyUsageWidget", "Error in onUpdate", e)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        try {
            super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
            updateAppWidget(context, appWidgetManager, appWidgetId)
        } catch (e: Exception) {
            Log.e("MonthlyUsageWidget", "Error in onAppWidgetOptionsChanged", e)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            super.onReceive(context, intent)
            if (intent.action == DailyUsageWidget.ACTION_UPDATE_WIDGET) {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val componentName = ComponentName(context, MonthlyUsageWidget::class.java)
                val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
                
                for (appWidgetId in appWidgetIds) {
                    updateAppWidget(context, appWidgetManager, appWidgetId)
                }
            }
        } catch (e: Exception) {
            Log.e("MonthlyUsageWidget", "Error in onReceive", e)
        }
    }

    companion object {
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val views = RemoteViews(context.packageName, R.layout.widget_monthly)
                
                val intent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repository = UserPreferencesRepository(context)
                        val resetHour = repository.resetTimeHour.first()
                        val resetMinute = repository.resetTimeMinute.first()
                        val monthlyResetDay = repository.monthlyResetDay.first()

                        val wifiMonth = WidgetUsageQuerier.getUsageBytes(context, NetworkCapabilities.TRANSPORT_WIFI, "monthly", resetHour, resetMinute, monthlyResetDay)
                        val mobileMonth = WidgetUsageQuerier.getUsageBytes(context, NetworkCapabilities.TRANSPORT_CELLULAR, "monthly", resetHour, resetMinute, monthlyResetDay)
                        var monthTotal = wifiMonth + mobileMonth

                        var heatBitmap: Bitmap? = null
                        try {
                            val (values, elapsedDay) = currentMonthDailyTotals(context)
                            val valuesSum = values.sum()
                            if (valuesSum > monthTotal) monthTotal = valuesSum
                            val (heatWidth, heatHeight) = widgetImageSizePx(context, options, 32f)
                            heatBitmap = WidgetBitmaps.monthHeatmap(values, values.size, elapsedDay, heatWidth, heatHeight)
                        } catch (e: Exception) {
                            Log.w("MonthlyUsageWidget", "Could not render the month heatmap", e)
                        }

                        withContext(Dispatchers.Main) {
                            try {
                                views.setTextViewText(R.id.widget_text_usage, SizeFormatter.format(monthTotal))
                                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_monthly_usage_caps))
                                heatBitmap?.let { views.setImageViewBitmap(R.id.widget_heatmap, it) }
                                appWidgetManager.updateAppWidget(appWidgetId, views)
                            } catch (e: Exception) {
                                Log.e("MonthlyUsageWidget", "Error updating widget views", e)
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("MonthlyUsageWidget", "Error in Coroutine updateAppWidget", e)
                    }
                }
            } catch (e: Exception) {
                Log.e("MonthlyUsageWidget", "Error in updateAppWidget", e)
            }
        }
    }
}

// Helper to query usage from NetworkStatsManager on demand
object WidgetUsageQuerier {
    /** Combined Wi-Fi + mobile total for an arbitrary window. */
    fun combinedUsageBetween(context: Context, startTime: Long, endTime: Long): Long =
        getUsageBetween(context, NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime) +
            getUsageBetween(context, NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime)

    /** Usage for a single transport over an arbitrary window. */
    fun getUsageBetween(context: Context, transportType: Int, startTime: Long, endTime: Long): Long {
        if (endTime <= startTime) return 0L
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return 0L
        var total = 0L
        try {
            val stats = manager.querySummary(transportType, null, startTime, endTime)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                total += bucket.rxBytes + bucket.txBytes
            }
            stats.close()
        } catch (_: Exception) {
            // ignore
        }
        return total
    }

    fun getUsageBytes(context: Context, transportType: Int, period: String, resetHour: Int, resetMinute: Int, monthlyResetDay: Int): Long {
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return 0L
        val currentTime = System.currentTimeMillis()
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = currentTime
        
        if (period == "monthly") {
            val clampedDay = monthlyResetDay.coerceAtMost(calendar.getActualMaximum(Calendar.DAY_OF_MONTH))
            calendar[Calendar.DAY_OF_MONTH] = clampedDay
        }
        calendar[Calendar.HOUR_OF_DAY] = resetHour
        calendar[Calendar.MINUTE] = resetMinute
        calendar[Calendar.SECOND] = 0
        calendar[Calendar.MILLISECOND] = 0

        var startTime = calendar.timeInMillis
        if (currentTime < startTime) {
            if (period == "monthly") {
                calendar.add(Calendar.MONTH, -1)
                val prevMaxDay = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
                calendar[Calendar.DAY_OF_MONTH] = monthlyResetDay.coerceAtMost(prevMaxDay)
            } else {
                calendar.add(Calendar.DAY_OF_YEAR, -1)
            }
            startTime = calendar.timeInMillis
        }

        var total = 0L
        try {
            val stats = manager.querySummary(transportType, null, startTime, currentTime)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                total += bucket.rxBytes + bucket.txBytes
            }
            stats.close()
        } catch (_: Exception) {
            // ignore
        }
        return total
    }
}

// Combined Wi-Fi + mobile totals, split into the 24 hourly buckets for today.
// Reads archived hour blobs from UsageHistoryDb and supplements missing/live hours.
internal fun todayHourlyTotals(context: Context): LongArray {
    val values = LongArray(24)
    val nowMs = System.currentTimeMillis()
    val todayCal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayStart = todayCal.timeInMillis
    val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    // 1. Try reading recorded hourly buckets from UsageHistoryDb
    try {
        val epochDay = java.time.LocalDate.now().toEpochDay()
        val rows = UsageHistoryDb.get(context).readAppHours(epochDay)
        for (row in rows) {
            val decoded = HourBlob.decode(row.hours)
            for ((hour, bytes) in decoded) {
                if (hour in 0 until 24) {
                    values[hour] += bytes[0] + bytes[1] + bytes[2] + bytes[3]
                }
            }
        }
    } catch (_: Exception) {}

    // 2. Supplement missing or live hour buckets via WidgetUsageQuerier
    for (hour in 0..currentHour) {
        val start = todayStart + hour * 3_600_000L
        val end = minOf(start + 3_600_000L, nowMs)
        if (end > start) {
            val live = WidgetUsageQuerier.combinedUsageBetween(context, start, end)
            if (live > values[hour]) {
                values[hour] = live
            }
        }
    }
    return values
}

// Per-day combined totals for the current calendar month, plus how many days have elapsed.
// Reads archived days from UsageHistoryDb and queries today live.
internal fun currentMonthDailyTotals(context: Context): Pair<LongArray, Int> {
    val now = Calendar.getInstance()
    val daysInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH)
    val elapsedDay = now.get(Calendar.DAY_OF_MONTH)
    val year = now.get(Calendar.YEAR)
    val month = now.get(Calendar.MONTH) + 1
    val values = LongArray(daysInMonth)

    // 1. Instantly read all archived days of this month from UsageHistoryDb
    try {
        val db = UsageHistoryDb.get(context)
        val startEpoch = java.time.LocalDate.of(year, month, 1).toEpochDay()
        val endEpoch = java.time.LocalDate.of(year, month, elapsedDay).toEpochDay()
        val archived = db.read(startEpoch, endEpoch)
        for (dayUsage in archived) {
            val dom = java.time.LocalDate.ofEpochDay(dayUsage.day).dayOfMonth
            if (dom in 1..daysInMonth) {
                values[dom - 1] = dayUsage.cellularRx + dayUsage.cellularTx + dayUsage.wifiRx + dayUsage.wifiTx
            }
        }
    } catch (_: Exception) {}

    // 2. Query today (and any unarchived day) live
    val todayCal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val nowMs = System.currentTimeMillis()
    val todayUsage = WidgetUsageQuerier.combinedUsageBetween(context, todayCal.timeInMillis, nowMs)
    if (todayUsage > values[elapsedDay - 1]) {
        values[elapsedDay - 1] = todayUsage
    }

    return values to elapsedDay
}

// Physical pixel size of the bitmap ImageViews, sized to the widget's current
// span so RemoteViews never stretches the chart (re-rendered on every resize).
internal fun widgetImageSizePx(context: Context, options: Bundle, reservedTopDp: Float): Pair<Int, Int> {
    val rawWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
    val minWidth = if (rawWidth > 0) rawWidth else 260
    val rawHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
    val minHeight = if (rawHeight > 0) rawHeight else 110
    val density = context.resources.displayMetrics.density
    val width = maxOf(1, (minWidth * density).toInt())
    val height = maxOf(1, ((minHeight - reservedTopDp).coerceAtLeast(24f) * density).toInt())
    return width to height
}
