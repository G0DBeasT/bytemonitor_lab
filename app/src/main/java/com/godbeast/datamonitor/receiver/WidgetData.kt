package com.godbeast.datamonitor.receiver

import android.content.Context
import com.godbeast.datamonitor.data.history.HourBlob
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import java.time.LocalDate

/**
 * The series the widgets draw.
 *
 * Both come out of the archive the app is already recording, so a widget never has to
 * poll [android.app.usage.NetworkStatsManager] per bucket just to draw a shape.
 */
internal object WidgetData {

    /** 24 hourly totals for the usage day in progress, oldest first. */
    fun todayHours(context: Context, resetHour: Int, resetMinute: Int): List<Long> {
        val hours = LongArray(24)
        try {
            val day = UsageArchive.usageDayOf(System.currentTimeMillis(), resetHour, resetMinute)
            UsageHistoryDb.get(context).readAppHours(day.toEpochDay()).forEach { row ->
                HourBlob.decode(row.hours).forEach { (hour, counters) ->
                    if (hour in 0..23) {
                        hours[hour] += counters.getOrElse(0) { 0L } +
                            counters.getOrElse(1) { 0L } +
                            counters.getOrElse(2) { 0L } +
                            counters.getOrElse(3) { 0L }
                    }
                }
            }
        } catch (_: Exception) {
            // An unreadable archive simply draws an empty graph.
        }
        return hours.toList()
    }

    /**
     * Every day of the month in progress, oldest first.
     *
     * The list always has the length of the month, so the grid can show the whole month
     * - days still to come stay empty instead of the grid stopping at today.
     */
    fun monthDays(context: Context, resetHour: Int, resetMinute: Int): Pair<Int, List<Long>> {
        val today = UsageArchive.usageDayOf(System.currentTimeMillis(), resetHour, resetMinute)
        val first = today.withDayOfMonth(1)
        val byDay = try {
            UsageArchive.rows(context, first, today)
                .associate { LocalDate.ofEpochDay(it.day) to it.total }
        } catch (_: Exception) {
            emptyMap()
        }
        val days = today.lengthOfMonth()
        val values = (1..days).map { day -> byDay[first.withDayOfMonth(day)] ?: 0L }
        return days to values
    }
}
