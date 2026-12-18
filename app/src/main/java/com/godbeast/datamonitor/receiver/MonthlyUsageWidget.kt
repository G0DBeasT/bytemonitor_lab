package com.godbeast.datamonitor.receiver

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.utils.WidgetBitmaps
import kotlinx.coroutines.launch

/**
 * Current-month daily usage heatmap widget.
 * Kept in `com.godbeast.datamonitor.receiver` to preserve pinned home-screen widgets on upgrade.
 */
class MonthlyUsageWidget : BaseUsageWidgetProvider<Pair<LongArray, Int>>() {
    override val layoutResId: Int = R.layout.widget_monthly
    override val imageViewResId: Int = R.id.widget_heatmap
    override val logTag: String = "MonthlyUsageWidget"
    override val usesXmlCardBackground: Boolean = true
    override val contentInsetDp: Float = 8f

    override suspend fun loadData(context: Context): Pair<LongArray, Int> = currentMonthDailyTotals(context)
    internal override suspend fun loadBatchData(batch: WidgetBatch) = batch.month

    override fun renderBitmap(
        data: Pair<LongArray, Int>,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap {
        val (values, elapsedDay) = data
        return WidgetBitmaps.monthHeatmap(
            values = values,
            daysInMonth = values.size,
            elapsedDay = elapsedDay,
            widthPx = widthPx,
            heightPx = heightPx,
            density = density,
            theme = theme,
            drawCard = false,
        )
    }

    companion object {
        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            widgetScope.launch {
                MonthlyUsageWidget().updateWidgetSuspend(context, appWidgetManager, appWidgetId)
            }
        }
    }
}
