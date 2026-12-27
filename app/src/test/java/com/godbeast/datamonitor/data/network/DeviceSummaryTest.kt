package com.godbeast.datamonitor.data.network

import android.app.Application
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.ContextWrapper
import android.os.RemoteException
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.viewmodels.AppDetailChartLoader
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [FakeStatsManager::class, FakeStats::class])
class DeviceSummaryTest {
    private val manager = Shadow.newInstanceOf(NetworkStatsManager::class.java)
    private val service = Shadow.extract<FakeStatsManager>(manager)

    @Test fun directDeviceSummaryWinsOverUidSumForAnEntireMonth() {
        service.device = longArrayOf(100, 40)
        val end = 31L * 24 * 60 * 60 * 1000
        assertArrayEquals(longArrayOf(100, 40), manager.deviceSummary(0, 0, end))
        assertEquals(end, service.queryEnd)
        assertFalse(service.usedFallback)
    }

    @Test fun fallbackChoosesOneAggregateExcludesTagsAndClosesTheCursor() {
        service.rows = listOf(
            FakeStats.Row(10200, 100, 20), FakeStats.Row(10300, 30, 10),
            FakeStats.Row(NetworkStats.Bucket.UID_ALL, 125, 25), FakeStats.Row(10200, 30, 10, tag = 7),
        )
        assertArrayEquals(longArrayOf(125, 25), manager.deviceSummary(0, 0, 100))
        assertTrue(service.cursor.closed)
        service.rows = service.rows.filter { it.uid != NetworkStats.Bucket.UID_ALL }
        assertArrayEquals(longArrayOf(130, 30), manager.deviceSummary(1, 0, 100))
        assertTrue(service.cursor.closed)
    }

    @Test fun paddedDetailSlotsAreClippedToTheRequestedWindow() {
        val hour = 3_600_000L
        val bucket = NetworkStats.Bucket()
        FakeStats.Row(10200, 13, 7).fill(bucket)
        ReflectionHelpers.setField(bucket, "mBeginTimeStamp", hour / 2)
        ReflectionHelpers.setField(bucket, "mEndTimeStamp", 5 * hour / 2)
        val starts = listOf(0L, hour, 2 * hour, 3 * hour)
        val totals = LongArray(4)
        bucket.forEachSlot(starts, hour, 4 * hour) { i, rx, tx -> totals[i] += rx + tx }
        assertArrayEquals(longArrayOf(0, 10, 6, 0), totals)
        bucket.forEachSlot(starts, 3 * hour, 4 * hour) { _, _, _ -> fail("outside window") }
    }

    @Test fun beforeBackfillThePeriodSummaryIsNotAssignedToTheFirstDay() = runBlocking {
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getApplicationContext(): Context = this
            override fun getSystemService(name: String): Any? =
                if (name == Context.NETWORK_STATS_SERVICE) manager else super.getSystemService(name)
        }
        val first = LocalDate.now().minusDays(8)
        fun start(offset: Long) = UsageArchive.dayStart(first.plusDays(offset), 0, 0)
        service.rows = listOf(FakeStats.Row(10200, 100, 20))
        service.details = listOf(
            FakeStats.Row(10200, 10, 15, start = start(0), end = start(1)),
            FakeStats.Row(10200, 90, 5, start = start(1), end = start(2)),
        )
        try {
            val chart = AppDetailChartLoader(context, NetworkStatsDataSource(context)).buildChartData(
                setOf(10200), ChartRange.CUSTOM, start(0), start(1), 0, 0, start(8) + 1, start(8), start(0), 0,
            )
            // The fake returns the same values for both transports.
            assertEquals(240L, chart.totalsFor(-1, ChartType.COMBINED).total)
            assertEquals(50L, chart.totalsFor(0, ChartType.COMBINED).total)
            assertEquals(190L, chart.totalsFor(1, ChartType.COMBINED).total)
        } finally {
            UsageHistoryDb.resetInstanceForTest()
            UsageArchive.invalidateClosedWindows()
        }
    }

    @Test fun deviceBucketsPreferAggregateWithoutLeakingItToTheOtherTransport() = runBlocking {
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun getApplicationContext(): Context = this
            override fun getSystemService(name: String): Any? =
                if (name == Context.NETWORK_STATS_SERVICE) manager else super.getSystemService(name)
        }
        service.details = listOf(
            FakeStats.Row(NetworkStats.Bucket.UID_ALL, 10, 8, end = 100),
            FakeStats.Row(10200, 13, 12, end = 100),
        )
        service.wifiDetails = listOf(FakeStats.Row(10200, 4, 3, end = 100))
        val result = NetworkStatsDataSource(context).queryDeviceWindowBuckets(listOf(0L), 0L, 100L)
        assertEquals(10L, result.mobileDown.single())
        assertEquals(8L, result.mobileUp.single())
        assertEquals(4L, result.wifiDown.single())
        assertEquals(3L, result.wifiUp.single())
        assertTrue(service.cursor.closed)
    }

    @Test fun inaccessibleStatsAreDistinctFromZeroBytes() {
        service.denied = true
        assertNull(manager.deviceSummary(0, 0, 100))
        service.denied = false
        assertArrayEquals(longArrayOf(0, 0), manager.deviceSummary(0, 0, 100))
    }
}

