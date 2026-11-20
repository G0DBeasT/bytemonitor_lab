package com.godbeast.datamonitor

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.runtime.CompositionLocalProvider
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
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import android.util.Log
import com.godbeast.datamonitor.utils.AppUpdateHelper
import com.godbeast.datamonitor.utils.UpdateResult
import com.godbeast.datamonitor.ui.dialogs.UpdateDialog
import com.godbeast.datamonitor.ui.screens.MainScreen
import com.godbeast.datamonitor.ui.screens.OnboardingScreen
import com.godbeast.datamonitor.ui.theme.FlowMeterTheme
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
    private var appUpdateManager: AppUpdateManager? = null

    private val installStateUpdatedListener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) {
            showUpdateCompletedToast()
        }
    }

    private fun showUpdateCompletedToast() {
        Toast.makeText(
            this,
            "An update has been downloaded. Restarting app in 3 seconds to complete install...",
            Toast.LENGTH_LONG
        ).show()
        lifecycleScope.launch {
            delay(3000)
            appUpdateManager?.completeUpdate()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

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
                }
                .start()
        }

        // Lay out UI components edge-to-edge behind system status/navigation bars.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val repository = UserPreferencesRepository(applicationContext)
        appUpdateHelper = AppUpdateHelper(this, repository)
        if (appUpdateHelper.getInstallerPackageName(this) == "com.android.vending") {
            val manager = AppUpdateManagerFactory.create(this)
            appUpdateManager = manager
            manager.registerListener(installStateUpdatedListener)
        }

        setContent {
            val (gitHubUpdate, setGitHubUpdate) = remember { mutableStateOf<UpdateResult.GitHubUpdateAvailable?>(null) }
            // Load user theme preferences asynchronously before rendering the app theme.
            val themeSettingsState = produceState<ThemeSettings?>(initialValue = null) {
                val themeMode = repository.themeMode.first()
                val useMaterialYou = repository.useMaterialYou.first()
                val useAmoled = repository.useAmoled.first()
                val accentColor = repository.accentColor.first()
                val lightPalette = repository.lightThemePalette.first()
                val darkPalette = repository.darkThemePalette.first()
                value = ThemeSettings(themeMode, useMaterialYou, useAmoled, accentColor, lightPalette, darkPalette)
            }

            val settings = themeSettingsState.value
            if (settings == null) {
                // Show a matching blank background during the brief preference loading phase to prevent screen flash.
                val isDark = isSystemInDarkTheme()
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
                                    initialMaterialYou = settings.useMaterialYou,
                                    initialAmoled = settings.useAmoled,
                                    initialAccent = settings.accentColor,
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
                val useMaterialYou by settingsViewModel.useMaterialYou.collectAsState()
                val useAmoled by settingsViewModel.useAmoled.collectAsState()
                val accentColor by settingsViewModel.accentColor.collectAsState()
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
                                        is UpdateResult.PlayStoreUpdateAvailable -> {
                                            @Suppress("DEPRECATION")
                                            appUpdateManager?.startUpdateFlowForResult(
                                                result.appUpdateInfo,
                                                AppUpdateType.FLEXIBLE,
                                                this@MainActivity,
                                                UPDATE_REQUEST_CODE
                                            )
                                        }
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
                            FlowMeterTheme(
                                themeMode = themeMode,
                                lightPaletteKey = lightThemePalette,
                                darkPaletteKey = darkThemePalette,
                                useMaterialYou = useMaterialYou,
                                useAmoled = useAmoled,
                                accentColor = accentColor,
                            ) {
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
                                                        is UpdateResult.PlayStoreUpdateAvailable -> {
                                                            @Suppress("DEPRECATION")
                                                            appUpdateManager?.startUpdateFlowForResult(
                                                                result.appUpdateInfo,
                                                                AppUpdateType.FLEXIBLE,
                                                                this@MainActivity,
                                                                UPDATE_REQUEST_CODE
                                                            )
                                                        }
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

    override fun onResume() {
        super.onResume()
        appUpdateManager?.appUpdateInfo?.addOnSuccessListener { appUpdateInfo ->
            if (appUpdateInfo.installStatus() == InstallStatus.DOWNLOADED) {
                showUpdateCompletedToast()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        appUpdateManager?.unregisterListener(installStateUpdatedListener)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == UPDATE_REQUEST_CODE) {
            if (resultCode != RESULT_OK) {
                Log.e("MainActivity", "Update flow failed! Result code: $resultCode")
            }
        }
    }
}

private const val UPDATE_REQUEST_CODE = 9999

private data class ThemeSettings(
    val themeMode: String,
    val useMaterialYou: Boolean,
    val useAmoled: Boolean,
    val accentColor: Long?,
    val lightPalette: String,
    val darkPalette: String,
)
