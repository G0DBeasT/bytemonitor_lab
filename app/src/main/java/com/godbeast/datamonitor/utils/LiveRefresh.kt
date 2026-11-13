// Lifecycle-aware live refresh driver. While the owning screen is at least
// STARTED (i.e. visible), it invokes [onTick] every [intervalSeconds] seconds so
// the UI can pull fresh usage counters — the same approach GlassWire uses, but
// tuned for low resource use. The loop is cancelled automatically when the screen
// stops (app backgrounded or navigated away), so it costs nothing in the
// background. intervalSeconds <= 0 or enabled = false disables it entirely.
package com.godbeast.datamonitor.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Hardcoded live refresh interval in seconds while the app screen is visible (foreground).
 * - Change this constant if you wish to adjust the live refresh rate in the future (e.g. 2s, 3s, 5s).
 * - Suspends automatically via repeatOnLifecycle(STARTED) when backgrounded (costs 0% CPU, 0 battery).
 */
const val LIVE_REFRESH_INTERVAL_SECONDS = 3

@Composable
fun LiveRefreshEffect(
    intervalSeconds: Int = LIVE_REFRESH_INTERVAL_SECONDS,
    enabled: Boolean = true,
    onTick: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnTick by rememberUpdatedState(onTick)

    LaunchedEffect(lifecycleOwner, intervalSeconds, enabled) {
        if (!enabled || intervalSeconds <= 0) return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Wait one interval first so we don't double-refresh right after the
            // screen's own initial load, then tick on a steady cadence. The whole
            // block is cancelled on ON_STOP and restarted on ON_START.
            while (isActive) {
                delay(intervalSeconds * 1000L)
                currentOnTick()
            }
        }
    }
}
