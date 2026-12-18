package com.godbeast.datamonitor.ui.dialogs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.ui.theme.AppTheme
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import com.godbeast.datamonitor.ui.theme.LocalThemeTransition
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.theme.ThemeTransitionController
import com.godbeast.datamonitor.ui.theme.ThemeTransitionKind
import com.godbeast.datamonitor.ui.theme.previewSwatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ThemeModeDialogTest {
    @get:Rule val compose = createComposeRule()

    private val origins = mutableListOf<Offset>()
    private val transitions = object : ThemeTransitionController {
        override fun startTransition(origin: Offset?, kind: ThemeTransitionKind?, durationMs: Int, onChange: () -> Unit) {
            origins.add(requireNotNull(origin))
            onChange()
        }
    }

    @Test
    fun onlyChangingModeStartsATransitionFromTheTappedCard() {
        val mode = mutableStateOf(ThemeMode.SYSTEM)
        val selections = mutableListOf<String>()
        compose.setContent {
            ByteMonitorTheme(themeMode = mode.value) {
                CompositionLocalProvider(LocalThemeTransition provides transitions) {
                    ThemeModeDialog(
                        currentMode = mode.value,
                        onDismiss = { error("Selecting a mode should keep the sheet open") },
                        onSelectMode = {
                            mode.value = it
                            selections.add(it)
                        },
                    )
                }
            }
        }

        val system = compose.onNodeWithText("System")
        val light = compose.onNodeWithText("Light")
        val dark = compose.onNodeWithText("Dark")
        system.assertIsDisplayed().assertIsSelected().performClick()
        light.assertIsNotSelected().performClick().assertIsSelected()
        dark.assertIsNotSelected().performClick().assertIsSelected().performClick()
        light.assertIsNotSelected()
        system.performClick().assertIsSelected()
        dark.assertIsNotSelected()

        compose.runOnIdle {
            assertEquals(listOf("System", "Light", "Dark", "Dark", "System"), selections)
            assertEquals(3, origins.size)
            assertEquals(3, origins.map { it.x }.distinct().size)
            assertTrue(origins.all { it.y == origins.first().y && it.y > 0f })
        }
    }

    @Test
    fun systemPreviewShowsBothHalvesOfTheActivePalette() {
        val theme = AppTheme.CRIMSON
        compose.setContent {
            ByteMonitorTheme(appThemeKey = theme.key) {
                ThemeModeDialog(ThemeMode.SYSTEM, theme.key, onDismiss = {}, onSelectMode = {})
            }
        }

        // Sample the background just below the preview border, above the bars and badge.
        val y = with(compose.density) { 14.dp.roundToPx() }
        fun halves(name: String): Pair<Int, Int> {
            val image = compose.onNodeWithText(name).captureToImage().toPixelMap()
            return image[image.width / 3, y].toArgb() to image[image.width * 2 / 3, y].toArgb()
        }

        val light = theme.previewSwatches(isDark = false).first().toArgb()
        val dark = theme.previewSwatches(isDark = true).first().toArgb()
        assertEquals(light to dark, halves("System"))
        assertEquals(light to light, halves("Light"))
        assertEquals(dark to dark, halves("Dark"))
    }
}
