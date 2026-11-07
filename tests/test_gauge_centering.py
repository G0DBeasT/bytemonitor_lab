"""Numeric guards for the semicircle gauge's centred value + unit.

The gauge must show the number centred inside the semicircle with its unit on
the line below, and both lines must stay inside the arc. These tests replay the
geometry used by `UsageSemiGauge` (Compose) and `.gauge-center` (preview CSS)
and prove containment for short/long values and larger system font scales.

They are pure maths/static checks — no Android SDK or browser is required.
"""
from math import sqrt
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
CSS = ROOT / "preview/styles.css"
JS = ROOT / "preview/app.js"

VALUES = ["0", "7", "1.25", "12.5", "12.34", "123.45", "1023.99", "8388608"]
FONT_SCALES = [1.0, 1.15, 1.3]


def text_width_dp(text, size_dp):
    """Conservative Roboto Black advance: digits .58em, separators .30em."""
    em = sum(0.30 if ch in ".," else 0.58 for ch in text)
    return em * size_dp


class AndroidGaugeCenteringTest(unittest.TestCase):
    """Mirror of the chord-fitting loop in UsageSemiGauge."""

    def layout(self, width, stroke, unit_sp, text, font_scale):
        center_y = width / 2.0
        inner_r = (width - 2 * stroke) / 2.0
        gap, safety, bottom_inset = 1.0, 1.5, 0.5
        unit_dp = unit_sp * font_scale
        height_cap = inner_r - bottom_inset - safety

        def chord(size_sp):
            # Bottom-anchored: the block's top is its own height above the base.
            dy = bottom_inset + size_sp * font_scale + gap + unit_dp
            if dy >= inner_r:
                return 0.0
            return 2 * sqrt(inner_r * inner_r - dy * dy) - safety

        compact = width <= 60
        candidates = [x / 2.0 for x in range(int((11 if compact else 12) * 2), int((7 if compact else 8) * 2) - 1, -1)]
        chosen = candidates[-1]
        for size in candidates:
            if size * font_scale + gap + unit_dp <= height_cap and chord(size) > 0:
                if text_width_dp(text, size * font_scale) <= chord(size):
                    chosen = size
                    break
        line = chosen * font_scale
        block_h = line + gap + unit_dp
        bottom = center_y - bottom_inset
        top = bottom - block_h
        value_w = min(text_width_dp(text, line), max(chord(chosen), 0.0))
        unit_w = text_width_dp("GB", unit_dp)
        return dict(center_y=center_y, inner_r=inner_r, stroke=stroke, top=top,
                    bottom=bottom, value_w=value_w, unit_w=unit_w, size=chosen)

    def test_block_is_vertically_inside_the_semicircle(self):
        for width, stroke, unit_sp in ((68, 6, 7), (60, 5, 6)):
            for scale in FONT_SCALES:
                for text in VALUES:
                    g = self.layout(width, stroke, unit_sp, text, scale)
                    ctx = f"{width}dp scale={scale} value={text}"
                    self.assertGreaterEqual(g["top"], g["stroke"] - 1e-9, ctx)
                    self.assertLessEqual(g["bottom"], g["center_y"] + 1e-9, ctx)

    def test_value_corners_stay_inside_the_arc(self):
        for width, stroke, unit_sp in ((68, 6, 7), (60, 5, 6)):
            for scale in FONT_SCALES:
                for text in VALUES:
                    g = self.layout(width, stroke, unit_sp, text, scale)
                    dy = g["center_y"] - g["top"]
                    dist = sqrt((g["value_w"] / 2) ** 2 + dy ** 2)
                    self.assertLessEqual(dist, g["inner_r"] + 1e-9,
                                         f"{width}dp scale={scale} value={text}")

    def test_unit_corners_stay_inside_the_arc(self):
        for width, stroke, unit_sp in ((68, 6, 7), (60, 5, 6)):
            for scale in FONT_SCALES:
                for text in VALUES:
                    g = self.layout(width, stroke, unit_sp, text, scale)
                    dy = g["center_y"] - g["bottom"]
                    dist = sqrt((g["unit_w"] / 2) ** 2 + dy ** 2)
                    self.assertLessEqual(dist, g["inner_r"] + 1e-9,
                                         f"{width}dp scale={scale} value={text}")

    def test_block_rests_just_above_the_base_line(self):
        for width, stroke, unit_sp in ((68, 6, 7), (60, 5, 6)):
            g = self.layout(width, stroke, unit_sp, "1.25", 1.0)
            self.assertAlmostEqual(g["bottom"], g["center_y"] - 0.5)
            self.assertGreater(g["top"], g["stroke"])

    def test_number_is_horizontally_centred_on_the_arc_centre(self):
        # The column is centred in a full-width box, so the number's centre line
        # is the circle's centre line: width / 2.
        for width, stroke, unit_sp in ((68, 6, 7), (60, 5, 6)):
            g = self.layout(width, stroke, unit_sp, "1.25", 1.0)
            self.assertAlmostEqual(g["center_y"], width / 2.0)


