package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.FloatingCapsuleNavigationBar

@Composable
internal fun MainNavigationRail(
    activeTabDestination: Destination,
    onTabSelected: (Destination) -> Unit,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Spacer(modifier = Modifier.weight(1f))
        var railHomeCenter by remember { mutableStateOf(Offset.Zero) }
        NavigationRailItem(
            modifier = Modifier.onGloballyPositioned { railHomeCenter = it.boundsInRoot().center },
            icon = {
                Icon(
                    imageVector = if (activeTabDestination == Destination.Home) Icons.Filled.Home else Icons.Outlined.Home,
                    contentDescription = stringResource(R.string.title_home)
                )
            },
            label = { Text(stringResource(R.string.title_home), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            selected = activeTabDestination == Destination.Home,
            onClick = { onTabSelected(Destination.Home) }
        )
        var railSpeedCenter by remember { mutableStateOf(Offset.Zero) }
        NavigationRailItem(
            modifier = Modifier.onGloballyPositioned { railSpeedCenter = it.boundsInRoot().center },
            icon = {
                Icon(
                    imageVector = if (activeTabDestination == Destination.SpeedTest) Icons.Filled.Speed else Icons.Outlined.Speed,
                    contentDescription = stringResource(R.string.nav_speed_test)
                )
            },
            label = { Text(stringResource(R.string.nav_speed_test), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            selected = activeTabDestination == Destination.SpeedTest,
            onClick = { onTabSelected(Destination.SpeedTest) }
        )
        var railSettingsCenter by remember { mutableStateOf(Offset.Zero) }
        NavigationRailItem(
            modifier = Modifier.onGloballyPositioned { railSettingsCenter = it.boundsInRoot().center },
            icon = {
                Icon(
                    imageVector = if (activeTabDestination == Destination.Settings) Icons.Filled.Settings else Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.title_settings)
                )
            },
            label = { Text(stringResource(R.string.title_settings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            selected = activeTabDestination == Destination.Settings,
            onClick = { onTabSelected(Destination.Settings) }
        )
        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun MainNavigationCapsule(
    pagerState: PagerState,
    activeTabDestination: Destination,
    onTabSelected: (Destination) -> Unit,
) {
    val currentFraction = (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 2f)
    FloatingCapsuleNavigationBar(
        activeDestination = activeTabDestination,
        onNavigate = { destination, _ -> onTabSelected(destination) },
        pagerOffsetFraction = currentFraction
    )
}
