package com.godbeast.datamonitor.data.history

import android.app.Application
import android.app.usage.NetworkStats.Bucket.UID_REMOVED
import android.app.usage.NetworkStats.Bucket.UID_TETHERING
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppHourRow
import com.godbeast.datamonitor.data.history.db.DayUsage
import com.godbeast.datamonitor.data.network.NetworkStatsDataSource
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.receiver.TodayUsage
import com.godbeast.datamonitor.receiver.UsageSplit
import com.godbeast.datamonitor.receiver.currentMonthDailyTotals
import com.godbeast.datamonitor.ui.viewmodels.AppDetailChartLoader
import com.godbeast.datamonitor.ui.viewmodels.HomeChartLoader
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UsageAccountingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = UsageHistoryDb.get(context)
    private val date = LocalDate.now().minusDays(10)
    private val day = date.toEpochDay()
    private fun start(offset: Long) = UsageArchive.dayStart(date.plusDays(offset), 0, 0)
    private fun hour(uid: Int, h: Int, rx: Long, tx: Long = 0, wifi: Long = 0) =
        AppHourRow(uid, HourBlob.encode(mapOf(h to longArrayOf(rx, tx, wifi, 0))))
    private fun apps() = AppUsageArchive.appsForWindow(context, start(0), start(1) - 1, 0, 0, Int.MAX_VALUE)!!

    @After fun close() {
        UsageHistoryDb.resetInstanceForTest()
        UsageArchive.invalidateClosedWindows()
        AppUsageResolver.clearCache()
    }

    @Test fun restoringBeforeAndAfterUninstallKeepsBothRowsButCountsTrafficOnce() = runBlocking {
        val bytes = 1_500_000_000L
        db.upsert(DayUsage(day, bytes, 0, 0, 0))
        db.recordDayHours(day, listOf(hour(11300, 7, bytes)), 0xffffff)
        val file = File(context.cacheDir, "before.bmarchive")
        try {
            assertTrue(ArchiveBackup.exportArchive(context, Uri.fromFile(file)))
            db.recordDayHours(day, listOf(AppHourRow(11300, byteArrayOf()), hour(UID_REMOVED, 7, bytes)), 0xffffff)
            repeat(2) {
                assertTrue(ArchiveBackup.importArchive(context, Uri.fromFile(file)))
                assertEquals(bytes, apps().sumOf { it.total })
                assertEquals(bytes, ArchivedAppUsage(context).hourlyTotals(day).getValue(7).sum())
                assertEquals(2L * bytes, db.dayHourlyTotalBytes(day))
                assertEquals(2, db.readAppHours(day).size)
                assertEquals(bytes, db.read(day, day).single().total)
            }
        } finally {
            file.delete()
        }
    }

    @Test fun overlapIsBoundedByDirectionHourDeviceExcessAndPackageOwnership() {
        val installed = 11301
        shadowOf(context.packageManager).setPackagesForUid(installed, "test.still.installed")
        db.recordDayHours(day, listOf(
            hour(UID_REMOVED, 7, 60, 20),
            hour(11302, 7, 40, 20, 40),
            hour(11303, 8, 40),
            hour(installed, 7, 20),
            hour(UID_TETHERING, 7, 20),
        ), 0xffffff)
        // No independent evidence of duplication yet.
        assertEquals(260L, apps().sumOf { it.total })
        db.upsert(DayUsage(day, 180, 40, 40, 0))
        assertEquals(260L, apps().sumOf { it.total })
        db.upsert(DayUsage(day, 170, 40, 40, 0))
        val result = apps().associateBy { it.uid }
        assertEquals(250L, result.values.sumOf { it.total })
        assertEquals(AppUsageSlice(11302, 30, 20, 40, 0), result[11302])
        assertEquals(40L, result.getValue(11303).total)
        assertEquals(20L, result.getValue(installed).total)
        assertEquals(20L, result.getValue(UID_TETHERING).total)
        db.upsert(DayUsage(day, 50, 40, 40, 0))
        assertEquals(220L, apps().sumOf { it.total })
        assertEquals(260L, db.dayHourlyTotalBytes(day))
    }

    @Test fun sparseDeviceHistoryOnlyFillsDaysThatAreActuallyMissing() {
        db.upsertAll(listOf(DayUsage(day, 40, 20, 3, 1), DayUsage(day + 2, 0, 0, 0, 0)))
        db.upsertAppDays(listOf(
            AppDayRow(day, 42, 200, 0, 0, 0),
            AppDayRow(day + 1, 42, 5, 6, 7, 8),
            AppDayRow(day + 2, 42, 200, 0, 0, 0),
        ))
        assertEquals(
            DayUsage(day, 45, 26, 10, 9),
            UsageArchive.readClosedWindow(context, start(0), start(3) - 1, 0, 0),
        )
    }

    @Test fun monthlyWidgetPrefersDeviceTotalsAndSharesTodaysCounter() {
        val monthStart = date.minusMonths(1).withDayOfMonth(1)
        val epoch = monthStart.toEpochDay()
        db.upsert(DayUsage(epoch, 10, 20, 30, 40))
        db.upsertAppDays(listOf(
            AppDayRow(epoch, UID_TETHERING, 200, 0, 0, 0),
            AppDayRow(epoch + 1, UID_TETHERING, 150, 0, 0, 0),
        ))
        val now = UsageArchive.dayStart(monthStart.plusDays(2), 0, 0) + 3_600_000
        val today = TodayUsage(LongArray(24), UsageSplit(10, 5), now)
        val (totals, elapsed) = currentMonthDailyTotals(context, today)
        assertEquals(3, elapsed)
        assertArrayEquals(longArrayOf(100, 150, 15), totals.copyOf(3))
    }

    @Test fun liveTrafficStartsAtMidnightAndCannotOverlapClosedDays() {
        val today = LocalDate.now()
        val midnight = UsageArchive.dayStart(today, 0, 0)
        val yesterday = today.minusDays(1)
        db.upsertAppDays(listOf(AppDayRow(yesterday.toEpochDay(), 7, 12, 0, 0, 0)))
        val result = UsageArchive.appSlicesForWindow(
            context, UsageArchive.dayStart(yesterday, 0, 0), System.currentTimeMillis(), 0, 0,
        ) { start, _ ->
            assertEquals(midnight, start)
            mapOf(7 to longArrayOf(7, 0, 3, 0))
        }
        assertEquals(AppUsageSlice(7, 19, 0, 3, 0), result.single())
    }

    @Test fun emptyOrIncompleteRefreshCannotReplaceRestoredBytes() {
        val row = DayUsage(day, 100, 30, 20, 7)
        db.upsert(row)
        db.mergeCapturedTotals(listOf(DayUsage(day, 0, 0, 0, 0)))
        assertEquals(row, db.read(day, day).single())
        db.mergeCapturedTotals(listOf(DayUsage(day, 101, 30, 0, 0)))
        assertEquals(row.copy(cellularRx = 101), db.read(day, day).single())
    }

    @Test fun listAndDetailPreferFinishedHoursAndUseDayFallbackWhenIncomplete() = runBlocking {
        db.recordDayHours(day, listOf(hour(UID_TETHERING, 23, 300, 20, 100)), 0xffffff)
        db.recordDayHours(day + 1, listOf(hour(UID_TETHERING, 0, 42)), 1)
        db.upsertAppDays(listOf(
            AppDayRow(day, UID_TETHERING, 10, 20, 100, 0),
            AppDayRow(day + 1, UID_TETHERING, 50, 30, 0, 0),
        ))
        val list = UsageArchive.appSlicesForWindow(context, start(0), start(2) - 1, 0, 0) { _, _ ->
            error("unexpected OS query")
        }
        val chart = AppDetailChartLoader(context, NetworkStatsDataSource(context)).buildChartData(
            setOf(UID_TETHERING), ChartRange.CUSTOM, start(0), start(1), 0, 0,
            start(10) + 1, start(10), start(0), 0,
        )
        assertEquals(500L, list.single().total)
        assertEquals(list.single().total, chart.totalsFor(-1, ChartType.COMBINED).total)
        assertEquals(400L, chart.totalsFor(-1, ChartType.MOBILE).total)
        assertEquals(100L, chart.totalsFor(-1, ChartType.WIFI).total)
        assertEquals(420L, chart.totalsFor(0, ChartType.COMBINED).total)
        assertEquals(80L, chart.totalsFor(1, ChartType.COMBINED).total)
    }

    @Test fun homeUsesIndependentDeviceCountersEvenIfAppRowsAreLarger() = runBlocking {
        db.recordDayHours(day, listOf(hour(UID_TETHERING, 10, 300)), 0xffffff)
        db.upsert(DayUsage(day, 110, 40, 25, 5))
        val data = HomeChartLoader(context, NetworkStatsDataSource(context)).buildChartData(
            ChartRange.TODAY, 0, 0, 0, 0, start(10) + 1, start(10), start(0), -10,
        )
        assertEquals(180L, data.totalsFor(-1, ChartType.COMBINED).total)
        assertEquals(150L, data.totalsFor(-1, ChartType.MOBILE).total)
        assertEquals(30L, data.totalsFor(-1, ChartType.WIFI).total)
    }
}
