package com.godbeast.datamonitor.data.history

import android.app.Application
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.DayUsage
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.ui.viewmodels.AppDetailViewModel
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PeriodStateTest {
    // Robolectric has no network stats binder. Simulate an empty OS history.
    private val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
        private val stats = Shadow.newInstanceOf(NetworkStatsManager::class.java)
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? =
            if (name == Context.NETWORK_STATS_SERVICE) stats else super.getSystemService(name)
    }
    private val day = LocalDate.now().minusDays(45)
    private val start = UsageArchive.dayStart(day, 0, 0)
    private val end = UsageArchive.dayStart(day.plusDays(1), 0, 0)
    private val db = UsageHistoryDb.get(context)

    @After fun cleanup() {
        UsageHistoryDb.resetInstanceForTest()
        UsageArchive.invalidateClosedWindows()
    }

    private fun awaitChart(ready: () -> Boolean) = runBlocking {
        withTimeout(10000) {
            while (!ready()) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }
    }

    @Test fun periodSwitchClearsSelectionAndPublishesArchivedTotals() {
        val repo = UserPreferencesRepository(context)
        val home = HomeViewModel(context, repo)
        val row = AppUsageInfo("test.app", "Test", null, 150, 110, 40, 100, 50, 80, 20, 30, 20, setOf(7))
        val detail = AppDetailViewModel(context, row)
        try {
            assertEquals(150L, detail.periodTotalBytes)
            assertEquals(24, detail.chartBuckets.size)
            awaitChart { !home.isChartLoading && !detail.isChartLoading }
            assertEquals(0L, home.periodTotalBytes)
            assertEquals(0L, detail.periodTotalBytes)
            db.upsert(DayUsage(day.toEpochDay(), 10, 20, 30, 40))
            db.upsertAppDays(listOf(AppDayRow(day.toEpochDay(), 7, 1, 2, 3, 4)))
            home.setChartCustomRange(end, start)
            detail.setChartCustomRange(end, start)
            detail.setChartRange(ChartRange.CUSTOM)
            awaitChart { home.chartRange == ChartRange.CUSTOM && !home.isChartLoading && !detail.isChartLoading }
            assertEquals(100L, home.periodTotalBytes)
            assertEquals(10L, detail.periodTotalBytes)
            home.selectChartBucket(0)
            detail.selectChartBucket(0)
            assertEquals(100L, home.periodTotalBytes)
            assertEquals(10L, detail.periodTotalBytes)
            home.selectChartBucket(1)
            detail.selectChartBucket(1)
            assertEquals(0L, home.periodTotalBytes)
            assertEquals(0L, detail.periodTotalBytes)
            home.selectChartBucket(1)
            detail.selectChartBucket(1)
            assertEquals(100L, home.periodTotalBytes)
            assertEquals(10L, detail.periodTotalBytes)
            home.setChartRange(ChartRange.WEEK)
            detail.setChartRange(ChartRange.WEEK)
            assertEquals(-1, home.chartSelectedIndex)
            assertEquals(-1, detail.chartSelectedIndex)
            assertEquals(7, home.chartBuckets.size)
            assertEquals(7, detail.chartBuckets.size)

            // Supersede multiple in-flight loads before any one can publish.
            for (range in listOf(ChartRange.YEAR, ChartRange.MONTH, ChartRange.TODAY)) {
                home.setChartRange(range)
                detail.setChartRange(range)
            }
            home.setChartCustomRange(start, end)
            detail.setChartRange(ChartRange.CUSTOM)
            awaitChart {
                !home.isChartLoading && !home.isHomeAppsLoading && !detail.isChartLoading &&
                    home.chartRange == ChartRange.CUSTOM && detail.chartRange == ChartRange.CUSTOM
            }
            assertEquals(2, home.chartBuckets.size)
            assertEquals(2, detail.chartBuckets.size)
            assertEquals(100L, home.periodTotalBytes)
            assertEquals(10L, detail.periodTotalBytes)
        } finally {
            val jobs = listOf(home, detail).map { it.viewModelScope.coroutineContext[Job]!! }
            jobs.forEach { it.cancel() }
            awaitChart { jobs.all { it.isCompleted } }
        }
    }
}
