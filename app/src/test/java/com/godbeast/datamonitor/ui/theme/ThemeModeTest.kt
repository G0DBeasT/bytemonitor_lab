package com.godbeast.datamonitor.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {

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
        assertEquals(AppTheme.DEFAULT, AppTheme.fromKey("unknown"))

        assertEquals(AppTheme.DEFAULT, AppTheme.entries[0])
        assertEquals(AppTheme.DYNAMIC, AppTheme.entries[1])
    }
}
