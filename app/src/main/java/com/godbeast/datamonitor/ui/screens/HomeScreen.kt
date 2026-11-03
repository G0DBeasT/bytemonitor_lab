// Main dashboard screen displaying usage highlights, the usage chart,
// the download/upload gauge, and the selection-aware app breakdown.
package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import android.os.Build
import androidx.compose.material.icons.rounded.Notifications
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
    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    var showCustomRangeDialog by remember { mutableStateOf(false) }

    // Keep the last bar of the chart live while this screen is actually visible, and
    // stop the ticker the moment it leaves — nothing should poll from the background.
    DisposableEffect(viewModel) {
        viewModel.setLiveChartActive(true)
        onDispose { viewModel.setLiveChartActive(false) }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                // Backgrounded: stop the chart ticker. Nothing should poll when the
                // screen is not in front of the user.
                viewModel.setLiveChartActive(false)
            }

            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.setLiveChartActive(true)

                val currentHasAccess = PermissionHelper.hasUsageAccess(context)
                if (currentHasAccess != hasUsageAccess) {
                    hasUsageAccess = currentHasAccess
                    if (currentHasAccess) {
                        viewModel.updateTotalUsage()
                    }
                }

                hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context,
                        android.Manifest.permission.POST_NOTIFICATIONS
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                } else {
                    true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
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

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasNotificationPermission = isGranted
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        userScrollEnabled = true
    ) {
        if (!hasUsageAccess || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission)) {
            item {
                val warnings = remember(hasUsageAccess, hasNotificationPermission) {
                    buildList {
                        if (!hasUsageAccess) add(0) // Usage stats warning
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) add(1) // Notification warning
                    }
                }

                val pagerState = rememberPagerState(pageCount = { warnings.size })

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth(),
                    pageSpacing = 12.dp
                ) { page ->
                    val warningType = warnings[page]
                    StaggeredEntrance {
                        if (warningType == 0) {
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
                                        .also {
                                            // Workaround layout hint to avoid compiler warning about unused import
                                        }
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
                        } else {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bounceClick {
                                        notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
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
                                        imageVector = Icons.Rounded.Notifications,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = stringResource(R.string.msg_notification_permission_disabled),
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
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Both chips hug their own label: the range chip on the
                            // left, the network chip pushed to the right edge.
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
                            onBarClick = { index, _ -> viewModel.selectChartBucket(index) },
                            onSwipe = { delta -> viewModel.shiftChartPeriod(delta) }
                        )
                    }
                }
            }
        }

        /* ---- summary row: download / upload · semi gauge · mobile / wi-fi ---- */
        item {
            val total = viewModel.periodTotalBytes
            val downFraction = if (total > 0) viewModel.periodDownBytes.toFloat() / total else 0f
            val totalText = SizeFormatter.format(total)
            val totalParts = totalText.split(" ")
            val totalValue = totalParts.firstOrNull() ?: "0"
            val totalUnit = totalParts.getOrNull(1) ?: "B"

            StaggeredEntrance(index = 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HomeStatRow(
                            icon = AppIcons.Download,
                            label = stringResource(R.string.label_download),
                            value = SizeFormatter.format(viewModel.periodDownBytes),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                            alignEnd = false
                        )
                        HomeStatRow(
                            icon = AppIcons.Upload,
                            label = stringResource(R.string.label_upload),
                            value = SizeFormatter.format(viewModel.periodUpBytes),
                            tint = MaterialTheme.colorScheme.primary,
                            alignEnd = false
                        )
                    }

                    UsageSemiGauge(
                        downFraction = downFraction,
                        totalValue = totalValue,
                        totalUnit = totalUnit,
                        // Sweep on a new period, a tapped bar or a different network
                        // filter - not on every poll while the screen is open.
                        animateKey = listOf(
                            viewModel.chartRange,
                            viewModel.chartPeriodOffset,
                            viewModel.chartSelectedIndex,
                            selectedChartType
                        )
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HomeStatRow(
                            icon = AppIcons.Mobile,
                            label = stringResource(R.string.label_mobile),
                            value = SizeFormatter.format(viewModel.periodMobileBytes),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            alignEnd = true
                        )
                        HomeStatRow(
                            icon = AppIcons.Wifi,
                            label = stringResource(R.string.label_wifi),
                            value = SizeFormatter.format(viewModel.periodWifiBytes),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            alignEnd = true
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

/** One label/value pair of the Home summary row. */
@Composable
private fun HomeStatRow(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    alignEnd: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (alignEnd) Arrangement.End else Arrangement.Start,
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
    ) {
        if (!alignEnd) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
            Spacer(modifier = Modifier.width(5.dp))
        }

        Column(
            horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.defaultMinSize(minWidth = 58.dp)
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 7.5.sp,
                    letterSpacing = 0.35.sp,
                    lineHeight = 9.sp
                ),
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.58f),
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                    fontFeatureSettings = "tnum"
                ),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }

        if (alignEnd) {
            Spacer(modifier = Modifier.width(5.dp))
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(12.dp))
        }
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
