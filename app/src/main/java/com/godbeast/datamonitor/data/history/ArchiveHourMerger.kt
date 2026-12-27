package com.godbeast.datamonitor.data.history

import com.godbeast.datamonitor.data.history.db.AppHourRow

/** Captures update individual counters. Rescue only fills missing or empty hours. */
internal object ArchiveHourMerger {
    fun capture(
        existing: Map<Int, AppHourRow>,
        captured: Map<Int, Map<Int, LongArray>>,
        targetHours: Set<Int>,
    ): List<AppHourRow> = buildList {
        for ((uid, samples) in captured) {
            // Skip decoding unchanged UIDs in an otherwise busy day.
            var hours: MutableMap<Int, LongArray>? = null
            for (hour in targetHours) {
                val split = samples[hour] ?: continue
                if (split.none { it > 0 }) continue
                if (hours == null) hours = existing[uid]?.let { HourBlob.decode(it.hours) } ?: HashMap()
                val previous = hours.getOrPut(hour) { LongArray(4) }
                for (k in 0..3) previous[k] = maxOf(previous[k], split[k])
            }
            if (hours != null) add(AppHourRow(uid, HourBlob.encode(hours)))
        }
    }

    fun rescue(
        existing: Map<Int, AppHourRow>,
        perUidHours: Map<Int, Map<Int, LongArray>>,
    ): List<AppHourRow> {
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
        return rows
    }
}
