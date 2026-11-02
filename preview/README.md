# ByteMonitor — Interactive UI Preview

A faithful, browser-based recreation of the ByteMonitor Android UI, built so the
Compose screens can be reviewed, clicked through and demoed without an emulator.

> This folder is a **design preview only**. The real application is the Kotlin /
> Jetpack Compose source in `app/src/main/java/...` and requires the Android SDK
> to build. All figures shown here are mock data.

## Run it

```bash
cd preview
python3 serve.py 8000
# open http://localhost:8000
```

`serve.py` is a small wrapper around `http.server` that adds `no-store`
headers, so an edit on disk shows up on the next reload. Plain
`python3 -m http.server 8000` works too, but it sends no `Cache-Control` and
the browser may keep showing a cached `styles.css` / `app.js`.

No build step, no dependencies — just `index.html`, `styles.css`, `app.js`,
`data.js`, `icons.js` and the app icon in `assets/`.

## What is reproduced

| Preview screen | Source of truth |
| --- | --- |
| Onboarding / permissions wizard | `ui/screens/OnboardingScreen.kt` |
| Home: network-activity chart at the top, period + network filters, download/upload · semi gauge · mobile/Wi-Fi row, app breakdown | `ui/screens/HomeScreen.kt`, `ui/components/WeekChart.kt` |
| App Usage: filters, date navigation, summary, expandable per-app rows, system apps | `ui/screens/AppUsageScreen.kt` |
| Settings: Appearance / Home Widget / About groups, switches and pickers | `ui/screens/SettingsScreen.kt`, `ui/components/SettingsRows.kt` |
| Widget gallery: hourly day graph + month contribution heatmap | `ui/screens/WidgetsScreen.kt`, widget layouts |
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
    fresh graph with January filled and the rest of the year still to come.
  - **Network dropdown**: Both / Mobile / Wi-Fi. It drives the bars, the
    summary row *and* the app list.
  - **Both dropdowns** size themselves to their longest option ("Custom",
    "Mobile") so labels never truncate, carry no dropdown caret, and mark the
    active row with a Material 3 tonal block instead of a checkmark.
  - **Navigation**: `‹` / `›` arrows, or swipe the graph sideways, to walk to
    previous days, weeks, months and years. Every period fits the card width —
    bars are thin pills (6px on dense ranges, 13–18px on sparse ones) and the
    axis labels thin out.
  - **Complete axis, always**: the graph is laid out for the whole period from
    the start, not grown as time passes. A week is Sunday → Saturday, a day is
    all 24 hours, a month is all 28/29/30/31 days and a year is Jan → Dec. Slots
    that haven't happened yet stay empty — no bar, but the space is reserved.
  - **Summary row**: download · upload on the left, a semi circular gauge with
    two shades of blue (light = download, dark = upload) and the total in the
    middle, mobile · Wi-Fi on the right.
  - **App breakdown**: follows the chart — the whole period by default, or the
    exact day/week/month/hour you tap on a bar (tap again to clear).
  - **Custom** opens a date-range picker and always draws one bar per day.
    Up to four months is squeezed onto the card (bars and gaps shrink to fit);
    anything longer keeps its daily bars and scrolls horizontally, free-form,
    with no `‹` `›` steppers. Month names mark the 1st of each month.
- **Usage** — toggle the filter icon in the app bar, change time and network
  filters, step through dates, expand an app row, open *System apps*.
- **Settings** — change theme (System/Light/Dark), Material You, AMOLED,
  accent color, language; open the widget gallery from *Home Widget*; legal
  dialogs. The General group is gone by design: monitoring is always on, the
  month starts on the 1st and a new day begins at 12 AM, so there is nothing
  to configure.
- **Widgets** — Settings → *Home Widget* opens the full-screen widget gallery:
  - **Daily Usage Widget** draws today as a bar per hour, scaled to the busiest
    hour, with hours still to come left empty.
  - **Monthly Usage Widget** is a GitHub-style contributions grid: rounded
    squares, one per day of the month, weeks lined up under their weekday. The
    square carries more of the accent blue the more data that day used, and
    days yet to come are hollow. A Less → More legend spells out the ramp.
    Shades are ranked *against the month* rather than scaled by the month's
    peak, so the four steps stay distinct from the first day of the month (a
    ratio scale left a two-day month sitting entirely on the darkest step) and
    heavier days always land on a heavier step. Days within ~1 % of each other
    share a step rather than inventing a difference.

  Both widgets are theme-aware — they read their surface, ink and ramp from the
  same `--primary` / `--surface` / `--on-surface` tokens as the rest of the UI,
  so they follow light, dark, AMOLED, Material You and any custom accent
  instead of hard-coding colours.
  - **Resizable**: each graph widget opens at its default 4×2 and has a
    2×2 / 4×2 / 4×4 picker, mirroring the launcher. The layout re-formats per
    size rather than stretching: 2×2 halves the width and drops the hour axis
    (day graph) or the month caption and legend (heatmap), 4×4 adds a peak /
    busiest-day readout, and every size is checked in both themes. Sizes are
    held per widget, so changing one leaves the other alone.

## Design tokens

Colors, radii, typography scale and elevation mirror `ui/theme/Theme.kt`
(MD3 light/dark schemes, `surfaceContainerLow` cards at 24dp/20dp radius,
AMOLED overrides, and the same HSV-derived custom accent scheme). The gauge
uses `--gauge-light` / `--gauge-dark`, the light/dark pair of the accent blue
that `UsageSemiGauge` derives from `colorScheme.primary`.

Fonts: Roboto (falls back to the system UI font when offline).
