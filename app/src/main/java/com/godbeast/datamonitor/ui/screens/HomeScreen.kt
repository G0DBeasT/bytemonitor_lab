// Main dashboard screen displaying usage highlights, the usage chart,
// the download/upload gauge, and the selection-aware app breakdown.
package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.domain.chart.ChartRange
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.components.AppIcons
import com.godbeast.datamonitor.ui.components.AppUsageSkeletonShimmer
import com.godbeast.datamonitor.ui.components.HomeUpdateBanner
import com.godbeast.datamonitor.ui.components.charts.ChartNetworkSelector
import com.godbeast.datamonitor.ui.components.charts.ChartPeriodTitle
import com.godbeast.datamonitor.ui.components.charts.ChartRangeSelector
import com.godbeast.datamonitor.ui.components.charts.InteractiveScrubBarChart
import com.godbeast.datamonitor.ui.components.charts.UsageBarChart
import com.godbeast.datamonitor.ui.components.charts.UsageSemiGauge
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.theme.shimmer
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.utils.SizeFormatter
import java.util.Calendar
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.godbeast.datamonitor.ui.components.RestrictedSettingsSheet
import com.godbeast.datamonitor.utils.PermissionHelper
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    onNavigateToUsage: (Calendar, Offset?) -> Unit = { _, _ -> },
    onAppClick: (AppUsageInfo) -> Unit = {},
    onGraphPanStateChanged: (Boolean) -> Unit = {},
    isHomeVisible: Boolean = true,
    showUpdateBanner: Boolean = false,
    latestUpdateVersion: String? = null,
    onOpenUpdateScreen: () -> Unit = {},
    scrollToTopEvents: Flow<Unit> = emptyFlow(),
) {
    val selectedChartType by viewModel.selectedChartType

    val context = androidx.compose.ui.platform.LocalContext.current
    var hasUsageAccess by remember { mutableStateOf(PermissionHelper.hasUsageAccess(context)) }
    val mayBeEcmRestricted = remember { PermissionHelper.mayBeRestrictedByAndroid15Ecm(context) }
    var showRestrictedSheet by remember { mutableStateOf(false) }
    var hasOpenedAppInfo by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }

    var showCustomRangeDialog by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val latestIsHomeVisible by rememberUpdatedState(isHomeVisible)
    var hasObservedInitialResume by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val currentHasAccess = PermissionHelper.hasUsageAccess(context)
                val permissionChanged = currentHasAccess != hasUsageAccess
                hasUsageAccess = currentHasAccess
                if (!hasObservedInitialResume) {
                    hasObservedInitialResume = true
                    if (permissionChanged && currentHasAccess) {
                        viewModel.updateTotalUsage()
                    }
                } else if (currentHasAccess && latestIsHomeVisible) {
                    viewModel.refreshOnReturn()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val usageAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val currentHasAccess = PermissionHelper.hasUsageAccess(context)
        hasUsageAccess = currentHasAccess
        if (currentHasAccess) {
            showRestrictedSheet = false
            viewModel.updateTotalUsage()
        } else if (mayBeEcmRestricted) {
            showRestrictedSheet = true
        }
    }

    val appInfoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val currentHasAccess = PermissionHelper.hasUsageAccess(context)
        hasUsageAccess = currentHasAccess
        if (currentHasAccess) {
            showRestrictedSheet = false
            viewModel.updateTotalUsage()
        } else {
            hasOpenedAppInfo = true
            showRestrictedSheet = true
        }
    }

    val displayApps = remember(viewModel.homeApps, selectedChartType) {
        viewModel.homeApps.asSequence().filter { app ->
            when (selectedChartType) {
                ChartType.MOBILE -> app.cellUsage > 0
                ChartType.WIFI -> app.wifiUsage > 0
                else -> app.totalUsage > 0
            }
        }.sortedByDescending { app ->
            when (selectedChartType) {
                ChartType.MOBILE -> app.cellUsage
                ChartType.WIFI -> app.wifiUsage
                else -> app.totalUsage
            }
        }.toList()
    }

    val maxUsageBytes = remember(displayApps, selectedChartType) {
        displayApps.firstOrNull()?.let { app ->
            when (selectedChartType) {
                ChartType.MOBILE -> app.cellUsage
                ChartType.WIFI -> app.wifiUsage
                else -> app.totalUsage
            }
        }?.coerceAtLeast(1L) ?: 1L
    }

    val listState = rememberLazyListState()
    LaunchedEffect(scrollToTopEvents) {
        scrollToTopEvents.collectLatest {
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                if (listState.firstVisibleItemIndex > 12) {
                    listState.scrollToItem(12)
                }
                listState.animateScrollToItem(0)
            }
        }
    }

    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 0.dp, bottom = 80.dp + navBarsBottom),
        verticalArrangement = Arrangement.Top,
        userScrollEnabled = true
    ) {
        if (!hasUsageAccess) {
            item {
                StaggeredEntrance {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .bounceClick {
                                usageAccessLauncher.launch(PermissionHelper.buildUsageAccessIntent(context))
                            },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.error.copy(alpha = 0.2f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.msg_usage_stats_permission_disabled),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        /* ---- unified compact top header + month navigation + unboxed edge-to-edge chart ---- */
        item {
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
                                    showCustomRangeDialog = true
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

                    HomeUpdateBanner(
                        visible = showUpdateBanner,
                        latestVersion = latestUpdateVersion,
                        onClick = onOpenUpdateScreen,
                    )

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
                                isScrubbing = panning
                                onGraphPanStateChanged(panning)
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

        /* ---- expanded summary row: download · upload · central semi gauge · mobile · wi-fi ---- */
        item {
            val total = viewModel.periodTotalBytes
            val downFraction = if (total > 0) viewModel.periodDownBytes.toFloat() / total else 0f
            val totalText = SizeFormatter.format(total)
            val totalParts = totalText.split(" ")
            val totalValue = totalParts.firstOrNull() ?: "0"
            val totalUnit = totalParts.getOrNull(1) ?: "B"

            StaggeredEntrance(index = 1) {
                val extendedColors = com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors.current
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
                                tint = extendedColors.statDownloadTint,
                                compact = compact,
                                modifier = Modifier.weight(1f)
                            )
                            HomeStatCell(
                                icon = AppIcons.Upload,
                                label = stringResource(R.string.label_upload),
                                value = SizeFormatter.format(viewModel.periodUpBytes),
                                tint = extendedColors.statUploadTint,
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
                                isLoading = isScrubbing || viewModel.isChartLoading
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

        /* ---- app breakdown for the selected period or bar ---- */
        if (hasUsageAccess) {
            item(key = "apps_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.chart_apps_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = viewModel.homeAppsScope,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (isScrubbing || viewModel.isHomeAppsLoading) {
                item(key = "apps_shimmer") {
                    AppUsageSkeletonShimmer(
                        rowCount = 6,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            } else if (displayApps.isEmpty()) {
                item(key = "no_apps_data") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.msg_no_usage_data),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = displayApps,
                    key = { _, it -> it.packageName }
                ) { index, appUsage ->
                    val displayUsage = when (selectedChartType) {
                        ChartType.MOBILE -> appUsage.cellUsage
                        ChartType.WIFI -> appUsage.wifiUsage
                        else -> appUsage.totalUsage
                    }

                    StaggeredEntrance(index = index + 2) {
                        AppUsageItem(
                            appUsage = appUsage,
                            displayUsage = displayUsage,
                            maxUsageBytes = maxUsageBytes,
                            onClick = { onAppClick(appUsage) }
                        )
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

    if (showRestrictedSheet && !hasUsageAccess) {
        RestrictedSettingsSheet(
            hasOpenedAppInfo = hasOpenedAppInfo,
            onOpenAppInfo = {
                showRestrictedSheet = false
                appInfoLauncher.launch(PermissionHelper.buildAppInfoIntent(context))
            },
            onRetryUsageAccess = {
                showRestrictedSheet = false
                usageAccessLauncher.launch(PermissionHelper.buildUsageAccessIntent(context))
            },
            onDismiss = { showRestrictedSheet = false },
        )
    }
}

/**
 * Date range picker used by the chart period selector when "Custom" is chosen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomChartRangeDialog(
    initialStartMillis: Long,
    initialEndMillis: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long, Long) -> Unit,
) {
    val today = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }
    val defaultStart = remember(initialStartMillis) {
        if (initialStartMillis > 0L) initialStartMillis
        else Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -29) }.timeInMillis
    }
    val defaultEnd = remember(initialEndMillis) {
        if (initialEndMillis > 0L) initialEndMillis else System.currentTimeMillis()
    }

    val rangeState = rememberDateRangePickerState(
        initialSelectedStartDateMillis = defaultStart,
        initialSelectedEndDateMillis = defaultEnd,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= today
        }
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.chart_custom_range),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                DateRangePicker(
                    state = rangeState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp),
                    showModeToggle = false,
                    title = null,
                    headline = null,
                    colors = DatePickerDefaults.colors(
                        containerColor = Color.Transparent
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                    TextButton(
                        enabled = rangeState.selectedStartDateMillis != null &&
                                rangeState.selectedEndDateMillis != null,
                        onClick = {
                            val start = rangeState.selectedStartDateMillis
                            val end = rangeState.selectedEndDateMillis
                            if (start != null && end != null) {
                                onConfirm(start, end)
                            }
                        }
                    ) {
                        Text(stringResource(R.string.btn_ok))
                    }
                }
            }
        }
    }
}

/** One compact cell of the single-line Home summary row. */
@Composable
fun HomeStatCell(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    // The cell is weighted by the parent Row, so it never forces the five-cell
    // line wider than the screen. Long values step down before they ellipsize.
    val valueSize = when {
        value.length >= 10 -> if (compact) 9.sp else 11.sp
        value.length >= 8 -> if (compact) 10.sp else 12.sp
        else -> if (compact) 11.sp else 13.5.sp
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(if (compact) 12.dp else 13.dp)
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 7.5.sp else 8.5.sp,
                letterSpacing = 0.25.sp,
                lineHeight = 10.sp
            ),
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = valueSize,
                lineHeight = (valueSize.value + 2f).sp,
                fontFeatureSettings = "tnum"
            ),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

fun getAppBadgeColor(appName: String): Color {
    val lower = appName.lowercase()
    return when {
        lower.contains("tethering") || lower.contains("hotspot") -> Color(0xFF7C8798)
        lower.contains("instagram") -> Color(0xFFE1306C)
        lower.contains("removed") -> Color(0xFF9AA0A6)
        lower.contains("play store") -> Color(0xFF34A853)
        lower.contains("chrome") -> Color(0xFF4285F4)
        lower.contains("brave") -> Color(0xFFFB542B)
        lower.contains("smash karts") -> Color(0xFF5B8DEF)
        lower.contains("youtube") -> Color(0xFFEA4335)
        lower.contains("whatsapp") -> Color(0xFF25D366)
        lower.contains("spotify") -> Color(0xFF1DB954)
        lower.contains("telegram") -> Color(0xFF2AABEE)
        else -> {
            val palette = listOf(
                Color(0xFF4285F4),
                Color(0xFF34A853),
                Color(0xFFFBBC05),
                Color(0xFFEA4335),
                Color(0xFF9C27B0),
                Color(0xFF00BCD4),
                Color(0xFFFF9800),
                Color(0xFF009688)
            )
            palette[kotlin.math.abs(appName.hashCode()) % palette.size]
        }
    }
}
