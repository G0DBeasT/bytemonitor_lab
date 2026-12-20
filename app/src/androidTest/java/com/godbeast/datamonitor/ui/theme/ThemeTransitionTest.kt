package com.godbeast.datamonitor.ui.theme

import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ThemeTransitionTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var controller: ThemeTransitionController
    private val background = mutableStateOf(Color.Red)
    private val events = mutableListOf<Boolean>()

    private fun showContent() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        compose.setContent {
            ThemeTransitionContainer(
                defaultKind = ThemeTransitionKind.WIPE_RIGHT,
                onTransitionStateChanged = { events.add(it) },
            ) {
                controller = LocalThemeTransition.current
                Box(Modifier.fillMaxSize().background(background.value))
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
    }

    private fun changeTo(color: Color) {
        compose.runOnIdle {
            controller.startTransition(durationMs = 600) { background.value = color }
        }
        compose.waitUntil(timeoutMillis = 5_000) { background.value == color }
        compose.runOnIdle { assertTrue(controller.isTransitioning) }
    }

    private fun assertEdges(left: Color, right: Color) {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        assertEquals(left, pixels[pixels.width / 10, pixels.height / 2])
        assertEquals(right, pixels[pixels.width * 9 / 10, pixels.height / 2])
    }

    @Test
    fun wipeKeepsOldFrameOpaqueWhileApplyingTheNewTheme() {
        showContent()
        changeTo(Color.Blue)
        compose.mainClock.advanceTimeByFrame()
        assertEdges(Color.Red, Color.Red)
        compose.mainClock.advanceTimeByFrame()
        assertEdges(Color.Red, Color.Red)
        compose.mainClock.advanceTimeBy(250)
        assertEdges(Color.Blue, Color.Red)
        compose.mainClock.advanceTimeBy(600)
        assertEdges(Color.Blue, Color.Blue)
        compose.runOnIdle {
            assertFalse(controller.isTransitioning)
            assertEquals(listOf(true, false), events)
        }
    }

    @Test
    fun aReplacementWipeOwnsCleanupAndNoneClearsAnyOverlay() {
        showContent()
        changeTo(Color.Blue)
        compose.mainClock.advanceTimeBy(250)
        changeTo(Color.Green)
        compose.mainClock.advanceTimeBy(250)
        assertEdges(Color.Green, Color.Blue)
        compose.runOnIdle {
            assertEquals(listOf(true), events)
            controller.startTransition(kind = ThemeTransitionKind.NONE) { background.value = Color.White }
            assertFalse(controller.isTransitioning)
        }
        compose.mainClock.advanceTimeBy(900)
        assertEdges(Color.White, Color.White)
        compose.runOnIdle { assertEquals(listOf(true, false), events) }
    }
}
