"""Every shared UI dimension must be identical in Kotlin and in the preview CSS.

Why this file exists
--------------------
The Compose app and `preview/` are two independent implementations of one design.
Their numbers used to live inline in each composable and each CSS rule, and they
silently drifted: the shipped APK drew a 52sp usage total against the preview's
36px, 24dp card padding against 18px, half-width chips with a dropdown arrow
against fitted chips with none. The screenshots looked like different apps.

All shared values now live in `ui/theme/UiMetrics.kt`. This test parses that file
and `preview/styles.css` and fails the moment a pair disagrees, so the drift is
caught in CI rather than on a user's phone.

A CSS `px` maps 1:1 to a Compose `dp` (or `sp` for type): the preview device is
drawed at a 390dp-wide logical viewport.
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
METRICS = ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/theme/UiMetrics.kt"
CSS = ROOT / "preview/styles.css"
JS = ROOT / "preview/app.js"


# --------------------------------------------------------------------------
# Kotlin metrics parser
# --------------------------------------------------------------------------
def parse_metrics(text):
    """`object ChipMetrics { val height = 30.dp }` -> {("ChipMetrics","height"): 30.0}"""
    text = re.sub(r"//[^\n]*", "", text)
    out = {}
    for obj, body in re.findall(r"object\s+(\w+)\s*\{(.*?)\n\}", text, re.S):
        for name, raw in re.findall(r"val\s+(\w+)\s*=\s*(\(?-?[\d.]+\)?)\s*\.\s*(?:dp|sp)\b", body):
            out[(obj, name)] = float(raw.strip("()"))
        for name, raw in re.findall(r"const\s+val\s+(\w+)\s*=\s*(\d+)", body):
            out[(obj, name)] = float(raw)
    return out


# --------------------------------------------------------------------------
# Tiny CSS parser: selector -> body, aware of @container / @media nesting
# --------------------------------------------------------------------------
def parse_css(text):
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.S)
    rules = []

    def walk(segment, context):
        i = 0
        while i < len(segment):
            brace = segment.find("{", i)
            if brace < 0:
                return
            selector = segment[i:brace].strip()
            depth = 1
            j = brace + 1
            while j < len(segment) and depth:
                if segment[j] == "{":
                    depth += 1
                elif segment[j] == "}":
                    depth -= 1
                j += 1
            body = segment[brace + 1:j - 1]
            if selector.startswith(("@container", "@media", "@supports")):
                walk(body, selector)
            elif not selector.startswith("@"):
                rules.append((selector, body, context))
            i = j

    walk(text, None)
    return rules


RULES = parse_css(CSS.read_text())
KT = parse_metrics(METRICS.read_text())


def css_bodies(selector, context=None):
    """Declaration blocks for an exact selector.

    `context=None` means TOP LEVEL only — it must not pick up the compact
    overrides nested inside `@container screen`, or the base value would be
    silently compared against the compact one.
    """
    return [
        body for sel, body, ctx in RULES
        if selector in [s.strip() for s in sel.split(",")]
        and (ctx is None if context is None else (ctx or "").startswith(context))
    ]


def prop(body, name):
    """Value of a declaration, or None. Last wins, like the cascade."""
    found = None
    for decl in body.split(";"):
        if ":" in decl:
            key, _, val = decl.partition(":")
            if key.strip() == name:
                found = val.strip()
    return found


def px(value):
    """'10.5px' / '.25px' / '-1.2px' -> float. Bare numbers allowed.

    Shorthand such as `4px 0` yields its first (vertical) component, so a
    symmetric `padding: 4px 0` can be compared against a Compose `vertical`.
    """
    if value is None:
        return None
    token = value.strip().split()[0] if value.strip() else ""
    m = re.fullmatch(r"(-?\d*\.?\d+)(?:px)?", token)
    return float(m.group(1)) if m else None


class MetricsFileTest(unittest.TestCase):
    def test_metrics_file_exists_and_is_populated(self):
        self.assertTrue(METRICS.is_file())
        self.assertGreater(len(KT), 80, "UiMetrics.kt should hold every shared dimension")

    def test_every_metric_object_is_represented(self):
        for obj in (
            "ChipMetrics", "ChipMenuMetrics", "UsageSummaryMetrics", "SettingsMetrics",
            "HomeSummaryMetrics", "GaugeMetrics", "DateNavMetrics",
        ):
            self.assertTrue(any(k[0] == obj for k in KT), obj)


class ParityTest(unittest.TestCase):
    """One row per shared dimension: Kotlin metric vs CSS declaration."""

    def check(self, obj, name, selector, declaration, context=None, css=None):
        key = (obj, name)
        self.assertIn(key, KT, f"{obj}.{name} missing from UiMetrics.kt")
        bodies = css_bodies(selector, context)
        self.assertTrue(bodies, f"no CSS rule for {selector!r} (context={context!r})")
        values = [px(prop(b, declaration)) for b in bodies]
        values = [v for v in values if v is not None]
        self.assertTrue(
            values,
            f"{selector!r} has no numeric {declaration!r} (context={context!r})",
        )
        expected = KT[key]
        actual = values[-1] if css is None else css
        self.assertAlmostEqual(
            expected, actual, places=3,
            msg=f"{obj}.{name} = {expected} but {selector} {declaration} = {actual}",
        )

    # ---------------- filter chip ----------------
    def test_chip_metrics(self):
        self.check("ChipMetrics", "height", ".filter-chip", "height")
        self.check("ChipMetrics", "corner", ".filter-chip", "border-radius")
        self.check("ChipMetrics", "fontSize", ".filter-chip", "font-size")
        self.check("ChipMetrics", "letterSpacing", ".filter-chip", "letter-spacing")
        self.check("ChipMetrics", "paddingH", ".filter-chip.fitted", "padding-inline")
        self.check("ChipMetrics", "gap", ".home-filters", "gap")

    def test_chip_menu_metrics(self):
        self.check("ChipMenuMetrics", "corner", ".dropdown", "border-radius")
        self.check("ChipMenuMetrics", "minWidth", ".dropdown", "min-width")
        self.check("ChipMenuMetrics", "itemCorner", ".dropdown button", "border-radius")
        self.check("ChipMenuMetrics", "itemFontSize", ".dropdown button", "font-size")
        self.check(
            "ChipMenuMetrics", "itemPaddingH",
            ".filter-chip-wrap .range-menu button", "padding-inline",
        )

    def test_chip_menu_vertical_padding(self):
        bodies = css_bodies(".dropdown button")
        shorthand = prop(bodies[-1], "padding").split()
        self.assertAlmostEqual(KT[("ChipMenuMetrics", "itemPaddingV")], px(shorthand[0]), places=3)

    # ---------------- Total Usage card ----------------
    def test_usage_summary_body_and_head_padding(self):
        head = prop(css_bodies(".usage-summary-head")[-1], "padding").split()
        self.assertEqual(len(head), 3, "expected `padding: top horizontal bottom`")
        for name, value in (
            ("headPaddingTop", head[0]),
            ("headPaddingH", head[1]),
            ("headPaddingBottom", head[2]),
        ):
            self.assertAlmostEqual(KT[("UsageSummaryMetrics", name)], px(value), places=3, msg=name)

        body = prop(css_bodies(".usage-summary-body")[-1], "padding").split()
        self.assertEqual(len(body), 3, "expected `padding: top horizontal bottom`")
        for name, value in (
            ("bodyPaddingTop", body[0]),
            ("bodyPaddingH", body[1]),
            ("bodyPaddingBottom", body[2]),
        ):
            self.assertAlmostEqual(KT[("UsageSummaryMetrics", name)], px(value), places=3, msg=name)

    def test_usage_total_typography(self):
        self.check("UsageSummaryMetrics", "cardCorner", ".card", "border-radius")
        self.check("UsageSummaryMetrics", "labelFontSize", ".usage-summary-label", "font-size")
        self.check("UsageSummaryMetrics", "labelLetterSpacing", ".usage-summary-label", "letter-spacing")
        self.check("UsageSummaryMetrics", "totalFontSize", ".usage-total .big", "font-size")
        self.check("UsageSummaryMetrics", "totalLetterSpacing", ".usage-total .big", "letter-spacing")
        self.check("UsageSummaryMetrics", "totalGap", ".usage-total", "gap")
        self.check("UsageSummaryMetrics", "totalMarginTop", ".usage-total", "margin-top")
        self.check("UsageSummaryMetrics", "unitFontSize", ".usage-total .unit", "font-size")
        self.check("UsageSummaryMetrics", "unitPaddingBottom", ".usage-total .unit", "padding-bottom")

    def test_usage_bar_and_sub_row(self):
        self.check("UsageSummaryMetrics", "barHeight", ".split-bar", "height")
        self.check("UsageSummaryMetrics", "barMarginTop", ".split-bar", "margin-top")
        self.check("UsageSummaryMetrics", "subRowMarginTop", ".summary-sub-row", "margin-top")
        self.check("UsageSummaryMetrics", "dividerHeight", ".summary-sub-row .divider", "height")
        self.check("UsageSummaryMetrics", "subIconSize", ".sub-ico", "width")
        self.check("UsageSummaryMetrics", "subIconGlyph", ".sub-ico svg", "width")
        self.check("UsageSummaryMetrics", "subGap", ".sub-item", "gap")
        self.check("UsageSummaryMetrics", "subLabelFontSize", ".sub-label", "font-size")
        self.check("UsageSummaryMetrics", "subLabelLetterSpacing", ".sub-label", "letter-spacing")
        self.check("UsageSummaryMetrics", "subValueFontSize", ".sub-value", "font-size")

    # ---------------- Settings ----------------
    def test_settings_row_padding(self):
        shorthand = prop(css_bodies(".settings-row")[-1], "padding").split()
        self.assertAlmostEqual(KT[("SettingsMetrics", "rowPaddingV")], px(shorthand[0]), places=3)
        self.assertAlmostEqual(KT[("SettingsMetrics", "rowPaddingH")], px(shorthand[1]), places=3)

    def test_settings_row_metrics(self):
        self.check("SettingsMetrics", "rowGap", ".settings-row", "gap")
        self.check("SettingsMetrics", "iconCircle", ".settings-row .row-ico", "width")
        self.check("SettingsMetrics", "iconGlyph", ".settings-row .row-ico svg", "width")
        self.check("SettingsMetrics", "titleFontSize", ".settings-row .row-title", "font-size")
        self.check("SettingsMetrics", "titleLetterSpacing", ".settings-row .row-title", "letter-spacing")
        self.check("SettingsMetrics", "subFontSize", ".settings-row .row-sub", "font-size")
        self.check("SettingsMetrics", "subMarginTop", ".settings-row .row-sub", "margin-top")
        self.check("SettingsMetrics", "chevron", ".settings-row .row-chev svg", "width")

    def test_settings_group_metrics(self):
        self.check("SettingsMetrics", "groupPaddingTop", ".settings-group", "padding-top")
        self.check("SettingsMetrics", "groupLabelFontSize", ".section-label", "font-size")
        self.check("SettingsMetrics", "groupLabelLetterSpacing", ".section-label", "letter-spacing")
        self.check("SettingsMetrics", "cardCorner", ".card", "border-radius")
        self.check("SettingsMetrics", "cardPaddingV", ".settings-card", "padding")

    def test_settings_label_inset_includes_the_screen_padding(self):
        """Compose insets the label from the screen edge; CSS splits that across
        `.screen` padding and the label's own padding. The sum must agree."""
        screen_pad = px(prop(css_bodies(":root")[-1], "--screen-pad"))
        if screen_pad is None:
            # --screen-pad may live in a differently-named root block
            for sel, body, _ in RULES:
                value = px(prop(body, "--screen-pad"))
                if value is not None:
                    screen_pad = value
                    break
        self.assertIsNotNone(screen_pad, "--screen-pad not found in the stylesheet")
        label_pad = prop(css_bodies(".settings-group > .section-label")[-1], "padding").split()
        total = screen_pad + px(label_pad[1])
        self.assertAlmostEqual(KT[("SettingsMetrics", "groupLabelPaddingH")], total, places=3)

    def test_settings_card_margin_matches_the_screen_padding(self):
        for sel, body, _ in RULES:
            value = px(prop(body, "--screen-pad"))
            if value is not None:
                self.assertAlmostEqual(KT[("SettingsMetrics", "cardMarginH")], value, places=3)
                return
        self.fail("--screen-pad not found")

    # ---------------- Home summary row ----------------
    def test_home_summary_metrics(self):
        self.check("HomeSummaryMetrics", "rowGap", ".stats-row", "gap")
        self.check("HomeSummaryMetrics", "cellGap", ".stat-item", "gap")
        self.check("HomeSummaryMetrics", "iconSize", ".stat-ico", "width")
        self.check("HomeSummaryMetrics", "labelFontSize", ".stat-label", "font-size")
        self.check("HomeSummaryMetrics", "labelLetterSpacing", ".stat-label", "letter-spacing")
        self.check("HomeSummaryMetrics", "valueFontSize", ".stat-value", "font-size")
        self.check("HomeSummaryMetrics", "valueFontSizeMid", ".stat-value.len-mid", "font-size")
        self.check("HomeSummaryMetrics", "valueFontSizeLong", ".stat-value.len-long", "font-size")

    def test_home_row_vertical_padding(self):
        shorthand = prop(css_bodies(".stats-row")[-1], "padding").split()
        self.assertAlmostEqual(KT[("HomeSummaryMetrics", "rowPaddingV")], px(shorthand[0]), places=3)

    def test_compact_variant_metrics(self):
        ctx = "@container screen"
        self.check("HomeSummaryMetrics", "compactRowGap", ".stats-row", "gap", ctx)
        self.check("HomeSummaryMetrics", "compactCellGap", ".stat-item", "gap", ctx)
        self.check("HomeSummaryMetrics", "compactIconSize", ".stat-ico", "width", ctx)
        self.check("HomeSummaryMetrics", "compactLabelFontSize", ".stat-label", "font-size", ctx)
        self.check("HomeSummaryMetrics", "compactLabelLetterSpacing", ".stat-label", "letter-spacing", ctx)
        self.check("HomeSummaryMetrics", "compactValueFontSize", ".stat-value", "font-size", ctx)
        self.check("HomeSummaryMetrics", "compactValueFontSizeMid", ".stat-value.len-mid", "font-size", ctx)
        self.check("HomeSummaryMetrics", "compactValueFontSizeLong", ".stat-value.len-long", "font-size", ctx)
        shorthand = prop(css_bodies(".stats-row", ctx)[-1], "padding").split()
        self.assertAlmostEqual(
            KT[("HomeSummaryMetrics", "compactRowPaddingV")], px(shorthand[0]), places=3
        )

    # ---------------- gauge ----------------
    def test_gauge_metrics(self):
        self.check("GaugeMetrics", "width", ".gauge", "width")
        self.check("GaugeMetrics", "height", ".gauge", "height")
        self.check("GaugeMetrics", "valueFontSize", ".gauge-value", "font-size")
        self.check("GaugeMetrics", "unitFontSize", ".gauge-unit", "font-size")
        ctx = "@container screen"
        self.check("GaugeMetrics", "compactWidth", ".gauge", "width", ctx)
        self.check("GaugeMetrics", "compactHeight", ".gauge", "height", ctx)
        self.check("GaugeMetrics", "compactValueFontSize", ".gauge-value", "font-size", ctx)
        self.check("GaugeMetrics", "compactUnitFontSize", ".gauge-unit", "font-size", ctx)

    # ---------------- date navigation ----------------
    def test_date_nav_metrics(self):
        sel = ".usage-summary-head .date-nav"
        self.check("DateNavMetrics", "marginTop", sel, "margin-top")
        self.check("DateNavMetrics", "gap", sel, "gap")
        self.check("DateNavMetrics", "arrowSize", sel + " .icon-btn", "width")
        self.check("DateNavMetrics", "arrowGlyph", sel + " .icon-btn svg", "width")
        self.check("DateNavMetrics", "labelFontSize", sel + " .date-label", "font-size")
        self.check("DateNavMetrics", "labelLetterSpacing", sel + " .date-label", "letter-spacing")


