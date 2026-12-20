package com.godbeast.datamonitor.receiver

import android.app.usage.NetworkStatsManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import androidx.core.os.BundleCompat
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.data.network.deviceSummary
import java.time.LocalDate
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.math.sqrt

object WidgetUsageQuerier {
    fun combinedUsageBetween(context: Context, startTime: Long, endTime: Long): Long =
        getUsageBetween(context, NetworkCapabilities.TRANSPORT_WIFI, startTime, endTime) +
            getUsageBetween(context, NetworkCapabilities.TRANSPORT_CELLULAR, startTime, endTime)

    fun getUsageBetween(context: Context, transportType: Int, startTime: Long, endTime: Long): Long {
        if (endTime <= startTime) return 0L
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager ?: return 0L
        return manager.deviceSummary(transportType, startTime, endTime)?.sum() ?: 0L
    }

    fun getUsageBytes(
        context: Context,
        transportType: Int,
        period: String,
        resetHour: Int,
        resetMinute: Int,
        monthlyResetDay: Int,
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

internal fun todayHourlyTotals(context: Context): LongArray = readTodayUsage(context).hourly

internal fun todayDownloadUploadTotals(context: Context): UsageSplit = readTodayUsage(context).split

/**
 * Per-day combined totals for the current calendar month, plus elapsed day count.
 * Uses the same device totals and per-app fallback order as Home.
 */
internal fun currentMonthDailyTotals(context: Context, today: TodayUsage? = null): Pair<LongArray, Int> {
    val now = Calendar.getInstance().apply { if (today != null) timeInMillis = today.nowMs }
    val daysInMonth = now.getActualMaximum(Calendar.DAY_OF_MONTH)
    val elapsedDay = now.get(Calendar.DAY_OF_MONTH)
    val year = now.get(Calendar.YEAR)
    val month = now.get(Calendar.MONTH) + 1
    val values = LongArray(daysInMonth)
    val archivedDays = BooleanArray(daysInMonth)

    val startEpoch = LocalDate.of(year, month, 1).toEpochDay()
    val endEpoch = LocalDate.of(year, month, elapsedDay).toEpochDay()

    try {
        val db = UsageHistoryDb.get(context)
        for (dayUsage in db.read(startEpoch, endEpoch)) {
            val dom = LocalDate.ofEpochDay(dayUsage.day).dayOfMonth
            if (dom in 1..daysInMonth) {
                values[dom - 1] = dayUsage.total
                archivedDays[dom - 1] = true
            }
        }
    } catch (_: Exception) {
        // Days missing from the archive are queried individually below.
    }

    val nowMs = now.timeInMillis
    for (index in 0 until elapsedDay) {
        val isToday = index == elapsedDay - 1
        if (!isToday && archivedDays[index]) continue
        val date = LocalDate.ofEpochDay(startEpoch + index)
        val start = UsageArchive.dayStart(date, 0, 0)
        val end = minOf(UsageArchive.dayStart(date.plusDays(1), 0, 0), nowMs)
        if (end <= start) continue
        // Match Home: never replace an independent device count with a larger sum of UIDs.
        val archived = if (isToday) null else AppUsageArchive.appsForWindow(
            context, start, end - 1, 0, 0, Int.MAX_VALUE,
        )?.sumOf { it.total }
        val usage = archived ?: today?.takeIf { isToday }?.split?.totalBytes
            ?: WidgetUsageQuerier.combinedUsageBetween(context, start, end)
        if (usage > 0 || !archivedDays[index]) values[index] = usage
    }

    return values to elapsedDay
}

internal data class WidgetBitmapSpec(
    val widthPx: Int,
    val heightPx: Int,
    val effectiveDensity: Float,
)

internal data class WidgetDpSize(
    val widthDp: Float,
    val heightDp: Float,
)

internal data class WidgetOrientationSizes(
    val portraitDp: SizeF,
    val landscapeDp: SizeF,
)

internal const val MAX_TOTAL_WIDGET_PIXELS = 160_000
private const val MAX_WIDGET_ASPECT_RATIO = 4.2f

internal fun resolveOrientationSizesFromInputs(
    exactSizes: List<WidgetDpSize>,
    rawMinW: Int,
    rawMaxH: Int,
    rawMaxW: Int,
    rawMinH: Int,
    minWidthDp: Float = 180f,
    minPortraitHeightDp: Float = 72f,
    minLandscapeHeightDp: Float = 68f,
    defaultPortraitWidthDp: Float = 200f,
    defaultPortraitHeightDp: Float = 88f,
): Pair<WidgetDpSize, WidgetDpSize> {
    val validExact = exactSizes.filter { it.widthDp >= 100f && it.heightDp >= 48f }

    val rawPortrait = if (validExact.isNotEmpty()) {
        // Portrait home-screen slot is the tallest reported SizeF
        validExact.maxBy { it.heightDp }
    } else {
        val w = if (rawMinW > 0) rawMinW.toFloat() else defaultPortraitWidthDp
        val h = when {
            rawMaxH > 0 -> rawMaxH.toFloat()
            rawMinH > 0 -> rawMinH.toFloat()
            else -> defaultPortraitHeightDp
        }
        WidgetDpSize(w, h)
    }

    val rawLandscape = if (validExact.size >= 2) {
        // Landscape home-screen slot is the widest reported SizeF
        validExact.maxBy { it.widthDp }
    } else {
        val w = if (rawMaxW > 0) rawMaxW.toFloat() else rawPortrait.widthDp
        val h = if (rawMinH > 0) rawMinH.toFloat() else rawPortrait.heightDp
        WidgetDpSize(w, h)
    }

    val pW = rawPortrait.widthDp.coerceAtLeast(minWidthDp)
    val pH = rawPortrait.heightDp
        .coerceAtLeast(minPortraitHeightDp)
        .coerceAtLeast(pW / MAX_WIDGET_ASPECT_RATIO)

    val lW = rawLandscape.widthDp.coerceAtLeast(minWidthDp)
    val lH = rawLandscape.heightDp
        .coerceAtLeast(minLandscapeHeightDp)
        .coerceAtLeast(lW / MAX_WIDGET_ASPECT_RATIO)

    return WidgetDpSize(pW, pH) to WidgetDpSize(lW, lH)
}

/**
 * Resolves exact portrait and landscape widget sizes in dp without ever reading
 * `context.resources.configuration.orientation`.
 *
 * On API 31+, uses the launcher's `OPTION_APPWIDGET_SIZES` (choosing the tallest valid
 * entry as portrait and the widest valid entry as landscape) so the bitmap aspect ratio
 * matches the real container without side letterboxing, while enforcing minimum default-size
 * floors and aspect-ratio bounds.
 */
internal fun resolveWidgetOrientationSizes(
    options: Bundle,
    minWidthDp: Float = 180f,
    minPortraitHeightDp: Float = 72f,
    minLandscapeHeightDp: Float = 68f,
    defaultPortraitWidthDp: Float = 200f,
    defaultPortraitHeightDp: Float = 88f,
): WidgetOrientationSizes {
    val exactSizes: List<WidgetDpSize> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        BundleCompat.getParcelableArrayList(
            options,
            AppWidgetManager.OPTION_APPWIDGET_SIZES,
            SizeF::class.java,
        )?.map { WidgetDpSize(it.width, it.height) }.orEmpty()
    } else {
        emptyList()
    }

    val (portrait, landscape) = resolveOrientationSizesFromInputs(
        exactSizes = exactSizes,
        rawMinW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
        rawMaxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT),
        rawMaxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH),
        rawMinH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT),
        minWidthDp = minWidthDp,
        minPortraitHeightDp = minPortraitHeightDp,
        minLandscapeHeightDp = minLandscapeHeightDp,
        defaultPortraitWidthDp = defaultPortraitWidthDp,
        defaultPortraitHeightDp = defaultPortraitHeightDp,
    )
    return WidgetOrientationSizes(
        portraitDp = SizeF(portrait.widthDp, portrait.heightDp),
        landscapeDp = SizeF(landscape.widthDp, landscape.heightDp),
    )
}

