package com.godbeast.datamonitor.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.AppUsageArchive
import com.godbeast.datamonitor.data.history.ArchiveBackup
import com.godbeast.datamonitor.data.history.ArchiveCoverageSummary
import com.godbeast.datamonitor.data.history.UsageHistoryDb
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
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

    val unlinkedSubtitle = stringResource(R.string.settings_auto_backup_unlinked)
    val autoBackupSubtitle = remember(lastBackupMs, linkedFolderUri, unlinkedSubtitle) {
        val ts = lastBackupMs
        when {
            linkedFolderUri != null && ts != null && ts > 0L -> "Linked folder · ${formatShortTimestamp(ts)}"
            linkedFolderUri != null -> "Linked folder · Tap to sync now"
            else -> unlinkedSubtitle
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
            SavedHistoryCard(
                coverage = coverage,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )

            SettingsGroup(
                title = stringResource(R.string.settings_section_backup_sync),
                icon = Icons.Outlined.CloudQueue,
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
                        icon = Icons.Rounded.History,
                        title = stringResource(R.string.settings_rescue_hourly_title),
                        subtitle = if (isRescuingHours) {
                            stringResource(R.string.settings_rescue_hourly_running)
                        } else {
                            stringResource(R.string.settings_rescue_hourly_desc)
                        },
                        trailingContent = if (isRescuingHours) {
                            {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        } else {
                            null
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
            }

            SettingsGroup(
                title = stringResource(R.string.settings_section_backup_manual),
                icon = Icons.Outlined.FolderZip,
            ) {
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

@Composable
private fun SavedHistoryCard(
    coverage: ArchiveCoverageSummary?,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isDark = LocalIsDarkTheme.current
    val isAmoledSurface = isDark && colorScheme.background == Color.Black
    val containerColor = when {
        isAmoledSurface -> colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        isDark -> colorScheme.surfaceContainer
        else -> colorScheme.surfaceContainerLow
    }
    val borderColor = colorScheme.outlineVariant.copy(
        alpha = if (isAmoledSurface) 0.55f else 0.45f
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_archive_coverage_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colorScheme.onSurface,
                )
                val updatedLabel = coverage?.lastUpdatedMs?.takeIf { it > 0L }?.let {
                    "Updated ${formatShortTimestamp(it)}"
                } ?: if (coverage == null) "Loading…" else "Not synced"
                Text(
                    text = updatedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HistoryStatColumn(
                    label = "Daily",
                    count = coverage?.dailyDaysCount,
                    range = formatCompactRange(coverage?.dailyFirstDay, coverage?.dailyLastDay),
                    modifier = Modifier.weight(1f),
                )
                VerticalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    color = colorScheme.outlineVariant.copy(alpha = 0.4f),
                )
                HistoryStatColumn(
                    label = "Hourly",
                    count = coverage?.hourlyDaysCount,
                    range = formatCompactRange(coverage?.hourlyFirstDay, coverage?.hourlyLastDay),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun HistoryStatColumn(
    label: String,
    count: Int?,
    range: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
        Text(
            text = when {
                count == null -> "—"
                count == 1 -> "1 day"
                else -> "$count days"
            },
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            ),
            color = colorScheme.onSurface,
        )
        Text(
            text = range,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatCompactRange(firstDay: Long?, lastDay: Long?): String {
    if (firstDay == null || lastDay == null) return "No data yet"
    val first = LocalDate.ofEpochDay(firstDay)
    val last = LocalDate.ofEpochDay(lastDay)
    val currentYear = LocalDate.now().year
    val fmt = if (first.year == currentYear && last.year == currentYear) {
        DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    } else {
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    }
    val f = first.format(fmt)
    val l = last.format(fmt)
    return if (f == l) f else "$f – $l"
}

private fun formatShortTimestamp(epochMs: Long): String {
    val zdt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val pattern = if (zdt.year == LocalDate.now().year) "d MMM, HH:mm" else "d MMM yyyy, HH:mm"
    return zdt.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
}
