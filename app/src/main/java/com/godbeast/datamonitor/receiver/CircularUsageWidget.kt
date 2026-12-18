package com.godbeast.datamonitor.receiver

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.util.SizeF
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.utils.WidgetBitmaps
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 3x2 Material 3 circular data usage widget.
 * Single dual-color boundary ring synced with app graph Download/Upload theme colors,
 * with snapshot diffing to avoid redundant bitmap allocations on periodic background ticks.
 */
class CircularUsageWidget : BaseUsageWidgetProvider<UsageSplit>() {
    override val layoutResId: Int = R.layout.widget_circular
    override val imageViewResId: Int = R.id.widget_circular_image
    override val logTag: String = "CircularUsageWidget"
    override val minWidthDp: Float = 110f
    override val minPortraitHeightDp: Float = 110f
    override val minLandscapeHeightDp: Float = 110f
    override val defaultPortraitWidthDp: Float = 180f
    override val defaultPortraitHeightDp: Float = 180f

    override suspend fun loadData(context: Context): UsageSplit = todayDownloadUploadTotals(context)
    internal override suspend fun loadBatchData(batch: WidgetBatch) = batch.today.split

    override fun shouldSkipUpdate(
        context: Context,
        appWidgetId: Int,
        data: UsageSplit,
        sizesDp: List<SizeF>,
        theme: WidgetThemeColors,
        force: Boolean,
    ): Boolean {
        val totalStr = WidgetBitmaps.formatCompactParts(data.totalBytes).let { "${it.first}${it.second}" }
        val dlStr = WidgetBitmaps.formatCompactParts(data.downloadBytes).let { "${it.first}${it.second}" }
        val ulStr = WidgetBitmaps.formatCompactParts(data.uploadBytes).let { "${it.first}${it.second}" }
        val ratioTenthsDeg = if (data.totalBytes > 0L) {
            ((data.downloadBytes.toDouble() / data.totalBytes.toDouble()) * 720.0).roundToInt()
        } else {
            -1
        }
        val sizeKey = sizesDp.joinToString(",") { "${it.width.roundToInt()}x${it.height.roundToInt()}" }
        val fingerprint = "$totalStr|$dlStr|$ulStr|$ratioTenthsDeg|$sizeKey|${theme.hashCode()}"

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = "fp_$appWidgetId"
        if (!force && prefs.getString(key, null) == fingerprint) {
            return true
        }
        prefs.edit().putString(key, fingerprint).apply()
        return false
    }

    override fun renderBitmap(
        data: UsageSplit,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap = WidgetBitmaps.circularUsageDial(
        downloadBytes = data.downloadBytes,
        uploadBytes = data.uploadBytes,
        widthPx = widthPx,
        heightPx = heightPx,
        density = density,
        theme = theme,
    )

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
