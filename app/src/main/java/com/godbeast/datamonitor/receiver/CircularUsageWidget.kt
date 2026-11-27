package com.godbeast.datamonitor.receiver

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.utils.WidgetBitmaps
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 3x2 Material 3 circular data usage widget.
 * Single dual-color boundary ring synced with app graph Download/Upload theme colors,
 * with snapshot diffing to avoid redundant bitmap allocations on periodic background ticks.
 */
class CircularUsageWidget : BaseUsageWidgetProvider() {
    override val layoutResId: Int = R.layout.widget_circular
    override val imageViewResId: Int = R.id.widget_circular_image
    override val logTag: String = "CircularUsageWidget"

    override suspend fun renderBitmap(
        context: Context,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap {
        val split = todayDownloadUploadTotals(context)
        return WidgetBitmaps.circularUsageDial(
            downloadBytes = split.downloadBytes,
            uploadBytes = split.uploadBytes,
            widthPx = widthPx,
            heightPx = heightPx,
            density = density,
            theme = theme,
        )
    }

    override suspend fun renderBitmapIfNeeded(
        context: Context,
        appWidgetId: Int,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
        force: Boolean,
    ): Bitmap? {
        val split = todayDownloadUploadTotals(context)
        val sizePx = min(widthPx, heightPx).coerceIn(140, 640)
        val totalStr = WidgetBitmaps.formatCompactParts(split.totalBytes).let { "${it.first}${it.second}" }
        val dlStr = WidgetBitmaps.formatCompactParts(split.downloadBytes).let { "${it.first}${it.second}" }
        val ulStr = WidgetBitmaps.formatCompactParts(split.uploadBytes).let { "${it.first}${it.second}" }
        val ratioTenthsDeg = if (split.totalBytes > 0L) {
            ((split.downloadBytes.toDouble() / split.totalBytes.toDouble()) * 720.0).roundToInt() // 0.5° buckets
        } else {
            -1
        }

        val fingerprint = "$totalStr|$dlStr|$ulStr|$ratioTenthsDeg|$sizePx|${theme.hashCode()}"
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "fp_$appWidgetId"

        if (!force && prefs.getString(key, null) == fingerprint) {
            return null // Visual state unchanged: skip Bitmap allocation & Binder IPC
        }

        prefs.edit().putString(key, fingerprint).apply()
        return WidgetBitmaps.circularUsageDial(
            downloadBytes = split.downloadBytes,
            uploadBytes = split.uploadBytes,
            widthPx = widthPx,
            heightPx = heightPx,
            density = density,
            theme = theme,
        )
    }

    override fun onWidgetDeleted(context: Context, appWidgetId: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove("fp_$appWidgetId")
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "bytemonitor_circular_widget_cache"

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            force: Boolean = true,
        ) {
            widgetScope.launch {
                CircularUsageWidget().updateWidgetSuspend(context, appWidgetManager, appWidgetId, force = force)
            }
        }
    }
}
