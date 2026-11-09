// System settings screen: appearance, refresh, widgets and app information.
// English-only, no legal pages. Monitoring is permanent and notification-free.
package com.godbeast.datamonitor.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.ui.dialogs.*
import com.godbeast.datamonitor.ui.theme.LocalThemeTransition
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel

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
    val useMaterialYou by viewModel.useMaterialYou.collectAsState()
    val useAmoled by viewModel.useAmoled.collectAsState()
    val checkUpdatesAutomatically by viewModel.checkUpdatesAutomatically.collectAsState()
    val liveRefreshSeconds by viewModel.liveRefreshSeconds.collectAsState()

    val accentColor by viewModel.accentColor.collectAsState()

    val isSystemInDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        else -> isSystemInDark
    }

    val switchColors = if (useMaterialYou) {
        SwitchDefaults.colors()
    } else {
        SwitchDefaults.colors(
            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
            checkedTrackColor = MaterialTheme.colorScheme.primary,
            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            uncheckedBorderColor = Color.Transparent,
        )
    }

    val thumbContent: @Composable (Boolean) -> Unit = { checked ->
        Icon(
            imageVector = if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest
        )
    }

    var showAccentColorDialog by remember { mutableStateOf(value = false) }

    val versionName = remember {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) packageInfo.longVersionCode else @Suppress("DEPRECATION") packageInfo.versionCode
            "${packageInfo.versionName} ($code)"
        } catch (_: Exception) {
            "2.4.0 (42)"
        }
    }

    var showThemeDialog by remember { mutableStateOf(value = false) }
    var showLiveRefreshDialog by remember { mutableStateOf(value = false) }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        SettingsGroup(title = stringResource(R.string.settings_section_appearance), staggerIndex = 0) {
            SettingsItem(
                icon = Icons.Rounded.Palette,
                title = stringResource(R.string.settings_app_theme),
                subtitle = when (themeMode) {
                    ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                    ThemeMode.DARK -> stringResource(R.string.theme_dark)
                    else -> stringResource(R.string.theme_system)
                },
                onClick = { showThemeDialog = true }
            )

            SettingsItem(
                icon = Icons.Rounded.Bolt,
                title = stringResource(R.string.settings_material_you),
                subtitle = stringResource(R.string.settings_material_you_desc),
                trailingContent = {
                    Switch(
                        checked = useMaterialYou,
                        onCheckedChange = { checked ->
                            themeTransition.startTransition {
                                viewModel.setUseMaterialYou(checked)
                            }
                        },
                        colors = switchColors,
                        thumbContent = { thumbContent(useMaterialYou) }
                    )
                }
            )

            if (!useMaterialYou) {
                SettingsItem(
                    icon = Icons.Rounded.ColorLens,
                    title = stringResource(R.string.settings_accent_color),
                    subtitle = stringResource(R.string.settings_accent_color_desc),
                    onClick = { showAccentColorDialog = true },
                    trailingContent = {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .background(
                                    color = accentColor?.let { Color(it) } ?: MaterialTheme.colorScheme.primary,
                                    shape = CircleShape
                                )
                        )
                    }
                )
            }

            if (isDark) {
                SettingsItem(
                    icon = Icons.Rounded.DarkMode,
                    title = stringResource(R.string.settings_amoled_mode),
                    subtitle = stringResource(R.string.settings_amoled_mode_desc),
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
                    }
                )
            }

        }

        SettingsGroup(title = stringResource(R.string.settings_section_refresh), staggerIndex = 1) {
            SettingsItem(
                icon = Icons.Rounded.Refresh,
                title = stringResource(R.string.settings_live_refresh),
                subtitle = if (liveRefreshSeconds <= 0) {
                    stringResource(R.string.option_live_refresh_off)
                } else {
                    stringResource(R.string.option_live_refresh_seconds, liveRefreshSeconds)
                },
                onClick = { showLiveRefreshDialog = true }
            )
        }

        SettingsGroup(title = stringResource(R.string.settings_section_widget), staggerIndex = 2) {
            SettingsItem(
                icon = Icons.Rounded.Widgets,
                title = stringResource(R.string.title_homescreen_widgets),
                subtitle = stringResource(R.string.settings_home_widgets_desc),
                onClick = onOpenWidgets
            )
        }

        SettingsGroup(title = stringResource(R.string.settings_section_about), staggerIndex = 3) {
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
                }
            )
            SettingsItem(
                icon = Icons.Rounded.Sync,
                title = stringResource(R.string.settings_auto_check_updates),
                subtitle = stringResource(R.string.settings_auto_check_updates_desc),
                trailingContent = {
                    Switch(
                        checked = checkUpdatesAutomatically,
                        onCheckedChange = { viewModel.setCheckUpdatesAutomatically(it) },
                        colors = switchColors,
                        thumbContent = { thumbContent(checkUpdatesAutomatically) }
                    )
                }
            )
            SettingsItem(
                icon = Icons.Rounded.Refresh,
                title = stringResource(R.string.settings_check_updates),
                subtitle = stringResource(R.string.settings_check_updates_desc),
                onClick = onCheckForUpdates
            )
            SettingsItem(
                icon = Icons.Rounded.Info,
                title = stringResource(R.string.settings_version_label),
                subtitle = versionName,
                showChevron = true
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }

    if (showThemeDialog) {
        ThemeDialog(
            currentTheme = themeMode,
            onDismiss = { showThemeDialog = false },
            onSelect = viewModel::setThemeMode
        )
    }

    if (showLiveRefreshDialog) {
        LiveRefreshDialog(
            currentSeconds = liveRefreshSeconds,
            onDismiss = { showLiveRefreshDialog = false },
            onSelect = viewModel::setLiveRefreshSeconds
        )
    }

    if (showAccentColorDialog) {
        AccentColorDialog(
            currentColor = accentColor,
            onDismiss = { showAccentColorDialog = false },
        ) { viewModel.setAccentColor(it) }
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
