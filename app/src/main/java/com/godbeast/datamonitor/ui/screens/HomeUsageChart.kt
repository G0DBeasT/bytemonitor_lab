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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.components.charts.ChartNetworkSelector
import com.godbeast.datamonitor.ui.components.charts.ChartPeriodTitle
import com.godbeast.datamonitor.ui.components.charts.ChartRangeSelector
import com.godbeast.datamonitor.ui.components.charts.InteractiveScrubBarChart
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel

@Composable
internal fun HomeUsageChart(
    viewModel: HomeViewModel,
    selectedChartType: ChartType,
    hasUsageAccess: Boolean,
    onCustomRange: () -> Unit,
    onScrub: (Boolean) -> Unit,
) {
    StaggeredEntrance(index = 0) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (hasUsageAccess) Modifier.statusBarsPadding() else Modifier)
        ) {
            // 1. Unified Compact Header: [Period Chip] --- ByteMonitor --- [Network Chip]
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

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.3.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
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

            // 3. Edge-to-Edge Graph Canvas Slot (Zero Card Wrapper, Full Bleed)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                InteractiveScrubBarChart(
                    buckets = viewModel.chartBuckets,
                    prevBuckets = viewModel.prevChartBuckets,
                    nextBuckets = viewModel.nextChartBuckets,
                    canGoBack = viewModel.canGoBack(),
                    canGoForward = viewModel.canGoForward(),
                    isLoading = viewModel.isChartLoading,
                    animationEpoch = viewModel.chartAnimationEpoch,
                    maxLabel = viewModel.chartMaxLabel,
                    selectedIndex = if (viewModel.chartSelectedIndex >= 0) viewModel.chartSelectedIndex else null,
                    onSelectIndex = { idx -> viewModel.selectChartBucket(idx ?: -1) },
                    onScrubStateChanged = { panning ->
                        onScrub(panning)
                    },
                    onSwipePreviousPeriod = { viewModel.shiftChartPeriod(-1, fromPan = true) },
                    onSwipeNextPeriod = { viewModel.shiftChartPeriod(1, fromPan = true) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (viewModel.isHourlyUnavailable && !viewModel.isChartLoading) {
                    Text(
                        text = stringResource(R.string.msg_hourly_breakdown_unavailable),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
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
