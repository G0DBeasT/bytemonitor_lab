// Utility class providing English data-size formatting for usage values.
package com.godbeast.datamonitor.utils

import java.util.Locale
import kotlin.math.roundToLong

object SizeFormatter {
    // Usage is stored as bytes. Keep the familiar labels with binary steps on every surface.
    const val UNIT_STEP = 1024L
    const val KB = UNIT_STEP
    const val MB = KB * UNIT_STEP
    const val GB = MB * UNIT_STEP
    const val TB = GB * UNIT_STEP

    fun megabytes(bytes: Long): Double = bytes.toDouble() / MB

    internal fun parts(bytes: Long, compact: Boolean = false): Pair<Double, String> {
        val value = bytes.coerceAtLeast(0L).toDouble()
        // Promote before rounding would display 1024 of the smaller unit.
        val threshold = UNIT_STEP - if (compact) 0.5 else 0.005
        return when {
            value >= GB * threshold -> value / TB to "TB"
            value >= MB * threshold -> value / GB to "GB"
            value >= KB * threshold -> value / MB to "MB"
            value >= KB -> value / KB to "KB"
            else -> value to "B"
        }
    }

    fun format(bytes: Long): String {
        val (value, unit) = parts(bytes)
        val roundedHundredths = (value * 100.0).roundToLong()
        return if (roundedHundredths % 100L == 0L) {
            String.format(Locale.ENGLISH, "%d %s", roundedHundredths / 100L, unit)
        } else {
            String.format(Locale.ENGLISH, "%.2f %s", roundedHundredths / 100.0, unit)
        }
    }
}
