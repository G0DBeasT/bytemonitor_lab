// System settings screen: appearance, refresh, widgets and app information.
// English-only, no legal pages. Monitoring is permanent and notification-free.
package com.godbeast.datamonitor.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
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
import androidx.core.net.toUri
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.ArchiveBackup
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.ui.dialogs.*
import com.godbeast.datamonitor.ui.theme.LocalThemeTransition
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel
import kotlinx.coroutines.launch

private const val REPO_URL = "https://github.com/G0DBeasT/bytemonitor"

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenWidgets: () -> Unit,
    onCheckForUpdates: () -> Unit,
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
            "2.4.0 (42)"
        }
    }

    var showThemeModeDialog by remember { mutableStateOf(value = false) }
    var showThemeDialog by remember { mutableStateOf(value = false) }

    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val ok = ArchiveBackup.exportArchive(context, uri)
                Toast.makeText(
                    context,
                    if (ok) R.string.toast_export_success else R.string.toast_export_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    var horizonDay by remember {
        mutableStateOf(UsageHistoryDb.get(context).meta("horizon_day"))
    }
    var linkedFolderUri by remember {
        mutableStateOf(ArchiveBackup.getLinkedFolderUri(context))
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val ok = ArchiveBackup.importArchive(context, uri)
                if (ok) {
                    horizonDay = UsageHistoryDb.get(context).meta("horizon_day")
                }
                Toast.makeText(
                    context,
                    if (ok) R.string.toast_import_success else R.string.toast_import_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val horizonString = remember(horizonDay) {
        if (horizonDay != null) {
            val date = java.time.LocalDate.ofEpochDay(horizonDay!!)
            date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
        } else {
            null
        }
    }

    var lastBackupMs by remember { mutableStateOf(ArchiveBackup.lastAutoBackupTimeMillis(context)) }
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            ArchiveBackup.linkBackupFolder(context, treeUri)
            linkedFolderUri = treeUri
            coroutineScope.launch {
                val restored = ArchiveBackup.restoreAllFromLinkedFolder(context)
                val synced = ArchiveBackup.syncAutoBackup(context, force = true)
                horizonDay = UsageHistoryDb.get(context).meta("horizon_day")
                if (synced) lastBackupMs = ArchiveBackup.lastAutoBackupTimeMillis(context)
                val msg = when {
                    restored > 0 -> "Linked folder & restored $restored backup(s)"
                    synced -> "Backup folder linked & synced"
                    else -> "Backup folder linked"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val backupLocationLabel = if (linkedFolderUri != null) "Linked backup folder" else "Documents/ByteMonitor"
    val autoBackupSubtitle = remember(lastBackupMs, backupLocationLabel) {
        if (lastBackupMs != null && (lastBackupMs ?: 0L) > 0L) {
            val formatted = com.godbeast.datamonitor.utils.DateFormats.format(
                com.godbeast.datamonitor.utils.DateFormats.BACKUP_TIMESTAMP,
                lastBackupMs!!
            )
            "Auto-saved to $backupLocationLabel ($formatted)"
        } else {
            "Tap to link Documents/ByteMonitor for reinstall-safe auto-backup"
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

        SettingsGroup(
            title = stringResource(R.string.settings_section_history_backup),
            icon = Icons.Outlined.CloudQueue,
            staggerIndex = 2
        ) {
            item { position ->
                SettingsItem(
                    icon = Icons.Rounded.History,
                    title = stringResource(R.string.settings_retention_policy_title),
                    subtitle = stringResource(R.string.settings_retention_policy_desc),
                    position = position
                )
            }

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
                    icon = Icons.Rounded.Sync,
                    title = stringResource(R.string.settings_auto_backup_title),
                    subtitle = autoBackupSubtitle,
                    onClick = {
                        if (linkedFolderUri == null) {
                            folderPickerLauncher.launch(ArchiveBackup.suggestedInitialDocumentsUri())
                        } else {
                            coroutineScope.launch {
                                val ok = ArchiveBackup.syncAutoBackup(context, force = true)
                                if (ok) {
                                    lastBackupMs = ArchiveBackup.lastAutoBackupTimeMillis(context)
                                    horizonDay = UsageHistoryDb.get(context).meta("horizon_day")
                                }
                                Toast.makeText(
                                    context,
                                    if (ok) R.string.toast_auto_backup_success else R.string.toast_export_failed,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    position = position
                )
            }

            item { position ->
                SettingsItem(
                    icon = Icons.Rounded.Upload,
                    title = stringResource(R.string.settings_backup_export),
                    subtitle = stringResource(R.string.settings_backup_export_desc),
                    onClick = {
                        val dateStr = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
                        exportLauncher.launch("bytemonitor-history-$dateStr.bmarchive")
                    },
                    position = position
                )
            }

            item { position ->
                SettingsItem(
                    icon = Icons.Rounded.Download,
                    title = stringResource(R.string.settings_backup_import),
                    subtitle = stringResource(R.string.settings_backup_import_desc),
                    onClick = {
                        importLauncher.launch(arrayOf("*/*"))
                    },
                    position = position
                )
            }
        }

        SettingsGroup(
            title = stringResource(R.string.settings_section_about),
            icon = Icons.Outlined.Info,
            staggerIndex = 3
        ) {
            item { position ->
                SettingsItem(
                    icon = painterResource(id = R.drawable.ic_github),
                    title = stringResource(R.string.settings_repo_link),
                    trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, REPO_URL.toUri())
                        val activity = context.findActivity()
                        val targetContext = activity ?: context
                        if (targetContext !is Activity) {
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            targetContext.startActivity(intent)
                        } catch (_: Exception) {}
                    },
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
                SettingsItem(
                    icon = Icons.Rounded.Info,
                    title = stringResource(R.string.settings_version_label),
                    subtitle = versionName,
                    showChevron = true,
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
