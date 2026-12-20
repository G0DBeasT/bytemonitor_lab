package com.godbeast.datamonitor.receiver

import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.test.platform.app.InstrumentationRegistry
import com.godbeast.datamonitor.R
import org.junit.Test

class WidgetPreviewTest {
    @Test
    fun launcherCanInflateAllPreviewLayouts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            val parent = FrameLayout(context)
            // Launcher previews enforce a narrower set of views than LayoutInflater.
            val previews = listOf(
                R.layout.widget_daily_preview,
                R.layout.widget_monthly_preview,
                R.layout.widget_circular_preview,
            )
            for (layout in previews) {
                RemoteViews(context.packageName, layout).apply(context, parent)
            }
        }
    }
}
