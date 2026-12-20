package com.godbeast.datamonitor.ui.screens

import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeedGraphSwipeTest {
    @Test
    fun dragIsLinearInsidePlotAndResistedOutside() = runTest {
        val swipe = SpeedGraphSwipe(backgroundScope, 0)
        swipe.widthPx = 400f
        swipe.startDrag()
        swipe.dragBy(-100f)
        assertEquals(0.25f, swipe.position, 0.0001f)
        swipe.dragBy(-340f)
        assertEquals(1.025f, swipe.position, 0.0001f)
        swipe.dragBy(450f)
        assertEquals(-0.025f, swipe.position, 0.0001f)
        swipe.dragBy(1000f)
        assertEquals(-0.18f, swipe.position, 0.0001f)
    }

    @Test
    fun midpointHasNoCurveAndOvershootCannotDistortTheFinalPlot() {
        for (download in listOf(true, false)) {
            assertEquals(0f, waveScale(0.5f, download), 0f)
            assertEquals(0f, waveAlpha(0.5f, download), 0f)
            val end = if (download) -0.1f else 1.1f
            assertEquals(1f, waveScale(end, download), 0f)
            assertEquals(1f, waveAlpha(end, download), 0f)
        }
        assertEquals(0.425f, waveAlpha(0.25f, true), 0.0001f)
        assertEquals(0.45f / 0.95f, waveAlpha(0.75f, false), 0.0001f)
    }

    @Test
    fun flickRetainsVelocityAcrossSelectionEchoAndReboundsBeforeSettling() = runTest {
        val clock = BroadcastFrameClock()
        val motion = SpeedGraphSwipe(backgroundScope + clock, 0)
        motion.widthPx = 400f
        motion.startDrag()
        motion.dragBy(-60f)
        assertEquals(1, motion.release(-2000f))
        motion.select(1)
        fun frame(ms: Long): Float {
            runCurrent()
            clock.sendFrame(ms * 1_000_000)
            runCurrent()
            return motion.position
        }
        frame(0)
        assertTrue(frame(16) > 0.23f)
        assertTrue(frame(180) > 1f)
        assertTrue(frame(380) < 1f)
        assertEquals(1f, frame(1000), 0f)
        motion.select(0)
        frame(1100)
        assertTrue(frame(1290) < 0f)
        assertEquals(0f, frame(2100), 0f)
    }
}
