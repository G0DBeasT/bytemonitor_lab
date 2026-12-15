// Scaffold container coordinating bottom navigation bar destination switching
// and binding activity-level lifecycle events to screen-level parameters.
package com.godbeast.datamonitor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.ui.components.FloatingCapsuleNavigationBar
import com.godbeast.datamonitor.ui.components.TopUpdatePopupBanner
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.ui.viewmodels.AppUsageViewModel
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel
import com.godbeast.datamonitor.ui.viewmodels.SpeedTestViewModel
import com.godbeast.datamonitor.ui.viewmodels.UpdateViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
sealed interface Destination {
    @Serializable
    data object Home : Destination

    @Serializable
    data object SpeedTest : Destination

    @Serializable
    data object Usage : Destination

    @Serializable
    data object Settings : Destination

    @Serializable
    data object Widgets : Destination
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun MainScreen(
    homeViewModel: HomeViewModel,
    speedTestViewModel: SpeedTestViewModel,
    appUsageViewModel: AppUsageViewModel,
    settingsViewModel: SettingsViewModel,
    updateViewModel: UpdateViewModel,
    homeTabRequestToken: Int = 0,
    initialDestination: Destination = Destination.Home,
    onCheckForUpdates: () -> Unit = {},
) {
    val initialPage = when (initialDestination) {
        Destination.SpeedTest -> 1
        Destination.Settings -> 2
        else -> 0
    }
    val pagerState = rememberPagerState(initialPage = initialPage) { 3 }
    val coroutineScope = rememberCoroutineScope()

    val homeScrollToTop = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    val speedTestScrollToTop = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    val settingsScrollToTop = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }

    val onTabSelected: (Destination) -> Unit = { destination ->
        val targetPage = when (destination) {
            Destination.Home -> 0
            Destination.SpeedTest -> 1
            Destination.Settings -> 2
            else -> 0
        }
        if (pagerState.currentPage == targetPage && pagerState.targetPage == targetPage) {
            when (targetPage) {
                0 -> homeScrollToTop.tryEmit(Unit)
                1 -> speedTestScrollToTop.tryEmit(Unit)
                2 -> settingsScrollToTop.tryEmit(Unit)
            }
        } else {
            coroutineScope.launch {
                pagerState.animateScrollToPage(targetPage)
            }
        }
    }

    val updateUiState by updateViewModel.uiState.collectAsState()
    var widgetsOpen by remember { mutableStateOf(initialDestination == Destination.Widgets) }
    var networkInfoOpen by remember { mutableStateOf(false) }
    var cellInfoOpen by remember { mutableStateOf(false) }
    var backupSettingsOpen by remember { mutableStateOf(false) }
    var historyRefreshToken by remember { mutableIntStateOf(0) }
    var selectedAppForDetail by remember { mutableStateOf<AppUsageInfo?>(null) }
    val isDetailOpen = selectedAppForDetail != null
    val hasOpenOverlay = widgetsOpen || networkInfoOpen || cellInfoOpen || backupSettingsOpen || isDetailOpen || updateUiState.isUpdateScreenOpen
    var isGraphPanning by remember { mutableStateOf(false) }

    LaunchedEffect(homeTabRequestToken) {
        if (homeTabRequestToken > 0) {
            widgetsOpen = false
            networkInfoOpen = false
            cellInfoOpen = false
            backupSettingsOpen = false
            selectedAppForDetail = null
            updateViewModel.closeUpdateScreen()
            pagerState.animateScrollToPage(0)
        }
    }

    val activeTabDestination = when (pagerState.currentPage) {
        0 -> Destination.Home
        1 -> Destination.SpeedTest
        else -> Destination.Settings
    }

