package com.godbeast.datamonitor.receiver

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.MainActivity
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.ui.theme.WidgetThemeResolver
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Shared base class for ByteMonitor's home-screen usage widgets.
 * Renders orientation-independent size-mapped RemoteViews (API 31+ SizeF map,
 * API 29-30 portrait+landscape pair) so background updates in landscape apps
 * never deform portrait home-screen widgets.
 */
abstract class BaseUsageWidgetProvider<TData> : AppWidgetProvider() {

    @get:LayoutRes
    protected abstract val layoutResId: Int

    @get:IdRes
    protected abstract val imageViewResId: Int

    protected abstract val logTag: String

    /** True for card widgets whose XML layout provides `widget_bg_fill` + `widget_bg_stroke`. */
    protected open val usesXmlCardBackground: Boolean = false

    /** Padding in dp applied on the content ImageView inside XML (subtracted from bitmap aspect). */
    protected open val contentInsetDp: Float = 0f

    protected open val minWidthDp: Float = 180f
    protected open val minPortraitHeightDp: Float = 72f
    protected open val minLandscapeHeightDp: Float = 68f
    protected open val defaultPortraitWidthDp: Float = 200f
    protected open val defaultPortraitHeightDp: Float = 88f

    /** Loads usage data once per widget update, shared across all rendered SizeF variants. */
    protected abstract suspend fun loadData(context: Context): TData

    /** Optional hook to skip bitmap rendering when data, sizes, and theme are unchanged. */
    protected open fun shouldSkipUpdate(
        context: Context,
        appWidgetId: Int,
        data: TData,
        sizesDp: List<SizeF>,
        theme: WidgetThemeColors,
        force: Boolean,
    ): Boolean = false

    protected abstract fun renderBitmap(
        data: TData,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap

    protected open fun onWidgetDeleted(context: Context, appWidgetId: Int) = Unit

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetUpdateScheduler.schedule(context, enabled = true, updateExisting = false)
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
            WidgetUpdateScheduler.schedule(context, enabled = false)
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
            updateWidgetSuspend(
                context = context,
                appWidgetManager = appWidgetManager,
                appWidgetId = appWidgetId,
                force = true,
                optionsOverride = newOptions,
            )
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
        optionsOverride: Bundle? = null,
    ) {
        runCatching {
            val options = optionsOverride ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
            val sizes = resolveWidgetOrientationSizes(
                options = options,
                minWidthDp = minWidthDp,
                minPortraitHeightDp = minPortraitHeightDp,
                minLandscapeHeightDp = minLandscapeHeightDp,
                defaultPortraitWidthDp = defaultPortraitWidthDp,
                defaultPortraitHeightDp = defaultPortraitHeightDp,
            )
            val allSizes = listOf(sizes.portraitDp, sizes.landscapeDp)

            val theme = WidgetThemeResolver.resolve(context)
            val data = loadData(context)
            if (shouldSkipUpdate(context, appWidgetId, data, allSizes, theme, force)) {
                return
            }

            val density = context.resources.displayMetrics.density
            val pendingIntent = PendingIntent.getActivity(
                context,
                appWidgetId,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val sameSize =
                sizes.portraitDp.width.roundToInt() == sizes.landscapeDp.width.roundToInt() &&
                    sizes.portraitDp.height.roundToInt() == sizes.landscapeDp.height.roundToInt()

            val rootViews: RemoteViews = if (sameSize) {
                buildSingleRemoteViews(
                    context, data, sizes.portraitDp, density, variantCount = 1, theme, pendingIntent,
                )
            } else {
                val portraitViews = buildSingleRemoteViews(
                    context, data, sizes.portraitDp, density, variantCount = 2, theme, pendingIntent,
                )
                val landscapeViews = buildSingleRemoteViews(
                    context, data, sizes.landscapeDp, density, variantCount = 2, theme, pendingIntent,
                )
                @Suppress("DEPRECATION")
                RemoteViews(landscapeViews, portraitViews)
            }

            appWidgetManager.updateAppWidget(appWidgetId, rootViews)
        }.onFailure { error ->
            Log.e(logTag, "Error updating widget $appWidgetId", error)
        }
    }

    private fun buildSingleRemoteViews(
        context: Context,
        data: TData,
        sizeDp: SizeF,
        displayDensity: Float,
        variantCount: Int,
        theme: WidgetThemeColors,
        pendingIntent: PendingIntent,
    ): RemoteViews {
        val spec = computeWidgetBitmapSpec(
            sizeDp = sizeDp,
            displayDensity = displayDensity,
            insetDp = contentInsetDp,
            variantCount = variantCount,
        )
        val bitmap = renderBitmap(
            data = data,
            widthPx = spec.widthPx,
            heightPx = spec.heightPx,
            density = spec.effectiveDensity,
            theme = theme,
        )

        return RemoteViews(context.packageName, layoutResId).apply {
            setOnClickPendingIntent(R.id.widget_container, pendingIntent)
            if (usesXmlCardBackground) {
                applyCardLayer(R.id.widget_bg_fill, theme.cardBackground, theme.backgroundOpacity)
                applyCardLayer(R.id.widget_bg_stroke, theme.cardBorder, theme.backgroundOpacity)
            }
            setImageViewBitmap(imageViewResId, bitmap)
        }
    }

    private fun RemoteViews.applyCardLayer(@IdRes viewId: Int, argb: Int, opacity: Float) {
        val alpha = Color.alpha(argb)
        if (opacity <= 0.005f || alpha <= 0) {
            setViewVisibility(viewId, View.GONE)
            return
        }
        setViewVisibility(viewId, View.VISIBLE)
        val opaqueRgb = argb or 0xFF000000.toInt()
        setInt(viewId, "setColorFilter", opaqueRgb)
        setInt(viewId, "setImageAlpha", alpha)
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
