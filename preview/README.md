# ByteMonitor — Interactive UI Preview

A browser-based rendering of the ByteMonitor Android UI, rewritten so every
value in it is traceable to the Kotlin / resource source. It exists so the
screens can be clicked through without an emulator — **it is not a simulator,
and it is not a sketch of what the app could look like.** Where the app does
something awkward, this preview reproduces that on purpose.

> The real application is the Compose source in `app/src/main/java/...`.
> This folder contains mock data and a browser re-implementation; it does not
> compile, run, or ship any app code. The numbers are synthetic.

## Run it

```bash
# From the repository root:
python3 preview/serve.py
# open http://localhost:8000
```

No build step or third-party dependencies. `serve.py` uses Python's standard
library and sends **no-cache/no-store** headers for HTML, CSS and JavaScript,
ignores stale conditional-request validators, and asks the browser to clear
cached copies of the preview origin when the current document loads. Asset
URLs are versioned as well. If replacing an already-running plain
`http.server`, stop that old process first, then start `serve.py` on the same
port.

The current document identifies itself as `preview build 20261110-04` in the
page title/caption and sends an `X-Preview-Build` response header.

## How parity is enforced

`tests/test_preview_parity.py` (run it, don't trust it blindly) encodes the
values that were verified against the source:

- **No invented furniture.** No top app bar on the tab screens (the real app
  has none), no preview chrome, no fake launcher, no bar dimming/brightness —
  selected bars are `secondary`, like `UsageBarChart`.
- **Strings** come from `res/values/strings.xml` (onboarding, settings,
  widgets, usage, empty states, route titles).
- **Theme tokens**: light / dark / AMOLED hex values match `ui/theme/Theme.kt`.
- **Chart**: 112dp plot, full-height pill tracks (`onSurface` @ 4%), axis
  colors for selected/current bars, `msg_no_usage_recorded` for the empty
  state, 50%-alpha ceiling label.
- **Gauge**: 68×38 (compact 60×34), stroke 6, radius 31, `M3 34 A31 31 0 0 1
  65 34`, colors derived from `--primary` exactly like `UsageSemiGauge`'s
  38%-to-White / 30%-to-Black lerps.
- **Summary row**: Download · Upload · gauge · Mobile · Wi-Fi, download icon =
  primary @ 55%, upload = primary.
- **Bottom navigation**: `surfaceContainer`, 1px `outlineVariant` 28% hairline,
  20dp icons, 10.5sp labels (ExtraBold when selected).
- **Version**: `2.4.0 (42)` is read from `app/build.gradle.kts`.

Approximate or impossible to replicate in a browser, on purpose or by
limitation:

| Area | Reality in the app | Why the preview differs |
| --- | --- | --- |
| Typeface | Roboto + Android's font stack | Uses Roboto from Google Fonts with system fallback; letter metrics differ slightly |
| Pixels vs dp | `dp`/`sp` | 1px ≈ 1dp at this size; not density-aware |
| Material You | Dynamic color from wallpaper | Uses the HSV-derived accent approximation in `applyTheme()` |
| Widget gallery | The app renders **hardcoded mocks** (daily "2.4 GB", seeded heatmap 20261110, 65% ring) — the pinned widgets are live bitmaps | The browser shows the same mocks, including the same hardcoded values; the live bitmap widgets cannot be rendered in HTML |
| Heatmap cells | `kotlinx.random.Random(20261110)` XorWow | Same seed, rule and distribution, but a `mulberry32` stream — cell pattern is not byte-identical, by construction |
| Dialogs | `AlertDialog` / `ModalBottomSheet` | Same content, browser-styled sheets |
| Motion | Compose springs / tweens | CSS easings; close, not identical |
| Status bar | The system's | Decorative 9:41 bar; it is not part of the app |
| Live data | Real traffic via `LiveRefreshEffect` | Synthetic series that grows the current bucket every refresh interval (default 3s, configurable in Settings → Refresh) |
| Edge-to-edge, haptics, real launcher pin flow | Android platform behavior | Not simulated; the Add button shows a toast, like `pinWidget()` showing the launcher confirmation |

One known app-side quirk, mirrored out of honesty: the **Today's Data Widget**
gallery card is hardcoded (65% ring, "2.4 GB"), while the pinned widget itself
draws a *full* cyan ring with the live day total (`drawRing()` in
`DailyUsageWidget.kt`). The preview shows the gallery card exactly as the app
does; it is not a bug in the preview.

## What is reproduced

| Preview screen | Source of truth |
| --- | --- |
| Onboarding / permissions wizard | `ui/screens/OnboardingScreen.kt` |
| Home: network-activity chart at the top, period + network filters, one summary line (Download · Upload · compact semi gauge · Mobile · Wi-Fi), app breakdown | `ui/screens/HomeScreen.kt`, `ui/components/WeekChart.kt` |
| App Usage: **Total Usage** card with the period + network chips permanently on it (same chips as the Home graph), date navigation, expandable per-app rows | `ui/screens/AppUsageScreen.kt`, `ui/components/GraphFilterChip.kt` |
| Settings: **Appearance / Refresh / Home Widget / About**, Material You, AMOLED, accent color, live-refresh interval, repository link, no English-only violations, no fake footer | `ui/screens/SettingsScreen.kt`, `ui/components/SettingsRows.kt` |
| Widget gallery: 3 widgets — Daily Usage Widget (hour bars), Monthly Usage Widget (one square per day, 28/29/30/31), Today's Data Widget (2×2 cyan ring) — all shown exactly as the app's hardcoded gallery mocks, with the app's "Update Interval" row (default 30 min, 0/15/30/60/120/360/720/1440) | `ui/screens/WidgetsScreen.kt`, `ui/components/WidgetPreviewWidgets.kt` |
| Theme engine: Light / Dark / System, Material You, AMOLED, custom accent | `ui/theme/Theme.kt` |
| Bottom navigation (no top bar on tabs), widgets screen top app bar, system-apps top app bar, dialogs | `ui/screens/MainScreen.kt`, `WidgetsScreen.kt` |

## Interactions worth trying

- **Onboarding** — grant permissions one by one, then *Get Started*.
  Notifications are **optional** (occasional alerts only) and never block
  onboarding — the app shows **no permanent/ongoing notification** of any kind.
  (There is no "replay" button; the flow shows once at first launch, like the
  app.)
- **Density** — compact Material 3 scale (12px screen gutter, ~10dp card
  spacing, 24dp corner radii, smaller type) so the chart gets the plot width.
- **Home** — the graph sits at the top of the screen.
  - **Quiet auto-refresh (no indicator)**: every refresh interval (default
    3s, Settings → Refresh) a little traffic lands in the current bucket and
    the bar **glides** to its new height (CSS height transition) while the
    summary numbers and app list update in place — no full re-render, no
    flicker, and **no LIVE badge** anywhere.
  - **Entrance** (bars rising + gauge filling) plays **only** when you open
    the app, change the period, or switch Wi-Fi / Mobile / Both — never on a
    live tick or a bar tap.
  - **Period dropdown**: Today / Week / Month / Year / Custom — no "This …"
    wording. The chip is sized exactly to its longest option and has no
    trailing arrow; the selected menu row is a Material 3 tonal block (no
    check mark).
  - **Full calendar frame, always**: every period draws its complete axis up
    front — 24 hourly slots for a day, Sunday → Saturday for a week, all
    28/29/30/31 days for a month, January → December for a year. Slots that
    have not happened yet stay empty; the frame never grows.
  - **Chips**: the period chip on the left, the network chip on the right
    edge of the graph. **Network dropdown**: Both / Mobile / Wi-Fi. It drives
    the bars, the summary row *and* the app list.
  - **Navigation**: `‹` / `›` arrows, or swipe the graph sideways, to walk to
    previous days, weeks, months and years. Bars are thin pills (6px on dense
    ranges, up to 18px on sparse ones) on full-height pill tracks, exactly
    like `UsageBarChart`.
  - **Custom** is always **one bar per day**. Four months fit one graph;
    longer ranges keep that density and **scroll freely sideways**, with the
    month name printed on the 1st of each month.
  - **Summary row**: Download · Upload · compact semi gauge · Mobile · Wi-Fi,
    on one line. The gauge is compact (68×38, 60×34 on narrow phones), uses
    two shades derived from the primary color. Inside the arc the number is
    centred with its unit (KB / MB / GB / TB) on the line below, resting just
    above the arc's base line; no "Total" caption. Long values shrink to fit
    the chord rather than overflowing.
  - **App breakdown**: follows the chart — the whole period by default, or
    the exact bucket you tap on a bar (tap again to clear).
- **Usage** — the summary card is titled **Total Usage** and carries the
  **period** (Daily / Monthly / Custom) and **network** (Both / Mobile Only /
  Wi-Fi Only) chips permanently at its top, with the date navigation right
  below. Step through dates, expand an app row, or open *System apps*. When a
  window has no usage, the screen shows *No usage data found for the selected
  filter.* exactly like the app.
- **Settings** — Appearance (theme, Material You, accent, AMOLED — AMOLED is
  only shown in dark mode, like the app), Refresh (live-refresh interval),
  Home Widget (opens the gallery), About (repo link, auto update check,
  check for updates, version). The app is **English-only**; there is no
  Language option, and no fake footer.
- **Widgets** — Settings → *Home Widget* opens the widget gallery.

## Design tokens

Colors, radii, typography scale and elevation mirror `ui/theme/Theme.kt`
(MD3 light/dark schemes, `surfaceContainerLow` cards at 24dp/20dp radius,
AMOLED overrides, and the same HSV-derived custom accent scheme). Gauge colors
are `color-mix`es of `--primary` matching `UsageSemiGauge`'s lerp math.

Fonts: Roboto (falls back to the system UI font when offline).

## Verifying

```bash
python3 -m unittest discover -s tests
```

The suite covers both the Compose/source-side contracts and the preview
parity rules above (`tests/test_preview_parity.py`). If you change the app,
change the preview and the parity test in the same commit.
