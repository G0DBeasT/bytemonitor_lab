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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.Serializable
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.ui.screens.WidgetsScreen
import com.godbeast.datamonitor.ui.theme.LocalThemeTransition
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.theme.ThemeTransitionKind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.runtime.NavEntry
import androidx.compose.ui.platform.LocalContext
import com.godbeast.datamonitor.ui.viewmodels.AppUsageViewModel
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.godbeast.datamonitor.ui.dialogs.DonateDialog
import com.godbeast.datamonitor.utils.BillingEvent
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
    val usageScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val settingsScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val systemAppsScrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val backStack = remember { mutableStateListOf(initialDestination) }
    val currentDestination = backStack.last()
    val themeTransition = LocalThemeTransition.current

    fun navigateTo(destination: Destination, origin: Offset? = null, onBeforeNav: (() -> Unit)? = null) {
        if (currentDestination == destination) return
        themeTransition.startTransition(
            origin = origin,
            kind = ThemeTransitionKind.FADE,
            durationMs = 350
        ) {
            onBeforeNav?.invoke()
            backStack.clear()
            backStack.add(destination)
        }
    }

    var activeLayoutDestination by remember { mutableStateOf(initialDestination) }
    LaunchedEffect(currentDestination) {
        if (currentDestination == Destination.Widgets) {
            delay(500)
            activeLayoutDestination = currentDestination
        } else {
            activeLayoutDestination = currentDestination
        }
    }

    val currentScrollBehavior = when (currentDestination) {
        Destination.Home -> homeScrollBehavior
        Destination.Usage -> usageScrollBehavior
        Destination.Settings -> settingsScrollBehavior
        Destination.Widgets -> settingsScrollBehavior
    }

    BackHandler(enabled = (currentDestination != Destination.Home)) {
        if (currentDestination == Destination.Widgets) {
            homeViewModel.isWidgetsOpen = false
        } else {
            backStack.clear()
            backStack.add(Destination.Home)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    var showUsageFilters by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val repository = remember { UserPreferencesRepository(context.applicationContext) }
    val locale = LocalConfiguration.current.locales[0]
    var showDonateDialog by remember { mutableStateOf(false) }
    var isDonationSuccess by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        settingsViewModel.initBilling(context)
    }

    val donationCancelledMessage = stringResource(R.string.msg_donation_cancelled)
    val donationFailedMessage = stringResource(R.string.msg_donation_failed)

    LaunchedEffect(Unit) {
        settingsViewModel.billingEvents.collect { event ->
            when (event) {
                is BillingEvent.Success -> {
                    isDonationSuccess = true
                    showDonateDialog = true
                }
                is BillingEvent.Cancelled -> {
                    snackbarHostState.showSnackbar(donationCancelledMessage)
                }
                is BillingEvent.Error -> {
                    snackbarHostState.showSnackbar(String.format(locale, donationFailedMessage, event.message))
                }
            }
        }
    }

    // Milestone-based support prompt: show a snackbar after sufficient usage.
    val supportBannerDismissed by settingsViewModel.supportBannerDismissed.collectAsState()
    val appLaunchCount by settingsViewModel.appLaunchCount.collectAsState()
    val firstInstallTime by settingsViewModel.firstInstallTime.collectAsState()
    val supportPromptMessage = stringResource(R.string.snackbar_support_prompt)
    val supportPromptAction = stringResource(R.string.snackbar_support_action)

    LaunchedEffect(supportBannerDismissed, appLaunchCount, firstInstallTime) {
        if (!supportBannerDismissed && appLaunchCount >= 5 && firstInstallTime > 0L) {
            val threeDays = 3.days
            if ((System.currentTimeMillis() - firstInstallTime).milliseconds >= threeDays) {
                delay(3.seconds)
                settingsViewModel.dismissSupportBanner()
                val result = snackbarHostState.showSnackbar(
                    message = supportPromptMessage,
                    actionLabel = supportPromptAction,
                    duration = SnackbarDuration.Long
                )
                if (result == SnackbarResult.ActionPerformed) {
                    showDonateDialog = true
                }
            }
        }
    }

    // Update data when switching tabs
    LaunchedEffect(currentDestination) {
        when (currentDestination) {
            Destination.Home -> homeViewModel.updateTotalUsage()
            Destination.Usage -> appUsageViewModel.refreshData(isManual = false)
            else -> {}
        }
    }

    val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
    val isWideScreen = windowAdaptiveInfo.windowSizeClass.isWidthAtLeastBreakpoint(600)

    LaunchedEffect(homeViewModel.isWidgetsOpen) {
        if (homeViewModel.isWidgetsOpen) {
            if (currentDestination != Destination.Widgets) {
                themeTransition.startTransition(kind = ThemeTransitionKind.FADE, durationMs = 350) {
                    backStack.add(Destination.Widgets)
                }
            }
        } else {
            if (currentDestination == Destination.Widgets) {
                themeTransition.startTransition(kind = ThemeTransitionKind.FADE, durationMs = 350) {
                    backStack.removeLastOrNull()
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxSize()) {
            val showGlobalNavRail = isWideScreen && activeLayoutDestination != Destination.Widgets
            if (showGlobalNavRail) {
                val navRailAlpha by animateFloatAsState(
                    targetValue = if (currentDestination == Destination.Widgets) 0f else 1f,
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
                        onClick = { navigateTo(Destination.Home, railHomeCenter) }
                    )
                    var railUsageCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationRailItem(
                        modifier = Modifier.onGloballyPositioned { railUsageCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeLayoutDestination == Destination.Usage) Icons.Filled.Assessment else Icons.Outlined.Assessment,
                                contentDescription = stringResource(R.string.title_app_usage)
                            )
                        },
                        label = { Text(stringResource(R.string.label_usage), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeLayoutDestination == Destination.Usage,
                        onClick = { navigateTo(Destination.Usage, railUsageCenter) }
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
                        onClick = { navigateTo(Destination.Settings, railSettingsCenter) }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                val showGlobalTopBar = activeLayoutDestination != Destination.Widgets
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
                        targetValue = if (currentDestination == Destination.Widgets) 0f else 1f,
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
                            key(activeLayoutDestination) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .padding(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {

                                    Text(
                                        text = when (activeLayoutDestination) {
                                            Destination.Home -> stringResource(R.string.app_name)
                                            Destination.Usage -> stringResource(R.string.title_app_usage)
                                            Destination.Settings -> stringResource(R.string.title_settings)
                                            else -> ""
                                        },
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = if (LocalConfiguration.current.locales[0].language == "ar") 0.sp else (-0.5).sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    if (activeLayoutDestination == Destination.Home) {
                                        var widgetsBtnCenter by remember { mutableStateOf(Offset.Zero) }
                                        IconButton(
                                            modifier = Modifier.onGloballyPositioned { widgetsBtnCenter = it.boundsInRoot().center },
                                            onClick = {
                                                themeTransition.startTransition(
                                                    origin = widgetsBtnCenter,
                                                    kind = ThemeTransitionKind.FADE,
                                                    durationMs = 350
                                                ) {
                                                    homeViewModel.isWidgetsOpen = true
                                                }
                                            },
                                            colors = IconButtonDefaults.iconButtonColors(
                                                containerColor = Color.Transparent
                                            )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Widgets,
                                                contentDescription = stringResource(R.string.cd_manage_widgets),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    if (activeLayoutDestination == Destination.Usage) {
                                        IconButton(
                                            onClick = { showUsageFilters = !showUsageFilters },
                                            colors = IconButtonDefaults.iconButtonColors(
                                                containerColor = Color.Transparent
                                            )
                                        ) {
                                            Icon(
                                                imageVector = com.godbeast.datamonitor.ui.components.AppIcons.Filter,
                                                contentDescription = stringResource(R.string.cd_toggle_filters),
                                                tint = if (showUsageFilters) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                }
                            }
                        }
                    }
                }
            },
            bottomBar = {
                val showGlobalBottomBar = !isWideScreen && activeLayoutDestination != Destination.Widgets
                if (showGlobalBottomBar) {
                    val bottomBarAlpha by animateFloatAsState(
                        targetValue = if (currentDestination == Destination.Widgets) 0f else 1f,
                        animationSpec = tween(300),
                        label = "BottomBarAlpha"
                    )

                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.graphicsLayer { alpha = bottomBarAlpha }
                    ) {
                    var navHomeCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationBarItem(
                        modifier = Modifier.onGloballyPositioned { navHomeCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeLayoutDestination == Destination.Home) Icons.Filled.Home else Icons.Outlined.Home,
                                contentDescription = stringResource(R.string.title_home)
                            )
                        },
                        label = { Text(stringResource(R.string.title_home), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeLayoutDestination == Destination.Home,
                        onClick = { navigateTo(Destination.Home, navHomeCenter) }
                    )
                    var navUsageCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationBarItem(
                        modifier = Modifier.onGloballyPositioned { navUsageCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeLayoutDestination == Destination.Usage) Icons.Filled.Assessment else Icons.Outlined.Assessment,
                                contentDescription = stringResource(R.string.title_app_usage)
                            )
                        },
                        label = { Text(stringResource(R.string.label_usage), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeLayoutDestination == Destination.Usage,
                        onClick = { navigateTo(Destination.Usage, navUsageCenter) }
                    )
                    var navSettingsCenter by remember { mutableStateOf(Offset.Zero) }
                    NavigationBarItem(
                        modifier = Modifier.onGloballyPositioned { navSettingsCenter = it.boundsInRoot().center },
                        icon = {
                            Icon(
                                imageVector = if (activeLayoutDestination == Destination.Settings) Icons.Filled.Settings else Icons.Outlined.Settings,
                                contentDescription = stringResource(R.string.title_settings)
                            )
                        },
                        label = { Text(stringResource(R.string.title_settings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selected = activeLayoutDestination == Destination.Settings,
                        onClick = { navigateTo(Destination.Settings, navSettingsCenter) }
                    )
                }
                }
            }
        ) { innerPadding ->

            var lastStablePadding by remember { mutableStateOf(PaddingValues()) }
            val inFullscreenTransition = (currentDestination == Destination.Widgets)
                    && (activeLayoutDestination != currentDestination)

            LaunchedEffect(innerPadding, inFullscreenTransition) {
                if (!inFullscreenTransition) {
                    lastStablePadding = innerPadding
                }
            }

            val directive = calculatePaneScaffoldDirective(windowAdaptiveInfo)
            val listDetailStrategy = rememberListDetailSceneStrategy<Destination>(directive = directive)

            NavDisplay(
                backStack = backStack,
                sceneStrategies = listOf(listDetailStrategy),
                modifier = Modifier.background(MaterialTheme.colorScheme.background),
                transitionSpec = {
                    val initialDest = initialState.key as? Destination
                    val targetDest = targetState.key as? Destination

                    when {
                        targetDest == Destination.Widgets -> {
                            (scaleIn(initialScale = 0.85f, animationSpec = tween(450, easing = EaseOutCubic)) +
                             fadeIn(animationSpec = tween(350)) +
                             slideInVertically(initialOffsetY = { it / 6 }, animationSpec = tween(450, easing = EaseOutCubic))
                            ).togetherWith(
                                scaleOut(targetScale = 0.95f, animationSpec = tween(350)) +
                                fadeOut(animationSpec = tween(300))
                            )
                        }
                        initialDest == Destination.Widgets -> {
                            (fadeIn(animationSpec = tween(350)) +
                             scaleIn(initialScale = 0.95f, animationSpec = tween(350))
                            ).togetherWith(
                                scaleOut(targetScale = 0.85f, animationSpec = tween(400, easing = EaseOutCubic)) +
                                fadeOut(animationSpec = tween(300)) +
                                slideOutVertically(targetOffsetY = { it / 6 }, animationSpec = tween(400, easing = EaseOutCubic))
                            )
                        }
                        else -> {
                            val initIdx = when (initialDest) {
                                Destination.Home -> 0
                                Destination.Usage -> 1
                                Destination.Settings -> 2
                                else -> 0
                            }
                            val targetIdx = when (targetDest) {
                                Destination.Home -> 0
                                Destination.Usage -> 1
                                Destination.Settings -> 2
                                else -> 0
                            }
                            val isForward = targetIdx >= initIdx
                            val sign = if (isForward) 1 else -1

                            (slideInHorizontally(
                                initialOffsetX = { sign * it / 5 },
                                animationSpec = tween(350, easing = EaseOutCubic)
                            ) + fadeIn(animationSpec = tween(280)) +
                             scaleIn(initialScale = 0.96f, animationSpec = tween(350, easing = EaseOutCubic))
                            ).togetherWith(
                                slideOutHorizontally(
                                    targetOffsetX = { -sign * it / 5 },
                                    animationSpec = tween(350, easing = EaseOutCubic)
                                ) + fadeOut(animationSpec = tween(250)) +
                                scaleOut(targetScale = 0.96f, animationSpec = tween(350, easing = EaseOutCubic))
                            )
                        }
                    }
                },
                entryProvider = { key ->
                    when (key) {
                        Destination.Home -> NavEntry(key) {
                            HomeScreen(
                                viewModel = homeViewModel,
                                onNavigateToUsage = { date, origin ->
                                    navigateTo(Destination.Usage, origin) {
                                        appUsageViewModel.isViewingSystemApps = false
                                        appUsageViewModel.loadAppUsageForDate(date.timeInMillis)
                                    }
                                },
                                onNavigateToTodayUsage = { origin ->
                                    navigateTo(Destination.Usage, origin) {
                                        appUsageViewModel.isViewingSystemApps = false
                                        appUsageViewModel.loadAppUsageForDate(System.currentTimeMillis())
                                    }
                                },
                                onNavigateToMonthUsage = { origin ->
                                    navigateTo(Destination.Usage, origin) {
                                        appUsageViewModel.isViewingSystemApps = false
                                    }
                                },
                                modifier = Modifier.fillMaxSize().padding(lastStablePadding).nestedScroll(homeScrollBehavior.nestedScrollConnection)
                            )
                        }

                        Destination.Usage -> NavEntry(key) {
                            AppUsageScreen(
                                viewModel = appUsageViewModel,
                                showFilters = showUsageFilters,
                                modifier = Modifier.fillMaxSize().padding(lastStablePadding).nestedScroll(usageScrollBehavior.nestedScrollConnection)
                            )
                        }

                        Destination.Settings -> NavEntry(key) {
                            SettingsScreen(
                                viewModel = settingsViewModel,
                                onDonateClick = { showDonateDialog = true },
                                onCheckForUpdates = onCheckForUpdates,
                                modifier = Modifier.fillMaxSize().padding(lastStablePadding).nestedScroll(settingsScrollBehavior.nestedScrollConnection)
                            )
                        }

                        Destination.Widgets -> NavEntry(key) {
                            WidgetsScreen(
                                context = context,
                                repository = repository,
                                onBack = {
                                    homeViewModel.isWidgetsOpen = false
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            )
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
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                        modifier = Modifier.animateItem()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        if (showDonateDialog) {
            DonateDialog(
                isSuccess = isDonationSuccess,
                onDismiss = {
                    showDonateDialog = false
                    isDonationSuccess = false
                },
            ) { amount ->
                val activity = context.findActivity()
                activity?.let {
                    settingsViewModel.makeDonation(it, amount)
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var currentContext = this
    while (currentContext is ContextWrapper) {
        if (currentContext is Activity) return currentContext
        currentContext = currentContext.baseContext
    }
    return null
}
