# ByteMonitor Architecture

ByteMonitor is organized as a single `:app` module following a clean layered separation between Jetpack Compose UI, ViewModels, pure Kotlin chart domain logic, and local/OS data sources.

```mermaid
flowchart TD
    App["ByteMonitorApplication (AppContainer)"] --> Main["MainActivity"]
    Main --> Screens["UI Screens (HomeScreen, AppDetailScreen, SettingsScreen)"]
    Screens --> Charts["UI Charts (InteractiveScrubBarChart, UsageBarChart, UsageSemiGauge)"]
    Screens --> VM["ViewModels (HomeViewModel, AppDetailViewModel, AppUsageViewModel, SettingsViewModel)"]
    VM --> Loaders["HomeChartLoader, AppDetailChartLoader, AppUsageLoader"]
    Loaders --> Domain["ChartSkeletonBuilder, ChartPeriodPolicy, ChartSeriesData"]
    Loaders --> Net["NetworkStatsDataSource"]
    Loaders --> History["UsageHistoryDb and usage archives"]
    VM --> Prefs["UserPreferencesRepository (Jetpack DataStore)"]
    Backup["ArchiveBackup"] --> History
    Widgets["Daily, monthly and circular widgets"] --> Batch["WidgetRefresh and WidgetBatch"]
    Batch --> History
    Batch --> Prefs
    Batch --> Stats["Android NetworkStatsManager"]
    Net --> Stats
```

## Layers

- **`di/` (`AppContainer.kt`)**: Application-scoped manual dependency container and `viewModelFactory` helper.
- **`domain/chart/`**: Pure Kotlin models (`ChartRange`, `ChartType`, `ChartSeriesData`), period bounds (`ChartPeriodPolicy`), and calendar bucket generation (`ChartSkeletonBuilder`) shared by `HomeViewModel` and `AppDetailViewModel`.
- **Network and speed tests** in `data/network/` and `data/speedtest/` keep platform mapping separate from callback registration. Network statistics use one bucket per scan. Speed tests share an HTTP client and cancel individual calls with the test coroutine.
- **History** in `data/history/` uses `ArchiveWindowQuery` for paged reads, `ArchiveTierMerger` for rollups and `ArchiveIdentityCache` for UID lookups. `UsageHistoryDb` retains five years of hourly records and longer-term aggregates.
- **Backups** use the existing SQLite `.bmarchive` format. `ArchiveBackup` serializes requests. `ArchiveExporter` takes a local snapshot before writing to a document provider. `ArchiveValidator` checks the input and `ArchiveImporter` merges the tables on a separate connection so the main pool retains write-ahead logging.
- **`data/update/`**: `ReleaseChangelogParser` and `AppUpdateHelper` for ETag-cached GitHub release checks.
- **Widgets** in `receiver/` coalesce redraw requests by widget ID. A batch shares the theme, matching usage windows and rendered bitmaps until all requested widgets have been updated.
- **UI** in `ui/` separates screen sections from navigation and state collection. ViewModels own selection and lifecycle state. Loaders assemble chart series and app rankings off the main thread.

## Usage and speed units

- Store, merge and sum usage as integer byte counts. SQLite and `.bmarchive` keep the original counters across upgrades. Apply rounding only after summing the selected time range and transports.
- Use `SizeFormatter` for byte quantities and chart scales. ByteMonitor keeps the labels KB, MB, GB and TB with 1,024 bytes per KB and 1,024 of each smaller unit per step. This applies equally to restored history and new samples.
- Prefer device counters for device totals. Historical app attribution can overlap after an uninstall. `ArchivedAppUsage` reconciles overlapping entries on decoded copies, leaving the saved rows intact.
- Speed-test samples, peaks and final results use binary MB/s. `SpeedTestHistoryStore` converts its existing decimal MB/s JSON at the storage boundary. Android link bandwidth uses decimal bits per second (Kbps, Mbps, Gbps). Latency and jitter use milliseconds.
