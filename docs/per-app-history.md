# Per-app history: hour-by-hour, five years, ~4 MB

The requirement: open the bar graph, go back ~5 months, tap the 4 pm bar, and see the
app list for that hour — which app used how much.

This is the design that was built, with the measured cost of doing it.

## 1. The decision

| Tier | Kept for | Resolution you can answer | Size |
| --- | --- | --- | --- |
| `app_hour` — packed hourly | **5 years** | day → **hour** → app list | **~4.2 MB** |
| `app_day` — per-app daily | after the rollup, forever | day → app list | +0.4 MB/year |
| `daily_usage` — device totals | forever | day → totals | +0.01 MB/year |

Five years of hour-by-hour per-app detail is affordable only because each app's day is
stored as **one packed BLOB** rather than a row per hour. Plain rows would cost ~27 B
per (day, hour, uid): at 18 apps active an hour that is 4.1 MB *a year*, or ~20 MB over
five. Packing gets the same information into **4.2 MB for the whole five years**.

## 2. The packing, and what it measures

One BLOB per (day, app): a stream of `hour, cellularRx, cellularTx, wifiRx, wifiTx`,
with the four counters written as variable-length integers. An hour that moved no data
costs no bytes at all, and a counter under 128 bytes costs one.

Measured with the same codec the app uses (round-trip verified):

| Apps per day | Active hours per app | Hour entries/day | KB/day | MB/year | **MB over 5 years** |
| --- | --- | --- | --- | --- | --- |
| **40 (typical)** | **4** | 160 | 2.35 | 0.84 | **4.2** |
| 40 | 6 | 240 | 3.24 | 1.16 | 5.8 |
| 60 | 4 | 240 | 3.52 | 1.25 | 6.3 |
| 60 (heavy) | 8 | 480 | 6.19 | 2.21 | 11.0 |

So the honest range is **4–6 MB for five years** on a normal phone, 11 MB on a very
heavy one. The target you set — 4.1 MB — lands on the typical case.

## 3. What cannot be recovered

Per-app figures come from the same call the app already makes; each bucket carries
`uid`, so the app list is **two queries, not one per app**.

But resolution decays with age:

| Granularity | How far back the OS still has it | Consequence |
| --- | --- | --- |
| per-app **daily** | the months-long netstats window | backfillable |
| per-app **hourly** | a few hours | **must be captured live** |

An hourly archive is therefore a **recorder**, not an index. Days before it starts
recording have no hour detail — for those, the app list comes from the daily tier (a
backfilled day shows the whole day's apps, and the UI should say so rather than
pretend the hour is known).

## 4. Schema

```sql
-- 5 years, one row per app per day; the hours live inside the blob
CREATE TABLE app_hour (
    day   INTEGER NOT NULL,
    uid   INTEGER NOT NULL,
    hours BLOB    NOT NULL,          -- [hour, cRx, cTx, wRx, wTx]* LEB128
    PRIMARY KEY (day, uid)
) WITHOUT ROWID;

-- rolled up from app_hour once a day passes 5 years
CREATE TABLE app_day (
    day INTEGER NOT NULL, uid INTEGER NOT NULL,
    cellular_rx INTEGER NOT NULL, cellular_tx INTEGER NOT NULL,
    wifi_rx     INTEGER NOT NULL, wifi_tx     INTEGER NOT NULL,
    PRIMARY KEY (day, uid)
) WITHOUT ROWID;

-- uid → package, captured when the data is captured
CREATE TABLE app_uid (
    uid INTEGER PRIMARY KEY, package TEXT NOT NULL, label TEXT, last_seen INTEGER NOT NULL
);
```

`WITHOUT ROWID` matters: the primary key *is* the table, so a row is stored once
instead of twice (row plus unique-index entry).

`app_uid` is ~20 KB and exists because Android recycles uids: resolving a uid through
`PackageManager` months later can attribute March's traffic to a different app.

## 5. Write path

| When | What |
| --- | --- |
| Every poll | `AppUsageArchive.onTick()` — compares the current hour slot in memory and does **no I/O** unless the hour changed |
| Hour boundary crossed | record the hour that just closed: 2 queries, one BLOB update per app active in it |
| Service start | `catchUp()` re-records the last 6 closed hours, covering a kill or reboot |
| Totals backfill | `recordDay()` stores the per-app daily split for each backfilled day — same queries, so it is free |
| App start | `rollup()` once, folding hourly rows older than 5 years into `app_day` |

## 6. Read path

```sql
-- one day's blobs, then filter the tapped hour in memory
SELECT uid, hours FROM app_hour WHERE day = ?;
```

The primary key makes that a contiguous range scan; a day is at most a few hundred
small blobs. Whole-day and multi-day windows sum the decoded hours (and `app_day` for
rolled-up ranges).

`HomeViewModel.loadHomeApps()` asks the archive first and falls back to a live query
for anything touching today, or any window the archive cannot cover exactly.

## 7. Known limits of this first cut

- Hourly detail for **days before the feature shipped** does not exist and cannot be
  created. Those days fall back to live OS queries while the OS still has them, then
  to the daily tier.
- The per-app split is recorded for **cellular and Wi-Fi** only, matching what the app
  shows today.
- A window that partly overlaps the archived range falls back to a live query rather
  than mixing two sources in one bar.
- Uninstalled apps show their package name from `app_uid`; the icon falls back to the
  generic placeholder.

## 8. Code map

| File | Role |
| --- | --- |
| `data/history/UsageHistoryDb.kt` | SQLite helper, schema v2, all three tables |
| `data/history/UsageArchive.kt` | device totals: record, backfill, `splitForWindow` |
| `data/history/AppUsageArchive.kt` | `HourBlob` codec, hour recorder, catch-up, rollup, `appsForWindow` |
| `service/NetworkMonitoringService.kt` | drives both recorders from the existing poll |
| `ui/viewmodels/HomeViewModel.kt` | archive-first chart totals and app list |

The Kotlin in this change has **not been compiled** — there is no Android SDK in the
environment where it was written. The codec and the size model were verified
separately; the Android layer needs a real build.
