# ByteMonitor — Interactive UI Preview

A faithful, browser-based recreation of the ByteMonitor Android UI, built so the
Compose screens can be reviewed, clicked through and demoed without an emulator.

> This folder is a **design preview only**. The real application is the Kotlin /
> Jetpack Compose source in `app/src/main/java/...` and requires the Android SDK
> to build. All figures shown here are mock data.

## Run it

```bash
cd preview
python3 -m http.server 8000
# open http://localhost:8000
```

No build step, no dependencies — just `index.html`, `styles.css`, `app.js`,
`data.js`, `icons.js` and the app icon in `assets/`.

## What is reproduced

| Preview screen | Source of truth |
| --- | --- |
| Onboarding / permissions wizard | `ui/screens/OnboardingScreen.kt` |
| Home: network-activity chart at the top, period + network filters, download/upload · semi gauge · mobile/Wi-Fi row, app breakdown | `ui/screens/HomeScreen.kt`, `ui/components/WeekChart.kt` |
| App Usage: filters, date navigation, summary, expandable per-app rows, system apps | `ui/screens/AppUsageScreen.kt` |
| Plans: System Plans cards, App Limits, Firewall | `ui/screens/DataPlansScreen.kt` |
| Alerts History: category pills, empty states, clear history | `ui/screens/AlertsScreen.kt` |
| Settings: 6 groups, switches and pickers | `ui/screens/SettingsScreen.kt`, `ui/components/SettingsRows.kt` |
| Widget gallery (6 widget styles) | `ui/screens/WidgetsScreen.kt`, widget layouts |
| Theme engine: Light / Dark / System, Material You, AMOLED, custom accent | `ui/theme/Theme.kt` |
| Bottom navigation, top app bar, screen transitions, dialogs | `ui/screens/MainScreen.kt` |

## Interactions worth trying

- **Onboarding** — grant permissions one by one, then *Get Started*; use
  *Replay intro* in the top bar to see it again.
- **Density** — the whole UI uses a compact Material 3 scale (12px screen
  gutter, 10px card spacing, 24px corner radii, smaller type) so the chart gets
  the maximum plot width.
- **Home** — the graph sits at the top of the screen.
  - **Period dropdown**: Today / Week / Month / Year / Custom — no "This …"
    wording. *Year* is a **calendar year (Jan → Dec)**; a new year starts a
    fresh graph whose first bar is January only.
  - **Network dropdown**: Mobile and Wi-Fi / Mobile only / Wi-Fi only. It
    drives the bars, the summary row *and* the app list.
  - **Navigation**: `‹` / `›` arrows, or swipe the graph sideways, to walk to
    previous days, weeks, months and years. Every period fits the card width —
    bars are thin pills (6px on dense ranges, 13–18px on sparse ones) and the
    axis labels thin out.
  - **Summary row**: download · upload on the left, a semi circular gauge with
    two shades of blue (light = download, dark = upload) and the total in the
    middle, mobile · Wi-Fi on the right.
  - **App breakdown**: follows the chart — the whole period by default, or the
    exact day/week/month/hour you tap on a bar (tap again to clear).
  - Custom opens a date-range picker.
- **Usage** — toggle the filter icon in the app bar, change time and network
  filters, step through dates, expand an app row, open *System apps*.
- **Plans** — add/remove system plans, toggle limits, open App Limits,
  flip the Firewall (toast + blocked badges react).
- **Alerts** — filter categories, clear history and see the empty state.
- **Settings** — change theme (System/Light/Dark), Material You, AMOLED,
  accent color, icon size, language, reset time/day, speed unit; legal dialogs.
- **Widgets** — the widgets button on Home opens the full-screen gallery.

## Design tokens

Colors, radii, typography scale and elevation mirror `ui/theme/Theme.kt`
(MD3 light/dark schemes, `surfaceContainerLow` cards at 24dp/20dp radius,
AMOLED overrides, and the same HSV-derived custom accent scheme). The gauge
uses `--gauge-light` / `--gauge-dark`, the light/dark pair of the accent blue
that `UsageSemiGauge` derives from `colorScheme.primary`.

Fonts: Roboto (falls back to the system UI font when offline).
