# ByteMonitor — Historical Per‑App Data: Verification, Storage Cost & Best Approach

_Date: 2026‑11‑05 · Branch: `arena/c87eb50d-bytemonitor` · Supersedes the 2026‑11‑04 report_

**Your question:** *"When I look at a graph from 5 months ago, open a random day, and tap
the 4 PM bar, the app list below must show which app used how much data in that exact hour.
How much space does storing that precise information take, and what's the best way to do it?"*

This report (1) verifies what the app actually does today, (2) gives **measured** storage
numbers — not estimates — using the app's real schema and byte encoding, and (3) lays out the
best approach to make the scenario real.

---

## 1. The short answer

| Question | Answer |
| --- | --- |
| Does tapping a 4 PM bar 5 months ago show the right app list **today**? | **No.** The app re‑queries Android, which has already pruned hour‑level per‑app detail. |
| Is the code to save it already written? | **~90% yes** — a 3‑tier SQLite archive exists but is **not connected** (and one helper is missing, so it doesn't compile yet). |
| Can old hours be recovered/backfilled? | **No.** Hour‑by‑hour per‑app detail must be recorded **as each hour closes**. Device totals and *daily* per‑app totals can be backfilled; hours cannot. |
| How much space does 5 months / 1 year / 5 years take? | **≈0.4 MB / ≈0.9 MB / ≈4.6 MB** for a typical phone (measured). Even heavy use is ≈11 MB for 5 years. |
| Best approach? | Finish wiring the existing archive (it's the right design), record every closed hour via WorkManager, and read tapped bars from the archive with an OS fallback for the live hour. |

**Bottom line:** storing the precise per‑app, per‑hour history you want is *cheap* (a few MB for
years). The work is not storage — it's **turning the recorder on** so the hours are captured going
forward. Every day the recorder runs becomes a day you can drill into later.

---

## 2. What the app does today (verification)

I traced the actual code paths:

- **Tapping a bar** → the app list is filled by `AppUsageViewModel.queryDetailedUsage(...)`,
  which calls `NetworkStatsManager.querySummary(transport, null, start, end)`. That reads **only
  from Android**, never from a local archive.
- **Android's retention:** the OS keeps per‑UID *hour‑level* detail for a short recent window
  (device/OS dependent — typically days, not months). After that, an hour query returns nothing
  or an aggregate. So a 4 PM bar 5 months back **cannot** be answered from the OS.
- **The archive exists but is dormant:**
  - `data/history/UsageHistoryDb.kt` — the SQLite schema (3 tiers + a uid→label table).
  - `data/history/AppUsageArchive.kt` — the recorder (`onTick`, `catchUp`, `recordDay`, `rollup`)
    and the reader (`appsForWindow`).
  - **`AppUsageArchive` is never called** anywhere outside its own package → nothing is recorded.
  - **`UsageArchive` (a day‑boundary helper) is referenced 11× but never defined** → the history
    module does not compile as‑is. This is the one missing piece.

So today the app saves **none** of this history; the graphs for old periods are only as good as
what Android still remembers.

---

## 3. The design that's already in the code (and why it's right)

Three tiers, each matched to how the data is actually queried:

| Tier | Table | Grain | Retention | Answers |
| --- | --- | --- | --- | --- |
| Device totals | `daily_usage` | 1 row / day | forever | the bar heights (total per day) |
| **Per‑app hourly** | `app_hour` | 1 packed BLOB / (app, day) | **5 years** | **the app list for a tapped hour** |
| Per‑app daily | `app_day` | 1 row / (app, day) | forever | the app list for a tapped *day* after hours age out |
| Labels | `app_uid` | 1 row / uid | forever | which app a uid was *at record time* (uids get recycled) |

The clever part is `app_hour`: instead of one row per (day, hour, app) it packs an app's **whole
day** into a single BLOB — a stream of `hour, cellRx, cellTx, wifiRx, wifiTx` with the four
counters written as **variable‑length integers**. An hour that moved no data costs **zero bytes**.
That's what makes years of hourly history a few MB instead of tens of MB.

Each stored hour keeps the full breakdown you asked for: **download + upload, split Wi‑Fi vs
mobile, per app.** So the 4 PM app list can show "Instagram — 74.6 MB (74.2 MB Wi‑Fi ↓, 0.1 MB ↑, …)".

---

## 4. Measured storage cost (empirical, not estimated)

**Method.** I replicated the *exact* `CREATE TABLE` statements and the *exact* `HourBlob` varint
encoding in a standalone model (`history_size_model.py`, kept in the repo root), filled it with
realistic synthetic traffic, and **measured the actual SQLite file size** (4 KB pages, WAL
checkpointed, `dbstat` per table). Traffic per active app‑hour is log‑spread from ~200 B to ~400 MB
(mostly small background sync, occasional large streaming/downloads), Wi‑Fi‑dominant ~60% of the time.

**The stable unit to scale from:**
- **≈11.7 bytes per active app‑hour** (packed blob).
- **≈2.6 KB per day** for a typical phone (30 apps active/day, ~6 active hours each).

### Total database size by usage profile

| Profile | 5 months (152 d) | 1 year (365 d) | 5 years (1826 d) |
| --- | --- | --- | --- |
| **Light** — ~15 apps/day, ~4 h each | **0.16 MB** | **0.35 MB** | **1.65 MB** |
| **Typical** — ~30 apps/day, ~6 h each | **0.41 MB** | **0.94 MB** | **4.62 MB** |
| **Heavy** — ~55 apps/day, ~8 h each | **0.93 MB** | **2.21 MB** | **11.03 MB** |

*(Totals include the hourly tier + device totals + uid labels. The hourly tier is ~98% of it.)*

### Your exact scenario, proven

I built 5 months of typical data, then read **only hour 16 (4 PM)** on a day near the start:

```
app uid     total bytes   [cellRx, cellTx, wifiRx, wifiTx]
10003       74,824,835    [70,767, 119,342, 74,619,952, 14,774]   ← a video/streaming app
10065        2,528,466    [2,512,972, 36, 15,385, 73]
10067          932,553    [29,593, 831,877, 71,027, 56]
10050          108,163    [79,174, 1,156, 64, 27,769]
→ 4 apps active at 4 PM that day; the app list answers correctly.
```

This is exactly what `AppUsageArchive.appsForWindow(...)` does for a single‑hour window: it decodes
one BLOB per app that was active that day and keeps only the tapped hour.

### Why packing matters

| Design (1 year, typical) | On disk |
| --- | --- |
| Naive: one row per (day, hour, app), 4 integer columns | **1.68 MB** |
| Packed `HourBlob` (the existing design) | **0.91 MB** |

~1.8× smaller here, and the gap widens for sparse usage because empty hours cost nothing.

### After the hourly tier ages out (rolled‑up daily, kept forever)

| Profile | `app_day` per year |
| --- | --- |
| Light | 0.16 MB |
| Typical | 0.33 MB |
| Heavy | 0.63 MB |

So even a decade of *daily* per‑app history is only a few MB on top.

> **Caveat on the numbers:** they scale with how many apps are active, how many hours they're
> active, and traffic magnitude. The per‑active‑app‑hour cost (~12 B) is the reliable unit; the
> profile table brackets realistic phones. Real devices will land somewhere in (or near) this range.

---

## 5. Best approach (recommended path forward)

The existing 3‑tier design is the right one — **finish connecting it**, don't redesign it.

### Step 1 — Make it compile: add the missing `UsageArchive` helper
A small object with the day‑boundary math the archive already calls (11 references):
- `dayStart(day, resetHour, resetMinute): Long` — epoch millis of a usage day's start.
- `usageDayOf(millis, resetHour, resetMinute): LocalDate` — which usage day a timestamp belongs to.
- A device‑totals **backfill** from `NetworkStatsManager` daily buckets (this *can* be backfilled).

With the round‑4 defaults these are fixed at **resetHour = 0, resetMinute = 0** (midnight), so the
math is simple. This single file unblocks compilation.

### Step 2 — Turn the recorder on (the important part)
Since round 9 removed the foreground service, the hook is the **WorkManager refresh path**
(`WidgetUpdateWorker` / `MonitoringBootstrapWorker` in `receiver/Receivers.kt`):
- On each periodic run, call `AppUsageArchive.onTick(...)` — it only writes when an hour has closed,
  so it's cheap even at a 15–30 min cadence.
- At startup/boot call `catchUp()` (re‑records the last few closed hours to cover a kill/reboot) and
  `rollup()` (folds hours older than 5 years into daily rows).
- **Reliability note:** `catchUp` currently covers 6 hours. If the phone is off longer than that,
  the earliest hours could be missed. Recommend bumping `CATCH_UP_HOURS` (e.g. 24–48) and recording
  on `BOOT_COMPLETED` — the OS retains hourly buckets long enough to recover a day or two.

> **The one hard rule:** hourly per‑app detail **cannot be backfilled**. The recorder must be running
> *now* for you to drill into today's hours months from now. This is why enabling it promptly matters.

### Step 3 — Read tapped bars from the archive, OS only as fallback
In `AppUsageViewModel.queryDetailedUsage(...)` (and the Home tapped‑bar path):
- For a **past** window, call `AppUsageArchive.appsForWindow(context, start, end, resetHour, resetMinute)`
  first. If it returns a list, use it.
- Fall back to `NetworkStatsManager` only for the **live/current hour** (not yet archived) or when the
  archive has no data for that window (e.g. before the recorder was enabled).
- For a window older than the hourly retention, the daily tier answers a whole‑day tap; an hour tap
  beyond retention gracefully shows "no hourly detail" rather than wrong data.

### Step 4 — Retention & housekeeping (already generous)
- **5 years of hourly** is the current cap and is plenty for your use case at only ~4.6 MB typical.
  Because it's so cheap you could raise it to 10 years (~9 MB) if you want "as long as possible."
- Keep WAL; run periodic `wal_checkpoint(TRUNCATE)`; consider `PRAGMA auto_vacuum=INCREMENTAL` so
  deleted hourly rows actually reclaim space after rollup.
- Decide whether the DB is included in Android Auto Backup (it stays small, so including it is fine).

### What you do **not** need
- No Room/migration framework (plain append‑only SQLite is ideal here).
- No cloud sync or server — everything stays on‑device (matches the privacy policy).
- No new permissions — it reuses the usage‑access already granted.

---

## 6. Effort & impact summary

| Item | Effort | Impact |
| --- | --- | --- |
| Add `UsageArchive` helper | Small (1 file) | Unblocks compilation |
| Wire recorder into WorkManager + boot | Small | **Makes the scenario possible going forward** |
| Read tapped bars from archive + OS fallback | Small–medium | Old bars show correct per‑app hour data |
| Bump catch‑up window / record on boot | Trivial | No holes after the phone is off |
| Retention/housekeeping tuning | Trivial | Keeps the DB tiny for years |

**Storage verdict:** the precise history you described costs **~0.4 MB for 5 months, ~0.9 MB/year,
~4.6 MB for 5 years** on a typical phone — negligible. The real task is enabling the recorder so the
hours are captured; once it's on, every future day is drillable down to the exact hour and app.

---

_Reproduce the numbers: `python3 history_size_model.py` (repo root). It rebuilds the exact schema and
encoding, fills realistic traffic, and prints measured SQLite sizes per profile and duration._

---

## 7. Implementation status — wired on 2026-11-06

Steps 1–3 are now connected in the Kotlin app, without replacing the three-tier design:

- **`UsageArchive` helper added:** day/hour boundary math, first-run device-total backfill, exact recent-day totals, closed-window reads, and the archive-first/live-tail window helper.
- **Recorder enabled through WorkManager:** a notification-free `UsageHistoryWorker` runs every 15 minutes even when widget refresh is Off. `WidgetUpdateWorker` also calls `onTick`; boot/package replacement runs a forced `catchUp` plus `rollup`.
- **No overnight holes by design:** `CATCH_UP_HOURS` is **48**, and each periodic tick heals missing closed hours in that window. A tiny `hour_coverage` mask distinguishes a captured zero-traffic hour from an uncaptured hour, so retries are cheap and do not re-query completed hours forever.
- **First-run backfill:** device totals and per-app *daily* totals are backfilled from whatever Android still exposes. Hourly detail before the recorder was enabled cannot be recovered.
- **Archive-first ViewModel reads:** Home chart buckets and both app-list paths read closed history from SQLite. Android is queried only for the still-open live hour/tail. A missing old hour stays empty instead of being replaced by a misleading OS aggregate.
- **Retention unchanged:** hourly detail rolls into daily rows after **5 years**; daily history remains. Rollup checkpoints WAL and invalidates closed-window caches.
- **Identity preserved:** uid→package/label is captured while recording, so an old hour can still name an app that was later uninstalled.

The storage model remains negligible. The important product rule is unchanged: history becomes precise **from the moment the recorder is running**; previously pruned hourly detail is not magically recoverable.

---

## 8. 2026-11-10 — attribution fix for the first-run backfill

A device report said the archive never contained the months of history Android
still holds ("4 months old data"). Reading the code with fresh eyes found two
real defects in the first-run backfill (§5, Step 1):

1. **`UsageArchive.syncDeviceTotals(fullBackfill = true)`** attributed each OS
   bucket to the day the bucket *started*. For the single all-time aggregate
   bucket Android returns outside its retention window, everything was filed as
   a bogus row at 1970-01-01, and the real per-day buckets were never captured.
2. **`AppUsageArchive.backfillAppDays()`** had the same flaw per UID.

Both now walk every bucket through `UsageArchive.walkOverlap(...)`, which
allocates a bucket's bytes to the usage days it overlaps **proportionally to
the shared time** (bytes are never double counted) and **skips any bucket
coarser than 2 days** — an all-time aggregate carries no day-level information
and is never smeared across days. Device totals additionally prefer the OS's
own UID_ALL bucket when one exists for a transport (else they sum the per-UID
buckets).

**One-time repair on upgrade:** the first corrected run deletes every totals /
per-app row with `day < 2021-01-01` (impossible for this app) and re-runs the
backfill under new meta keys (`totals_backfill_v2`, `app_day_backfill_v2`),
then re-stores whatever Android still exposes. Days Android has already pruned
stay absent — the chart shows them as empty, never as invented numbers.

**Ongoing operation is unchanged in shape and now share the same math:** the
15-minute `UsageHistoryWorker` / `WidgetUpdateWorker` call `onTick()` (heals
missing closed hours in a rolling 48 h window), `MonitoringBootstrapWorker`
re-checks totals for the last days at boot; `HourBlob` packing and the 5-year
hourly retention are untouched.

Verification: `tests/test_history_backfill.py` pins the overlap attribution,
the coarse-bucket skip, the pre-2021 cleanup, the v2 meta gates, the boot
catch-up path, and the launcher widget previews (see §9).

## 9. 2026-11-10 — launcher picker showed stale/empty widget previews

The three widget providers declared `previewLayout = <runtime layout>`, whose
static content is placeholder text (`0.00 MB`) over an empty image slot, so the
system widget picker showed hollow skeletons instead of the new designs. Each
provider now points `previewLayout` at a purpose-built, self-contained static
mock (`res/layout/widget_*_preview.xml`, RemoteViews-safe: containers +
TextView/ImageView/View only) that mirrors the shipped widget: TODAY'S USAGE
2.4 GB with hour-shaped bars, the seeded GitHub-style month heatmap, and the
full 2x2 cyan ring. Runtime `initialLayout`/`initialKeyguardLayout` are
unchanged. If the user previously pinned widgets from an older build, those
pinned tiles belong to providers that no longer exist and must be removed and
re-added from Settings → Home Widget.
