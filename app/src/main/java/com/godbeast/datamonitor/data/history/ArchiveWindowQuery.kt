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
        limit: Int = 10,
        onSlice: ((Long, Int, LongArray) -> Unit)? = null,
        missingDeviceDaysOnly: Boolean = false,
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
        val recordedTotals = db.read(firstDay, lastDay).associateBy { it.day }
        val archive = ArchivedAppUsage(context)

        fun add(time: Long, uid: Int, bytes: LongArray) {
            val entry = acc.getOrPut(uid) { LongArray(4) }
            for (k in 0..3) entry[k] += bytes[k]
            onSlice?.invoke(time, uid, bytes)
        }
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
            if (missingDeviceDaysOnly && (epochDay in recordedTotals || epochDay < cutoffDay)) {
                day = day.plusDays(1)
                continue
            }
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
                        add(dayBegin, row.uid, longArrayOf(row.cellularRx, row.cellularTx, row.wifiRx, row.wifiTx))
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
                            add(dayBegin, row.uid, longArrayOf(row.cellularRx, row.cellularTx, row.wifiRx, row.wifiTx))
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
                    daily = if ((epochDay..pageEnd).all { masks[it] == 0xFFFFFFL && it in hourly }) emptyMap()
                        else db.readAppDays(epochDay, pageEnd).groupBy { it.day }
                }
                val mask = masks[epochDay] ?: 0L
                val total = recordedTotals[epochDay]
                val blobs = hourly[epochDay].orEmpty()
                val dayRows = daily[epochDay].orEmpty()
                if (wholeDay && mask == 0xFFFFFFL && blobs.isNotEmpty()) {
                    anyDayArchived = true
                    for ((uid, slots) in archive.hours(blobs, total)) {
                        val sum = LongArray(4)
                        for (bytes in slots.values) for (k in 0..3) sum[k] += bytes[k]
                        add(dayBegin, uid, sum)
                    }
                } else if (wholeDay && dayRows.isNotEmpty()) {
                    anyDayArchived = true
                    archive.days(dayRows, total).forEach { (uid, bytes) -> add(dayBegin, uid, bytes) }
                } else if (wholeDay && blobs.isEmpty() && (total?.total == 0L || (total == null && mask == 0xFFFFFFL))) {
                    anyDayArchived = true
                } else if (mask != 0L && blobs.isNotEmpty()) {
                    // Keep each covered hour once. Query only the contiguous gaps.
                    val decoded = archive.hours(blobs, total)
                    var gapStart: Long? = null
                    fun fillGap(end: Long) {
                        val start = gapStart ?: return
                        gapStart = null
                        val live = AppUsageArchive.collectPerUid(context, start, end)
                        live?.forEach { (uid, bytes) -> add(start, uid, bytes) }
                        if (!live.isNullOrEmpty()) anyDayArchived = true
                    }
                    for (hour in 0..23) {
                        val begin = UsageArchive.hourStart(day, hour, resetHour, resetMinute)
                        val end = UsageArchive.hourStart(day, hour + 1, resetHour, resetMinute)
                        if (end <= windowStart || begin > windowEnd || begin == end) continue
                        if (begin < windowStart || end > windowEnd + 1 || mask and (1L shl hour) == 0L) {
                            if (gapStart == null) gapStart = maxOf(begin, windowStart)
                            continue
                        }
                        fillGap(begin)
                        anyDayArchived = true
                        for ((uid, slots) in decoded) slots[hour]?.let { add(begin, uid, it) }
                    }
                    fillGap(windowEnd + 1)
                } else if (first == last) {
                    return null
                } else if (total != null || !wholeDay) {
                    // A device total alone does not prove there was no app traffic.
                    val live = AppUsageArchive.collectPerUid(context, windowStart, windowEnd + 1)
                    live?.forEach { (uid, bytes) -> add(windowStart, uid, bytes) }
                    if (!live.isNullOrEmpty()) anyDayArchived = true
                }
            }
            day = day.plusDays(1)
        }

        if (!anyDayArchived) return null

        return acc.entries
            .filter { (_, bytes) -> bytes.any { it > 0L } }
            .map { (uid, v) -> AppUsageSlice(uid, v[0], v[1], v[2], v[3]) }
            .sortedByDescending { it.total }
            .take(limit)
    }
}
