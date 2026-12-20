package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.content.Context
import android.os.Process
import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppHourRow
import com.godbeast.datamonitor.data.history.db.DayUsage

/**
 * A restore or a second capture after an uninstall can contain both the old UID
 * and Android's UID_REMOVED for the same traffic. Reconcile decoded copies only.
 * Package lookups are scoped to one query so an uninstall cannot become permanent
 * evidence about a recycled UID.
 */
internal class ArchivedAppUsage(private val context: Context) {
    private val missing = HashMap<Int, Boolean>()

    private fun isMissingApp(uid: Int): Boolean {
        if (uid !in Process.FIRST_APPLICATION_UID..Process.LAST_APPLICATION_UID) return false
        return missing.getOrPut(uid) {
            try {
                context.packageManager.getPackagesForUid(uid).isNullOrEmpty()
            } catch (_: RuntimeException) {
                false
            }
        }
    }

    fun hours(rows: List<AppHourRow>, device: DayUsage?): Map<Int, Map<Int, LongArray>> {
        val decoded = rows.associate { it.uid to HourBlob.decode(it.hours) }
        reconcile(decoded, device)
        return decoded
    }

    fun days(rows: List<AppDayRow>, device: DayUsage?): Map<Int, LongArray> {
        val decoded = rows.associate { it.uid to longArrayOf(it.cellularRx, it.cellularTx, it.wifiRx, it.wifiTx) }
        if (device != null && NetworkStats.Bucket.UID_REMOVED in decoded) {
            reconcile(decoded.mapValues { mapOf(0 to it.value) }, device)
        }
        return decoded
    }

    private fun reconcile(rows: Map<Int, Map<Int, LongArray>>, device: DayUsage?) {
        val removed = rows[NetworkStats.Bucket.UID_REMOVED] ?: return
        if (removed.isEmpty() || device == null || device.total == 0L) return
        val excess = longArrayOf(-device.cellularRx, -device.cellularTx, -device.wifiRx, -device.wifiTx)
        for (hours in rows.values) for (bytes in hours.values) {
            for (k in 0..3) excess[k] += bytes[k]
        }
        var remaining = excess.sum()
        if (remaining <= 0L) return

        // The same removed byte can match at most one former UID. Never take bytes
        // from another slot, transport, direction, or from an installed package.
        val available = removed.mapValues { it.value.copyOf() }
        for ((uid, hours) in rows) {
            if (!isMissingApp(uid)) continue
            for ((hour, bytes) in hours) {
                val pool = available[hour] ?: continue
                for (k in 0..3) {
                    val overlap = minOf(bytes[k], pool[k], excess[k], remaining)
                    if (overlap <= 0L) continue
                    bytes[k] -= overlap
                    pool[k] -= overlap
                    excess[k] -= overlap
                    remaining -= overlap
                    if (remaining == 0L) return
                }
            }
        }
    }

    /** Only finalized hours are authoritative. Uncovered slots can still be flushing. */
    fun hourlyTotals(day: Long, uids: Set<Int>? = null): Map<Int, LongArray> {
        val db = UsageHistoryDb.get(context)
        val mask = db.hourMask(day)
        if (mask == 0L) return emptyMap()
        val result = HashMap<Int, LongArray>()
        for (hour in 0..23) if (mask and (1L shl hour) != 0L) result[hour] = LongArray(4)
        val decoded = hours(db.readAppHours(day), db.read(day, day).singleOrNull())
        for ((uid, slots) in decoded) {
            if (uids != null && uid !in uids) continue
            for ((hour, bytes) in slots) {
                val split = result[hour] ?: continue
                for (k in 0..3) split[k] += bytes[k]
            }
        }
        return result
    }
}
