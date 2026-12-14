# ByteMonitor

<p align="center">
  <img src="app/src/main/ic_launcher-playstore.png" width="128" height="128" alt="ByteMonitor Logo">
</p>

<p align="center">
  <b>Privacy-first mobile and Wi-Fi data usage analytics for Android.</b><br>
  Track network consumption, inspect per-app history, and keep home screen widgets updated without ongoing notifications.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%2010%2B-brightgreen.svg" alt="Android 10+">
  <img src="https://img.shields.io/badge/Language-Kotlin-blue.svg" alt="Kotlin">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4.svg" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/Design-Material%203-7b1fa2.svg" alt="Material 3">
  <img src="https://img.shields.io/badge/License-GPLv3-orange.svg" alt="GPLv3">
</p>

---

## Download

<p align="center">
  <a href="https://github.com/G0DBeasT/bytemonitor_lab/releases/latest">
    <img src="https://img.shields.io/github/v/release/G0DBeasT/bytemonitor_lab?label=Download%20APK&style=for-the-badge&logo=github" alt="Download APK from GitHub">
  </a>
</p>

---

## Key Features

- **Notification-Free Tracking:** Uses battery-friendly `WorkManager` jobs (`UsageHistoryWorker` and `WidgetUpdateWorker`) with no permanent/ongoing notification or foreground service.
- **Interactive Activity Charts:** Inspect **Today, Week, Month, Year, or Custom** periods with automatic bucketing (hourly, daily, weekly, monthly), sideways period swiping, and a single-row summary (**Download · Upload · Semi Gauge · Mobile · Wi-Fi**).
- **Per-App Breakdown:** Tap any bar on the chart to scope the app list to that exact hour, day, week, or month, and tap an app to view its individual timeline.
- **Multi-Tier Local History & Backups:** Stores packed per-app hourly usage in local SQLite for 5 years and long-term totals indefinitely, with manual `.bmarchive` export/import and automatic local backups.
- **Home Screen Widgets:** Pin theme-aware **Daily Usage** (hourly bar chart) and **Monthly Usage** (calendar heatmap) widgets from **Settings → Home Widget**.
- **Material 3 Expressive UI:** Curated Light & Dark color palettes with optional **AMOLED** pitch-black dark mode.
- **Privacy First:** No telemetry, no analytics, and no tracking. All usage data stays strictly on your device (network access is used solely for optional GitHub Releases update checks).

---

## Technical Overview

- **Network Sampling:** Queries `NetworkStatsManager` in single-pass windows via `NetworkStatsDataSource`.
- **Storage:** Local SQLite (`UsageHistoryDb`) for multi-tier traffic history and Jetpack DataStore (`UserPreferencesRepository`) for preferences.
- **Architecture:** Single `:app` module using Jetpack Compose, MVVM, Kotlin Coroutines/Flow, and a lightweight `AppContainer` (`ARCHITECTURE.md`).
- **UI Language:** English-only (`values/strings.xml`).

---

## Requirements & Permissions

- **OS:** Android 10 (API level 29) or higher.
- **Permissions:**
  - `PACKAGE_USAGE_STATS` (*Usage Access*): Required to read per-app mobile and Wi-Fi statistics.
  - `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (*Recommended*): Helps background `WorkManager` history and widget updates run reliably.
  - `INTERNET` / `ACCESS_NETWORK_STATE`: Used only to check GitHub Releases for app updates (can be disabled in Settings).

---

## Building from Source & Forking

### Prerequisites
- **JDK 21** (configured via Gradle toolchain)
- **Android SDK Platform 37** (`compileSdk = 37`, `minSdk = 29`)

### Build & Verify
```bash
git clone https://github.com/G0DBeasT/bytemonitor_lab.git
cd bytemonitor_lab
./gradlew testDebugUnitTest lintDebug assembleDebug
```

To build a release APK locally:
```bash
./gradlew assembleRelease
```
- If `local.properties` or `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD` environment variables are not set, Gradle produces an **unsigned** release APK.
- If you fork ByteMonitor and publish your own builds, update `applicationId` in `app/build.gradle.kts` and the repository URL in `ReleaseChangelogParser.kt` and `SettingsScreen.kt`.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the pull request checklist and [ARCHITECTURE.md](ARCHITECTURE.md) for module details.

---

## License

This project is licensed under the **GNU General Public License v3.0 (GPLv3)**. See [LICENSE](LICENSE) for details.

### Notice & Attribution
ByteMonitor is free and open-source software licensed under GPLv3. It is derived from [ByteMonitor](https://github.com/G0DBeasT/bytemonitor_lab) by G0DBeasT and [FlowMeter](https://github.com/TheGodbeast9999/FlowMeter) by TheGodbeast9999, both licensed under the GNU General Public License v3.0. In accordance with Section 5 of the GNU General Public License v3.0, prominent notices are carried stating that this work contains modifications and respects all upstream licenses.
