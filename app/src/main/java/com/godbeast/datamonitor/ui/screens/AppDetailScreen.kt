package com.godbeast.datamonitor.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Settings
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
import com.godbeast.datamonitor.ui.components.ChartType
import com.godbeast.datamonitor.ui.components.InteractiveScrubBarChart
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
    initialRange: ChartRange = ChartRange.TODAY,
    initialChartType: ChartType = ChartType.COMBINED,
    initialPeriodOffset: Int = 0,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val viewModel: AppDetailViewModel = viewModel(
        key = "AppDetail_${appUsage.packageName}_${initialRange}_${initialPeriodOffset}_${initialChartType}",
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return AppDetailViewModel(
                    applicationContext = context.applicationContext,
                    appUsage = appUsage,
                    initialRange = initialRange,
                    initialChartType = initialChartType,
                    initialPeriodOffset = initialPeriodOffset
                ) as T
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
            contentPadding = PaddingValues(top = 0.dp, bottom = 24.dp + navBarsBottom),
            verticalArrangement = Arrangement.Top
        ) {
            /* ---- unified compact top header + month navigation + unboxed edge-to-edge chart ---- */
            item {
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
                                        showCustomRangeDialog = true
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
                            IconButton(
                                onClick = { viewModel.shiftChartPeriod(-1) },
                                enabled = viewModel.canGoBack(),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.cd_chart_previous),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = viewModel.chartTitle,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                val displaySubtitle = if (viewModel.selectedBucketLabel.isNotBlank()) {
                                    viewModel.selectedBucketLabel
                                } else {
                                    viewModel.chartSubtitle
                                }
                                if (displaySubtitle.isNotBlank()) {
                                    Text(
                                        text = displaySubtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (viewModel.selectedBucketLabel.isNotBlank()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }

                            IconButton(
                                onClick = { viewModel.shiftChartPeriod(1) },
                                enabled = viewModel.canGoForward(),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.cd_chart_next),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // 3. Edge-to-Edge Graph Canvas Slot (Zero Card Wrapper, Full Bleed Interactive Dual-Tone Chart)
                        InteractiveScrubBarChart(
                            buckets = viewModel.chartBuckets,
                            selectedIndex = if (viewModel.chartSelectedIndex >= 0) viewModel.chartSelectedIndex else null,
                            onSelectIndex = { idx -> viewModel.selectChartBucket(idx ?: -1) },
                            onScrubStateChanged = { /* active scrub state */ },
                            onSwipePreviousPeriod = { viewModel.shiftChartPeriod(-1) },
                            onSwipeNextPeriod = { viewModel.shiftChartPeriod(1) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                        )

                        // Subtle M3 Edge-to-Edge Divider below Graph
                        HorizontalDivider(
                            modifier = Modifier.fillMaxWidth(),
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            }

            /* ---- expanded summary row: download · upload · central semi gauge · mobile · wi-fi ---- */
            item {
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

                        HorizontalDivider(
                            modifier = Modifier.fillMaxWidth(),
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            }

            /* ---- app details & system settings action ---- */
            val isStandardApp = appUsage.packageName.isNotBlank() &&
                    !appUsage.packageName.startsWith("sys_") &&
                    appUsage.packageName != "tethering" &&
                    appUsage.packageName != "removed_apps"

            if (isStandardApp) {
                item {
                    StaggeredEntrance(index = 2) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        try {
                                            val intent = Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.fromParts("package", appUsage.packageName, null)
                                            ).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            }
                                            context.startActivity(intent)
                                        } catch (_: Exception) {}
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "System App Settings",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Manage data permissions & background usage",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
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
