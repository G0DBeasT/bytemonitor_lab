package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.data.network.CellSnapshot
import com.godbeast.datamonitor.data.network.CellTowerInfo
import com.godbeast.datamonitor.data.network.SignalQuality
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CellInfoContentTest {
    @get:Rule val compose = createComposeRule()

    private val primary = CellTowerInfo(
        id = "primary", radioLabel = "4G LTE", shortRadio = "LTE", isServing = true,
        isPrimary = true, simLabel = "SIM 1", carrierName = "Test carrier", dbm = -91,
        signalFraction = 0.7f, quality = SignalQuality.GOOD, primaryMetrics = emptyList(),
        mccMnc = null, cellId = "111", pciOrPscLabel = "PCI", pciOrPsc = null,
        tacOrLacLabel = "TAC", tacOrLac = null, channelLabel = "EARFCN", channelNumber = null,
        band = "3", bandwidthKhz = null, timingAdvance = null, estimatedDistanceMeters = null,
    )

    private fun showCells(neighbourCount: Int, modifier: Modifier = Modifier.fillMaxSize()) {
        val cells = listOf(primary) + List(neighbourCount) {
            primary.copy(id = "n$it", radioLabel = "Tower $it", isServing = false, isPrimary = false)
        }
        val snapshot = CellSnapshot(cells, primary, cells.size, 1)
        compose.setContent { ByteMonitorTheme { CellInfoContent(snapshot, false, modifier) } }
    }

    @Test
    fun shortWindowKeepsTheFilteredListReachable() {
        showCells(1, Modifier.fillMaxWidth().height(280.dp))
        compose.onNodeWithText("Test carrier").assertIsDisplayed()
        compose.onNodeWithText("Neighbours").performClick()
        compose.onNodeWithText("Neighbours").assertIsSelected()
        compose.onNodeWithText("Neighbouring cells").assertIsDisplayed()
    }

    private fun carrierBounds() = compose.onNodeWithText("Test carrier").fetchSemanticsNode().boundsInRoot

    private fun swipeList(forward: Boolean) {
        compose.onRoot().performTouchInput {
            val left = Offset(width * 0.12f, height * 0.73f)
            val right = Offset(width * 0.88f, left.y)
            if (forward) swipe(right, left, 300) else swipe(left, right, 300)
        }
    }

    @Test
    fun listSwipesInBothDirectionsWithoutMovingCarrierOrLeakingCards() {
        showCells(10)
        val initial = carrierBounds()
        compose.onNodeWithText("All").assertIsSelected()
        compose.onRoot().performTouchInput {
            down(Offset(width * 0.8f, height * 0.68f))
            moveBy(Offset(-width * 0.45f, 0f), 200)
        }
        assertEquals(initial, carrierBounds())
        compose.onRoot().performTouchInput {
            moveBy(Offset(-width * 0.25f, 0f), 150)
            up()
        }
        compose.onNode(hasText("Serving") and isSelected()).assertIsDisplayed()
        swipeList(true)
        compose.onNodeWithText("Neighbours").assertIsSelected()
        assertEquals(initial, carrierBounds())
        val image = compose.onRoot().captureToImage().toPixelMap()
        val edge = with(compose.density) { 12.dp.roundToPx() }
        val background = image[0, image.height / 2]
        for (y in image.height / 2 until image.height) {
            assertEquals(background, image[edge, y])
            assertEquals(background, image[image.width - 1 - edge, y])
        }
        compose.onRoot().performTouchInput {
            swipe(Offset(centerX, height * 0.89f), Offset(centerX, height * 0.55f), 400)
        }
        val lists = compose.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange),
        )
        assertTrue(lists.fetchSemanticsNodes().any {
            it.config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f
        })
        assertEquals(initial, carrierBounds())
        swipeList(false)
        compose.onNode(hasText("Serving") and isSelected()).assertIsDisplayed()
        swipeList(false)
        compose.onNodeWithText("All").assertIsSelected()
    }

    @Test
    fun expandingServingCellSurvivesEmptyNeighbourPage() {
        showCells(0)
        // The pager also composes adjacent pages, including their serving cards.
        val visible = SemanticsMatcher("visible on the current page") { !it.boundsInRoot.isEmpty }
        val identity = compose.onNode(hasText("Identity") and visible)
        val carrier = compose.onNode(hasText("Test carrier") and visible)
        val initial = carrier.fetchSemanticsNode().boundsInRoot
        compose.onNode(hasText("4G LTE") and visible).performClick()
        val serving = compose.onNode(hasText("Serving") and hasClickAction())
        serving.performClick()
        serving.assertIsSelected()
        identity.assertIsDisplayed()

        compose.onNodeWithText("Neighbours").performClick()
        compose.onNodeWithText("Neighbours").assertIsSelected()
        carrier.assertIsDisplayed()
        assertEquals(initial, carrier.fetchSemanticsNode().boundsInRoot)
        val cellList = hasScrollToIndexAction() and
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        compose.onNode(cellList and visible).onChildren().assertCountEquals(0)

        compose.onNodeWithText("All").performClick()
        compose.onNodeWithText("All").assertIsSelected()
        identity.assertIsDisplayed()
    }
}
