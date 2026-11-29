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
    private const val UID_ALL = -1
    private const val FULL_DAY_MASK = 0xFFFFFFL

    /** Covers an overnight-off phone and delayed Doze maintenance. */
    const val CATCH_UP_HOURS = 48
    const val HOURLY_RETENTION_YEARS = 5L

    private const val TICK_CHECK_INTERVAL_MS = 15_000L
    const val META_APP_DAY_BACKFILL = "app_day_backfill_done"
    const val META_APP_DAY_BACKFILL_V2 = "app_day_backfill_v2"
    const val META_APP_DAY_BACKFILL_V3 = "app_day_backfill_v3"
    const val META_LAST_ROLLUP_DAY = "last_rollup_day"

    private val recorderMutex = Mutex()
    private val identityCache = HashMap<Int, AppIdentity?>()

    @Volatile private var lastTickCheck = 0L
    @Volatile private var caughtUp = false

    // --- recording -----------------------------------------------------------

    /** Cheap periodic hook: records the hour that just closed, once per slot. */
    suspend fun onTick(context: Context, resetHour: Int, resetMinute: Int): Boolean =
        recorderMutex.withLock {
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                if (now - lastTickCheck < TICK_CHECK_INTERVAL_MS) return@withContext true
                lastTickCheck = now
                if (!PermissionHelper.hasUsageAccess(context)) return@withContext true

                val db = UsageHistoryDb.get(context)
                var slot = hourSlot(now, resetHour, resetMinute)
                var recorded = true
                repeat(CATCH_UP_HOURS) {
                    slot = previousSlot(slot, resetHour, resetMinute)
                    if (!db.hasHour(slot.first.toEpochDay(), slot.second)) {
                        if (!recordSlot(context, slot.first, slot.second, resetHour, resetMinute)) recorded = false
                    }
                }
                val totals = UsageArchive.syncDeviceTotals(context, resetHour, resetMinute)
                rollupInternal(context, force = false)
                recorded && totals
            }
        }

    /**
     * Re-records missing closed hours from the last [CATCH_UP_HOURS]. A forced boot
     * pass refreshes even covered slots in case Android corrected a late bucket.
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

            val db = UsageHistoryDb.get(context)
            var slot = hourSlot(System.currentTimeMillis(), resetHour, resetMinute)
            val slots = ArrayList<Pair<LocalDate, Int>>(CATCH_UP_HOURS)
            repeat(CATCH_UP_HOURS) {
                slot = previousSlot(slot, resetHour, resetMinute)
                slots.add(slot)
            }
            var succeeded = true
            slots.asReversed().forEach { (day, hour) ->
                if (force || !db.hasHour(day.toEpochDay(), hour)) {
                    if (!recordSlot(context, day, hour, resetHour, resetMinute, force)) succeeded = false
                }
            }
            if (!UsageArchive.syncDeviceTotals(context, resetHour, resetMinute)) succeeded = false
            if (succeeded) {
                caughtUp = true
                if (force) UsageArchive.invalidateClosedWindows()
            }
            succeeded
        }
    }

    private fun recordSlot(
        context: Context,
        day: LocalDate,
        hour: Int,
        resetHour: Int,
        resetMinute: Int,
        force: Boolean = false
    ): Boolean {
        if (hour !in 0..23) return true
        val start = UsageArchive.hourStart(day, hour, resetHour, resetMinute)
        val end = UsageArchive.hourStart(day, hour + 1, resetHour, resetMinute) - 1
        if (end > System.currentTimeMillis()) return true

        val db = UsageHistoryDb.get(context)
        val epochDay = day.toEpochDay()
        if (!force && db.hasHour(epochDay, hour)) return true

        val perUid = collectPerUid(context, start, end) ?: return false
        val existing = db.readAppHours(epochDay).associateBy { it.uid }
        val rows = ArrayList<AppHourRow>(existing.size + perUid.size)
        val uids = existing.keys + perUid.keys
        uids.forEach { uid ->
            val hours = existing[uid]?.let { HourBlob.decode(it.hours) } ?: HashMap()
            val split = perUid[uid]
            if (split != null) hours[hour] = split else hours.remove(hour)
            rows.add(AppHourRow(uid, if (hours.isEmpty()) ByteArray(0) else HourBlob.encode(hours)))
            if (split != null) rememberUid(context, db, uid)
        }
        db.recordHourSlot(epochDay, hour, rows)
        return true
    }

    /** Day-granular per-app record for a closed day whose hours were never captured. */
    fun recordDay(context: Context, day: LocalDate, resetHour: Int, resetMinute: Int) {
        try {
            val now = System.currentTimeMillis()
            val today = UsageArchive.usageDayOf(now, resetHour, resetMinute)
            if (!day.isBefore(today)) return
            val start = UsageArchive.dayStart(day, resetHour, resetMinute)
            val end = UsageArchive.dayStart(day.plusDays(1), resetHour, resetMinute) - 1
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
     * Binary-search backwards from today for the oldest day that returns a non-empty
     * bucket set from the OS, up to [maxDaysBack] (target: ~120 days / 4 months).
     */
    fun probeRetentionHorizon(
        context: Context,
        resetHour: Int = 0,
        resetMinute: Int = 0,
        maxDaysBack: Int = 120,
        customQuerier: ((Long, Long) -> Boolean)? = null
    ): LocalDate {
        val manager = context.getSystemService(NetworkStatsManager::class.java)
        val now = System.currentTimeMillis()
        val today = UsageArchive.usageDayOf(now, resetHour, resetMinute)

        fun hasDataOnDay(day: LocalDate): Boolean {
            val d0 = UsageArchive.dayStart(day, resetHour, resetMinute)
            val d1 = UsageArchive.dayStart(day.plusDays(1), resetHour, resetMinute) - 1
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
                    stats = manager.querySummary(transport, null, d0, d1)
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        if (bucket.rxBytes > 0 || bucket.txBytes > 0) return true
                    }
                } catch (_: Exception) {
                } finally {
                    try { stats?.close() } catch (_: Exception) {}
                }
            }
            return false
        }

        var low = 1
        var high = maxDaysBack
        var oldestFoundDaysBack: Int? = null

        // Binary search backwards: find oldest day (largest offset) that has non-empty buckets
        while (low <= high) {
            val mid = (low + high) / 2
            val candidate = today.minusDays(mid.toLong())
            if (hasDataOnDay(candidate)) {
                oldestFoundDaysBack = mid
                low = mid + 1 // try to probe even older days
            } else {
                high = mid - 1 // this day had no data, try more recent days
            }
        }

        val horizon = if (oldestFoundDaysBack != null) {
            today.minusDays(oldestFoundDaysBack.toLong())
        } else {
            today.minusDays(1)
        }

        try {
            val db = UsageHistoryDb.get(context)
            val effectiveHorizon = resolveEffectiveHorizon(
                existingHorizon = db.meta("horizon_day"),
                dbOldestDay = db.bounds()?.first,
                discoveredHorizon = horizon.toEpochDay(),
            )
            db.setMeta("horizon_day", effectiveHorizon)
            db.updateArchiveMeta(horizonDay = effectiveHorizon)
        } catch (_: Exception) {}

        return horizon
    }

    internal fun resolveEffectiveHorizon(
        existingHorizon: Long?,
        dbOldestDay: Long?,
        discoveredHorizon: Long,
    ): Long = listOfNotNull(existingHorizon, dbOldestDay, discoveredHorizon).min()

    // --- backfill ------------------------------------------------------------

    /**
     * Resilient chunked backfill: queries one day at a time, newest first, from
     * yesterday back to the discovered retention horizon. Persists after each day
     * and derives weekly/monthly/yearly tiers so the archive is coherent.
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

            val horizon = probeRetentionHorizon(context, resetHour, resetMinute)
            val horizonEpoch = horizon.toEpochDay()

            val transports = arrayOf(
                NetworkCapabilities.TRANSPORT_CELLULAR to 0,
                NetworkCapabilities.TRANSPORT_WIFI to 1
            )
            val seenUids = HashSet<Int>()
            val backfilledDays = ArrayList<Long>()
            var consecutiveEmptyDays = 0
            var succeeded = true

            var currentDay = today.minusDays(1)
            while (!currentDay.isBefore(horizon)) {
                val epochDay = currentDay.toEpochDay()
                if (db.hasAppDaysFor(epochDay)) {
                    currentDay = currentDay.minusDays(1)
                    continue
                }

                val d0 = UsageArchive.dayStart(currentDay, resetHour, resetMinute)
                val d1 = UsageArchive.dayStart(currentDay.plusDays(1), resetHour, resetMinute)

                val dayPerUid = HashMap<Int, LongArray>()
                var dayHasData = false
                var daySucceeded = true

                for ((transport, slot) in transports) {
                    var stats: NetworkStats? = null
                    try {
                        stats = manager.querySummary(transport, null, d0, d1)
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

                if (!daySucceeded) {
                    // Preserve unrecorded day so the next backfill retries both transports.
                    consecutiveEmptyDays = 0
                } else if (dayHasData && dayPerUid.isNotEmpty()) {
                    consecutiveEmptyDays = 0
                    val dayRows = dayPerUid.map { (uid, v) ->
                        AppDayRow(epochDay, uid, v[0], v[1], v[2], v[3])
                    }
                    db.upsertAppDays(dayRows)
                    seenUids.addAll(dayPerUid.keys)
                    backfilledDays.add(epochDay)
                    foldDaysIntoTiers(db, listOf(epochDay))
                } else {
                    consecutiveEmptyDays++
                    if (consecutiveEmptyDays > 3) {
                        // Beyond the OS retained window
                        break
                    }
                }

                yield()
                currentDay = currentDay.minusDays(1)
            }

            if (backfilledDays.isNotEmpty()) {
                foldDaysIntoTiers(db, backfilledDays)
                val earliest = backfilledDays.minOrNull() ?: horizonEpoch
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
                ArchiveBackup.syncAutoBackup(context, force = force)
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
                    db.readAppDays(epochDay, epochDay).forEach { row ->
                        val entry = acc.getOrPut(row.uid) { LongArray(4) }
                        entry[0] += row.cellularRx
                        entry[1] += row.cellularTx
                        entry[2] += row.wifiRx
                        entry[3] += row.wifiTx
                    }
                } else if (wholeDay) {
                    // Check rolled up tiers in case of early aggregation
                    val weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay()
                    val weekRows = db.readAppWeeks(weekStart, weekStart)
                    if (weekRows.isNotEmpty()) {
                        weekRows.forEach { row ->
                            val entry = acc.getOrPut(row.uid) { LongArray(4) }
                            entry[0] += row.cellularRx
                            entry[1] += row.cellularTx
                            entry[2] += row.wifiRx
                            entry[3] += row.wifiTx
                        }
                    } else {
                        return null
                    }
                } else {
                    return null
                }
            }
            day = day.plusDays(1)
        }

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