/**
 * Computes physical pixel dimensions + proportional density while keeping total
 * RemoteViews parcel bitmap memory safely below Android's 1 MB Binder IPC cap.
 */
internal fun computeWidgetBitmapSpec(
    sizeDp: SizeF,
    displayDensity: Float,
    insetDp: Float = 0f,
    variantCount: Int = 1,
    maxTotalPixels: Int = MAX_TOTAL_WIDGET_PIXELS,
): WidgetBitmapSpec = computeWidgetBitmapSpec(
    widthDp = sizeDp.width,
    heightDp = sizeDp.height,
    displayDensity = displayDensity,
    insetDp = insetDp,
    variantCount = variantCount,
    maxTotalPixels = maxTotalPixels,
)

internal fun computeWidgetBitmapSpec(
    widthDp: Float,
    heightDp: Float,
    displayDensity: Float,
    insetDp: Float = 0f,
    variantCount: Int = 1,
    maxTotalPixels: Int = MAX_TOTAL_WIDGET_PIXELS,
): WidgetBitmapSpec {
    val contentW = (widthDp - insetDp * 2f).coerceAtLeast(48f)
    val contentH = (heightDp - insetDp * 2f).coerceAtLeast(36f)
    val safeDensity = displayDensity.coerceAtLeast(1f)
    val perBitmapBudget = (maxTotalPixels / variantCount.coerceAtLeast(1)).coerceAtLeast(40_000)

    val rawPixels = contentW * contentH * safeDensity * safeDensity
    val clamped = rawPixels > perBitmapBudget
    val effectiveDensity = if (clamped) {
        sqrt(perBitmapBudget.toDouble() / (contentW * contentH).toDouble()).toFloat()
            .coerceIn(0.75f, safeDensity)
    } else {
        safeDensity
    }

    val widthPx = if (clamped) {
        maxOf(1, kotlin.math.floor((contentW * effectiveDensity).toDouble()).toInt())
    } else {
        maxOf(1, (contentW * effectiveDensity).roundToInt())
    }
    val heightPx = if (clamped) {
        maxOf(1, kotlin.math.floor((contentH * effectiveDensity).toDouble()).toInt())
    } else {
        maxOf(1, (contentH * effectiveDensity).roundToInt())
    }

    return WidgetBitmapSpec(
        widthPx = widthPx,
        heightPx = heightPx,
        effectiveDensity = effectiveDensity,
    )
}

data class UsageSplit(
    val downloadBytes: Long,
    val uploadBytes: Long,
) {
    val totalBytes: Long get() = downloadBytes + uploadBytes
}
