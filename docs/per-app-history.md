# Per-app history: what "click a bar from five months ago" actually costs

The requirement, in your words: open the bar graph, go back to a day ~5 months ago,
tap the 4 pm bar, and see the app list for that hour — which app used how much.

That is a much bigger dataset than the daily totals archive. This document prices it,
then recommends the shape to build.

## 1. What the OS gives us, and what it does not

Per-app figures come from the same call the app already makes:

```kotlin
manager.querySummary(transportType, null, start, end)
// each bucket carries bucket.uid, bucket.rxBytes, bucket.txBytes
```

One call per transport returns a bucket for **every** uid in the window, so the app
list is not N queries per app — it is two. (`HomeViewModel.collectPerUidUsage` and
`AppUsageViewModel.queryDetailedUsage` already do exactly this.)

The catch is resolution over time:

| Granularity | How far back the OS still has it | Consequence |
| --- | --- | --- |
| Per-app, **daily** | the same months-long netstats window as the totals | backfillable when the feature ships |
| Per-app, **hourly** | a few hours — the finest `netstats` detail is short-lived | **cannot be recovered later. Must be captured live.** |

So be precise about the promise: *"five months ago at 4 pm"* works only for data
captured **after** this ships. The device does still let us reconstruct *"which apps
used what on 12 June"* for a while, but not the 4 pm slice of it.

This is the single most important design fact here: an hourly per-app archive is a
**recorder**, not an index of something the OS keeps.

## 2. What it costs

Row model: `(day, hour, uid, rx, tx)` in a `WITHOUT ROWID` table whose primary key is
`(day, hour, uid)`, so the key *is* the storage — no duplicate index. A row is a short
header plus five small integers plus a 2-byte cell pointer: **~24 B, ~27 B effective**
once page fill is accounted for.

### Hourly per-app, as plain rows

| Apps active per hour | Rows/day | KB/day | MB/year | MB over 5 years |
| --- | --- | --- | --- | --- |
| 8 (light phone) | 192 | 5.1 | 1.80 | 9.0 |
| **18 (typical)** | 432 | 11.4 | **4.06** | 20.3 |
| 35 (heavy) | 840 | 22.1 | 7.89 | 39.5 |
| 60 (extreme) | 1,440 | 38.0 | 13.5 | 67.7 |

### Daily per-app (the rollup tier)

| Apps per day | MB/year | MB over 5 years |
| --- | --- | --- |
| 30 | 0.27 | 1.36 |
| 60 | 0.54 | 2.72 |
| 120 | 1.09 | 5.43 |

### Totals only (what is built today)

0.01 MB/year, **0.1 MB per decade**. Per-app data is roughly 40–400× the totals
archive — but the absolute numbers are still single-digit megabytes, which is the
point worth keeping in view.

## 3. The recommended shape: three tiers, one rollup job

Keeping hourly rows forever costs 20 MB after five years and 40 MB after ten, for
detail nobody scrolls back to. Keeping hourly for **12 months** and folding anything
older into daily per-app rows bounds it:

| Retention | Table | Resolution you can still answer |
| --- | --- | --- |
| last 12 months | `app_hour` | day → hour → app list |
| 1–5 years | `app_day` (rolled up) | day → app list |
| forever | `daily_usage` (already built) | day → totals |

Steady-state size for a typical phone:

| After | Size | What it holds |
| --- | --- | --- |
| 1 year | 4.1 MB | 12 months of hourly per-app |
| 2 years | 4.4 MB | + daily per-app |
| 5 years | 5.6 MB | + daily per-app |
| 10 years | 7.4 MB | + daily per-app |

That is the whole answer: **~4 MB buys a year of hour-by-hour, app-by-app detail, and
growth after that is ~0.4 MB a year.**

## 4. Schema

