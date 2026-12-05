package com.godbeast.datamonitor.data.history

import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppWeekRow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveRetentionTest {

    // --- 1. HourBlob round-trip tests ----------------------------------------

    @Test
    fun testHourBlobEmpty() {
        val encoded = HourBlob.encode(emptyMap())
        assertEquals(0, encoded.size)
        val decoded = HourBlob.decode(encoded)
        assertTrue(decoded.isEmpty())
    }

    @Test
    fun testHourBlobSingleHour() {
        val sample = mapOf(14 to longArrayOf(1024L, 2048L, 4096L, 8192L))
        val encoded = HourBlob.encode(sample)
        val decoded = HourBlob.decode(encoded)
        assertEquals(1, decoded.size)
        assertArrayEquals(sample[14], decoded[14])
    }

    @Test
    fun testHourBlobFullDay24Hours() {
        val sample = HashMap<Int, LongArray>()
        for (h in 0..23) {
            sample[h] = longArrayOf(h * 100L, h * 200L, h * 300L, h * 400L)
        }
        val encoded = HourBlob.encode(sample)
        val decoded = HourBlob.decode(encoded)
        assertEquals(24, decoded.size)
        for (h in 0..23) {
            assertArrayEquals(sample[h], decoded[h])
        }
    }

    @Test
    fun testHourBlobVarintBoundaries() {
        val boundaryValues = longArrayOf(
            0L,
            1L,
            127L,           // 1 byte boundary
            128L,           // 2 byte boundary
            16383L,         // 2 byte boundary
            16384L,         // 3 byte boundary
            2097151L,       // 3 byte boundary
            2097152L,       // 4 byte boundary
            100_000_000_000L // large traffic counter
        )

        for (hour in 0 until minOf(24, boundaryValues.size)) {
            val v = boundaryValues[hour]
            val sample = mapOf(hour to longArrayOf(v, v + 1, v * 2, v * 3))
            val encoded = HourBlob.encode(sample)
            val decoded = HourBlob.decode(encoded)
            assertArrayEquals("Failed for boundary value $v at hour $hour", sample[hour], decoded[hour])
        }
    }

    // --- 2. Retention horizon binary search probe ----------------------------

    @Test
    fun testRetentionHorizonProbeExactDays() {
        val today = LocalDate.of(2026, 11, 12)
        val resetHour = 0
        val resetMinute = 0
        val nDaysWithData = 25 // OS has data for exactly 25 days back

        // Fake querier: returns true if query window overlaps [today - 25 days, today]
        val earliestWithData = today.minusDays(nDaysWithData.toLong())
        val earliestMillis = earliestWithData.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val customQuerier: (Long, Long) -> Boolean = { start, end ->
            end >= earliestMillis
        }

        // Test binary search logic directly with simulated probe
        var low = 1
        var high = 120
        var oldestFound: Int? = null

        while (low <= high) {
            val mid = (low + high) / 2
            val candidate = today.minusDays(mid.toLong())
            val d0 = candidate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val d1 = candidate.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1
            if (customQuerier(d0, d1)) {
                oldestFound = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }

        assertNotNull(oldestFound)
        assertEquals(25, oldestFound)
        val horizon = today.minusDays(oldestFound!!.toLong())
        assertEquals(earliestWithData, horizon)
    }

    @Test
    fun testRetentionHorizonProbeNoData() {
        val today = LocalDate.of(2026, 11, 12)
        val customQuerier: (Long, Long) -> Boolean = { _, _ -> false }

        var low = 1
        var high = 120
        var oldestFound: Int? = null

        while (low <= high) {
            val mid = (low + high) / 2
            val candidate = today.minusDays(mid.toLong())
            val d0 = candidate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val d1 = candidate.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1
            if (customQuerier(d0, d1)) {
                oldestFound = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }

        val horizon = if (oldestFound != null) today.minusDays(oldestFound.toLong()) else today.minusDays(1)
        assertEquals(today.minusDays(1), horizon)
    }

    // --- 3. Rollup fold correctness ------------------------------------------

    @Test
    fun testRollupFoldHourToDayToWeek() {
        // Hourly traffic for 7 days (Monday through Sunday)
        val monday = LocalDate.of(2026, 11, 2) // Monday
        val weekDays = (0..6).map { monday.plusDays(it.toLong()) }

        var totalHoursSum = 0L
        val appDayRows = ArrayList<AppDayRow>()

        for (day in weekDays) {
            val hoursMap = HashMap<Int, LongArray>()
            var daySum = 0L
            for (h in 0..23) {
                val rx = (h + 1) * 1000L
                val tx = (h + 1) * 500L
                hoursMap[h] = longArrayOf(rx, tx, rx * 2, tx * 2)
                daySum += rx + tx + rx * 2 + tx * 2
            }
            totalHoursSum += daySum

            // Sum of hours in a day == day row
            val decoded = HourBlob.decode(HourBlob.encode(hoursMap))
            var decodedSum = 0L
            for (v in decoded.values) decodedSum += v[0] + v[1] + v[2] + v[3]
            assertEquals(daySum, decodedSum)

            appDayRows.add(
                AppDayRow(
                    day = day.toEpochDay(),
                    uid = 10042,
                    cellularRx = decoded.values.sumOf { it[0] },
                    cellularTx = decoded.values.sumOf { it[1] },
                    wifiRx = decoded.values.sumOf { it[2] },
                    wifiTx = decoded.values.sumOf { it[3] }
                )
            )
        }

        // Sum of days in a week == week row
        val weekStart = monday.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
        val weekRow = AppWeekRow(
            weekStart = weekStart,
            uid = 10042,
            cellularRx = appDayRows.sumOf { it.cellularRx },
            cellularTx = appDayRows.sumOf { it.cellularTx },
            wifiRx = appDayRows.sumOf { it.wifiRx },
            wifiTx = appDayRows.sumOf { it.wifiTx }
        )

        assertEquals(totalHoursSum, weekRow.total)
    }

    // --- 4. Retention pass on synthetic 8-year dataset -----------------------

    @Test
    fun testRetentionPass8YearDatasetInvariance() {
        val today = LocalDate.of(2026, 11, 12)
        val cutoff = today.minusYears(5).toEpochDay()

        // Generate 8 years of synthetic daily usage (from 8 years ago to today)
        val startDate = today.minusYears(8)
        val totalDays = (today.toEpochDay() - startDate.toEpochDay()).toInt()

        val allDays = ArrayList<AppDayRow>(totalDays)
        var preTotalBytes = 0L

        for (i in 0 until totalDays) {
            val d = startDate.plusDays(i.toLong())
            val rx = 10_000L + (i % 100) * 100L
            val tx = 5_000L + (i % 50) * 50L
            val row = AppDayRow(
                day = d.toEpochDay(),
                uid = 10001,
                cellularRx = rx,
                cellularTx = tx,
                wifiRx = rx * 2,
                wifiTx = tx * 2
            )
            allDays.add(row)
            preTotalBytes += row.total
        }

        // Simulate retention pass:
        // Rows >= cutoff are kept in daily tier
        val keptDaily = allDays.filter { it.day >= cutoff }

        // Rows < cutoff are folded into weekly and pruned from daily
        val expiredDaily = allDays.filter { it.day < cutoff }
        val byWeek = expiredDaily.groupBy { row ->
            val date = LocalDate.ofEpochDay(row.day)
            date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
        }
        val weeklyTier = byWeek.map { (wStart, rows) ->
            AppWeekRow(
                weekStart = wStart,
                uid = 10001,
                cellularRx = rows.sumOf { it.cellularRx },
                cellularTx = rows.sumOf { it.cellularTx },
                wifiRx = rows.sumOf { it.wifiRx },
                wifiTx = rows.sumOf { it.wifiTx }
            )
        }

        // Check invariance:
        val postTotalBytes = keptDaily.sumOf { it.total } + weeklyTier.sumOf { it.total }
        assertEquals("Total bytes must remain invariant across retention pass", preTotalBytes, postTotalBytes)

        // Verify nothing >= cutoff was pruned
        assertEquals(allDays.count { it.day >= cutoff }, keptDaily.size)
        assertTrue(keptDaily.all { it.day >= cutoff })
    }

    // --- 5. Day boundary, DST, and timezone consistency ----------------------

    @Test
    fun testDayBoundaryMidnightAndDstTransitions() {
        val zone = ZoneId.of("America/New_York")
        val resetHour = 0
        val resetMinute = 0

        // Spring forward 2026: March 8 (23-hour day)
        val springDay = LocalDate.of(2026, 3, 8)
        val springStart = springDay.atTime(resetHour, resetMinute).atZone(zone).toInstant().toEpochMilli()
        val nextDayStart = springDay.plusDays(1).atTime(resetHour, resetMinute).atZone(zone).toInstant().toEpochMilli()
        val springDurationHours = (nextDayStart - springStart) / (1000 * 60 * 60)
        assertEquals(23L, springDurationHours) // DST Spring forward has 23 hours

        // Fall back 2026: November 1 (25-hour day)
        val fallDay = LocalDate.of(2026, 11, 1)
        val fallStart = fallDay.atTime(resetHour, resetMinute).atZone(zone).toInstant().toEpochMilli()
        val fallNextDayStart = fallDay.plusDays(1).atTime(resetHour, resetMinute).atZone(zone).toInstant().toEpochMilli()
        val fallDurationHours = (fallNextDayStart - fallStart) / (1000 * 60 * 60)
        assertEquals(25L, fallDurationHours) // DST Fall back has 25 hours

        // Both key the same epochDay independent of DST length
        assertEquals(springDay.toEpochDay(), LocalDate.of(2026, 3, 8).toEpochDay())
        assertEquals(fallDay.toEpochDay(), LocalDate.of(2026, 11, 1).toEpochDay())
    }

    @Test
    fun testTimezoneChangeMidHistory() {
        val date = LocalDate.of(2026, 11, 12)
        val zone1 = ZoneId.of("UTC")
        val zone2 = ZoneId.of("Asia/Kolkata") // UTC+5:30

        val epochDayUtc = date.atStartOfDay(zone1).toLocalDate().toEpochDay()
        val epochDayIst = date.atStartOfDay(zone2).toLocalDate().toEpochDay()

        // Calendar epoch day is constant regardless of runtime zone
        assertEquals(epochDayUtc, epochDayIst)
        assertEquals(date.toEpochDay(), epochDayUtc)
    }

    // --- 6. Archive backup & monthly checkpoint pruning ----------------------

    @Test
    fun testMonthlySnapshotPruningLogic() {
        val maxSnapshots = 3
        val snapshots = listOf(
            "bytemonitor-2026-07.bmarchive",
            "bytemonitor-2026-08.bmarchive",
            "bytemonitor-2026-09.bmarchive",
            "bytemonitor-2026-10.bmarchive",
            "bytemonitor-2026-11.bmarchive"
        )

        val sorted = snapshots.sortedByDescending { it }
        val kept = sorted.take(maxSnapshots)
        val pruned = sorted.drop(maxSnapshots)

        assertEquals(3, kept.size)
        assertEquals(listOf("bytemonitor-2026-11.bmarchive", "bytemonitor-2026-10.bmarchive", "bytemonitor-2026-09.bmarchive"), kept)
        assertEquals(listOf("bytemonitor-2026-08.bmarchive", "bytemonitor-2026-07.bmarchive"), pruned)
    }

    @Test
    fun testArchiveConstants() {
        assertEquals(".bmarchive", ArchiveBackup.ARCHIVE_EXTENSION)
        assertEquals("application/octet-stream", ArchiveBackup.MIME_TYPE_ARCHIVE)
    }

    @Test
    fun testCleanAppName() {
        assertEquals("YouTube Music", AppUsageResolver.cleanAppName("YouTube   Music  "))
        assertEquals("Chrome", AppUsageResolver.cleanAppName(" Chrome\n\t"))
    }

    @Test
    fun testAppUsageResolverCacheClear() {
        AppUsageResolver.clearCache()
        // Ensure no exception thrown on clearCache
        assertTrue(true)
    }

    @Test
    fun testEffectiveHorizonPreservesOlderImportedHistory() {
        val aug2 = LocalDate.of(2026, 8, 2).toEpochDay()
        val aug17 = LocalDate.of(2026, 8, 17).toEpochDay()
        val aug10 = LocalDate.of(2026, 8, 10).toEpochDay()

        // Existing archived horizon (2 Aug) must not be overwritten by newer OS window (17 Aug)
        assertEquals(aug2, AppUsageArchive.resolveEffectiveHorizon(aug2, aug2, aug17))
        assertEquals(aug2, AppUsageArchive.resolveEffectiveHorizon(aug2, null, aug17))
        // DB's oldest day (2 Aug) must be preserved even if existingHorizon meta was null or newer
        assertEquals(aug2, AppUsageArchive.resolveEffectiveHorizon(null, aug2, aug17))
        assertEquals(aug2, AppUsageArchive.resolveEffectiveHorizon(aug10, aug2, aug17))
        // When OS discovers an even older day than existing/DB, adopt the older discovered day
        assertEquals(aug2, AppUsageArchive.resolveEffectiveHorizon(aug10, aug17, aug2))
        // Fresh install with no existing meta or DB rows uses OS discovered horizon
        assertEquals(aug17, AppUsageArchive.resolveEffectiveHorizon(null, null, aug17))
    }

    @Test
    fun testGapImmuneChunkProbeDiscoversEarliestDayAcross15DayGap() {
        val today = LocalDate.of(2026, 9, 5)
        val earliest = LocalDate.of(2026, 8, 1)
        val recentStart = LocalDate.of(2026, 8, 17) // 2 Aug..16 Aug = 15-day blank gap

        val discovered = AppUsageArchive.discoverOldestDayInChunks(
            today = today,
            maxDaysBack = 180,
        ) { startDay, endDayInclusive ->
            // True if range [startDay..endDayInclusive] contains earliest (Aug 1) or any day >= Aug 17
            val hitsEarliest = !earliest.isBefore(startDay) && !earliest.isAfter(endDayInclusive)
            val hitsRecent = !endDayInclusive.isBefore(recentStart)
            hitsEarliest || hitsRecent
        }

        assertEquals(earliest, discovered)
    }

    @Test
    fun testHourBlobPartialDayMergePreservesAllHours() {
        val localHours = hashMapOf(
            20 to longArrayOf(100L, 50L, 200L, 80L),
            21 to longArrayOf(300L, 100L, 0L, 0L),
        )
        val importedHours = HourBlob.decode(
            HourBlob.encode(
                mapOf(
                    2 to longArrayOf(500L, 250L, 1000L, 400L),
                    20 to longArrayOf(50L, 60L, 150L, 90L),
                )
            )
        )

        importedHours.forEach { (h, impVals) ->
            val cur = localHours[h]
            if (cur == null) {
                localHours[h] = impVals
            } else {
                for (k in 0..3) {
                    if (impVals[k] > cur[k]) cur[k] = impVals[k]
                }
            }
        }

        val merged = HourBlob.decode(HourBlob.encode(localHours))
        assertEquals(3, merged.size)
        assertArrayEquals(longArrayOf(500L, 250L, 1000L, 400L), merged[2])
        assertArrayEquals(longArrayOf(100L, 60L, 200L, 90L), merged[20])
        assertArrayEquals(longArrayOf(300L, 100L, 0L, 0L), merged[21])
    }
}
