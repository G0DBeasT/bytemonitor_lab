package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import com.godbeast.datamonitor.data.history.db.DayUsage
import com.godbeast.datamonitor.data.network.bytesInWindow
import com.godbeast.datamonitor.data.network.deviceSummary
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
    private const val META_TOTALS_BACKFILL_V2 = "totals_backfill_v2"
    private const val META_TOTALS_BACKFILL_V3 = "totals_backfill_v3"
    private const val RECENT_TOTAL_DAYS = 3L
    private const val CLOSED_WINDOW_CACHE_SIZE = 12

    /**
     * NetworkStatsManager is free to return buckets spanning any range. Daily
     * buckets (the shape most OEMs keep, roughly the last few months) carry
     * real day-level information; anything coarser is an all-time aggregate
     * that cannot be attributed to days without inventing numbers. Buckets
     * longer than this are skipped entirely.
     */
    const val MAX_BUCKET_SPAN_MS = 2L * 24L * 60L * 60L * 1000L

    /** Bucket uid the OS uses for its own device-wide totals. */
    const val UID_ALL_TOTALS = -1

    /** Anything before 2021-01-01 is physically impossible for this app. */
    fun minimumValidDay(): Long = LocalDate.of(2021, 1, 1).toEpochDay()

    /**
     * Walk the usage days a bucket overlaps and return (epochDay, fraction of
     * the bucket that belongs to that day). Attribution is proportional to the
     * time overlap, so bytes are never double counted, however the OS buckets
     * align with usage-day boundaries. Buckets spanning more than
     * [MAX_BUCKET_SPAN_MS] are skipped rather than smeared.
     */
    fun walkOverlap(
        bucketStart: Long,
        bucketEnd: Long,
        resetHour: Int,
        resetMinute: Int,
        todayEpochDay: Long
    ): List<Pair<Long, Double>> {
        val span = bucketEnd - bucketStart
        if (span <= 0 || span > MAX_BUCKET_SPAN_MS) return emptyList()
        val out = ArrayList<Pair<Long, Double>>(2)
        var day = usageDayOf(bucketStart, resetHour, resetMinute)
        val lastDay = usageDayOf(bucketEnd - 1, resetHour, resetMinute)
        while (!day.isAfter(lastDay)) {
            val epoch = day.toEpochDay()
            if (epoch >= todayEpochDay) break
            val d0 = dayStart(day, resetHour, resetMinute)
            val d1 = dayStart(day.plusDays(1), resetHour, resetMinute)
            val overlap = minOf(bucketEnd, d1) - maxOf(bucketStart, d0)
            if (overlap > 0) out.add(epoch to overlap.toDouble() / span.toDouble())
            day = day.plusDays(1)
        }
        return out
    }

    // Closed archive windows are immutable. A tiny FIFO cache keeps a live
    // month/year refresh from decoding the same historical BLOBs every few seconds.
    private var cacheGeneration = 0L
    private val closedSliceCache = LinkedHashMap<String, List<AppUsageSlice>>()

    private fun closedAppSlices(
        context: Context,
        startMillis: Long,
        endMillis: Long,
        resetHour: Int,
        resetMinute: Int
    ): List<AppUsageSlice>? {
        val key = "$startMillis:$endMillis:$resetHour:$resetMinute"
        val generation = synchronized(closedSliceCache) {
            closedSliceCache[key]?.let { return it }
            cacheGeneration
        }
        val slices = AppUsageArchive.appsForWindow(
            context, startMillis, endMillis, resetHour, resetMinute, Int.MAX_VALUE
        )
        if (slices != null) {
            synchronized(closedSliceCache) {
                if (generation != cacheGeneration) return slices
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
        synchronized(closedSliceCache) {
            cacheGeneration++
            closedSliceCache.clear()
        }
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
        val expectedStart = dayStart(first, resetHour, resetMinute)
        val expectedEnd = dayStart(last.plusDays(1), resetHour, resetMinute) - 1
        if (Math.abs(startMillis - expectedStart) > 1000L) return null
        if (endMillis < expectedEnd - 1000L) return null

        val db = UsageHistoryDb.get(context)
        val from = first.toEpochDay()
        val to = last.toEpochDay()
        if (from == to) return db.totals(from, to)
        val days = db.read(from, to)
        if (days.isEmpty()) return null
        val split = longArrayOf(
            days.sumOf { it.cellularRx }, days.sumOf { it.cellularTx },
            days.sumOf { it.wifiRx }, days.sumOf { it.wifiTx },
        )
        // A SUM over a sparse restored month silently skips days that have only
        // app history. Fill just those gaps, never a day with an explicit zero.
        if (days.size.toLong() < to - from + 1) {
            val missing = ArchiveWindowQuery.appsForWindow(
                context, startMillis, endMillis, resetHour, resetMinute, Int.MAX_VALUE, missingDeviceDaysOnly = true,
            )
            for (slice in missing.orEmpty()) {
                split[0] += slice.cellularRx
                split[1] += slice.cellularTx
                split[2] += slice.wifiRx
                split[3] += slice.wifiTx
            }
        }
        return DayUsage(from, split[0], split[1], split[2], split[3])
    }

    /** Closed days use the archive. Read today in a single Android summary, including
     * the open hour. A partial snapshot must never be added to the same live window.
     * The chart callback receives the same contributions as the app list. */
    fun appSlicesForWindow(
        context: Context,
        startMillis: Long,
        endMillis: Long,
        resetHour: Int,
        resetMinute: Int,
        onSlice: ((Long, Int, LongArray) -> Unit)? = null,
        liveCollector: (Long, Long) -> Map<Int, LongArray>
    ): List<AppUsageSlice> {
        if (endMillis <= startMillis) return emptyList()
        val now = System.currentTimeMillis()
        val liveStart = dayStart(usageDayOf(now, resetHour, resetMinute), resetHour, resetMinute)
        val acc = HashMap<Int, LongArray>()

        fun merge(uid: Int, values: LongArray) {
            val entry = acc.getOrPut(uid) { LongArray(4) }
            for (i in 0..3) entry[i] += values[i]
        }

        fun archived(start: Long, end: Long): Boolean {
            val slices = if (onSlice == null) {
                closedAppSlices(context, start, end, resetHour, resetMinute)
            } else {
                ArchiveWindowQuery.appsForWindow(context, start, end, resetHour, resetMinute, Int.MAX_VALUE, onSlice)
            } ?: return false
            slices.forEach { merge(it.uid, longArrayOf(it.cellularRx, it.cellularTx, it.wifiRx, it.wifiTx)) }
            return true
        }

        fun live(start: Long, end: Long): Boolean {
            val values = liveCollector(start, minOf(now, end + 1))
            for ((uid, split) in values) {
                merge(uid, split)
                onSlice?.invoke(start, uid, split)
            }
            return values.values.any { split -> split.any { it > 0L } }
        }

        if (startMillis < liveStart) {
            val end = minOf(endMillis, liveStart - 1)
            if (!archived(startMillis, end)) live(startMillis, end)
        }
        if (endMillis >= liveStart) {
            val start = maxOf(startMillis, liveStart)
            if (!live(start, endMillis)) {
                val closedEnd = minOf(endMillis, currentHourStart(resetHour, resetMinute, now) - 1)
                if (closedEnd > start) archived(start, closedEnd)
            }
        }

        return acc.entries
            .filter { (_, bytes) -> bytes.any { it > 0L } }
            .map { (uid, v) -> AppUsageSlice(uid, v[0], v[1], v[2], v[3]) }
            .sortedByDescending { it.total }
    }

    suspend fun backfillTotals(context: Context, resetHour: Int, resetMinute: Int): Boolean =
        syncDeviceTotals(context, resetHour, resetMinute, fullBackfill = true)

    /**
     * Query [from, to) for one transport and spread its buckets over usage days.
     * A UID_ALL bucket is the OS's own picture of the whole device, so when one
     * exists for the transport it is preferred over summing per-UID buckets
     * (which could double count or miss entire UIDs).
     */
    private fun collectTotals(
        context: Context,
        acc: MutableMap<Long, LongArray>,
        from: Long,
        to: Long,
        resetHour: Int,
        resetMinute: Int,
        todayEpochDay: Long
    ): Boolean {
        val manager = context.getSystemService(NetworkStatsManager::class.java)
            ?: return false
        var succeeded = true

        val transports = arrayOf(NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_WIFI)
        val fromEpoch = usageDayOf(from, resetHour, resetMinute).toEpochDay()
        val queryStart = maxOf(0L, from - MAX_BUCKET_SPAN_MS)

        for (slot in transports.indices) {
            val allDays = HashMap<Long, LongArray>()   // device-wide buckets
            val uidDays = HashMap<Long, LongArray>()   // per-UID buckets, summed
            var stats: NetworkStats? = null
            try {
                stats = manager.queryDetails(transports[slot], null, queryStart, to + MAX_BUCKET_SPAN_MS)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    if (bucket.tag != NetworkStats.Bucket.TAG_NONE) continue
                    val target = if (bucket.uid == UID_ALL_TOTALS) allDays else uidDays
                    walkOverlap(bucket.startTimeStamp, bucket.endTimeStamp, resetHour, resetMinute, todayEpochDay)
                        .forEach { (day, _) ->
                            if (day >= fromEpoch) {
                                val entry = target.getOrPut(day) { LongArray(2) }
                                val date = LocalDate.ofEpochDay(day)
                                val begin = dayStart(date, resetHour, resetMinute)
                                val end = dayStart(date.plusDays(1), resetHour, resetMinute)
                                entry[0] += bytesInWindow(bucket.rxBytes, bucket.startTimeStamp, bucket.endTimeStamp, begin, end)
                                entry[1] += bytesInWindow(bucket.txBytes, bucket.startTimeStamp, bucket.endTimeStamp, begin, end)
                            }
                        }
                }
            } catch (_: Exception) {
                succeeded = false
            } finally {
                try { stats?.close() } catch (_: Exception) {}
            }
            uidDays.putAll(allDays)
            uidDays.forEach { (day, v) ->
                val entry = acc.getOrPut(day) { LongArray(4) }
                entry[slot * 2] += v[0]
                entry[slot * 2 + 1] += v[1]
            }
        }
        return succeeded
    }

    /**
     * First run stores every closed day Android still exposes, permanently in the
     * local archive. The original backfill attributed whole buckets to the day a
     * bucket happened to start, so a single all-time aggregate bucket (the shape
     * Android returns for pre-retention history) was filed as a bogus 1970 row.
     * This pass re-does the backfill with overlap-accurate attribution: each
     * bucket only contributes to a usage day in proportion to the time they
     * share, and coarser-than-daily buckets are ignored instead of smeared.
     * Later runs only refresh the last few closed days so a reboot or a late OS
     * bucket cannot leave a totals hole; zero-traffic days get explicit zero rows.
     */
    suspend fun syncDeviceTotals(
        context: Context,
        resetHour: Int,
        resetMinute: Int,
        fullBackfill: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        if (!PermissionHelper.hasUsageAccess(context)) return@withContext true
        val db = UsageHistoryDb.get(context)
        val now = System.currentTimeMillis()
        val today = usageDayOf(now, resetHour, resetMinute)
        val todayEpoch = today.toEpochDay()
        var succeeded = true

        if (fullBackfill && (db.meta(META_TOTALS_BACKFILL_V3) != 1L || db.bounds() == null)) {
            val acc = HashMap<Long, LongArray>()
            val from = dayStart(today.minusDays(150), resetHour, resetMinute)
            if (collectTotals(context, acc, from, now, resetHour, resetMinute, todayEpoch)) {
                if (acc.isNotEmpty()) {
                    db.mergeCapturedTotals(acc.entries.map { (day, v) -> DayUsage(day, v[0], v[1], v[2], v[3]) })
                }
                db.setMeta(META_TOTALS_BACKFILL_V3, 1L)
                db.setMeta(META_TOTALS_BACKFILL_V2, 1L)
                db.setMeta(META_TOTALS_BACKFILL, 1L)
            } else {
                succeeded = false
            }
        }

        // A device summary clips at the actual local boundaries and is independent
        // of per-UID attribution (notably tethering and removed applications).
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return@withContext false
        val recent = ArrayList<DayUsage>()
        for (back in 1L..RECENT_TOTAL_DAYS) {
            val day = today.minusDays(back)
            val start = dayStart(day, resetHour, resetMinute)
            val end = dayStart(day.plusDays(1), resetHour, resetMinute)
            val cell = manager.deviceSummary(NetworkCapabilities.TRANSPORT_CELLULAR, start, end)
            val wifi = manager.deviceSummary(NetworkCapabilities.TRANSPORT_WIFI, start, end)
            if (cell == null || wifi == null) {
                succeeded = false
                continue
            }
            recent += DayUsage(day.toEpochDay(), cell[0], cell[1], wifi[0], wifi[1])
        }
        db.mergeCapturedTotals(recent)
        invalidateClosedWindows()
        succeeded
    }
}
