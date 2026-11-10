"""Parity guards between the browser preview and the real Compose app.

Every rule here encodes something that was verified against the Kotlin source
(app/src/main/java/com/godbeast/datamonitor/...), the resource files
(app/src/main/res/values/strings.xml, app/build.gradle.kts) or the MD3 scheme
(ui/theme/Theme.kt). If a refactor changes either side, this test fails instead
of letting the preview silently drift back into invented UI.

Not covered (cannot be, by construction — see preview/README.md): font metrics,
Material You dynamic color, AMOLED on real OLED black, motion nuance, and the
behaviour of live data. The widget gallery cards are deliberately the app's own
hardcoded mocks.
"""

import re
import unittest
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parent.parent
PREVIEW = ROOT / "preview"
JS = (PREVIEW / "app.js").read_text()
DATA = (PREVIEW / "data.js").read_text()
CSS = (PREVIEW / "styles.css").read_text()
HTML = (PREVIEW / "index.html").read_text()
README = (PREVIEW / "README.md").read_text()

STRINGS = {
    el.attrib["name"]: (el.text or "").replace("\\'", "'")
    for el in ElementTree.parse(ROOT / "app/src/main/res/values/strings.xml").getroot()
}
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def css_block(marker, closing_offset):
    start = CSS.index(marker)
    end = CSS.index("\n}", start)
    return CSS[start:end + closing_offset]


def css_vars(block):
    return {m.group(1): m.group(2).strip().lower()
            for m in re.finditer(r"(--[a-z0-9-]+)\s*:\s*([^;]+);", block)}


ROOT_BLOCK = css_block(":root {", 2)
DARK_BLOCK = css_block('html[data-theme="dark"] {', 2)
AMOLED_BLOCK = css_block('html[data-amoled="true"] {', 2)
ROOT_VARS = css_vars(ROOT_BLOCK)
DARK_VARS = css_vars(DARK_BLOCK)
AMOLED_VARS = css_vars(AMOLED_BLOCK)


class NoInventedFurnitureTest(unittest.TestCase):
    """UI that does not exist in the app must not exist in the preview."""

    def test_no_top_app_bar(self):
        self.assertNotIn("renderTopbar", JS)
        self.assertNotIn('id="topbar"', HTML)
        self.assertNotIn(".topbar {", CSS)
        self.assertNotIn(".topbar-title", CSS)

    def test_no_preview_chrome(self):
        for token in ("preview-chrome", "chrome-btn", "chrome-ico", "chromeTheme",
                      "chromeRestart", "chromeGit", "#chrome", "renderPreviewChrome"):
            self.assertNotIn(token, JS, token)
            self.assertNotIn(token, HTML, token)
            self.assertNotIn(token, CSS, token)

    def test_no_simulated_launcher(self):
        # The app pins widgets via AppWidgetManager; it has no fake launcher.
        for token in ("renderHomeScreenRoute", "initWidgetResize", "homeScreenRoute",
                      "hs-screen", "hs-list", "hs-hint", "close-homescreen",
                      "open-homescreen", "remove-homewidget"):
            self.assertNotIn(token, JS, token)
            self.assertNotIn(token, CSS, token)

    def test_no_chart_dimming_or_brightness_filters(self):
        # The app renders the selected bar in `secondary` at full strength and
        # never dims or filters other bars.
        self.assertNotIn(".chart-col.dim", CSS)
        self.assertNotIn("brightness(", CSS)


