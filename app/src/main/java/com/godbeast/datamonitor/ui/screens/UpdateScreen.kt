package com.godbeast.datamonitor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.update.ApkInstaller
import com.godbeast.datamonitor.ui.components.WavyDownloadProgressView
import com.godbeast.datamonitor.ui.viewmodels.UpdatePhase
import com.godbeast.datamonitor.ui.viewmodels.UpdateViewModel

@Composable
fun UpdateScreen(
    viewModel: UpdateViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    BackHandler(onBack = onClose)

    val installSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.onReturnedFromInstallSettings()
    }

    // Also resume installation if the user toggled "Allow from this source" and pressed Back
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onReturnedFromInstallSettings()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val latest = uiState.latestRelease ?: return
    val currentVersion = BuildConfig.VERSION_NAME

    val appIconBitmap = remember(context) {
        runCatching {
            context.packageManager.getApplicationIcon(context.packageName).toBitmap(128, 128).asImageBitmap()
        }.getOrNull()
    }

    // The download stays visible at 100% while Android asks for install permission.
    val phase = if (uiState.needsInstallPermissionPrompt) UpdatePhase.Installing else uiState.phase
    val headerTitle = when (phase) {
        is UpdatePhase.Downloading -> stringResource(R.string.update_screen_title_downloading)
        UpdatePhase.Installing -> stringResource(R.string.update_screen_title_installing)
        else -> stringResource(R.string.update_screen_title_available)
    }

    val headerSubtitle = "${stringResource(R.string.app_name)} · v$currentVersion → v${latest.versionClean}"

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (appIconBitmap != null) {
                    Image(
                        bitmap = appIconBitmap,
                        contentDescription = stringResource(R.string.cd_app_icon),
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = headerTitle,
                        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
                        label = "UpdateHeaderTitle",
                    ) { title ->
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Text(
                        text = headerSubtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            AnimatedContent(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                targetState = phase,
                // Keep one animation running through all progress events and the handoff to Android.
                contentKey = {
                    when (it) {
                        is UpdatePhase.Downloading, UpdatePhase.Installing -> UpdatePhase.Downloading::class
                        else -> it::class
                    }
                },
                transitionSpec = {
                    (fadeIn(tween(240)) + scaleIn(initialScale = 0.96f)) togetherWith
                        (fadeOut(tween(180)) + scaleOut(targetScale = 0.98f))
                },
                label = "UpdatePhaseContent",
            ) { current ->
                when (current) {
                    is UpdatePhase.Downloading, UpdatePhase.Installing -> {
                        val download = (current as? UpdatePhase.Downloading)?.progress
                        val status = when {
                            uiState.needsInstallPermissionPrompt -> R.string.update_perm_install_title
                            download == null -> R.string.update_status_confirm_install
                            download.bytesDownloaded == 0L -> R.string.update_status_connecting
                            else -> R.string.update_status_downloading_apk
                        }
                        WavyDownloadProgressView(
                            progress = download,
                            status = stringResource(status),
                        )
                    }
                    is UpdatePhase.Error -> Box(
                        modifier = Modifier.fillMaxSize().padding(28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = current.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    }
                    UpdatePhase.Overview -> LatestUpdateOverview("v$currentVersion", latest)
                }
            }

            UpdateActions(uiState, viewModel, onClose)
        }
    }

    if (uiState.needsInstallPermissionPrompt) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissInstallPermissionPrompt() },
            title = { Text(stringResource(R.string.update_perm_install_title)) },
            text = { Text(stringResource(R.string.update_perm_install_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        installSettingsLauncher.launch(ApkInstaller.createUnknownSourcesIntent(context))
                    },
                ) {
                    Text(stringResource(R.string.update_perm_install_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissInstallPermissionPrompt() }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            },
        )
    }
}
