package com.godbeast.datamonitor.ui.components

import android.animation.ValueAnimator
import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.godbeast.datamonitor.data.update.DownloadEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class WavyDownloadProgressViewTest {
    @get:Rule val compose = createComposeRule()

    private val progress = mutableStateOf<DownloadEvent.Progress?>(null)

    private fun showTransfer(initial: DownloadEvent.Progress) {
        progress.value = initial
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                WavyDownloadProgressView(
                    progress = progress.value,
                    status = "Downloading",
                )
            }
        }
    }

    private fun assertProgress(percent: Int) {
        compose.onNodeWithText("$percent%", useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(percent / 100f, 0f..1f))).assertExists()
    }

    @Test
    fun waveMovesWhileTheRemainingTrackStaysStill() {
        assumeTrue(ValueAnimator.areAnimatorsEnabled())
        showTransfer(DownloadEvent.Progress(2048, 4096))
        val ring = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(0.5f, 0f..1f)))
        compose.mainClock.advanceTimeBy(100)
        val before = ring.captureToImage().asAndroidBitmap()
        compose.mainClock.advanceTimeBy(250)
        val after = ring.captureToImage().asAndroidBitmap()

        // At 50% the active arc is on the right. Exclude the labels and both end caps.
        fun Bitmap.edge(left: Int) = Bitmap.createBitmap(this, left, 0, width / 4, height)
        val right = before.width * 3 / 4
        assertFalse("The wave froze", before.edge(right).sameAs(after.edge(right)))
        assertTrue("The remaining track moved", before.edge(0).sameAs(after.edge(0)))
        assertProgress(50)
    }

    @Test
    fun lateContentLengthStartsAtActualReading() {
        showTransfer(DownloadEvent.Progress(0, -1))
        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertExists()
        compose.onNodeWithText("%", substring = true).assertDoesNotExist()

        compose.runOnIdle { progress.value = DownloadEvent.Progress(0, 4096) }
        compose.mainClock.advanceTimeByFrame()
        assertProgress(0)
    }

    @Test
    fun progressAndAccessibilityReachCompletionTogether() {
        showTransfer(DownloadEvent.Progress(1024, 4096))
        assertProgress(25)
        compose.runOnIdle { progress.value = DownloadEvent.Progress(3072, 4096) }
        compose.mainClock.advanceTimeBy(1200)
        assertProgress(75)

        compose.runOnIdle { progress.value = null }
        compose.mainClock.advanceTimeByFrame()
        assertProgress(100)
    }
}
