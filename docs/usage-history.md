# Usage history: what the app keeps today, and how to keep more

## 1. Audit — the app stores no usage history at all

Every usage number in ByteMonitor is re-queried from the OS at display time.

| What | Where |
| --- | --- |
| The only persistence in the app | `data/Saved.kt` — a single DataStore named `user_preferences` |
| Contents of that DataStore | 26 preference keys only: theme, accent, language, filters, chart range, widget settings, reset time, update checks |
| Every device usage figure | `NetworkStatsManager.querySummary(...)` — 7 call sites |
| Call sites | `HomeViewModel.kt:889/941/958/975`, `AppUsageViewModel.kt:712`, `NetworkMonitoringService.kt:203`, `DailyUsageWidget.kt:322` |
| Room / SQLite / JSON files / any file write | none — no `Room`, no `SQLiteOpenHelper`, no `openFileOutput`, no `filesDir`/`cacheDir` use, no serialized usage model |

So "history" is not a feature that exists and has a retention setting — it is simply
whatever `netstats` (the OS database behind Data usage in Settings) still holds.
When Android prunes a day, the app can never show that day again. That is the
~4-month wall, and it is outside the app's control.

One clarification: `HomeViewModel.kt:588` (`dayCount <= 120`) is **not** a retention
cap. It only picks the display bucket — daily slots up to 31 days, weekly up to 120,
monthly beyond — so a long range does not draw thousands of bars. The data limit is
purely the OS `netstats` window.

Consequences of today's design:

- Reinstalling the app, or the OS pruning `netstats`, silently removes old data.
- Nothing can be shown for a period the OS has dropped, even if the app was running
  the whole time.
- The Year chart and any Custom range longer than the OS window are thin or empty.

## 2. What "keep history as long as possible" should mean

Archive a copy of each day's total **inside the app's own database**, as soon as that
day is over, and keep the rows forever. Daily rows are tiny, so "forever" is free.

Size: one row ≈ 40–60 bytes plus index. Ten years = 3,650 rows ≈ 0.2 MB. There is no
reason to prune, so the retention policy is: **never delete**.

The archive is also **self-healing**: on every app start, ask the OS for any day the
archive is missing and still inside the OS window. A gap caused by the phone being
off, an app update, or the service being killed gets filled the next time the app
opens, for as long as the OS still remembers the day.

## 3. Proposed schema (Room)

```kotlin
@Entity(tableName = "daily_usage")
data class DailyUsage(
    @PrimaryKey val epochDay: Long,   // LocalDate of the day boundary, e.g. 2026-11-03
    val mobileBytes: Long,            // TRANSPORT_CELLULAR, the only two the app queries
    val wifiBytes: Long,              // TRANSPORT_WIFI
    val capturedAt: Long,             // last time this row was refreshed
    val isFinal: Boolean              // true once the day is closed and needs no refresh
)
```

- `epochDay` is computed from the same day-boundary code `HomeViewModel` already uses
  (12:00 AM today; the `RESET_TIME_HOUR` preference is honoured the same way), so
  archive buckets and live queries cannot disagree by a boundary hour.
- Monthly, weekly and yearly totals are `GROUP BY` over this table. A second table
  would be redundant at this size: summing 3,650 rows is sub-millisecond.
- Per-app history would need a `uid` column and would multiply row count by the number
  of apps per day (a few thousand rows a year). Worth doing later, not required here.

## 4. Filling it

1. **Ongoing:** `NetworkMonitoringService` already polls and computes today's totals in
   `updateDailyUsage()`. Add an upsert of today's row on each poll (cheap; once a
   minute at most), and when the day rolls over, flip the previous day to `isFinal`.
2. **Closing a day the service missed:** a `WorkManager` daily job shortly after the
   day boundary writes yesterday's row, plus a boot receiver catch-up.
3. **Backfill:** on first launch, walk backwards day by day until the OS returns
   nothing for three consecutive days or throws `SecurityException`. That captures
   everything the OS still has — typically the last few months — as a one-off seed.

## 5. Reading it

- Archive row is authoritative for any day where `isFinal = true`.
- Today stays live (`querySummary` from midnight to now), so the current day never
  lags behind a poll interval.
- Days between the archive's last final row and today fall back to a live query if the
  OS still has them, and are then written to the archive.
- The chart's existing bucketing (`DAILY` ≤ 31 days, `WEEKLY` ≤ 120, `MONTHLY` beyond)
  keeps working — it just reads from the merged series, so a Year view or a five-year
  Custom range finally has real numbers in it instead of an empty skeleton.
- The widget can read the same table, so `DailyUsageWidget` stops depending on the OS
  retaining anything.

## 6. Caveats to state in the UI, not hide

- History begins when the archive is created. Days already pruned by the OS before
  that cannot be recovered, by anyone — the data no longer exists on the device.
- Clearing app data, uninstalling without backup, or a factory reset drops the
  archive. Enabling `android:allowBackup` covers the database (it is under a
  megabyte), so a reinstall keeps history.
- The app queries exactly two transports (cellular and Wi-Fi), so the archive records
  those two. Ethernet, VPN and Bluetooth traffic is not counted today and would not be
  counted retroactively by the archive either — that is a parity decision, not a
  regression, but it should be fixed in both places at once if it matters.
