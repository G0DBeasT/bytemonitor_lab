package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.viewmodels.UpdatePhase
import com.godbeast.datamonitor.ui.viewmodels.UpdateUiState
import com.godbeast.datamonitor.ui.viewmodels.UpdateViewModel

@Composable
internal fun UpdateActions(state: UpdateUiState, viewModel: UpdateViewModel, onClose: () -> Unit) {
    val downloading = state.phase is UpdatePhase.Downloading
    val readyToInstall = state.phase == UpdatePhase.Overview && state.downloadedApk != null
    val action = when {
        downloading || state.phase == UpdatePhase.Installing || state.needsInstallPermissionPrompt -> null
        state.phase is UpdatePhase.Error -> R.string.update_btn_retry
        readyToInstall -> R.string.update_btn_install
        state.latestRelease?.apkDownloadUrl != null -> R.string.update_btn_download
        else -> null
    }
    val buttonModifier = Modifier.fillMaxWidth().height(46.dp)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (action != null) {
            Button(
                onClick = if (readyToInstall) viewModel::triggerInstall else viewModel::startDownload,
                modifier = buttonModifier,
                shape = CircleShape,
            ) {
                if (action == R.string.update_btn_download) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(action), fontWeight = FontWeight.Bold)
            }
        }
        OutlinedButton(
            onClick = if (downloading) viewModel::cancelDownload else onClose,
            modifier = buttonModifier,
            shape = CircleShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Text(
                text = stringResource(if (downloading) R.string.update_btn_cancel else R.string.update_btn_close),
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
