package com.godbeast.datamonitor.ui.screens

import android.animation.ValueAnimator
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SpeedTestReadyViewTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun pulseOnlyRunsOnTheActivePageAndTheStartButtonReceivesOneTap() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        val active = mutableStateOf(false)
        var taps = 0
        compose.setContent {
            ByteMonitorTheme {
                SpeedTestReadyView(onStartTest = { taps++ }, isPageActive = active.value)
            }
        }
        compose.mainClock.autoAdvance = false
        fun frame() = compose.onRoot().captureToImage().asAndroidBitmap()

        val paused = frame()
        compose.mainClock.advanceTimeBy(600)
        assertTrue(paused.sameAs(frame()))
        compose.runOnIdle { active.value = true }
        compose.mainClock.advanceTimeBy(200)
        val first = frame()
        compose.mainClock.advanceTimeBy(600)
        assertFalse(first.sameAs(frame()))
        compose.runOnIdle { active.value = false }
        compose.mainClock.advanceTimeByFrame()
        assertTrue(paused.sameAs(frame()))

        compose.runOnIdle { active.value = true }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithText("Start test").performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, taps) }
    }
}
