package com.godbeast.datamonitor.receiver

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.widget.RemoteViews
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.MainActivity
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.ui.theme.WidgetThemeResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Shared base class for ByteMonitor's home-screen usage widgets.
 * Centralizes `goAsync()`, `onUpdate`, `onAppWidgetOptionsChanged`, `onReceive`, and `PendingIntent` setup.
 */
abstract class BaseUsageWidgetProvider : AppWidgetProvider() {

    @get:LayoutRes
    protected abstract val layoutResId: Int

    @get:IdRes
    protected abstract val imageViewResId: Int

    protected abstract val logTag: String

    protected abstract suspend fun renderBitmap(
        context: Context,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        runAsync("onUpdate") {
            for (id in appWidgetIds) {
                updateWidgetSuspend(context, appWidgetManager, id)
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        runAsync("onAppWidgetOptionsChanged") {
            updateWidgetSuspend(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_UPDATE_WIDGET) return
        runAsync("onReceive") {
            val manager = AppWidgetManager.getInstance(context)
            val existing = manager.getAppWidgetIds(ComponentName(context, javaClass))
            val extraId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            val targetIds = if (extraId != AppWidgetManager.INVALID_APPWIDGET_ID && extraId !in existing) {
                existing + extraId
            } else {
                existing
            }
            for (id in targetIds) {
                updateWidgetSuspend(context, manager, id)
            }
        }
    }

    protected suspend fun updateWidgetSuspend(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
    ) {
        runCatching {
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val views = RemoteViews(context.packageName, layoutResId)
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)

            val (widthPx, heightPx) = widgetImageSizePx(context, options)
            val bitmap = renderBitmap(
                context = context,
                widthPx = widthPx,
                heightPx = heightPx,
                density = context.resources.displayMetrics.density,
                theme = WidgetThemeResolver.resolve(context),
            )
            views.setImageViewBitmap(imageViewResId, bitmap)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }.onFailure { error ->
            Log.e(logTag, "Error updating widget $appWidgetId", error)
        }
    }

    private fun runAsync(op: String, block: suspend () -> Unit) {
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                block()
            } catch (e: Exception) {
                Log.e(logTag, "Error in $op", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        val ACTION_UPDATE_WIDGET = "${BuildConfig.APPLICATION_ID}.ACTION_UPDATE_WIDGET"
        internal val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
