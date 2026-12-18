package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.components.AppIcons
import com.godbeast.datamonitor.ui.components.charts.ChartNetworkSelector
import com.godbeast.datamonitor.ui.components.charts.ChartPeriodTitle
import com.godbeast.datamonitor.ui.components.charts.ChartRangeSelector
import com.godbeast.datamonitor.ui.components.charts.InteractiveScrubBarChart
import com.godbeast.datamonitor.ui.components.charts.UsageSemiGauge
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.viewmodels.AppDetailViewModel
import com.godbeast.datamonitor.utils.SizeFormatter

@Composable
internal fun AppDetailChart(
    viewModel: AppDetailViewModel,
    selectedChartType: ChartType,
    onCustomRange: () -> Unit,
) {
    StaggeredEntrance(index = 0) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            // 1. Unified Compact Header: [Period Chip] --- [Network Chip]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ChartRangeSelector(
                    selected = viewModel.chartRange,
                    onSelect = { range ->
                        if (range == ChartRange.CUSTOM) {
                            onCustomRange()
                        } else {
                            viewModel.setChartRange(range)
                        }
                    },
                    isDailyEnabled = viewModel.isDailyEnabled()
                )

                ChartNetworkSelector(
                    selected = selectedChartType,
                    onSelect = { type -> viewModel.updateChartType(type) }
                )
            }

            // 2. Compact Month / Cycle Selector Row with reduced vertical padding
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    if (viewModel.canGoBack()) {
                        IconButton(
                            onClick = { viewModel.shiftChartPeriod(-1) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = stringResource(R.string.cd_chart_previous),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                ChartPeriodTitle(
                    headerTitle = viewModel.chartHeaderTitle,
                    onClearSelection = { viewModel.selectChartBucket(-1) },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                )

                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    if (viewModel.canGoForward()) {
                        IconButton(
                            onClick = { viewModel.shiftChartPeriod(1) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.cd_chart_next),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 3. Edge-to-Edge Graph Canvas Slot (Zero Card Wrapper, Full Bleed Interactive Dual-Tone Chart)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                InteractiveScrubBarChart(
                    buckets = viewModel.chartBuckets,
                    selectedIndex = if (viewModel.chartSelectedIndex >= 0) viewModel.chartSelectedIndex else null,
                    onSelectIndex = { idx -> viewModel.selectChartBucket(idx ?: -1) },
                    onScrubStateChanged = { /* active scrub state */ },
                    onSwipePreviousPeriod = { viewModel.shiftChartPeriod(-1) },
                    onSwipeNextPeriod = { viewModel.shiftChartPeriod(1) },
                    canGoBack = viewModel.canGoBack(),
                    canGoForward = viewModel.canGoForward(),
                    isLoading = viewModel.isChartLoading,
                    animationEpoch = viewModel.chartAnimationEpoch,
                    maxLabel = viewModel.chartMaxLabel,
                    modifier = Modifier.fillMaxWidth()
                )
                if (viewModel.isHourlyUnavailable && !viewModel.isChartLoading) {
                    Text(
                        text = stringResource(R.string.msg_hourly_breakdown_unavailable),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp)
                    )
                }
            }

            // Subtle M3 Edge-to-Edge Divider below Graph
            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )
        }
    }
}

@Composable
internal fun AppDetailSummary(viewModel: AppDetailViewModel) {
    val total = viewModel.periodTotalBytes
    val downFraction = if (total > 0) viewModel.periodDownBytes.toFloat() / total else 0f
    val totalText = SizeFormatter.format(total)
    val totalParts = totalText.split(" ")
    val totalValue = totalParts.firstOrNull() ?: "0"
    val totalUnit = totalParts.getOrNull(1) ?: "B"

    StaggeredEntrance(index = 1) {
        Column(modifier = Modifier.fillMaxWidth()) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compact = maxWidth < 340.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    HomeStatCell(
                        icon = AppIcons.Download,
                        label = stringResource(R.string.label_download),
                        value = SizeFormatter.format(viewModel.periodDownBytes),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                        compact = compact,
                        modifier = Modifier.weight(1f)
                    )
                    HomeStatCell(
                        icon = AppIcons.Upload,
                        label = stringResource(R.string.label_upload),
                        value = SizeFormatter.format(viewModel.periodUpBytes),
                        tint = MaterialTheme.colorScheme.primary,
                        compact = compact,
                        modifier = Modifier.weight(1f)
                    )
                    UsageSemiGauge(
                        downFraction = downFraction,
                        totalValue = totalValue,
                        totalUnit = totalUnit,
                        width = if (compact) 72.dp else 86.dp,
                        height = if (compact) 40.dp else 48.dp,
                        animationEpoch = viewModel.chartAnimationEpoch,
                        isLoading = viewModel.isChartLoading
                    )
                    HomeStatCell(
                        icon = AppIcons.Mobile,
                        label = stringResource(R.string.label_mobile),
                        value = SizeFormatter.format(viewModel.periodMobileBytes),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        compact = compact,
                        modifier = Modifier.weight(1f)
                    )
                    HomeStatCell(
                        icon = AppIcons.Wifi,
                        label = stringResource(R.string.label_wifi),
                        value = SizeFormatter.format(viewModel.periodWifiBytes),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        compact = compact,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )
        }
    }
}