class ChartParityTest(unittest.TestCase):
    """UsageBarChart (ui/components/WeekChart.kt)."""

    def test_bars_have_full_height_pill_track(self):
        self.assertIn(".bar-track", CSS)
        self.assertIn('class="bar-track"', JS)
        self.assertIn("fillMaxHeight", (ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/components/WeekChart.kt").read_text())

    def test_empty_state_string_matches_resource(self):
        self.assertIn(STRINGS["msg_no_usage_recorded"], JS)

    def test_plot_height_matches_app(self):
        self.assertIn("height: 112px", CSS)
        self.assertIn(".height(112.dp)", (ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/components/WeekChart.kt").read_text())

    def test_axis_selection_colors_match_app(self):
        self.assertIn(".axis-slot.selected { color: var(--secondary); }", CSS)
        self.assertIn(".axis-slot.current { color: var(--on-surface); }", CSS)

    def test_selected_bar_uses_secondary(self):
        self.assertIn("--bar-color:${isSelected ? \"var(--secondary)\"", JS)


class ThemeParityTest(unittest.TestCase):
    """ui/theme/Theme.kt MD3 schemes."""

    LIGHT = {
        "--primary": "#0056d2",
        "--primary-container": "#d8e2ff",
        "--secondary": "#535e78",
        "--on-secondary-container": "#0f1b32",
        "--tertiary": "#006495",
        "--surface": "#fdfbff",
        "--on-surface": "#1a1b1e",
        "--surface-variant": "#e1e2ec",
        "--on-surface-variant": "#44474f",
        "--outline-variant": "#c4c6d0",
        "--sc-lowest": "#ffffff",
        "--sc-low": "#f7f6fa",
        "--sc": "#f3f3f7",
        "--sc-high": "#ededf2",
        "--sc-highest": "#e7e7ec",
    }
    DARK = {
        "--primary": "#afc6ff",
        "--primary-container": "#00419e",
        "--secondary": "#bbc7e4",
        "--on-secondary-container": "#d8e2ff",
        "--secondary-container": "#3b475f",
        "--tertiary": "#8fcdff",
        "--surface": "#1a1b1e",
        "--on-surface": "#e3e2e6",
        "--surface-variant": "#44474f",
        "--on-surface-variant": "#c4c6d0",
        "--outline-variant": "#3a3c42",
        "--sc-lowest": "#0c0d0f",
        "--sc-low": "#1a1b1e",
        "--sc": "#1e1f22",
        "--sc-high": "#252629",
        "--sc-highest": "#2f3033",
    }
    AMOLED = {
        "--bg": "#000000",
        "--surface": "#000000",
        "--sc": "#050505",
        "--sc-low": "#000000",
        "--sc-high": "#0f0f0f",
        "--sc-highest": "#141414",
    }

    def test_light_scheme_matches_theme_kt(self):
        for token, value in self.LIGHT.items():
            self.assertEqual(ROOT_VARS.get(token), value, token)

    def test_dark_scheme_matches_theme_kt(self):
        for token, value in self.DARK.items():
            self.assertEqual(DARK_VARS.get(token), value, token)

    def test_amoled_scheme_matches_theme_kt(self):
        for token, value in self.AMOLED.items():
            self.assertEqual(AMOLED_VARS.get(token), value, token)


class GaugeParityTest(unittest.TestCase):
    """UsageSemiGauge (ui/components/WeekChart.kt)."""

    def test_normal_gauge_geometry(self):
        self.assertIn("width: 68px", CSS)
        self.assertIn("height: 38px", CSS)
        self.assertIn("const GAUGE_RADIUS = 31", JS)
        self.assertIn("M3 34 A${GAUGE_RADIUS} ${GAUGE_RADIUS} 0 0 1 65 34", JS)
        self.assertIn("stroke-width: 6", CSS)

    def test_compact_gauge_geometry(self):
        self.assertIn(".gauge { width: 60px; height: 34px; }", CSS)

    def test_gauge_colors_derive_from_primary(self):
        # down = 38% toward white (light), primary (dark); up = primary (light),
        # 30% toward black (dark) — via color-mix on --primary, not fixed hexes.
        self.assertIn("--gauge-down: color-mix(in srgb, var(--primary) 62%, #ffffff);", CSS)
        self.assertIn("--gauge-up: color-mix(in srgb, var(--primary) 70%, #000000);", CSS)
        self.assertIn("var(--gauge-down)", CSS)
        self.assertIn("var(--gauge-up)", CSS)


class SummaryRowParityTest(unittest.TestCase):
    """HomeScreen summary row: download · upload · gauge · mobile · Wi-Fi."""

    def test_five_cells_in_app_order(self):
        row = JS[JS.index("function homeStatsRow"):JS.index("/* App breakdown")]
        positions = [
            row.index('class="stat-item" data-stat="download"'),
            row.index('class="stat-item" data-stat="upload"'),
            row.index("${usageGauge(totals)}"),
            row.index('class="stat-item" data-stat="mobile"'),
            row.index('class="stat-item" data-stat="wifi"'),
        ]
        self.assertEqual(positions, sorted(positions))

    def test_download_and_upload_icon_tints(self):
        # download = primary @ 55%, upload = primary (HomeScreen.kt)
        self.assertIn(".stat-ico.down { color: color-mix(in srgb, var(--primary) 55%, transparent); }", CSS)
        self.assertIn(".stat-ico.up { color: var(--primary); }", CSS)


class BottomNavParityTest(unittest.TestCase):
    """MainScreen bottom NavigationBar."""

    def test_surface_container_background_and_hairline(self):
        self.assertIn("background: var(--sc);", CSS)
        self.assertIn("border-top: 1px solid color-mix(in srgb, var(--outline-variant) 28%, transparent);", CSS)

    def test_icons_and_labels(self):
        self.assertIn(".nav-pill svg { width: 20px; height: 20px; }", CSS)
        self.assertIn("font-size: 10.5px;", CSS)
        self.assertIn(".nav-item.active .nav-label { font-weight: 800; color: var(--on-surface); }", CSS)


class SettingsParityTest(unittest.TestCase):
    """SettingsScreen section and row strings."""

    def test_sections_match_resources(self):
        for key in ("settings_section_appearance", "settings_section_refresh",
                    "settings_section_widget", "settings_section_about"):
            self.assertIn(STRINGS[key], JS, key)

    def test_rows_match_resources(self):
        for key in ("settings_app_theme", "settings_material_you", "settings_accent_color",
                    "settings_amoled_mode", "settings_live_refresh", "title_homescreen_widgets",
                    "settings_auto_check_updates", "settings_check_updates",
                    "settings_version_label", "settings_repo_link"):
            self.assertIn(STRINGS[key], JS, key)

    def test_refresh_group_between_appearance_and_widget(self):
        i_app = JS.index('settingsGroup("Appearance"')
        i_ref = JS.index('settingsGroup("Refresh"')
        i_wid = JS.index('settingsGroup("Home Widget"')
        i_abt = JS.index('settingsGroup("About"')
        self.assertLess(i_app, i_ref)
        self.assertLess(i_ref, i_wid)
        self.assertLess(i_wid, i_abt)

    def test_version_matches_gradle(self):
        name = re.search(r'val appVersionName = "([^"]+)"', GRADLE).group(1)
        code = re.search(r"versionCode = (\d+)", GRADLE).group(1)
        self.assertIn(f"{name} ({code})", JS)


class WidgetGalleryParityTest(unittest.TestCase):
    """WidgetsScreen + WidgetPreviewWidgets: the gallery shows app mocks."""

    def test_all_three_widgets_present(self):
        for key in ("title_daily_usage_widget", "title_monthly_usage_widget",
                    "title_todays_data_widget"):
            self.assertIn(STRINGS[key], DATA, key)

    def test_widget_size_lines_match_resources(self):
        for key in ("desc_daily_usage_widget_size", "desc_monthly_usage_widget_size",
                    "desc_todays_data_size"):
            self.assertIn(STRINGS[key], DATA, key)

    def test_update_interval_options_match_app(self):
        # ui/screens/WidgetsScreen.kt intervalOptions
        self.assertIn("[0, 15, 30, 60, 120, 360, 720, 1440]", JS)

    def test_gallery_mock_values_match_app(self):
        # WidgetPreviewWidgets.kt / WidgetsScreen.kt hardcode these.
        self.assertIn("2.4 GB", JS)   # daily mock total
        self.assertIn("20261110", JS)  # heatmap seed


class StringsParityTest(unittest.TestCase):
    """Literal strings in the preview that exist as app resources."""

    def test_onboarding_strings(self):
        for key in ("title_welcome", "msg_onboarding_desc", "btn_get_started",
                    "btn_skip_for_now", "label_usage_access", "desc_usage_access",
                    "label_notifications", "desc_notifications",
                    "label_battery_optimization", "desc_battery_optimization",
                    "label_granted", "btn_grant"):
            self.assertIn(STRINGS[key], JS, key)

    def test_usage_empty_states(self):
        self.assertIn(STRINGS["msg_no_usage_recorded"], JS)
        self.assertIn(STRINGS["msg_no_usage_data"], JS)

    def test_usage_filters(self):
        for key in ("filter_daily", "filter_monthly", "filter_custom",
                    "filter_both", "filter_mobile_only", "filter_wifi_only"):
            self.assertIn(STRINGS[key], JS + DATA, key)
        # The app renders label_total_usage uppercased.
        self.assertIn(STRINGS["label_total_usage"].upper(), JS)

    def test_route_titles(self):
        self.assertIn(STRINGS["title_homescreen_widgets"], JS)
        self.assertIn(STRINGS["title_system_data_usage"], JS)


if __name__ == "__main__":
    unittest.main()
