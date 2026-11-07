// Main dashboard screen displaying usage highlights, the usage chart,
// the download/upload gauge, and the selection-aware app breakdown.
package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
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
import com.godbeast.datamonitor.ui.components.AppIcons
import com.godbeast.datamonitor.ui.components.ChartNetworkSelector
import com.godbeast.datamonitor.ui.components.ChartRange
import com.godbeast.datamonitor.ui.components.ChartRangeSelector
import com.godbeast.datamonitor.ui.components.UsageBarChart
import com.godbeast.datamonitor.ui.components.UsageSemiGauge
import com.godbeast.datamonitor.ui.theme.ChipMetrics
import com.godbeast.datamonitor.ui.theme.GaugeMetrics
import com.godbeast.datamonitor.ui.theme.HomeSummaryMetrics
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.theme.shimmer
import com.godbeast.datamonitor.ui.viewmodels.HomeAppUsage
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.utils.SizeFormatter
import java.util.Calendar
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.godbeast.datamonitor.utils.PermissionHelper
import com.godbeast.datamonitor.utils.LiveRefreshEffect
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    onNavigateToUsage: (Calendar, Offset?) -> Unit = { _, _ -> },
) {
    val selectedChartType by viewModel.selectedChartType

    val context = androidx.compose.ui.platform.LocalContext.current
    var hasUsageAccess by remember { mutableStateOf(PermissionHelper.hasUsageAccess(context)) }

    var showCustomRangeDialog by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val currentHasAccess = PermissionHelper.hasUsageAccess(context)
                if (currentHasAccess != hasUsageAccess) {
                    hasUsageAccess = currentHasAccess
                    if (currentHasAccess) {
                        viewModel.updateTotalUsage()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // GlassWire-style live refresh: while this screen is visible, re-pull usage
    // counters on a short cadence so the totals and the bar graph stay current.
    // The loop stops automatically when the app is backgrounded or navigated away.
    val liveRefreshSeconds by viewModel.liveRefreshSeconds.collectAsState()
    LiveRefreshEffect(intervalSeconds = liveRefreshSeconds, enabled = hasUsageAccess) {
        viewModel.refreshLive()
    }

    val usageAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        val currentHasAccess = PermissionHelper.hasUsageAccess(context)
        hasUsageAccess = currentHasAccess
        if (currentHasAccess) {
            viewModel.updateTotalUsage()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        userScrollEnabled = true
    ) {
        if (!hasUsageAccess) {
            item {
                StaggeredEntrance {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bounceClick {
                                val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                usageAccessLauncher.launch(intent)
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

        /* ---- chart card: period + network filters, navigation, thin bars ---- */
        item {
            val isChartLoading = viewModel.chartDates.isEmpty()
            StaggeredEntrance(index = 0) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shimmer(visible = isChartLoading, shape = RoundedCornerShape(24.dp)),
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
                                }
                            )
                            Spacer(modifier = Modifier.width(ChipMetrics.gap))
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
                    // This is a CONTENT width: the LazyColumn hands this row the
                    // screen width minus its 24dp horizontal padding. The preview
                    // runs the identical test as a container query on the same
                    // content box, so both switch at the same real width.
                    val compact = maxWidth < HomeSummaryMetrics.compactBreakpoint
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                vertical = if (compact) HomeSummaryMetrics.compactRowPaddingV
                                else HomeSummaryMetrics.rowPaddingV
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(
                            if (compact) HomeSummaryMetrics.compactRowGap else HomeSummaryMetrics.rowGap
                        )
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
                            width = if (compact) GaugeMetrics.compactWidth else GaugeMetrics.width,
                            height = if (compact) GaugeMetrics.compactHeight else GaugeMetrics.height,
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

        /* ---- app breakdown for the selected period or bar ---- */
        if (viewModel.homeApps.isNotEmpty()) {
            item {
                StaggeredEntrance(index = 2) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.chart_apps_title),
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = viewModel.homeAppsScope,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            val maxApp = viewModel.homeApps.maxOf { it.totalBytes }.coerceAtLeast(1L)
                            viewModel.homeApps.forEach { app ->
                                HomeAppRow(app = app, maxBytes = maxApp)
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

/**
 * Date range picker used by the chart period selector when "Custom" is chosen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomChartRangeDialog(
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
private fun HomeStatCell(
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
        value.length >= HomeSummaryMetrics.VALUE_LONG_LENGTH ->
            if (compact) HomeSummaryMetrics.compactValueFontSizeLong else HomeSummaryMetrics.valueFontSizeLong
        value.length >= HomeSummaryMetrics.VALUE_MID_LENGTH ->
            if (compact) HomeSummaryMetrics.compactValueFontSizeMid else HomeSummaryMetrics.valueFontSizeMid
        else -> if (compact) HomeSummaryMetrics.compactValueFontSize else HomeSummaryMetrics.valueFontSize
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(
            if (compact) HomeSummaryMetrics.compactCellGap else HomeSummaryMetrics.cellGap
        )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(
                if (compact) HomeSummaryMetrics.compactIconSize else HomeSummaryMetrics.iconSize
            )
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) HomeSummaryMetrics.compactLabelFontSize
                else HomeSummaryMetrics.labelFontSize,
                letterSpacing = if (compact) HomeSummaryMetrics.compactLabelLetterSpacing
                else HomeSummaryMetrics.labelLetterSpacing,
                lineHeight = HomeSummaryMetrics.labelLineHeight
            ),
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = valueSize,
                lineHeight = (valueSize.value + 1f).sp,
                fontFeatureSettings = "tnum"
            ),
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Compact app row used by the Home breakdown card. */
@Composable
private fun HomeAppRow(app: HomeAppUsage, maxBytes: Long) {
    val share = (app.totalBytes.toFloat() / maxBytes.toFloat()).coerceIn(0.04f, 1f)
    val mobileFraction = if (app.totalBytes > 0) {
        app.mobileBytes.toFloat() / app.totalBytes.toFloat()
    } else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (app.icon != null) {
                Image(
                    bitmap = app.icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = app.appName.take(1).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(modifier = Modifier.width(9.dp))

            Text(
                text = app.appName,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Spacer(modifier = Modifier.width(8.dp))

            Text(
                text = SizeFormatter.format(app.totalBytes),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.5.sp),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth(share)
                .height(4.dp)
                .clip(RoundedCornerShape(percent = 50))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                val wifiWeight = (1f - mobileFraction).coerceIn(0.02f, 1f)
                val mobileWeight = mobileFraction.coerceIn(0.02f, 1f)
                Box(
                    modifier = Modifier
                        .weight(wifiWeight)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.secondary)
                )
                Box(
                    modifier = Modifier
                        .weight(mobileWeight)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}
