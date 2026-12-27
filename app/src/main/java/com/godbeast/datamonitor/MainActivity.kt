package com.godbeast.datamonitor

import android.Manifest
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsetsController
import android.window.SplashScreenView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.godbeast.datamonitor.di.viewModelFactory
import com.godbeast.datamonitor.receiver.UsageHistoryScheduler
import com.godbeast.datamonitor.receiver.WidgetUpdateScheduler
import com.godbeast.datamonitor.utils.NotificationCleanup
import com.godbeast.datamonitor.ui.dialogs.ChangelogDialog
import android.widget.Toast
import com.godbeast.datamonitor.data.update.ApkDownloader
import com.godbeast.datamonitor.data.update.ReleaseChangelogParser
import com.godbeast.datamonitor.data.update.UpdateCheckScheduler
import com.godbeast.datamonitor.data.update.UpdateNotificationHelper
import com.godbeast.datamonitor.ui.screens.MainScreen
import com.godbeast.datamonitor.ui.screens.OnboardingScreen
import com.godbeast.datamonitor.ui.theme.BackgroundDark
import com.godbeast.datamonitor.ui.theme.BackgroundLight
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.theme.ThemeTransitionContainer
import com.godbeast.datamonitor.ui.theme.ThemeTransitionKind
import com.godbeast.datamonitor.ui.viewmodels.AppUsageViewModel
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.ui.viewmodels.OnboardingViewModel
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel
import com.godbeast.datamonitor.ui.viewmodels.SpeedTestViewModel
import com.godbeast.datamonitor.ui.viewmodels.UpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize

// Main entry activity. Handles app startup, repository initialization,
// Compose UI hosting, and notification-free widget refresh scheduling.
class MainActivity : ComponentActivity() {

    private var pendingUpdateIntent by mutableStateOf<Intent?>(null)
    private val pendingUpdateNavTarget: String?
        get() = pendingUpdateIntent?.getStringExtra(UpdateNotificationHelper.EXTRA_UPDATE_NAV_TARGET)
    private var lastIsDarkTheme: Boolean? = null
    private var lastThemeMode: String? = null // "system", "light", "dark"

