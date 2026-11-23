package com.godbeast.datamonitor.ui.dialogs

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Stars
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.BuildConfig
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.utils.AppReleaseInfo
import com.godbeast.datamonitor.utils.AppUpdateHelper
import com.godbeast.datamonitor.utils.ChangelogSection
import com.godbeast.datamonitor.utils.SizeFormatter
import com.godbeast.datamonitor.utils.UpdateDownloadState
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun WavyExpressiveDownloadRing(
    progress: Float,
    downloadedLabel: String,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
        label = "ringProgress"
    )

    // Morphe/M3 Expressive behavior: wave activates after ~8% and flattens out above 96%
    val targetAmplitude = if (animatedProgress in 0.08f..0.96f) 1f else 0f
    val animatedAmplitude by animateFloatAsState(
        targetValue = targetAmplitude,
        animationSpec = tween(durationMillis = 400),
        label = "waveAmplitude"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "wavePhase")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phaseRadians"
    )

    Box(modifier = modifier.size(200.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 7.dp.toPx()
            val maxWavePx = 4.5.dp.toPx() * animatedAmplitude
            val radius = (size.minDimension / 2f) - strokePx - maxWavePx
            val center = Offset(size.width / 2f, size.height / 2f)

            // Base circular track
            drawCircle(
                color = accentColor.copy(alpha = 0.16f),
                radius = radius,
                center = center,
                style = Stroke(width = strokePx)
            )

            // Active wavy progress arc
            val sweepDegrees = 360f * animatedProgress
            if (sweepDegrees > 0.5f) {
                val path = Path()
                val steps = (sweepDegrees * 1.5f).toInt().coerceAtLeast(16)
                val waveFrequency = 24f // Number of ripples around full circumference

                for (i in 0..steps) {
                    val fraction = i.toFloat() / steps.toFloat()
                    val deg = -90f + (sweepDegrees * fraction)
                    val rad = Math.toRadians(deg.toDouble()).toFloat()

                    // Taper wave smoothly at start and tip of the arc
                    val edgeTaper = sin(fraction * PI).toFloat().coerceIn(0f, 1f)
                    val waveOffset = sin((rad * waveFrequency) + wavePhase) * maxWavePx * edgeTaper
                    val r = radius + waveOffset

                    val x = center.x + r * cos(rad)
                    val y = center.y + r * sin(rad)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }

                drawPath(
                    path = path,
                    color = accentColor,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "${(animatedProgress * 100).toInt()}%",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = downloadedLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateDialog(
    tagName: String,
    releaseNotes: String?,
    latestRelease: AppReleaseInfo? = null,
    allReleases: List<AppReleaseInfo> = emptyList(),
    appUpdateHelper: AppUpdateHelper? = null,
    onDismiss: () -> Unit,
    onIgnore: () -> Unit = {},
    onUpdate: () -> Unit = {}
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val currentVersion = BuildConfig.VERSION_NAME
    val resolvedLatest = latestRelease ?: allReleases.firstOrNull() ?: AppReleaseInfo(
        tagName = tagName,
        versionClean = tagName.removePrefix("v"),
        publishedDate = "",
        isPreRelease = false,
        htmlUrl = "https://github.com/G0DBeasT/bytemonitor/releases/tag/$tagName",
        apkDownloadUrl = null,
        apkSizeBytes = 0L,
        sections = emptyList(),
        featureCount = 0,
        fixCount = 0,
        optimizationCount = 0,
        rawBody = releaseNotes ?: ""
    )

    val releasesList = if (allReleases.isNotEmpty()) allReleases else listOf(resolvedLatest)
    val isNewer = appUpdateHelper?.isNewerVersion(currentVersion, resolvedLatest.versionClean) ?: true

    // Track which releases are expanded in the accordion timeline
    var expandedTag by remember { mutableStateOf<String?>(resolvedLatest.tagName) }

    // Download state observation
    val downloadState by appUpdateHelper?.downloadState?.collectAsState() ?: remember {
        mutableStateOf<UpdateDownloadState>(UpdateDownloadState.Idle)
    }

    val showScrollToTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 2 }
    }

    val isDark = LocalIsDarkTheme.current

    ModalBottomSheet(
        onDismissRequest = {
            appUpdateHelper?.resetDownloadState()
            onDismiss()
        },
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = false,
            isAppearanceLightStatusBars = !isDark,
            isAppearanceLightNavigationBars = !isDark,
        )
    ) {
        AnimatedDialogContent(onBack = {
            appUpdateHelper?.resetDownloadState()
            onDismiss()
        }) {
            Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.88f)) {
                when (val state = downloadState) {
                    is UpdateDownloadState.Downloading,
                    is UpdateDownloadState.ReadyToInstall,
                    is UpdateDownloadState.Error -> {
                        // 1. Wavy Circular Progress & Direct Installer Screen
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            val progress = when (state) {
                                is UpdateDownloadState.Downloading -> state.progress
                                is UpdateDownloadState.ReadyToInstall -> 1f
                                is UpdateDownloadState.Idle, is UpdateDownloadState.Error -> 0f
                            }

                            val label = when (state) {
                                is UpdateDownloadState.Downloading ->
                                    "${SizeFormatter.format(state.bytesRead)} / ${SizeFormatter.format(state.totalBytes)}"
                                is UpdateDownloadState.ReadyToInstall -> "Download Complete"
                                is UpdateDownloadState.Error -> state.message
                                is UpdateDownloadState.Idle -> ""
                            }

                            WavyExpressiveDownloadRing(
                                progress = progress,
                                downloadedLabel = label,
                                accentColor = when (state) {
                                    is UpdateDownloadState.Error -> MaterialTheme.colorScheme.error
                                    is UpdateDownloadState.ReadyToInstall -> Color(0xFF34A853)
                                    is UpdateDownloadState.Downloading, is UpdateDownloadState.Idle -> MaterialTheme.colorScheme.primary
                                }
                            )

                            Spacer(modifier = Modifier.height(28.dp))

                            Text(
                                text = when (state) {
                                    is UpdateDownloadState.Downloading -> "Downloading ${resolvedLatest.tagName}…"
                                    is UpdateDownloadState.ReadyToInstall -> "Ready to Install"
                                    is UpdateDownloadState.Error -> "Download Failed"
                                    is UpdateDownloadState.Idle -> ""
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = when (state) {
                                    is UpdateDownloadState.Downloading -> "ByteMonitor update is being streamed to cache"
                                    is UpdateDownloadState.ReadyToInstall -> "Tap below if the system installer did not open automatically"
                                    is UpdateDownloadState.Error -> state.message
                                    is UpdateDownloadState.Idle -> ""
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 24.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(32.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        appUpdateHelper?.resetDownloadState()
                                    },
                                    modifier = Modifier.weight(1f).height(50.dp),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Text(if (state is UpdateDownloadState.ReadyToInstall) "Close" else "Cancel")
                                }

                                if (state is UpdateDownloadState.ReadyToInstall) {
                                    Button(
                                        onClick = {
                                            appUpdateHelper?.installApk(state.apkFile)
                                        },
                                        modifier = Modifier.weight(1.3f).height(50.dp),
                                        shape = RoundedCornerShape(16.dp)
                                    ) {
                                        Text("Install APK")
                                    }
                                } else if (state is UpdateDownloadState.Error) {
                                    Button(
                                        onClick = {
                                            appUpdateHelper?.downloadAndInstallApk(resolvedLatest)
                                        },
                                        modifier = Modifier.weight(1.3f).height(50.dp),
                                        shape = RoundedCornerShape(16.dp)
                                    ) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        // 2. Morphe Release Path & Categorized Changelog Timeline View
                        Column(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                item {
                                    // Header + Version Diff Chip
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                            shape = RoundedCornerShape(22.dp),
                                            modifier = Modifier.size(64.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CloudDownload,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(32.dp)
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(14.dp))

                                        Text(
                                            text = if (isNewer) "An update is available" else "Release History & Changelog",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )

                                        Spacer(modifier = Modifier.height(8.dp))

                                        // Version Diff Chip: vCurrent -> vLatest
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text(
                                                    text = "v$currentVersion",
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }

                                            Text(
                                                text = "→",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )

                                            Surface(
                                                color = if (isNewer) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                                shape = RoundedCornerShape(10.dp)
                                            ) {
                                                Text(
                                                    text = "v${resolvedLatest.versionClean}",
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isNewer) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                            }

                                            if (releasesList.size > 1) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                                    shape = RoundedCornerShape(10.dp)
                                                ) {
                                                    Text(
                                                        text = "${releasesList.size} releases",
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Accordion Release History List
                                itemsIndexed(
                                    items = releasesList,
                                    key = { _, it -> it.tagName }
                                ) { index, release ->
                                    val isExpanded = expandedTag == release.tagName
                                    val isInstalled = release.versionClean == currentVersion

                                    ReleaseTimelineCard(
                                        release = release,
                                        isLatest = index == 0,
                                        isInstalled = isInstalled,
                                        isExpanded = isExpanded,
                                        onToggleExpand = {
                                            expandedTag = if (isExpanded) null else release.tagName
                                        }
                                    )
                                }
                            }

                            // Floating Scroll To Top Button
                            AnimatedVisibility(
                                visible = showScrollToTop,
                                enter = fadeIn() + scaleIn(),
                                exit = fadeOut() + scaleOut(),
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .padding(end = 24.dp, bottom = 8.dp)
                            ) {
                                SmallFloatingActionButton(
                                    onClick = {
                                        coroutineScope.launch { listState.animateScrollToItem(0) }
                                    },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Scroll to top")
                                }
                            }

                            // Sticky Action Bar (GitHub + Download/Update Actions)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                tonalElevation = 6.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // View on GitHub button
                                        OutlinedButton(
                                            onClick = {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(resolvedLatest.htmlUrl))
                                                try { context.startActivity(intent) } catch (_: Exception) {}
                                            },
                                            modifier = Modifier.weight(1f).height(50.dp),
                                            shape = RoundedCornerShape(16.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("GitHub", maxLines = 1)
                                        }

                                        // Primary Download/Update button
                                        Button(
                                            onClick = {
                                                if (appUpdateHelper != null && resolvedLatest.apkDownloadUrl != null) {
                                                    appUpdateHelper.downloadAndInstallApk(resolvedLatest)
                                                } else {
                                                    onUpdate()
                                                }
                                            },
                                            modifier = Modifier.weight(1.5f).height(50.dp),
                                            shape = RoundedCornerShape(16.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary
                                            )
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.CloudDownload,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = if (isNewer) "Download & Install" else "Reinstall ${resolvedLatest.tagName}",
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    // Secondary Ignore / Dismiss actions
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (isNewer) {
                                            TextButton(onClick = onIgnore) {
                                                Text(
                                                    text = "Ignore this version",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                                                )
                                            }
                                        } else {
                                            Spacer(modifier = Modifier.width(1.dp))
                                        }

                                        TextButton(onClick = onDismiss) {
                                            Text(
                                                text = "Later",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReleaseTimelineCard(
    release: AppReleaseInfo,
    isLatest: Boolean,
    isInstalled: Boolean,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            1.dp,
            if (isLatest) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            // Header Row: Tag + Badges + Expand Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = release.tagName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        if (isInstalled) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Installed",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        if (isLatest) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Latest",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }

                        if (release.isPreRelease) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Pre-release",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }

                    if (release.publishedDate.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = release.publishedDate,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }

                IconButton(onClick = onToggleExpand, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Stat pills summary row (features, fixes, optimizations)
            if (release.featureCount > 0 || release.fixCount > 0 || release.optimizationCount > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (release.featureCount > 0) {
                        CategoryPill(
                            icon = Icons.Rounded.Stars,
                            label = "${release.featureCount} feat",
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (release.fixCount > 0) {
                        CategoryPill(
                            icon = Icons.Rounded.BugReport,
                            label = "${release.fixCount} fix",
                            color = Color(0xFFE57373)
                        )
                    }
                    if (release.optimizationCount > 0) {
                        CategoryPill(
                            icon = Icons.Rounded.Speed,
                            label = "${release.optimizationCount} perf",
                            color = Color(0xFF81C784)
                        )
                    }
                }
            }

            // Expanded Categorized Sections
            AnimatedVisibility(visible = isExpanded) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                        modifier = Modifier.padding(bottom = 10.dp)
                    )

                    if (release.sections.isNotEmpty()) {
                        release.sections.forEach { section ->
                            ChangelogSectionView(section = section)
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    } else if (release.rawBody.isNotBlank()) {
                        Text(
                            text = release.rawBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    color: Color
) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
    }
}

@Composable
private fun ChangelogSectionView(section: ChangelogSection) {
    val sectionColor = when {
        section.title.contains("feat", true) -> MaterialTheme.colorScheme.primary
        section.title.contains("fix", true) -> Color(0xFFE57373)
        section.title.contains("perf", true) || section.title.contains("optim", true) -> Color(0xFF81C784)
        else -> MaterialTheme.colorScheme.secondary
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = section.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = sectionColor,
            modifier = Modifier.padding(bottom = 4.dp)
        )

        section.items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = "•",
                    style = MaterialTheme.typography.bodySmall,
                    color = sectionColor,
                    modifier = Modifier.padding(end = 6.dp)
                )
                Text(
                    text = item,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 17.sp
                )
            }
        }
    }
}
