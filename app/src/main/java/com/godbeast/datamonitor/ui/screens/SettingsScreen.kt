// System settings screen: appearance, widgets, network, history/backup, feedback, and app information.
package com.godbeast.datamonitor.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.ui.dialogs.*
import com.godbeast.datamonitor.ui.theme.LocalThemeTransition
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val REPO_URL = "https://github.com/G0DBeasT/bytemonitor"
private const val FEATURE_REQUEST_URL =
    "https://github.com/G0DBeasT/bytemonitor/issues/new?template=feature_request.yml"
private const val NEW_ISSUE_URL =
    "https://github.com/G0DBeasT/bytemonitor/issues/new"

private fun buildBugReportUrl(): String {
    val appVersion = Uri.encode("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    val device = Uri.encode("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
    return "https://github.com/G0DBeasT/bytemonitor/issues/new?template=bug_report.yml&app_version=$appVersion&device=$device"
}

private fun openExternalUrl(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, url.toUri())
    val activity = context.findActivity()
    val targetContext = activity ?: context
    if (targetContext !is Activity) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        targetContext.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, R.string.toast_open_link_failed, Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenWidgets: () -> Unit,
    onOpenNetworkInfo: () -> Unit,
    onOpenCellInfo: () -> Unit,
    onOpenBackupSettings: () -> Unit,
    onCheckForUpdates: () -> Unit,
    historyRefreshToken: Int = 0,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val themeTransition = LocalThemeTransition.current
    val themeMode by viewModel.themeMode.collectAsState()
    val useAmoled by viewModel.useAmoled.collectAsState()
    val appTheme by viewModel.appTheme.collectAsState()
    val checkUpdatesAutomatically by viewModel.checkUpdatesAutomatically.collectAsState()
    val updateNotificationsEnabled by viewModel.updateNotificationsEnabled.collectAsState()
    val includePreReleases by viewModel.includePreReleases.collectAsState()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.setUpdateNotificationsEnabled(context, granted)
    }

    val isSystemInDark = isSystemInDarkTheme()
    val isDark = when {
        themeMode.equals(ThemeMode.DARK, ignoreCase = true) -> true
        themeMode.equals(ThemeMode.LIGHT, ignoreCase = true) -> false
        else -> isSystemInDark
    }

    val activeAppTheme = com.godbeast.datamonitor.ui.theme.AppTheme.fromKey(appTheme)
    val themeModeLabel = when {
        themeMode.equals(ThemeMode.LIGHT, ignoreCase = true) -> stringResource(R.string.theme_light)
        themeMode.equals(ThemeMode.DARK, ignoreCase = true) -> stringResource(R.string.theme_dark)
        else -> stringResource(R.string.theme_system)
    }

    val switchColors = SwitchDefaults.colors()

    val thumbContent: @Composable (Boolean) -> Unit = { checked ->
        Icon(
            imageVector = if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest
        )
    }

    val versionName = remember {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) packageInfo.longVersionCode else @Suppress("DEPRECATION") packageInfo.versionCode
            "${packageInfo.versionName} ($code)"
        } catch (_: Exception) {
            "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        }
    }

    var showThemeModeDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    var horizonDay by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(historyRefreshToken) {
        horizonDay = withContext(Dispatchers.IO) {
            val db = UsageHistoryDb.get(context)
            db.earliestUsageDay() ?: db.meta("horizon_day")
        }
    }
    val horizonString = remember(horizonDay) {
        horizonDay?.let {
            java.time.LocalDate.ofEpochDay(it)
                .format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
        }
    }

    val isScrolled by remember { derivedStateOf { scrollState.value > 0 } }
    val headerContainerColor by animateColorAsState(
        targetValue = if (isScrolled) {
            MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(durationMillis = 250),
        label = "SettingsTopBarColorAnimation",
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Surface(
            color = headerContainerColor,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.title_settings),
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

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
        ) {
            // 1. Appearance
            SettingsGroup(
                title = stringResource(R.string.settings_section_appearance),
                icon = Icons.Outlined.Palette,
                staggerIndex = 0,
                isFirstGroup = true
            ) {
                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Contrast,
                        title = stringResource(R.string.settings_theme_mode),
                        subtitle = themeModeLabel,
                        onClick = { showThemeModeDialog = true },
                        position = position
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Palette,
                        title = stringResource(R.string.settings_app_theme),
                        subtitle = activeAppTheme.displayName,
                        onClick = { showThemeDialog = true },
                        position = position
                    )
                }

                animatedItem(visible = isDark) { position ->
                    SettingsItem(
                        icon = Icons.Rounded.DarkMode,
                        title = stringResource(R.string.settings_amoled_mode),
                        subtitle = stringResource(R.string.settings_amoled_mode_desc),
                        onClick = {
                            themeTransition.startTransition {
                                viewModel.setUseAmoled(!useAmoled)
                            }
                        },
                        trailingContent = {
                            Switch(
                                checked = useAmoled,
                                onCheckedChange = { checked ->
                                    themeTransition.startTransition {
                                        viewModel.setUseAmoled(checked)
                                    }
                                },
                                colors = switchColors,
                                thumbContent = { thumbContent(useAmoled) }
                            )
                        },
                        position = position
                    )
                }
            }

            // 2. Home Widget
            SettingsGroup(
                title = stringResource(R.string.settings_section_widget),
                icon = Icons.Outlined.Widgets,
                staggerIndex = 1
            ) {
                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Widgets,
                        title = stringResource(R.string.title_homescreen_widgets),
                        subtitle = stringResource(R.string.settings_home_widgets_desc),
                        onClick = onOpenWidgets,
                        position = position
                    )
                }
            }

            // 3. Network
            SettingsGroup(
                title = stringResource(R.string.settings_section_network),
                icon = Icons.Outlined.Router,
                staggerIndex = 2
            ) {
                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.NetworkCheck,
                        title = stringResource(R.string.settings_network_info_title),
                        subtitle = stringResource(R.string.settings_network_info_desc),
                        onClick = onOpenNetworkInfo,
                        position = position
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.CellTower,
                        title = stringResource(R.string.settings_cell_info_title),
                        subtitle = stringResource(R.string.settings_cell_info_desc),
                        onClick = onOpenCellInfo,
                        position = position
                    )
                }
            }

            // 4. History & Backup (Retention removed; Auto-backup, Export & Import moved to Backup & Restore)
            SettingsGroup(
                title = stringResource(R.string.settings_section_history_backup),
                icon = Icons.Outlined.CloudQueue,
                staggerIndex = 3
            ) {
                if (horizonString != null) {
                    item { position ->
                        SettingsItem(
                            icon = Icons.Rounded.CalendarMonth,
                            title = stringResource(R.string.settings_history_horizon_title),
                            subtitle = horizonString,
                            position = position
                        )
                    }
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Backup,
                        title = stringResource(R.string.settings_backup_restore_title),
                        subtitle = stringResource(R.string.settings_backup_restore_desc),
                        onClick = onOpenBackupSettings,
                        position = position
                    )
                }
            }

            // 5. Feedback & Support (New — 3 distinct GitHub links)
            SettingsGroup(
                title = stringResource(R.string.settings_section_feedback),
                icon = Icons.Outlined.Feedback,
                staggerIndex = 4
            ) {
                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.BugReport,
                        title = stringResource(R.string.settings_report_bug_title),
                        subtitle = stringResource(R.string.settings_report_bug_desc),
                        trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = { openExternalUrl(context, buildBugReportUrl()) },
                        position = position
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Lightbulb,
                        title = stringResource(R.string.settings_feature_request_title),
                        subtitle = stringResource(R.string.settings_feature_request_desc),
                        trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = { openExternalUrl(context, FEATURE_REQUEST_URL) },
                        position = position
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.RateReview,
                        title = stringResource(R.string.settings_create_issue_title),
                        subtitle = stringResource(R.string.settings_create_issue_desc),
                        trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = { openExternalUrl(context, NEW_ISSUE_URL) },
                        position = position
                    )
                }
            }

            // 6. About
            SettingsGroup(
                title = stringResource(R.string.settings_section_about),
                icon = Icons.Outlined.Info,
                staggerIndex = 5
            ) {
                item { position ->
                    SettingsItem(
                        icon = painterResource(id = R.drawable.ic_github),
                        title = stringResource(R.string.settings_repo_link),
                        trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                        onClick = { openExternalUrl(context, REPO_URL) },
                        position = position
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Sync,
                        title = stringResource(R.string.settings_auto_check_updates),
                        subtitle = stringResource(R.string.settings_auto_check_updates_desc),
                        onClick = { viewModel.setCheckUpdatesAutomatically(context, !checkUpdatesAutomatically) },
                        trailingContent = {
                            Switch(
                                checked = checkUpdatesAutomatically,
                                onCheckedChange = { viewModel.setCheckUpdatesAutomatically(context, it) },
                                colors = switchColors,
                                thumbContent = { thumbContent(checkUpdatesAutomatically) }
                            )
                        },
                        position = position
                    )
                }

                item { position ->
                    val onToggleUpdateNotifs: (Boolean) -> Unit = { desired ->
                        if (desired && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.setUpdateNotificationsEnabled(context, desired)
                        }
                    }
                    SettingsItem(
                        icon = Icons.Rounded.NotificationsActive,
                        title = stringResource(R.string.settings_update_notifications),
                        subtitle = stringResource(R.string.settings_update_notifications_desc),
                        onClick = { onToggleUpdateNotifs(!updateNotificationsEnabled) },
                        trailingContent = {
                            Switch(
                                checked = updateNotificationsEnabled,
                                onCheckedChange = onToggleUpdateNotifs,
                                colors = switchColors,
                                thumbContent = { thumbContent(updateNotificationsEnabled) }
                            )
                        },
                        position = position
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Science,
                        title = stringResource(R.string.settings_include_prereleases),
                        subtitle = stringResource(R.string.settings_include_prereleases_desc),
                        onClick = { viewModel.setIncludePreReleases(!includePreReleases) },
                        trailingContent = {
                            Switch(
                                checked = includePreReleases,
                                onCheckedChange = { viewModel.setIncludePreReleases(it) },
                                colors = switchColors,
                                thumbContent = { thumbContent(includePreReleases) }
                            )
                        },
                        position = position
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Refresh,
                        title = stringResource(R.string.settings_check_updates),
                        subtitle = stringResource(R.string.settings_check_updates_desc),
                        onClick = onCheckForUpdates,
                        position = position
                    )
                }

                item { position ->
                    val copiedVersionToast = stringResource(R.string.toast_copied_value, "Version")
                    SettingsItem(
                        icon = Icons.Rounded.Info,
                        title = stringResource(R.string.settings_version_label),
                        subtitle = versionName,
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("ByteMonitor Version", versionName))
                            Toast.makeText(
                                context,
                                copiedVersionToast,
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        trailingIcon = Icons.Rounded.ContentCopy,
                        position = position
                    )
                }
            }

            Spacer(modifier = Modifier.height(96.dp).navigationBarsPadding())
        }
    }

    if (showThemeModeDialog) {
        ThemeModeDialog(
            currentMode = themeMode,
            onDismiss = { showThemeModeDialog = false },
            onSelectMode = viewModel::setThemeMode,
        )
    }

    if (showThemeDialog) {
        ThemeDialog(
            currentAppTheme = appTheme,
            onDismiss = { showThemeDialog = false },
            onSelectAppTheme = viewModel::setAppTheme,
        )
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
