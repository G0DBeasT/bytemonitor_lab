package com.godbeast.datamonitor.receiver

import android.app.PendingIntent
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.NetworkCapabilities
import android.os.Bundle
import android.util.Log
import android.widget.RemoteViews
import com.godbeast.datamonitor.MainActivity
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.ui.theme.WidgetThemeResolver
import com.godbeast.datamonitor.utils.WidgetBitmaps
import java.time.LocalDate
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

class DailyUsageWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                for (appWidgetId in appWidgetIds) {
                    updateAppWidgetSuspend(context, appWidgetManager, appWidgetId)
                }
            } catch (e: Exception) {
                Log.e("DailyUsageWidget", "Error in onUpdate", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                updateAppWidgetSuspend(context, appWidgetManager, appWidgetId)
            } catch (e: Exception) {
                Log.e("DailyUsageWidget", "Error in onAppWidgetOptionsChanged", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_UPDATE_WIDGET) {
            val pendingResult = goAsync()
            widgetScope.launch {
                try {
                    val appWidgetManager = AppWidgetManager.getInstance(context)
                    val componentName = ComponentName(context, DailyUsageWidget::class.java)
                    val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
                    val extraId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                    val idsToUpdate = if (extraId != AppWidgetManager.INVALID_APPWIDGET_ID && extraId !in appWidgetIds) {
                        appWidgetIds + extraId
                    } else {
                        appWidgetIds
                    }
                    for (appWidgetId in idsToUpdate) {
                        updateAppWidgetSuspend(context, appWidgetManager, appWidgetId)
                    }
                } catch (e: Exception) {
                    Log.e("DailyUsageWidget", "Error in onReceive", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_UPDATE_WIDGET = "com.godbeast.datamonitor.ACTION_UPDATE_WIDGET"

        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            widgetScope.launch {
                updateAppWidgetSuspend(context, appWidgetManager, appWidgetId)
            }
        }

        suspend fun updateAppWidgetSuspend(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val views = RemoteViews(context.packageName, R.layout.widget_daily)

                val launchIntent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    appWidgetId,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

                val hourly = todayHourlyTotals(context)
                val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val (barWidth, barHeight) = widgetImageSizePx(context, options)
                val density = context.resources.displayMetrics.density
                val theme = WidgetThemeResolver.resolve(context)
                val barsBitmap: Bitmap = WidgetBitmaps.hourlyBars(
                    values = hourly,
                    currentHour = currentHour,
                    widthPx = barWidth,
                    heightPx = barHeight,
                    density = density,
                    theme = theme,
                )

                views.setImageViewBitmap(R.id.widget_bars, barsBitmap)
                appWidgetManager.updateAppWidget(appWidgetId, views)
            } catch (e: Exception) {
                Log.e("DailyUsageWidget", "Error in updateAppWidgetSuspend", e)
            }
        }
    }
}

class MonthlyUsageWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                for (appWidgetId in appWidgetIds) {
                    updateAppWidgetSuspend(context, appWidgetManager, appWidgetId)
                }
            } catch (e: Exception) {
                Log.e("MonthlyUsageWidget", "Error in onUpdate", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                updateAppWidgetSuspend(context, appWidgetManager, appWidgetId)
            } catch (e: Exception) {
                Log.e("MonthlyUsageWidget", "Error in onAppWidgetOptionsChanged", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == DailyUsageWidget.ACTION_UPDATE_WIDGET) {
            val pendingResult = goAsync()
            widgetScope.launch {
                try {
                    val appWidgetManager = AppWidgetManager.getInstance(context)
                    val componentName = ComponentName(context, MonthlyUsageWidget::class.java)
                    val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
                    val extraId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                    val idsToUpdate = if (extraId != AppWidgetManager.INVALID_APPWIDGET_ID && extraId !in appWidgetIds) {
                        appWidgetIds + extraId
                    } else {
                        appWidgetIds
                    }
                    for (appWidgetId in idsToUpdate) {
                        updateAppWidgetSuspend(context, appWidgetManager, appWidgetId)
                    }
                } catch (e: Exception) {
                    Log.e("MonthlyUsageWidget", "Error in onReceive", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            widgetScope.launch {
                updateAppWidgetSuspend(context, appWidgetManager, appWidgetId)
            }
        }

        suspend fun updateAppWidgetSuspend(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            try {
                val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val views = RemoteViews(context.packageName, R.layout.widget_monthly)

                val launchIntent = Intent(context, MainActivity::class.java)
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    appWidgetId,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

                val (values, elapsedDay) = currentMonthDailyTotals(context)
                val (heatWidth, heatHeight) = widgetImageSizePx(context, options)
                val density = context.resources.displayMetrics.density
                val theme = WidgetThemeResolver.resolve(context)
                val heatBitmap: Bitmap = WidgetBitmaps.monthHeatmap(
                    values = values,
                    daysInMonth = values.size,
                    elapsedDay = elapsedDay,
                    widthPx = heatWidth,
                    heightPx = heatHeight,
                    density = density,
                    theme = theme,
                )

                views.setImageViewBitmap(R.id.widget_heatmap, heatBitmap)
                appWidgetManager.updateAppWidget(appWidgetId, views)
            } catch (e: Exception) {
                Log.e("MonthlyUsageWidget", "Error in updateAppWidgetSuspend", e)
            }
        }
    }
}

object WidgetUsageQuerier {
    fun combinedUsageBetween(context: Context, startTime: Long, endTime: Long): Long =
        getUsageBetween(context, NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime) +
            getUsageBetween(context, NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime)

    fun getUsageBetween(context: Context, transportType: Int, startTime: Long, endTime: Long): Long {
        if (endTime <= startTime) return 0L
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return 0L
        var total = 0L
        var allTotal = 0L
        var hasUidAll = false
        try {
            val stats = manager.querySummary(transportType, null, startTime, endTime)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val span = (bucket.endTimeStamp - bucket.startTimeStamp).coerceAtLeast(1L)
                val overlap = (minOf(endTime, bucket.endTimeStamp) - maxOf(startTime, bucket.startTimeStamp)).coerceAtLeast(0L)
                if (overlap <= 0L) continue
                val fraction = overlap.toDouble() / span.toDouble()
                val bytes = ((bucket.rxBytes + bucket.txBytes) * fraction).toLong()
                if (bucket.uid == UsageArchive.UID_ALL_TOTALS) {
                    hasUidAll = true
                    allTotal += bytes
                } else {
                    total += bytes
                }
            }
            stats.close()
        } catch (_: Exception) {
        }
        return if (hasUidAll && allTotal > 0L) allTotal else total
    }

    fun getUsageBytes(
        context: Context,
        transportType: Int,
        period: String,
        resetHour: Int,
        resetMinute: Int,
        monthlyResetDay: Int
    ): Long {
        val currentTime = System.currentTimeMillis()
        val calendar = Calendar.getInstance().apply {
            timeInMillis = currentTime
            if (period == "monthly") {
                val clampedDay = monthlyResetDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH))
                set(Calendar.DAY_OF_MONTH, clampedDay)
            }
            set(Calendar.HOUR_OF_DAY, resetHour)
            set(Calendar.MINUTE, resetMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        var startTime = calendar.timeInMillis
        if (currentTime < startTime) {
            if (period == "monthly") {
                calendar.add(Calendar.MONTH, -1)
                val prevMaxDay = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
                calendar.set(Calendar.DAY_OF_MONTH, monthlyResetDay.coerceAtMost(prevMaxDay))
            } else {
                calendar.add(Calendar.DAY_OF_YEAR, -1)
            }
            startTime = calendar.timeInMillis
        }

        return getUsageBetween(context, transportType, startTime, currentTime)
    }
}

/**
 * Combined Wi-Fi + mobile totals split into 24 hourly buckets for today.
 * Reads archived hour blobs from UsageHistoryDb and pro-rates live/uncaptured hours
 * from NetworkStatsManager without double-counting multi-hour OS buckets.
 */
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
    var coveredMask = 0L

    // 1. Read archived hours for today from UsageHistoryDb
    try {
        val epochDay = LocalDate.now().toEpochDay()
        val db = UsageHistoryDb.get(context)
        coveredMask = db.hourMask(epochDay)
        val rows = db.readAppHours(epochDay)
        for (row in rows) {
            val decoded = HourBlob.decode(row.hours)
            for ((hour, bytes) in decoded) {
                if (hour in 0..23) {
                    values[hour] += bytes[0] + bytes[1] + bytes[2] + bytes[3]
                }
            }
        }
    } catch (_: Exception) {
    }

    // 2. Supplement uncaptured hours and the live current hour in a single OS pass per transport
    var firstUnarchivedHour = currentHour
    for (h in 0 until currentHour) {
        if ((coveredMask and (1L shl h)) == 0L) {
            firstUnarchivedHour = h
            break
        }
    }
    val queryStart = todayStart + firstUnarchivedHour * 3_600_000L

    val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return values
    val liveHours = LongArray(24)

    for (transport in intArrayOf(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR)) {
        val uidAllHours = LongArray(24)
        val perUidHours = LongArray(24)
        var hasUidAll = false
        var stats: NetworkStats? = null
        try {
            stats = manager.querySummary(transport, null, queryStart, nowMs)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                val bStart = bucket.startTimeStamp
                val bEnd = bucket.endTimeStamp
                val span = bEnd - bStart
                if (span <= 0L || span > UsageArchive.MAX_BUCKET_SPAN_MS) continue
                val totalBytes = bucket.rxBytes + bucket.txBytes
                if (totalBytes <= 0L) continue

                val target = if (bucket.uid == UsageArchive.UID_ALL_TOTALS) {
                    hasUidAll = true
                    uidAllHours
                } else {
                    perUidHours
                }

                for (hour in firstUnarchivedHour..currentHour) {
                    val hStart = todayStart + hour * 3_600_000L
                    val hEnd = minOf(hStart + 3_600_000L, nowMs)
                    val overlap = minOf(bEnd, hEnd) - maxOf(bStart, hStart)
                    if (overlap > 0L) {
                        target[hour] += (totalBytes.toDouble() * (overlap.toDouble() / span.toDouble())).toLong()
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { stats?.close() } catch (_: Exception) {}
        }

        val chosen = if (hasUidAll && uidAllHours.sum() > 0L) uidAllHours else perUidHours
        for (hour in firstUnarchivedHour..currentHour) {
            liveHours[hour] += chosen[hour]
        }
    }

    for (hour in 0..currentHour) {
        val isArchived = (coveredMask and (1L shl hour)) != 0L
        if (hour == currentHour || !isArchived) {
            values[hour] = maxOf(values[hour], liveHours[hour])
        }
    }

    return values
}

/**
 * Per-day combined totals for the current calendar month, plus elapsed day count.
 * Reads archived days from UsageHistoryDb (both daily_usage and tier_day) and falls back
 * to overlap-pro-rated NetworkStatsManager buckets for any missing day in the month.
 */
internal fun currentMonthDailyTotals(context: Context): Pair<LongArray, Int> {
    val now = Calendar.getInstance()
    val daysInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH)
    val elapsedDay = now.get(Calendar.DAY_OF_MONTH)
    val year = now.get(Calendar.YEAR)
    val month = now.get(Calendar.MONTH) + 1
    val values = LongArray(daysInMonth)
    val archivedDays = BooleanArray(daysInMonth)

    val startEpoch = LocalDate.of(year, month, 1).toEpochDay()
    val endEpoch = LocalDate.of(year, month, elapsedDay).toEpochDay()

    // 1. Read archived daily totals from UsageHistoryDb
    try {
        val db = UsageHistoryDb.get(context)
        for (dayUsage in db.read(startEpoch, endEpoch)) {
            val dom = LocalDate.ofEpochDay(dayUsage.day).dayOfMonth
            if (dom in 1..daysInMonth) {
                values[dom - 1] = maxOf(values[dom - 1], dayUsage.total)
                archivedDays[dom - 1] = true
            }
        }
        // Also check per-app daily tier in case daily_usage wasn't populated yet
        val appDays = db.readAppDays(startEpoch, endEpoch).groupBy { it.day }
        for ((epochDay, rows) in appDays) {
            val dom = LocalDate.ofEpochDay(epochDay).dayOfMonth
            if (dom in 1..daysInMonth) {
                val sum = rows.sumOf { it.total }
                if (sum > values[dom - 1]) values[dom - 1] = sum
                archivedDays[dom - 1] = true
            }
        }
    } catch (_: Exception) {
    }

    // 2. Supplement today and any unarchived days of this month from NetworkStatsManager
    val nowMs = System.currentTimeMillis()

    for (dayIndex in 0 until elapsedDay) {
        if (dayIndex == elapsedDay - 1 || !archivedDays[dayIndex]) {
            val dayCal = Calendar.getInstance().apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, dayIndex + 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val dStart = dayCal.timeInMillis
            dayCal.add(Calendar.DAY_OF_MONTH, 1)
            val dEnd = minOf(dayCal.timeInMillis, nowMs)
            if (dEnd > dStart) {
                val live = WidgetUsageQuerier.combinedUsageBetween(context, dStart, dEnd)
                if (live > values[dayIndex]) {
                    values[dayIndex] = live
                }
            }
        }
    }

    return values to elapsedDay
}

/**
 * Physical pixel size of the bitmap ImageViews inside the widget container,
 * sized to fill the widget container completely without stretching.
 */
internal fun widgetImageSizePx(context: Context, options: Bundle): Pair<Int, Int> {
    val isPortrait = context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
    val widthKey = if (isPortrait) AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
    val heightKey = if (isPortrait) AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT

    val rawWidth = options.getInt(widthKey).takeIf { it > 0 }
        ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 }
        ?: 200
    val rawHeight = options.getInt(heightKey).takeIf { it > 0 }
        ?: options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).takeIf { it > 0 }
        ?: 75

    val density = context.resources.displayMetrics.density
    val widthPx = maxOf(1, (rawWidth.coerceAtLeast(60) * density).toInt())
    val heightPx = maxOf(1, (rawHeight.coerceAtLeast(40) * density).toInt())
    return widthPx to heightPx
}
