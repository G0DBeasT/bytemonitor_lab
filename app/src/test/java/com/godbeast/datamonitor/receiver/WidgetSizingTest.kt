package com.godbeast.datamonitor.receiver

import com.godbeast.datamonitor.utils.WidgetBitmaps
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSizingTest {

    @Test
    fun resolveOrientationSizesUsesExactPortraitAndLandscapeWhenPresent() {
        val (portrait, landscape) = resolveOrientationSizesFromInputs(
            exactSizes = listOf(
                WidgetDpSize(50f, 30f),   // invalid/too small, must be ignored
                WidgetDpSize(340f, 70f),  // widest -> landscape
                WidgetDpSize(220f, 156f), // tallest -> portrait
            ),
            rawMinW = 180,
            rawMaxH = 260, // inflated HyperOS MAX_HEIGHT should be ignored when exactSizes exist
            rawMaxW = 360,
            rawMinH = 60,
        )

        assertEquals(220f, portrait.widthDp, 0.001f)
        assertEquals(156f, portrait.heightDp, 0.001f)
        assertEquals(340f, landscape.widthDp, 0.001f)
        assertEquals(80.95f, landscape.heightDp, 0.1f) // 340 / 4.2 = 80.952f
    }

    @Test
    fun resolveOrientationSizesClampsDegenerateHyperOsValuesToFloorsAndAspectCap() {
        val (portrait, landscape) = resolveOrientationSizesFromInputs(
            exactSizes = emptyList(),
            rawMinW = 120,
            rawMaxH = 45,
            rawMaxW = 500,
            rawMinH = 40,
        )

        assertTrue("Portrait width (${portrait.widthDp}) must be >= 180dp", portrait.widthDp >= 180f)
        assertTrue("Portrait height (${portrait.heightDp}) must be >= 72dp", portrait.heightDp >= 72f)
        assertTrue(
            "Portrait aspect ratio (${portrait.widthDp / portrait.heightDp}) must be <= 4.2",
            portrait.widthDp / portrait.heightDp <= 4.2001f,
        )

        assertTrue("Landscape width (${landscape.widthDp}) must be >= 180dp", landscape.widthDp >= 180f)
        assertTrue("Landscape height (${landscape.heightDp}) must be >= 68dp", landscape.heightDp >= 68f)
        assertTrue(
            "Landscape aspect ratio (${landscape.widthDp / landscape.heightDp}) must be <= 4.2",
            landscape.widthDp / landscape.heightDp <= 4.2001f,
        )
    }

    @Test
    fun computeWidgetBitmapSpecPreservesAspectRatioAppliesInsetAndRespectsPixelBudget() {
        val widthDp = 240f
        val heightDp = 104f
        val insetDp = 8f
        val displayDensity = 3.5f
        val expectedContentW = widthDp - insetDp * 2f // 224
        val expectedContentH = heightDp - insetDp * 2f // 88

        for (variantCount in listOf(1, 2, 4)) {
            val spec = computeWidgetBitmapSpec(
                widthDp = widthDp,
                heightDp = heightDp,
                displayDensity = displayDensity,
                insetDp = insetDp,
                variantCount = variantCount,
                maxTotalPixels = MAX_TOTAL_WIDGET_PIXELS,
            )

            assertEquals(
                "Aspect ratio must be preserved for $variantCount variants",
                expectedContentW / expectedContentH,
                spec.widthPx.toFloat() / spec.heightPx.toFloat(),
                0.03f,
            )
            assertTrue(
                "Total pixels (${spec.widthPx * spec.heightPx * variantCount}) must stay <= $MAX_TOTAL_WIDGET_PIXELS for $variantCount variants",
                spec.widthPx * spec.heightPx * variantCount <= MAX_TOTAL_WIDGET_PIXELS,
            )
            assertTrue(
                "Effective density (${spec.effectiveDensity}) should scale down at high DPI",
                spec.effectiveDensity <= displayDensity && spec.effectiveDensity >= 0.75f,
            )
        }
    }

    @Test
    fun computeWidgetBitmapSpecLeavesUnscaledWhenWithinBudget() {
        val spec = computeWidgetBitmapSpec(
            widthDp = 200f,
            heightDp = 88f,
            displayDensity = 2.0f,
            insetDp = 8f,
            variantCount = 1,
            maxTotalPixels = MAX_TOTAL_WIDGET_PIXELS,
        )

        // (200 - 16) * 2 = 368, (88 - 16) * 2 = 144 -> 52,992 px <= 160,000 px
        assertEquals(368, spec.widthPx)
        assertEquals(144, spec.heightPx)
        assertEquals(2.0f, spec.effectiveDensity, 0.0001f)
    }

    @Test
    fun optimalHeatmapGridProduces4x8ForPortrait3x1InnerBounds() {
        val innerW = 184f
        val innerH = 76f
        val gap = max(2.5f, min(innerW, innerH) * 0.045f)

        val (rows, cols) = WidgetBitmaps.optimalHeatmapGrid(
            daysInMonth = 31,
            widthPx = innerW,
            heightPx = innerH,
            gapPx = gap,
        )

        assertEquals(4, rows)
        assertEquals(8, cols)
    }
}
