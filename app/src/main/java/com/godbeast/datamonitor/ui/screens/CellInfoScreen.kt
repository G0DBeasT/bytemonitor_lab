package com.godbeast.datamonitor.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.network.CellFilterTab
import com.godbeast.datamonitor.data.network.CellInfoReader
import com.godbeast.datamonitor.data.network.CellSnapshot
import com.godbeast.datamonitor.data.network.CellTowerInfo
import com.godbeast.datamonitor.data.network.SignalQuality
import com.godbeast.datamonitor.data.network.formatDistanceMeters
import com.godbeast.datamonitor.ui.components.SlidingPillSegmentedBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CellInfoScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    var hasPermissions by remember { mutableStateOf(CellInfoReader.hasRequiredPermissions(context)) }
    var isLive by remember { mutableStateOf(true) }
    var isResumed by remember { mutableStateOf(true) }
    var selectedTab by remember { mutableStateOf(CellFilterTab.ALL) }
    var snapshot by remember { mutableStateOf(CellSnapshot()) }
    val expandedIds = remember { mutableStateMapOf<String, Boolean>() }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermissions = CellInfoReader.hasRequiredPermissions(context)
        if (hasPermissions) {
            scope.launch { snapshot = CellInfoReader.readSnapshot(context) }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                    hasPermissions = CellInfoReader.hasRequiredPermissions(context)
                    if (hasPermissions) {
                        scope.launch { snapshot = CellInfoReader.readSnapshot(context) }
                    }
                }
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasPermissions, isLive, isResumed) {
        if (!hasPermissions || !isResumed) return@LaunchedEffect
        snapshot = CellInfoReader.readSnapshot(context)
        while (isActive && isLive) {
            delay(3_000L)
            snapshot = CellInfoReader.readSnapshot(context)
        }
    }

    BackHandler { onBack() }

    val subtitleText = remember(snapshot.totalCount, snapshot.servingCount, hasPermissions) {
        if (!hasPermissions) {
            ""
        } else {
            val cellWord = if (snapshot.totalCount == 1) "cell" else "cells"
            "${snapshot.totalCount} $cellWord · ${snapshot.servingCount} serving"
        }
    }

    val servingCells = remember(snapshot.cells) { snapshot.cells.filter { it.isServing } }
    val neighbourCells = remember(snapshot.cells) { snapshot.cells.filter { !it.isServing } }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.settings_cell_info_title),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitleText.isNotBlank()) {
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    if (hasPermissions) {
                        IconButton(onClick = { isLive = !isLive }) {
                            Icon(
                                imageVector = if (isLive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isLive) {
                                    stringResource(R.string.cd_cell_info_pause)
                                } else {
                                    stringResource(R.string.cd_cell_info_resume)
                                },
                            )
                        }
                        IconButton(onClick = {
                            scope.launch { snapshot = CellInfoReader.readSnapshot(context) }
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.cd_cell_info_refresh),
                            )
                        }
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
        if (!hasPermissions) {
            CellPermissionPrompt(
                onRequestPermissions = {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.READ_PHONE_STATE,
                        )
                    )
                },
                onOpenAppSettings = {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    runCatching { context.startActivity(intent) }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Segmented Filter Bar: All | Serving | Neighbours
                item(key = "filter_tabs") {
                    SlidingPillSegmentedBar(
                        options = listOf(
                            stringResource(R.string.filter_all),
                            stringResource(R.string.cell_info_tab_serving),
                            stringResource(R.string.cell_info_tab_neighbours),
                        ),
                        selectedIndex = when (selectedTab) {
                            CellFilterTab.ALL -> 0
                            CellFilterTab.SERVING -> 1
                            CellFilterTab.NEIGHBOURS -> 2
                        },
                        onSelect = { idx ->
                            selectedTab = when (idx) {
                                0 -> CellFilterTab.ALL
                                1 -> CellFilterTab.SERVING
                                else -> CellFilterTab.NEIGHBOURS
                            }
                        },
                    )
                }

                // Location-Off Warning Banner
                if (!snapshot.isLocationEnabled) {
                    item(key = "location_off_banner") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.cell_info_location_off_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    Text(
                                        text = stringResource(R.string.cell_info_location_off_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                        }
                                    },
                                ) {
                                    Text(stringResource(R.string.cell_info_enable))
                                }
                            }
                        }
                    }
                }

                // Hero Summary Card
                snapshot.primaryServing?.let { primary ->
                    item(key = "hero_card") {
                        CellHeroSummaryCard(
                            primary = primary,
                            visibleCount = snapshot.totalCount,
                            servingCount = snapshot.servingCount,
                            isLive = isLive && isResumed,
                        )
                    }
                }

                if (snapshot.cells.isEmpty()) {
                    item(key = "empty_cells") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CellTower,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = stringResource(R.string.cell_info_empty_title),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.cell_info_empty_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Serving Cells Section
                if (selectedTab != CellFilterTab.NEIGHBOURS && servingCells.isNotEmpty()) {
                    item(key = "header_serving") {
                        Text(
                            text = stringResource(R.string.cell_info_section_serving),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                    }
                    items(items = servingCells, key = { "serving_${it.id}" }) { cell ->
                        ExpandableCellCard(
                            cell = cell,
                            expanded = expandedIds[cell.id] == true,
                            onToggle = { expandedIds[cell.id] = !(expandedIds[cell.id] ?: false) },
                            onCopy = { copyCellDetails(context, cell) },
                        )
                    }
                }

                // Neighbouring Cells Section
                if (selectedTab != CellFilterTab.SERVING && neighbourCells.isNotEmpty()) {
                    item(key = "header_neighbours") {
                        Text(
                            text = stringResource(R.string.cell_info_section_neighbours),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                    }
                    items(items = neighbourCells, key = { "neighbour_${it.id}" }) { cell ->
                        ExpandableCellCard(
                            cell = cell,
                            expanded = expandedIds[cell.id] == true,
                            onToggle = { expandedIds[cell.id] = !(expandedIds[cell.id] ?: false) },
                            onCopy = { copyCellDetails(context, cell) },
                        )
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun CellPermissionPrompt(
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(72.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.CellTower,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.cell_info_perm_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.cell_info_perm_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onRequestPermissions,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(stringResource(R.string.cell_info_grant_permissions))
        }
        Spacer(modifier = Modifier.height(10.dp))
        FilledTonalButton(
            onClick = onOpenAppSettings,
            shape = CircleShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(stringResource(R.string.update_perm_install_action))
        }
    }
}

@Composable
private fun CellHeroSummaryCard(
    primary: CellTowerInfo,
    visibleCount: Int,
    servingCount: Int,
    isLive: Boolean,
) {
    val signalColor by animateColorAsState(
        targetValue = signalQualityColor(primary.quality),
        animationSpec = tween(durationMillis = 320),
        label = "HeroSignalColor",
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SignalCellularAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column {
                    Text(
                        text = primary.carrierName ?: stringResource(R.string.label_unknown),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${primary.shortRadio} · ${primary.simLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = primary.dbm?.let { "$it dBm" } ?: "-",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 30.sp,
                    ),
                    color = signalColor,
                )
                Text(
                    text = primary.quality.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Continuously moving wavy signal progress bar matching ByteMonitor's M3 Expressive style
            WavySignalProgressBar(
                progress = primary.signalFraction,
                isLive = isLive,
                activeColor = signalColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp),
            )

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeroStatColumn(
                        label = stringResource(R.string.cell_info_stat_visible),
                        value = visibleCount.toString(),
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    )
                    HeroStatColumn(
                        label = stringResource(R.string.cell_info_stat_serving),
                        value = servingCount.toString(),
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    )
                    HeroStatColumn(
                        label = stringResource(R.string.cell_info_stat_band),
                        value = primary.band ?: "-",
                        valueColor = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroStatColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = valueColor,
        )
    }
}

@Composable
private fun WavySignalProgressBar(
    progress: Float,
    isLive: Boolean,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    // Smoothly animate length whenever signal dBm changes
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0.05f, 1f),
        animationSpec = spring(
            dampingRatio = 0.80f,
            stiffness = Spring.StiffnessLow,
        ),
        label = "WavySignalLength",
    )

    // Smooth continuous wave motion while live; freezes cleanly when paused
    val wavePhase = if (isLive) {
        val infiniteTransition = rememberInfiniteTransition(label = "CellWaveMotion")
        val phase by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "WavePhase",
        )
        phase
    } else {
        0f
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cy = h / 2f
        val strokeW = 3.2.dp.toPx()
        val endDotRadius = 2.dp.toPx()
        val activeEnd = (w * animatedProgress).coerceIn(strokeW, w - endDotRadius)

        // Remaining flat track + subtle end dot
        val trackStart = activeEnd + 8.dp.toPx()
        if (trackStart < w - endDotRadius * 2f) {
            drawLine(
                color = trackColor,
                start = Offset(trackStart, cy),
                end = Offset(w - endDotRadius, cy),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = activeColor.copy(alpha = 0.75f),
                radius = endDotRadius,
                center = Offset(w - endDotRadius, cy),
            )
        }

        // Continuously moving sine wave segment
        val wavelength = 28.dp.toPx()
        val amplitude = (h * 0.30f).coerceAtMost(3.4.dp.toPx())
        val path = Path()
        var x = 0f
        var started = false
        while (x <= activeEnd) {
            val y = cy + sin((x / wavelength) * (2f * PI.toFloat()) - wavePhase) * amplitude
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
            x += 2.5f
        }
        if (started) {
            val endY = cy + sin((activeEnd / wavelength) * (2f * PI.toFloat()) - wavePhase) * amplitude
            path.lineTo(activeEnd, endY)
            drawPath(
                path = path,
                color = activeColor,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun ExpandableCellCard(
    cell: CellTowerInfo,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopy: () -> Unit,
) {
    val signalColor by animateColorAsState(
        targetValue = signalQualityColor(cell.quality),
        animationSpec = tween(durationMillis = 320),
        label = "CellCardSignalColor",
    )
    val animatedSignalFraction by animateFloatAsState(
        targetValue = cell.signalFraction.coerceIn(0.04f, 1f),
        animationSpec = spring(
            dampingRatio = 0.80f,
            stiffness = Spring.StiffnessLow,
        ),
        label = "CellCardSignalFraction",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(220),
        label = "CellChevron",
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onToggle),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = cell.radioLabel,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (cell.isServing) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = if (cell.isPrimary) {
                                    stringResource(R.string.cell_info_badge_primary)
                                } else {
                                    stringResource(R.string.cell_info_badge_serving)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = cell.dbm?.let { "$it dBm" } ?: "-",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = signalColor,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(chevronRotation),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Linear Signal Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedSignalFraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(signalColor)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Summary metadata chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                cell.band?.let { CellMetaChip("Band $it") }
                cell.channelNumber?.let { CellMetaChip("Ch $it") }
                cell.mccMnc?.let { CellMetaChip(it) }
                CellMetaChip(cell.simLabel)
            }

            // Expanded detailed sections (RSRP/RSRQ/SINR, Identity, Spectrum, Range, Copy)
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)) + expandVertically(tween(240)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(200)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                    // Metric mini-cards row (e.g. RSRP / RSRQ / SINR)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        cell.primaryMetrics.forEachIndexed { idx, metric ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                                    Text(
                                        text = metric.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (metric.unit.isNotBlank()) "${metric.value} ${metric.unit}" else metric.value,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (idx == 0) signalColor else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Identity section
                    val identityRows = buildList {
                        cell.carrierName?.let { add(stringResource(R.string.cell_info_carrier) to it) }
                        add(stringResource(R.string.cell_info_sim) to cell.simLabel)
                        cell.mccMnc?.let { add(stringResource(R.string.cell_info_mcc_mnc) to it) }
                        cell.cellId?.let { add(stringResource(R.string.cell_info_cell_id) to it) }
                        cell.pciOrPsc?.let { add(cell.pciOrPscLabel to it) }
                        cell.tacOrLac?.let { add(cell.tacOrLacLabel to it) }
                    }
                    if (identityRows.isNotEmpty()) {
                        CellDetailGroupCard(
                            title = stringResource(R.string.cell_info_group_identity),
                            rows = identityRows,
                        )
                    }

                    // Spectrum section
                    val spectrumRows = buildList {
                        cell.channelNumber?.let { add(cell.channelLabel to it.toString()) }
                        cell.band?.let { add(stringResource(R.string.cell_info_stat_band) to it) }
                        cell.bandwidthKhz?.let {
                            add(stringResource(R.string.cell_info_bandwidth) to "${it / 1000} MHz")
                        }
                    }
                    if (spectrumRows.isNotEmpty()) {
                        CellDetailGroupCard(
                            title = stringResource(R.string.cell_info_group_spectrum),
                            rows = spectrumRows,
                        )
                    }

                    // Range section (Timing Advance & Estimated Distance)
                    val rangeRows = buildList {
                        cell.timingAdvance?.let { add(stringResource(R.string.cell_info_timing_advance) to it.toString()) }
                        cell.estimatedDistanceMeters?.let {
                            add(stringResource(R.string.cell_info_distance) to formatDistanceMeters(it))
                        }
                    }
                    if (rangeRows.isNotEmpty()) {
                        CellDetailGroupCard(
                            title = stringResource(R.string.cell_info_group_range),
                            rows = rangeRows,
                        )
                    }

                    // Copy Details Button
                    FilledTonalButton(
                        onClick = onCopy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.cell_info_copy_details),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CellMetaChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun CellDetailGroupCard(
    title: String,
    rows: List<Pair<String, String>>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 2.dp),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = k,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = v,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun signalQualityColor(quality: SignalQuality): Color = when (quality) {
    SignalQuality.EXCELLENT -> Color(0xFF4CAF7D)
    SignalQuality.GOOD -> Color(0xFF66BB6A)
    SignalQuality.FAIR -> Color(0xFFE5A93B)
    SignalQuality.POOR -> Color(0xFFE57348)
    SignalQuality.WEAK -> MaterialTheme.colorScheme.error
}

private fun copyCellDetails(context: Context, cell: CellTowerInfo) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Cell Info", cell.formatCopyText()))
    Toast.makeText(
        context,
        context.getString(R.string.toast_copied_value, "Cell details"),
        Toast.LENGTH_SHORT,
    ).show()
}
