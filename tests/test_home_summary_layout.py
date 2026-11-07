"""Static guards for the compact one-line Home summary (round 16).

These checks do not compile or run Android; they guard the exact source contract
that the Compose UI and the web preview must keep in sync.
"""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
HOME = ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/screens/HomeScreen.kt"
GAUGE = ROOT / "app/src/main/java/com/godbeast/datamonitor/ui/components/WeekChart.kt"
FORMAT = ROOT / "app/src/main/java/com/godbeast/datamonitor/utils/SizeFormatter.kt"
STRINGS = ROOT / "app/src/main/res/values/strings.xml"
PREVIEW_JS = ROOT / "preview/app.js"
PREVIEW_CSS = ROOT / "preview/styles.css"


class HomeSummaryLayoutTest(unittest.TestCase):
    def test_android_summary_is_one_five_cell_row_in_exact_order(self):
        src = HOME.read_text()
        item = src.split("/* ---- summary row, all five cells side by side:", 1)[1]
        item = item.split("/* ---- app breakdown", 1)[0]
        self.assertIn("BoxWithConstraints", item)
        self.assertIn("val compact = maxWidth < HomeSummaryMetrics.compactBreakpoint", item)
        self.assertNotIn("HomeStatRow", item)
        self.assertNotIn("verticalArrangement = Arrangement.spacedBy(6.dp)", item)
        calls = re.findall(r"(HomeStatCell|UsageSemiGauge)\(", item)
        self.assertEqual(calls, ["HomeStatCell", "HomeStatCell", "UsageSemiGauge", "HomeStatCell", "HomeStatCell"])
        labels = re.findall(r"label = stringResource\(R\.string\.label_(\w+)\)", item)
        self.assertEqual(labels, ["download", "upload", "mobile", "wifi"])
        self.assertEqual(item.count("modifier = Modifier.weight(1f)"), 4)
        self.assertIn("width = if (compact) GaugeMetrics.compactWidth else GaugeMetrics.width", item)
        self.assertIn("height = if (compact) GaugeMetrics.compactHeight else GaugeMetrics.height", item)

    def test_android_gauge_is_smaller_and_has_no_total_caption(self):
        src = GAUGE.read_text()
        gauge = src.split("fun UsageSemiGauge(", 1)[1]
        self.assertIn("width: Dp = GaugeMetrics.width", gauge)
        self.assertIn("height: Dp = GaugeMetrics.height", gauge)
        self.assertIn("modifier.size(width = width, height = height)", gauge)
        self.assertIn("val strokeDp = if (compact) 5.dp else 6.dp", gauge)
        self.assertIn("val strokeWidth = strokeDp.toPx()", gauge)
        self.assertIn("val diameter = size.width - strokeWidth", gauge)
        self.assertNotIn("104.dp", gauge)
        self.assertNotIn("58.dp", gauge)
        self.assertNotIn("chart_total_label", gauge)
        self.assertNotIn("TOTAL", gauge)
        center = gauge.split("// Only the numeric value and its unit live inside the semicircle:", 1)[1]
        self.assertEqual(center.count("Text("), 2)
        value_at = center.index("text = totalValue")
        unit_at = center.index("text = totalUnit")
        self.assertLess(value_at, unit_at, "unit must be rendered below the number")
        self.assertIn("Column(", center)
        self.assertIn("horizontalAlignment = Alignment.CenterHorizontally", center)
        self.assertIn("verticalArrangement = Arrangement.Bottom", center)
        self.assertIn(".padding(top = strokeDp)", center)
        self.assertIn(".padding(bottom = bottomInset)", center)
        self.assertIn(".height(innerRadius)", center)
        self.assertIn("Spacer(modifier = Modifier.height(gapDp))", center)
        self.assertIn("Modifier.widthIn(max = maxValueWidth)", center)
        self.assertNotIn("Alignment.BottomCenter", center)
        self.assertIn("animationEpoch", gauge)
        self.assertIn("LaunchedEffect(animationEpoch)", gauge)

    def test_total_label_resource_is_removed_everywhere(self):
        for path in (ROOT / "app/src/main/res").glob("values*/strings.xml"):
            self.assertNotIn("chart_total_label", path.read_text(), str(path))
        self.assertNotIn("chart_total_label", STRINGS.read_text())

    def test_android_formatter_scales_to_tb(self):
        src = FORMAT.read_text()
        self.assertIn("1024L * 1024L * 1024L * 1024L", src)
        # English-only: plain unit suffixes, no locale branches.
        self.assertIn('"%.2f TB"', src)
        self.assertLess(src.index('TB"'), src.index('GB"'))
        self.assertIn("Locale.ENGLISH", src)
        self.assertNotIn("isAr", src)

    def test_preview_markup_and_css_match_the_android_contract(self):
        js = PREVIEW_JS.read_text()
        css = PREVIEW_CSS.read_text()
        self.assertIn("const GAUGE_RADIUS = 31;", js)
        self.assertIn("const GAUGE_ARC_LENGTH = Math.PI * GAUGE_RADIUS;", js)
        self.assertIn('viewBox="0 0 68 38"', js)
        self.assertNotIn("Math.PI * 50", js)
        self.assertNotIn("gauge-label", js)
        self.assertNotIn("stats-side", js)
        self.assertNotIn("Total ${formatBytes", js)
        row = js.split("function homeStatsRow(totals)", 1)[1].split("\n}", 1)[0]
        # Cells are emitted through statCell(name, ...) so the length step-down
        # classes stay in one place; the order is still asserted explicitly.
        labels = re.findall(r'statCell\("(\w+)"', row)
        self.assertEqual(labels, ["download", "upload", "mobile", "wifi"])
        self.assertIn("${usageGauge(totals)}", row)
        self.assertLess(row.index('statCell("download"'), row.index('statCell("upload"'))
        self.assertLess(row.index('statCell("upload"'), row.index('${usageGauge(totals)}'))
        self.assertLess(row.index('${usageGauge(totals)}'), row.index('statCell("mobile"'))
        self.assertLess(row.index('statCell("mobile"'), row.index('statCell("wifi"'))
        # the helper is what actually writes data-stat
        self.assertIn('data-stat="${name}"', js)
        self.assertIn("width: 68px;", css)
        self.assertIn("height: 38px;", css)
        # Compact density is a CONTENT-box container query, matching Compose's
        # BoxWithConstraints test — not a browser-viewport media query.
        self.assertIn("@container screen (width < 340px)", css)
        self.assertNotIn("@media (max-width: 380px)", css)
        self.assertIn("width: 60px;", css)
        self.assertIn("height: 34px;", css)
        self.assertNotIn("gauge-label", css)
        self.assertNotIn("stats-side", css)
        center_rule = css.split(".gauge-center {", 1)[1].split("}", 1)[0]
        self.assertIn("flex-direction: column", center_rule)
        self.assertIn("align-items: center", center_rule)
        self.assertIn("justify-content: flex-end", center_rule)
        self.assertIn("padding: 0 2px 0.5px", center_rule)
        self.assertIn("top: 15.7895%", center_rule)
        self.assertIn("height: 73.6842%", center_rule)
        self.assertIn("max-width: 32px", css.split(".gauge-value {", 1)[1].split("}", 1)[0])
        self.assertIn("function fitGaugeValue", js)


if __name__ == "__main__":
    unittest.main()
