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
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.ui.theme.WidgetThemeResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Shared base class for ByteMonitor's home-screen usage widgets.
 * Centralizes `goAsync()`, lifecycle scheduling, snapshot diffing, and `PendingIntent` setup.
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

    /**
     * Subclasses may override to skip bitmap allocation when rendered output is unchanged
     * (only when `force == false`). Returning `null` skips `AppWidgetManager.updateAppWidget`.
     */
    protected open suspend fun renderBitmapIfNeeded(
        context: Context,
        appWidgetId: Int,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
        force: Boolean,
    ): Bitmap? = renderBitmap(context, widthPx, heightPx, density, theme)

    protected open fun onWidgetDeleted(context: Context, appWidgetId: Int) = Unit

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        runAsync("onEnabled") {
            val interval = runCatching {
                UserPreferencesRepository(context).widgetUpdateInterval.first()
            }.getOrDefault(30)
            WidgetUpdateScheduler.schedule(context, interval, updateExisting = false)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        for (id in appWidgetIds) {
            onWidgetDeleted(context, id)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        if (!hasAnyPlacedWidgets(context)) {
            WidgetUpdateScheduler.schedule(context, 0)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        runAsync("onUpdate") {
            for (id in appWidgetIds) {
                updateWidgetSuspend(context, appWidgetManager, id, force = true)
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
            updateWidgetSuspend(context, appWidgetManager, appWidgetId, force = true)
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
                updateWidgetSuspend(context, manager, id, force = true)
            }
        }
    }

    protected suspend fun updateWidgetSuspend(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        force: Boolean = true,
    ) {
        runCatching {
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val (widthPx, heightPx) = widgetImageSizePx(context, options)
            val bitmap = renderBitmapIfNeeded(
                context = context,
                appWidgetId = appWidgetId,
                widthPx = widthPx,
                heightPx = heightPx,
                density = context.resources.displayMetrics.density,
                theme = WidgetThemeResolver.resolve(context),
                force = force,
            ) ?: return

            val views = RemoteViews(context.packageName, layoutResId)
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_container, pendingIntent)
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
