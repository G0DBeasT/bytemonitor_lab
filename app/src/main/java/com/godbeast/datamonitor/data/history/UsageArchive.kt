package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.util.Log
import android.content.Context
import android.net.NetworkCapabilities
import com.godbeast.datamonitor.data.UserPreferencesRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first

/**
 * Keeps [UsageHistoryDb] up to date and answers range queries from it.
 *
 * Every figure the app shows is otherwise a live NetworkStatsManager call, so
 * history is bounded by whatever the OS still retains. This turns a rolling window
 * into a permanent, append-only archive: one row per day, written while the service
 * polls and healed by a backwards scan whenever the app starts.
 */
object UsageArchive {

    /** Throttle for the periodic write; the service polls once a second. */
    private const val WRITE_INTERVAL_MS = 60_000L

    /** How far back the heal-on-start scan looks. ~13 months, well past any OS window. */
    private const val BACKFILL_SCAN_DAYS = 400L

    /** Queries allowed per run, so a fresh install seeds itself over a few launches. */
    private const val BACKFILL_MAX_QUERIES = 120

    /** Three empty days in a row means we walked past everything the OS remembers. */
    private const val BACKFILL_GAP_LIMIT = 3

    @Volatile private var lastWriteAt = 0L
    @Volatile private var lastWrittenDay = Long.MIN_VALUE
    @Volatile private var backfilledThisProcess = false

    // --- day boundaries ------------------------------------------------------

    fun zone(): ZoneId = ZoneId.systemDefault()

    /** The usage day containing [millis], given the user's reset hour and minute. */
    fun usageDayOf(millis: Long, resetHour: Int, resetMinute: Int): LocalDate {
        val atReset = Instant.ofEpochMilli(millis).atZone(zone())
            .withHour(resetHour).withMinute(resetMinute).withSecond(0).withNano(0)
        return if (atReset.toInstant().toEpochMilli() > millis) atReset.toLocalDate().minusDays(1)
        else atReset.toLocalDate()
    }

    /** First instant of [date]'s usage day. */
    fun dayStart(date: LocalDate, resetHour: Int, resetMinute: Int): Long =
        date.atTime(resetHour, resetMinute).atZone(zone()).toInstant().toEpochMilli()

    private fun dayEnd(date: LocalDate, resetHour: Int, resetMinute: Int): Long =
        dayStart(date.plusDays(1), resetHour, resetMinute) - 1

    // --- writing -------------------------------------------------------------

    /**
     * Records today's running total. Cheap enough for the service's poll loop
     * because it is throttled to once a minute, and always writes when the day
     * changes so no day is ever missed by the throttle.
     */
    suspend fun recordToday(context: Context, resetHour: Int, resetMinute: Int, force: Boolean = false) {
        val now = System.currentTimeMillis()
        val today = usageDayOf(now, resetHour, resetMinute)
        val epochDay = today.toEpochDay()

        var justClosed: LocalDate? = null
        synchronized(this) {
            if (!force && epochDay == lastWrittenDay && now - lastWriteAt < WRITE_INTERVAL_MS) return
            if (lastWrittenDay != Long.MIN_VALUE && lastWrittenDay != epochDay) {
                justClosed = LocalDate.ofEpochDay(lastWrittenDay)
            }
            lastWriteAt = now
            lastWrittenDay = epochDay
        }

        val db = UsageHistoryDb.get(context)
        // The day that just ended was last written a poll earlier; record it whole so
        // the archive keeps an exact total rather than a value one interval short.
        justClosed?.let { day ->
            queryDay(context, day, resetHour, resetMinute, dayEnd(day, resetHour, resetMinute))
                ?.let(db::upsert)
        }
        queryDay(context, today, resetHour, resetMinute, now)?.let(db::upsert)
    }

    /**
     * Fills days the archive is missing and the OS can still provide. Walks backwards
     * from yesterday so the newest gaps close first, and stops after a run of empty
     * days — that is the edge of the OS retention window.
     */
    suspend fun backfill(context: Context, force: Boolean = false) {
        if (backfilledThisProcess && !force) return
        backfilledThisProcess = true

        try {
            val repository = UserPreferencesRepository(context)
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()

            val now = System.currentTimeMillis()
            val today = usageDayOf(now, resetHour, resetMinute)
            val oldest = today.minusDays(BACKFILL_SCAN_DAYS)
            val db = UsageHistoryDb.get(context)

            val known = db.read(oldest.toEpochDay(), today.minusDays(1).toEpochDay())
                .mapTo(HashSet()) { it.day }

            val fresh = ArrayList<DayUsage>()
            var day = today.minusDays(1)
            var queries = 0
            var gaps = 0
            while (!day.isBefore(oldest) && queries < BACKFILL_MAX_QUERIES) {
                if (known.contains(day.toEpochDay())) {
                    gaps = 0
                } else {
                    queries++
                    val row = queryDay(context, day, resetHour, resetMinute, dayEnd(day, resetHour, resetMinute))
                    if (row != null) {
                        fresh.add(row)
                        // The same query that just gave us the day's totals can give
                        // us its per-app split, so old days keep an app list too.
                        AppUsageArchive.recordDay(context, day, resetHour, resetMinute)
                        gaps = 0
                    } else {
                        gaps++
                        if (gaps >= BACKFILL_GAP_LIMIT) break
                    }
                }
                day = day.minusDays(1)
            }
            db.upsertAll(fresh)
        } catch (e: Exception) {
            // A failed heal must never take the monitoring service down with it.
            Log.w("UsageArchive", "backfill failed", e)
        }
    }