```sql
-- 12 months, one row per app per hour that moved data
CREATE TABLE app_hour (
    day  INTEGER NOT NULL,
    hour INTEGER NOT NULL,          -- 0..23 in the usage day, reset-hour aware
    uid  INTEGER NOT NULL,
    rx   INTEGER NOT NULL,
    tx   INTEGER NOT NULL,
    PRIMARY KEY (day, hour, uid)
) WITHOUT ROWID;

-- rolled-up tier, one row per app per day
CREATE TABLE app_day (
    day INTEGER NOT NULL,
    uid INTEGER NOT NULL,
    rx  INTEGER NOT NULL,
    tx  INTEGER NOT NULL,
    PRIMARY KEY (day, uid)
) WITHOUT ROWID;

-- so an app that is later uninstalled still has a name to show
CREATE TABLE app_uid (
    uid     INTEGER PRIMARY KEY,
    package TEXT NOT NULL,
    label   TEXT,
    last_seen INTEGER NOT NULL
);
```

`app_uid` is a few hundred rows of tens of bytes — under 20 KB — and it is what makes
history honest: uids get recycled by Android, so resolving a uid through
`PackageManager` months later would sometimes attribute an old day to the wrong app.

## 5. Write path

- **Hourly recorder.** The monitoring service already runs continuously. When the
  hour rolls over, query the hour that just closed (2 calls) and insert its per-uid
  rows. On service start, do a catch-up for any hour in the last 48 that is missing —
  that covers a kill or a reboot without depending on the OS keeping it long.
- **Daily per-app backfill.** Reuse the existing backwards walk: for each day it
  fetches totals for, it can fetch the per-uid map from the same two calls and fill
  `app_day`. Free — the query is already being made.
- **Rollup.** Once a month (on app start if the last rollup is > 30 days old): move
  `app_hour` rows older than 365 days into `app_day` by summing hours, then delete
  them.

## 6. Read path

One indexed query answers a tapped bar:

```sql
SELECT uid, SUM(rx) AS rx, SUM(tx) AS tx
FROM app_hour
WHERE day = ? AND hour = ?
GROUP BY uid
ORDER BY rx + tx DESC
LIMIT 25;
```

The primary key `(day, hour, uid)` makes that a contiguous range scan. Weekly,
monthly and yearly buckets use `app_day` with a `day BETWEEN ? AND ?` instead. Labels
and icons are resolved at render time from `app_uid` → `PackageManager`, and the
existing "system apps" grouping stays where it is.

## 7. If the size ever needs to shrink

| Lever | Saving | Cost |
| --- | --- | --- |
| Pack hours into a per-app-day BLOB | ~5.8× (0.7 MB/year instead of 4.06) | no SQL aggregation; app decodes |
| Skip rows under ~1 KB in an hour | ~20% | very small apps vanish from the list |
| Keep hourly for 6 months instead of 12 | halves the biggest tier | 5-month-old days lose the hour view |
| Drop `rx`/`tx`, keep total only | ~25% | Down/Up split lost for apps |

None of these are needed to hit the five-month requirement at ~4 MB. The blob option is
the one to reach for if you ever want **3+ years** of hourly detail; it is roughly 6×
smaller but gives up `GROUP BY`, which is the whole reason the plain rows are pleasant
to query.

## 8. Summary

| Question | Answer |
| --- | --- |
| Space for hour-by-hour, app-by-app, 12 months | **~4 MB** typical (1.8–8 MB range) |
| Space if kept forever, no rollup | 20 MB / 40 MB at 5 / 10 years |
| Space with the recommended rollup | **5.6 MB at 5 years, 7.4 MB at 10** |
| Can we fill in five months of *hourly* history now? | **No.** The OS keeps that detail for hours, not months |
| Can we fill in five months of *daily* per-app history? | Usually yes, while the OS window holds it |
| Extra cost per hour of monitoring | 2 queries at each hour boundary; no extra polling |

Recommended: build the three-tier archive above. It answers the 4 pm question, adds
about 4 MB, and stays under 8 MB for a decade — 0.5% of what a phone's photo cache
takes up.
