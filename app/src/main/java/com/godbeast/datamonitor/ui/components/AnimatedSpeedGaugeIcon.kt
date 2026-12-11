package com.godbeast.datamonitor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.abs

enum class SpeedNeedleMode {
    /** Idle (-54°) on Home & Settings; revs smoothly up to +46° as you enter Speed from either side. */
    REV_ON_SPEED,

    /** Sweeps continuously 1:1 across pages: -56° (Home) → 0° (Speed) → +56° (Settings). */
    CONTINUOUS_SWEEP,
}

@Composable
fun AnimatedSpeedGaugeIcon(
    /** Lambda returning continuous pager progress: pagerState.currentPage + pagerState.currentPageOffsetFraction */
    pageProgress: () -> Float,
    color: Color,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
    speedPageIndex: Float = 1f,
    mode: SpeedNeedleMode = SpeedNeedleMode.REV_ON_SPEED,
) {
    // Reused Path instances — zero per-frame allocations during swipes
    val shellPath = remember { Path() }
    val needlePath = remember { Path() }

    Canvas(modifier = modifier.size(iconSize)) {
        val scale = size.minDimension / 24f
        val progress = pageProgress().coerceIn(0f, 2f)

        // Peaks at 1f on the Speed tab, drops smoothly to 0f on Home (0f) and Settings (2f)
        val speedFocus = (1f - abs(progress - speedPageIndex)).coerceIn(0f, 1f)
        val easedFocus = speedFocus * speedFocus * (3f - 2f * speedFocus) // smoothstep

        val needleAngle = when (mode) {
            SpeedNeedleMode.REV_ON_SPEED -> lerp(-54f, 46f, easedFocus)
            SpeedNeedleMode.CONTINUOUS_SWEEP -> lerp(-56f, 56f, progress / 2f)
        }

        // Subtle stroke thickening when Speed is selected
        val shellStrokeWidth = lerp(1.95f, 2.25f, speedFocus) * scale

        // 1. Outer speedometer shell with a moving rounded-cap cutout centered on the needle tip
        val cx = 12f * scale
        val cy = 13.4f * scale
        val r = 8.3f * scale
        val arcRect = Rect(cx - r, cy - r, cx + r, cy + r)

        val arcLeftDeg = 143.13f   // bottom-left chord corner on circle
        val arcRightDeg = 396.87f  // bottom-right chord corner (36.87° + 360°)
        val gapHalfDeg = 25f       // cutout half-angle around needle tip

        // 270° = 12 o'clock in Compose Canvas angle coordinates
        val theta = 270f + needleAngle
        val gapLeft = (theta - gapHalfDeg).coerceIn(arcLeftDeg + 3f, arcRightDeg - 10f)
        val gapRight = (theta + gapHalfDeg).coerceIn(arcLeftDeg + 10f, arcRightDeg - 3f)

        shellPath.reset()
        // Right side of moving cutout → clockwise down to bottom-right corner
        shellPath.arcTo(
            rect = arcRect,
            startAngleDegrees = gapRight,
            sweepAngleDegrees = arcRightDeg - gapRight,
            forceMoveTo = true,
        )
        // forceMoveTo = false draws the flat bottom chord to bottom-left,
        // then sweeps clockwise up to the left side of the moving cutout
        shellPath.arcTo(
            rect = arcRect,
            startAngleDegrees = arcLeftDeg,
            sweepAngleDegrees = gapLeft - arcLeftDeg,
            forceMoveTo = false,
        )

        drawPath(
            path = shellPath,
            color = color,
            style = Stroke(
                width = shellStrokeWidth,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )

        // 2. Solid tapered teardrop needle (thick rounded pivot → sharp tip slicing the cutout)
        val pivot = Offset(x = 12f * scale, y = 13.8f * scale)
        val rBase = 1.85f * scale
        val baseRect = Rect(
            left = pivot.x - rBase,
            top = pivot.y - rBase,
            right = pivot.x + rBase,
            bottom = pivot.y + rBase,
        )

        needlePath.reset()
        needlePath.moveTo(pivot.x, 4.7f * scale) // sharp tip at 12 o'clock before rotation
        needlePath.arcTo(
            rect = baseRect,
            startAngleDegrees = -11.73f,
            sweepAngleDegrees = 203.46f,
            forceMoveTo = false,
        )
        needlePath.close()

        rotate(degrees = needleAngle, pivot = pivot) {
            drawPath(
                path = needlePath,
                color = color,
            )
        }
    }
}
