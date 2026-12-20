package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.data.speedtest.SpeedSample
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SpeedTestGraphTest {
    @get:Rule val compose = createComposeRule()
    private val selected = mutableStateOf(SpeedTestChartTab.DOWNLOAD)
    private val phase = mutableStateOf(SpeedTestPhase.COMPLETE)
    private lateinit var pager: PagerState
    private val graph get() = compose.onNodeWithTag("plot")

    private fun showGraph(
        download: List<SpeedSample> = listOf(SpeedSample(0f, 2f), SpeedSample(0.45f, 9f), SpeedSample(1f, 6f)),
        upload: List<SpeedSample> = listOf(SpeedSample(0f, 4f), SpeedSample(1f, 1f)),
    ) {
        compose.setContent {
            ByteMonitorTheme {
                pager = rememberPagerState(initialPage = 1) { 3 }
                HorizontalPager(pager, modifier = Modifier.fillMaxSize()) { page ->
                    if (page == 1) {
                        Box(Modifier.testTag("plot")) {
                            SpeedTestGraphCard(
                                selectedTab = selected.value,
                                downloadSamples = download,
                                uploadSamples = upload,
                                phase = phase.value,
                                downloadColor = Color.Magenta,
                                uploadColor = Color.Cyan,
                                onSelectTab = { selected.value = it },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun containsLine(color: Color): Boolean {
        val pixels = graph.captureToImage().toPixelMap()
        val x = pixels.width / 2
        return (pixels.height / 3 until pixels.height).any { pixels[x, it] == color }
    }

    @Test
    fun bothPlotsLeaveTheLabelsClearAndRiseCloseToTheAxis() {
        val idle = listOf(SpeedSample(0.01f, 0f), SpeedSample(0.03f, 0f), SpeedSample(0.05f, 0f))
        showGraph(
            download = idle + listOf(SpeedSample(0.06f, 4f), SpeedSample(0.45f, 9f), SpeedSample(1f, 6f)),
            upload = idle + listOf(SpeedSample(0.06f, 2f), SpeedSample(1f, 1f)),
        )
        fun checkAxis(lineColor: Color): Int {
            val pixels = graph.captureToImage().toPixelMap()
            val top = pixels.height / 3
            val surface = pixels[0, top]
            val axis = (0 until pixels.width / 3).first { x ->
                (top until pixels.height * 4 / 5).all { y -> pixels[x, y] != surface }
            }
            val startX = axis + with(compose.density) { 1.dp.roundToPx() }
            val origin = (top until pixels.height).filter { pixels[startX, it] == lineColor }
            assertTrue("Curve must start beside zero", origin.isNotEmpty())
            val baseline = (origin.first() + origin.last()) / 2
            val riseX = axis + with(compose.density) { 8.dp.roundToPx() }
            assertTrue("Curve should already be rising", (top until origin.first()).any { pixels[riseX, it] == lineColor })
            val gap = with(compose.density) { 3.dp.roundToPx() }
            // The gap beside the labels must stay clear even at the peak and zero lines.
            for (y in top..baseline) assertEquals(surface, pixels[axis - gap, y])
            assertTrue("Missing zero label", (0 until axis - gap).any { pixels[it, baseline] != surface })
            return axis
        }

        val downloadAxis = checkAxis(Color.Magenta)
        compose.onNodeWithText("Upload").performClick()
        compose.onNodeWithText("Upload").assertIsSelected()
        assertEquals(downloadAxis, checkAxis(Color.Cyan))
    }

    @Test
    fun heldHalfSwipeClearsBothCurvesAndDoesNotMoveTheAppPager() {
        showGraph()
        assertTrue(containsLine(Color.Magenta))
        graph.performTouchInput {
            down(Offset(width * 0.85f, height * 0.6f))
            moveBy(Offset(-(width - 24.dp.toPx()) / 2f - viewConfiguration.touchSlop, 0f), 250)
        }
        val middle = graph.captureToImage().toPixelMap()
        // With both curves hidden there must be no horizontal baseline.
        val x = middle.width / 2
        val surface = middle[x, middle.height / 3]
        for (y in middle.height / 3 until middle.height) assertEquals(surface, middle[x, y])
        compose.runOnIdle { assertEquals(0f, pager.currentPageOffsetFraction, 0.001f) }
        graph.performTouchInput {
            moveBy(Offset(-width * 0.2f, 0f), 180)
            up()
        }
        compose.onNodeWithText("Upload").assertIsSelected()
        assertTrue(containsLine(Color.Cyan))
        compose.runOnIdle { assertEquals(1, pager.settledPage) }
        graph.performTouchInput {
            swipe(Offset(width * 0.2f, centerY), Offset(width * 0.52f, centerY), 90)
        }
        compose.onNodeWithText("Download").assertIsSelected()
        compose.runOnIdle { assertEquals(1, pager.settledPage) }
    }

    @Test
    fun phaseChangesAndTapsUseTheSamePlot() {
        showGraph()
        compose.runOnIdle { phase.value = SpeedTestPhase.DOWNLOAD }
        compose.runOnIdle {
            selected.value = SpeedTestChartTab.UPLOAD
            phase.value = SpeedTestPhase.UPLOAD
        }
        compose.onNodeWithText("Upload").assertIsSelected()
        assertTrue(containsLine(Color.Cyan))
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("Download").assertIsSelected()
        assertTrue(containsLine(Color.Magenta))
    }
}
