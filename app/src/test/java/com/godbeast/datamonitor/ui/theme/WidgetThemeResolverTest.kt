package com.godbeast.datamonitor.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetThemeResolverTest {

    @Test
    fun monochromeDark_producesDarkInnerCircleAndLightText() {
        val scheme = AppTheme.MONOCHROME.toColorScheme(isDark = true, isAmoled = false)
        val ext = AppTheme.MONOCHROME.toExtendedColors(isDark = true, isAmoled = false)
        val resolved = WidgetThemeResolver.fromScheme(
            colorScheme = scheme,
            extendedColors = ext,
            isDark = true,
            isAmoled = false,
            backgroundOpacity = 1f,
        )

        assertTrue("Inner circle must be dark in monochrome dark mode", Color(resolved.innerCircleSurface).luminance() < 0.15f)
        assertTrue("Card background must be dark in monochrome dark mode", Color(resolved.cardBackground).luminance() < 0.15f)
        assertTrue("Primary text must be light in monochrome dark mode", Color(resolved.primaryText).luminance() > 0.85f)
    }

    @Test
    fun monochromeAmoled_producesNearBlackInnerCircleAndLightText() {
        val scheme = AppTheme.MONOCHROME.toColorScheme(isDark = true, isAmoled = true)
        val ext = AppTheme.MONOCHROME.toExtendedColors(isDark = true, isAmoled = true)
        val resolved = WidgetThemeResolver.fromScheme(
            colorScheme = scheme,
            extendedColors = ext,
            isDark = true,
            isAmoled = true,
            backgroundOpacity = 1f,
        )

        assertTrue("Inner circle must be near-black in monochrome AMOLED", Color(resolved.innerCircleSurface).luminance() < 0.05f)
        assertTrue("Card background must be pure black in monochrome AMOLED", Color(resolved.cardBackground).luminance() < 0.01f)
        assertTrue("Primary text must be light in monochrome AMOLED", Color(resolved.primaryText).luminance() > 0.85f)
    }
}
