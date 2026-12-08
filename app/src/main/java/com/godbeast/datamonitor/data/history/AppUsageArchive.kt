package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import android.util.Log
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppHourRow
import com.godbeast.datamonitor.data.history.db.AppIdentity
import com.godbeast.datamonitor.data.history.db.AppMonthRow
import com.godbeast.datamonitor.data.history.db.AppWeekRow
import com.godbeast.datamonitor.data.history.db.AppYearRow
import com.godbeast.datamonitor.utils.PermissionHelper
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/** One app's share of a window, ready for the app list under the chart. */
data class AppUsageSlice(
    val uid: Int,
    val cellularRx: Long,
    val cellularTx: Long,
    val wifiRx: Long,
    val wifiTx: Long
) {
    val cellular: Long get() = cellularRx + cellularTx
    val wifi: Long get() = wifiRx + wifiTx
    val total: Long get() = cellular + wifi
}

/**
 * Packs one app's whole day into a single BLOB: a stream of
 * `hour, cellularRx, cellularTx, wifiRx, wifiTx` with the four counters written as
 * variable-length integers. An hour that moved no data costs zero bytes.
 */
internal object HourBlob {

    /** hour → [cellularRx, cellularTx, wifiRx, wifiTx] */
    fun decode(blob: ByteArray): MutableMap<Int, LongArray> {
        val out = HashMap<Int, LongArray>()
        val pos = intArrayOf(0)
        while (pos[0] < blob.size) {
            val hour = blob[pos[0]++].toInt() and 0xFF
            if (hour > 23) break
            out[hour] = longArrayOf(
                readVarint(blob, pos),
                readVarint(blob, pos),
                readVarint(blob, pos),
                readVarint(blob, pos)
            )
        }
        return out
    }

    fun encode(hours: Map<Int, LongArray>): ByteArray {
        val out = ByteArrayOutputStream(hours.size * 14)
        hours.keys.sorted().forEach { hour ->
            val v = hours.getValue(hour)
            out.write(hour)
            writeVarint(out, v.getOrElse(0) { 0 })
            writeVarint(out, v.getOrElse(1) { 0 })
            writeVarint(out, v.getOrElse(2) { 0 })
            writeVarint(out, v.getOrElse(3) { 0 })
        }
        return out.toByteArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = if (value < 0) 0 else value
        while (v >= 0x80) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    private fun readVarint(blob: ByteArray, pos: IntArray): Long {
        var result = 0L
        var shift = 0
        while (pos[0] < blob.size) {
            val b = blob[pos[0]++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) break
            shift += 7
        }
        return result
    }
}

/**
 * Records per-app usage hour by hour and answers the app list for a tapped bar.
 * Tiers:
 *  - Device totals forever (daily_usage)
 *  - Packed hourly rows for [HOURLY_RETENTION_YEARS] (tier_hour)
 *  - Daily rows for up to 5 years (tier_day)
 *  - Weekly, monthly, and yearly aggregates beyond 5 years (tier_week, tier_month, tier_year)
 */
object AppUsageArchive {

    private const val HOUR_MS = 60L * 60L * 1000L
    private const val HOUR_FLUSH_GRACE_MS = 2L * HOUR_MS
    private const val MAX_HOURLY_BUCKET_SPAN_MS = 6L * HOUR_MS
    private const val UID_ALL = -1
    private const val FULL_DAY_MASK = 0xFFFFFFL

    /** Covers OEM background throttling and extended offline gaps for un-covered hours. */
    const val CATCH_UP_HOURS = 720
    const val FORCE_CATCH_UP_HOURS = 48
    const val HOURLY_RETENTION_YEARS = 5L

    private const val TICK_CHECK_INTERVAL_MS = 15_000L
    const val META_APP_DAY_BACKFILL = "app_day_backfill_done"
    const val META_APP_DAY_BACKFILL_V2 = "app_day_backfill_v2"
    const val META_APP_DAY_BACKFILL_V3 = "app_day_backfill_v3"
    const val META_APP_HOUR_BACKFILL_V4 = "app_hour_backfill_v4"
    const val META_LAST_ROLLUP_DAY = "last_rollup_day"

    private val recorderMutex = Mutex()
    private val identityCache = HashMap<Int, AppIdentity?>()

    @Volatile private var lastTickCheck = 0L
    @Volatile private var caughtUp = false

    // --- recording -----------------------------------------------------------

