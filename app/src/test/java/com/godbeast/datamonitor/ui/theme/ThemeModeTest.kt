package com.godbeast.datamonitor.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {

    private fun Color.isNeutralGray(): Boolean =
        red == green && green == blue

    @Test
    fun normalizeHandlesAllModesAndUnknownInputs() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize(""))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize("system"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.normalize("light"))
        assertEquals(ThemeMode.DARK, ThemeMode.normalize("dark"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize("dynamic"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.normalize("unknown"))

        val modes = ThemeMode.availableModes()
        assertEquals(listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK), modes)
        assertTrue(modes.contains(ThemeMode.SYSTEM))
        assertFalse(modes.contains("Dynamic"))
    }

    @Test
    fun appThemeResolvesDefaultDynamicAndCuratedKeys() {
        assertEquals(AppTheme.DEFAULT, AppTheme.fromKey(null))
        assertEquals(AppTheme.DEFAULT, AppTheme.fromKey("default"))
        assertEquals(AppTheme.DYNAMIC, AppTheme.fromKey("dynamic"))
        assertEquals(AppTheme.DYNAMIC, AppTheme.fromKey("DYNAMIC"))
        assertEquals(AppTheme.AMETHYST, AppTheme.fromKey("amethyst"))
        assertEquals(AppTheme.AQUA_MINT, AppTheme.fromKey("aqua_mint"))
        assertEquals(AppTheme.ESPRESSO_COPPER, AppTheme.fromKey("espresso_copper"))
        assertEquals(AppTheme.MONOCHROME, AppTheme.fromKey("monochrome"))
        assertEquals(AppTheme.MONOCHROME, AppTheme.fromKey("obsidian_amethyst"))
        assertEquals(AppTheme.DEFAULT, AppTheme.fromKey("unknown"))

        assertEquals(AppTheme.DEFAULT, AppTheme.entries[0])
        assertEquals(AppTheme.DYNAMIC, AppTheme.entries[1])
        assertEquals(AppTheme.ESPRESSO_COPPER, AppTheme.entries[AppTheme.entries.lastIndex - 1])
        assertEquals(AppTheme.MONOCHROME, AppTheme.entries.last())
    }

    @Test
    fun monochromeThemeUsesPureBlackWhiteAndGreyShades() {
        val lightScheme = AppTheme.MONOCHROME.toColorScheme(isDark = false, isAmoled = false)
        val darkScheme = AppTheme.MONOCHROME.toColorScheme(isDark = true, isAmoled = false)
        val amoledScheme = AppTheme.MONOCHROME.toColorScheme(isDark = true, isAmoled = true)

        listOf(lightScheme, darkScheme, amoledScheme).forEach { scheme ->
            assertTrue(scheme.primary.isNeutralGray())
            assertTrue(scheme.onPrimary.isNeutralGray())
            assertTrue(scheme.primaryContainer.isNeutralGray())
            assertTrue(scheme.onPrimaryContainer.isNeutralGray())
            assertTrue(scheme.secondary.isNeutralGray())
            assertTrue(scheme.secondaryContainer.isNeutralGray())
            assertTrue(scheme.tertiary.isNeutralGray())
            assertTrue(scheme.background.isNeutralGray())
            assertTrue(scheme.onBackground.isNeutralGray())
            assertTrue(scheme.surface.isNeutralGray())
            assertTrue(scheme.onSurface.isNeutralGray())
            assertTrue(scheme.surfaceContainer.isNeutralGray())
            assertTrue(scheme.outlineVariant.isNeutralGray())
        }

        assertEquals(Color.White, lightScheme.background)
        assertEquals(Color.Black, lightScheme.primary)
        assertEquals(Color.White, darkScheme.primary)
        assertEquals(Color.Black, amoledScheme.background)

        val lightExtended = AppTheme.MONOCHROME.toExtendedColors(isDark = false)
        val darkExtended = AppTheme.MONOCHROME.toExtendedColors(isDark = true)

        // Light mode graphs/widgets use distinct neutral grey shades (neither pure black nor pure white)
        assertTrue(lightExtended.chartDownload.isNeutralGray())
        assertTrue(lightExtended.chartUpload.isNeutralGray())
        assertNotEquals(Color.Black, lightExtended.chartDownload)
        assertNotEquals(Color.White, lightExtended.chartUpload)
        assertTrue(lightExtended.chartDownload.red < lightExtended.chartUpload.red)

        assertTrue(darkExtended.chartDownload.isNeutralGray())
        assertTrue(darkExtended.chartUpload.isNeutralGray())
        assertTrue(darkExtended.chartDownload.red < darkExtended.chartUpload.red)
    }
}
