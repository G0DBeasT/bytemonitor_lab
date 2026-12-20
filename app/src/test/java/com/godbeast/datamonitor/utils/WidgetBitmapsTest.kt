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
    fun testOptimalHeatmapGridNeverDropsToTwoRowsUnderThreshold() {
        // Aspect ratio 5.0 (<= 5.5) must stay >= 3 rows
        val (rows, cols) = WidgetBitmaps.optimalHeatmapGrid(
            daysInMonth = 31,
            widthPx = 500f,
            heightPx = 100f,
            gapPx = 4.5f,
        )
        assertTrue("Rows ($rows) must be >= 3 when aspect <= 5.5", rows >= 3)
        assertTrue("Cols ($cols) must accommodate 31 days", rows * cols >= 31)

        // Standard 3x1 inner bounds (184dp x 76dp) -> 4x8 grid
        val (stdRows, stdCols) = WidgetBitmaps.optimalHeatmapGrid(
            daysInMonth = 31,
            widthPx = 184f,
            heightPx = 76f,
            gapPx = 3.42f,
        )
        assertEquals(4, stdRows)
        assertEquals(8, stdCols)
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

    @Test
    fun testHourlyAxisLabelsNeverOverlapOnNarrowOrTall3x2Size() {
        val density = 2f
        val innerLeft = 0f
        val innerW = 160f * density
        val padX = maxOf(1f * density, innerW * 0.008f)
        val cellW = (innerW - padX * 2f) / 24f
        val axisH = 16f * density
        val minGap = maxOf(4f * density, innerW * 0.025f)

        val layout = WidgetBitmaps.layoutHourlyAxisLabels(
            innerLeft = innerLeft,
            innerW = innerW,
            padX = padX,
            cellW = cellW,
            count = 24,
            axisH = axisH,
            density = density,
        ) { text, textSize ->
            text.length * textSize * 0.62f
        }

        assertEquals(5, layout.labels.size)
        assertEquals(innerLeft + padX, layout.labels.first().left, 0.01f)
        assertEquals(innerLeft + innerW - padX, layout.labels.last().right, 0.01f)

        for ((prev, curr) in layout.labels.zipWithNext()) {
            assertTrue(
                "Labels '${prev.text}' (${prev.right}) and '${curr.text}' (${curr.left}) must have >= $minGap px gap",
                prev.right + minGap <= curr.left + 0.01f,
            )
        }
    }

    @Test
    fun testFormatCompactPartsZeroAndUnits() {
        assertEquals("0" to "B", WidgetBitmaps.formatCompactParts(0L))
        assertEquals("512" to "B", WidgetBitmaps.formatCompactParts(512L))
        assertEquals("1" to "KB", WidgetBitmaps.formatCompactParts(1024L))
        assertEquals("248" to "MB", WidgetBitmaps.formatCompactParts(248 * SizeFormatter.MB))
        assertEquals("50.2" to "GB", WidgetBitmaps.formatCompactParts(502 * SizeFormatter.GB / 10))
        assertEquals("999" to "GB", WidgetBitmaps.formatCompactParts(9994 * SizeFormatter.GB / 10))
        assertEquals("1" to "TB", WidgetBitmaps.formatCompactParts(SizeFormatter.TB))
        assertEquals("1.50" to "TB", WidgetBitmaps.formatCompactParts(3 * SizeFormatter.TB / 2))
    }

    @Test
    fun testCircularArcSpecEdgeCases() {
        val radius = 120f
        val stroke = 28f
        val gap = 6f

        // 0 / 0: empty ring
        val empty = WidgetBitmaps.computeCircularArcSpec(0L, 0L, radius, stroke, gap)
        assertEquals(0f, empty.downloadSweepDeg, 0.001f)
        assertEquals(0f, empty.uploadSweepDeg, 0.001f)

        // 100 / 0: full anticlockwise download ring
        val dlOnly = WidgetBitmaps.computeCircularArcSpec(1000L, 0L, radius, stroke, gap)
        assertEquals(-90f, dlOnly.downloadStartDeg, 0.001f)
        assertEquals(-360f, dlOnly.downloadSweepDeg, 0.001f)
        assertEquals(0f, dlOnly.uploadSweepDeg, 0.001f)

        // 0 / 100: full clockwise upload ring
        val ulOnly = WidgetBitmaps.computeCircularArcSpec(0L, 1000L, radius, stroke, gap)
        assertEquals(0f, ulOnly.downloadSweepDeg, 0.001f)
        assertEquals(-90f, ulOnly.uploadStartDeg, 0.001f)
        assertEquals(360f, ulOnly.uploadSweepDeg, 0.001f)

        // 50 / 50: equal opposing arcs with round caps meeting around 6 o'clock (+90°)
        val balanced = WidgetBitmaps.computeCircularArcSpec(500L, 500L, radius, stroke, gap)
        assertTrue(balanced.useRoundCaps)
        assertTrue(balanced.downloadStartDeg < -90f)
        assertTrue(balanced.uploadStartDeg > -90f)
        assertTrue(balanced.downloadSweepDeg < 0f)
        assertTrue(balanced.uploadSweepDeg > 0f)
        assertEquals(-balanced.downloadSweepDeg, balanced.uploadSweepDeg, 0.01f)

        // 99.5 / 0.5: extreme ratio falls back to BUTT caps with >= 3° visible upload sliver
        val extreme = WidgetBitmaps.computeCircularArcSpec(995L, 5L, radius, stroke, gap)
        assertTrue(!extreme.useRoundCaps)
        assertTrue(extreme.uploadSweepDeg >= 1.5f)
        assertTrue(extreme.downloadSweepDeg < -350f)
    }
}
