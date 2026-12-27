package com.godbeast.datamonitor.receiver

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.util.LruCache
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.ui.theme.WidgetThemeResolver
import com.godbeast.datamonitor.utils.WidgetBitmaps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class WidgetRequest(
    val provider: BaseUsageWidgetProvider<*>,
    val id: Int,
    val force: Boolean,
    val options: Bundle? = null,
)

/** Only shared within a single redraw. No stale counters, palettes or bitmaps survive it. */
internal class WidgetBatch(
    val context: Context,
    val theme: WidgetThemeColors,
    includeToday: Boolean,
) {
    val today by lazy { readTodayUsage(context) }
    val month by lazy { currentMonthDailyTotals(context, if (includeToday) today else null) }

    private val images = LruCache<Pair<Int, WidgetBitmapSpec>, Bitmap>(4)

    fun image(layout: Int, spec: WidgetBitmapSpec, draw: () -> Bitmap): Bitmap {
        // A dial only uses the shorter side and density, even when its host rotates.
        val key = if (layout == R.layout.widget_circular) {
            val size = WidgetBitmaps.dialSizePx(spec.widthPx, spec.heightPx)
            layout to WidgetBitmapSpec(size, size, spec.effectiveDensity)
        } else {
            layout to spec
        }
        return images.get(key) ?: draw().also { images.put(key, it) }
    }
}

/** Merge a burst into one render per widget ID. Resizes and forced redraws take priority. */
internal object WidgetRefresh {
    private val renderLock = Mutex()
    private val waiting = LinkedHashMap<Int, WidgetRequest>()
    private var pending: Deferred<Unit>? = null

    suspend fun submit(context: Context, manager: AppWidgetManager, requests: List<WidgetRequest>) {
        if (requests.isEmpty()) return
        val app = context.applicationContext
        val task = synchronized(waiting) {
            for (request in requests) {
                val previous = waiting[request.id]
                waiting[request.id] = if (previous == null) request else request.copy(
                    force = request.force || previous.force,
                    options = request.options ?: previous.options,
                )
            }
            pending ?: BaseUsageWidgetProvider.widgetScope.async {
                delay(75L)
                renderLock.withLock {
                    val work = synchronized(waiting) {
                        pending = null
                        waiting.values.toList().also { waiting.clear() }
                    }
                    val batch = WidgetBatch(
                        app, WidgetThemeResolver.resolve(app),
                        work.any { it.provider is DailyUsageWidget || it.provider is CircularUsageWidget },
                    )
                    for (request in work) request.provider.renderWidget(batch, manager, request)
                }
            }.also { pending = it }
        }
        try {
            task.await()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("WidgetRefresh", "Unable to prepare widget updates", error)
        }
    }
}
