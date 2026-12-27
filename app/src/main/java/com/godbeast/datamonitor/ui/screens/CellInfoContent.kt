package com.godbeast.datamonitor.ui.screens

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.network.CellFilterTab
import com.godbeast.datamonitor.data.network.CellSnapshot
import com.godbeast.datamonitor.data.network.CellTowerInfo
import com.godbeast.datamonitor.ui.components.PillSpring
import com.godbeast.datamonitor.ui.components.SlidingPillSegmentedBar
import com.godbeast.datamonitor.utils.PermissionHelper
import kotlinx.coroutines.launch

@Composable
internal fun CellInfoContent(
    snapshot: CellSnapshot,
    isLive: Boolean,
    modifier: Modifier = Modifier,
) {
    val pager = rememberPagerState { CellFilterTab.entries.size }
    val fling = PagerDefaults.flingBehavior(
        state = pager,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapAnimationSpec = PillSpring,
    )
    val expandedIds = remember { mutableStateMapOf<String, Boolean>() }
    val (serving, neighbours) = remember(snapshot.cells) { snapshot.cells.partition { it.isServing } }

    Column(modifier) {
        // Page position belongs to the bar and list only. Keep the live signal in one composition.
        CellFilterBar(pager)
        if (!snapshot.isLocationEnabled || snapshot.primaryServing != null) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .layout { measurable, constraints ->
                        // Leave a usable list in landscape. Only an oversized summary scrolls
                        // within its own fixed region, independently of the pages below it.
                        val reserve = minOf(128.dp.roundToPx(), constraints.maxHeight / 2)
                        val child = measurable.measure(constraints.copy(maxHeight = constraints.maxHeight - reserve))
                        layout(child.width, child.height) { child.place(0, 0) }
                    }
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!snapshot.isLocationEnabled) LocationOffBanner()
                snapshot.primaryServing?.let { primary ->
                    CellHeroSummaryCard(
                        primary = primary,
                        visibleCount = snapshot.totalCount,
                        servingCount = snapshot.servingCount,
                        isLive = isLive,
                    )
                }
            }
        }
        HorizontalPager(
            state = pager,
            flingBehavior = fling,
            beyondViewportPageCount = 1,
            pageSpacing = 0.dp,
            modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
        ) { page ->
            val filter = CellFilterTab.entries[page]
            val showServing = filter != CellFilterTab.NEIGHBOURS && serving.isNotEmpty()
            val showNeighbours = filter != CellFilterTab.SERVING && neighbours.isNotEmpty()
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (snapshot.cells.isEmpty() || (filter == CellFilterTab.SERVING && serving.isEmpty())) {
                    item(key = "empty_cells", contentType = "empty_cells") {
                        EmptyCells(if (snapshot.cells.isEmpty()) CellFilterTab.ALL else filter)
                    }
                }
                if (showServing) {
                    towerSection("serving", R.string.cell_info_section_serving, serving, expandedIds)
                }
                if (showNeighbours) {
                    towerSection("neighbour", R.string.cell_info_section_neighbours, neighbours, expandedIds)
                }
            }
        }
    }
}

@Composable
private fun CellFilterBar(pager: PagerState) {
    val scope = rememberCoroutineScope()
    val impact = remember(pager) { Animatable(0f) }

    // The pager clamps at the first/last page. Carry only the remaining velocity into
    // the thumb so the list itself never moves past the edge or reveals another page.
    LaunchedEffect(pager) {
        var previous = pager.currentPage + pager.currentPageOffsetFraction
        var lastTime = SystemClock.uptimeMillis()
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collect { page ->
            val now = SystemClock.uptimeMillis()
            if (page != previous) {
                if (impact.isRunning) impact.snapTo(0f)
                if (page == 0f || page == pager.pageCount - 1f) {
                    val velocity = (page - previous) * 1000f / (now - lastTime).coerceAtLeast(1)
                    launch { impact.animateTo(0f, PillSpring, initialVelocity = velocity.coerceIn(-8f, 8f)) }
                }
                previous = page
            }
            lastTime = now
        }
    }

    SlidingPillSegmentedBar(
        modifier = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp),
        options = listOf(
            stringResource(R.string.filter_all),
            stringResource(R.string.cell_info_tab_serving),
            stringResource(R.string.cell_info_tab_neighbours),
        ),
        position = { pager.currentPage + pager.currentPageOffsetFraction + impact.value },
        onSelect = { index ->
            scope.launch { pager.animateScrollToPage(index, animationSpec = PillSpring) }
        },
    )
}

private fun LazyListScope.towerSection(
    key: String,
    title: Int,
    towers: List<CellTowerInfo>,
    expandedIds: MutableMap<String, Boolean>,
) {
    item(key = "header_$key", contentType = "section_header") {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
        )
    }
    items(items = towers, key = { "${key}_${it.id}" }, contentType = { "tower" }) { cell ->
        val context = LocalContext.current
        ExpandableCellCard(
            cell = cell,
            expanded = expandedIds[cell.id] == true,
            onToggle = remember(cell.id, expandedIds) {
                { expandedIds[cell.id] = expandedIds[cell.id] != true }
            },
            onCopy = remember(context, cell) { { copyCellDetails(context, cell) } },
        )
    }
}

@Composable
private fun LocationOffBanner() {
    val context = LocalContext.current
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
                    PermissionHelper.openLocationSettings(context)
                },
            ) {
                Text(stringResource(R.string.cell_info_enable))
            }
        }
    }
}

@Composable
private fun EmptyCells(filter: CellFilterTab) {
    val title = if (filter == CellFilterTab.ALL) {
        R.string.cell_info_empty_title
    } else {
        R.string.cell_info_empty_serving
    }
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
                text = stringResource(title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (filter == CellFilterTab.ALL) {
                Text(
                    text = stringResource(R.string.cell_info_empty_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
