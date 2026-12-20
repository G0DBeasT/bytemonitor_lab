package com.godbeast.datamonitor.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import com.godbeast.datamonitor.ui.screens.Destination
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FloatingCapsuleNavigationBarTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun indicatorTracksThePagerInBothLayoutDirections() {
        val direction = mutableStateOf(LayoutDirection.Ltr)
        val page = mutableFloatStateOf(0f)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction.value) {
                MaterialTheme(colorScheme = lightColorScheme(secondaryContainer = Color.Magenta)) {
                    FloatingCapsuleNavigationBar(
                        activeDestination = Destination.Home,
                        onNavigate = { _, _ -> },
                        modifier = Modifier.testTag("bar"),
                        pagerOffsetFraction = { page.floatValue },
                    )
                }
            }
        }
        for (layout in LayoutDirection.entries) {
            compose.runOnIdle { direction.value = layout }
            for (index in 0..2) {
                compose.runOnIdle { page.floatValue = index.toFloat() }
                val pixels = compose.onNodeWithTag("bar").captureToImage().toPixelMap()
                val selected = if (layout == LayoutDirection.Ltr) index else 2 - index
                for (slot in 0..2) {
                    // Sample the fill beside the icon, clear of the border and label.
                    val x = pixels.width * (slot * 4 + 1) / 12
                    assertEquals("$layout page $index slot $slot", slot == selected,
                        pixels[x, pixels.height / 2] == Color.Magenta)
                }
            }
        }
    }
}