    /**
     * Syncs Android's per-app night mode (API 31+) so WindowManagerService & OEM SystemUI
     * (ColorOS / OxygenOS / Realme UI / HyperOS) recognize Light mode even when System is Dark.
     */
    fun syncAppNightMode(themeMode: String) {
        if (lastThemeMode == themeMode) return
        lastThemeMode = themeMode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager ?: return
            val targetMode = when (themeMode.lowercase()) {
                "light" -> UiModeManager.MODE_NIGHT_NO
                "dark" -> UiModeManager.MODE_NIGHT_YES
                else -> UiModeManager.MODE_NIGHT_AUTO
            }
            try {
                uiModeManager.setApplicationNightMode(targetMode)
            } catch (_: Throwable) {
                // Safe fallback on restricted ROMs
            }
        }
    }

    /**
     * Applies transparent edge-to-edge bars and forces dark/light system bar icons across
     * both WindowCompat and direct platform WindowInsetsController (API 30+).
     */
    fun applySystemBarAppearance(isDark: Boolean) {
        lastIsDarkTheme = isDark
        val isLightBars = !isDark

        // 1. Update EdgeToEdge SystemBarStyle
        val barStyle = if (isDark) {
            SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        } else {
            SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)

        val win = window ?: return
        val decor = win.decorView

        // 2. Edge-to-edge and both themes already disable status bar contrast.
        win.isNavigationBarContrastEnforced = false

        // 3. Apply via WindowCompat
        val compatController = WindowCompat.getInsetsController(win, decor)
        compatController.isAppearanceLightStatusBars = isLightBars
        compatController.isAppearanceLightNavigationBars = isLightBars

        // 4. Directly invoke platform WindowInsetsController on API 30+
        // (Bypasses androidx.core Impl30 early-return that skips setSystemBarsAppearance)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            val appearance = if (isLightBars) mask else 0
            win.insetsController?.setSystemBarsAppearance(appearance, mask)
        } else {
            @Suppress("DEPRECATION")
            var flags = decor.systemUiVisibility
            @Suppress("DEPRECATION")
            flags = if (isLightBars) {
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            } else {
                flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            }
            @Suppress("DEPRECATION")
            decor.systemUiVisibility = flags
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            lastIsDarkTheme?.let { isDark ->
                applySystemBarAppearance(isDark)
                // Re-assert on next frame after ModalBottomSheet / Dialog window transition finishes
                window?.decorView?.post {
                    lastIsDarkTheme?.let { applySystemBarAppearance(it) }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        lastIsDarkTheme?.let { isDark ->
            window?.decorView?.post { applySystemBarAppearance(isDark) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra(UpdateNotificationHelper.EXTRA_UPDATE_NAV_TARGET)) {
            pendingUpdateIntent = intent
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        pendingUpdateIntent = intent?.takeIf { it.hasExtra(UpdateNotificationHelper.EXTRA_UPDATE_NAV_TARGET) }

        // Remove any ongoing usage notification left over from older versions.
        NotificationCleanup.removeLegacyNotifications(this)

        splashScreen.setOnExitAnimationListener { splashScreenViewProvider ->
            val splashView = splashScreenViewProvider.view
            // Non-launcher starts can have an iconless splash. AndroidX 1.0 expects an icon.
            val iconView: View? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && splashView is SplashScreenView) {
                splashView.iconView
            } else {
                splashScreenViewProvider.iconView
            }
            if (iconView != null) {
                iconView.animate()
                    .scaleX(1.15f)
                    .scaleY(1.15f)
                    .alpha(0f)
                    .setDuration(250L)
                    .setInterpolator(android.view.animation.AccelerateInterpolator())
                    .start()
            }

            splashView.animate()
                .alpha(0f)
                .setDuration(250L)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .withEndAction {
                    splashScreenViewProvider.remove()
                    lastIsDarkTheme?.let(::applySystemBarAppearance)
                }
                .start()
        }

        val container = (application as ByteMonitorApplication).container
        val repository = container.preferencesRepository

        setContent {
            // Load user theme preferences in a single snapshot before rendering the app theme.
            val themeSettingsState = produceState<com.godbeast.datamonitor.data.ThemeSettings?>(initialValue = null) {
                value = repository.getInitialThemeSettings()
            }

            val settings = themeSettingsState.value
            if (settings == null) {
                // Show a matching blank background during the brief preference loading phase to prevent screen flash.
                val isDark = isSystemInDarkTheme()
                DisposableEffect(isDark) {
                    applySystemBarAppearance(isDark)
                    onDispose {}
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isDark) BackgroundDark else BackgroundLight)
                )
            } else {
                val onboardingViewModel: OnboardingViewModel = viewModel(
                    factory = viewModelFactory { OnboardingViewModel(repository) },
                )
                val settingsViewModel: SettingsViewModel = viewModel(
                    key = "Settings_${settings.themeMode}_${settings.useAmoled}_${settings.appTheme}",
                    factory = viewModelFactory {
                        SettingsViewModel(
                            repository = repository,
                            initialTheme = settings.themeMode,
                            initialAmoled = settings.useAmoled,
                            initialAppTheme = settings.appTheme,
                        )
                    },
                )
                val homeViewModel: HomeViewModel = viewModel(
                    factory = viewModelFactory {
                        HomeViewModel(container.appContext, repository, container.networkStatsDataSource)
                    },
                )
                val speedTestViewModel: SpeedTestViewModel = viewModel(
                    factory = viewModelFactory {
                        SpeedTestViewModel(container.speedTestHistoryStore)
                    },
                )
                val appUsageViewModel: AppUsageViewModel = viewModel(
                    factory = viewModelFactory {
                        AppUsageViewModel(repository, container.appContext)
                    },
                )
                val updateViewModel: UpdateViewModel = viewModel(
                    factory = viewModelFactory {
                        UpdateViewModel(container.appContext, repository)
                    },
                )

                val themeMode by settingsViewModel.themeMode.collectAsStateWithLifecycle()
                val configurationDark = isSystemInDarkTheme()
                val systemInDark = remember(themeMode, configurationDark) {
                    // The Activity still has the previous per-app override until the wipe ends.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        themeMode == ThemeMode.SYSTEM && lastThemeMode != null && lastThemeMode != ThemeMode.SYSTEM
                    ) {
                        when (getSystemService(UiModeManager::class.java)?.nightMode) {
                            UiModeManager.MODE_NIGHT_YES -> true
                            UiModeManager.MODE_NIGHT_NO -> false
                            else -> configurationDark
                        }
                    } else configurationDark
                }
                val isDark = when {
                    themeMode.equals(ThemeMode.DARK, ignoreCase = true) -> true
                    themeMode.equals(ThemeMode.LIGHT, ignoreCase = true) -> false
                    else -> systemInDark
                }
                var isThemeTransitioning by remember { mutableStateOf(false) }
                LaunchedEffect(themeMode, isThemeTransitioning) {
                    if (!isThemeTransitioning) syncAppNightMode(themeMode)
                }
                DisposableEffect(isDark) {
                    applySystemBarAppearance(isDark)
                    onDispose {}
                }
                val useAmoled by settingsViewModel.useAmoled.collectAsStateWithLifecycle()
                val appTheme by settingsViewModel.appTheme.collectAsStateWithLifecycle()
                val onboardingCompleted by repository.onboardingCompleted.collectAsState(null)

                // English-only app: no runtime locale switching, always LTR.
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Ltr
                ) {

                    val currentVersionCode = BuildConfig.VERSION_CODE
                    val (showChangelog, setShowChangelog) = remember { mutableStateOf(false) }

                    val checkUpdatesAutomatically by repository.checkUpdatesAutomatically.collectAsState(null)
                    val updateNotificationsEnabled by repository.updateNotificationsEnabled.collectAsState(true)
                    val hasPromptedUpdateNotifications by repository.hasPromptedUpdateNotifications.collectAsState(true)
                    var homeTabRequestToken by remember { mutableIntStateOf(0) }

                    val notifPermissionLauncher = rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.RequestPermission(),
                    ) { granted ->
                        lifecycleScope.launch {
                            repository.setHasPromptedUpdateNotifications(true)
                            repository.setUpdateNotificationsEnabled(granted)
                        }
                    }

                    LaunchedEffect(onboardingCompleted, updateNotificationsEnabled, hasPromptedUpdateNotifications) {
                        if (onboardingCompleted == true &&
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            updateNotificationsEnabled &&
                            !hasPromptedUpdateNotifications
                        ) {
                            val granted = ContextCompat.checkSelfPermission(
                                this@MainActivity,
                                Manifest.permission.POST_NOTIFICATIONS,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                repository.setHasPromptedUpdateNotifications(true)
                            } else {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    }

                    LaunchedEffect(onboardingCompleted, checkUpdatesAutomatically, updateNotificationsEnabled) {
                        val autoCheck = checkUpdatesAutomatically ?: return@LaunchedEffect
                        if (onboardingCompleted == true) {
                            UpdateCheckScheduler.schedule(
                                applicationContext,
                                autoCheck && updateNotificationsEnabled,
                            )
                        }
                    }

                    // Neither a notification nor an automatic check should read the previous build's cache.
                    var updateStartupReady by remember(onboardingCompleted) { mutableStateOf(false) }
                    LaunchedEffect(onboardingCompleted) {
                        if (onboardingCompleted != true) return@LaunchedEffect
                        // Invalidate the old build's cache before a startup check can read it.
                        val lastVersionCode = repository.lastVersionCode.first()
                        if (lastVersionCode < currentVersionCode) {
                            withContext(Dispatchers.IO) {
                                ReleaseChangelogParser.clearCache(applicationContext)
                                ApkDownloader.clearCache(applicationContext)
                                UpdateNotificationHelper.cancel(applicationContext)
                            }
                            repository.setIgnoredUpdateVersion("")
                            repository.updateLastVersionCode(currentVersionCode)
                        }
                        updateStartupReady = true
                    }

                    LaunchedEffect(updateStartupReady, checkUpdatesAutomatically, pendingUpdateIntent) {
                        if (!updateStartupReady || checkUpdatesAutomatically != true || pendingUpdateIntent != null) {
                            return@LaunchedEffect
                        }
                        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                            updateViewModel.observeAutomaticUpdates()
                        }
                    }

                    LaunchedEffect(updateStartupReady, pendingUpdateIntent) {
                        val request = pendingUpdateIntent
                        if (updateStartupReady && request != null) {
                            when (pendingUpdateNavTarget) {
                                UpdateNotificationHelper.TARGET_HOME -> {
                                    homeTabRequestToken++
                                    updateViewModel.checkForUpdates(
                                        forceRefresh = false,
                                        showPopupIfAvailable = true,
                                    )
                                }
                                UpdateNotificationHelper.TARGET_UPDATE_SCREEN -> {
                                    updateViewModel.openUpdateScreen(
                                        notifiedTag = request.getStringExtra(UpdateNotificationHelper.EXTRA_UPDATE_TAG),
                                    )
                                }
                            }
                            pendingUpdateIntent = null
                            request.removeExtra(UpdateNotificationHelper.EXTRA_UPDATE_NAV_TARGET)
                            request.removeExtra(UpdateNotificationHelper.EXTRA_UPDATE_TAG)
                        }
                    }

                    if (onboardingCompleted != null) {
                        // Notification-free background work: widgets plus the independent
                        // history recorder. Start both as soon as onboarding completes.
                        LaunchedEffect(onboardingCompleted) {
                            if (onboardingCompleted == true) {
                                WidgetUpdateScheduler.schedule(
                                    applicationContext,
                                    enabled = com.godbeast.datamonitor.receiver.hasAnyPlacedWidgets(applicationContext)
                                )
                                UsageHistoryScheduler.schedule(applicationContext)
                                UsageHistoryScheduler.bootstrap(applicationContext)
                            }
                        }

                        ThemeTransitionContainer(
                            defaultKind = ThemeTransitionKind.WIPE_RIGHT,
                            onTransitionStateChanged = { isThemeTransitioning = it },
                        ) {
                            ByteMonitorTheme(
                                themeMode = themeMode,
                                appThemeKey = appTheme,
                                useAmoled = useAmoled,
                                systemInDark = systemInDark,
                            ) {
                                val systemDark = isSystemInDarkTheme()
                                var previousSystemDark by remember { mutableStateOf(systemDark) }
                                LaunchedEffect(systemDark) {
                                    if (systemDark != previousSystemDark) {
                                        previousSystemDark = systemDark
                                        com.godbeast.datamonitor.receiver.refreshAllWidgets(applicationContext)
                                    }
                                }
                                androidx.compose.material3.Surface(
                                    modifier = Modifier.fillMaxSize(),
                                    color = androidx.compose.material3.MaterialTheme.colorScheme.background
                                ) {
                                    if (onboardingCompleted == true) {
                                        MainScreen(
                                            homeViewModel = homeViewModel,
                                            speedTestViewModel = speedTestViewModel,
                                            appUsageViewModel = appUsageViewModel,
                                            settingsViewModel = settingsViewModel,
                                            updateViewModel = updateViewModel,
                                            homeTabRequestToken = homeTabRequestToken,
                                            onCheckForUpdates = {
                                                Toast.makeText(this@MainActivity, R.string.toast_checking_updates, Toast.LENGTH_SHORT).show()
                                                updateViewModel.checkForUpdates(
                                                    forceRefresh = true,
                                                    openScreenIfAvailable = true,
                                                    showPopupIfAvailable = false,
                                                    onUpToDate = {
                                                        Toast.makeText(this@MainActivity, R.string.toast_app_up_to_date, Toast.LENGTH_SHORT).show()
                                                    },
                                                    onError = {
                                                        Toast.makeText(this@MainActivity, R.string.toast_update_check_failed, Toast.LENGTH_SHORT).show()
                                                    },
                                                )
                                            }
                                        )

                                        if (showChangelog) {
                                            ChangelogDialog { setShowChangelog(false) }
                                        }

                                    } else {
                                        OnboardingScreen(
                                            onComplete = {
                                                onboardingViewModel.completeOnboarding()
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            val appContext = applicationContext
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                if (com.godbeast.datamonitor.receiver.hasAnyPlacedWidgets(appContext)) {
                    com.godbeast.datamonitor.receiver.refreshAllWidgets(appContext, force = false)
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
    }
}
