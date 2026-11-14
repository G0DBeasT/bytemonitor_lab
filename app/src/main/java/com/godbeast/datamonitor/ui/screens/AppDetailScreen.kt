package com.godbeast.datamonitor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.AppIcons
import com.godbeast.datamonitor.ui.components.ChartNetworkSelector
import com.godbeast.datamonitor.ui.components.ChartRange
import com.godbeast.datamonitor.ui.components.ChartRangeSelector
import com.godbeast.datamonitor.ui.components.UsageBarChart
import com.godbeast.datamonitor.ui.components.UsageSemiGauge
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.viewmodels.AppDetailViewModel
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.utils.SizeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(
    appUsage: AppUsageInfo,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val viewModel: AppDetailViewModel = viewModel(
        key = "AppDetail_${appUsage.packageName}",
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return AppDetailViewModel(context.applicationContext, appUsage) as T
            }
        }
    )

    val selectedChartType by viewModel.selectedChartType
    var showCustomRangeDialog by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        if (appUsage.iconBitmap != null) {
                            Image(
                                bitmap = appUsage.iconBitmap,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else if (appUsage.packageName == "tethering" || appUsage.packageName.startsWith("tethering")) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF00897B)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WifiTethering,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else if (appUsage.packageName == "removed_apps" || appUsage.packageName.startsWith("removed")) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF78909C)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = appUsage.appName.take(1).uppercase(),
                                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column {
                            Text(
                                text = appUsage.appName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (appUsage.packageName.isNotBlank() && appUsage.packageName != appUsage.appName) {
                                Text(
                                    text = appUsage.packageName,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 24.dp + navBarsBottom),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            /* ---- chart card: period + network filters, navigation, thin bars ---- */
            item {
                StaggeredEntrance(index = 0) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ChartRangeSelector(
                                    selected = viewModel.chartRange,
                                    onSelect = { range ->
                                        if (range == ChartRange.CUSTOM) {
                                            showCustomRangeDialog = true
                                        } else {
                                            viewModel.setChartRange(range)
                                        }
                                    },
                                    isDailyEnabled = viewModel.isDailyEnabled()
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                ChartNetworkSelector(
                                    selected = selectedChartType,
                                    onSelect = { type -> viewModel.updateChartType(type) }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { viewModel.shiftChartPeriod(-1) },
                                    enabled = viewModel.canGoBack(),
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronLeft,
                                        contentDescription = stringResource(R.string.cd_chart_previous),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = viewModel.chartTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (viewModel.chartSubtitle.isNotBlank()) {
                                        Text(
                                            text = viewModel.chartSubtitle,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { viewModel.shiftChartPeriod(1) },
                                    enabled = viewModel.canGoForward(),
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = stringResource(R.string.cd_chart_next),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            UsageBarChart(
                                axisLabels = viewModel.chartAxisLabels,
                                maxLabel = viewModel.chartMaxLabel,
                                mobileData = viewModel.chartMobileData,
                                wifiData = viewModel.chartWifiData,
                                selectedType = selectedChartType,
                                highlightIndex = viewModel.chartHighlightIndex,
                                selectedIndex = viewModel.chartSelectedIndex,
                                animationEpoch = viewModel.chartAnimationEpoch,
                                onBarClick = { index, _ -> viewModel.selectChartBucket(index) },
                                onSwipe = { delta -> viewModel.shiftChartPeriod(delta) }
                            )
                        }
                    }
                }
            }

            /* ---- summary row, all five cells side by side:
               download · upload · semi gauge · mobile · wi-fi ---- */
            item {
                val total = viewModel.periodTotalBytes
                val downFraction = if (total > 0) viewModel.periodDownBytes.toFloat() / total else 0f
                val totalText = SizeFormatter.format(total)
                val totalParts = totalText.split(" ")
                val totalValue = totalParts.firstOrNull() ?: "0"
                val totalUnit = totalParts.getOrNull(1) ?: "B"

                StaggeredEntrance(index = 1) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val compact = maxWidth < 340.dp
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 6.dp)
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
                                width = if (compact) 60.dp else 68.dp,
                                height = if (compact) 34.dp else 38.dp,
                                animationEpoch = viewModel.chartAnimationEpoch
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
                }
            }
        }
    }

    if (showCustomRangeDialog) {
        CustomChartRangeDialog(
            initialStartMillis = viewModel.chartCustomStartMillis,
            initialEndMillis = viewModel.chartCustomEndMillis,
            onDismiss = { showCustomRangeDialog = false },
            onConfirm = { start, end ->
                viewModel.setChartCustomRange(start, end)
                showCustomRangeDialog = false
            }
        )
    }
}
