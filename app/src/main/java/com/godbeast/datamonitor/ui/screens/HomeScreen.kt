// Main dashboard screen displaying usage highlights, the usage chart,
// the download/upload gauge, and the selection-aware app breakdown.
package com.godbeast.datamonitor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.components.AppUsageSkeletonShimmer
import com.godbeast.datamonitor.ui.components.RestrictedSettingsSheet
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.utils.PermissionHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import java.util.Calendar

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    modifier: Modifier = Modifier,
    onNavigateToUsage: (Calendar, Offset?) -> Unit = { _, _ -> },
    onAppClick: (AppUsageInfo) -> Unit = {},
    onGraphPanStateChanged: (Boolean) -> Unit = {},
    isHomeVisible: Boolean = true,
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

    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val appQuery = rememberTextFieldState()
    BackHandler(enabled = isHomeVisible && hasUsageAccess && searchOpen) {
        appQuery.clearText()
        searchOpen = false
    }
    val displayApps = viewModel.displayApps
    val matchingApps = matchingUsageApps(displayApps, appQuery.text.toString())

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
    val searching = searchOpen && hasUsageAccess
    var resultsTop by rememberSaveable { mutableIntStateOf(0) }
    var resultHeight by rememberSaveable { mutableIntStateOf(0) }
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
        modifier = modifier.fillMaxSize().then(if (searching && isHomeVisible) Modifier.imePadding() else Modifier),
        contentPadding = PaddingValues(bottom = if (searching && WindowInsets.isImeVisible) 0.dp else 80.dp + navBarsBottom),
        verticalArrangement = Arrangement.Top,
        userScrollEnabled = true
    ) {
        if (!hasUsageAccess) {
            item(key = "usage_permission", contentType = "usage_permission") {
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
        item(key = "usage_chart", contentType = "usage_chart") {
            HomeUsageChart(
                viewModel, selectedChartType, hasUsageAccess,
                onCustomRange = { showCustomRangeDialog = true },
                onScrub = { panning ->
                    isScrubbing = panning
                    onGraphPanStateChanged(panning)
                },
            )
        }

        /* ---- expanded summary row: download · upload · central semi gauge · mobile · wi-fi ---- */
        item(key = "usage_summary", contentType = "usage_summary") {
            HomeUsageSummary(viewModel, isScrubbing)
        }

        /* ---- app breakdown for the selected period or bar ---- */
        if (hasUsageAccess) {
            item(key = "apps_header", contentType = "apps_header") {
                HomeAppsHeader(
                    scope = viewModel.homeAppsScope,
                    query = appQuery,
                    expanded = searching,
                    onSearchOpenChange = { open ->
                        if (open) {
                            val visible = listState.layoutInfo.visibleItemsInfo
                            val firstApp = visible.firstOrNull { it.contentType == "app_usage" }
                            resultsTop = firstApp?.offset ?: 0
                            resultHeight = firstApp?.size ?: 0
                        }
                        searchOpen = open
                    },
                    isHomeVisible = isHomeVisible,
                )
            }

            if (isScrubbing || viewModel.isHomeAppsLoading) {
                item(key = "apps_shimmer", contentType = "apps_shimmer") {
                    AppUsageSkeletonShimmer(
                        rowCount = 6,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            } else if (matchingApps.isEmpty()) {
                item(key = "no_apps_data", contentType = "no_apps_data") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(
                                if (displayApps.isEmpty()) R.string.msg_no_usage_data else R.string.no_matching_apps
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = matchingApps,
                    key = { _, it -> it.packageName },
                    contentType = { _, _ -> "app_usage" },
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
                            onClick = remember(onAppClick, appUsage) { { onAppClick(appUsage) } }
                        )
                    }
                }
            }
            // When filtering a partially scrolled list, reserve only the missing space
            // below the results. Otherwise LazyColumn scrolls back to fill the viewport.
            if (searching && resultHeight > 0 && matchingApps.size < displayApps.size) {
                val resultsEnd = resultsTop + resultHeight * matchingApps.size.coerceAtLeast(1)
                item(key = "search_space", contentType = "search_space") {
                    Spacer(
                        Modifier.layout { spacer, constraints ->
                            val viewport = spacer.measure(constraints).height
                            layout(0, (viewport - resultsEnd).coerceAtLeast(0)) {}
                        }.fillParentMaxHeight()
                    )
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
