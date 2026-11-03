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

        /**
         * Applies the theme the system is in right now: the widget has no Compose theme
         * to inherit, so the background, the numbers and the graph are all chosen here.
         */
        fun applyTheme(context: Context, views: RemoteViews, night: Boolean) {
            views.setInt(
                R.id.widget_container,
                "setBackgroundResource",
                if (night) R.drawable.widget_background else R.drawable.widget_background_light
            )
            views.setTextColor(R.id.widget_label_usage, WidgetRender.labelColor(night))
            views.setTextColor(R.id.widget_text_usage, WidgetRender.valueColor(night))
        }

        /** Pixel box the launcher is giving this widget, for re-formatting per size. */
        fun graphSize(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            heightShare: Float
        ): Pair<Int, Int> {
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val density = context.resources.displayMetrics.density
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
            return Pair(
                (width * density).toInt().coerceAtLeast(1),
                ((height * heightShare) * density).toInt().coerceAtLeast(1)
            )
        }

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

                        // One bar per hour of today, from the archive the app records.
                        val night = WidgetRender.isNight(context)
                        val hours = WidgetData.todayHours(context, resetHour, resetMinute)
                        val (graphWidth, graphHeight) =
                            graphSize(context, appWidgetManager, appWidgetId, 0.55f)
                        val graph = WidgetRender.dayGraph(hours, graphWidth, graphHeight, night)

                        withContext(Dispatchers.Main) {
                            try {
                                views.setTextViewText(R.id.widget_text_usage, SizeFormatter.format(totalUsage))
                                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_todays_usage).uppercase())
                                views.setImageViewBitmap(R.id.widget_graph, graph)
                                applyTheme(context, views, night)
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
                
                views.setTextViewText(R.id.widget_text_usage, SizeFormatter.format(usageBytes))
                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_todays_usage).uppercase())
                applyTheme(context, views, WidgetRender.isNight(context))

                val intent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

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

                        // One square per day of this month, shaded by that day's usage.
                        val night = WidgetRender.isNight(context)
                        val (days, dayValues) = WidgetData.monthDays(context, resetHour, resetMinute)
                        val (graphWidth, graphHeight) =
                            DailyUsageWidget.graphSize(context, appWidgetManager, appWidgetId, 0.6f)
                        val graph = WidgetRender.monthHeatmap(
                            dayValues, days, graphWidth, graphHeight, night
                        )

                        withContext(Dispatchers.Main) {
                            try {
                                views.setTextViewText(R.id.widget_text_usage, SizeFormatter.format(totalUsage))
                                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_this_month).uppercase())
                                views.setImageViewBitmap(R.id.widget_graph, graph)
                                DailyUsageWidget.applyTheme(context, views, night)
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
                
                views.setTextViewText(R.id.widget_text_usage, SizeFormatter.format(usageBytes))
                views.setTextViewText(R.id.widget_label_usage, context.getString(R.string.label_this_month).uppercase())
                DailyUsageWidget.applyTheme(context, views, WidgetRender.isNight(context))

                val intent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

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