class BreakpointTest(unittest.TestCase):
    """The compact switch must be ONE definition, in the same units, both sides."""

    def test_preview_uses_a_content_box_container_query(self):
        text = CSS.read_text()
        self.assertIn("container-type: inline-size", text)
        self.assertIn("container-name: screen", text)
        limit = KT[("HomeSummaryMetrics", "compactBreakpoint")]
        self.assertRegex(text, rf"@container screen \(width < {limit:g}px\)")

    def test_no_viewport_media_query_drives_the_summary_row(self):
        """The old bug: `@media (max-width: 380px)` measured the browser window,
        while Compose measured the row's content width."""
        for sel, _body, ctx in RULES:
            if sel.strip() in (".stats-row", ".stat-value", ".gauge", ".stat-ico"):
                self.assertFalse(
                    (ctx or "").startswith("@media"),
                    f"{sel} is still driven by a viewport media query: {ctx}",
                )

    def test_android_compares_against_the_shared_breakpoint(self):
        home = (ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/screens/HomeScreen.kt").read_text()
        self.assertIn("maxWidth < HomeSummaryMetrics.compactBreakpoint", home)
        self.assertNotIn("maxWidth < 340.dp", home)

    def test_length_step_thresholds_match_the_preview_helper(self):
        js = JS.read_text()
        helper = js[js.index("function statValueClass("):]
        helper = helper[:helper.index("\n}")]
        self.assertIn(f'>= {int(KT[("HomeSummaryMetrics", "VALUE_LONG_LENGTH")])}', helper)
        self.assertIn(f'>= {int(KT[("HomeSummaryMetrics", "VALUE_MID_LENGTH")])}', helper)


class EveryMetricIsWiredTest(unittest.TestCase):
    """A declared-but-unused metric is a silent lie: the CSS side would be
    tested against a number no composable actually reads. This caught
    DateNavMetrics.gap and ChipMenuMetrics.padding during the round-26 review."""

    def test_no_metric_is_declared_but_never_used(self):
        sources = "\n".join(
            path.read_text()
            for path in (ROOT / "app/src").rglob("*.kt")
            if path.name != "UiMetrics.kt"
        )
        text = re.sub(r"//[^\n]*", "", METRICS.read_text())
        unused = []
        for obj, body in re.findall(r"object\s+(\w+)\s*\{(.*?)\n\}", text, re.S):
            for name in re.findall(r"(?:const\s+)?val\s+(\w+)\s*=", body):
                if not re.search(rf"\b{obj}\.{name}\b", sources):
                    unused.append(f"{obj}.{name}")
        self.assertEqual(unused, [], f"metrics declared but never read: {unused}")


class NoInlineDriftTest(unittest.TestCase):
    """The composables must read the metrics, not re-declare the numbers."""

    def test_usage_summary_has_no_hardcoded_display_size(self):
        usage = (ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/screens/AppUsageScreen.kt").read_text()
        body = usage[usage.index("fun ModernUsageSummary("):usage.index("fun AppUsageItem(")]
        self.assertIn("fontSize = UsageSummaryMetrics.totalFontSize", body)
        self.assertIn("fontSize = UsageSummaryMetrics.unitFontSize", body)
        self.assertNotIn("style = MaterialTheme.typography.displayMedium,", body)
        self.assertNotIn(".padding(32.dp)", body)

    def test_settings_rows_have_no_hardcoded_type_or_padding(self):
        rows = (ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/components/SettingsRows.kt").read_text()
        self.assertIn("fontSize = SettingsMetrics.titleFontSize", rows)
        self.assertIn("fontSize = SettingsMetrics.subFontSize", rows)
        self.assertIn("vertical = SettingsMetrics.rowPaddingV", rows)
        self.assertNotIn("vertical = 10.dp", rows)

    def test_chip_has_no_arrow_and_no_weight(self):
        chip = (ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/components/GraphFilterChip.kt").read_text()
        self.assertNotIn("ArrowDropDown", chip)
        for screen in ("HomeScreen.kt", "AppUsageScreen.kt"):
            src = (ROOT / f"app/src/main/java/com/godbeast/datamonitor/ui/screens/{screen}").read_text()
            idx = src.index("ChartRangeSelector(") if screen == "HomeScreen.kt" else src.index("val summaryHeader")
            row = src[max(0, idx - 400):idx + 1400]
            self.assertIn("Arrangement.SpaceBetween", row, screen)


class RefreshGroupParityTest(unittest.TestCase):
    """The preview used to omit the Refresh group the app has."""

    def test_both_sides_have_four_settings_groups(self):
        settings = (ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/screens/SettingsScreen.kt").read_text()
        self.assertEqual(settings.count("SettingsGroup(title ="), 4)
        for key in ("appearance", "refresh", "widget", "about"):
            self.assertIn(f"settings_section_{key}", settings)

        js = JS.read_text()
        render = js[js.index("function renderSettings()"):]
        render = render[:render.index("\n}")]
        for label in ("Appearance", "Refresh", "Home Widget", "About"):
            self.assertIn(f'settingsGroup("{label}"', render)
        self.assertIn("${appearance}${refresh}${widgets}${about}", render)

    def test_refresh_options_match_the_android_dialog(self):
        dialog = (ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/dialogs/LiveRefreshDialog.kt").read_text()
        android = re.search(r"listOf\(([\d,\s]+)\)", dialog).group(1)
        android_options = [int(x) for x in re.findall(r"\d+", android)]
        js = JS.read_text()
        preview = re.search(r"LIVE_REFRESH_OPTIONS = \[([\d,\s]+)\]", js).group(1)
        preview_options = [int(x) for x in re.findall(r"\d+", preview)]
        self.assertEqual(android_options, preview_options)

    def test_refresh_copy_matches_the_string_resources(self):
        strings = (ROOT / "app/src/main/res/values/strings.xml").read_text()
        js = JS.read_text()
        off = re.search(r'<string name="option_live_refresh_off">([^<]+)</string>', strings).group(1)
        secs = re.search(r'<string name="option_live_refresh_seconds">([^<]+)</string>', strings).group(1)
        self.assertIn(off, js)
        self.assertIn(secs.replace("%1$d", "${seconds}"), js)

    def test_refresh_dialog_title_matches_the_string_resource(self):
        strings = (ROOT / "app/src/main/res/values/strings.xml").read_text()
        title = re.search(
            r'<string name="title_select_live_refresh">([^<]+)</string>', strings
        ).group(1)
        self.assertIn(f'title: "{title}"', JS.read_text())

    def test_preview_ticker_honours_the_setting(self):
        js = JS.read_text()
        self.assertIn("function restartLiveTicker()", js)
        self.assertIn("state.settings.liveRefreshSeconds", js)
        self.assertIn("setInterval(liveTick, seconds * 1000)", js)
        self.assertNotIn("LIVE_INTERVAL_MS", js)


if __name__ == "__main__":
    unittest.main()
