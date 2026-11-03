# Usage history: choosing the storage

## Decision

**SQLite through the platform `SQLiteOpenHelper`** (not Room, not JSON/CSV, not
DataStore, not a hand-rolled binary file).

One table, one row per day, four counters per row. Ten years of history is about
**100 KB** — roughly the size of one photo thumbnail. There is therefore no reason
to ever prune, and "keep it as long as possible" means: keep every day, forever.

## Why this and not the alternatives

| Option | Cost for 1 day | 10 years | Range queries | Crash safety | Build risk here |
| --- | --- | --- | --- | --- | --- |
| **SQLite (`SQLiteOpenHelper`)** | ~28 B | **~100 KB** | yes, indexed by day | yes (journal/WAL) | none — framework API |
| Room over SQLite | ~28 B + generated DAO | ~100 KB + ~200 KB code | yes | yes | **new dependency + KSP processor** |
| JSON lines | ~45 B | ~165 KB | parse whole file | no (truncated write = corrupt) | none |
| CSV | ~24 B | ~90 KB | parse whole file | no | none |
| Fixed-width binary (`4×long`) | 16 B | ~60 KB | by offset only | no, needs its own crc + lock | none |
| DataStore / SharedPreferences | ~30 B | ~110 KB | no | rewrites the entire file on every update | none |

The last three rows are *smaller or equal* on disk but lose on everything that
matters once more than one component touches the data: the service writes every
minute while the chart and the widget read, and the app gets killed at arbitrary
points. A daily snapshot has to be atomic (a torn write must not lose the archive)
and queryable by day range. SQLite gives both for free, at a size difference of a
few tens of kilobytes over a decade.

**Why not Room**, which is the usual default: Room is worth its boilerplate the
moment there are relations, migrations that must be type-checked, or reactive
`Flow` queries. This is a single append-only table with one `SELECT ... BETWEEN`
and one `INSERT OR REPLACE`. Against that, Room costs a dependency plus a KSP
processor, and this project pins AGP 9.3.1 / Kotlin 2.4.10 / `compileSdk 37` — a
combination where the matching Room artifact has to be checked rather than assumed.
The framework's `android.database.sqlite` classes ship with the OS: nothing to
resolve, nothing to keep in step with the toolchain, `minSdk 29` is more than
enough. If the archive later grows a second table (per-app rows), moving to Room is
a mechanical refactor and the schema below carries over unchanged.

## Schema

```sql
CREATE TABLE daily_usage (
    day         INTEGER PRIMARY KEY,   -- epoch day of the day-boundary date
    cellular_rx INTEGER NOT NULL DEFAULT 0,
    cellular_tx INTEGER NOT NULL DEFAULT 0,
    wifi_rx     INTEGER NOT NULL DEFAULT 0,
    wifi_tx     INTEGER NOT NULL DEFAULT 0
);
```

- `day INTEGER PRIMARY KEY` **is** the row id: no surrogate key, no second index to
  maintain. A day's record is a 3-byte header plus four varints, ~28 B including
  cell overhead, about 140 rows per 4 KB page.
- The receive/transmit split is stored, not just the total, because the chart has
  Down/Up metrics. Storing only totals would make those two metrics read zero for
  archived days — a visible regression.
- Day boundaries honour the app's reset hour/minute, so an archive bucket and a live
  query can never disagree by an hour.
- Monthly, weekly and yearly figures are `GROUP BY` over this table. At 3,650 rows
  that is a sub-millisecond query, so no rollup table is needed. If history ever
  passes ~50 years, a monthly rollup table for rows older than 10 years would be
  the first thing to add — not before.

## Where it is written

- `NetworkMonitoringService.updateDailyUsage()` already polls once a second while
  the screen is on, so the archive write is throttled to at most one per minute and
  always fires when the day changes.
- `UsageArchive.backfill()` walks backwards from yesterday, filling days the
  archive is missing and still inside the OS window, stopping after three
  consecutive days with no OS data. It runs once per process start, capped at 120
  queries per run, so a fresh install seeds itself over the first couple of launches
  instead of blocking startup.

## Where it is read

`HomeViewModel.buildChartData()` asks the archive first for any bucket that ends
before today, and only falls back to a live `NetworkStatsManager` query when the
archive cannot cover the window (a partial day at either end, or a range older than
the archive). Today is always live, so the current bar never lags a poll interval.

> Storing *per-app* detail (so a tapped bar can list apps) is a much larger dataset;
> sizes, tiers and the recommended schema are in [per-app-history.md](per-app-history.md).

## Refresh cadence, and why the archive is not per-second

| What | Cadence | Where |
| --- | --- | --- |
| Query of the system counters | ~2 s (screen on) / 10 s (off) | `NetworkMonitoringService.startMonitoring()` |
| Notification re-post | only when a figure actually changed (~2 s) | `updateDisplay()` |
| Widget push | 5 s visible / 60 s screen off | `updateWidget()` |
| In-app headline totals | follows the service, no extra query | `LiveUsage` |
| Live bar of the chart | 5 s, only while the Home screen is visible | `HomeViewModel.refreshLiveTail()` |
| Full chart rebuild | on interaction, period change, or a bucket rollover | `updateTotalUsage()` |
| Live totals written to the archive | once a minute | `UsageArchive.recordToday()` |
| Hour-by-hour per-app rows | once, when the hour closes | `AppUsageArchive.onTick()` |
| Widget's scheduled refresh | 30 min (user setting) | `WIDGET_UPDATE_INTERVAL` |

The cost of each is deliberately small: a chart tick reads **one** bucket (2 system
queries) instead of rebuilding all 24, and stops entirely when the screen is not in
front; a notification is only re-posted when a number moved; and the widget is pushed
at human speed rather than at the poll rate.

Two limits are worth stating plainly. First, the system collects network stats on its
own repeating poll (`Settings.Global.NETSTATS_POLL_INTERVAL`, 2 s on stock Android),
so querying faster than that returns the same numbers — there is no "per byte" stream
to subscribe to, for this app or for any other. Second, the archive is throttled on
purpose: it stores *hourly* buckets, so rewriting the same hour 3,600 times would add
no information and only wear the flash.

## Where the code lives

| File | Role |
| --- | --- |
| `data/history/UsageHistoryDb.kt` | `SQLiteOpenHelper` plus `DayUsage`; `upsert`, `upsertAll`, `read`, `bounds` |
| `data/history/UsageArchive.kt` | Day boundaries, throttled `recordToday`, `backfill`, `splitForWindow` |
| `service/NetworkMonitoringService.kt` | Writes today's row from the existing poll loop; heals on start |
| `ui/viewmodels/HomeViewModel.kt` | Prefers the archive for closed buckets in `buildChartData` |

Known limits of the first cut: the backfill is capped at 120 day-queries per process
start, so a fresh install needs two or three launches to pull in the full OS window;
per-app history is still live-only, because storing it multiplies the row count by
the number of apps; and a bucket that only partly falls inside the archived span
falls back to a live query rather than mixing two sources in one bar.

## Caveats worth stating in the UI

- History starts when the archive is created. Days the OS pruned before that are
  gone from the device — no app can recover them.
- Clearing app data or uninstalling drops the archive unless backup is on. At ~100 KB
  it is worth enabling `android:allowBackup`.
- Only cellular and Wi-Fi are counted, exactly as today. Ethernet/VPN traffic is not
  counted now and would not be counted retroactively.
