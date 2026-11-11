package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import android.util.Log
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.utils.PermissionHelper
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
 * The three data tiers remain: device totals forever, packed hourly rows for
 * [HOURLY_RETENTION_YEARS], then per-app daily rows forever. WorkManager calls
 * [onTick] each run and [catchUp]/[rollup] at boot/startup; there is no foreground
 * service and no notification.
 */
object AppUsageArchive {

    private const val HOUR_MS = 60L * 60L * 1000L
    private const val UID_ALL = -1
    private const val FULL_DAY_MASK = 0xFFFFFFL

    /** Covers an overnight-off phone and delayed Doze maintenance. */
    const val CATCH_UP_HOURS = 48
    const val HOURLY_RETENTION_YEARS = 5L

    private const val TICK_CHECK_INTERVAL_MS = 15_000L
    private const val META_APP_DAY_BACKFILL = "app_day_backfill_done"
    private const val META_APP_DAY_BACKFILL_V2 = "app_day_backfill_v2"
    private const val META_APP_DAY_BACKFILL_V3 = "app_day_backfill_v3"
    private const val META_LAST_ROLLUP_DAY = "last_rollup_day"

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

                // Heal any missing closed hour in the catch-up window, not just the
                // immediately previous one: Doze can delay a periodic run by hours.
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
            perUid.keys.forEach { rememberUid(context, db, it) }
        } catch (e: Exception) {
            Log.w("AppUsageArchive", "recordDay failed", e)
        }
    }

    /**
     * One-time per-app daily backfill from whatever day-level detail Android still
     * exposes. It never invents hourly detail and never overwrites a complete
     * captured day or an existing rolled-up day.
     */
    suspend fun backfillAppDays(context: Context): Boolean = recorderMutex.withLock {
        withContext(Dispatchers.IO) {
            if (!PermissionHelper.hasUsageAccess(context)) return@withContext true
            val db = UsageHistoryDb.get(context)
            if (db.meta(META_APP_DAY_BACKFILL_V3) == 1L) return@withContext true

            val repository = UserPreferencesRepository(context)
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()
            val now = System.currentTimeMillis()
            val today = UsageArchive.usageDayOf(now, resetHour, resetMinute)
            val todayEpoch = today.toEpochDay()
            val manager = context.getSystemService(NetworkStatsManager::class.java)
                ?: return@withContext false

            // One-time repair: the first cut attributed whole spanning buckets to
            // their start day, filing all-time aggregates as a 1970 row. Drop
            // anything pre-2021 and re-backfill with overlap-accurate attribution.
            db.deleteAppDaysBefore(UsageArchive.minimumValidDay())

            val days = HashMap<Long, HashMap<Int, LongArray>>()
            var succeeded = true
            val seenUids = HashSet<Int>()

            val backfillDays = 150L
            val transports = arrayOf(
                NetworkCapabilities.TRANSPORT_CELLULAR to 0,
                NetworkCapabilities.TRANSPORT_WIFI to 1
            )

            for (back in 1L..backfillDays) {
                val day = today.minusDays(back)
                val epochDay = day.toEpochDay()
                if (db.hasAppDaysFor(epochDay)) continue

                val d0 = UsageArchive.dayStart(day, resetHour, resetMinute)
                val d1 = UsageArchive.dayStart(day.plusDays(1), resetHour, resetMinute)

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
                                val entry = days.getOrPut(d) { HashMap() }
                                    .getOrPut(bucket.uid) { LongArray(4) }
                                entry[slot * 2] += (bucket.rxBytes * fraction).toLong()
                                entry[slot * 2 + 1] += (bucket.txBytes * fraction).toLong()
                            }
                        }
                    } catch (_: Exception) {
                        succeeded = false
                    } finally {
                        try { stats?.close() } catch (_: Exception) {}
                    }
                }

                if (days.size >= 10) {
                    days.forEach { (ep, perUid) ->
                        if (!db.hasAppDaysFor(ep)) {
                            db.upsertAppDays(perUid.map { (uid, v) -> AppDayRow(ep, uid, v[0], v[1], v[2], v[3]) })
                            seenUids.addAll(perUid.keys)
                        }
                    }
                    days.clear()
                }
            }

            days.forEach { (ep, perUid) ->
                if (!db.hasAppDaysFor(ep)) {
                    db.upsertAppDays(perUid.map { (uid, v) -> AppDayRow(ep, uid, v[0], v[1], v[2], v[3]) })
                    seenUids.addAll(perUid.keys)
                }
            }

            seenUids.forEach { rememberUid(context, db, it) }
            db.setMeta(META_APP_DAY_BACKFILL_V3, 1L)
            db.setMeta(META_APP_DAY_BACKFILL_V2, 1L)
            db.setMeta(META_APP_DAY_BACKFILL, 1L)
            succeeded
        }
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

    // --- rolling up ----------------------------------------------------------

    /** Folds hourly rows older than five years into daily rows, then reclaims WAL. */
    suspend fun rollup(context: Context, force: Boolean = false): Boolean = recorderMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val db = UsageHistoryDb.get(context)
                val today = LocalDate.now().toEpochDay()
                if (!force && db.meta(META_LAST_ROLLUP_DAY) == today) return@withContext true
                val cutoff = LocalDate.now().minusYears(HOURLY_RETENTION_YEARS).toEpochDay()
                db.appHourDays(Long.MIN_VALUE, cutoff - 1).forEach { day ->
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
                db.checkpoint()
                db.setMeta(META_LAST_ROLLUP_DAY, today)
                UsageArchive.invalidateClosedWindows()
                true
            } catch (e: Exception) {
                Log.w("AppUsageArchive", "rollup failed", e)
                false
            }
        }
    }

    // --- reading -------------------------------------------------------------

    /**
     * Per-app usage for a closed window, or null when the archive cannot answer it.
     * A complete zero-traffic hour returns an empty list (not null). Whole days can
     * use the daily tier after hourly rollup; an hour older than the hourly cap is
     * never answered with a misleading daily total.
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
        var day = first

        while (!day.isAfter(last)) {
            val epochDay = day.toEpochDay()
            val dayBegin = UsageArchive.dayStart(day, resetHour, resetMinute)
            val dayEnd = UsageArchive.dayStart(day.plusDays(1), resetHour, resetMinute) - 1
            val windowStart = maxOf(startMillis, dayBegin)
            val windowEnd = minOf(endMillis, dayEnd)
            val wholeDay = windowStart == dayBegin && windowEnd >= dayEnd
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
            } else {
                return null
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
