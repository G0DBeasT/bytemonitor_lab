package com.godbeast.datamonitor.data.history

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppHourRow
import com.godbeast.datamonitor.data.history.db.DayUsage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ArchiveIntegrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = UsageHistoryDb.get(context)
    private val first = LocalDate.now().minusDays(14)
    private val day = first.toEpochDay()
    private fun start(offset: Long) = UsageArchive.dayStart(first.plusDays(offset), 0, 0)
    private fun apps(days: Long, limit: Int = 10) =
        AppUsageArchive.appsForWindow(context, start(0), start(days) - 1, 0, 0, limit)

    @After fun close() {
        UsageHistoryDb.resetInstanceForTest()
        UsageArchive.invalidateClosedWindows()
    }

    @Test fun missingDiffersFromRecordedZeroAndBoundsAreInclusive() {
        assertNull(apps(1))
        db.upsertAll(listOf(DayUsage(day, 0, 0, 0, 0), DayUsage(day + 1, 10, 20, 30, 40)))
        assertTrue(apps(1)!!.isEmpty())
        assertEquals(day + 1, db.earliestUsageDay())
        assertEquals(100L, UsageArchive.readClosedWindow(context, start(0), start(2) - 1, 0, 0)!!.total)
        assertNull(UsageArchive.readClosedWindow(context, start(0) + 2000, start(2) - 1, 0, 0))
    }

    @Test fun fullHourCoverageWinsOverDayAndUidTotalsAreRankedAfterMerging() {
        val blob = HourBlob.encode(mapOf(1 to longArrayOf(2, 3, 4, 5)))
        db.recordDayHours(day, listOf(AppHourRow(7, blob)), 0xffffff)
        db.upsertAppDays(listOf(
            AppDayRow(day, 7, 999, 0, 0, 0),
            AppDayRow(day + 1, 7, 1, 2, 3, 4),
            AppDayRow(day + 1, 8, 22, 0, 0, 0),
        ))
        assertEquals(listOf(AppUsageSlice(7, 3, 5, 7, 9)), apps(2, 1))
        assertEquals(listOf(7, 8), apps(2)!!.map { it.uid })
        assertEquals(day + 1, db.earliestAppUsageDay(listOf(8)))
        assertNull(db.earliestAppUsageDay(listOf(99)))
    }

    @Test fun windowAggregatesAcrossPagesWithoutCountingRowsOutsideTheBounds() {
        val firstDay = first.minusDays(15)
        val key = firstDay.toEpochDay()
        val blob = HourBlob.encode(mapOf(1 to longArrayOf(2, 3, 4, 5)))
        db.recordDayHours(key + 13, listOf(AppHourRow(7, blob)), 0xffffff)
        db.upsertAppDays(listOf(
            AppDayRow(key - 1, 7, 99, 0, 0, 0),
            AppDayRow(key, 7, 1, 0, 0, 0),
            AppDayRow(key + 13, 7, 99, 0, 0, 0),
            AppDayRow(key + 14, 7, 0, 1, 0, 0),
            AppDayRow(key + 15, 7, 99, 0, 0, 0),
        ))
        val result = AppUsageArchive.appsForWindow(
            context, UsageArchive.dayStart(firstDay, 0, 0), start(0) - 1, 0, 0, 10,
        )
        assertEquals(listOf(AppUsageSlice(7, 3, 4, 4, 5)), result)
    }

    @Test fun restoringDailyRowsPreservesLargeCountersAndRanksOnlyTheRequestedDays() = runBlocking {
        val file = File(context.cacheDir, "daily.bmarchive")
        val large = 1L shl 34
        val rows = listOf(
            AppDayRow(day, 11, large, 4, 0, 9),
            AppDayRow(day, 12, 0, 0, large, 0),
            AppDayRow(day + 1, 11, 8, 0, 7, 0),
        )
        db.upsertAppDays(rows)
        db.upsert(DayUsage(day, large, 4, large, 9))
        assertTrue(ArchiveBackup.exportArchive(context, Uri.fromFile(file)))
        db.upsertAppDays(listOf(rows.first().copy(cellularRx = 1, wifiTx = 10)))
        repeat(2) { assertTrue(ArchiveBackup.importArchive(context, Uri.fromFile(file))) }
        assertEquals(listOf(rows.first().copy(wifiTx = 10), rows.last()),
            db.readAppDaysForUids(day, day + 1, listOf(11)))
        assertEquals(listOf(AppUsageSlice(11, large, 4, 0, 10)), apps(1, 1))
        assertEquals(listOf(AppUsageSlice(11, large + 8, 4, 7, 10)), apps(2, 1))
    }

    @Test fun captureAndRescueRetainExistingCountersWithDifferentMergeRules() {
        val before = longArrayOf(4, 0, 1, 2)
        val existing = mapOf(7 to AppHourRow(7, HourBlob.encode(mapOf(1 to before))))
        val samples = mapOf(7 to mapOf(1 to longArrayOf(1, 2, 3, 4), 2 to before))
        val captured = ArchiveHourMerger.capture(existing, samples, setOf(1))
        val merged = HourBlob.decode(captured.single().hours)
        assertEquals(setOf(1), merged.keys)
        assertArrayEquals(longArrayOf(4, 2, 3, 4), merged[1])
        val rescued = ArchiveHourMerger.rescue(existing, samples)
        val restored = HourBlob.decode(rescued.single().hours)
        assertArrayEquals(before, restored[1])
        assertArrayEquals(before, restored[2])
        db.recordDayHours(day, rescued, 6)
        db.recordDayHours(day + 1, emptyList(), 6)
        assertEquals(setOf(day), db.daysWithHourlyTraffic(day, day + 1))
    }

    @Test fun retentionMovesClosedHoursToOlderTiersOnce() = runBlocking {
        val old = first.minusYears(6)
        val key = old.toEpochDay()
        val blob = HourBlob.encode(mapOf(8 to longArrayOf(1, 2, 3, 4)))
        db.recordDayHours(key, listOf(AppHourRow(7, blob)), 0xffffff)
        repeat(2) { assertTrue(AppUsageArchive.rollup(context, force = true)) }
        assertTrue(db.readAppHours(key).isEmpty())
        assertTrue(db.readAppDays(key, key).isEmpty())
        val rows = AppUsageArchive.appsForWindow(
            context, UsageArchive.dayStart(old, 0, 0), UsageArchive.dayStart(old.plusDays(1), 0, 0) - 1, 0, 0,
        )
        assertEquals(listOf(AppUsageSlice(7, 1, 2, 3, 4)), rows)
    }

    @Test fun sqliteBackupRoundTripMergesCountersMasksAndHoursIdempotently() = runBlocking {
        val file = File(context.cacheDir, "roundtrip.bmarchive")
        val uri = Uri.fromFile(file)
        db.upsert(DayUsage(day, 100, 2, 3, 4))
        db.recordHourSlot(day, 1, listOf(AppHourRow(7, HourBlob.encode(mapOf(1 to longArrayOf(3, 0, 0, 0))))))
        db.rememberUid(7, "test.app", "Test", 123L)
        assertTrue("WAL on open", db.writableDatabase.isWriteAheadLoggingEnabled)
        assertTrue(ArchiveBackup.exportArchive(context, uri))
        assertTrue(ArchiveBackup.isHealthySqliteArchive(file))
        db.upsert(DayUsage(day, 2, 200, 0, 5))
        db.recordDayHours(day, listOf(AppHourRow(7, HourBlob.encode(mapOf(2 to longArrayOf(0, 9, 0, 0))))), 4)
        repeat(2) { assertTrue(ArchiveBackup.importArchive(context, uri)) }
        assertTrue("WAL after restore", db.writableDatabase.isWriteAheadLoggingEnabled)
        assertEquals(DayUsage(day, 100, 200, 3, 5), db.read(day, day).single())
        assertEquals(6L, db.hourMask(day))
        val hours = HourBlob.decode(db.readAppHours(day).single().hours)
        assertEquals(setOf(1, 2), hours.keys)
        assertEquals("test.app", db.knownUids()[7])
    }
}
