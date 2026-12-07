package com.godbeast.datamonitor.domain.chart

import com.godbeast.datamonitor.data.network.UsageSplit
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartSkeletonBuilderTest {

    private fun fixedTimestamps(): Triple<Long, Long, Long> {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.MARCH, 15, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val currentTime = cal.timeInMillis
        val todayStart = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
        }.timeInMillis
        val monthStart = (cal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
        }.timeInMillis
        return Triple(currentTime, todayStart, monthStart)
    }

    @Test
    fun testTodaySkeletonHas24HourlyBuckets() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val skeleton = ChartSkeletonBuilder.build(
            range = ChartRange.TODAY,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals(24, skeleton.starts.size)
        assertEquals(BucketUnit.HOURLY, skeleton.unit)
        assertEquals(14, skeleton.highlightIndex)
        assertEquals("00:00", skeleton.labels[0])
        assertEquals("14:00", skeleton.labels[14])
        assertEquals("23:00", skeleton.labels[23])
        assertEquals(listOf(0, 6, 12, 18, 23), skeleton.axisLabels.indices.filter { skeleton.axisLabels[it].isNotBlank() })
    }

    @Test
    fun testWeekSkeletonHas7DailyBuckets() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val skeleton = ChartSkeletonBuilder.build(
            range = ChartRange.WEEK,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals(7, skeleton.starts.size)
        assertEquals(BucketUnit.DAILY, skeleton.unit)
        // March 15, 2026 is a Sunday -> fixed Sun..Sat week (15..21), highlightIndex = 0
        assertEquals(0, skeleton.highlightIndex)
        assertEquals(listOf("15", "16", "17", "18", "19", "20", "21"), skeleton.labels)
        assertEquals(listOf("15", "16", "17", "18", "19", "20", "21"), skeleton.axisLabels)
    }

    @Test
    fun testMonthSkeletonHandles28To31Days() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        // March 2026 -> 31 days, highlightIndex == 14 (day 15)
        val marchSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.MONTH,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals(31, marchSkeleton.starts.size)
        assertEquals(14, marchSkeleton.highlightIndex)

        // February 2026 (periodOffset = -1) -> 28 days
        val febSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.MONTH,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = -1,
        )
        assertEquals(28, febSkeleton.starts.size)
        assertEquals(-1, febSkeleton.highlightIndex)
    }

    @Test
    fun testYearSkeletonHas12MonthsForPreviousYear() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val currentYearSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.YEAR,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals(12, currentYearSkeleton.starts.size) // Jan..Dec
        assertEquals(2, currentYearSkeleton.highlightIndex) // March
        assertEquals("Jan", currentYearSkeleton.labels.first())
        assertEquals("Dec", currentYearSkeleton.labels.last())
        assertEquals(BucketUnit.MONTHLY, currentYearSkeleton.unit)

        val prevYearSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.YEAR,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = -1,
        )
        assertEquals(12, prevYearSkeleton.starts.size)
        assertEquals(BucketUnit.MONTHLY, prevYearSkeleton.unit)
    }

    @Test
    fun testCustomSkeletonAdaptsUnitToRangeSpan() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val dayMs = 86_400_000L

        val shortCustom = ChartSkeletonBuilder.build(
            range = ChartRange.CUSTOM,
            customStart = todayStart - 9L * dayMs,
            customEnd = todayStart,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals(BucketUnit.DAILY, shortCustom.unit)
        assertEquals(10, shortCustom.starts.size)

        val mediumCustom = ChartSkeletonBuilder.build(
            range = ChartRange.CUSTOM,
            customStart = todayStart - 60L * dayMs,
            customEnd = todayStart,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals(BucketUnit.WEEKLY, mediumCustom.unit)
        assertTrue(mediumCustom.starts.size in 8..10)

        val longCustom = ChartSkeletonBuilder.build(
            range = ChartRange.CUSTOM,
            customStart = todayStart - 200L * dayMs,
            customEnd = todayStart,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals(BucketUnit.MONTHLY, longCustom.unit)
    }

    @Test
    fun testChartSeriesDataTotalsForWholePeriodAndSingleBucket() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val skeleton = ChartSkeletonBuilder.build(
            range = ChartRange.WEEK,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        val count = skeleton.starts.size
        val mobile = LongArray(count) { if (it == 0) 300L else 100L }
        val wifi = LongArray(count) { if (it == 0) 700L else 100L }
        val down = LongArray(count) { if (it == 0) 800L else 150L }
        val up = LongArray(count) { if (it == 0) 200L else 50L }

        val series = ChartSeriesData(
            skeleton = skeleton,
            mobile = List(count) { 0f },
            wifi = List(count) { 0f },
            yLabels = listOf("1 KB", "0 B"),
            maxLabel = "1 KB",
            mobileBytes = mobile,
            wifiBytes = wifi,
            downBytes = down,
            upBytes = up,
        )

        val wholeCombined = series.totalsFor(-1, ChartType.COMBINED)
        assertEquals(800L + 6 * 150L, wholeCombined.down)
        assertEquals(200L + 6 * 50L, wholeCombined.up)
        assertEquals(300L + 6 * 100L, wholeCombined.mobile)
        assertEquals(700L + 6 * 100L, wholeCombined.wifi)
        assertEquals(2200L, wholeCombined.total)

        val bucket0Wifi = series.totalsFor(0, ChartType.WIFI)
        assertEquals(700L, bucket0Wifi.wifi)
        assertEquals(0L, bucket0Wifi.mobile)
        assertEquals(560L, bucket0Wifi.down)
        assertEquals(140L, bucket0Wifi.up)

        val bucket0Mobile = series.totalsFor(0, ChartType.MOBILE)
        assertEquals(300L, bucket0Mobile.mobile)
        assertEquals(0L, bucket0Mobile.wifi)
        assertEquals(240L, bucket0Mobile.down)
        assertEquals(60L, bucket0Mobile.up)
    }

    @Test
    fun testDstMonthAndWeekKeepMidnightStarts() {
        val nyZone = TimeZone.getTimeZone("America/New_York")

        // Nov 3, 2026 14:30 EST — two days after US Fall Back (Nov 1, 2026 was 25h)
        val cal = Calendar.getInstance(nyZone).apply {
            set(2026, Calendar.NOVEMBER, 3, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val todayStart = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
        }.timeInMillis
        val monthStart = (cal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
        }.timeInMillis

        val monthSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.MONTH,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
            timeZone = nyZone,
        )
        assertEquals(30, monthSkeleton.starts.size)
        monthSkeleton.dates.forEach { dayCal ->
            assertEquals(0, dayCal.get(Calendar.HOUR_OF_DAY))
            assertEquals(0, dayCal.get(Calendar.MINUTE))
        }

        val weekSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.WEEK,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
            timeZone = nyZone,
        )
        assertEquals(7, weekSkeleton.starts.size)
        weekSkeleton.dates.forEach { dayCal ->
            assertEquals(0, dayCal.get(Calendar.HOUR_OF_DAY))
            assertEquals(0, dayCal.get(Calendar.MINUTE))
        }

        // Fall-back day (Nov 1, offset = -2): TODAY highlight at 14:30 should still point to 2p (index 14)
        val nov1At1430 = Calendar.getInstance(nyZone).apply {
            set(2026, Calendar.NOVEMBER, 1, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val nov1Start = Calendar.getInstance(nyZone).apply {
            set(2026, Calendar.NOVEMBER, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val fallBackToday = ChartSkeletonBuilder.build(
            range = ChartRange.TODAY,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = nov1At1430,
            todayStart = nov1Start,
            monthStart = monthStart,
            periodOffset = 0,
            timeZone = nyZone,
        )
        assertEquals(24, fallBackToday.starts.size)
        assertEquals(14, fallBackToday.highlightIndex)
        assertEquals("14:00", fallBackToday.labels[fallBackToday.highlightIndex])
    }

    @Test
    fun testDstSpringForwardMonthAndCustomDayCount() {
        val berlinZone = TimeZone.getTimeZone("Europe/Berlin")

        // March 31, 2026 10:00 CEST — after EU Spring Forward (March 29, 2026 was 23h)
        val cal = Calendar.getInstance(berlinZone).apply {
            set(2026, Calendar.MARCH, 31, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val todayStart = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
        }.timeInMillis
        val monthStart = (cal.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
        }.timeInMillis

        val marchSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.MONTH,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
            timeZone = berlinZone,
        )
        assertEquals(31, marchSkeleton.starts.size)
        marchSkeleton.dates.forEach { dayCal ->
            assertEquals(0, dayCal.get(Calendar.HOUR_OF_DAY))
            assertEquals(0, dayCal.get(Calendar.MINUTE))
        }

        // Custom range spanning solely the 23h spring-forward day (Mar 29 -> Mar 30) must have 2 daily buckets
        val mar29 = Calendar.getInstance(berlinZone).apply {
            set(2026, Calendar.MARCH, 29, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val mar30 = Calendar.getInstance(berlinZone).apply {
            set(2026, Calendar.MARCH, 30, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val customSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.CUSTOM,
            customStart = mar29,
            customEnd = mar30,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
            timeZone = berlinZone,
        )
        assertEquals(BucketUnit.DAILY, customSkeleton.unit)
        assertEquals(2, customSkeleton.starts.size)
    }

    @Test
    fun testChartSeriesDataExactTransportSplitsAndPeriodTotalsOverride() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val skeleton = ChartSkeletonBuilder.build(
            range = ChartRange.TODAY,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        val count = skeleton.starts.size
        // Make mobile heavily upload-skewed and wifi heavily download-skewed to prove no directionRatio estimation
        val mDown = LongArray(count) { if (it == 0) 100L else 0L }
        val mUp = LongArray(count) { if (it == 0) 900L else 0L }
        val wDown = LongArray(count) { if (it == 0) 4000L else 0L }
        val wUp = LongArray(count) { if (it == 0) 200L else 0L }
        val mobile = LongArray(count) { mDown[it] + mUp[it] }
        val wifi = LongArray(count) { wDown[it] + wUp[it] }
        val down = LongArray(count) { mDown[it] + wDown[it] }
        val up = LongArray(count) { mUp[it] + wUp[it] }

        val override = UsageSplit(mobileDown = 3000L, mobileUp = 1000L, wifiDown = 5000L, wifiUp = 500L)
        val series = ChartSeriesData(
            skeleton = skeleton,
            mobile = List(count) { 0f },
            wifi = List(count) { 0f },
            yLabels = listOf("10 KB", "0 B"),
            maxLabel = "10 KB",
            mobileBytes = mobile,
            wifiBytes = wifi,
            downBytes = down,
            upBytes = up,
            mobileDownBytes = mDown,
            mobileUpBytes = mUp,
            wifiDownBytes = wDown,
            wifiUpBytes = wUp,
            periodTotalsOverride = override,
            isHourlyUnavailable = true,
        )

        val wholeCombined = series.totalsFor(-1, ChartType.COMBINED)
        assertEquals(8000L, wholeCombined.down)
        assertEquals(1500L, wholeCombined.up)
        assertEquals(4000L, wholeCombined.mobile)
        assertEquals(5500L, wholeCombined.wifi)
        assertEquals(9500L, wholeCombined.total)

        val wholeWifi = series.totalsFor(-1, ChartType.WIFI)
        assertEquals(5000L, wholeWifi.down)
        assertEquals(500L, wholeWifi.up)
        assertEquals(5500L, wholeWifi.total)

        val slot0Mobile = series.totalsFor(0, ChartType.MOBILE)
        assertEquals(100L, slot0Mobile.down)
        assertEquals(900L, slot0Mobile.up)
        assertEquals(1000L, slot0Mobile.mobile)
        assertEquals(0L, slot0Mobile.wifi)

        val mobileBuckets = series.toUiBuckets(ChartType.MOBILE)
        assertEquals(100L, mobileBuckets[0].downloadBytes)
        assertEquals(900L, mobileBuckets[0].uploadBytes)
        assertEquals(true, series.isHourlyUnavailable)
    }

    @Test
    fun testHeaderTitleForMonthShowsDayPrefixOnlyWhenSelected() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val marchSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.MONTH,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )

        val idle = marchSkeleton.headerTitleFor(ChartRange.MONTH, -1)
        assertEquals("March", idle.fullText)
        assertEquals("", idle.accentPrefix)
        assertEquals(false, idle.hasSelection)

        val selected = marchSkeleton.headerTitleFor(ChartRange.MONTH, 14) // 15th
        assertEquals("15 March", selected.fullText)
        assertEquals("15 ", selected.accentPrefix)
        assertEquals("March", selected.primary)
        assertEquals(true, selected.hasSelection)

        val outOfBounds = marchSkeleton.headerTitleFor(ChartRange.MONTH, 99)
        assertEquals("March", outOfBounds.fullText)
        assertEquals(false, outOfBounds.hasSelection)

        val prevYearMonth = ChartSkeletonBuilder.build(
            range = ChartRange.MONTH,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = -12,
        )
        assertEquals("March 2025", prevYearMonth.headerTitleFor(ChartRange.MONTH, -1).fullText)
        assertEquals("29 March 2025", prevYearMonth.headerTitleFor(ChartRange.MONTH, 28).fullText)
    }

    @Test
    fun testHeaderTitleForTodayShowsHourRangeOnlyWhenSelected() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val todaySkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.TODAY,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )

        val idle = todaySkeleton.headerTitleFor(ChartRange.TODAY, -1)
        assertEquals("Today", idle.fullText)
        assertEquals(false, idle.hasSelection)

        val midDay = todaySkeleton.headerTitleFor(ChartRange.TODAY, 14)
        assertEquals("Today · 14:00–15:00", midDay.fullText)
        assertEquals("Today", midDay.primary)
        assertEquals(" · ", midDay.separator)
        assertEquals("14:00–15:00", midDay.accentSuffix)
        assertEquals(true, midDay.hasSelection)

        val lastHour = todaySkeleton.headerTitleFor(ChartRange.TODAY, 23)
        assertEquals("Today · 23:00–00:00", lastHour.fullText)

        val yesterdaySkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.TODAY,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = -1,
        )
        assertEquals("14 Mar", yesterdaySkeleton.headerTitleFor(ChartRange.TODAY, -1).fullText)
        assertEquals("14 Mar · 09:00–10:00", yesterdaySkeleton.headerTitleFor(ChartRange.TODAY, 9).fullText)
    }

    @Test
    fun testHeaderTitleForWeekYearAndCustomRanges() {
        val (now, todayStart, monthStart) = fixedTimestamps()
        val weekSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.WEEK,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals("15 Mar – 21 Mar", weekSkeleton.headerTitleFor(ChartRange.WEEK, -1).fullText)
        assertEquals("Sun, 15 Mar", weekSkeleton.headerTitleFor(ChartRange.WEEK, 0).fullText)

        val yearSkeleton = ChartSkeletonBuilder.build(
            range = ChartRange.YEAR,
            customStart = 0L,
            customEnd = 0L,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals("2026", yearSkeleton.headerTitleFor(ChartRange.YEAR, -1).fullText)
        assertEquals("March 2026", yearSkeleton.headerTitleFor(ChartRange.YEAR, 2).fullText)

        val dayMs = 86_400_000L
        val customDaily = ChartSkeletonBuilder.build(
            range = ChartRange.CUSTOM,
            customStart = todayStart - 9L * dayMs,
            customEnd = todayStart,
            resetHour = 0,
            resetMinute = 0,
            currentTime = now,
            todayStart = todayStart,
            monthStart = monthStart,
            periodOffset = 0,
        )
        assertEquals("6 Mar – 15 Mar", customDaily.headerTitleFor(ChartRange.CUSTOM, -1).fullText)
        assertEquals("15 March", customDaily.headerTitleFor(ChartRange.CUSTOM, 9).fullText)
    }
}