    /** Cheap periodic hook: captures closed hours via single-pass day queries. */
    suspend fun onTick(context: Context, resetHour: Int, resetMinute: Int): Boolean {
        val synced = recorderMutex.withLock {
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                if (now - lastTickCheck < TICK_CHECK_INTERVAL_MS) return@withContext true
                lastTickCheck = now
                if (!PermissionHelper.hasUsageAccess(context)) return@withContext true

                val recorded = captureSlotsForRange(
                    context = context,
                    resetHour = resetHour,
                    resetMinute = resetMinute,
                    lookbackHours = CATCH_UP_HOURS,
                    force = false,
                    now = now,
                )
                val totals = UsageArchive.syncDeviceTotals(context, resetHour, resetMinute)
                if (recorded && totals) {
                    UsageHistoryDb.get(context).setMeta(
                        UsageHistoryDb.META_LAST_DB_SYNC_MS,
                        System.currentTimeMillis(),
                    )
                }
                rollupInternal(context, force = false)
                recorded && totals
            }
        }
        // Runs on every hourly tick: writes only if >= 6h old or if the previous backup failed.
        if (PermissionHelper.hasUsageAccess(context)) {
            ArchiveBackup.syncAutoBackup(context, force = false)
        }
        return synced
    }

    /**
     * Re-records missing closed hours from the last [CATCH_UP_HOURS] (30 days). A forced boot
     * pass refreshes the last [FORCE_CATCH_UP_HOURS] slots in case Android corrected a late bucket.
     */
    suspend fun catchUp(context: Context, force: Boolean = false): Boolean {
        val repository = UserPreferencesRepository(context)
        val resetHour = repository.resetTimeHour.first()
        val resetMinute = repository.resetTimeMinute.first()
        return catchUp(context, resetHour, resetMinute, force)
    }