    /**
     * Asks the OS for one usage day. Returns null when it holds no bucket for the
     * range at all, which is how "already pruned" is told apart from "no traffic".
     */
    private fun queryDay(
        context: Context,
        date: LocalDate,
        resetHour: Int,
        resetMinute: Int,
        endMillis: Long
    ): DayUsage? {
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return null
        val start = dayStart(date, resetHour, resetMinute)
        val end = minOf(endMillis, dayEnd(date, resetHour, resetMinute))
        if (end <= start) return null

        val cellular = split(manager, NetworkCapabilities.TRANSPORT_CELLULAR, start, end)
        val wifi = split(manager, NetworkCapabilities.TRANSPORT_WIFI, start, end)
        if (cellular == null && wifi == null) return null

        return DayUsage(
            day = date.toEpochDay(),
            cellularRx = cellular?.get(0) ?: 0L,
            cellularTx = cellular?.get(1) ?: 0L,
            wifiRx = wifi?.get(0) ?: 0L,
            wifiTx = wifi?.get(1) ?: 0L
        )
    }

    /** [received, sent] for one transport, or null when the OS has no bucket. */
    private fun split(
        manager: NetworkStatsManager,
        transportType: Int,
        startTime: Long,
        endTime: Long
    ): LongArray? {
        var rx = 0L
        var tx = 0L
        var sawBucket = false
        try {
            val stats = manager.querySummary(transportType, null, startTime, endTime)
            val bucket = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(bucket)
                rx += bucket.rxBytes
                tx += bucket.txBytes
                sawBucket = true
            }
            stats.close()
        } catch (_: Exception) {
            return null
        }
        return if (sawBucket) longArrayOf(rx, tx) else null
    }

    // --- reading -------------------------------------------------------------

    /** Archived days inside [from]..[to], oldest first. */
    fun rows(context: Context, from: LocalDate, to: LocalDate): List<DayUsage> =
        UsageHistoryDb.get(context).read(from.toEpochDay(), to.toEpochDay())

    /**
     * Archived [cellularRx, cellularTx, wifiRx, wifiTx] for a bucket window, or null
     * when the archive cannot answer it — a partial day at either end, a range
     * outside the archived span, or anything touching today, which stays live so the
     * current bar never lags a poll interval.
     */
    fun splitForWindow(
        context: Context,
        startMillis: Long,
        endMillis: Long,
        resetHour: Int,
        resetMinute: Int
    ): LongArray? {
        if (endMillis <= startMillis) return null

        val now = System.currentTimeMillis()
        val today = usageDayOf(now, resetHour, resetMinute)
        val first = usageDayOf(startMillis, resetHour, resetMinute)
        val last = usageDayOf(endMillis, resetHour, resetMinute)

        if (!last.isBefore(today)) return null
        if (startMillis > dayStart(first, resetHour, resetMinute)) return null
        if (endMillis < dayEnd(last, resetHour, resetMinute)) return null

        val bounds = UsageHistoryDb.get(context).bounds() ?: return null
        if (first.toEpochDay() < bounds.first || last.toEpochDay() > bounds.second) return null

        val rows = UsageHistoryDb.get(context).read(first.toEpochDay(), last.toEpochDay())
        if (rows.isEmpty()) return null

        // A day missing between two archived days had no traffic at all: the backfill
        // walks backwards, so any day it could not reach sits before the archive, not
        // inside it.
        var cellularRx = 0L
        var cellularTx = 0L
        var wifiRx = 0L
        var wifiTx = 0L
        for (row in rows) {
            cellularRx += row.cellularRx
            cellularTx += row.cellularTx
            wifiRx += row.wifiRx
            wifiTx += row.wifiTx
        }
        return longArrayOf(cellularRx, cellularTx, wifiRx, wifiTx)
    }
}
