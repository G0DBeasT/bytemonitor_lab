package com.godbeast.datamonitor

import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.ArchiveBackup
import com.godbeast.datamonitor.data.history.UsageArchive
import com.godbeast.datamonitor.receiver.UsageHistoryScheduler
import com.godbeast.datamonitor.receiver.WidgetUpdateScheduler
import com.godbeast.datamonitor.utils.NotificationCleanup
import com.godbeast.datamonitor.ui.dialogs.ChangelogDialog
import android.net.Uri
import android.widget.Toast
import android.util.Log
import com.godbeast.datamonitor.utils.AppUpdateHelper
import com.godbeast.datamonitor.utils.UpdateResult
import com.godbeast.datamonitor.ui.dialogs.UpdateDialog
import com.godbeast.datamonitor.ui.screens.MainScreen
import com.godbeast.datamonitor.ui.screens.OnboardingScreen
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.theme.ThemeTransitionContainer
import com.godbeast.datamonitor.ui.theme.ThemeTransitionKind
import com.godbeast.datamonitor.ui.viewmodels.AppUsageViewModel
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.ui.viewmodels.OnboardingViewModel
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize

// Main entry activity. Handles app startup, repository initialization,
// Compose UI hosting, and notification-free widget refresh scheduling.
class MainActivity : ComponentActivity() {

    private lateinit var appUpdateHelper: AppUpdateHelper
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