    suspend fun catchUp(
        context: Context,
        resetHour: Int,
        resetMinute: Int,
        force: Boolean = false
    ): Boolean = recorderMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!force && caughtUp) return@withContext true
            if (!PermissionHelper.hasUsageAccess(context)) return@withContext true

            val now = System.currentTimeMillis()
            val lookback = if (force) FORCE_CATCH_UP_HOURS else CATCH_UP_HOURS
            val succeeded = captureSlotsForRange(
                context = context,
                resetHour = resetHour,
                resetMinute = resetMinute,
                lookbackHours = lookback,
                force = force,
                now = now,
            )
            val totalsOk = UsageArchive.syncDeviceTotals(context, resetHour, resetMinute)
            if (succeeded && totalsOk) {
                caughtUp = true
                UsageHistoryDb.get(context).setMeta(
                    UsageHistoryDb.META_LAST_DB_SYNC_MS,
                    System.currentTimeMillis(),
                )
                if (force) UsageArchive.invalidateClosedWindows()
            }
            succeeded && totalsOk
        }
    }

    /**
     * Groups un-covered closed hour slots by usage day and captures each needing day
     * with a single 2-Binder-call `queryDetails` pass instead of 1h `querySummary` calls.
     */
    private suspend fun captureSlotsForRange(
        context: Context,
        resetHour: Int,
        resetMinute: Int,
        lookbackHours: Int,
        force: Boolean,
        now: Long,
    ): Boolean {
        val db = UsageHistoryDb.get(context)
        var slot = hourSlot(now, resetHour, resetMinute)
        val slotsByDay = LinkedHashMap<LocalDate, MutableList<Int>>()
        repeat(lookbackHours) {
            slot = previousSlot(slot, resetHour, resetMinute)
            val (day, hour) = slot
            val slotEndExclusive = UsageArchive.hourStart(day, hour + 1, resetHour, resetMinute)
            if (slotEndExclusive <= now) {
                val epochDay = day.toEpochDay()
                if (force || !db.hasHour(epochDay, hour)) {
                    slotsByDay.getOrPut(day) { ArrayList(24) }.add(hour)
                }
            }
        }
        if (slotsByDay.isEmpty()) return true

        var succeeded = true
        for ((day, hoursToRecord) in slotsByDay) {
            if (!recordHoursForDay(context, db, day, hoursToRecord, resetHour, resetMinute, now)) {
                succeeded = false
            }
            yield()
        }
        return succeeded
    }

    private fun recordHoursForDay(
        context: Context,
        db: UsageHistoryDb,
        day: LocalDate,
        hoursToRecord: List<Int>,
        resetHour: Int,
        resetMinute: Int,
        now: Long,
    ): Boolean {
        val (ok, dayHourlyMap) = collectPerUidHourlyForDay(context, day, resetHour, resetMinute, now)
        if (!ok) return false

        val epochDay = day.toEpochDay()
        val existing = db.readAppHours(epochDay).associateBy { it.uid }
        val allUids = existing.keys + dayHourlyMap.keys
        val rows = ArrayList<AppHourRow>(allUids.size)
        val targetHours = hoursToRecord.toSet()

        allUids.forEach { uid ->
            val hours = existing[uid]?.let { HourBlob.decode(it.hours) } ?: HashMap()
            val newForUid = dayHourlyMap[uid]
            for (h in targetHours) {
                val split = newForUid?.get(h)
                if (split != null && (split[0] > 0L || split[1] > 0L || split[2] > 0L || split[3] > 0L)) {
                    hours[h] = split
                    rememberUid(context, db, uid)
                } else {
                    hours.remove(h)
                }
            }
            rows.add(AppHourRow(uid, if (hours.isEmpty()) ByteArray(0) else HourBlob.encode(hours)))
        }

        // Only mark an hour covered once the 2-hour OS flush grace window has elapsed,
        // preventing premature lock-in while Android's 2-hour bucket is still flushing.
        var maskToAdd = 0L
        for (h in targetHours) {
            val slotEndExclusive = UsageArchive.hourStart(day, h + 1, resetHour, resetMinute)
            if ((now - slotEndExclusive) >= HOUR_FLUSH_GRACE_MS) {
                maskToAdd = maskToAdd or (1L shl h)
            }
        }

        db.recordDayHours(epochDay, rows, maskToAdd)
        return true
    }

    /**
     * Single-pass per-UID hourly extraction for [day] using `queryDetails` (2 Binder calls total).
     * Pro-rates 1h/2h OS buckets across the 24 hour slots and skips coarse aggregates `> 6h`.
     */
    private fun collectPerUidHourlyForDay(
        context: Context,
        day: LocalDate,
        resetHour: Int,
        resetMinute: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): Pair<Boolean, Map<Int, MutableMap<Int, LongArray>>> {
        val manager = context.getSystemService(NetworkStatsManager::class.java)
            ?: return false to emptyMap()

        val d0 = UsageArchive.dayStart(day, resetHour, resetMinute)
        val d1 = minOf(UsageArchive.dayStart(day.plusDays(1), resetHour, resetMinute), nowMillis)
        if (d1 <= d0) return true to emptyMap()

        val hourStarts = LongArray(25) { h -> UsageArchive.hourStart(day, h, resetHour, resetMinute) }
        val perUidHours = HashMap<Int, MutableMap<Int, LongArray>>()
        val transports = arrayOf(
            NetworkCapabilities.TRANSPORT_CELLULAR to 0,
            NetworkCapabilities.TRANSPORT_WIFI to 1,
        )
        var succeeded = true

        for ((transport, slot) in transports) {
            var stats: NetworkStats? = null
            try {
                // Pad query bounds by 2h so buckets starting slightly before/after day boundaries aren't skipped.
                val qStart = maxOf(0L, d0 - 2L * HOUR_MS)
                val qEnd = minOf(nowMillis, d1 + 2L * HOUR_MS)
                stats = manager.queryDetails(transport, null, qStart, qEnd)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    if (bucket.uid == UID_ALL) continue
                    val bStart = bucket.startTimeStamp
                    val bEnd = bucket.endTimeStamp
                    val span = bEnd - bStart
                    if (span <= 0L || span > MAX_HOURLY_BUCKET_SPAN_MS) continue
                    if (bucket.rxBytes <= 0L && bucket.txBytes <= 0L) continue
                    if (bEnd <= d0 || bStart >= d1) continue

                    for (h in 0..23) {
                        val hStart = hourStarts[h]
                        val hEnd = minOf(hourStarts[h + 1], nowMillis)
                        if (hEnd <= hStart) continue
                        val overlap = minOf(bEnd, hEnd) - maxOf(bStart, hStart)
                        if (overlap > 0L) {
                            val fraction = overlap.toDouble() / span.toDouble()
                            val uidMap = perUidHours.getOrPut(bucket.uid) { HashMap() }
                            val counters = uidMap.getOrPut(h) { LongArray(4) }
                            counters[slot * 2] += (bucket.rxBytes * fraction).toLong()
                            counters[slot * 2 + 1] += (bucket.txBytes * fraction).toLong()
                        }
                    }
                }
            } catch (_: Exception) {
                succeeded = false
            } finally {
                try { stats?.close() } catch (_: Exception) {}
            }
        }
        return succeeded to perUidHours
    }

    /** Day-granular per-app record for a closed day whose hours were never captured. */
    fun recordDay(context: Context, day: LocalDate, resetHour: Int, resetMinute: Int) {
        try {
            val now = System.currentTimeMillis()
            val today = UsageArchive.usageDayOf(now, resetHour, resetMinute)
            if (!day.isBefore(today)) return
            val start = UsageArchive.dayStart(day, resetHour, resetMinute)
            val end = UsageArchive.dayStart(day.plusDays(1), resetHour, resetMinute)
            if (end <= start) return

            val perUid = collectPerUid(context, start, end) ?: return
            val db = UsageHistoryDb.get(context)
            val epochDay = day.toEpochDay()
            db.upsertAppDays(perUid.map { (uid, v) -> AppDayRow(epochDay, uid, v[0], v[1], v[2], v[3]) })
            foldDaysIntoTiers(db, listOf(epochDay))
            perUid.keys.forEach { rememberUid(context, db, it) }
        } catch (e: Exception) {
            Log.w("AppUsageArchive", "recordDay failed", e)
        }
    }

    // --- retention horizon probe ---------------------------------------------

    /**
     * Gap-immune backward 7-day chunk scan up to [maxDaysBack] (180 days) to discover
     * the oldest non-empty OS bucket, ignoring coarse aggregates `> MAX_BUCKET_SPAN_MS`.
     */
    fun probeRetentionHorizon(
        context: Context,
        resetHour: Int = 0,
        resetMinute: Int = 0,
        maxDaysBack: Int = 180,
        customQuerier: ((Long, Long) -> Boolean)? = null
    ): LocalDate {
        val manager = context.getSystemService(NetworkStatsManager::class.java)
        val now = System.currentTimeMillis()
        val today = UsageArchive.usageDayOf(now, resetHour, resetMinute)

        fun hasDataInDayRange(startDay: LocalDate, endDayInclusive: LocalDate): Boolean {
            val d0 = UsageArchive.dayStart(startDay, resetHour, resetMinute)
            val d1 = minOf(UsageArchive.dayStart(endDayInclusive.plusDays(1), resetHour, resetMinute), now)
            if (d1 <= d0) return false
            if (customQuerier != null) {
                return customQuerier(d0, d1)
            }
            if (manager == null) return false
            val transports = intArrayOf(
                NetworkCapabilities.TRANSPORT_CELLULAR,
                NetworkCapabilities.TRANSPORT_WIFI
            )
            for (transport in transports) {
                var stats: NetworkStats? = null
                try {
                    stats = manager.queryDetails(transport, null, d0, d1)
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        val span = bucket.endTimeStamp - bucket.startTimeStamp
                        if (span <= 0L || span > UsageArchive.MAX_BUCKET_SPAN_MS) continue
                        if (bucket.rxBytes > 0 || bucket.txBytes > 0) return true
                    }
                } catch (_: Exception) {
                } finally {
                    try { stats?.close() } catch (_: Exception) {}
                }
            }
            return false
        }

        val horizon = discoverOldestDayInChunks(
            today = today,
            maxDaysBack = maxDaysBack,
            hasDataInRange = ::hasDataInDayRange,
        )

        try {
            val db = UsageHistoryDb.get(context)
            val effectiveHorizon = resolveEffectiveHorizon(
                existingHorizon = db.meta("horizon_day"),
                dbOldestDay = db.earliestUsageDay(),
                discoveredHorizon = horizon.toEpochDay(),
            )
            db.setMeta("horizon_day", effectiveHorizon)
            db.updateArchiveMeta(horizonDay = effectiveHorizon)
        } catch (_: Exception) {}

        return horizon
    }

    /**
     * Scans backwards in 7-day chunks so multi-week empty gaps never hide earlier OS data,
     * then narrows the oldest non-empty chunk day-by-day.
     */
    internal fun discoverOldestDayInChunks(
        today: LocalDate,
        maxDaysBack: Int = 180,
        hasDataInRange: (startDay: LocalDate, endDayInclusive: LocalDate) -> Boolean,
    ): LocalDate {
        val minDay = today.minusDays(maxDaysBack.toLong())
        var oldestChunkStart: LocalDate? = null
        var chunkEnd = today.minusDays(1)
        while (!chunkEnd.isBefore(minDay)) {
            val chunkStart = maxOf(minDay, chunkEnd.minusDays(6L))
            if (hasDataInRange(chunkStart, chunkEnd)) {
                oldestChunkStart = chunkStart
            }
            chunkEnd = chunkStart.minusDays(1L)
        }
        val chunk = oldestChunkStart ?: return today.minusDays(1)
        var day = chunk
        val chunkLimit = minOf(chunk.plusDays(6L), today.minusDays(1))
        while (!day.isAfter(chunkLimit)) {
            if (hasDataInRange(day, day)) {
                return day
            }
            day = day.plusDays(1)
        }
        return today.minusDays(1)
    }

    internal fun resolveEffectiveHorizon(
        existingHorizon: Long?,
        dbOldestDay: Long?,
        discoveredHorizon: Long,
    ): Long = listOfNotNull(existingHorizon, dbOldestDay, discoveredHorizon).min()

    // --- backfill ------------------------------------------------------------

    /**
     * Resilient chunked backfill: queries one day at a time, newest first, from
     * yesterday back to the discovered retention horizon (without aborting on blank gaps).
     */
    suspend fun backfillAppDays(context: Context): Boolean = recorderMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!PermissionHelper.hasUsageAccess(context)) return@withContext true
            val db = UsageHistoryDb.get(context)
            if (db.meta(META_APP_DAY_BACKFILL_V3) == 1L && db.bounds() != null) return@withContext true

            val repository = UserPreferencesRepository(context)
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            val now = System.currentTimeMillis()
            val today = UsageArchive.usageDayOf(now, resetHour, resetMinute)
            val todayEpoch = today.toEpochDay()
            val manager = context.getSystemService(NetworkStatsManager::class.java)
                ?: return@withContext false

            // One-time repair drops bogus pre-2021 rows before re-backfilling
            db.deleteAppDaysBefore(UsageArchive.minimumValidDay())

            val horizon = probeRetentionHorizon(context, resetHour, resetMinute, maxDaysBack = 180)
            val horizonEpoch = horizon.toEpochDay()

            val transports = arrayOf(
                NetworkCapabilities.TRANSPORT_CELLULAR to 0,
                NetworkCapabilities.TRANSPORT_WIFI to 1
            )
            val seenUids = HashSet<Int>()
            val backfilledDays = ArrayList<Long>()
            var succeeded = true

            var currentDay = today.minusDays(1)
            while (!currentDay.isBefore(horizon)) {
                val epochDay = currentDay.toEpochDay()
                if (db.hasAppDaysFor(epochDay)) {
                    currentDay = currentDay.minusDays(1)
                    continue
                }

                val d0 = UsageArchive.dayStart(currentDay, resetHour, resetMinute)
                val d1 = minOf(UsageArchive.dayStart(currentDay.plusDays(1), resetHour, resetMinute), now)

                val dayPerUid = HashMap<Int, LongArray>()
                var dayHasData = false
                var daySucceeded = true

                for ((transport, slot) in transports) {
                    var stats: NetworkStats? = null
                    try {
                        stats = manager.queryDetails(transport, null, d0, d1)
                        val bucket = NetworkStats.Bucket()
                        while (stats.hasNextBucket()) {
                            stats.getNextBucket(bucket)
                            if (bucket.uid == UID_ALL) continue
                            if (bucket.endTimeStamp - bucket.startTimeStamp <= 0L) continue
                            UsageArchive.walkOverlap(
                                bucket.startTimeStamp, bucket.endTimeStamp, resetHour, resetMinute, todayEpoch
                            ).forEach { (d, fraction) ->
                                if (d == epochDay) {
                                    val entry = dayPerUid.getOrPut(bucket.uid) { LongArray(4) }
                                    val rx = (bucket.rxBytes * fraction).toLong()
                                    val tx = (bucket.txBytes * fraction).toLong()
                                    entry[slot * 2] += rx
                                    entry[slot * 2 + 1] += tx
                                    if (rx > 0 || tx > 0) dayHasData = true
                                }
                            }
                        }
                    } catch (_: Exception) {
                        daySucceeded = false
                        succeeded = false
                    } finally {
                        try { stats?.close() } catch (_: Exception) {}
                    }
                }

                if (daySucceeded && dayHasData && dayPerUid.isNotEmpty()) {
                    val dayRows = dayPerUid.map { (uid, v) ->
                        AppDayRow(epochDay, uid, v[0], v[1], v[2], v[3])
                    }
                    db.upsertAppDays(dayRows)
                    seenUids.addAll(dayPerUid.keys)
                    backfilledDays.add(epochDay)
                    foldDaysIntoTiers(db, listOf(epochDay))
                }

                yield()
                currentDay = currentDay.minusDays(1)
            }

            if (backfilledDays.isNotEmpty()) {
                foldDaysIntoTiers(db, backfilledDays)
                val earliest = db.earliestUsageDay() ?: backfilledDays.minOrNull() ?: horizonEpoch
                db.updateArchiveMeta(firstDay = earliest)
            }

            seenUids.forEach { rememberUid(context, db, it) }
            if (succeeded) {
                db.setMeta(META_APP_DAY_BACKFILL_V3, 1L)
                db.setMeta(META_APP_DAY_BACKFILL_V2, 1L)
                db.setMeta(META_APP_DAY_BACKFILL, 1L)
            }
            db.checkpoint()
            succeeded
        }
    }

    /**
     * One-time (or forced) hourly rescue backfill: scans back to [probeRetentionHorizon] (180 days)
     * and extracts sub-6h hourly buckets via single-pass `queryDetails` for any day missing hours
     * or poisoned with 0 B in `tier_hour` while `daily_usage`/`tier_day` recorded traffic.
     */
    suspend fun backfillAppHours(context: Context, force: Boolean = false): Boolean = recorderMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!PermissionHelper.hasUsageAccess(context)) return@withContext true
            val db = UsageHistoryDb.get(context)
            if (!force && db.meta(META_APP_HOUR_BACKFILL_V4) == 1L) return@withContext true

            val repository = UserPreferencesRepository(context)
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            val now = System.currentTimeMillis()
            val today = UsageArchive.usageDayOf(now, resetHour, resetMinute)
            val horizon = probeRetentionHorizon(context, resetHour, resetMinute, maxDaysBack = 180)

            val rescuedDays = ArrayList<Long>()
            var succeeded = true
            var currentDay = today.minusDays(1)
            while (!currentDay.isBefore(horizon)) {
                val epochDay = currentDay.toEpochDay()
                val mask = db.hourMask(epochDay)
                val isPoisonedZeroDay = db.dayHourlyTotalBytes(epochDay) == 0L &&
                    (db.hasAppDaysFor(epochDay) || db.hasTotalsFor(epochDay))
                val needsRescue = force || mask != FULL_DAY_MASK || isPoisonedZeroDay

                if (needsRescue) {
                    val (dayOk, perUidHours) = collectPerUidHourlyForDay(
                        context = context,
                        day = currentDay,
                        resetHour = resetHour,
                        resetMinute = resetMinute,
                        nowMillis = now,
                    )
                    if (!dayOk) {
                        succeeded = false
                    } else if (perUidHours.isNotEmpty()) {
                        val existing = db.readAppHours(epochDay).associateBy { it.uid }
                        val allUids = existing.keys + perUidHours.keys
                        val rows = ArrayList<AppHourRow>(allUids.size)

                        allUids.forEach { uid ->
                            val mergedHours = existing[uid]?.let { HourBlob.decode(it.hours) } ?: HashMap()
                            perUidHours[uid]?.forEach { (h, v) ->
                                if (v[0] > 0L || v[1] > 0L || v[2] > 0L || v[3] > 0L) {
                                    val cur = mergedHours[h]
                                    if (cur == null || (cur[0] + cur[1] + cur[2] + cur[3]) == 0L) {
                                        mergedHours[h] = v
                                    }
                                }
                            }
                            if (mergedHours.isNotEmpty()) {
                                rows.add(AppHourRow(uid, HourBlob.encode(mergedHours)))
                                rememberUid(context, db, uid)
                            }
                        }

                        if (rows.isNotEmpty()) {
                            db.recordDayHours(epochDay, rows, FULL_DAY_MASK)
                            if (!db.hasAppDaysFor(epochDay)) {
                                val dayRows = rows.mapNotNull { r ->
                                    var cRx = 0L; var cTx = 0L; var wRx = 0L; var wTx = 0L
                                    HourBlob.decode(r.hours).values.forEach { v ->
                                        cRx += v[0]; cTx += v[1]; wRx += v[2]; wTx += v[3]
                                    }
                                    if (cRx + cTx + wRx + wTx > 0L) AppDayRow(epochDay, r.uid, cRx, cTx, wRx, wTx) else null
                                }
                                if (dayRows.isNotEmpty()) {
                                    db.upsertAppDays(dayRows)
                                }
                            }
                            rescuedDays.add(epochDay)
                        }
                    }
                }

                yield()
                currentDay = currentDay.minusDays(1)
            }

            if (rescuedDays.isNotEmpty()) {
                foldDaysIntoTiers(db, rescuedDays)
                UsageArchive.invalidateClosedWindows()
            }
            if (succeeded) {
                db.setMeta(META_APP_HOUR_BACKFILL_V4, 1L)
                db.setMeta(UsageHistoryDb.META_LAST_DB_SYNC_MS, System.currentTimeMillis())
            }
            db.checkpoint()
            succeeded
        }
    }

    /** Folds a set of days into weekly, monthly, and yearly aggregates. */
    fun foldDaysIntoTiers(db: UsageHistoryDb, days: Collection<Long>) {
        if (days.isEmpty()) return
        val minDay = days.minOrNull() ?: return
        val maxDay = days.maxOrNull() ?: return
        val rows = db.readAppDays(minDay, maxDay).filter { it.day in days }
        if (rows.isEmpty()) return

        // Fold into tier_week
        val byWeek = rows.groupBy { row ->
            val date = LocalDate.ofEpochDay(row.day)
            date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay() to row.uid
        }
        val weekRows = byWeek.map { (key, list) ->
            AppWeekRow(
                weekStart = key.first,
                uid = key.second,
                cellularRx = list.sumOf { it.cellularRx },
                cellularTx = list.sumOf { it.cellularTx },
                wifiRx = list.sumOf { it.wifiRx },
                wifiTx = list.sumOf { it.wifiTx }
            )
        }
        db.upsertAppWeeks(weekRows)

        // Fold into tier_month
        val byMonth = rows.groupBy { row ->
            val date = LocalDate.ofEpochDay(row.day)
            (date.year * 12 + (date.monthValue - 1)).toLong() to row.uid
        }
        val monthRows = byMonth.map { (key, list) ->
            AppMonthRow(
                month = key.first,
                uid = key.second,
                cellularRx = list.sumOf { it.cellularRx },
                cellularTx = list.sumOf { it.cellularTx },
                wifiRx = list.sumOf { it.wifiRx },
                wifiTx = list.sumOf { it.wifiTx }
            )
        }
        db.upsertAppMonths(monthRows)

        // Fold into tier_year
        val byYear = rows.groupBy { row ->
            val date = LocalDate.ofEpochDay(row.day)
            date.year.toLong() to row.uid
        }
        val yearRows = byYear.map { (key, list) ->
            AppYearRow(
                year = key.first,
                uid = key.second,
                cellularRx = list.sumOf { it.cellularRx },
                cellularTx = list.sumOf { it.cellularTx },
                wifiRx = list.sumOf { it.wifiRx },
                wifiTx = list.sumOf { it.wifiTx }
            )
        }
        db.upsertAppYears(yearRows)
    }

    private fun rememberUid(context: Context, db: UsageHistoryDb, uid: Int) {
        try {
            val identity = identityCache.getOrPut(uid) {
                val packageName = context.packageManager.getNameForUid(uid) ?: return@getOrPut null
                val label = try {
                    val info = context.packageManager.getApplicationInfo(packageName, 0)
                    context.packageManager.getApplicationLabel(info).toString()
                } catch (_: Exception) {
                    null
                }
                AppIdentity(packageName, label)
            } ?: return
            db.rememberUid(uid, identity.packageName, identity.label, System.currentTimeMillis())
        } catch (_: Exception) {
        }
    }

    /** uid → [cellularRx, cellularTx, wifiRx, wifiTx], or null on a failed query. */
    private fun collectPerUid(context: Context, start: Long, end: Long): Map<Int, LongArray>? {
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return null
        val result = HashMap<Int, LongArray>()
        var succeeded = true

        fun collect(transportType: Int, slot: Int) {
            var stats: NetworkStats? = null
            try {
                stats = manager.querySummary(transportType, null, start, end)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    if (bucket.uid == UID_ALL) continue
                    val entry = result.getOrPut(bucket.uid) { LongArray(4) }
                    entry[slot * 2] += bucket.rxBytes
                    entry[slot * 2 + 1] += bucket.txBytes
                }
            } catch (_: Exception) {
                succeeded = false
            } finally {
                try { stats?.close() } catch (_: Exception) {}
            }
        }

        collect(NetworkCapabilities.TRANSPORT_CELLULAR, 0)
        collect(NetworkCapabilities.TRANSPORT_WIFI, 1)
        return if (succeeded) result else null
    }

    // --- rolling up (5-year retention pass) -----------------------------------

    /**
     * 5-year retention pass:
     * Drops hourly and daily rows older than 5 years, folding them transactionally
     * into weekly, monthly, and yearly aggregates kept permanently.
     */
    suspend fun rollup(context: Context, force: Boolean = false): Boolean = recorderMutex.withLock {
        rollupInternal(context, force)
    }

    private suspend fun rollupInternal(context: Context, force: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val db = UsageHistoryDb.get(context)
                val today = LocalDate.now().toEpochDay()
                if (!force && db.meta(META_LAST_ROLLUP_DAY) == today) return@withContext true
                val cutoff = LocalDate.now().minusYears(HOURLY_RETENTION_YEARS).toEpochDay()

                // 1. Fold any unrolled hourly rows < cutoff into tier_day, then delete them
                val hourlyDays = db.appHourDays(Long.MIN_VALUE, cutoff - 1)
                hourlyDays.forEach { day ->
                    val totals = HashMap<Int, LongArray>()
                    db.readAppHours(day).forEach { row ->
                        val acc = totals.getOrPut(row.uid) { LongArray(4) }
                        for (v in HourBlob.decode(row.hours).values) {
                            acc[0] += v[0]
                            acc[1] += v[1]
                            acc[2] += v[2]
                            acc[3] += v[3]
                        }
                    }
                    db.upsertAppDays(totals.map { (uid, v) -> AppDayRow(day, uid, v[0], v[1], v[2], v[3]) })
                }
                db.deleteAppHoursBefore(cutoff)

                // 2. Fold tier_day rows < cutoff into tier_week, tier_month, tier_year, then delete them
                val expiredDays = db.readAppDays(Long.MIN_VALUE, cutoff - 1)
                if (expiredDays.isNotEmpty()) {
                    val byWeek = expiredDays.groupBy { row ->
                        val date = LocalDate.ofEpochDay(row.day)
                        date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
                    }
                    byWeek.forEach { (weekStart, weekRows) ->
                        val weekDays = weekRows.map { it.day }.distinct()
                        foldDaysIntoTiers(db, weekDays)
                    }
                    db.deleteAppDaysBefore(cutoff)
                    Log.i("AppUsageArchive", "Rolled up and pruned days < $cutoff into weekly/monthly/yearly tiers")
                }

                db.checkpoint()
                db.setMeta(META_LAST_ROLLUP_DAY, today)
                db.updateArchiveMeta(lastRollup = today)
                UsageArchive.invalidateClosedWindows()
                true
            } catch (e: Exception) {
                Log.w("AppUsageArchive", "rollup failed", e)
                false
            }
        }

    // --- reading & multi-tier splicing ---------------------------------------

    /**
     * Per-app usage for a closed window.
     * Slices are spliced across tiers:
     *  - Hourly rows (tier_hour) where available (<5y)
     *  - Daily rows (tier_day) where available (<5y)
     *  - Weekly / monthly / yearly rows (>5y) where rolled up
     */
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
        val cutoffDay = LocalDate.now().minusYears(HOURLY_RETENTION_YEARS).toEpochDay()
        var anyDayArchived = false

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
                val weekRows = db.readAppWeeks(weekStart, weekStart)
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
                    val month = (day.year * 12 + (day.monthValue - 1)).toLong()
                    val monthRows = db.readAppMonths(month, month)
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
                val mask = db.hourMask(epochDay)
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
                    db.readAppHours(epochDay).forEach { row ->
                        val entry = acc.getOrPut(row.uid) { LongArray(4) }
                        for ((hour, v) in HourBlob.decode(row.hours)) {
                            if (hour !in hours) continue
                            entry[0] += v[0]
                            entry[1] += v[1]
                            entry[2] += v[2]
                            entry[3] += v[3]
                        }
                    }
                } else if (wholeDay && db.hasAppDaysFor(epochDay)) {
                    anyDayArchived = true
                    db.readAppDays(epochDay, epochDay).forEach { row ->
                        val entry = acc.getOrPut(row.uid) { LongArray(4) }
                        entry[0] += row.cellularRx
                        entry[1] += row.cellularTx
                        entry[2] += row.wifiRx
                        entry[3] += row.wifiTx
                    }
                } else if (wholeDay && db.hasTotalsFor(epochDay)) {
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
                        db.readAppHours(epochDay).forEach { row ->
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
                            collectPerUid(context, mStart, mEnd)?.forEach { (uid, v) ->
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

    // --- day boundaries ------------------------------------------------------

    private fun hourSlot(millis: Long, resetHour: Int, resetMinute: Int): Pair<LocalDate, Int> {
        val day = UsageArchive.usageDayOf(millis, resetHour, resetMinute)
        return day to UsageArchive.hourIndexOf(millis, day, resetHour, resetMinute)
    }

    private fun previousSlot(
        slot: Pair<LocalDate, Int>,
        resetHour: Int,
        resetMinute: Int
    ): Pair<LocalDate, Int> {
        val (day, hour) = slot
        return if (hour > 0) {
            day to hour - 1
        } else {
            val before = UsageArchive.dayStart(day, resetHour, resetMinute) - 1
            UsageArchive.usageDayOf(before, resetHour, resetMinute) to 23
        }
    }
}
