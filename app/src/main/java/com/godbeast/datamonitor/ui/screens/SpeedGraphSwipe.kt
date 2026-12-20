package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import com.godbeast.datamonitor.ui.components.PillSpring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One source of motion for graph drags, tab clicks and automatic phase changes. */
internal class SpeedGraphSwipe(private val scope: CoroutineScope, initialTab: Int) {
    var position by mutableFloatStateOf(initialTab.toFloat())
        private set
    var widthPx = 1f
    private var target = initialTab
    private var animation: Job? = null
    private var dragging = false

    fun startDrag() {
        animation?.cancel()
        dragging = true
    }

    fun dragBy(pixels: Float) {
        val delta = -pixels / widthPx
        val next = position + delta
        // Resist only the portion beyond an edge. Reversing towards the plot is immediate.
        position = when {
            delta < 0f && next < 0f -> minOf(position, 0f) + maxOf(next, delta) * 0.25f
            delta > 0f && next > 1f -> maxOf(position, 1f) + minOf(next - 1f, delta) * 0.25f
            else -> next
        }.coerceIn(-0.18f, 1.18f)
    }

    fun release(pixelsPerSecond: Float): Int {
        dragging = false
        val velocity = (-pixelsPerSecond / widthPx).coerceIn(-8f, 8f)
        val tab = when {
            velocity > 1.2f -> 1
            velocity < -1.2f -> 0
            position >= 0.5f -> 1
            else -> 0
        }
        settle(tab, velocity)
        return tab
    }

    fun select(tab: Int) {
        // The ViewModel will also echo the selection made on release. Keep its fling velocity.
        if (!dragging && tab != target) settle(tab, 0f)
    }

    private fun settle(tab: Int, velocity: Float) {
        animation?.cancel()
        target = tab
        animation = scope.launch {
            animate(
                initialValue = position,
                targetValue = tab.toFloat(),
                initialVelocity = velocity,
                animationSpec = PillSpring,
            ) { value, _ -> position = value }
        }
    }
}

internal fun waveScale(position: Float, download: Boolean): Float {
    val local = if (download) position * 2f else position * 2f - 1f
    val eased = FastOutSlowInEasing.transform(local.coerceIn(0f, 1f))
    return if (download) 1f - eased else eased
}

internal fun waveAlpha(position: Float, download: Boolean): Float {
    val alpha = if (download) 1f - position * 2f * 1.15f else (position * 2f - 1.05f) / 0.95f
    return alpha.coerceIn(0f, 1f)
}