@Implements(NetworkStatsManager::class)
class FakeStatsManager {
    var device: LongArray? = null
    var rows = emptyList<FakeStats.Row>()
    var details = emptyList<FakeStats.Row>()
    var wifiDetails = emptyList<FakeStats.Row>()
    var queryEnd = 0L
    var usedFallback = false
    var denied = false
    lateinit var cursor: FakeStats

    @Implementation
    fun querySummaryForDevice(type: Int, subscriber: String?, start: Long, end: Long): NetworkStats.Bucket {
        queryEnd = end
        val bytes = device ?: throw RemoteException()
        return NetworkStats.Bucket().also { FakeStats.Row(-1, bytes[0], bytes[1]).fill(it) }
    }

    @Implementation
    fun queryDetails(type: Int, subscriber: String?, start: Long, end: Long): NetworkStats {
        val stats = Shadow.newInstanceOf(NetworkStats::class.java)
        cursor = Shadow.extract<FakeStats>(stats).apply {
            entries = (if (type == android.net.NetworkCapabilities.TRANSPORT_WIFI) wifiDetails else details).iterator()
        }
        return stats
    }

    @Implementation
    fun queryDetailsForUid(type: Int, subscriber: String?, start: Long, end: Long, uid: Int): NetworkStats {
        val stats = Shadow.newInstanceOf(NetworkStats::class.java)
        cursor = Shadow.extract<FakeStats>(stats).apply {
            entries = details.filter { it.uid == uid && it.start >= start && it.end <= end }.iterator()
        }
        return stats
    }

    @Implementation
    fun querySummary(type: Int, subscriber: String?, start: Long, end: Long): NetworkStats {
        if (denied) throw SecurityException()
        usedFallback = true
        val stats = Shadow.newInstanceOf(NetworkStats::class.java)
        cursor = Shadow.extract<FakeStats>(stats).apply { entries = rows.iterator() }
        return stats
    }
}

@Implements(NetworkStats::class)
class FakeStats {
    data class Row(val uid: Int, val rx: Long, val tx: Long, val tag: Int = 0, val start: Long = 0, val end: Long = 0) {
        fun fill(bucket: NetworkStats.Bucket) {
            ReflectionHelpers.setField(bucket, "mBeginTimeStamp", start)
            ReflectionHelpers.setField(bucket, "mEndTimeStamp", end)
            ReflectionHelpers.setField(bucket, "mUid", uid)
            ReflectionHelpers.setField(bucket, "mRxBytes", rx)
            ReflectionHelpers.setField(bucket, "mTxBytes", tx)
            ReflectionHelpers.setField(bucket, "mTag", tag)
        }
    }

    lateinit var entries: Iterator<Row>
    var closed = false

    @Implementation fun hasNextBucket() = entries.hasNext()

    @Implementation fun getNextBucket(bucket: NetworkStats.Bucket): Boolean {
        if (!entries.hasNext()) return false
        entries.next().fill(bucket)
        return true
    }

    @Implementation fun close() {
        closed = true
    }
}
