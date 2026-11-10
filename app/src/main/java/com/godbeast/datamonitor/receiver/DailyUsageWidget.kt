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
import com.godbeast.datamonitor.utils.SizeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.net.NetworkCapabilities
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.godbeast.datamonitor.utils.WidgetBitmaps
import java.util.Calendar

// AppWidgetProvider that handles rendering and real-time updates of the home screen widget,
// displaying cumulative daily network data usage.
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
        // Select either compact or full layout depending on the widget's current vertical span.
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72)

                val layoutResId = if (minHeight < 100) {
                    R.layout.widget_usage_compact
                } else {
                    R.layout.widget_daily
                }
                val views = RemoteViews(context.packageName, layoutResId)
                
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
                        val totalUsage = wifiUsage + mobileUsage

                        var barsBitmap: Bitmap? = null
                        if (layoutResId == R.layout.widget_daily) {
                            try {
                                val hourly = todayHourlyTotals(context)
                                val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                                val (barWidth, barHeight) = widgetImageSizePx(context, options, 34f)
                                barsBitmap = WidgetBitmaps.hourlyBars(hourly, currentHour, barWidth, barHeight)
                            } catch (e: Exception) {
                                Log.w("DailyUsageWidget", "Could not render the hourly graph", e)
                            }
                        }

                        withContext(Dispatchers.Main) {
                            try {
                                views.setTextViewText(R.id.widget_text_usage, SizeFormatter.format(totalUsage))
                                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_todays_usage).uppercase())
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
// displaying cumulative monthly network data usage.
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
        // The monthly widget is a full-bleed heatmap at every size.
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)

                val layoutResId = R.layout.widget_monthly
                val views = RemoteViews(context.packageName, layoutResId)
                
                val intent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        var heatBitmap: Bitmap? = null
                        try {
                            val (values, elapsedDay) = currentMonthDailyTotals(context)
                            val (heatWidth, heatHeight) = widgetImageSizePx(context, options, 0f)
                            heatBitmap = WidgetBitmaps.monthHeatmap(values, values.size, elapsedDay, heatWidth, heatHeight)
                        } catch (e: Exception) {
                            Log.w("MonthlyUsageWidget", "Could not render the month heatmap", e)
                        }

                        withContext(Dispatchers.Main) {
                            try {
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

// 2x2 Today's Data Widget
class TodayDataWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        try {
            for (appWidgetId in appWidgetIds) {
                updateAppWidget(context, appWidgetManager, appWidgetId)
            }
        } catch (e: Exception) {
            Log.e("TodayDataWidget", "Error in onUpdate", e)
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
            Log.e("TodayDataWidget", "Error in onAppWidgetOptionsChanged", e)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        try {
            super.onReceive(context, intent)
            if (intent.action == DailyUsageWidget.ACTION_UPDATE_WIDGET) {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val componentName = ComponentName(context, TodayDataWidget::class.java)
                val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
                for (appWidgetId in appWidgetIds) {
                    updateAppWidget(context, appWidgetManager, appWidgetId)
                }
            }
        } catch (e: Exception) {
            Log.e("TodayDataWidget", "Error in onReceive", e)
        }
    }

    companion object {
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            try {
                val views = RemoteViews(context.packageName, R.layout.widget_today_data)

                val mainIntent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(context, 0, mainIntent, PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repository = UserPreferencesRepository(context)
                        val resetHour = repository.resetTimeHour.first()
                        val resetMinute = repository.resetTimeMinute.first()
                        val monthlyResetDay = repository.monthlyResetDay.first()
                        
                        val wifiUsage = WidgetUsageQuerier.getUsageBytes(context, NetworkCapabilities.TRANSPORT_WIFI, "daily", resetHour, resetMinute, monthlyResetDay)
                        val mobileUsage = WidgetUsageQuerier.getUsageBytes(context, NetworkCapabilities.TRANSPORT_CELLULAR, "daily", resetHour, resetMinute, monthlyResetDay)
                        val totalUsage = wifiUsage + mobileUsage

                        val formatted = SizeFormatter.format(totalUsage)
                        val parts = formatted.split(" ")
                        val valueText = parts.getOrNull(0) ?: "0"
                        val unitText = parts.getOrNull(1) ?: "B"

                        val bitmap = drawRing()

                        withContext(Dispatchers.Main) {
                            try {
                                views.setImageViewBitmap(R.id.widget_circle_progress, bitmap)
                                views.setTextViewText(R.id.widget_text_usage_value, valueText)
                                views.setTextViewText(R.id.widget_text_usage_unit, unitText)
                                appWidgetManager.updateAppWidget(appWidgetId, views)
                            } catch (e: Exception) {
                                Log.e("TodayDataWidget", "Error updating widget views", e)
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("TodayDataWidget", "Error in Coroutine updateAppWidget", e)
                    }
                }
            } catch (e: Exception) {
                Log.e("TodayDataWidget", "Error in updateAppWidget", e)
            }
        }

        private fun drawRing(): Bitmap {
            val size = 200
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            
            val strokeWidth = 14f
            
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.parseColor("#00daf3")
                style = Paint.Style.STROKE
                this.strokeWidth = strokeWidth
                strokeCap = Paint.Cap.ROUND
            }
            
            val padding = strokeWidth / 2f + 4f
            val rect = RectF(padding, padding, size - padding, size - padding)
            
            canvas.drawArc(rect, -90f, 360f, false, ringPaint)
            
            return bitmap
        }
    }
}


// Combined Wi-Fi + mobile totals, split into the calendar windows the widgets draw.
// The tracking day starts at 12:00 AM (a permanent product default), so local
// calendar boundaries are used directly.
internal fun todayHourlyTotals(context: Context): LongArray {
    val values = LongArray(24)
    val nowMs = System.currentTimeMillis()
    val today = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    for (hour in 0 until 24) {
        val start = today + hour * 3_600_000L
        if (start >= nowMs) break
        val end = minOf(start + 3_600_000L, nowMs)
        values[hour] = WidgetUsageQuerier.combinedUsageBetween(context, start, end)
    }
    return values
}

// Per-day combined totals for the current calendar month, plus how many days have elapsed.
internal fun currentMonthDailyTotals(context: Context): Pair<LongArray, Int> {
    val now = Calendar.getInstance()
    val daysInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH)
    val elapsedDay = now.get(Calendar.DAY_OF_MONTH)
    val nowMs = System.currentTimeMillis()
    val values = LongArray(daysInMonth)
    for (day in 1..elapsedDay) {
        val start = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = minOf(start + 86_400_000L, nowMs)
        values[day - 1] = WidgetUsageQuerier.combinedUsageBetween(context, start, end)
    }
    return values to elapsedDay
}

// Physical pixel size of the bitmap ImageViews, sized to the widget's current
// span so RemoteViews never stretches the chart (re-rendered on every resize).
internal fun widgetImageSizePx(context: Context, options: Bundle, reservedTopDp: Float): Pair<Int, Int> {
    val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
    val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
    val density = context.resources.displayMetrics.density
    val width = maxOf(1, (minWidth * density).toInt())
    val height = maxOf(1, ((minHeight - reservedTopDp).coerceAtLeast(24f) * density).toInt())
    return width to height
}
