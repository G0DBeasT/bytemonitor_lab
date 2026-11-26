package com.godbeast.datamonitor.utils

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Reusable thread-safe DateTimeFormatter instances to eliminate
 * SimpleDateFormat object allocations during chart computations.
 */
object DateFormats {
    val HOUR: DateTimeFormatter = DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)
    val HOUR_24: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    val WEEKDAY: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
    val DAY_NUMBER: DateTimeFormatter = DateTimeFormatter.ofPattern("d", Locale.ENGLISH)
    val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
    val MONTH_NAME: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)
    val MONTH_FULL_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
    val MONTH_NAME_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
    val FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    val YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy", Locale.ENGLISH)
    val MONTH_DAY_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
    val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    val BACKUP_TIMESTAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH)

    fun format(formatter: DateTimeFormatter, target: Any): String = when (target) {
        is Calendar -> formatter.format(target.toInstant().atZone(target.timeZone.toZoneId()))
        is Date -> formatter.format(target.toInstant().atZone(ZoneId.systemDefault()))
        is Number -> formatter.format(Instant.ofEpochMilli(target.toLong()).atZone(ZoneId.systemDefault()))
        is Instant -> formatter.format(target.atZone(ZoneId.systemDefault()))
        else -> target.toString()
    }
}
