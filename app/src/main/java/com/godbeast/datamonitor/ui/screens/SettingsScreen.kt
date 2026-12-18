// System settings screen: appearance, widgets, network, history/backup, feedback, and app information.
package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.ui.dialogs.*
import com.godbeast.datamonitor.ui.theme.LocalThemeTransition
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenWidgets: () -> Unit,
    onOpenNetworkInfo: () -> Unit,
    onOpenCellInfo: () -> Unit,
    onOpenBackupSettings: () -> Unit,
    onCheckForUpdates: () -> Unit,
    historyRefreshToken: Int = 0,
    scrollToTopEvents: Flow<Unit> = emptyFlow(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val themeTransition = LocalThemeTransition.current
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val useAmoled by viewModel.useAmoled.collectAsStateWithLifecycle()
    val appTheme by viewModel.appTheme.collectAsStateWithLifecycle()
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

    var showThemeModeDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()
    LaunchedEffect(scrollToTopEvents) {
        scrollToTopEvents.collectLatest {
            if (scrollState.value > 0) {
                scrollState.animateScrollTo(0)
            }
        }
    }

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

            SupportAndUpdateSettings(viewModel, onCheckForUpdates, switchColors, thumbContent)

            Spacer(modifier = Modifier.height(96.dp).navigationBarsPadding())
        }
    }

    if (showThemeModeDialog) {
        ThemeModeDialog(
            currentMode = themeMode,
            currentAppTheme = appTheme,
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
