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
| Home: Today's usage, period-selectable bar chart, This month | `ui/screens/HomeScreen.kt`, `ui/components/WeekChart.kt` |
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
- **Home** — the chart period dropdown (Today / This Week / This Month / This
  Year / Custom) re-buckets the bars: hours, days, weeks or months depending on
  the span. Every bucket is always drawn inside the card width — bars simply
  get thinner (22px down to ~5px) and the x-axis labels thin out, so a 24-hour
  day and a 12-month year are both fully visible with no sideways scrolling.
  Custom opens a date-range picker. Switch
  the metric between Combined / Wi-Fi / Mobile; tap a bar to jump into App Usage
  for that day.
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
(MD3 light/dark schemes, `surfaceContainerLow` cards at 32dp/24dp radius,
AMOLED overrides, and the same HSV-derived custom accent scheme).

Fonts: Roboto (falls back to the system UI font when offline).
