# Contributing to ByteMonitor

Thank you for your interest in contributing to **ByteMonitor**! ByteMonitor is a 100% offline, privacy-first Android data-usage monitor licensed under GPLv3.

## Code of Conduct

This project is governed by the [Contributor Covenant Code of Conduct](CODE_OF_CONDUCT.md). By participating, you are expected to uphold this code.

## Prerequisites
- Android Studio (latest stable) or CLI with JDK 17+ (JDK 21 used in CI)
- Android SDK Platform 37 (`compileSdk = 37`, `minSdk = 29`)

## Local Setup
1. Fork the repo and create your branch from `master`:
   ```bash
   git clone https://github.com/<your-username>/bytemonitor_lab.git
   cd bytemonitor_lab
   ```
2. Run unit tests, lint, and build the debug APK:
   ```bash
   ./gradlew testDebugUnitTest lintDebug assembleDebug
   ```
3. (Optional) Configure release signing in `local.properties` or via `RELEASE_STORE_*` environment variables (never commit `local.properties` or keystores).

## Architecture & Coding Guidelines
- **Layered Structure:** Keep `NetworkStatsManager` queries in `data/network/`, calendar/bucket math in `domain/chart/`, SQLite persistence in `data/history/`, and Compose UI rendering in `ui/`. See [ARCHITECTURE.md](ARCHITECTURE.md).
- **Offline & FOSS First:** Never add analytics, crash telemetry, or proprietary Play Services SDKs.
- **UI Invariants:** Graphs use clean stacked pill bars with zero dotted baselines or zero-usage dots, and continuous 1:1 horizontal panning.
- **File Size Discipline:** Keep files focused (ideally under ~350–400 lines) and extract shared helpers instead of copy-pasting across screens or ViewModels.

## Reporting Bugs & Suggesting Enhancements
- Search existing issues before opening a new one.
- Use the provided GitHub issue templates for bug reports and feature requests.

## Pull Request Checklist
- [ ] `./gradlew testDebugUnitTest lintDebug assembleDebug` passes locally.
- [ ] New domain or database logic includes unit tests under `app/src/test/`.
- [ ] No hardcoded user paths, secrets, or proprietary dependencies introduced.

## License

By contributing to ByteMonitor, you agree that your contributions will be licensed under the project's [GNU General Public License v3.0 (GPLv3)](LICENSE).
