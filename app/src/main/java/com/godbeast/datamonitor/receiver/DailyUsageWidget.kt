package com.godbeast.datamonitor.receiver

import android.util.Log
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.os.Bundle
import android.widget.RemoteViews
import com.godbeast.datamonitor.MainActivity
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.utils.SpeedFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.net.NetworkCapabilities
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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
                
                val usageBytes = intent.getLongExtra(EXTRA_DAILY_USAGE, -1L)

                for (appWidgetId in appWidgetIds) {
                    if (usageBytes >= 0L) {
                        updateWidgetData(context, appWidgetManager, appWidgetId, usageBytes)
                    } else {
                        updateAppWidget(context, appWidgetManager, appWidgetId)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("DailyUsageWidget", "Error in onReceive", e)
        }
    }

    companion object {
        const val ACTION_UPDATE_WIDGET = "com.godbeast.datamonitor.ACTION_UPDATE_WIDGET"
        const val EXTRA_DAILY_USAGE = "extra_daily_usage"
        const val EXTRA_MONTHLY_USAGE = "extra_monthly_usage"
        const val EXTRA_RX_SPEED = "extra_rx_speed"
        const val EXTRA_TX_SPEED = "extra_tx_speed"

        // Select either compact or full layout depending on the widget's current vertical span.
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72)
                
                val layoutResId = if (minHeight < 100) {
                    R.layout.widget_usage_compact
                } else {
                    R.layout.widget_usage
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

                        withContext(Dispatchers.Main) {
                            try {
                                views.setTextViewText(R.id.widget_text_usage, SpeedFormatter.formatUsage(totalUsage))
                                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_todays_usage).uppercase())
                                views.setViewVisibility(R.id.widget_speed_layout, View.GONE)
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

        private fun updateWidgetData(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            usageBytes: Long
        ) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72)
                
                val layoutResId = if (minHeight < 100) {
                    R.layout.widget_usage_compact
                } else {
                    R.layout.widget_usage
                }
                val views = RemoteViews(context.packageName, layoutResId)
                
                views.setTextViewText(R.id.widget_text_usage, SpeedFormatter.formatUsage(usageBytes))
                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_todays_usage).uppercase())

                val intent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

                views.setViewVisibility(R.id.widget_speed_layout, View.GONE)
                appWidgetManager.updateAppWidget(appWidgetId, views)
            } catch (e: Exception) {
                Log.e("DailyUsageWidget", "Error in updateWidgetData", e)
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
                
                val usageBytes = intent.getLongExtra(DailyUsageWidget.EXTRA_MONTHLY_USAGE, -1L)

                for (appWidgetId in appWidgetIds) {
                    if (usageBytes >= 0L) {
                        updateWidgetData(context, appWidgetManager, appWidgetId, usageBytes)
                    } else {
                        updateAppWidget(context, appWidgetManager, appWidgetId)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("MonthlyUsageWidget", "Error in onReceive", e)
        }
    }

    companion object {
        // Select either compact or full layout depending on the widget's current vertical span.
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72)
                
                val layoutResId = if (minHeight < 100) {
                    R.layout.widget_usage_compact
                } else {
                    R.layout.widget_usage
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

                        val wifiUsage = WidgetUsageQuerier.getUsageBytes(context, NetworkCapabilities.TRANSPORT_WIFI, "monthly", resetHour, resetMinute, monthlyResetDay)
                        val mobileUsage = WidgetUsageQuerier.getUsageBytes(context, NetworkCapabilities.TRANSPORT_CELLULAR, "monthly", resetHour, resetMinute, monthlyResetDay)
                        val totalUsage = wifiUsage + mobileUsage

                        withContext(Dispatchers.Main) {
                            try {
                                views.setTextViewText(R.id.widget_text_usage, SpeedFormatter.formatUsage(totalUsage))
                                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_this_month).uppercase())
                                views.setViewVisibility(R.id.widget_speed_layout, View.GONE)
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

        private fun updateWidgetData(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            usageBytes: Long
        ) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72)
                
                val layoutResId = if (minHeight < 100) {
                    R.layout.widget_usage_compact
                } else {
                    R.layout.widget_usage
                }
                val views = RemoteViews(context.packageName, layoutResId)
                
                views.setTextViewText(R.id.widget_text_usage, SpeedFormatter.formatUsage(usageBytes))
                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_this_month).uppercase())

                val intent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

                views.setViewVisibility(R.id.widget_speed_layout, View.GONE)
                appWidgetManager.updateAppWidget(appWidgetId, views)
            } catch (e: Exception) {
                Log.e("MonthlyUsageWidget", "Error in updateWidgetData", e)
            }
        }
    }
}

// Helper to query usage from NetworkStatsManager on demand
object WidgetUsageQuerier {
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

                        val formatted = SpeedFormatter.formatUsage(totalUsage)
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
