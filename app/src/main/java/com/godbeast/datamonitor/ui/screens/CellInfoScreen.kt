package com.godbeast.datamonitor.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.network.CellFilterTab
import com.godbeast.datamonitor.data.network.CellInfoReader
import com.godbeast.datamonitor.data.network.CellSnapshot
import com.godbeast.datamonitor.ui.components.SlidingPillSegmentedBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CellInfoScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshRequest by remember { mutableIntStateOf(0) }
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
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                    hasPermissions = CellInfoReader.hasRequiredPermissions(context)
                }
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(context, hasPermissions, isLive, isResumed, refreshRequest) {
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

    val (servingCells, neighbourCells) = remember(snapshot.cells) {
        snapshot.cells.partition { it.isServing }
    }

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
                            refreshRequest++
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
                item(key = "filter_tabs", contentType = "filter_tabs") {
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
                    item(key = "location_off_banner", contentType = "location_off_banner") {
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
                    item(key = "hero_card", contentType = "hero_card") {
                        CellHeroSummaryCard(
                            primary = primary,
                            visibleCount = snapshot.totalCount,
                            servingCount = snapshot.servingCount,
                            isLive = isLive && isResumed,
                        )
                    }
                }

                if (snapshot.cells.isEmpty()) {
                    item(key = "empty_cells", contentType = "empty_cells") {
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
                    item(key = "header_serving", contentType = "header_serving") {
                        Text(
                            text = stringResource(R.string.cell_info_section_serving),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                    }
                    items(items = servingCells, key = { "serving_${it.id}" }, contentType = { "tower" }) { cell ->
                        ExpandableCellCard(
                            cell = cell,
                            expanded = expandedIds[cell.id] == true,
                            onToggle = remember(cell.id) {
                                { expandedIds[cell.id] = !(expandedIds[cell.id] ?: false) }
                            },
                            onCopy = remember(context, cell) { { copyCellDetails(context, cell) } },
                        )
                    }
                }

                // Neighbouring Cells Section
                if (selectedTab != CellFilterTab.SERVING && neighbourCells.isNotEmpty()) {
                    item(key = "header_neighbours", contentType = "header_neighbours") {
                        Text(
                            text = stringResource(R.string.cell_info_section_neighbours),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                    }
                    items(items = neighbourCells, key = { "neighbour_${it.id}" }, contentType = { "tower" }) { cell ->
                        ExpandableCellCard(
                            cell = cell,
                            expanded = expandedIds[cell.id] == true,
                            onToggle = remember(cell.id) {
                                { expandedIds[cell.id] = !(expandedIds[cell.id] ?: false) }
                            },
                            onCopy = remember(context, cell) { { copyCellDetails(context, cell) } },
                        )
                    }
                }

                item(key = "bottom_spacer", contentType = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}
