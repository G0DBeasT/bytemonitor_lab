package com.godbeast.datamonitor.ui.components.charts

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.components.GraphFilterChip

@Composable
fun ChartType.getLabel(): String = when (this) {
    ChartType.COMBINED -> stringResource(R.string.label_combined)
    ChartType.WIFI -> stringResource(R.string.label_wifi)
    ChartType.MOBILE -> stringResource(R.string.label_mobile)
}

@Composable
fun ChartType.getColor(): Color = when (this) {
    ChartType.COMBINED -> MaterialTheme.colorScheme.primary
    ChartType.WIFI -> MaterialTheme.colorScheme.secondary
    ChartType.MOBILE -> MaterialTheme.colorScheme.tertiary
}

@Composable
fun ChartRange.getLabel(): String = when (this) {
    ChartRange.TODAY -> stringResource(R.string.chart_range_today)
    ChartRange.WEEK -> stringResource(R.string.chart_range_week)
    ChartRange.MONTH -> stringResource(R.string.chart_range_month)
    ChartRange.YEAR -> stringResource(R.string.chart_range_year)
    ChartRange.CUSTOM -> stringResource(R.string.chart_range_custom)
}

/**
 * Compact dropdown that lets the user pick the chart period from a single control.
 * Selecting [ChartRange.CUSTOM] is delegated to the caller so it can open a
 * date-range picker instead of applying the range immediately.
 */
@Composable
fun ChartRangeSelector(
    selected: ChartRange,
    onSelect: (ChartRange) -> Unit,
    modifier: Modifier = Modifier,
    isDailyEnabled: Boolean = true,
) {
    val options = ChartRange.entries.map { it.getLabel() }
    val todayLabel = ChartRange.TODAY.getLabel()
    GraphFilterChip(
        selectedText = selected.getLabel(),
        options = options,
        contentDescription = stringResource(R.string.cd_chart_range),
        modifier = modifier,
        isOptionEnabled = { option ->
            if (option == todayLabel) isDailyEnabled else true
        },
        onSelect = { label ->
            val index = options.indexOf(label)
            if (index >= 0) onSelect(ChartRange.entries[index])
        },
    )
}

/**
 * Network filter dropdown (Mobile + Wi-Fi / Mobile only / Wi-Fi only).
 */
@Composable
fun ChartNetworkSelector(
    selected: ChartType,
    onSelect: (ChartType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = listOf(
        stringResource(R.string.filter_both),
        stringResource(R.string.filter_mobile_only),
        stringResource(R.string.filter_wifi_only),
    )
    val selectedIndex = when (selected) {
        ChartType.COMBINED -> 0
        ChartType.MOBILE -> 1
        ChartType.WIFI -> 2
    }
    GraphFilterChip(
        selectedText = labels[selectedIndex],
        options = labels,
        contentDescription = stringResource(R.string.cd_chart_network),
        modifier = modifier,
        onSelect = { label ->
            when (labels.indexOf(label)) {
                1 -> onSelect(ChartType.MOBILE)
                2 -> onSelect(ChartType.WIFI)
                else -> onSelect(ChartType.COMBINED)
            }
        },
    )
}
