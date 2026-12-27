package com.godbeast.datamonitor.data.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import com.godbeast.datamonitor.data.history.ArchiveBackup.TAG
import com.godbeast.datamonitor.data.history.db.inTransaction
import com.godbeast.datamonitor.data.history.db.queryList
import java.io.File
import java.io.FileOutputStream

internal object ArchiveImporter {
    fun merge(context: Context, sourceUri: Uri): Boolean {
        val tempFile = File(context.cacheDir, "import_temp.db")
        return try {
            context.contentResolver.openInputStream(sourceUri)?.buffered()?.use { input ->
                FileOutputStream(tempFile).buffered().use { out ->
                    input.copyTo(out)
                }
            } ?: return false

            if (!ArchiveValidator.isHealthySqliteArchive(tempFile)) {
                return false
            }

            mergeValidated(context, tempFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read imported archive", e)
            false
        } finally {
            SQLiteDatabase.deleteDatabase(tempFile)
        }
    }

    fun mergeValidated(context: Context, tempFile: File): Boolean {
        return try {
            val historyDb = UsageHistoryDb.get(context)
            // Android turns off WAL for a connection pool that executes ATTACH.
            // Keep the app pool open and attach both files to a short-lived connection.
            // Only the live database is written. Closing the connection detaches both.
            val livePath = historyDb.writableDatabase.path
            SQLiteDatabase.create(null).use { writable ->
                writable.execSQL("ATTACH DATABASE ? AS live", arrayOf(livePath))
                writable.execSQL("ATTACH DATABASE ? AS imported", arrayOf(tempFile.absolutePath))
                writable.inTransaction {
                    // Merge device daily_usage (keep maximum counters per day)
                    writable.execSQL(
                        """
                        INSERT INTO live.daily_usage (day, cellular_rx, cellular_tx, wifi_rx, wifi_tx)
                        SELECT day, cellular_rx, cellular_tx, wifi_rx, wifi_tx FROM imported.daily_usage
                        WHERE TRUE
                        ON CONFLICT(day) DO UPDATE SET
                            cellular_rx = MAX(daily_usage.cellular_rx, excluded.cellular_rx),
                            cellular_tx = MAX(daily_usage.cellular_tx, excluded.cellular_tx),
                            wifi_rx     = MAX(daily_usage.wifi_rx, excluded.wifi_rx),
                            wifi_tx     = MAX(daily_usage.wifi_tx, excluded.wifi_tx)
                        """.trimIndent()
                    )

                    // Merge hourly blobs (per-hour HourBlob merge so partial days never lose hours)
                    // Missing optional tables are normal for older formats. Failure to import
                    // a table that does exist must abort the entire transaction.
                    val sources = writable.queryList(
                        "SELECT name FROM imported.sqlite_master WHERE type IN ('table', 'view')",
                    ) { it.getString(0) }.toSet()
                    val importedHoursSource = when {
                        "tier_hour" in sources -> "imported.tier_hour"
                        "app_hour" in sources -> "imported.app_hour"
                        else -> null
                    }
                    if (importedHoursSource != null) {
                        // Join by the primary key and decode one matching pair at a time.
                        writable.rawQuery(
                            """SELECT i.day, i.uid, i.hours, local.hours
                               FROM $importedHoursSource AS i
                               LEFT JOIN live.tier_hour AS local ON local.day = i.day AND local.uid = i.uid
                               ORDER BY i.day, i.uid""",
                            null,
                        ).use { cur ->
                            val cv = ContentValues(3)
                            while (cur.moveToNext()) {
                                val d = cur.getLong(0)
                                val u = cur.getInt(1)
                                val importedBlob = cur.getBlob(2) ?: continue
                                val importedMap = HourBlob.decode(importedBlob)
                                if (importedMap.isEmpty()) continue
                                val targetMap = if (cur.isNull(3)) null else HourBlob.decode(cur.getBlob(3))
                                val mergedBlob = if (targetMap == null) {
                                    importedBlob
                                } else {
                                    var changed = false
                                    importedMap.forEach { (h, impVals) ->
                                        val curVals = targetMap[h]
                                        if (curVals == null) {
                                            targetMap[h] = impVals
                                            changed = true
                                        } else {
                                            for (k in 0..3) {
                                                if (impVals[k] > curVals[k]) {
                                                    curVals[k] = impVals[k]
                                                    changed = true
                                                }
                                            }
                                        }
                                    }
                                    if (!changed) continue
                                    HourBlob.encode(targetMap)
                                }
                                cv.clear()
                                cv.put("day", d)
                                cv.put("uid", u)
                                cv.put("hours", mergedBlob)
                                writable.insertWithOnConflict(
                                    "live.tier_hour",
                                    null,
                                    cv,
                                    SQLiteDatabase.CONFLICT_REPLACE,
                                )
                            }
                        }
                    }

                    if ("hour_coverage" in sources) {
                        writable.execSQL(
                            """
                            INSERT INTO live.hour_coverage (day, mask)
                            SELECT day, mask FROM imported.hour_coverage
                            WHERE TRUE
                            ON CONFLICT(day) DO UPDATE SET mask = (hour_coverage.mask | excluded.mask)
                            """.trimIndent()
                        )
                    }

                    // Legacy app_day uses different cellular column names.
                    val dailySource = when {
                        "tier_day" in sources -> "SELECT day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM imported.tier_day"
                        "app_day" in sources -> "SELECT day, uid, cellular_rx, cellular_tx, wifi_rx, wifi_tx FROM imported.app_day"
                        else -> null
                    }
                    if (dailySource != null) {
                        writable.execSQL(
                            """
                            INSERT INTO live.tier_day (day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                            $dailySource
                            WHERE TRUE
                            ON CONFLICT(day, uid) DO UPDATE SET
                                cell_rx = MAX(tier_day.cell_rx, excluded.cell_rx),
                                cell_tx = MAX(tier_day.cell_tx, excluded.cell_tx),
                                wifi_rx = MAX(tier_day.wifi_rx, excluded.wifi_rx),
                                wifi_tx = MAX(tier_day.wifi_tx, excluded.wifi_tx)
                            """.trimIndent()
                        )
                    }

                    // Merge multi-year tiers if present in imported db
                    if ("tier_week" in sources) {
                        writable.execSQL(
                            """
                            INSERT INTO live.tier_week (week_start, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                            SELECT week_start, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM imported.tier_week
                            WHERE TRUE
                            ON CONFLICT(week_start, uid) DO UPDATE SET
                                cell_rx = MAX(tier_week.cell_rx, excluded.cell_rx),
                                cell_tx = MAX(tier_week.cell_tx, excluded.cell_tx),
                                wifi_rx = MAX(tier_week.wifi_rx, excluded.wifi_rx),
                                wifi_tx = MAX(tier_week.wifi_tx, excluded.wifi_tx)
                            """.trimIndent()
                        )
                    }

                    if ("tier_month" in sources) {
                        writable.execSQL(
                            """
                            INSERT INTO live.tier_month (month, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                            SELECT month, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM imported.tier_month
                            WHERE TRUE
                            ON CONFLICT(month, uid) DO UPDATE SET
                                cell_rx = MAX(tier_month.cell_rx, excluded.cell_rx),
                                cell_tx = MAX(tier_month.cell_tx, excluded.cell_tx),
                                wifi_rx = MAX(tier_month.wifi_rx, excluded.wifi_rx),
                                wifi_tx = MAX(tier_month.wifi_tx, excluded.wifi_tx)
                            """.trimIndent()
                        )
                    }

                    if ("tier_year" in sources) {
                        writable.execSQL(
                            """
                            INSERT INTO live.tier_year (year, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                            SELECT year, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM imported.tier_year
                            WHERE TRUE
                            ON CONFLICT(year, uid) DO UPDATE SET
                                cell_rx = MAX(tier_year.cell_rx, excluded.cell_rx),
                                cell_tx = MAX(tier_year.cell_tx, excluded.cell_tx),
                                wifi_rx = MAX(tier_year.wifi_rx, excluded.wifi_rx),
                                wifi_tx = MAX(tier_year.wifi_tx, excluded.wifi_tx)
                            """.trimIndent()
                        )
                    }

                    // Merge UID identities
                    if ("app_uid" in sources) {
                        writable.execSQL(
                            "INSERT OR IGNORE INTO live.app_uid (uid, package, label, last_seen) SELECT uid, package, label, last_seen FROM imported.app_uid"
                        )
                    }

                    // Recompute oldest horizon_day from merged non-zero data
                    writable.rawQuery(
                        "SELECT MIN(day) FROM live.daily_usage WHERE (cellular_rx + cellular_tx + wifi_rx + wifi_tx) > 0",
                        null,
                    ).use { c ->
                        if (c.moveToFirst() && !c.isNull(0)) {
                            val oldest = c.getLong(0)
                            writable.execSQL(
                                "INSERT OR REPLACE INTO live.archive_meta_kv (key, value) VALUES ('horizon_day', ?)",
                                arrayOf(oldest),
                            )
                            writable.execSQL(
                                "UPDATE live.archive_meta SET first_day = ?, horizon_day = ? WHERE id = 1",
                                arrayOf(oldest, oldest),
                            )
                        }
                    }
                }
            }

            historyDb.earliestUsageDay()?.let { trueOldest ->
                historyDb.setMeta("horizon_day", trueOldest)
                historyDb.updateArchiveMeta(firstDay = trueOldest, horizonDay = trueOldest)
            }
            historyDb.checkpoint()
            UsageArchive.invalidateClosedWindows()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to merge imported archive", e)
            false
        }
    }
}
