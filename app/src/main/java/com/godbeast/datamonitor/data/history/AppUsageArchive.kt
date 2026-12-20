package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import android.util.Log
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppHourRow
import com.godbeast.datamonitor.data.history.db.inTransaction
import com.godbeast.datamonitor.data.network.HOURLY_BUCKET_LIMIT_MS
import com.godbeast.datamonitor.data.network.bytesInWindow
import com.godbeast.datamonitor.data.network.forEachSlot
import com.godbeast.datamonitor.utils.PermissionHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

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
        val endDay = slot.first.toEpochDay()
        val masks = if (force) emptyMap() else db.hourMasks(endDay - lookbackHours / 24 - 2, endDay)
        repeat(lookbackHours) {
            slot = previousSlot(slot, resetHour, resetMinute)
            val (day, hour) = slot
            val slotEndExclusive = UsageArchive.hourStart(day, hour + 1, resetHour, resetMinute)
            if (slotEndExclusive <= now) {
                val epochDay = day.toEpochDay()
                if (force || ((masks[epochDay] ?: 0L) and (1L shl hour)) == 0L) {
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
        val activeUids = ArrayList<Int>(dayHourlyMap.size)
        val targetHours = hoursToRecord.toSet()

        allUids.forEach { uid ->
            val hours = existing[uid]?.let { HourBlob.decode(it.hours) } ?: HashMap()
            val newForUid = dayHourlyMap[uid]
            var hasNewUsage = false
            for (h in targetHours) {
                val split = newForUid?.get(h)
                if (split != null && (split[0] > 0L || split[1] > 0L || split[2] > 0L || split[3] > 0L)) {
                    // A pruned UID or a missing transport in a later snapshot must
                    // not erase the original capture (including an imported hour).
                    val previous = hours.getOrPut(h) { LongArray(4) }
                    for (k in 0..3) previous[k] = maxOf(previous[k], split[k])
                    hasNewUsage = true
                }
            }
            if (hasNewUsage) {
                activeUids.add(uid)
                rows.add(AppHourRow(uid, HourBlob.encode(hours)))
            }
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

        ArchiveIdentityCache.rememberUids(context, db, activeUids)
        if (dayHourlyMap.isEmpty() && (existing.isNotEmpty() || db.hasAppDaysFor(epochDay))) {
            return true
        }
        db.recordDayHours(epochDay, rows, maskToAdd)
        if (rows.isNotEmpty() || maskToAdd != 0L) UsageArchive.invalidateClosedWindows()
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

        val hourStarts = List(24) { h -> UsageArchive.hourStart(day, h, resetHour, resetMinute) }
        val perUidHours = HashMap<Int, MutableMap<Int, LongArray>>()
        val transports = arrayOf(
            NetworkCapabilities.TRANSPORT_CELLULAR to 0,
            NetworkCapabilities.TRANSPORT_WIFI to 1,
        )
        var succeeded = true

        for ((transport, slot) in transports) {
            var stats: NetworkStats? = null
            try {
                // Android omits partial buckets. Include crossing buckets, then clip below.
                val qStart = maxOf(0L, d0 - HOURLY_BUCKET_LIMIT_MS)
                val qEnd = d1 + HOURLY_BUCKET_LIMIT_MS
                stats = manager.queryDetails(transport, null, qStart, qEnd)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    if (bucket.uid == UID_ALL) continue
                    bucket.forEachSlot(hourStarts, d0, d1) { hour, rx, tx ->
                        val slots = perUidHours.getOrPut(bucket.uid) { HashMap() }
                        val counters = slots.getOrPut(hour) { LongArray(4) }
                        counters[slot * 2] += rx
                        counters[slot * 2 + 1] += tx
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

            val perUid = collectPerUid(context, start, end, requireBoth = true) ?: return
            val db = UsageHistoryDb.get(context)
            val epochDay = day.toEpochDay()
            db.upsertAppDays(perUid.map { (uid, v) -> AppDayRow(epochDay, uid, v[0], v[1], v[2], v[3]) })
            foldDaysIntoTiers(db, listOf(epochDay))
            ArchiveIdentityCache.rememberUids(context, db, perUid.keys)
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
                    val pad = UsageArchive.MAX_BUCKET_SPAN_MS
                    stats = manager.queryDetails(transport, null, maxOf(0L, d0 - pad), d1 + pad)
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        val span = bucket.endTimeStamp - bucket.startTimeStamp
                        if (span <= 0L || span > UsageArchive.MAX_BUCKET_SPAN_MS) continue
                        if (bucket.endTimeStamp <= d0 || bucket.startTimeStamp >= d1) continue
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
            val manager = context.getSystemService(NetworkStatsManager::class.java)
                ?: return@withContext false

            val horizon = probeRetentionHorizon(context, resetHour, resetMinute, maxDaysBack = 180)
            val horizonEpoch = horizon.toEpochDay()

            val transports = arrayOf(
                NetworkCapabilities.TRANSPORT_CELLULAR to 0,
                NetworkCapabilities.TRANSPORT_WIFI to 1
            )
            val seenUids = HashSet<Int>()
            val backfilledDays = ArrayList<Long>()
            var succeeded = true

            val recorded = db.appDays(horizon.toEpochDay(), today.toEpochDay())
            var currentDay = today.minusDays(1)
            while (!currentDay.isBefore(horizon)) {
                val epochDay = currentDay.toEpochDay()
                if (epochDay in recorded) {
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
                        val pad = UsageArchive.MAX_BUCKET_SPAN_MS
                        stats = manager.queryDetails(transport, null, maxOf(0L, d0 - pad), d1 + pad)
                        val bucket = NetworkStats.Bucket()
                        while (stats.hasNextBucket()) {
                            stats.getNextBucket(bucket)
                            if (bucket.uid == UID_ALL || bucket.tag != NetworkStats.Bucket.TAG_NONE) continue
                            val start = bucket.startTimeStamp
                            val end = bucket.endTimeStamp
                            if (end - start !in 1..pad || end <= d0 || start >= d1) continue
                            val rx = bytesInWindow(bucket.rxBytes, start, end, d0, d1)
                            val tx = bytesInWindow(bucket.txBytes, start, end, d0, d1)
                            if (rx == 0L && tx == 0L) continue
                            val entry = dayPerUid.getOrPut(bucket.uid) { LongArray(4) }
                            entry[slot * 2] += rx
                            entry[slot * 2 + 1] += tx
                            dayHasData = true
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
                }

                yield()
                currentDay = currentDay.minusDays(1)
            }

            if (backfilledDays.isNotEmpty()) {
                foldDaysIntoTiers(db, backfilledDays)
                UsageArchive.invalidateClosedWindows()
                val earliest = db.earliestUsageDay() ?: backfilledDays.minOrNull() ?: horizonEpoch
                db.updateArchiveMeta(firstDay = earliest)
            }

            ArchiveIdentityCache.rememberUids(context, db, seenUids)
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

            val masks = db.hourMasks(horizon.toEpochDay(), today.toEpochDay())
            val totals = db.totalDays(horizon.toEpochDay(), today.toEpochDay())
            val rescuedDays = ArrayList<Long>()
            var succeeded = true
            val recorded = db.appDays(horizon.toEpochDay(), today.toEpochDay())
            var currentDay = today.minusDays(1)
            while (!currentDay.isBefore(horizon)) {
                val epochDay = currentDay.toEpochDay()
                val mask = masks[epochDay] ?: 0L
                val isPoisonedZeroDay = !force && mask == FULL_DAY_MASK &&
                    (epochDay in recorded || epochDay in totals) && db.dayHourlyTotalBytes(epochDay) == 0L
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
                            }
                        }

                        if (rows.isNotEmpty()) {
                            ArchiveIdentityCache.rememberUids(context, db, rows.map { it.uid })
                            var settled = 0L
                            for (hour in 0..23) {
                                val end = UsageArchive.hourStart(currentDay, hour + 1, resetHour, resetMinute)
                                if (now - end >= HOUR_FLUSH_GRACE_MS) settled = settled or (1L shl hour)
                            }
                            db.recordDayHours(epochDay, rows, settled)
                            if (epochDay !in recorded) {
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

    fun foldDaysIntoTiers(db: UsageHistoryDb, days: Collection<Long>) =
        ArchiveTierMerger.foldDaysIntoTiers(db, days)

    /** Persist only complete reads. Live views can still show a working transport
     * when a device lacks a working mobile or Wi-Fi stats service. */
    internal fun collectPerUid(
        context: Context,
        start: Long,
        end: Long,
        requireBoth: Boolean = false,
    ): Map<Int, LongArray>? {
        if (end <= start) return emptyMap()
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return null
        val result = HashMap<Int, LongArray>()
        fun collect(transportType: Int, slot: Int): Boolean {
            return try {
                manager.querySummary(transportType, null, start, end).use { stats ->
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket() && stats.getNextBucket(bucket)) {
                        if (bucket.uid == UID_ALL || bucket.tag != NetworkStats.Bucket.TAG_NONE) continue
                        if (bucket.rxBytes == 0L && bucket.txBytes == 0L) continue
                        val entry = result.getOrPut(bucket.uid) { LongArray(4) }
                        entry[slot] += bucket.rxBytes
                        entry[slot + 1] += bucket.txBytes
                    }
                }
                true
            } catch (_: Exception) {
                // A failure half-way through iteration is not a complete transport.
                for (values in result.values) {
                    values[slot] = 0
                    values[slot + 1] = 0
                }
                false
            }
        }

        val cell = collect(NetworkCapabilities.TRANSPORT_CELLULAR, 0)
        val wifi = collect(NetworkCapabilities.TRANSPORT_WIFI, 2)
        if (requireBoth && (!cell || !wifi)) return null
        return if (cell || wifi) result else null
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

                db.writableDatabase.inTransaction {
                    // 1. Fold any unrolled hourly rows < cutoff into tier_day, then delete them
                    ArchiveTierMerger.rollUpHours(db, cutoff)

                    // 2. Fold tier_day rows < cutoff into tier_week, tier_month, tier_year, then delete them
                    val expiredDays = db.readAppDays(Long.MIN_VALUE, cutoff - 1)
                    if (expiredDays.isNotEmpty()) {
                        val byWeek = expiredDays.groupBy { row ->
                            val date = LocalDate.ofEpochDay(row.day)
                            date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
                        }
                        byWeek.values.forEach { weekRows -> ArchiveTierMerger.foldRows(db, weekRows) }
                        db.deleteAppDaysBefore(cutoff)
                        Log.i("AppUsageArchive", "Rolled up and pruned days < $cutoff into weekly/monthly/yearly tiers")
                    }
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
    ): List<AppUsageSlice>? =
        ArchiveWindowQuery.appsForWindow(context, startMillis, endMillis, resetHour, resetMinute, limit)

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
