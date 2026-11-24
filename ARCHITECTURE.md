# ByteMonitor Architecture

ByteMonitor is organized as a single `:app` module following a clean layered separation between Jetpack Compose UI, ViewModels, pure Kotlin chart domain logic, and local/OS data sources.

```mermaid
flowchart TD
    App["ByteMonitorApplication (AppContainer)"] --> Main["MainActivity"]
    Main --> Screens["UI Screens (HomeScreen, AppDetailScreen, SettingsScreen)"]
    Screens --> Charts["UI Charts (InteractiveScrubBarChart, UsageBarChart, UsageSemiGauge)"]
    Screens --> VM["ViewModels (HomeViewModel, AppDetailViewModel, AppUsageViewModel, SettingsViewModel)"]
    VM --> Domain["Domain Chart Logic (ChartSkeletonBuilder, ChartPeriodPolicy, ChartSeriesData)"]
    VM --> Net["NetworkStatsDataSource (Single-pass NetworkStatsManager queries)"]
    VM --> History["UsageHistoryDb & Archive (SQLite multi-tier retention + SqlExtensions)"]
    VM --> Prefs["UserPreferencesRepository (Jetpack DataStore)"]
    Widgets["Home Widgets (BaseUsageWidgetProvider -> DailyUsageWidget, MonthlyUsageWidget)"] --> History
    Widgets --> Net
```

## Layers

- **`di/` (`AppContainer.kt`)**: Application-scoped manual dependency container and `viewModelFactory` helper.
- **`domain/chart/`**: Pure Kotlin models (`ChartRange`, `ChartType`, `ChartSeriesData`), period bounds (`ChartPeriodPolicy`), and calendar bucket generation (`ChartSkeletonBuilder`) shared by `HomeViewModel` and `AppDetailViewModel`.
- **`data/network/`**: `NetworkStatsDataSource` centralizes `NetworkStatsManager` queries using single-pass window bucketing and `AutoCloseable.use`.
- **`data/history/` & `data/history/db/`**: Multi-tier SQLite archive (`UsageHistoryDb`, `HistoryModels`, `SqlExtensions`) retaining 5-year hourly blobs and indefinite daily/weekly/monthly/yearly rollups.
- **`data/update/`**: `ReleaseChangelogParser` and `AppUpdateHelper` for ETag-cached GitHub release checks.
- **`receiver/`**: `BaseUsageWidgetProvider` shared by `DailyUsageWidget` and `MonthlyUsageWidget`, plus `WorkManager` background history/widget workers.
- **`ui/`**: Material 3 Compose screens, modular chart components under `ui/components/charts/`, theme palettes, and bottom-sheet dialogs.
