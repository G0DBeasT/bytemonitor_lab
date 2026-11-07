// JVM screenshot tests for the dimensions the APK and the HTML preview share.
//
// These render REAL Compose through Robolectric and write PNGs, so the numbers
// in UiMetrics.kt are verified as pixels rather than as source text. They exist
// because the app once shipped a 52sp usage total against the preview's 36px and
// nobody noticed until it was installed on a phone.
//
// Run (needs a JDK + Android SDK + Maven access):
//   ./gradlew :app:testDebugUnitTest -PenableScreenshots=true
//
// PNGs land in app/screenshots/. Commit them to lock the baseline; CI then fails
// on any pixel change. They are only compiled when -PenableScreenshots is set,
// so a normal assembleDebug never touches Roborazzi or Robolectric.
package com.godbeast.datamonitor.screenshots

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.godbeast.datamonitor.ui.components.GraphFilterChip
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.ui.components.UsageSemiGauge
import com.godbeast.datamonitor.ui.screens.ModernUsageSummary
import com.godbeast.datamonitor.ui.theme.FlowMeterTheme
import com.godbeast.datamonitor.ui.theme.GaugeMetrics
import com.godbeast.datamonitor.ui.theme.ThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Widths chosen to straddle HomeSummaryMetrics.compactBreakpoint (340dp of
 * CONTENT width): 366dp exercises the roomy variant, 320dp the compact one.
 * A fixed density and font scale keep the PNGs byte-stable across machines.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w366dp-h800dp-mdpi")
class UiParityScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun shot(name: String, content: @Composable () -> Unit) {
        composeRule.setContent {
            // Material You off: dynamic colour would differ per device.
            FlowMeterTheme(themeMode = ThemeMode.LIGHT, useMaterialYou = false) {
                Box(modifier = Modifier.testTag("root")) { content() }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("root").captureRoboImage(filePath = "screenshots/$name.png")
    }

    // ---------------- Total Usage card ----------------

    @Test
    fun totalUsageCard_roomy() = shot("usage_total_roomy") {
        Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            ModernUsageSummary(
                totalUsage = 7_000_000_000L,
                downUsage = 5_200_000_000L,
                upUsage = 1_800_000_000L,
                header = { ChipPair() },
            )
        }
    }

    @Test
    fun totalUsageCard_longValue() = shot("usage_total_long_value") {
        Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            ModernUsageSummary(
                totalUsage = 1_023_990_000_000L,
                downUsage = 900_000_000_000L,
                upUsage = 123_990_000_000L,
                header = { ChipPair() },
            )
        }
    }

    @Test
    fun totalUsageCard_zero() = shot("usage_total_zero") {
        Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            ModernUsageSummary(totalUsage = 0L, downUsage = 0L, upUsage = 0L, header = { ChipPair() })
        }
    }

    // ---------------- filter chips ----------------

    @Test
    fun filterChips_shortSelection() = shot("chips_short") {
        Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) { ChipPair() }
    }

    @Test
    fun filterChips_longSelection() = shot("chips_long") {
        Box(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GraphFilterChip(
                    selectedText = "Custom",
                    options = listOf("Daily", "Monthly", "Custom"),
                    contentDescription = "Period",
                ) {}
                GraphFilterChip(
                    selectedText = "Wi-Fi only",
                    options = listOf("Both", "Mobile only", "Wi-Fi only"),
                    contentDescription = "Network",
                ) {}
            }
        }
    }

    // ---------------- Settings rows ----------------

    @Test
    fun settingsRows() = shot("settings_rows") {
        Column(modifier = Modifier.fillMaxWidth()) {
            SettingsGroup(title = "Appearance") {
                SettingsItem(
                    icon = Icons.Rounded.Palette,
                    title = "App Theme",
                    subtitle = "System",
                    onClick = {},
                )
                SettingsItem(
                    icon = Icons.Rounded.Palette,
                    title = "Material You",
                    subtitle = "Use system accent colors",
                    trailingContent = { Switch(checked = true, onCheckedChange = {}) },
                )
            }
            SettingsGroup(title = "Refresh") {
                SettingsItem(
                    icon = Icons.Rounded.Refresh,
                    title = "Live refresh",
                    subtitle = "Every 3 seconds",
                    onClick = {},
                )
            }
        }
    }

    @Test
    fun settingsRow_noSubtitle() = shot("settings_row_no_subtitle") {
        Column(modifier = Modifier.fillMaxWidth()) {
            SettingsGroup(title = "About") {
                SettingsItem(
                    icon = Icons.Rounded.Palette,
                    title = "github.com/G0DBeasT/bytemonitor",
                    onClick = {},
                )
            }
        }
    }

    // ---------------- gauge ----------------

    @Test
    fun gauge_roomy() = shot("gauge_roomy") {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            UsageSemiGauge(downFraction = 0.74f, totalValue = "7.00", totalUnit = "GB")
        }
    }

    @Test
    fun gauge_compact() = shot("gauge_compact") {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            UsageSemiGauge(
                downFraction = 0.74f,
                totalValue = "1023.99",
                totalUnit = "MB",
                width = GaugeMetrics.compactWidth,
                height = GaugeMetrics.compactHeight,
            )
        }
    }

    /** The chip pair exactly as both screens lay it out. */
    @Composable
    private fun ChipPair() {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GraphFilterChip(
                selectedText = "Daily",
                options = listOf("Daily", "Monthly", "Custom"),
                contentDescription = "Period",
            ) {}
            GraphFilterChip(
                selectedText = "Both",
                options = listOf("Both", "Mobile only", "Wi-Fi only"),
                contentDescription = "Network",
            ) {}
        }
    }
}
