# Safe State 1 — Stable Baseline

**Date:** 2026-11-11  
**Tag:** `safe-state-1`  
**Commit:** `550335d`  

---

## Overview

This checkpoint marks **Safe State 1** for ByteMonitor. All critical features, historical tracking, UI layout parity, and Android data accounting have been audited, implemented, verified on real devices/emulators, and tested against the automated test suite (117/117 unit tests passing).

---

## Key Capabilities & Fixes Included in Safe State 1

### 1. 4-Month Historical Data Backfill & Tracking
- **Multi-month Daily Backfill (`AppUsageArchive.kt`)**: Automatically backfills up to 150 days (~5 months) of historical daily usage slices per-UID using `NetworkStatsManager` daily queries with robust overlap walking.
- **SQLite Archive (`UsageHistoryDb.kt`)**: 3-tier persistent database storing hourly slices, daily summaries, and UID-to-package mappings.
- **Resilient Fallback**: If historical archive slots are missing or corrupted, the system gracefully queries OS network statistics as a resilient fallback.
- **Bootstrapped Background Scheduling**: `UsageHistoryScheduler` bootstraps upon app launch to ensure continuous periodic data recording without user intervention.

### 2. Sized and Polished Filter Dropdowns (`GraphFilterChip.kt`)
- Sized dropdown menus to match the anchor button's width dynamically (`buttonWidthDp`).
- Dropdown height constrained to `36.dp` per menu item with subtle highlight for selected options.
- Clean network filter labels: **Both**, **Mobile**, and **Wi-Fi** (removed redundant "Only" keyword).
- Standardized chart period options: **Daily**, **Weekly**, **Monthly**, **Yearly**, and **Custom**.

### 3. Unified Application Breakdown on Home & Usage Pages
- **Interactive App Cards (`AppUsageItem`)**: Replaced the legacy compact dual-bar card on the Home page with individual expandable cards matching the Usage screen format (`surfaceContainerLow`, `16.dp` rounded corners, app icon/monogram, usage bar, and formatted total bytes).
- **Expandable Metrics**: Tapping any app row on the Home page or Usage page smoothly reveals granular stats: **Download**, **Upload**, **Mobile**, and **Wi-Fi**.
- **Interactive Bar Chart Sync**: Tapping an individual bar on the Home chart dynamically scopes the app breakdown list to that specific bar/period, complete with an "Apps" header showing the active scope label (e.g., "10p", "Today", "November").
- **Preserved Header & Gauge Row**: Kept the primary bar chart card and the 5-cell summary row (Download, Upload, Semi-Gauge, Mobile, Wi-Fi) completely intact.

### 4. Separation of Tethering & Hotspot and Removed Apps (`AppUsageResolver.kt`)
- **Tethering & Hotspot**:
  - Android `UID_TETHERING` (`-5`, `-3`, or any interface/daemon matching tethering/hotspot/nat) is now separated from system processes (`isSystem = false`).
  - Rendered as a first-class standalone item in the main user app list with a dedicated teal tile featuring `Icons.Rounded.WifiTethering`.
  - Solves the critical bug where 70+ GB of laptop tethering was previously lumped under "System processes" or hidden inside "System apps".
- **Removed Apps**:
  - Android `UID_REMOVED` (`-4`, `-2`, and uninstalled user UIDs `≥ 10000` with no installed packages) is now separated from system processes (`isSystem = false`).
  - Rendered as a first-class standalone item in the main user app list with a dedicated slate grey tile featuring `Icons.Rounded.DeleteOutline`.
  - Accurately accounts for data consumed by apps that were subsequently deleted/uninstalled (e.g., 1.54 GB) rather than masking them as "System processes".
- **Clean System Apps & Individual System Processes**:
  - The `"System apps"` group on the main list now **only** aggregates true Android OS applications and system daemons (System Launcher, softsim, Android Services Library, etc.), keeping its size down to a few megabytes.
  - When tapping "System apps" to open **System data usage**, individual system processes (**Android System**, **DNS Resolver**, **Media Service**, **Root**, etc.) are listed with their actual names and individual usages instead of an opaque generic "System processes" block.

---

## Verification Summary

- **Unit Tests**: All 117 tests pass (`python3 -m unittest discover tests`).
- **Build Status**: Release APK and AAB cleanly assembled without errors or warnings (`./gradlew assembleRelease copyReleaseOutputs`).
- **Artifact**: `app/build/outputs/all-releases/ByteMonitor-v2.4.0-release.apk`.
- **Runtime Testing**: Tested on Android emulator (`API 35, x86_64`) with screenshots verifying dropdowns, app expansions, bar selection, and screen transitions.
