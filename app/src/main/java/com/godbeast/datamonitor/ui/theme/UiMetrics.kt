// Single source of truth for every dimension the Android UI shares with the
// HTML preview in `preview/styles.css`.
//
// Why this file exists: the preview and the Compose app are two separate
// implementations of the same design. When their numbers lived inline in each
// composable they drifted apart (the app shipped a 52sp usage total against the
// preview's 36px, 24dp padding against 18px, and so on). Every shared value now
// lives here, and `tests/test_ui_metrics_parity.py` parses this file together
// with the stylesheet and fails if any pair disagrees.
//
// Units map 1:1 — a preview CSS `px` is a Compose `dp` (or `sp` for type), because
// the preview device is drawn at a 390dp-wide logical viewport.
//
// If you change a value here, change the matching CSS rule in the same commit.
package com.godbeast.datamonitor.ui.theme

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Period / network filter chip — Home graph card and App Usage summary card. */
object ChipMetrics {
    val height = 30.dp
    val corner = 9.dp
    val borderWidth = 1.dp
    val borderAlpha = 0.65f

    // Fitted chips have symmetric padding and no trailing arrow.
    val paddingH = 12.dp
    val fontSize = 12.sp
    val lineHeight = 12.sp
    val letterSpacing = 0.1.sp
    val gap = 8.dp
}

/**
 * Dropdown opened by a filter chip.
 *
 * Note: the menu's own internal padding is NOT listed here. Material3's
 * `DropdownMenu` applies a private 8.dp vertical content padding with no public
 * parameter to override it, so a metric for it would be a promise the code
 * cannot keep. The preview's `.dropdown { padding: 4px }` therefore differs by
 * 4dp of menu chrome; everything we do control is listed and tested.
 */
object ChipMenuMetrics {
    val corner = 12.dp
    val minWidth = 160.dp
    val borderAlpha = 0.4f
    val itemCorner = 8.dp
    val itemPaddingH = 12.dp
    val itemPaddingV = 8.dp
    val itemFontSize = 12.sp
}

/** "Total Usage" card on the App Usage screen. */
object UsageSummaryMetrics {
    val cardCorner = 24.dp
    val headPaddingH = 12.dp
    val headPaddingTop = 10.dp
    val headPaddingBottom = 8.dp
    val bodyPaddingH = 18.dp
    val bodyPaddingTop = 4.dp
    val bodyPaddingBottom = 16.dp

    val labelFontSize = 10.5.sp
    val labelLetterSpacing = 0.9.sp

    val totalFontSize = 36.sp
    val totalLineHeight = 36.sp
    val totalLetterSpacing = (-1.2).sp
    val totalGap = 5.dp
    val totalMarginTop = 5.dp

    val unitFontSize = 17.sp
    val unitPaddingBottom = 5.dp

    val barHeight = 8.dp
    val barMarginTop = 13.dp

    val subRowMarginTop = 14.dp
    val dividerHeight = 32.dp
    val subIconSize = 27.dp
    val subIconGlyph = 13.dp
    val subGap = 10.dp
    val subLabelFontSize = 9.5.sp
    val subLabelLetterSpacing = 0.6.sp
    val subValueFontSize = 13.5.sp
}

/** Preference rows and the groups that hold them (Settings screen). */
object SettingsMetrics {
    val rowPaddingH = 14.dp
    val rowPaddingV = 9.dp
    val rowGap = 12.dp
    val iconCircle = 33.dp
    val iconGlyph = 17.dp
    val titleFontSize = 13.5.sp
    val titleLetterSpacing = 0.1.sp
    val subFontSize = 11.sp
    val subMarginTop = 2.dp
    val chevron = 18.dp

    val groupPaddingTop = 4.dp
    val groupLabelFontSize = 10.5.sp
    val groupLabelLetterSpacing = 1.sp
    val groupLabelPaddingH = 20.dp
    val groupLabelPaddingV = 4.dp
    val cardMarginH = 12.dp
    val cardMarginV = 3.dp
    val cardPaddingV = 4.dp
    val cardCorner = 24.dp
}

/**
 * The five-cell Home summary row: Download · Upload · gauge · Mobile · Wi-Fi.
 *
 * [compactBreakpoint] is a CONTENT width, not a screen width — it is compared
 * against the width the row actually receives after the list's 24dp horizontal
 * padding. The preview applies the same test through a CSS container query on
 * the same content box, so both sides switch at the same real width.
 */
object HomeSummaryMetrics {
    val compactBreakpoint = 340.dp

    val rowGap = 6.dp
    val rowPaddingV = 8.dp
    val cellGap = 2.dp
    val iconSize = 12.dp
    val labelFontSize = 7.5.sp
    val labelLineHeight = 9.sp
    val labelLetterSpacing = 0.25.sp
    val valueFontSize = 10.5.sp
    val valueFontSizeMid = 9.5.sp
    val valueFontSizeLong = 9.sp

    val compactRowGap = 3.dp
    val compactRowPaddingV = 6.dp
    val compactCellGap = 1.dp
    val compactIconSize = 11.dp
    val compactLabelFontSize = 7.sp
    val compactLabelLetterSpacing = 0.2.sp
    val compactValueFontSize = 9.5.sp
    val compactValueFontSizeMid = 9.sp
    val compactValueFontSizeLong = 8.5.sp

    // Values step down by character count before they are allowed to ellipsize.
    const val VALUE_MID_LENGTH = 8
    const val VALUE_LONG_LENGTH = 10
}

/** Semicircle gauge sat in the middle of the Home summary row. */
object GaugeMetrics {
    val width = 68.dp
    val height = 38.dp
    val compactWidth = 60.dp
    val compactHeight = 34.dp
    val valueFontSize = 12.sp
    val compactValueFontSize = 10.5.sp
    val unitFontSize = 7.sp
    val compactUnitFontSize = 6.sp
}

/** App Usage filter labels and Settings row copy use these type sizes. */
object DateNavMetrics {
    val arrowSize = 26.dp
    val arrowGlyph = 16.dp
    val labelFontSize = 13.sp
    val labelLetterSpacing = (-0.1).sp
    val marginTop = 4.dp
    val gap = 4.dp
}
