package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import com.godbeast.datamonitor.utils.PermissionHelper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Day-boundary math, device-total backfill, and archive-first window helpers.
 * This completes the existing three-tier archive; it does not introduce a new
 * storage design. Usage days start at the configured reset time (currently 00:00).
 */
object UsageArchive {

    private const val META_TOTALS_BACKFILL = "totals_backfill_done"
    private const val RECENT_TOTAL_DAYS = 3L
    private const val CLOSED_WINDOW_CACHE_SIZE = 12

    // Closed archive windows are immutable. A tiny FIFO cache keeps a live
    // month/year refresh from decoding the same historical BLOBs every few seconds.
    private val closedSliceCache = LinkedHashMap<String, List<AppUsageSlice>>()

    private fun closedAppSlices(
        context: Context,
        startMillis: Long,
        endMillis: Long,
        resetHour: Int,
        resetMinute: Int
    ): List<AppUsageSlice>? {
        val key = "$startMillis:$endMillis:$resetHour:$resetMinute"
        synchronized(closedSliceCache) {
            closedSliceCache[key]?.let { return it }
        }
        val slices = AppUsageArchive.appsForWindow(
            context, startMillis, endMillis, resetHour, resetMinute, Int.MAX_VALUE
        )
        if (slices != null) {
            synchronized(closedSliceCache) {
                closedSliceCache[key] = slices
                while (closedSliceCache.size > CLOSED_WINDOW_CACHE_SIZE) {
                    val oldest = closedSliceCache.keys.firstOrNull() ?: break
                    closedSliceCache.remove(oldest)
                }
            }
        }
        return slices
    }

    /** Called after a forced boot correction / retention rollup. */
    fun invalidateClosedWindows() {
        synchronized(closedSliceCache) { closedSliceCache.clear() }
    }