class PreviewGaugeCenteringTest(unittest.TestCase):
    def setUp(self):
        self.css = CSS.read_text()
        self.js = JS.read_text()
        self.rule = self.css.split(".gauge-center {", 1)[1].split("}", 1)[0]
        self.value_rule = self.css.split(".gauge-value {", 1)[1].split("}", 1)[0]
        self.unit_rule = self.css.split(".gauge-unit {", 1)[1].split("}", 1)[0]

    def test_svg_geometry_matches_android(self):
        radius = int(re.search(r"const GAUGE_RADIUS = (\d+);", self.js).group(1))
        self.assertEqual(radius, 31)
        self.assertTrue("M3 34 A${GAUGE_RADIUS} ${GAUGE_RADIUS} 0 0 1 65 34" in self.js,
                        "gauge path must be centred at (34,34) with radius 31")
        # centre (34,34), stroke 6 -> inner radius 28, inner top y=6, box 68x38
        self.assertEqual(34 - (radius - 3), 6)
        self.assertEqual(radius - 3, 28)

    def test_overlay_is_exactly_the_inner_half_disc(self):
        top = float(re.search(r"top:\s*([\d.]+)%", self.rule).group(1))
        height = float(re.search(r"height:\s*([\d.]+)%", self.rule).group(1))
        self.assertAlmostEqual(top * 38 / 100, 6, places=3)
        self.assertAlmostEqual(height * 38 / 100, 28, places=3)
        # The overlay's bottom edge is the circle's centre line (y = 34).
        self.assertAlmostEqual((top + height) * 38 / 100, 34, places=3)

    def test_value_and_unit_fit_inside_the_arc(self):
        """Replay fitGaugeValue()'s chord fit with a conservative (wide) font."""
        max_w = float(re.search(r"max-width:\s*([\d.]+)px", self.value_rule).group(1))
        value_px = float(re.search(r"font-size:\s*([\d.]+)px", self.value_rule).group(1))
        unit_px = float(re.search(r"font-size:\s*([\d.]+)px", self.unit_rule).group(1))
        gap = float(re.search(r"gap:\s*([\d.]+)px", self.rule).group(1))
        pad_bottom = float(re.search(r"padding:\s*0 2px ([\d.]+)px", self.rule).group(1))
        self.assertIn("const chord =", self.js)
        self.assertIn("innerRadius * innerRadius - dy * dy", self.js)

        def width(text, size):  # DejaVu-Bold-ish advances, minus -.2px tracking
            return sum(0.34 if ch in ".," else 0.66 for ch in text) * size - 0.2 * len(text)

        # 68x38 box: inner radius 28, overlay 28 tall; 60x34: inner radius ~25.
        for inner_r, cap, start, unit_h in ((28.0, max_w, value_px, unit_px), (25.0, 28.0, 10.5, 6.0)):
            for text in VALUES:
                size, floor = start, max(6.0, start - 5)
                while True:
                    block_h = size + gap + unit_h
                    dy = pad_bottom + block_h
                    chord = 2 * sqrt(inner_r * inner_r - dy * dy) - 1.5 if dy < inner_r else 0
                    allowed = max(6.0, min(cap, chord))
                    if width(text, size) <= allowed + 0.25 or size <= floor:
                        break
                    size -= 0.5
                block_h = size + gap + unit_h
                bottom = inner_r - pad_bottom
                top = bottom - block_h
                ctx = f"innerR={inner_r} value={text} size={size}"
                self.assertGreaterEqual(top, 0, ctx)
                self.assertLessEqual(bottom, inner_r, ctx)
                w = min(width(text, size), max(6.0, min(cap, chord)))
                # Strict line-box corners (no ink-inset credit) must be inside.
                self.assertLessEqual(sqrt((w / 2) ** 2 + (inner_r - top) ** 2), inner_r + 1e-9, ctx)
                self.assertLessEqual(sqrt((unit_h * 1.2) ** 2 + (inner_r - bottom) ** 2), inner_r + 1e-9, ctx)

    def test_unit_is_rendered_below_the_value(self):
        markup = self.js.split('return `<div class="gauge"', 1)[1].split("`;", 1)[0]
        self.assertLess(markup.index('class="gauge-value"'), markup.index('class="gauge-unit"'))
        self.assertIn("flex-direction: column", self.rule)


if __name__ == "__main__":
    unittest.main()
