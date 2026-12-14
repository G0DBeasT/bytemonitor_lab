package com.godbeast.datamonitor.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.update.ApkInstaller
import com.godbeast.datamonitor.data.update.AppReleaseInfo
import com.godbeast.datamonitor.data.update.ChangelogCategory
import com.godbeast.datamonitor.data.update.ChangelogSection
import com.godbeast.datamonitor.ui.viewmodels.UpdatePhase
import com.godbeast.datamonitor.ui.viewmodels.UpdateViewModel
import java.util.Locale
import kotlinx.coroutines.launch

// Subtle wave tuning calibrated to gentle scalloped curvature instead of deep curves.
private const val SUBTLE_WAVE_AMPLITUDE = 0.42f
private val SUBTLE_WAVE_LENGTH = 30.dp
private val SUBTLE_WAVE_SPEED = 18.dp

private val FeatureBlue = Color(0xFF4C8DFF)
private val FixAmber = Color(0xFFE0A030)
private val PerfGreen = Color(0xFF34C759)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateScreen(
    viewModel: UpdateViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    BackHandler(enabled = true) {
        onClose()
    }

    val installSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.onReturnedFromInstallSettings()
    }

    val latest = uiState.latestRelease
    val currentVersion = BuildConfig.VERSION_NAME
    var expandedTag by remember(latest?.tagName) { mutableStateOf(latest?.tagName) }
    val showScrollToTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 2 } }

    val appIconBitmap = remember(context) {
        runCatching {
            context.packageManager.getApplicationIcon(context.packageName).toBitmap(128, 128).asImageBitmap()
        }.getOrNull()
    }

    val headerTitle = when (uiState.phase) {
        is UpdatePhase.Downloading -> stringResource(R.string.update_screen_title_downloading)
        is UpdatePhase.Installing -> stringResource(R.string.update_screen_title_installing)
        else -> if (uiState.isUpdateAvailable) {
            stringResource(R.string.update_screen_title_available)
        } else {
            stringResource(R.string.update_screen_title_up_to_date)
        }
    }

    val headerSubtitle = buildString {
        append(stringResource(R.string.app_name))
        latest?.tagName?.let { append(" · $it") }
    }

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
            // 1. Morphe-style Top Header (App icon + morphing title + version subtitle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (appIconBitmap != null) {
                    Image(
                        bitmap = appIconBitmap,
                        contentDescription = stringResource(R.string.cd_app_icon),
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = headerTitle,
                        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
                        label = "UpdateHeaderTitle",
                    ) { title ->
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Text(
                        text = headerSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 2. Main Body: smoothly transitions between Timeline Overview and Wavy Download Progress
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AnimatedContent(
                    targetState = uiState.phase,
                    transitionSpec = {
                        (fadeIn(tween(260)) + scaleIn(initialScale = 0.96f, animationSpec = tween(260))) togetherWith
                            (fadeOut(tween(200)) + scaleOut(targetScale = 0.98f, animationSpec = tween(200)))
                    },
                    label = "UpdatePhaseContent",
                ) { phase ->
                    when (phase) {
                        is UpdatePhase.Downloading -> {
                            WavyDownloadProgressView(
                                bytesDownloaded = phase.bytesDownloaded,
                                totalBytes = phase.totalBytes,
                                progress = phase.progress,
                            )
                        }
                        is UpdatePhase.Installing -> {
                            WavyDownloadProgressView(
                                bytesDownloaded = phase.apkFile.length(),
                                totalBytes = phase.apkFile.length(),
                                progress = 1f,
                                statusOverride = stringResource(R.string.update_screen_title_installing),
                            )
                        }
                        is UpdatePhase.Error -> {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = phase.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        UpdatePhase.Overview -> {
                            val releases = uiState.allReleases
                            val installedIdx = releases.indexOfFirst {
                                it.versionClean.equals(currentVersion, ignoreCase = true)
                            }

                            Box(modifier = Modifier.fillMaxSize()) {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 4.dp,
                                        bottom = 24.dp,
                                    ),
                                ) {
                                    if (latest != null && uiState.isUpdateAvailable) {
                                        item(key = "summary_card") {
                                            UpdateSummaryCard(
                                                currentVersion = "v$currentVersion",
                                                latestVersion = latest.tagName,
                                                newReleaseCount = uiState.newReleaseCount.coerceAtLeast(1),
                                                features = uiState.aggregateFeatures,
                                                fixes = uiState.aggregateFixes,
                                                optimizations = uiState.aggregateOptimizations,
                                            )
                                            Spacer(modifier = Modifier.height(18.dp))
                                        }
                                    }

                                    itemsIndexed(
                                        items = releases,
                                        key = { _, r -> r.tagName },
                                    ) { index, release ->
                                        // Show "Earlier releases" label once below installed (or after 3rd item)
                                        val earlierHeaderIndex = if (installedIdx >= 0) installedIdx + 1 else 3
                                        if (index == earlierHeaderIndex && index < releases.size) {
                                            Text(
                                                text = stringResource(R.string.update_earlier_releases),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(start = 34.dp, top = 8.dp, bottom = 10.dp),
                                            )
                                        }

                                        ReleaseTimelineRow(
                                            release = release,
                                            isLatest = index == 0,
                                            isInstalled = release.versionClean.equals(currentVersion, ignoreCase = true),
                                            isFirst = index == 0,
                                            isLast = index == releases.lastIndex,
                                            isExpanded = expandedTag == release.tagName,
                                            onToggle = {
                                                expandedTag = if (expandedTag == release.tagName) null else release.tagName
                                            },
                                        )
                                    }
                                }

                                androidx.compose.animation.AnimatedVisibility(
                                    visible = showScrollToTop,
                                    enter = fadeIn() + scaleIn(),
                                    exit = fadeOut() + scaleOut(),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 16.dp, bottom = 12.dp),
                                ) {
                                    SmallFloatingActionButton(
                                        onClick = { coroutineScope.launch { listState.animateScrollToItem(0) } },
                                        shape = CircleShape,
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Scroll to top")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Pinned Bottom Action Bar (Morphe stacked capsules)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (uiState.phase) {
                    is UpdatePhase.Downloading -> {
                        OutlinedButton(
                            onClick = { viewModel.cancelDownload() },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(stringResource(R.string.update_btn_close), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is UpdatePhase.Installing -> {
                        OutlinedButton(
                            onClick = { viewModel.triggerInstall() },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(stringResource(R.string.update_btn_install), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is UpdatePhase.Error -> {
                        Button(
                            onClick = { viewModel.startDownload() },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(stringResource(R.string.update_btn_retry), fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onClose,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(stringResource(R.string.update_btn_close))
                        }
                    }
                    UpdatePhase.Overview -> {
                        OutlinedButton(
                            onClick = {
                                val url = latest?.htmlUrl ?: "https://github.com/G0DBeasT/bytemonitor_lab/releases"
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_github),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.update_btn_github),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        if (uiState.isUpdateAvailable && latest?.apkDownloadUrl != null) {
                            Button(
                                onClick = { viewModel.startDownload() },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.update_btn_download),
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WavyDownloadProgressView(
    bytesDownloaded: Long,
    totalBytes: Long,
    progress: Float,
    statusOverride: String? = null,
) {
    val density = LocalDensity.current
    val animatedProgress by animateFloatAsState(
        targetValue = if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 180),
        label = "DownloadProgress",
    )

    val indicatorStroke = remember(density) {
        Stroke(width = with(density) { 7.dp.toPx() }, cap = StrokeCap.Round)
    }
    val trackStroke = remember(density) {
        Stroke(width = with(density) { 5.dp.toPx() }, cap = StrokeCap.Round)
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(204.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularWavyProgressIndicator(
                progress = { if (progress.isNaN()) Float.NaN else animatedProgress },
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                stroke = indicatorStroke,
                trackStroke = trackStroke,
                gapSize = 6.dp,
                amplitude = { p ->
                    if (p.isNaN() || (p > 0.01f && p < 0.99f)) SUBTLE_WAVE_AMPLITUDE else 0f
                },
                wavelength = SUBTLE_WAVE_LENGTH,
                waveSpeed = SUBTLE_WAVE_SPEED,
            )

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val pct = if (progress.isNaN()) 0 else (animatedProgress * 100).toInt().coerceIn(0, 100)
                Text(
                    text = "$pct%",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = statusOverride ?: formatMbPair(bytesDownloaded, totalBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatMbPair(downloaded: Long, total: Long): String {
    val dlMb = downloaded / (1024.0 * 1024.0)
    return if (total > 0L) {
        val totalMb = total / (1024.0 * 1024.0)
        String.format(Locale.ENGLISH, "%.1f / %.1f MB", dlMb, totalMb)
    } else {
        String.format(Locale.ENGLISH, "%.1f MB", dlMb)
    }
}

@Composable
private fun UpdateSummaryCard(
    currentVersion: String,
    latestVersion: String,
    newReleaseCount: Int,
    features: Int,
    fixes: Int,
    optimizations: Int,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                VersionPill(currentVersion, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant)
                Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                VersionPill(latestVersion, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = if (newReleaseCount == 1) "1 new release" else "$newReleaseCount new releases",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (features > 0 || fixes > 0 || optimizations > 0) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (features > 0) {
                        SummaryCategoryPill(Icons.Rounded.AutoAwesome, "$features features", FeatureBlue)
                    }
                    if (fixes > 0) {
                        SummaryCategoryPill(Icons.Rounded.BugReport, "$fixes fixes", FixAmber)
                    }
                    if (optimizations > 0) {
                        SummaryCategoryPill(Icons.Rounded.Speed, "$optimizations optimizations", PerfGreen)
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionPill(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
    }
}

@Composable
private fun SummaryCategoryPill(icon: ImageVector, label: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.18f),
        shape = RoundedCornerShape(50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = color,
            )
        }
    }
}

@Composable
private fun ReleaseTimelineRow(
    release: AppReleaseInfo,
    isLatest: Boolean,
    isInstalled: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    isExpanded: Boolean,
    onToggle: () -> Unit,
) {
    val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val arrowRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(220),
        label = "ChevronRotation",
    )

    val subtitleParts = buildList {
        if (release.relativeDate.isNotBlank()) add(release.relativeDate)
        if (release.featureCount > 0) add("${release.featureCount} ${if (release.featureCount == 1) "feature" else "features"}")
        if (release.fixCount > 0) add("${release.fixCount} ${if (release.fixCount == 1) "fix" else "fixes"}")
        if (release.optimizationCount > 0) add("${release.optimizationCount} ${if (release.optimizationCount == 1) "optimization" else "optimizations"}")
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        // Left Timeline Rail + Status Node
        Box(
            modifier = Modifier
                .width(28.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val nodeY = 16.dp.toPx()
                val strokePx = 1.5.dp.toPx()

                if (!isFirst) {
                    drawLine(lineColor, Offset(cx, 0f), Offset(cx, nodeY - 8.dp.toPx()), strokeWidth = strokePx)
                }
                if (!isLast) {
                    drawLine(lineColor, Offset(cx, nodeY + 8.dp.toPx()), Offset(cx, size.height), strokeWidth = strokePx)
                }

                when {
                    isLatest -> {
                        drawCircle(primaryColor.copy(alpha = 0.25f), radius = 8.dp.toPx(), center = Offset(cx, nodeY))
                        drawCircle(primaryColor, radius = 4.5.dp.toPx(), center = Offset(cx, nodeY))
                    }
                    isInstalled -> {
                        drawCircle(PerfGreen, radius = 5.5.dp.toPx(), center = Offset(cx, nodeY), style = Stroke(width = 2.5.dp.toPx()))
                    }
                    release.isPreRelease -> {
                        drawCircle(
                            color = lineColor,
                            radius = 5.5.dp.toPx(),
                            center = Offset(cx, nodeY),
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
                            ),
                        )
                    }
                    else -> {
                        drawCircle(lineColor, radius = 3.5.dp.toPx(), center = Offset(cx, nodeY))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // Right Content Column
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onToggle)
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = release.tagName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        if (isLatest) {
                            TimelineBadge("Latest", FeatureBlue.copy(alpha = 0.22f), FeatureBlue)
                        }
                        if (isInstalled) {
                            TimelineBadge("Installed", PerfGreen.copy(alpha = 0.22f), PerfGreen)
                        }
                        if (release.isPreRelease) {
                            TimelineBadge("Pre-release", FixAmber.copy(alpha = 0.22f), FixAmber)
                        }
                    }
                    if (subtitleParts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitleParts,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(arrowRotation),
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (release.sections.isNotEmpty()) {
                        release.sections.forEach { section ->
                            ChangelogCategoryCard(section = section)
                        }
                    } else if (release.rawBody.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                        ) {
                            Text(
                                text = release.rawBody,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineBadge(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
    }
}

@Composable
private fun ChangelogCategoryCard(section: ChangelogSection) {
    val (accent, icon) = when (section.category) {
        ChangelogCategory.NEW -> FeatureBlue to Icons.Rounded.AutoAwesome
        ChangelogCategory.FIXES -> FixAmber to Icons.Rounded.BugReport
        ChangelogCategory.PERFORMANCE -> PerfGreen to Icons.Rounded.Speed
        ChangelogCategory.OTHER -> MaterialTheme.colorScheme.secondary to Icons.Rounded.Tune
    }

    var showAll by remember(section) { mutableStateOf(false) }
    val collapseThreshold = 5
    val visibleItems = if (showAll || section.items.size <= collapseThreshold) {
        section.items
    } else {
        section.items.take(collapseThreshold)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Card Header: Tinted Icon + Category Name + Count Circle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accent.copy(alpha = 0.2f),
                    modifier = Modifier.size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Text(
                        text = section.items.size.toString(),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            visibleItems.forEachIndexed { idx, itemText ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = highlightIssueRefs(itemText, MaterialTheme.colorScheme.primary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 19.sp,
                    )
                }
                if (idx < visibleItems.lastIndex || section.items.size > collapseThreshold) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f))
                }
            }

            if (section.items.size > collapseThreshold) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showAll = !showAll }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showAll) {
                            stringResource(R.string.update_show_less)
                        } else {
                            stringResource(R.string.update_show_all, section.items.size)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (showAll) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

private fun highlightIssueRefs(text: String, accentColor: Color) = buildAnnotatedString {
    val regex = Regex("#[0-9]+")
    var lastIndex = 0
    regex.findAll(text).forEach { match ->
        append(text.substring(lastIndex, match.range.first))
        withStyle(SpanStyle(color = accentColor, fontWeight = FontWeight.SemiBold)) {
            append(match.value)
        }
        lastIndex = match.range.last + 1
    }
    if (lastIndex < text.length) {
        append(text.substring(lastIndex))
    }
}
