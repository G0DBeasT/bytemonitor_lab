"""App Usage: no top-bar filter toggle; the period + network chips are permanent
residents of the renamed "Total Usage" card and are the *same* control the Home
graph card uses.

Static source guards — they run without an Android SDK.
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
KT = ROOT / "app/src/main/java/com/godbeast/datamonitor"
USAGE = KT / "ui/screens/AppUsageScreen.kt"
MAIN = KT / "ui/screens/MainScreen.kt"
HOME = KT / "ui/screens/HomeScreen.kt"
CHIP = KT / "ui/components/GraphFilterChip.kt"
CHART = KT / "ui/components/WeekChart.kt"
RES = ROOT / "app/src/main/res"
JS = ROOT / "preview/app.js"
CSS = ROOT / "preview/styles.css"


def body_of(source: str, signature: str) -> str:
    """Text of a top-level function, up to the next top-level declaration."""
    start = source.index(signature)
    rest = source[start + len(signature):]
    m = re.search(r"\n(?=@Composable|@OptIn|private fun |fun |/\*\*)", rest)
    return rest[: m.start()] if m else rest


class FilterToggleRemovedTest(unittest.TestCase):
    def test_main_screen_has_no_filter_toggle(self):
        main = MAIN.read_text()
        self.assertNotIn("showUsageFilters", main)
        self.assertNotIn("cd_toggle_filters", main)
        self.assertNotIn("AppIcons.Filter", main)
        self.assertNotIn("showFilters", main)

    def test_usage_screen_takes_no_show_filters_flag(self):
        usage = USAGE.read_text()
        sig = usage[usage.index("fun AppUsageScreen("):usage.index(") {", usage.index("fun AppUsageScreen("))]
        self.assertIn("viewModel: AppUsageViewModel", sig)
        self.assertNotIn("showFilters", sig)
        self.assertNotIn("AnimatedVisibility(\n            visible = showFilters", usage)
        self.assertNotIn("AppUsageFilterChip", usage)

    def test_toggle_filter_string_is_gone_everywhere(self):
        for strings in RES.glob("values*/strings.xml"):
            self.assertNotIn("cd_toggle_filters", strings.read_text(), str(strings))


class SharedChipTest(unittest.TestCase):
    """One composable, so Home and App Usage can never drift apart."""

    def test_shared_chip_holds_the_graph_metrics(self):
        chip = CHIP.read_text()
        for token in (
            "fun GraphFilterChip(",
            ".height(30.dp)",
            "RoundedCornerShape(9.dp)",
            "MaterialTheme.colorScheme.surfaceContainerHigh",
            "outlineVariant.copy(alpha = 0.65f)",
            ".padding(horizontal = 12.dp)",
            "IntrinsicSize.Max",
            "letterSpacing = 0.1.sp",
            "Modifier.heightIn(min = 36.dp)",
        ):
            self.assertIn(token, chip, token)

    def test_shared_chip_is_fitted_and_has_no_arrow(self):
        # The fitted browser-preview chip: sized exactly to the widest option,
        # no trailing chevron/arrow, stable width across selections.
        chip = CHIP.read_text()
        self.assertNotIn("ArrowDropDown", chip)
        self.assertNotIn("fillMaxWidth()", chip.split("DropdownMenu(")[0])
        self.assertIn(".width(IntrinsicSize.Max)", chip)
        self.assertIn("Color.Transparent", chip)
        self.assertIn("clearAndSetSemantics", chip)

    def test_chip_open_state_matches_the_preview_glow(self):
        chip = CHIP.read_text()
        self.assertIn("primary.copy(alpha = 0.6f)", chip)
        self.assertIn("primary.copy(alpha = 0.10f)", chip)

    def test_home_graph_selectors_delegate_to_the_shared_chip(self):
        chart = CHART.read_text()
        for name in ("fun ChartRangeSelector(", "fun ChartNetworkSelector("):
            body = body_of(chart, name)
            self.assertIn("GraphFilterChip(", body, name)
            # no duplicated chip / menu markup left behind
            self.assertNotIn("DropdownMenu(", body, name)
            self.assertNotIn(".height(30.dp)", body, name)

    def test_usage_chips_use_the_shared_chip_with_the_graph_layout(self):
        usage = USAGE.read_text()
        header = usage[usage.index("val summaryHeader: @Composable () -> Unit = {"):]
        header = header[: header.index("\n    Column(\n        modifier = modifier")]
        first_row = header.index("        Row(")
        chips_row = header[first_row:header.index("        Row(", first_row + 1)]
        self.assertEqual(chips_row.count("GraphFilterChip("), 2)
        for i, marker in enumerate(("selectedText = timeFilter", "selectedText = networkFilter")):
            block = chips_row[chips_row.index(marker): chips_row.index(marker) + 300]
            self.assertNotIn("weight(1f)", block)
        self.assertEqual(chips_row.count("Spacer(modifier = Modifier.weight(1f))"), 1)
        self.assertIn("options = timeOptions", chips_row)
        self.assertIn("options = networkOptions", chips_row)
        self.assertIn("cd_usage_time_filter", chips_row)
        self.assertIn("cd_usage_network_filter", chips_row)
        # date navigation moved into the card, sized like the graph's arrows
        self.assertIn("viewModel.moveDate(backwards = true)", header)
        self.assertIn("viewModel.moveDate(backwards = false)", header)
        self.assertEqual(header.count("Modifier.size(26.dp)"), 4)  # 2 buttons + 2 custom spacers
        self.assertEqual(header.count("Modifier.size(16.dp)"), 2)

    def test_home_row_pins_the_chips_to_the_edges(self):
        home = HOME.read_text()
        row = home[home.index("ChartRangeSelector("):home.index("ChartNetworkSelector(")]
        self.assertIn("Spacer(modifier = Modifier.weight(1f))", row)
        self.assertNotIn("Modifier.weight(1f)\n                            )", row)


class TotalUsageCardTest(unittest.TestCase):
    def test_header_slot_is_padded_like_the_graph_card(self):
        usage = USAGE.read_text()
        summary = body_of(usage, "fun ModernUsageSummary(")
        self.assertIn("header: (@Composable () -> Unit)? = null,", usage)
        self.assertIn(".padding(horizontal = 12.dp, vertical = 10.dp)", summary)
        self.assertIn("header()", summary)
        self.assertIn("RoundedCornerShape(24.dp)", summary)
        self.assertNotIn("RoundedCornerShape(32.dp)", summary)
        self.assertIn("header = summaryHeader", usage)

    def test_graph_card_uses_the_same_shell(self):
        home = HOME.read_text()
        card = home[home.index("/* ---- chart card"):home.index("ChartRangeSelector(")]
        self.assertIn("RoundedCornerShape(24.dp)", card)
        self.assertIn("Modifier.padding(horizontal = 12.dp, vertical = 10.dp)", card)

    def test_card_renamed_in_the_english_resources(self):
        # English-only app: no translation folders remain.
        self.assertEqual(sorted(d.name for d in RES.glob("values-*")), ["values-night"])
        default = (RES / "values/strings.xml").read_text()
        self.assertNotIn("label_usage_summary", default)
        self.assertIn('<string name="label_total_usage">Total Usage</string>', default)
        self.assertIn('name="cd_usage_time_filter"', default)
        self.assertIn('name="cd_usage_network_filter"', default)
        self.assertIn("R.string.label_total_usage", USAGE.read_text())


class PreviewParityTest(unittest.TestCase):
    def setUp(self):
        self.js = JS.read_text()
        self.css = CSS.read_text()

    def rule(self, selector):
        return self.css.split(selector + " {", 1)[1].split("}", 1)[0]

    def test_no_toggle_and_no_collapsible_panel(self):
        self.assertNotIn("toggle-usage-filters", self.js)
        self.assertNotIn("filtersOpen", self.js)
        self.assertNotIn("filter-bar", self.css)
        self.assertNotIn(".chip-wrap {", self.css)

    def test_chips_are_on_the_card_and_share_the_home_helpers(self):
        render = self.js[self.js.index("function renderUsage()"):]
        render = render[: render.index("/* ---------------- settings")]
        self.assertIn('<section class="card usage-summary">', render)
        head = render[render.index('class="usage-summary-head"'):render.index('class="usage-summary-body"')]
        self.assertIn('class="home-filters"', head)
        self.assertIn("${usageTimeSelector()}", head)
        self.assertIn("${usageNetworkSelector()}", head)
        self.assertIn('class="date-nav"', head)
        self.assertLess(head.index('class="home-filters"'), head.index('class="date-nav"'))
        for fn, const in (("usageTimeSelector", "USAGE_TIME_FILTERS"), ("usageNetworkSelector", "USAGE_NETWORK_FILTERS")):
            body = self.js[self.js.index(f"function {fn}()"):]
            body = body[: body.index("\n}")]
            self.assertIn("fittedChipLabel(" + const, body)
            self.assertIn("chartMenuOption(", body)
            self.assertIn('class="filter-chip fitted', body)
            self.assertIn('class="filter-chip-wrap"', body)

    def test_head_padding_equals_the_graph_card(self):
        pad = lambda s: re.search(r"padding:\s*([^;]+);", s).group(1).strip()
        self.assertEqual(pad(self.rule(".usage-summary-head")), pad(self.rule(".chart-card")))

    def test_renamed_and_no_chevrons(self):
        self.assertIn("TOTAL USAGE", self.js)
        self.assertNotIn("USAGE SUMMARY", self.js)
        self.assertNotIn('class="chev"', self.js)
        self.assertNotIn(".filter-chip .chev", self.css)


if __name__ == "__main__":
    unittest.main()
