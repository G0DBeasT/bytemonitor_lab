package com.godbeast.datamonitor.ui.components.charts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.domain.chart.ChartHeaderTitle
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

/**
 * Single-line centered period header between the previous/next chart navigation arrows.
 * Displays only the base period when idle and smoothly reveals the selected day/hour
 * accent when a bar is tapped, without changing header height or shifting the graph.
 */
@Composable
fun ChartPeriodTitle(
    headerTitle: ChartHeaderTitle,
    modifier: Modifier = Modifier,
    onClearSelection: (() -> Unit)? = null,
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val baseColor = MaterialTheme.colorScheme.onSurface
    val separatorColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val interactionSource = remember { MutableInteractionSource() }

    val clickModifier = if (headerTitle.hasSelection && onClearSelection != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClearSelection,
        )
    } else {
        Modifier
    }

    AnimatedContent(
        targetState = headerTitle,
        transitionSpec = {
            (fadeIn(animationSpec = tween(durationMillis = 140)) togetherWith
                fadeOut(animationSpec = tween(durationMillis = 100)))
                .using(SizeTransform(clip = false))
        },
        contentAlignment = Alignment.Center,
        label = "chartPeriodTitle",
        modifier = modifier.then(clickModifier),
    ) { title ->
        val styled = buildAnnotatedString {
            if (title.accentPrefix.isNotEmpty()) {
                withStyle(SpanStyle(color = accentColor)) {
                    append(title.accentPrefix)
                }
            }
            if (title.primary.isNotEmpty()) {
                withStyle(SpanStyle(color = baseColor)) {
                    append(title.primary)
                }
            }
            if (title.separator.isNotEmpty()) {
                withStyle(SpanStyle(color = separatorColor)) {
                    append(title.separator)
                }
            }
            if (title.accentSuffix.isNotEmpty()) {
                withStyle(SpanStyle(color = accentColor)) {
                    append(title.accentSuffix)
                }
            }
        }
        Text(
            text = styled,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}
