// Utility class providing English data-size formatting for usage values.
package com.godbeast.datamonitor.utils

import java.util.Locale
import kotlin.math.roundToLong

object SizeFormatter {
    private const val KB = 1000.0
    private const val MB = KB * 1000.0
    private const val GB = MB * 1000.0
    private const val TB = GB * 1000.0
    private const val HUNDREDTHS_SWITCH_THRESHOLD = 100_000L

    /**
     * English-only byte formatting: B / KB / MB / GB / TB, 2 decimals unless whole.
     * Uses SI decimal (1000-based) data-usage units (1 TB = 1000 GB, matching Android
     * network data usage and carrier billing) and promotes cleanly before rounding to 1000.
     */
    fun format(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        val safeDouble = safe.toDouble()
        val (value, unit) = when {
            safe >= 1_000_000_000_000L || (safeDouble / GB * 100.0).roundToLong() >= HUNDREDTHS_SWITCH_THRESHOLD ->
                (safeDouble / TB) to "TB"
            safe >= 1_000_000_000L || (safeDouble / MB * 100.0).roundToLong() >= HUNDREDTHS_SWITCH_THRESHOLD ->
                (safeDouble / GB) to "GB"
            safe >= 1_000_000L || (safeDouble / KB * 100.0).roundToLong() >= HUNDREDTHS_SWITCH_THRESHOLD ->
                (safeDouble / MB) to "MB"
            safe >= 1_000L ->
                (safeDouble / KB) to "KB"
            else ->
                return String.format(Locale.ENGLISH, "%d B", safe)
        }

        val roundedHundredths = (value * 100.0).roundToLong()
        return if (roundedHundredths % 100L == 0L) {
            String.format(Locale.ENGLISH, "%d %s", roundedHundredths / 100L, unit)
        } else {
            String.format(Locale.ENGLISH, "%.2f %s", roundedHundredths / 100.0, unit)
        }
    }
}
