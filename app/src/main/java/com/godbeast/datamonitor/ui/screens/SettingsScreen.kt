// System settings screen containing the monitoring controls, appearance options,
// reset scheduling and app information.
package com.godbeast.datamonitor.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.godbeast.datamonitor.utils.PermissionHelper
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenWidgets: () -> Unit,
    onCheckForUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.toggleMonitoring(true)
        }
    }

    val usageAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (PermissionHelper.hasUsageAccess(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            } else {
                viewModel.toggleMonitoring(true)
            }
        }
    }

    val themeTransition = LocalThemeTransition.current
    val monitoringEnabled by viewModel.monitoringEnabled.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val useMaterialYou by viewModel.useMaterialYou.collectAsState()
    val useAmoled by viewModel.useAmoled.collectAsState()
    val languageCode by viewModel.language.collectAsState()
    val checkUpdatesAutomatically by viewModel.checkUpdatesAutomatically.collectAsState()

    val resetTimeHour by viewModel.resetTimeHour.collectAsState()
    val resetTimeMinute by viewModel.resetTimeMinute.collectAsState()
    val monthlyResetDay by viewModel.monthlyResetDay.collectAsState()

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
            packageInfo.versionName
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    var showThemeDialog by remember { mutableStateOf(value = false) }
    var showLanguageDialog by remember { mutableStateOf(value = false) }
    var showLicensesDialog by remember { mutableStateOf(value = false) }
    var showPrivacyDialog by remember { mutableStateOf(value = false) }
    var showTermsDialog by remember { mutableStateOf(value = false) }
    var showResetTimeDialog by remember { mutableStateOf(false) }
    var showResetDayDialog by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
    ) {
        SettingsGroup(title = stringResource(R.string.settings_section_general), staggerIndex = 0) {
            SettingsItem(
                icon = Icons.Rounded.DataUsage,
                title = stringResource(R.string.settings_monitoring_toggle),
                subtitle = stringResource(R.string.settings_monitoring_desc),
                trailingContent = {
                    Switch(
                        checked = monitoringEnabled == true,
                        onCheckedChange = { checked ->
                            if (checked) {
                                val hasUsageStats = PermissionHelper.hasUsageAccess(context)
                                if (!hasUsageStats) {
                                    val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                    usageAccessLauncher.launch(intent)
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                                ) {
                                    notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.toggleMonitoring(true)
                                }
                            } else {
                                viewModel.toggleMonitoring(false)
                            }
                        },
                        enabled = monitoringEnabled != null,
                        colors = switchColors,
                        thumbContent = { thumbContent(monitoringEnabled == true) }
                    )
                }
            )
            SettingsItem(
                icon = Icons.Rounded.Schedule,
                title = stringResource(R.string.settings_reset_time),
                subtitle = "${stringResource(R.string.settings_reset_time_desc)} (${
                    LocalTime.of(resetTimeHour, resetTimeMinute)
                        .format(DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH))
                        .replace("a.m.", "AM")
                        .replace("p.m.", "PM")
                        .replace("am", "AM")
                        .replace("pm", "PM")
                        .uppercase(Locale.ENGLISH)
                })",
                onClick = { showResetTimeDialog = true }
            )
            SettingsItem(
                icon = Icons.Rounded.CalendarMonth,
                title = stringResource(R.string.settings_monthly_reset_day),
                subtitle = stringResource(R.string.settings_monthly_reset_day_desc, monthlyResetDay),
                onClick = { showResetDayDialog = true }
            )
        }

        SettingsGroup(title = stringResource(R.string.settings_section_appearance), staggerIndex = 1) {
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
                icon = Icons.Rounded.AutoAwesome,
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

            SettingsItem(
                icon = Icons.Rounded.Language,
                title = stringResource(R.string.settings_language),
                subtitle = when (languageCode) {
                    "ar" -> stringResource(R.string.language_arabic)
                    "fr" -> stringResource(R.string.language_french)
                    "es" -> stringResource(R.string.language_spanish)
                    "de" -> stringResource(R.string.language_german)
                    "pt" -> stringResource(R.string.language_portuguese)
                    "it" -> stringResource(R.string.language_italian)
                    "zh" -> stringResource(R.string.language_chinese)
                    "hi" -> stringResource(R.string.language_hindi)
                    "ja" -> stringResource(R.string.language_japanese)
                    "ko" -> stringResource(R.string.language_korean)
                    "ru" -> stringResource(R.string.language_russian)
                    "tr" -> stringResource(R.string.language_turkish)
                    "id" -> stringResource(R.string.language_indonesian)
                    "vi" -> stringResource(R.string.language_vietnamese)
                    "pl" -> stringResource(R.string.language_polish)
                    "uk" -> stringResource(R.string.language_ukrainian)
                    else -> stringResource(R.string.language_default)
                },
                onClick = { showLanguageDialog = true }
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
                icon = Icons.Rounded.Shield,
                title = stringResource(R.string.settings_privacy_policy),
                onClick = { showPrivacyDialog = true }
            )
            SettingsItem(
                icon = Icons.Rounded.Gavel,
                title = stringResource(R.string.settings_terms_conditions),
                onClick = { showTermsDialog = true }
            )
            SettingsItem(
                icon = Icons.Rounded.Description,
                title = stringResource(R.string.settings_licenses),
                onClick = { showLicensesDialog = true }
            )
            SettingsItem(
                icon = Icons.Rounded.Code,
                title = stringResource(R.string.settings_view_source),
                subtitle = stringResource(R.string.settings_view_source_desc),
                onClick = {
                    val intent = Intent(Intent.ACTION_VIEW, "https://github.com/G0DBeasT/bytemonitor".toUri())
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
                icon = Icons.Rounded.CloudDownload,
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
                icon = Icons.Rounded.Update,
                title = stringResource(R.string.settings_check_updates),
                subtitle = stringResource(R.string.settings_check_updates_desc),
                onClick = onCheckForUpdates
            )
            SettingsItem(
                icon = Icons.Rounded.Info,
                title = stringResource(R.string.settings_version_label),
                subtitle = versionName,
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

    if (showLanguageDialog) {
        LanguageDialog(
            currentLanguageCode = languageCode,
            onDismiss = { showLanguageDialog = false },
            onSelect = viewModel::setLanguage
        )
    }

    if (showLicensesDialog) {
        LegalDialog(
            title = stringResource(R.string.settings_licenses),
            content = stringResource(R.string.legal_licenses),
        ) { showLicensesDialog = false }
    }

    if (showPrivacyDialog) {
        LegalDialog(
            title = stringResource(R.string.settings_privacy_policy),
            content = stringResource(R.string.legal_privacy_policy),
        ) { showPrivacyDialog = false }
    }

    if (showTermsDialog) {
        LegalDialog(
            title = stringResource(R.string.settings_terms_conditions),
            content = stringResource(R.string.legal_terms_conditions),
        ) { showTermsDialog = false }
    }

    if (showResetTimeDialog) {
        ResetTimeDialog(
            currentHour = resetTimeHour,
            currentMinute = resetTimeMinute,
            onDismiss = { showResetTimeDialog = false },
        ) { hour, minute, _ ->
            viewModel.setResetTime(hour, minute)
            showResetTimeDialog = false
        }
    }

    if (showResetDayDialog) {
        ResetDayDialog(
            currentDay = monthlyResetDay,
            onDismiss = { showResetDayDialog = false },
        ) { day ->
            viewModel.setMonthlyResetDay(day)
            showResetDayDialog = false
        }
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