        // 2. Disable system contrast scrims
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            win.isStatusBarContrastEnforced = false
            win.isNavigationBarContrastEnforced = false
        }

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
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Remove any ongoing usage notification left over from older versions.
        NotificationCleanup.removeLegacyNotifications(this)

        splashScreen.setOnExitAnimationListener { splashScreenViewProvider ->
            val iconView = splashScreenViewProvider.iconView
            val splashView = splashScreenViewProvider.view

            iconView.animate()
                .scaleX(1.15f)
                .scaleY(1.15f)
                .alpha(0f)
                .setDuration(250L)
                .setInterpolator(android.view.animation.AccelerateInterpolator())
                .start()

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

        val repository = UserPreferencesRepository(applicationContext)
        appUpdateHelper = AppUpdateHelper(this, repository)

        setContent {
            val (gitHubUpdate, setGitHubUpdate) = remember { mutableStateOf<UpdateResult.GitHubUpdateAvailable?>(null) }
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
                        .background(if (isDark) Color(0xFF1A1B1E) else Color(0xFFFDFBFF))
                )
            } else {
                // --- ViewModel Provisioning ---
                // ViewModels are created with custom factories to inject repositories and application contexts.
                
                val onboardingViewModel = remember {
                    ViewModelProvider(
                        this@MainActivity,
                        object : ViewModelProvider.Factory {
                            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                                @Suppress("UNCHECKED_CAST")
                                return OnboardingViewModel(repository) as T
                            }
                        },
                    )[OnboardingViewModel::class.java]
                }

                val settingsViewModel = remember(settings) {
                    ViewModelProvider(
                        this@MainActivity,
                        object : ViewModelProvider.Factory {
                            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                                @Suppress("UNCHECKED_CAST")
                                return SettingsViewModel(
                                    repository = repository,
                                    initialTheme = settings.themeMode,
                                    initialAmoled = settings.useAmoled,
                                    initialLightPalette = settings.lightPalette,
                                    initialDarkPalette = settings.darkPalette,
                                ) as T
                            }
                        },
                    )[SettingsViewModel::class.java]
                }

                val homeViewModel = remember {
                    ViewModelProvider(
                        this@MainActivity,
                        object : ViewModelProvider.Factory {
                            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                                @Suppress("UNCHECKED_CAST")
                                return HomeViewModel(applicationContext, repository) as T
                            }
                        },
                    )[HomeViewModel::class.java]
                }

                val appUsageViewModel = remember {
                    ViewModelProvider(
                        this@MainActivity,
                        object : ViewModelProvider.Factory {
                            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                                @Suppress("UNCHECKED_CAST")
                                return AppUsageViewModel(repository, applicationContext) as T
                            }
                        },
                    )[AppUsageViewModel::class.java]
                }

                val themeMode by settingsViewModel.themeMode.collectAsState()
                val systemInDark = isSystemInDarkTheme()
                val isDark = when {
                    themeMode.equals(ThemeMode.DARK, ignoreCase = true) -> true
                    themeMode.equals(ThemeMode.LIGHT, ignoreCase = true) -> false
                    else -> systemInDark
                }
                LaunchedEffect(themeMode) {
                    syncAppNightMode(themeMode)
                }
                DisposableEffect(isDark) {
                    applySystemBarAppearance(isDark)
                    onDispose {}
                }
                val useAmoled by settingsViewModel.useAmoled.collectAsState()
                val lightThemePalette by settingsViewModel.lightThemePalette.collectAsState()
                val darkThemePalette by settingsViewModel.darkThemePalette.collectAsState()
                val onboardingCompleted by repository.onboardingCompleted.collectAsState(null)

                // English-only app: no runtime locale switching, always LTR.
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Ltr
                ) {

                    val currentVersionCode = BuildConfig.VERSION_CODE
                    val (showChangelog, setShowChangelog) = remember { mutableStateOf(false) }

                    val lastVersionCode by repository.lastVersionCode.collectAsState(-1)

                    val checkUpdatesAutomatically by repository.checkUpdatesAutomatically.collectAsState(true)
                    val lastUpdateCheckTime by repository.lastUpdateCheckTime.collectAsState(0L)

                    LaunchedEffect(onboardingCompleted) {
                        if (onboardingCompleted == true) {
                            val now = System.currentTimeMillis()
                            val oneDay = 24 * 60 * 60 * 1000L
                            if (checkUpdatesAutomatically && (now - lastUpdateCheckTime >= oneDay)) {
                                repository.setLastUpdateCheckTime(now)
                                appUpdateHelper.checkForUpdates { result ->
                                    when (result) {
                                        is UpdateResult.GitHubUpdateAvailable -> {
                                            setGitHubUpdate(result)
                                        }
                                        else -> {}
                                    }
                                }
                            }
                        }
                    }

                    // Check for version code changes to determine if we should update settings or trigger release changes.
                    LaunchedEffect(onboardingCompleted, lastVersionCode) {
                        if ((onboardingCompleted == true) && (lastVersionCode != -1)) {
                            if (lastVersionCode < currentVersionCode) {
                                delay(1000.milliseconds)
                                repository.updateLastVersionCode(currentVersionCode)
                            }
                        }
                    }

                    if (onboardingCompleted != null) {
                        // Notification-free background work: widgets plus the independent
                        // history recorder. Start both as soon as onboarding completes.
                        val widgetUpdateInterval by settingsViewModel.widgetUpdateInterval.collectAsState()

                        LaunchedEffect(onboardingCompleted, widgetUpdateInterval) {
                            if (onboardingCompleted == true) {
                                WidgetUpdateScheduler.schedule(applicationContext, widgetUpdateInterval)
                                UsageHistoryScheduler.schedule(applicationContext)
                                UsageHistoryScheduler.bootstrap(applicationContext)
                            }
                        }

                        ThemeTransitionContainer(
                            defaultKind = ThemeTransitionKind.WIPE_RIGHT
                        ) {
                            ByteMonitorTheme(
                                themeMode = themeMode,
                                lightPaletteKey = lightThemePalette,
                                darkPaletteKey = darkThemePalette,
                                useAmoled = useAmoled,
                            ) {
                                val systemDark = isSystemInDarkTheme()
                                LaunchedEffect(systemDark) {
                                    com.godbeast.datamonitor.receiver.refreshAllWidgets(applicationContext)
                                }
                                androidx.compose.material3.Surface(
                                    modifier = Modifier.fillMaxSize(),
                                    color = androidx.compose.material3.MaterialTheme.colorScheme.background
                                ) {
                                    if (onboardingCompleted == true) {
                                        MainScreen(
                                            homeViewModel = homeViewModel,
                                            appUsageViewModel = appUsageViewModel,
                                            settingsViewModel = settingsViewModel,
                                            onCheckForUpdates = {
                                                Toast.makeText(this@MainActivity, R.string.toast_checking_updates, Toast.LENGTH_SHORT).show()
                                                appUpdateHelper.checkForUpdates(forceGitHubCheck = true) { result ->
                                                    when (result) {
                                                        is UpdateResult.GitHubUpdateAvailable -> {
                                                            setGitHubUpdate(result)
                                                        }
                                                        is UpdateResult.NoUpdateAvailable -> {
                                                            Toast.makeText(this@MainActivity, R.string.toast_app_up_to_date, Toast.LENGTH_SHORT).show()
                                                        }
                                                        is UpdateResult.Error -> {
                                                            Toast.makeText(this@MainActivity, R.string.toast_update_check_failed, Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                            }
                                        )

                                        if (showChangelog) {
                                            ChangelogDialog { setShowChangelog(false) }
                                        }

                                        if (gitHubUpdate != null) {
                                            UpdateDialog(
                                                tagName = gitHubUpdate.tag,
                                                releaseNotes = gitHubUpdate.releaseNotes,
                                                latestRelease = gitHubUpdate.latestRelease,
                                                allReleases = gitHubUpdate.allReleases,
                                                appUpdateHelper = appUpdateHelper,
                                                onDismiss = { setGitHubUpdate(null) },
                                                onIgnore = {
                                                    lifecycleScope.launch {
                                                        repository.setIgnoredUpdateVersion(gitHubUpdate.tag)
                                                    }
                                                    setGitHubUpdate(null)
                                                },
                                                onUpdate = {
                                                    val updateIntent = Intent(Intent.ACTION_VIEW, Uri.parse(gitHubUpdate.downloadUrl))
                                                    try {
                                                        startActivity(updateIntent)
                                                    } catch (_: Exception) {}
                                                    setGitHubUpdate(null)
                                                }
                                            )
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

    override fun onDestroy() {
        super.onDestroy()
        appUpdateHelper.cleanup()
    }
}