    /** Epoch millis of a usage day's start in the device's current zone. */
    fun dayStart(day: LocalDate, resetHour: Int, resetMinute: Int): Long {
        val hour = resetHour.coerceIn(0, 23)
        val minute = resetMinute.coerceIn(0, 59)
        return day.atTime(hour, minute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

    /** The usage day containing [millis], respecting the reset boundary. */
    fun usageDayOf(millis: Long, resetHour: Int, resetMinute: Int): LocalDate {
        val date = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
        return if (millis < dayStart(date, resetHour, resetMinute)) date.minusDays(1) else date
    }

    /** Start of usage-hour [hour]; hour 24 is the next day's boundary. */
    fun hourStart(day: LocalDate, hour: Int, resetHour: Int, resetMinute: Int): Long {
        val base = day.atTime(resetHour.coerceIn(0, 23), resetMinute.coerceIn(0, 59))
        return base.plusHours(hour.toLong())
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
    }

    fun hourIndexOf(millis: Long, day: LocalDate, resetHour: Int, resetMinute: Int): Int {
        for (hour in 0..23) {
            val start = hourStart(day, hour, resetHour, resetMinute)
            val end = hourStart(day, hour + 1, resetHour, resetMinute)
            if (millis >= start && millis < end) return hour
        }
        return if (millis < dayStart(day, resetHour, resetMinute)) 0 else 23
    }

    /** Start of the still-open hour. Only this tail may use live OS fallback. */
    fun currentHourStart(
        resetHour: Int,
        resetMinute: Int,
        now: Long = System.currentTimeMillis()
    ): Long {
        val day = usageDayOf(now, resetHour, resetMinute)
        return hourStart(day, hourIndexOf(now, day, resetHour, resetMinute), resetHour, resetMinute)
    }

    /**
     * Device totals for a closed, whole-day window. Returns null when the window
     * is live/misaligned or the archive has no totals; callers must not substitute
     * pruned OS history for an old missing window.
     */
    fun readClosedWindow(
        context: Context,
        startMillis: Long,
        endMillis: Long,
        resetHour: Int,
        resetMinute: Int
    ): DayUsage? {
        if (endMillis <= startMillis) return null
        val now = System.currentTimeMillis()
        val today = usageDayOf(now, resetHour, resetMinute)
        val todayStart = dayStart(today, resetHour, resetMinute)
        if (endMillis >= todayStart) return null

        val first = usageDayOf(startMillis, resetHour, resetMinute)
        val last = usageDayOf(endMillis, resetHour, resetMinute)
        if (startMillis != dayStart(first, resetHour, resetMinute)) return null
        if (endMillis < dayStart(last.plusDays(1), resetHour, resetMinute) - 1) return null

        val rows = UsageHistoryDb.get(context).read(first.toEpochDay(), last.toEpochDay())
        if (rows.isEmpty()) return null
        var cellRx = 0L
        var cellTx = 0L
        var wifiRx = 0L
        var wifiTx = 0L
        rows.forEach { row ->
            cellRx += row.cellularRx
            cellTx += row.cellularTx
            wifiRx += row.wifiRx
            wifiTx += row.wifiTx
        }
        return DayUsage(first.toEpochDay(), cellRx, cellTx, wifiRx, wifiTx)
    }

    /**
     * Archive-first per-app window read. Closed time comes only from the archive;
     * [liveCollector] is invoked only for the still-open current hour. A missing
     * historical capture stays empty rather than being replaced by a misleading
     * OS aggregate.
     */
    fun appSlicesForWindow(
        context: Context,
        startMillis: Long,
        endMillis: Long,
        resetHour: Int,
        resetMinute: Int,
        liveCollector: (Long, Long) -> Map<Int, LongArray>
    ): List<AppUsageSlice> {
        if (endMillis <= startMillis) return emptyList()
        val liveStart = currentHourStart(resetHour, resetMinute)
        val acc = HashMap<Int, LongArray>()

        fun merge(uid: Int, values: LongArray) {
            val entry = acc.getOrPut(uid) { LongArray(4) }
            for (i in 0..3) entry[i] += values.getOrElse(i) { 0L }
        }

        if (startMillis < liveStart) {
            val closedEnd = minOf(endMillis, liveStart - 1)
            if (closedEnd >= startMillis) {
                closedAppSlices(
                    context, startMillis, closedEnd, resetHour, resetMinute
                )?.forEach { slice ->
                    merge(slice.uid, longArrayOf(slice.cellularRx, slice.cellularTx, slice.wifiRx, slice.wifiTx))
                }
            }
        }

        if (endMillis >= liveStart) {
            val liveBegin = maxOf(startMillis, liveStart)
            if (endMillis >= liveBegin) {
                liveCollector(liveBegin, endMillis).forEach { (uid, values) -> merge(uid, values) }
            }
        }

        return acc.entries
            .map { (uid, v) -> AppUsageSlice(uid, v[0], v[1], v[2], v[3]) }
            .sortedByDescending { it.total }
    }

    suspend fun backfillTotals(context: Context, resetHour: Int, resetMinute: Int): Boolean =
        syncDeviceTotals(context, resetHour, resetMinute, fullBackfill = true)

    /**
     * First run backfills every closed day Android still exposes. Later runs only
     * refresh the last few closed days so a reboot/late OS bucket cannot leave a
     * totals hole. Zero-traffic recent days get explicit zero rows.
     */
    suspend fun syncDeviceTotals(
        context: Context,
        resetHour: Int,
        resetMinute: Int,
        fullBackfill: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        if (!PermissionHelper.hasUsageAccess(context)) return@withContext true
        val db = UsageHistoryDb.get(context)
        if (fullBackfill && db.meta(META_TOTALS_BACKFILL) == 1L) return@withContext true

        val now = System.currentTimeMillis()
        val today = usageDayOf(now, resetHour, resetMinute)
        val manager = context.getSystemService(NetworkStatsManager::class.java)
            ?: return@withContext false
        val acc = HashMap<Long, LongArray>()
        var succeeded = true

        fun collect(transport: Int, slot: Int, from: Long, to: Long, forcedDay: Long?) {
            var stats: NetworkStats? = null
            try {
                stats = manager.querySummary(transport, null, from, to)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    val epochDay = forcedDay ?: run {
                        val day = usageDayOf(bucket.startTimeStamp, resetHour, resetMinute)
                        if (!day.isBefore(today)) continue
                        day.toEpochDay()
                    }
                    val entry = acc.getOrPut(epochDay) { LongArray(4) }
                    entry[slot * 2] += bucket.rxBytes
                    entry[slot * 2 + 1] += bucket.txBytes
                }
            } catch (_: Exception) {
                succeeded = false
            } finally {
                try { stats?.close() } catch (_: Exception) {}
            }
        }

        if (fullBackfill) {
            // One broad pass per transport is the cheap first-run path; Android
            // decides how far back its own buckets still exist.
            collect(NetworkCapabilities.TRANSPORT_CELLULAR, 0, 0L, now, null)
            collect(NetworkCapabilities.TRANSPORT_WIFI, 1, 0L, now, null)
        } else {
            // Ongoing totals use exact local usage-day windows, so reset boundaries
            // stay aligned even when OS bucket timestamps use another zone.
            for (back in 1L..RECENT_TOTAL_DAYS) {
                val day = today.minusDays(back)
                val epochDay = day.toEpochDay()
                val from = dayStart(day, resetHour, resetMinute)
                val to = dayStart(day.plusDays(1), resetHour, resetMinute) - 1
                acc.getOrPut(epochDay) { LongArray(4) }
                collect(NetworkCapabilities.TRANSPORT_CELLULAR, 0, from, to, epochDay)
                collect(NetworkCapabilities.TRANSPORT_WIFI, 1, from, to, epochDay)
            }
        }
        if (!succeeded) return@withContext false
        if (acc.isNotEmpty()) {
            db.upsertAll(acc.entries.map { (day, v) -> DayUsage(day, v[0], v[1], v[2], v[3]) })
        }
        if (fullBackfill) db.setMeta(META_TOTALS_BACKFILL, 1L)
        true
    }
}
