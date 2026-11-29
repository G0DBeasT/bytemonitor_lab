package com.godbeast.datamonitor.ui.theme

/**
 * Single source of truth for persisted app theme mode strings.
 */
object ThemeMode {
    const val SYSTEM = "System"
    const val LIGHT = "Light"
    const val DARK = "Dark"

    fun availableModes(): List<String> = listOf(SYSTEM, LIGHT, DARK)

    /**
     * Normalizes persisted mode keys, falling back to [SYSTEM] for legacy or unknown values.
     */
    fun normalize(key: String?): String = when {
        key.equals(LIGHT, ignoreCase = true) -> LIGHT
        key.equals(DARK, ignoreCase = true) -> DARK
        else -> SYSTEM
    }
}
