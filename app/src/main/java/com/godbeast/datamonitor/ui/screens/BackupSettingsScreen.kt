package com.godbeast.datamonitor.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.ArchiveBackup
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.utils.DateFormats
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSettingsScreen(
    onBack: () -> Unit,
    onHistoryUpdated: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    var linkedFolderUri by remember { mutableStateOf(ArchiveBackup.getLinkedFolderUri(context)) }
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
                if (synced) lastBackupMs = ArchiveBackup.lastAutoBackupTimeMillis(context)
                onHistoryUpdated()
                val msg = when {
                    restored > 0 -> "Linked folder & restored $restored backup(s)"
                    synced -> "Backup folder linked & synced"
                    else -> "Backup folder linked"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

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

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val ok = ArchiveBackup.importArchive(context, uri)
                if (ok) onHistoryUpdated()
                Toast.makeText(
                    context,
                    if (ok) R.string.toast_import_success else R.string.toast_import_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val backupLocationLabel = if (linkedFolderUri != null) "Linked backup folder" else "Documents/ByteMonitor"
    val autoBackupSubtitle = remember(lastBackupMs, backupLocationLabel) {
        val ts = lastBackupMs
        if (ts != null && ts > 0L) {
            val formatted = DateFormats.format(DateFormats.BACKUP_TIMESTAMP, ts)
            "Auto-saved to $backupLocationLabel ($formatted)"
        } else {
            "Tap to link Documents/ByteMonitor for reinstall-safe auto-backup"
        }
    }

    BackHandler { onBack() }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_backup_restore_title),
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars,
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
                .consumeWindowInsets(padding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SettingsGroup(
                title = stringResource(R.string.settings_section_backup_options),
                icon = Icons.Outlined.CloudQueue,
                isFirstGroup = true,
            ) {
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
                                        onHistoryUpdated()
                                    }
                                    Toast.makeText(
                                        context,
                                        if (ok) R.string.toast_auto_backup_success else R.string.toast_export_failed,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        position = position,
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.Upload,
                        title = stringResource(R.string.settings_backup_export),
                        subtitle = stringResource(R.string.settings_backup_export_desc),
                        onClick = {
                            val dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                            exportLauncher.launch("bytemonitor-history-$dateStr.bmarchive")
                        },
                        position = position,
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
                        position = position,
                    )
                }
            }
        }
    }
}
