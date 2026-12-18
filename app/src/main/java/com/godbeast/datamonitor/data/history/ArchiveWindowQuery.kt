package com.godbeast.datamonitor.data.history

import android.content.Context
import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppHourRow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

internal object ArchiveWindowQuery {
    fun appsForWindow(
        context: Context,
        startMillis: Long,
        endMillis: Long,
        resetHour: Int,
        resetMinute: Int,
        limit: Int = 10
    ): List<AppUsageSlice>? {
        if (endMillis <= startMillis || endMillis >= System.currentTimeMillis()) return null

        val first = UsageArchive.usageDayOf(startMillis, resetHour, resetMinute)
        val last = UsageArchive.usageDayOf(endMillis, resetHour, resetMinute)
        val db = UsageHistoryDb.get(context)
        val acc = HashMap<Int, LongArray>()
        val cutoffDay = LocalDate.now().minusYears(AppUsageArchive.HOURLY_RETENTION_YEARS).toEpochDay()
        var anyDayArchived = false

        val firstDay = maxOf(first.toEpochDay(), cutoffDay)
        val lastDay = last.toEpochDay()
        val masks = db.hourMasks(firstDay, lastDay)
        val recordedTotals = db.totalDays(firstDay, lastDay)
        // Page through long windows. Keep at most a fortnight of blobs in memory.
        var pageEnd = Long.MIN_VALUE
        var hourly = emptyMap<Long, List<AppHourRow>>()
        var daily = emptyMap<Long, List<AppDayRow>>()
        val oldEnd = minOf(cutoffDay - 1, lastDay)
        val weeks = if (first.toEpochDay() > oldEnd) emptyMap() else
            db.readAppWeeks(first.toEpochDay() - 6, oldEnd).groupBy { it.weekStart }
        fun monthKey(date: LocalDate) = date.year * 12L + date.monthValue - 1
        val months = if (first.toEpochDay() > oldEnd) emptyMap() else
            db.readAppMonths(monthKey(first), monthKey(LocalDate.ofEpochDay(oldEnd))).groupBy { it.month }

        var day = first
        while (!day.isAfter(last)) {
            val epochDay = day.toEpochDay()
            val dayBegin = UsageArchive.dayStart(day, resetHour, resetMinute)
            val dayEnd = UsageArchive.dayStart(day.plusDays(1), resetHour, resetMinute) - 1
            val windowStart = maxOf(startMillis, dayBegin)
            val windowEnd = minOf(endMillis, dayEnd)
            val wholeDay = windowStart == dayBegin && windowEnd >= dayEnd

            if (epochDay < cutoffDay) {
                // Older than 5 years: query rolled-up weekly/monthly/yearly tiers
                val weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
                val weekRows = weeks[weekStart].orEmpty()
                if (weekRows.isNotEmpty()) {
                    anyDayArchived = true
                    weekRows.forEach { row ->
                        val entry = acc.getOrPut(row.uid) { LongArray(4) }
                        entry[0] += row.cellularRx
                        entry[1] += row.cellularTx
                        entry[2] += row.wifiRx
                        entry[3] += row.wifiTx
                    }
                    // Advance to end of week
                    val daysUntilEndOfWeek = (7 - day.dayOfWeek.value).coerceAtLeast(0)
                    day = day.plusDays(daysUntilEndOfWeek.toLong())
                } else {
                    // Try monthly
                    val month = monthKey(day)
                    val monthRows = months[month].orEmpty()
                    if (monthRows.isNotEmpty()) {
                        anyDayArchived = true
                        monthRows.forEach { row ->
                            val entry = acc.getOrPut(row.uid) { LongArray(4) }
                            entry[0] += row.cellularRx
                            entry[1] += row.cellularTx
                            entry[2] += row.wifiRx
                            entry[3] += row.wifiTx
                        }
                        day = day.with(TemporalAdjusters.lastDayOfMonth())
                    }
                }
            } else {
                // Within 5 years: query tier_hour or tier_day
                if (epochDay > pageEnd) {
                    pageEnd = minOf(lastDay, epochDay + 13)
                    val blobs = HashMap<Long, MutableList<AppHourRow>>()
                    if ((epochDay..pageEnd).any { (masks[it] ?: 0L) != 0L }) {
                        db.forEachAppHour(epochDay, pageEnd) { d, uid, bytes ->
                            blobs.getOrPut(d) { ArrayList() }.add(AppHourRow(uid, bytes))
                        }
                    }
                    hourly = blobs
                    daily = if ((epochDay..pageEnd).all { masks[it] == 0xFFFFFFL }) emptyMap()
                        else db.readAppDays(epochDay, pageEnd).groupBy { it.day }
                }
                val mask = masks[epochDay] ?: 0L
                val hours = ArrayList<Int>(24)
                var hourlyComplete = true

                for (hour in 0..23) {
                    val slotStart = UsageArchive.hourStart(day, hour, resetHour, resetMinute)
                    val slotEnd = UsageArchive.hourStart(day, hour + 1, resetHour, resetMinute) - 1
                    if (slotEnd < windowStart || slotStart > windowEnd) continue
                    if (slotStart < windowStart || slotEnd > windowEnd) {
                        hourlyComplete = false
                        break
                    }
                    hours.add(hour)
                    if ((mask and (1L shl hour)) == 0L) hourlyComplete = false
                }

                if (hourlyComplete && hours.isNotEmpty()) {
                    anyDayArchived = true
                    hourly[epochDay].orEmpty().forEach { row ->
                        val entry = acc.getOrPut(row.uid) { LongArray(4) }
                        for ((hour, v) in HourBlob.decode(row.hours)) {
                            if (hour !in hours) continue
                            entry[0] += v[0]
                            entry[1] += v[1]
                            entry[2] += v[2]
                            entry[3] += v[3]
                        }
                    }
                } else if (wholeDay && epochDay in daily) {
                    anyDayArchived = true
                    daily[epochDay].orEmpty().forEach { row ->
                        val entry = acc.getOrPut(row.uid) { LongArray(4) }
                        entry[0] += row.cellularRx
                        entry[1] += row.cellularTx
                        entry[2] += row.wifiRx
                        entry[3] += row.wifiTx
                    }
                } else if (wholeDay && epochDay in recordedTotals) {
                    // Explicit 0-byte archived day: do not smear weekly totals or fall back to OS.
                    anyDayArchived = true
                } else if (first == last) {
                    // Single-day or sub-day window with no archive coverage: let caller fall back to live OS query.
                    return null
                } else if (!wholeDay) {
                    // Partial day inside a multi-day window (e.g., today's closed hours before the current hour):
                    // splice covered hours from tier_hour and fetch any missing closed hours from OS.
                    val coveredHours = HashSet<Int>()
                    val missingRanges = ArrayList<Pair<Long, Long>>()
                    for (hour in 0..23) {
                        val slotStart = UsageArchive.hourStart(day, hour, resetHour, resetMinute)
                        val slotEndExclusive = UsageArchive.hourStart(day, hour + 1, resetHour, resetMinute)
                        if (slotEndExclusive - 1L < windowStart || slotStart > windowEnd) continue
                        val clippedStart = maxOf(slotStart, windowStart)
                        val clippedEndExclusive = minOf(slotEndExclusive, windowEnd + 1L)
                        if (clippedEndExclusive <= clippedStart) continue
                        val fullHourCovered = clippedStart == slotStart &&
                            clippedEndExclusive == slotEndExclusive &&
                            (mask and (1L shl hour)) != 0L
                        if (fullHourCovered) {
                            coveredHours.add(hour)
                        } else {
                            missingRanges.add(clippedStart to clippedEndExclusive)
                        }
                    }
                    if (coveredHours.isNotEmpty()) {
                        anyDayArchived = true
                        hourly[epochDay].orEmpty().forEach { row ->
                            val entry = acc.getOrPut(row.uid) { LongArray(4) }
                            for ((hour, v) in HourBlob.decode(row.hours)) {
                                if (hour !in coveredHours) continue
                                entry[0] += v[0]
                                entry[1] += v[1]
                                entry[2] += v[2]
                                entry[3] += v[3]
                            }
                        }
                    }
                    if (missingRanges.isNotEmpty()) {
                        val mergedMissing = ArrayList<Pair<Long, Long>>(missingRanges.size)
                        for (r in missingRanges) {
                            val prev = mergedMissing.lastOrNull()
                            if (prev != null && prev.second == r.first) {
                                mergedMissing[mergedMissing.lastIndex] = prev.first to r.second
                            } else {
                                mergedMissing.add(r)
                            }
                        }
                        for ((mStart, mEnd) in mergedMissing) {
                            AppUsageArchive.collectPerUid(context, mStart, mEnd)?.forEach { (uid, v) ->
                                val entry = acc.getOrPut(uid) { LongArray(4) }
                                for (k in 0..3) entry[k] += v[k]
                            }
                        }
                    }
                }
                // Missing wholeDay inside a multi-day window (e.g. pre-horizon days in Monthly/Yearly):
                // skip without discarding already-accumulated days.
            }
            day = day.plusDays(1)
        }

        if (!anyDayArchived) return null

        return acc.entries
            .map { (uid, v) -> AppUsageSlice(uid, v[0], v[1], v[2], v[3]) }
            .sortedByDescending { it.total }
            .take(limit)
    }
}
