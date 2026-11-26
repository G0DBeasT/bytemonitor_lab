package com.godbeast.datamonitor.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetBitmapsTest {

    @Test
    fun testHeatmapLevelsAllZero() {
        val values = LongArray(30) { 0L }
        val elapsed = 15
        val levels = WidgetBitmaps.heatmapLevels(values, elapsed)

        assertEquals(30, levels.size)
        // Elapsed days with 0 usage should be level 0
        for (i in 0 until 15) {
            assertEquals("Day index $i should be level 0", 0, levels[i])
        }
        // Future days should be level -1
        for (i in 15 until 30) {
            assertEquals("Day index $i should be level -1", -1, levels[i])
        }
    }

    @Test
    fun testHeatmapLevelsDensityMonotonic() {
        // Values strictly increasing: levels should be non-decreasing
        val values = LongArray(10) { (it + 1) * 1000L }
        val elapsed = 10
        val levels = WidgetBitmaps.heatmapLevels(values, elapsed)

        assertEquals(10, levels.size)
        assertTrue("Lowest value should be level 1", levels[0] == 1)
        assertTrue("Highest value should be level 4", levels[9] == 4)
        for (i in 0 until 9) {
            assertTrue("Levels must be monotonically non-decreasing with higher usage", levels[i] <= levels[i + 1])
        }
    }

    @Test
    fun testHeatmapLevelsFutureDays() {
        val values = LongArray(31) { 1024L }
        val elapsed = 12
        val levels = WidgetBitmaps.heatmapLevels(values, elapsed)

        for (i in 0 until 12) {
            assertTrue("Past days with data should have level >= 1", levels[i] >= 1)
        }
        for (i in 12 until 31) {
            assertEquals("Future days should have level -1", -1, levels[i])
        }
    }

    @Test
    fun testOptimalHeatmapGrid3x1Compact() {
        // 3x1 compact widget (~2.3:1 aspect ratio, e.g. 460px x 200px)
        val (rows, cols) = WidgetBitmaps.optimalHeatmapGrid(
            daysInMonth = 31,
            widthPx = 460f,
            heightPx = 200f,
            gapPx = 5f
        )
        // 4x8 grid is optimal for ~2.3:1 ratio (4x8=32 >= 31)
        assertEquals(4, rows)
        assertEquals(8, cols)
        assertTrue("Total slots must accommodate month", rows * cols >= 31)
    }

    @Test
    fun testOptimalHeatmapGridWideRatio() {
        // Wide strip: width much greater than height (800x120)
        val (rows, cols) = WidgetBitmaps.optimalHeatmapGrid(
            daysInMonth = 31,
            widthPx = 800f,
            heightPx = 120f,
            gapPx = 4f
        )
        assertTrue("Rows should be small for wide ratio", rows in 2..3)
        assertTrue("Cols should accommodate 31 days", rows * cols >= 31)
    }

    @Test
    fun testOptimalHeatmapGridSquareRatio() {
        // Square 2x2 widget container (300x300)
        val (rows, cols) = WidgetBitmaps.optimalHeatmapGrid(
            daysInMonth = 31,
            widthPx = 300f,
            heightPx = 300f,
            gapPx = 4f
        )
        assertTrue("Rows should be balanced for square ratio", rows in 5..6)
        assertTrue("Cols should accommodate 31 days", rows * cols >= 31)
    }

    @Test
    fun testHourlyAxisLabelsUse24HourFormat() {
        assertEquals(
            mapOf(
                0 to "00:00",
                6 to "06:00",
                12 to "12:00",
                18 to "18:00",
                23 to "23:00",
            ),
            WidgetBitmaps.HOURLY_AXIS_LABELS,
        )
    }
}
