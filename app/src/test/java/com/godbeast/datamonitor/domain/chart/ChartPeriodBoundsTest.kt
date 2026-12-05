package com.godbeast.datamonitor.domain.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ChartPeriodBoundsTest {

    private val today = LocalDate.of(2026, 12, 3) // Thursday

    @Test
    fun noDataLocksToCurrentPeriod() {
        assertEquals(0, ChartPeriodPolicy.maxBackOffset(ChartRange.TODAY, null, today))
        assertEquals(0, ChartPeriodPolicy.maxBackOffset(ChartRange.WEEK, null, today))
        assertEquals(0, ChartPeriodPolicy.maxBackOffset(ChartRange.MONTH, null, today))
        assertEquals(0, ChartPeriodPolicy.maxBackOffset(ChartRange.YEAR, null, today))
        assertFalse(ChartPeriodPolicy.canGoBack(ChartRange.MONTH, 0, null, today))
    }

    @Test
    fun partialFirstMonthAllowsFullAugustButBlocksJuly() {
        val earliest = LocalDate.of(2026, 8, 15)
        // Dec(0), Nov(-1), Oct(-2), Sep(-3), Aug(-4)
        assertEquals(4, ChartPeriodPolicy.maxBackOffset(ChartRange.MONTH, earliest, today))
        assertTrue(ChartPeriodPolicy.canGoBack(ChartRange.MONTH, -3, earliest, today))
        assertFalse(ChartPeriodPolicy.canGoBack(ChartRange.MONTH, -4, earliest, today))
    }

    @Test
    fun partialFirstWeekAlignsToSundayCalendarWeek() {
        // Aug 15, 2026 is Saturday; its Sunday-Saturday week starts Aug 9, 2026.
        // Dec 3, 2026 is Thursday; its Sunday-Saturday week starts Nov 29, 2026.
        // Weeks between Aug 9 and Nov 29 = 16 weeks.
        val earliest = LocalDate.of(2026, 8, 15)
        assertEquals(16, ChartPeriodPolicy.maxBackOffset(ChartRange.WEEK, earliest, today))
    }

    @Test
    fun middleGapMonthRemainsNavigableWhenEarlierDataExists() {
        // Data exists in July (Jul 10), gap in August, data in Sep-Dec.
        val earliest = LocalDate.of(2026, 7, 10)
        // Dec(0), Nov(-1), Oct(-2), Sep(-3), Aug(-4, blank), Jul(-5)
        assertEquals(5, ChartPeriodPolicy.maxBackOffset(ChartRange.MONTH, earliest, today))
        assertTrue(ChartPeriodPolicy.canGoBack(ChartRange.MONTH, -4, earliest, today))
        assertFalse(ChartPeriodPolicy.canGoBack(ChartRange.MONTH, -5, earliest, today))
    }

    @Test
    fun customRangeNeverAllowsSwiping() {
        val earliest = LocalDate.of(2025, 1, 1)
        assertEquals(0, ChartPeriodPolicy.maxBackOffset(ChartRange.CUSTOM, earliest, today))
    }

    @Test
    fun weeklyNavigationAllowsWeekContainingEarliestSaturdayAndBlocksPriorWeek() {
        val earliest = LocalDate.of(2026, 8, 1) // Saturday
        val wednesday = LocalDate.of(2026, 8, 5) // Week 2 Aug - 8 Aug

        val minOffset = ChartPeriodPolicy.minOffsetForEarliestDay(
            range = ChartRange.WEEK,
            todayEpochDay = wednesday.toEpochDay(),
            earliestDataEpochDay = earliest.toEpochDay(),
        )
        assertEquals(-1, minOffset)
        assertTrue(ChartPeriodPolicy.canGoBack(ChartRange.WEEK, 0, earliest, wednesday))
        assertFalse(ChartPeriodPolicy.canGoBack(ChartRange.WEEK, -1, earliest, wednesday))
    }

    @Test
    fun dailyNavigationStepsAcross15BlankDaysDownToEarliestDay() {
        val earliest = LocalDate.of(2026, 8, 1)
        val aug17 = LocalDate.of(2026, 8, 17) // 2 Aug..16 Aug are 15 blank days

        val minOffset = ChartPeriodPolicy.minOffsetForEarliestDay(
            range = ChartRange.TODAY,
            todayEpochDay = aug17.toEpochDay(),
            earliestDataEpochDay = earliest.toEpochDay(),
        )
        assertEquals(-16, minOffset)
        assertTrue(ChartPeriodPolicy.canGoBack(ChartRange.TODAY, -15, earliest, aug17))
        assertFalse(ChartPeriodPolicy.canGoBack(ChartRange.TODAY, -16, earliest, aug17))
    }
}
