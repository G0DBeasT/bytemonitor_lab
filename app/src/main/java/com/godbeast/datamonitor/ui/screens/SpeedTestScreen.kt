package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.viewmodels.SpeedTestViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Composable
fun SpeedTestScreen(
    viewModel: SpeedTestViewModel,
    modifier: Modifier = Modifier,
    scrollToTopEvents: Flow<Unit> = emptyFlow(),
    isPageActive: Boolean = true,
) {
    val uiState = viewModel.uiState.collectAsStateWithLifecycle()
    val hasStarted by remember(uiState) { derivedStateOf { uiState.value.hasStartedSession } }

    var showHistory by rememberSaveable { mutableStateOf(false) }
    if (showHistory && isPageActive) {
        val runs by viewModel.recentRuns.collectAsStateWithLifecycle(initialValue = null)
        SpeedTestHistorySheet(runs, onDelete = viewModel::deleteRun) { showHistory = false }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.title_speed_test),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { showHistory = true }, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.History,
                    contentDescription = stringResource(R.string.speed_history_title),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        AnimatedContent(
            targetState = hasStarted,
            transitionSpec = {
                (fadeIn(tween(320, easing = FastOutSlowInEasing)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(320, easing = FastOutSlowInEasing)))
                    .togetherWith(
                        fadeOut(tween(220)) +
                            scaleOut(targetScale = 0.94f, animationSpec = tween(220))
                    )
            },
            label = "SpeedTestModeTransition",
            modifier = Modifier.weight(1f),
        ) { started ->
            if (!started) {
                SpeedTestReadyView(onStartTest = viewModel::startTest, isPageActive = isPageActive)
            } else {
                SpeedTestActiveView(
                    uiState = uiState.value,
                    onSelectTab = viewModel::selectChartTab,
                    onStartTest = viewModel::startTest,
                    onStopTest = viewModel::stopTest,
                    scrollToTopEvents = scrollToTopEvents,
                )
            }
        }
    }
}