    BackHandler(enabled = !hasOpenOverlay && pagerState.currentPage != 0) {
        coroutineScope.launch {
            pagerState.animateScrollToPage(0)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    val context = LocalContext.current
    val repository = remember { UserPreferencesRepository(context.applicationContext) }

    // Silently refresh Home whenever it becomes visible again (returning from Settings, AppDetail, Widgets, or UpdateScreen)
    val isHomeVisible = pagerState.currentPage == 0 && !hasOpenOverlay
    var wasHomeVisible by remember { mutableStateOf(isHomeVisible) }
    LaunchedEffect(isHomeVisible) {
        if (isHomeVisible && !wasHomeVisible) {
            homeViewModel.refreshOnReturn()
        }
        wasHomeVisible = isHomeVisible
    }

    val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
    val isWideScreen = windowAdaptiveInfo.windowSizeClass.isWidthAtLeastBreakpoint(600)

    Box(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxSize()) {
            if (isWideScreen) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    var railHomeCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationRailItem(
                        modifier = Modifier.onGloballyPositioned { railHomeCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeTabDestination == Destination.Home) Icons.Filled.Home else Icons.Outlined.Home,
                                contentDescription = stringResource(R.string.title_home)
                            )
                        },
                        label = { Text(stringResource(R.string.title_home), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeTabDestination == Destination.Home,
                        onClick = { onTabSelected(Destination.Home) }
                    )
                    var railSpeedCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationRailItem(
                        modifier = Modifier.onGloballyPositioned { railSpeedCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeTabDestination == Destination.SpeedTest) Icons.Filled.Speed else Icons.Outlined.Speed,
                                contentDescription = stringResource(R.string.nav_speed_test)
                            )
                        },
                        label = { Text(stringResource(R.string.nav_speed_test), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeTabDestination == Destination.SpeedTest,
                        onClick = { onTabSelected(Destination.SpeedTest) }
                    )
                    var railSettingsCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationRailItem(
                        modifier = Modifier.onGloballyPositioned { railSettingsCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeTabDestination == Destination.Settings) Icons.Filled.Settings else Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.title_settings)
                            )
                        },
                        label = { Text(stringResource(R.string.title_settings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeTabDestination == Destination.Settings,
                        onClick = { onTabSelected(Destination.Settings) }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { innerPadding ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    // Swipeable Page Container between Home, Speed Test, and Settings
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        userScrollEnabled = !hasOpenOverlay && !isGraphPanning
                    ) { page ->
                        val pageOffset = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                        val absOffset = kotlin.math.abs(pageOffset).coerceIn(0f, 1f)

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    // Morphe page transition effect: subtle scale and gentle fade
                                    val scale = 1f - 0.05f * absOffset
                                    val alphaVal = 1f - 0.2f * absOffset
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = alphaVal
                                }
                        ) {
                            when (page) {
                                0 -> HomeScreen(
                                    viewModel = homeViewModel,
                                    onNavigateToUsage = { _, _ -> },
                                    onAppClick = { app ->
                                        selectedAppForDetail = app
                                    },
                                    onGraphPanStateChanged = { isGraphPanning = it },
                                    isHomeVisible = isHomeVisible,
                                    showUpdateBanner = updateUiState.showHomeBanner,
                                    latestUpdateVersion = updateUiState.latestRelease?.versionClean,
                                    onOpenUpdateScreen = { updateViewModel.openUpdateScreen() },
                                    scrollToTopEvents = homeScrollToTop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                1 -> SpeedTestScreen(
                                    viewModel = speedTestViewModel,
                                    scrollToTopEvents = speedTestScrollToTop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                2 -> SettingsScreen(
                                    viewModel = settingsViewModel,
                                    onOpenWidgets = { widgetsOpen = true },
                                    onOpenNetworkInfo = { networkInfoOpen = true },
                                    onOpenCellInfo = { cellInfoOpen = true },
                                    onOpenBackupSettings = { backupSettingsOpen = true },
                                    onCheckForUpdates = onCheckForUpdates,
                                    onOpenReleaseHistory = { updateViewModel.openReleaseHistory() },
                                    historyRefreshToken = historyRefreshToken,
                                    scrollToTopEvents = settingsScrollToTop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }

                    // Floating Morphe Navigation Capsule (covered cleanly by root-level fullscreen overlays)
                    if (!isWideScreen) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(bottom = 8.dp)
                        ) {
                            val currentFraction = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 2f)
                            FloatingCapsuleNavigationBar(
                                activeDestination = activeTabDestination,
                                onNavigate = { destination, _ -> onTabSelected(destination) },
                                pagerOffsetFraction = currentFraction
                            )
                        }
                    }
                }
            }
        }

        // Fullscreen Widgets Page Overlay (root-level sibling so it slides cleanly over Settings & bottom capsule)
        AnimatedVisibility(
            visible = widgetsOpen,
            enter = slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(350, easing = EaseOutCubic)
            ) + fadeIn(animationSpec = tween(250)),
            exit = slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(300, easing = EaseOutCubic)
            ) + fadeOut(animationSpec = tween(200))
        ) {
            WidgetsScreen(
                context = context,
                repository = repository,
                onBack = { widgetsOpen = false },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Fullscreen Network Info Page Overlay
        AnimatedVisibility(
            visible = networkInfoOpen,
            enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(350, easing = EaseOutCubic)) + fadeIn(tween(250)),
            exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300, easing = EaseOutCubic)) + fadeOut(tween(200))
        ) {
            NetworkInfoScreen(
                onBack = { networkInfoOpen = false },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Fullscreen Cell Info Page Overlay
        AnimatedVisibility(
            visible = cellInfoOpen,
            enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(350, easing = EaseOutCubic)) + fadeIn(tween(250)),
            exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300, easing = EaseOutCubic)) + fadeOut(tween(200))
        ) {
            CellInfoScreen(
                onBack = { cellInfoOpen = false },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Fullscreen Backup & Restore Page Overlay
        AnimatedVisibility(
            visible = backupSettingsOpen,
            enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(350, easing = EaseOutCubic)) + fadeIn(tween(250)),
            exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300, easing = EaseOutCubic)) + fadeOut(tween(200))
        ) {
            BackupSettingsScreen(
                onBack = { backupSettingsOpen = false },
                onHistoryUpdated = {
                    historyRefreshToken++
                    homeViewModel.invalidateArchiveCachesAndReload()
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // App Detail Page Overlay (same layout as Home's chart & summary for an individual app)
        AnimatedVisibility(
            visible = isDetailOpen,
            enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(350, easing = EaseOutCubic)) + fadeIn(tween(250)),
            exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300, easing = EaseOutCubic)) + fadeOut(tween(200))
        ) {
            selectedAppForDetail?.let { appInfo ->
                AppDetailScreen(
                    appUsage = appInfo,
                    onBack = { selectedAppForDetail = null },
                    initialRange = homeViewModel.chartRange,
                    initialChartType = homeViewModel.selectedChartType.value,
                    initialPeriodOffset = homeViewModel.chartPeriodOffset,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Morphe-style Top Update Popup Banner (drops from top whenever an update is detected)
        TopUpdatePopupBanner(
            visible = updateUiState.showTopUpdatePopup && !updateUiState.isUpdateScreenOpen,
            latestTag = updateUiState.latestRelease?.tagName,
            onClick = { updateViewModel.openUpdateScreen() },
            onDismiss = { updateViewModel.dismissTopUpdatePopup() },
            modifier = Modifier.align(Alignment.TopCenter),
        )

        // Fullscreen Morphe-style Update & Changelog Page Overlay
        AnimatedVisibility(
            visible = updateUiState.isUpdateScreenOpen,
            enter = slideInHorizontally(initialOffsetX = { it }, animationSpec = tween(350, easing = EaseOutCubic)) + fadeIn(tween(250)),
            exit = slideOutHorizontally(targetOffsetX = { it }, animationSpec = tween(300, easing = EaseOutCubic)) + fadeOut(tween(200))
        ) {
            UpdateScreen(
                viewModel = updateViewModel,
                onClose = { updateViewModel.closeUpdateScreen() },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
