package com.godbeast.datamonitor.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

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
        append(" · v$currentVersion")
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
            // 1. Top Header (App icon + morphing title + current version subtitle)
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

            // 2. Main Body: smoothly transitions between Curvy Wave Release History and Download Progress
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
                            when {
                                uiState.isChecking && releases.isEmpty() -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(14.dp),
                                        ) {
                                            CircularWavyProgressIndicator(
                                                modifier = Modifier.size(56.dp),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Text(
                                                text = stringResource(R.string.update_loading_history),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                releases.isEmpty() -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize().padding(32.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.toast_update_check_failed),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            OutlinedButton(
                                                onClick = { viewModel.openReleaseHistory() },
                                                shape = RoundedCornerShape(50),
                                            ) {
                                                Text(stringResource(R.string.update_btn_retry))
                                            }
                                        }
                                    }
                                }
                                else -> {
                                    val pagerState = rememberPagerState(
                                        initialPage = 0,
                                        pageCount = { releases.size },
                                    )

                                    Column(modifier = Modifier.fillMaxSize()) {
                                        if (latest != null && uiState.isUpdateAvailable) {
                                            CompactUpdateSummaryStrip(
                                                currentVersion = "v$currentVersion",
                                                latestVersion = latest.tagName,
                                                newReleaseCount = uiState.newReleaseCount.coerceAtLeast(1),
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                        }

                                        // Interactive Curvy Wave Timeline with slidable release dots
                                        CurvyWaveReleaseTimeline(
                                            releases = releases,
                                            pagerState = pagerState,
                                            currentVersion = currentVersion,
                                            modifier = Modifier.fillMaxWidth(),
                                        )

                                        Spacer(modifier = Modifier.height(6.dp))

                                        // Synced HorizontalPager displaying Morphe-style New & Fixes tables per release
                                        HorizontalPager(
                                            state = pagerState,
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxWidth(),
                                            beyondViewportPageCount = 1,
                                        ) { page ->
                                            val release = releases[page]
                                            ReleaseDetailPage(
                                                release = release,
                                                isLatest = page == 0,
                                                isInstalled = release.versionClean.equals(currentVersion, ignoreCase = true),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Pinned Bottom Action Bar — Download + Close when update exists; Close only when up to date (NO GitHub button)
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
                            Text(stringResource(R.string.update_btn_cancel), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is UpdatePhase.Installing -> {
                        Button(
                            onClick = { viewModel.triggerInstall() },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(50),
                        ) {
                            Text(stringResource(R.string.update_btn_install), fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onClose,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(stringResource(R.string.update_btn_close), fontWeight = FontWeight.SemiBold)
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
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(stringResource(R.string.update_btn_close), fontWeight = FontWeight.SemiBold)
                        }
                    }
                    UpdatePhase.Overview -> {
                        if (uiState.isUpdateAvailable && latest?.apkDownloadUrl != null) {
                            Button(
                                onClick = { viewModel.startDownload() },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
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

                        OutlinedButton(
                            onClick = onClose,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = stringResource(R.string.update_btn_close),
                                fontWeight = FontWeight.SemiBold,
                            )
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

@Composable
private fun CompactUpdateSummaryStrip(
    currentVersion: String,
    latestVersion: String,
    newReleaseCount: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VersionPill(
                    text = currentVersion,
                    bg = MaterialTheme.colorScheme.surfaceContainerHighest,
                    fg = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("→", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                VersionPill(
                    text = latestVersion,
                    bg = MaterialTheme.colorScheme.primaryContainer,
                    fg = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = if (newReleaseCount == 1) "1 new release" else "$newReleaseCount new releases",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * Interactive horizontal curvy sine-wave timeline with release dots pinned to the wave.
 * Syncs 1:1 with [pagerState]: swipe cards below, drag directly on the wave, or tap any dot.
 */
@Composable
private fun CurvyWaveReleaseTimeline(
    releases: List<AppReleaseInfo>,
    pagerState: PagerState,
    currentVersion: String,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()

    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val bgColor = MaterialTheme.colorScheme.background
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    val nodeSpacingPx = with(density) { 104.dp.toPx() }
    val waveAmplitudePx = with(density) { 18.dp.toPx() }
    val wavelengthPx = nodeSpacingPx * 2.2f

    val activeLabelStyle = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = primaryColor,
    )
    val inactiveLabelStyle = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        color = onSurfaceVariantColor,
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(106.dp)
                .pointerInput(releases.size, nodeSpacingPx) {
                    detectTapGestures { tapOffset ->
                        if (releases.isEmpty()) return@detectTapGestures
                        val centerX = size.width / 2f
                        val currentPos = pagerState.currentPage + pagerState.currentPageOffsetFraction
                        var bestIdx = -1
                        var bestDist = Float.MAX_VALUE
                        releases.indices.forEach { idx ->
                            val dotX = centerX + (idx - currentPos) * nodeSpacingPx
                            val dist = abs(tapOffset.x - dotX)
                            if (dist < nodeSpacingPx * 0.48f && dist < bestDist) {
                                bestDist = dist
                                bestIdx = idx
                            }
                        }
                        if (bestIdx >= 0) {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(bestIdx)
                            }
                        }
                    }
                }
                .pointerInput(releases.size, nodeSpacingPx) {
                    if (releases.size <= 1) return@pointerInput
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val pageSize = pagerState.layoutInfo.pageSize.takeIf { it > 0 } ?: 1
                            val rawDelta = (-dragAmount / nodeSpacingPx) * pageSize
                            pagerState.dispatchRawDelta(rawDelta)
                        },
                        onDragEnd = {
                            val target = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                .roundToInt()
                                .coerceIn(0, releases.lastIndex)
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(target)
                            }
                        },
                        onDragCancel = {
                            val target = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                .roundToInt()
                                .coerceIn(0, releases.lastIndex)
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(target)
                            }
                        },
                    )
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val centerX = w / 2f
                val waveCenterY = h * 0.44f
                val currentPos = pagerState.currentPage + pagerState.currentPageOffsetFraction

                fun waveYAtWorldX(worldX: Float): Float {
                    val angle = (worldX / wavelengthPx) * (2.0 * PI) + (PI / 4.0)
                    return waveCenterY + (sin(angle) * waveAmplitudePx).toFloat()
                }

                // 1. Continuous curvy sine wave ribbon
                val wavePath = Path()
                val stepPx = 6f
                var sx = 0f
                var started = false
                while (sx <= w + stepPx) {
                    val clampedX = sx.coerceAtMost(w)
                    val worldX = (clampedX - centerX) + currentPos * nodeSpacingPx
                    val sy = waveYAtWorldX(worldX)
                    if (!started) {
                        wavePath.moveTo(clampedX, sy)
                        started = true
                    } else {
                        wavePath.lineTo(clampedX, sy)
                    }
                    sx += stepPx
                }

                // Soft glowing wave underlay
                drawPath(
                    path = wavePath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            outlineColor.copy(alpha = 0.08f),
                            primaryColor.copy(alpha = 0.22f),
                            tertiaryColor.copy(alpha = 0.22f),
                            outlineColor.copy(alpha = 0.08f),
                        ),
                    ),
                    style = Stroke(
                        width = 8.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Crisp main wave curve
                drawPath(
                    path = wavePath,
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            outlineColor.copy(alpha = 0.25f),
                            primaryColor.copy(alpha = 0.85f),
                            tertiaryColor.copy(alpha = 0.75f),
                            outlineColor.copy(alpha = 0.25f),
                        ),
                    ),
                    style = Stroke(
                        width = 2.6.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // 2. Release dots pinned on the wave curve
                releases.forEachIndexed { idx, release ->
                    val dotX = centerX + (idx - currentPos) * nodeSpacingPx
                    if (dotX < -60.dp.toPx() || dotX > w + 60.dp.toPx()) return@forEachIndexed

                    val worldX = idx * nodeSpacingPx
                    val dotY = waveYAtWorldX(worldX)
                    val distanceFromCenter = abs(idx - currentPos).coerceIn(0f, 1.5f)
                    val focusFactor = (1f - (distanceFromCenter / 1f)).coerceIn(0f, 1f)
                    val isInstalled = release.versionClean.equals(currentVersion, ignoreCase = true)
                    val isLatest = idx == 0

                    val baseRadius = (5.5f + 4.5f * focusFactor).dp.toPx()
                    val haloRadius = (11f + 7f * focusFactor).dp.toPx()

                    // Background knockout so wave line doesn't bleed through ring
                    drawCircle(
                        color = bgColor,
                        radius = baseRadius + 2.5.dp.toPx(),
                        center = Offset(dotX, dotY),
                    )

                    if (focusFactor > 0.05f) {
                        drawCircle(
                            color = primaryColor.copy(alpha = 0.22f * focusFactor),
                            radius = haloRadius,
                            center = Offset(dotX, dotY),
                        )
                    }

                    val dotColor = when {
                        focusFactor > 0.45f -> primaryColor
                        isInstalled -> PerfGreen
                        isLatest -> FeatureBlue
                        else -> outlineColor.copy(alpha = 0.9f)
                    }

                    drawCircle(
                        color = dotColor,
                        radius = baseRadius,
                        center = Offset(dotX, dotY),
                    )

                    if (focusFactor > 0.5f) {
                        drawCircle(
                            color = bgColor,
                            radius = baseRadius * 0.36f,
                            center = Offset(dotX, dotY),
                        )
                    } else if (isInstalled) {
                        drawCircle(
                            color = PerfGreen,
                            radius = baseRadius + 2.dp.toPx(),
                            center = Offset(dotX, dotY),
                            style = Stroke(width = 1.6.dp.toPx()),
                        )
                    }

                    // Version tag label positioned cleanly below the wave band
                    val style = if (focusFactor > 0.5f) activeLabelStyle else inactiveLabelStyle
                    val layoutResult = textMeasurer.measure(
                        text = release.tagName,
                        style = style,
                        maxLines = 1,
                    )
                    val labelX = dotX - layoutResult.size.width / 2f
                    val labelY = (h - layoutResult.size.height - 6.dp.toPx())
                    val labelAlpha = (0.45f + 0.55f * focusFactor).coerceIn(0.35f, 1f)
                    drawText(
                        textLayoutResult = layoutResult,
                        topLeft = Offset(labelX, labelY),
                        color = if (focusFactor > 0.5f) onSurfaceColor.copy(alpha = labelAlpha)
                        else onSurfaceVariantColor.copy(alpha = labelAlpha),
                    )
                }

                // 3. Soft left & right edge fade scrims
                val fadeWidth = 28.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(bgColor, Color.Transparent),
                        startX = 0f,
                        endX = fadeWidth,
                    ),
                    size = size.copy(width = fadeWidth),
                )
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, bgColor),
                        startX = w - fadeWidth,
                        endX = w,
                    ),
                    topLeft = Offset(w - fadeWidth, 0f),
                    size = size.copy(width = fadeWidth),
                )
            }
        }

        if (releases.size > 1) {
            Text(
                text = "${pagerState.currentPage + 1} / ${releases.size} · ${stringResource(R.string.update_slide_hint)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun ReleaseDetailPage(
    release: AppReleaseInfo,
    isLatest: Boolean,
    isInstalled: Boolean,
) {
    val subtitleParts = buildList {
        if (release.relativeDate.isNotBlank()) add(release.relativeDate)
        if (release.featureCount > 0) add("${release.featureCount} ${if (release.featureCount == 1) "feature" else "features"}")
        if (release.fixCount > 0) add("${release.fixCount} ${if (release.fixCount == 1) "fix" else "fixes"}")
        if (release.optimizationCount > 0) add("${release.optimizationCount} ${if (release.optimizationCount == 1) "optimization" else "optimizations"}")
    }.joinToString(" · ")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header_${release.tagName}") {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = release.tagName,
                        style = MaterialTheme.typography.titleMedium,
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
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = subtitleParts,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (release.sections.isNotEmpty()) {
            release.sections.forEach { section ->
                item(key = "${release.tagName}_${section.category.name}") {
                    ChangelogCategoryCard(section = section)
                }
            }
        } else {
            item(key = "${release.tagName}_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Text(
                        text = stringResource(R.string.update_no_changelog_entries),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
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
private fun VersionPill(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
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
    val (accent: Color, icon: ImageVector) = when (section.category) {
        ChangelogCategory.NEW -> FeatureBlue to Icons.Rounded.AutoAwesome
        ChangelogCategory.FIXES -> FixAmber to Icons.Rounded.BugReport
        ChangelogCategory.PERFORMANCE -> PerfGreen to Icons.Rounded.Speed
        ChangelogCategory.OTHER -> MaterialTheme.colorScheme.secondary to Icons.Rounded.Tune
    }

    var showAll by remember(section) { mutableStateOf(false) }
    val collapseThreshold = 6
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
            // Morphe-style Table Header: Tinted Icon Badge + Category Name + Count Circle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f))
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

            // Morphe-style Table Rows with colored bullet dot and crisp row dividers
            visibleItems.forEachIndexed { idx, itemText ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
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
                        text = highlightIssueRefs(itemText, FeatureBlue),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 19.sp,
                    )
                }
                if (idx < visibleItems.lastIndex || section.items.size > collapseThreshold) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f))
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
