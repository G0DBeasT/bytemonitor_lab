// Scaffold container coordinating bottom navigation bar destination switching
// and binding activity-level lifecycle events to screen-level parameters.
package com.godbeast.datamonitor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.Serializable
import kotlinx.coroutines.launch
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.ui.components.ChartType
import com.godbeast.datamonitor.ui.components.FloatingCapsuleNavigationBar
import com.godbeast.datamonitor.ui.screens.WidgetsScreen
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.ui.platform.LocalContext
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.ui.viewmodels.AppUsageViewModel
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel

@Serializable
sealed interface Destination {
    @Serializable
    data object Home : Destination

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
    appUsageViewModel: AppUsageViewModel,
    settingsViewModel: SettingsViewModel,
    initialDestination: Destination = Destination.Home,
    onCheckForUpdates: () -> Unit = {},
) {
    val homeScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val settingsScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val systemAppsScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val initialPage = if (initialDestination == Destination.Settings) 1 else 0
    val pagerState = rememberPagerState(initialPage = initialPage) { 2 }
    val coroutineScope = rememberCoroutineScope()

    var widgetsOpen by remember { mutableStateOf(initialDestination == Destination.Widgets) }
    var selectedAppForDetail by remember { mutableStateOf<AppUsageInfo?>(null) }
    val isDetailOpen = selectedAppForDetail != null
    var isGraphPanning by remember { mutableStateOf(false) }

    val activeLayoutDestination = if (widgetsOpen) {
        Destination.Widgets
    } else if (pagerState.currentPage == 0) {
        Destination.Home
    } else {
        Destination.Settings
    }

    val currentScrollBehavior = if (activeLayoutDestination == Destination.Settings) settingsScrollBehavior else homeScrollBehavior

    BackHandler(enabled = !appUsageViewModel.isViewingSystemApps && !widgetsOpen && !isDetailOpen && pagerState.currentPage != 0) {
        coroutineScope.launch {
            pagerState.animateScrollToPage(0)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    val context = LocalContext.current
    val repository = remember { UserPreferencesRepository(context.applicationContext) }

    // Update data when switching tabs (skip on initial composition to prevent redundant job cancellations)
    var isFirstPageComposition by remember { mutableStateOf(true) }
    LaunchedEffect(pagerState.currentPage) {
        if (isFirstPageComposition) {
            isFirstPageComposition = false
            return@LaunchedEffect
        }
        if (pagerState.currentPage == 0) {
            homeViewModel.updateTotalUsage()
        }
    }

    val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
    val isWideScreen = windowAdaptiveInfo.windowSizeClass.isWidthAtLeastBreakpoint(600)

    Box(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxSize()) {
            val showGlobalNavRail = isWideScreen && !widgetsOpen && !isDetailOpen
            if (showGlobalNavRail) {
                val navRailAlpha by animateFloatAsState(
                    targetValue = if (widgetsOpen || isDetailOpen) 0f else 1f,
                    animationSpec = tween(300),
                    label = "NavRailAlpha"
                )

                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.graphicsLayer { alpha = navRailAlpha }
                ) {
                    Spacer(modifier = Modifier.weight(1f))
                    var railHomeCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationRailItem(
                        modifier = Modifier.onGloballyPositioned { railHomeCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeLayoutDestination == Destination.Home) Icons.Filled.Home else Icons.Outlined.Home,
                                contentDescription = stringResource(R.string.title_home)
                            )
                        },
                        label = { Text(stringResource(R.string.title_home), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeLayoutDestination == Destination.Home,
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(0)
                            }
                        }
                    )
                    var railSettingsCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationRailItem(
                        modifier = Modifier.onGloballyPositioned { railSettingsCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeLayoutDestination == Destination.Settings) Icons.Filled.Settings else Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.title_settings)
                            )
                        },
                        label = { Text(stringResource(R.string.title_settings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeLayoutDestination == Destination.Settings,
                        onClick = {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(1)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    val showGlobalTopBar = !widgetsOpen && !isDetailOpen && activeLayoutDestination == Destination.Settings
                    if (showGlobalTopBar) {
                        val containerColor by animateColorAsState(
                            targetValue = if (currentScrollBehavior.state.contentOffset < -1f) {
                                MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            animationSpec = tween(durationMillis = 250),
                            label = "TopBarColorAnimation",
                        )

                        val topBarAlpha by animateFloatAsState(
                            targetValue = if (widgetsOpen || isDetailOpen) 0f else 1f,
                            animationSpec = tween(300),
                            label = "TopBarAlpha"
                        )

                        Surface(
                            color = containerColor,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = topBarAlpha },
                        ) {
                            Column(modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .padding(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AnimatedContent(
                                        targetState = activeLayoutDestination,
                                        transitionSpec = {
                                            fadeIn(animationSpec = tween(220)) togetherWith
                                            fadeOut(animationSpec = tween(180))
                                        },
                                        label = "TopBarTitleTransition"
                                    ) { targetDest ->
                                        Text(
                                            text = when (targetDest) {
                                                Destination.Home -> stringResource(R.string.app_name)
                                                Destination.Settings -> stringResource(R.string.title_settings)
                                                else -> ""
                                            },
                                            modifier = Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontSize = 22.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = 0.sp
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                var lastStablePadding by remember { mutableStateOf(PaddingValues()) }

                LaunchedEffect(innerPadding, widgetsOpen) {
                    if (!widgetsOpen) {
                        lastStablePadding = innerPadding
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    // Swipeable Page Container between Home and Settings
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        userScrollEnabled = !appUsageViewModel.isViewingSystemApps && !widgetsOpen && !isDetailOpen && !isGraphPanning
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
                                    onViewSystemApps = {
                                        appUsageViewModel.setSystemAppUsageList(homeViewModel.systemApps)
                                        val netFilter = when (homeViewModel.selectedChartType.value) {
                                            ChartType.MOBILE -> "mobile"
                                            ChartType.WIFI -> "wifi"
                                            else -> "all"
                                        }
                                        appUsageViewModel.setNetworkFilter(netFilter)
                                        appUsageViewModel.isViewingSystemApps = true
                                    },
                                    onAppClick = { app ->
                                        selectedAppForDetail = app
                                    },
                                    onGraphPanStateChanged = { isGraphPanning = it },
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(bottom = lastStablePadding.calculateBottomPadding())
                                        .nestedScroll(homeScrollBehavior.nestedScrollConnection)
                                )
                                1 -> SettingsScreen(
                                    viewModel = settingsViewModel,
                                    onOpenWidgets = { widgetsOpen = true },
                                    onCheckForUpdates = onCheckForUpdates,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(lastStablePadding)
                                        .nestedScroll(settingsScrollBehavior.nestedScrollConnection)
                                )
                            }
                        }
                    }

                    // Fullscreen Widgets Page
                    androidx.compose.animation.AnimatedVisibility(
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
                        BackHandler {
                            widgetsOpen = false
                        }
                        WidgetsScreen(
                            context = context,
                            repository = repository,
                            onBack = { widgetsOpen = false },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Floating Morphe Navigation Capsule
                    val showGlobalBottomBar = !isWideScreen && !widgetsOpen && !isDetailOpen
                    if (showGlobalBottomBar) {
                        val bottomBarAlpha by animateFloatAsState(
                            targetValue = if (widgetsOpen || isDetailOpen) 0f else 1f,
                            animationSpec = tween(300),
                            label = "BottomBarAlpha"
                        )

                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .graphicsLayer { alpha = bottomBarAlpha }
                                .navigationBarsPadding()
                                .padding(bottom = 8.dp)
                        ) {
                            val currentFraction = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
                            FloatingCapsuleNavigationBar(
                                activeDestination = activeLayoutDestination,
                                onNavigate = { destination, _ ->
                                    coroutineScope.launch {
                                        val targetPage = if (destination == Destination.Settings) 1 else 0
                                        pagerState.animateScrollToPage(targetPage)
                                    }
                                },
                                pagerOffsetFraction = currentFraction
                            )
                        }
                    }
                }
            }
        }
    }

    val isViewingSystemApps = appUsageViewModel.isViewingSystemApps
    val filteredSystemAppList by appUsageViewModel.filteredSystemAppUsageList.collectAsState()
    val systemListState = rememberLazyListState()

    AnimatedVisibility(
        visible = isViewingSystemApps,
        enter = fadeIn(animationSpec = tween(300)),
        exit = fadeOut(animationSpec = tween(300))
    ) {
        BackHandler {
            appUsageViewModel.isViewingSystemApps = false
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .nestedScroll(systemAppsScrollBehavior.nestedScrollConnection)
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.title_system_data_usage),
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { appUsageViewModel.isViewingSystemApps = false }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.cd_back)
                                )
                            }
                        },
                        scrollBehavior = systemAppsScrollBehavior,
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
                        )
                    )
                }
            ) { padding ->
                val networkFilter by appUsageViewModel.networkFilter.collectAsState()

                val maxUsageBytes = if (filteredSystemAppList.isNotEmpty()) {
                    filteredSystemAppList.maxOf {
                        when (networkFilter) {
                            "mobile" -> it.cellUsage
                            "wifi" -> it.wifiUsage
                            else -> it.totalUsage
                        }
                    }.coerceAtLeast(1L)
                } else {
                    1L
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .background(MaterialTheme.colorScheme.background),
                    state = systemListState,
                    contentPadding = PaddingValues(bottom = 16.dp),
                    verticalArrangement = Arrangement.Top
                ) {
                    if (filteredSystemAppList.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.msg_no_usage_data),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = filteredSystemAppList,
                            key = { _, it -> it.packageName }
                        ) { _, appUsage ->
                            val displayUsage = when (networkFilter) {
                                "mobile" -> appUsage.cellUsage
                                "wifi" -> appUsage.wifiUsage
                                else -> appUsage.totalUsage
                            }

                            StaggeredEntrance {
                                AppUsageItem(
                                    appUsage = appUsage,
                                    displayUsage = displayUsage,
                                    maxUsageBytes = maxUsageBytes,
                                    modifier = Modifier.animateItem(),
                                    onClick = { selectedAppForDetail = appUsage }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // App Detail Page Overlay (same layout as Home's chart & summary for an individual app)
    androidx.compose.animation.AnimatedVisibility(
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
}
