package com.godbeast.datamonitor.ui.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.data.speedtest.SpeedTestHistoryStore
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.data.speedtest.SpeedTestRun
import com.godbeast.datamonitor.data.speedtest.SpeedTestTransfer
import com.godbeast.datamonitor.data.speedtest.SpeedTestUiState
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import com.godbeast.datamonitor.ui.viewmodels.SpeedTestViewModel
import com.godbeast.datamonitor.utils.SizeFormatter
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SpeedTestHistoryTest {
    @get:Rule val compose = createComposeRule()
    private val transfer = SpeedTestTransfer(32 * SizeFormatter.MB, 4 * SizeFormatter.MB)
    private val mobile = SpeedTestRun(123456L, "mobile", 3.2, 0.4, 73.2, 8.4, transfer = transfer)
    private val wifi = SpeedTestRun(mobile.timestampMillis, "wifi", 8.12, 3.52, 22.8, 4.1)
    private val noDelete = { _: SpeedTestRun, _: () -> Unit -> error("Unexpected delete") }

    @Test fun historyButtonOpensFromReadyScreenWithoutStartingATest() {
        val vm = SpeedTestViewModel(SpeedTestHistoryStore(ApplicationProvider.getApplicationContext()))
        compose.setContent { ByteMonitorTheme { SpeedTestScreen(vm) } }
        compose.onNodeWithContentDescription("Test history").performClick()
        compose.onNodeWithText("Last 20 tests on this device").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close test history").performClick()
        compose.onNodeWithText("Start test").assertIsDisplayed()
    }

    @Test fun onlyCompletedTestsShowTheExpandableTotal() {
        val result = mutableStateOf(SpeedTestUiState(phase = SpeedTestPhase.IDLE, transfer = transfer))
        compose.setContent {
            ByteMonitorTheme { SpeedTestActiveView(result.value, {}, {}, {}) }
        }
        compose.onNodeWithText("Data used").assertDoesNotExist()
        compose.runOnIdle { result.value = result.value.copy(phase = SpeedTestPhase.COMPLETE) }
        compose.onNodeWithText("36 MB").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Data used").performClick()
        compose.onNodeWithText("32 MB").assertExists()
        compose.onNodeWithText("4 MB").assertExists()
        compose.onNodeWithText("Data used").performClick()
        compose.onNodeWithText("4 MB").assertDoesNotExist()
    }

    @Test fun historyFiltersNetworksAndExpandsCurrentAndLegacyRuns() {
        val open = mutableStateOf(true)
        compose.setContent {
            ByteMonitorTheme {
                if (open.value) SpeedTestHistorySheet(listOf(mobile, wifi), noDelete) { open.value = false }
            }
        }
        compose.onNodeWithText("Data used").assertDoesNotExist()
        compose.onNodeWithText("3.20 MB/s").assertIsDisplayed().performClick()
        compose.onNodeWithText("36 MB").assertIsDisplayed()
        compose.onNodeWithText("32 MB").assertIsDisplayed()
        compose.onNodeWithText("73.2 ms", substring = true).assertIsDisplayed()
        compose.onNodeWithText("8.4 ms", substring = true).assertIsDisplayed()
        compose.onNodeWithText("3.20 MB/s").performClick()
        compose.onNodeWithText("Data used").assertDoesNotExist()
        compose.onNode(hasText("Wi-Fi") and isSelectable()).performClick()
        compose.onNodeWithText("3.20 MB/s").assertDoesNotExist()
        compose.onNodeWithText("8.12 MB/s").performClick()
        compose.onNodeWithText("22.8 ms", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Data used").assertDoesNotExist()
        compose.onNode(hasText("Mobile") and isSelectable()).performClick()
        compose.onNodeWithText("8.12 MB/s").assertDoesNotExist()
        compose.onNodeWithText("3.20 MB/s").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close test history").performClick()
        compose.onNodeWithText("Test history").assertDoesNotExist()
    }

    @Test fun emptyHistoryAndNoNetworkMatchesAreDistinct() {
        val runs = mutableStateOf(emptyList<SpeedTestRun>())
        compose.setContent { ByteMonitorTheme { SpeedTestHistorySheet(runs.value, noDelete) {} } }
        compose.onNodeWithText("No completed tests yet").assertIsDisplayed()
        compose.runOnIdle { runs.value = listOf(mobile) }
        compose.onNodeWithText("Wi-Fi").performClick()
        compose.onNodeWithText("No Wi-Fi tests in recent history").assertIsDisplayed()
    }

    @Test fun expandingTheLastTestRevealsAllDetailsWithoutAnotherScroll() {
        val runs = List(19) { mobile.copy(timestampMillis = 200000L - it) } +
            wifi.copy(transfer = SpeedTestTransfer(SizeFormatter.GB, SizeFormatter.MB / 2))
        compose.setContent { ByteMonitorTheme { SpeedTestHistorySheet(runs, noDelete) {} } }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("8.12 MB/s"))
        compose.onNodeWithText("8.12 MB/s").performScrollTo().performClick()
        compose.onNodeWithText("22.8 ms", substring = true, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("1024.50 MB", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("512 KB", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun onlyRightSwipeDeletesTheSelectedTestInAFilteredList() {
        val other = mobile.copy(downloadMBps = 6.5)
        val runs = mutableStateOf(listOf(wifi, mobile, other))
        val deleted = mutableListOf<SpeedTestRun>()
        compose.setContent {
            ByteMonitorTheme {
                SpeedTestHistorySheet(runs.value, onDelete = { run, _ ->
                    deleted.add(run)
                    runs.value = runs.value - run
                }) {}
            }
        }
        compose.onNode(hasText("Mobile") and isSelectable()).performClick()
        val target = compose.onNodeWithText("3.20 MB/s")
        target.performTouchInput { swipeLeft() }
        compose.runOnIdle { assertEquals(0, deleted.size) }
        target.performTouchInput { swipe(center, center + Offset(width * 0.12f, 0f), 600) }
        compose.runOnIdle { assertEquals(0, deleted.size) }
        target.performClick()
        compose.onNodeWithText("36 MB").assertIsDisplayed()
        target.performTouchInput { swipeRight() }
        target.assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(mobile), deleted) }
        compose.onNodeWithText("6.50 MB/s").assertIsDisplayed().performTouchInput { swipeRight() }
        compose.onNodeWithText("No Mobile tests in recent history").assertIsDisplayed()
        compose.onNode(hasText("All") and isSelectable()).performClick()
        compose.onNodeWithText("8.12 MB/s").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(wifi), runs.value) }
    }
}
