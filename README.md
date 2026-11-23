# ByteMonitor: Data Usage Monitor

<p align="center">
  <img src="app/src/main/ic_launcher-playstore.png" width="128" height="128" alt="ByteMonitor Logo">
</p>

<p align="center">
  <b>Detailed data usage analytics for mobile and Wi-Fi.</b><br>
  Stay in control of your internet with precision and clarity.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%2010%2B-brightgreen.svg" alt="Android 10+">
  <img src="https://img.shields.io/badge/Language-Kotlin-blue.svg" alt="Kotlin">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4.svg" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/Design-Material%203-7b1fa2.svg" alt="Material 3">
  <img src="https://img.shields.io/badge/License-GPLv3-orange.svg" alt="GPLv3">
  <br><br>
  <a href="https://www.paypal.com/paypalme/G0DBeasT"><img src="https://img.shields.io/badge/Donate-PayPal-00457C.svg?logo=paypal&logoColor=white" alt="Donate with PayPal"></a>
</p>

---

## 📥 Download

Stay in control of your data by downloading ByteMonitor from GitHub:

<p align="center">
  <a href="https://github.com/G0DBeasT/bytemonitor/releases/latest">
    <img src="https://img.shields.io/github/v/release/G0DBeasT/bytemonitor?label=Download%20APK&style=for-the-badge&logo=github" alt="Download APK from GitHub">
  </a>
</p>

## 🚀 Key Features

*   **Notification-Free Tracking:** Usage monitoring never creates a permanent/ongoing notification or status-bar card. Ordinary, dismissible alerts are still allowed. Upgrading removes the old ByteMonitor usage card automatically, including on package replacement/boot before the main screen is opened.
*   **Home Screen Widgets:** Follow daily and monthly consumption directly from your home screen with 2 customizable widgets (Daily Usage and Monthly Usage).
*   **Activity Charts for Any Period:** The graph sits at the top of Home and the period is picked from one dropdown — **Today, Week, Month, Year or Custom** (no "This …" prefixes). The chart re-buckets automatically: hourly for a day, daily for a week or month, monthly for a year. **Year is a calendar year (January → December)**, so a new year begins a fresh graph whose first bar is January. Swipe the graph sideways or use the `‹` `›` arrows to walk back through previous days, weeks, months and years. Thin pill bars, a dotted baseline and thinned axis labels keep every period visible without horizontal scrolling.
*   **Period summary, GlassWire style:** below the graph, all five cells sit on one line in this order: **Download · Upload · compact semi gauge · Mobile · Wi-Fi**. The gauge uses two shades of blue (light = download, dark = upload) and shows only the numeric value + unit inside the arc (B/KB/MB/GB/TB), with no “Total” caption. The filter (Mobile and Wi-Fi / Mobile only / Wi-Fi only) drives the bars, the summary and the app list.
*   **App breakdown that follows the chart:** the app list under the summary shows the whole period by default and switches to a single day, week or month when you tap one of its bars — tap again to go back to the period.
*   **Local unlimited daily history, 5-year hourly drill-down:** a notification-free WorkManager recorder stores packed per-app hourly usage (Wi-Fi/mobile, download/upload) for five years, then rolls it into daily totals kept indefinitely. Tapped historical bars read the local archive first; Android supplies only the live current hour. First run backfills the totals Android still exposes.
*   **Usage Insight & Forecast:** Get projected data consumption forecasts based on your current habits.
*   **Modern Material 3 Expressive UI:** A fluid interface featuring **Material 3 Expressive** motion, curated Light & Dark theme palettes (e.g. Royal Azure, Aqua Mint, Emerald Gold, Midnight Amber), and **AMOLED** pitch-black dark mode.
*   **Privacy First:** 100% offline. No telemetry, no tracking—all network analysis and storage happen strictly on your device.

---

## 🛠 Technical Implementation

ByteMonitor is built using modern Android standards with a focus on performance and accuracy:

*   **Network Sampling:** Traffic analysis using `NetworkStatsManager` for per-app and total usage tracking.
*   **Background Processing:** Battery-friendly `WorkManager` scheduling keeps widgets fresh without a foreground service, expedited foreground worker, or permanent notification. Live chart refresh runs only while the relevant screen is visible.
*   **Upgrade Cleanup:** `ByteMonitorApplication`, boot/package-replacement handling, and background workers remove only the legacy usage notification ID/channels. Cleanup never cancels all notifications, so unrelated or future dismissible alerts are preserved.
*   **Home Screen Integration:** Lightweight background widget updates using `AppWidgetProvider` for usage stats.
*   **Reactive UI:** Built entirely with **Jetpack Compose** following **MVVM** architecture, utilizing Kotlin Coroutines and StateFlow for seamless data updates.
*   **Data Persistence:** Atomic storage of usage history and configuration using **Jetpack DataStore**.

---

## 📋 Requirements

*   **OS:** Android 10 (API level 29) or higher.
*   **Permissions Required:**
    *   `POST_NOTIFICATIONS`: Optional — only for occasional alerts, never a permanent notification.
    *   `PACKAGE_USAGE_STATS`: To accurately calculate per-app network consumption.
    *   **Battery Optimization**: Recommended to exclude ByteMonitor from battery restrictions for reliable background tracking.

---

## 📱 How to Use & Customize

1.  **Grant Permissions:** Follow the setup wizard to enable *Usage Access*. Notification permission is optional and is never needed for a permanent usage card.
2.  **View Usage:** Open ByteMonitor; there is no monitoring switch or Quick Settings tile to enable.
3.  **Add Home Screen Widgets:** Open **Settings → Home Widget** and choose from 2 customizable widgets (Daily Usage, Monthly Usage) to monitor stats directly from your launcher.
4.  **Personalize Appearance:**
    *   Select **App Theme** in Settings to choose between System, Light, and Dark modes, and pick from expressive curated palettes (Royal Azure, Aqua Mint, Emerald Gold, Midnight Amber).
    *   Toggle **AMOLED Mode** for pitch-black contrast on OLED/AMOLED screens.

---

## ❤️ Support the Project

If ByteMonitor helps you stay in control of your data, consider supporting its development! Developed and maintained by **G0DBeasT**.

### 💳 PayPal
<a href="https://www.paypal.com/paypalme/G0DBeasT" target="_blank">
  <img src="https://www.paypalobjects.com/webstatic/mktg/logo/pp_cc_mark_111x69.jpg" alt="Donate with PayPal" height="50">
</a>

---

## 📄 License

This project is licensed under the **GNU General Public License v3.0 (GPLv3)**. See the [LICENSE](LICENSE) file for details.

### Notice & Attribution
ByteMonitor is a modified derivative work originally based on [FlowMeter](https://github.com/TheGodbeast9999/FlowMeter), licensed under GPLv3. In accordance with Section 5 of the GNU General Public License v3.0, prominent notices are carried stating that this work has been modified by G0DBeasT.
