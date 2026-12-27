package com.godbeast.datamonitor.receiver

import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.SizeF
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.ui.theme.WidgetThemeResolver
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WidgetRefreshTest {
    @Test fun onlyEquivalentDialImagesAreSharedWithinOneRedraw() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val theme = WidgetThemeResolver.resolve(context)
        val batch = WidgetBatch(context, theme, includeToday = false)
        val portrait = WidgetBitmapSpec(180, 240, 2f)
        val landscape = WidgetBitmapSpec(240, 180, 2f)
        fun render(spec: WidgetBitmapSpec, layout: Int = R.layout.widget_circular) =
            batch.image(layout, spec) { createBitmap(1, 1) }

        val dial = render(portrait)
        assertSame(dial, render(landscape))
        assertNotSame(dial, render(landscape.copy(effectiveDensity = 1f)))
        assertNotSame(dial, render(landscape.copy(heightPx = 190)))
        assertNotSame(render(portrait, R.layout.widget_daily), render(landscape, R.layout.widget_daily))
        val nextBatch = WidgetBatch(context, theme, includeToday = false)
        assertNotSame(dial, nextBatch.image(R.layout.widget_circular, portrait) { createBitmap(1, 1) })
    }

    @Test fun duplicateRequestsShareOneRenderAndKeepForceAndResize() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = AppWidgetManager.getInstance(context)
        val updates = mutableListOf<Pair<Int, Boolean>>()
        val provider = object : BaseUsageWidgetProvider<Unit>() {
            override val logTag = "test"
            override val layoutResId = R.layout.widget_daily
            override val imageViewResId = R.id.widget_bars
            override suspend fun loadData(context: Context) = Unit
            override fun shouldSkipUpdate(
                context: Context, appWidgetId: Int, data: Unit, sizesDp: List<SizeF>,
                theme: WidgetThemeColors, force: Boolean,
            ): Boolean {
                updates.add(sizesDp.first().width.toInt() to force)
                return true
            }
            override fun renderBitmap(
                data: Unit, widthPx: Int, heightPx: Int, density: Float, theme: WidgetThemeColors,
            ): Bitmap = error("Skipped widgets do not need a bitmap")
        }
        val resize = Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 310)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 470)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 160)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 250)
        }
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            WidgetRefresh.submit(context, manager, listOf(WidgetRequest(provider, 10, true)))
        }
        WidgetRefresh.submit(context, manager, listOf(WidgetRequest(provider, 10, false, resize)))
        first.join()
        assertEquals(1, updates.size)
        assertTrue(updates.single().second)
        assertEquals(310, updates.single().first)
    }
}
