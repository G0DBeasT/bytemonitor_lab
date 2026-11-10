# ByteMonitor — Interactive UI Preview

A faithful, browser-based recreation of the ByteMonitor Android UI, built so the
Compose screens can be reviewed, clicked through and demoed without an emulator.

> This folder is a **design preview only**. The real application is the Kotlin /
> Jetpack Compose source in `app/src/main/java/...` and requires the Android SDK
> to build. All figures shown here are mock data.

## Run it

```bash
# From the repository root:
python3 preview/serve.py
# open http://localhost:8000
```

No build step or third-party dependencies. `serve.py` uses Python's standard
library and sends **no-cache/no-store** headers for HTML, CSS and JavaScript,
ignores stale conditional-request validators, and asks the browser to clear
cached copies of the preview origin when the current document loads. Asset URLs
are versioned as well. If replacing an already-running plain `http.server`,
stop that old process first, then start `serve.py` on the same port.

If an embedded browser panel still shows an older page after the server has
been replaced, start a fresh preview origin on another port and open that new
live preview:

```bash
python3 preview/serve.py --port 8001
```

The current document identifies itself as `preview build 20261110-01` in the
page title/caption and sends an `X-Preview-Build` response header.

## What is reproduced

| Preview screen | Source of truth |
| --- | --- |
| Onboarding / permissions wizard | `ui/screens/OnboardingScreen.kt` |
| Home: network-activity chart at the top, period + network filters, one summary line (Download · Upload · compact semi gauge · Mobile · Wi-Fi), app breakdown | `ui/screens/HomeScreen.kt`, `ui/components/WeekChart.kt` |
| App Usage: **Total Usage** card with the period + network chips permanently on it (same chips as the Home graph), date navigation, expandable per-app rows, system apps. No filter button in the app bar | `ui/screens/AppUsageScreen.kt`, `ui/components/GraphFilterChip.kt` |
| Settings: Appearance / Home Widget / About only. **English-only** (no Language option), **no Privacy Policy / Terms / Open Source Licenses pages**, and the About section's first row is the repository web link. No app-icon / version / tagline footer. Monitoring is permanent and **notification-free**, day resets at 12 AM, month starts on the 1st | `ui/screens/SettingsScreen.kt`, `ui/components/SettingsRows.kt` |
| Widget gallery (2 widgets): daily hour-graph + GitHub-style monthly grid with **exactly one blue square per day** (28/29/30/31, count follows the month). Previews are **fixed at default size** in the gallery; on the simulated **home screen** (⌂ button) they are **drag-resizable** and reflow live. Both follow the light/dark/AMOLED theme | `ui/screens/WidgetsScreen.kt`, widget layouts |
| Theme engine: Light / Dark / System, Material You, AMOLED, custom accent | `ui/theme/Theme.kt` |
| Bottom navigation, top app bar, screen transitions, dialogs | `ui/screens/MainScreen.kt` |

## Interactions worth trying

- **Onboarding** — grant permissions one by one, then *Get Started*; use
  *Replay intro* in the top bar to see it again. Notifications are **optional**
  (occasional alerts only) and never block onboarding — the app shows **no
  permanent/ongoing notification** of any kind.
- **Density** — the whole UI uses a compact Material 3 scale (12px screen
  gutter, 10px card spacing, 24px corner radii, smaller type) so the chart gets
  the maximum plot width.
- **Home** — the graph sits at the top of the screen.
  - **Quiet auto-refresh (no indicator)**: every ~2.5s a little traffic lands in
    the current bucket and the bar **glides** to its new height (CSS height
    transition) while the summary numbers and app list update in place — no full
    re-render, no flicker, and **no LIVE badge or any other live indicator** on
    any screen. The header keeps only the period + network (Both / Mobile /
    Wi-Fi) chips, exactly as before. Mirrors the app's `LiveRefreshEffect` +
    Settings → **Refresh** (default 3s, only while visible).
    The grow-from-zero **entrance** (bars rising + gauge filling) plays **only** when
    you open the app, change the period, or switch Wi-Fi / Mobile / Both — it never
    replays on a live tick or a bar tap, so the graph stays calm while it updates.
  - **Period dropdown**: Today / Week / Month / Year / Custom — no "This …"
    wording. The chip is sized exactly to its longest option and has no
    trailing arrow; the selected menu row is a Material 3 tonal block (no
    check mark).
  - **Full calendar frame, always**: every period draws its complete axis up
    front and bars fill their slots as time passes — 24 hourly slots for a
    day, **Sunday → Saturday** for a week, all 28/29/30/31 days for a month,
    and **January → December** for a year. Slots that have not happened yet
    stay empty; the frame never grows. Tick labels are sparse (every 4th
    hour, every 5th day) so the axis stays readable.
  - **Chips**: the period chip sits on the left, the network chip on the
    right edge of the graph. **Network dropdown**: Both / Mobile / Wi-Fi. It
    drives the bars, the summary row *and* the app list.
  - **Navigation**: `‹` / `›` arrows, or swipe the graph sideways, to walk to
    previous days, weeks, months and years. Every fixed period fits the card
    width — bars are thin pills (6px on dense ranges, 13–18px on sparse ones).
  - **Custom** is always **one bar per day**. Bar thickness and gaps scale so
    **four months fit a single graph**; longer ranges keep that density and
    **scroll freely sideways** (no arrow buttons), with the month name printed
    on the 1st of each month.
  - **Summary row**: all five cells sit side by side on one line in this order:
    **Download · Upload · semi gauge · Mobile · Wi-Fi**. The gauge is compact
    (68×38, 60×34 on narrow phones), uses two shades of blue (light = download,
    dark = upload). Inside the arc the **number is centred across** the
    semicircle with its **unit (KB / MB / GB / TB) on the line below**, the pair
    resting just above the arc's base line (not floating high in the curve) and
    fully inside the boundary, with no “Total” caption. Long values shrink to fit
    the circle's chord rather than overflowing.
  - **App breakdown**: follows the chart — the whole period by default, or the
    exact day/week/month/hour you tap on a bar (tap again to clear).
  - Custom opens a date-range picker.
- **Usage** — the summary card is titled **Total Usage** and carries the
  **period** (Daily / Monthly / Custom) and **network** (Both / Mobile Only /
  Wi-Fi Only) chips permanently at its top, with the date navigation right
  below — the same chip control, sizes and menus as the Home graph card, and no
  filter button in the app bar. Step through dates, expand an app row, or open
  *System apps*.
- **Settings** — change theme (System/Light/Dark), Material You, AMOLED and
  accent color; open the widget gallery from *Home Widget*; the About group links
  straight to **github.com/G0DBeasT/bytemonitor** (opens the repo in a new tab) and
  keeps Auto Update Check, Check for Updates and Version. The app is
  **English-only** — there is no Language option — and the Privacy Policy, Terms &
  Conditions and Open Source Licenses pages are gone, as is the app-icon /
  “Private by design” footer. Live monitoring, the 12 AM day rollover and the
  1st-of-month reset are permanent product defaults and are not shown as settings.
- **Widgets** — Settings → *Home Widget* opens the full-screen widget gallery.

## Design tokens

Colors, radii, typography scale and elevation mirror `ui/theme/Theme.kt`
(MD3 light/dark schemes, `surfaceContainerLow` cards at 24dp/20dp radius,
AMOLED overrides, and the same HSV-derived custom accent scheme). The gauge
uses `--gauge-light` / `--gauge-dark`, the light/dark pair of the accent blue
that `UsageSemiGauge` derives from `colorScheme.primary`.

Fonts: Roboto (falls back to the system UI font when offline).
