# ByteMonitor

<p align="center">
  <img src="app/src/main/ic_launcher-playstore.png" width="128" height="128" alt="ByteMonitor Logo">
</p>

<p align="center">
  <b>Privacy-first mobile and Wi-Fi data usage analytics for Android.</b><br>
  Track network consumption, inspect per-app history, run speed tests, and keep home screen widgets updated without ongoing tracking notifications.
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

- **GitHub Releases:** Download the signed universal APK directly from [Releases](https://github.com/G0DBeasT/bytemonitor_lab/releases/latest).
- **In-App Updates:** ByteMonitor checks GitHub Releases for new versions, displays an optional update notification and top home-screen banner, and lets you download and install updates via Android's standard system package installer.
- **Obtainium:** Add `https://github.com/G0DBeasT/bytemonitor_lab` in [Obtainium](https://github.com/ImranR98/Obtainium) for automatic release tracking.

---

## Key Features

- **Notification-Free Tracking:** Uses battery-friendly `WorkManager` jobs (`UsageHistoryWorker` and `WidgetUpdateWorker`) with no permanent/ongoing foreground-service notification.
- **Interactive Activity Charts:** Inspect **Today, Week, Month, Year, or Custom** periods with automatic bucketing (hourly, daily, weekly, monthly), sideways period swiping, and a single-row summary (**Download · Upload · Semi Gauge · Mobile · Wi-Fi**).
- **Per-App Breakdown** — Tap a chart bar to narrow the list to that period. Use the search icon to the left of the date above the app list to type the beginning of an app name or a package prefix like `com.google`. Results keep their usage order for the selected network. Tap × to close search and restore the full list. Tap an app for its timeline.
- **Network, Cellular & Speed Test Tools:** Inspect active Wi-Fi/network details, nearby cellular tower info, and run multi-stream internet speed tests (powered by Cloudflare's `speed.cloudflare.com` edge).
- **Speed test history** — Open the history icon in Speed Test to see the last 20 completed tests across all networks on this device. Filter by Mobile or Wi-Fi, tap a result to see latency, jitter and data used in MB, or swipe right to delete that test. Data used counts the test payload, including warm-up traffic. Carrier totals may include extra network overhead.
- **Multi-Tier Local History & Backups:** Stores packed per-app hourly usage in local SQLite for 5 years and long-term totals indefinitely, with manual `.bmarchive` export/import and automatic local backups.
- **Home Screen Widgets:** Pin theme-aware **Daily Usage**, **Monthly Usage**, and **Usage Ring** widgets from **Settings → Home Widget**.
- **Material 3 Expressive UI:** Curated Light & Dark color palettes with optional **AMOLED** pitch-black dark mode.
- **Privacy First:** No telemetry, no ads, and no analytics. Usage history stays strictly on your device; network requests are only made when checking GitHub Releases for app updates or when you run a Speed Test.

---

## Technical Overview

- **Network Sampling:** Queries `NetworkStatsManager` in single-pass windows via `NetworkStatsDataSource`.
- **Storage:** Local SQLite (`UsageHistoryDb`) for multi-tier traffic history and Jetpack DataStore (`UserPreferencesRepository`) for preferences.
- **Architecture:** Single `:app` module using Jetpack Compose, MVVM, Kotlin Coroutines/Flow, and a lightweight `AppContainer` ([ARCHITECTURE.md](ARCHITECTURE.md)).
- **UI Language:** English-only (`values/strings.xml`).

---

## Requirements & Permissions

- **OS:** Android 10 (API level 29) or higher.
- **Permissions:**
  - `PACKAGE_USAGE_STATS` (*Usage Access*): Required to read per-app mobile and Wi-Fi statistics.
  - `QUERY_ALL_PACKAGES`: Used to resolve installed app names and icons in the per-app usage breakdown.
  - `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (*Recommended*): Helps background `WorkManager` history and widget updates run reliably.
  - `INTERNET` / `ACCESS_NETWORK_STATE`: Used for GitHub Releases update checks/downloads and on-demand Speed Tests (`speed.cloudflare.com`).
  - `ACCESS_WIFI_STATE`, `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`, `READ_PHONE_STATE` (*Optional, requested on demand*): Used only on the Network Info and Cell Info screens to display Wi-Fi SSID and cellular signal/tower details.
  - `POST_NOTIFICATIONS` / `REQUEST_INSTALL_PACKAGES` (*Optional*): Used for optional new-release notifications and launching Android's package installer when you choose to install an in-app update.

---

## Building from Source

### Prerequisites
- **JDK 21** (configured via Gradle toolchain)
- **Android SDK Platform 37.1** (`targetSdk = 37`, `minSdk = 29`)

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
- If `local.properties` or `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD` environment variables are not set, Gradle produces an **unsigned** release APK (never falling back to the debug key).
- If you fork ByteMonitor and publish your own builds, update `applicationId` in `app/build.gradle.kts` and the repository URL in `ReleaseChangelogParser.kt`, `UpdateScreen.kt`, and `SettingsScreen.kt`.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the pull request checklist and [ARCHITECTURE.md](ARCHITECTURE.md) for module details.

---

## License

This project is licensed under the **GNU General Public License v3.0 (GPLv3)** by [G0DBeasT](https://github.com/G0DBeasT). See [LICENSE](LICENSE) for details.
