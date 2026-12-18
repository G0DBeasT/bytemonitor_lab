package com.godbeast.datamonitor.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.SwitchColors
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.ui.dialogs.*
import com.godbeast.datamonitor.ui.viewmodels.SettingsViewModel

private const val REPO_URL = "https://github.com/G0DBeasT/bytemonitor_lab"
private const val FEATURE_REQUEST_URL =
    "$REPO_URL/issues/new?template=feature_request.yml"
private const val NEW_ISSUE_URL =
    "$REPO_URL/issues/new"

private fun buildBugReportUrl(): String {
    val appVersion = Uri.encode("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    val device = Uri.encode("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
    return "$REPO_URL/issues/new?template=bug_report.yml&app_version=$appVersion&device=$device"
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
internal fun SupportAndUpdateSettings(
    viewModel: SettingsViewModel,
    onCheckForUpdates: () -> Unit,
    switchColors: SwitchColors,
    thumbContent: @Composable (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val checkUpdatesAutomatically by viewModel.checkUpdatesAutomatically.collectAsStateWithLifecycle()
    val updateNotificationsEnabled by viewModel.updateNotificationsEnabled.collectAsStateWithLifecycle()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.setUpdateNotificationsEnabled(context, granted)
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
                position = position
            )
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
