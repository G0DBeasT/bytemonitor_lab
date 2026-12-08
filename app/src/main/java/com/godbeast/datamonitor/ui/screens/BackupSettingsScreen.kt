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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Storage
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
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.ArchiveBackup
import com.godbeast.datamonitor.data.history.ArchiveCoverageSummary
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.utils.DateFormats
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    var lastBackupMs by remember { mutableStateOf<Long?>(null) }
    var coverage by remember { mutableStateOf<ArchiveCoverageSummary?>(null) }
    var isRescuingHours by remember { mutableStateOf(false) }
    var localRefreshToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(localRefreshToken) {
        withContext(Dispatchers.IO) {
            val backupMs = ArchiveBackup.lastAutoBackupTimeMillis(context)
            val summary = UsageHistoryDb.get(context).archiveCoverageSummary()
            withContext(Dispatchers.Main) {
                lastBackupMs = backupMs
                coverage = summary
            }
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            ArchiveBackup.linkBackupFolder(context, treeUri)
            linkedFolderUri = treeUri
            coroutineScope.launch {
                val restored = ArchiveBackup.restoreAllFromLinkedFolder(context)
                val synced = ArchiveBackup.syncAutoBackup(context, force = true)
                if (synced) {
                    lastBackupMs = withContext(Dispatchers.IO) { ArchiveBackup.lastAutoBackupTimeMillis(context) }
                }
                localRefreshToken++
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
                if (ok) {
                    localRefreshToken++
                    onHistoryUpdated()
                }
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
            "Auto-saved to $backupLocationLabel\nLast backup: $formatted"
        } else {
            "Tap to link Documents/ByteMonitor for reinstall-safe auto-backup"
        }
    }

    val coverageSubtitle = remember(coverage) {
        val c = coverage ?: return@remember "Loading saved history…"
        val fmt = DateTimeFormatter.ofPattern("d MMM yyyy")
        fun fmtRange(first: Long?, last: Long?, count: Int): String {
            if (first == null || last == null || count <= 0) return "None yet"
            val f = LocalDate.ofEpochDay(first).format(fmt)
            val l = LocalDate.ofEpochDay(last).format(fmt)
            return if (f == l) "$f (1 day)" else "$f – $l ($count days)"
        }
        val lastUpdatedLine = c.lastUpdatedMs?.takeIf { it > 0L }?.let {
            "Last updated: ${DateFormats.format(DateFormats.BACKUP_TIMESTAMP, it)}"
        } ?: "Last updated: Waiting for first sync"
        "Daily: ${fmtRange(c.dailyFirstDay, c.dailyLastDay, c.dailyDaysCount)}\n" +
            "Hourly: ${fmtRange(c.hourlyFirstDay, c.hourlyLastDay, c.hourlyDaysCount)}\n" +
            lastUpdatedLine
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
                                        lastBackupMs = withContext(Dispatchers.IO) {
                                            ArchiveBackup.lastAutoBackupTimeMillis(context)
                                        }
                                        localRefreshToken++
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
                        icon = Icons.Rounded.Storage,
                        title = stringResource(R.string.settings_archive_coverage_title),
                        subtitle = coverageSubtitle,
                        position = position,
                    )
                }

                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.History,
                        title = stringResource(R.string.settings_rescue_hourly_title),
                        subtitle = if (isRescuingHours) {
                            stringResource(R.string.settings_rescue_hourly_running)
                        } else {
                            stringResource(R.string.settings_rescue_hourly_desc)
                        },
                        onClick = {
                            if (!isRescuingHours) {
                                isRescuingHours = true
                                coroutineScope.launch {
                                    val rescued = AppUsageArchive.backfillAppHours(context, force = true)
                                    val caught = AppUsageArchive.catchUp(context, force = true)
                                    val ok = rescued && caught
                                    if (ok) {
                                        ArchiveBackup.syncAutoBackup(context, force = true)
                                        lastBackupMs = withContext(Dispatchers.IO) {
                                            ArchiveBackup.lastAutoBackupTimeMillis(context)
                                        }
                                    }
                                    localRefreshToken++
                                    onHistoryUpdated()
                                    isRescuingHours = false
                                    Toast.makeText(
                                        context,
                                        if (ok) R.string.toast_rescue_hourly_done else R.string.toast_rescue_hourly_failed,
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
