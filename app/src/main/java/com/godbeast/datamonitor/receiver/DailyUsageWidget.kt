package com.godbeast.datamonitor.receiver

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.utils.WidgetBitmaps
import java.util.Calendar
import kotlinx.coroutines.launch

/**
 * 24-hour daily usage bar-chart widget.
 * Kept in `com.godbeast.datamonitor.receiver` to preserve pinned home-screen widgets on upgrade.
 */
class DailyUsageWidget : BaseUsageWidgetProvider() {
    override val layoutResId: Int = R.layout.widget_daily
    override val imageViewResId: Int = R.id.widget_bars
    override val logTag: String = "DailyUsageWidget"

    override suspend fun renderBitmap(
        context: Context,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap = WidgetBitmaps.hourlyBars(
        values = todayHourlyTotals(context),
        currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
        widthPx = widthPx,
        heightPx = heightPx,
        density = density,
        theme = theme,
    )

    companion object {
        val ACTION_UPDATE_WIDGET: String = BaseUsageWidgetProvider.ACTION_UPDATE_WIDGET

        fun updateAppWidget(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int) {
            widgetScope.launch {
                DailyUsageWidget().updateWidgetSuspend(context, appWidgetManager, appWidgetId)
            }
        }
    }
}
