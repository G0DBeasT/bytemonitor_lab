package com.godbeast.datamonitor.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object WidgetBitmaps {

    private const val BAR_TRACK = 0x1AFFFFFF
    private const val BAR_IDLE = 0xFF4C8DF5.toInt()
    private const val BAR_ACTIVE = 0xFF79B0FF.toInt()
    private const val EMPTY_CELL = 0xFF161B22.toInt()
    private const val FUTURE_CELL = 0x0AFFFFFF

    // Density-based heatmap levels: progressively more saturated and luminous as usage increases.
    private val HEATMAP_LEVELS = intArrayOf(
        EMPTY_CELL,           // Level 0: 0 usage on elapsed day (dark empty tile)
        0xFF0E3A6B.toInt(),   // Level 1: low usage (subtle deep blue)
        0xFF155FA8.toInt(),   // Level 2: medium usage (rich medium blue)
        0xFF2F8AE0.toInt(),   // Level 3: heavy usage (vibrant dense blue)
        0xFF6CB6FF.toInt(),   // Level 4: peak usage (luminous electric blue)
    )

    /**
     * Data-proportional heatmap levels:
     * Activity maps proportionally to data consumption (pow 0.6 perceptual scaling against monthly max),
     * so higher usage produces a clearly denser/richer color.
     * Zero-usage elapsed days render as level 0 (empty); future days render as -1 (faint track).
     */
    fun heatmapLevels(values: LongArray, elapsedCount: Int): IntArray {
        val safeElapsed = elapsedCount.coerceIn(0, values.size)
        val maxVal = values.take(safeElapsed).maxOrNull()?.coerceAtLeast(1L) ?: 1L

        return IntArray(values.size) { i ->
            when {
                i >= safeElapsed -> -1
                values[i] <= 0L -> 0
                else -> {
                    val ratio = (values[i].toDouble() / maxVal.toDouble()).coerceIn(0.0, 1.0)
                    val scaled = ratio.pow(0.6)
                    when {
                        scaled <= 0.30 -> 1
                        scaled <= 0.55 -> 2
                        scaled <= 0.80 -> 3
                        else -> 4
                    }
                }
            }
        }
    }

    /**
     * Picks the (rows, cols) grid that maximizes square cell size for [daysInMonth]
     * inside a container of [widthPx] x [heightPx].
     */
    fun optimalHeatmapGrid(daysInMonth: Int, widthPx: Float, heightPx: Float, gapPx: Float): Pair<Int, Int> {
        var bestRows = 4
        var bestCols = ceil(daysInMonth / 4.0).toInt()
        var bestCell = -1f

        for (candidateRows in 2..7) {
            val candidateCols = ceil(daysInMonth.toDouble() / candidateRows.toDouble()).toInt()
            val cellW = (widthPx - gapPx * (candidateCols - 1)) / candidateCols
            val cellH = (heightPx - gapPx * (candidateRows - 1)) / candidateRows
            val cellSize = min(cellW, cellH)
            if (cellSize > bestCell) {
                bestCell = cellSize
                bestRows = candidateRows
                bestCols = candidateCols
            }
        }
        return bestRows to bestCols
    }

    /**
     * Hour-by-hour bar chart for the daily widget:
     * Matches the app's WeekChart design with rounded pill tracks, pow(0.7) bar scaling,
     * dotted baseline, and sparse hour axis labels (12a, 4a, 8a, 12p, 4p, 8p).
     */
    fun hourlyBars(values: LongArray, currentHour: Int, widthPx: Int, heightPx: Int): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        val axisH = max(11f, min(22f, h * 0.18f))
        val baselineStroke = max(1f, h * 0.012f)
        val baseY = (h - axisH - baselineStroke).coerceAtLeast(10f)
        val plotH = (baseY - 4f).coerceAtLeast(8f)

        val maxValue = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val count = values.size.coerceAtLeast(1)

        val padX = max(4f, w * 0.025f)
        val availableW = w - padX * 2f
        val cellW = availableW / count
        val barW = (cellW * 0.60f).coerceAtLeast(2f)
        val radius = barW / 2f
        val minBarH = (radius * 1.5f).coerceAtLeast(3f)

        // Dotted baseline directly under the bars
        val baseline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33FFFFFF
            strokeWidth = baselineStroke
            pathEffect = DashPathEffect(floatArrayOf(3f, 4f), 0f)
            style = Paint.Style.STROKE
        }
        canvas.drawLine(padX, baseY, w - padX, baseY, baseline)

        // Pill background tracks
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BAR_TRACK
            style = Paint.Style.FILL
        }
        for (i in 0 until count) {
            val left = padX + i * cellW + (cellW - barW) / 2f
            canvas.drawRoundRect(left, 4f, left + barW, baseY, radius, radius, trackPaint)
        }

        // Active bars filled from baseline upwards with pow(0.7) scaling matching the in-app chart
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        for (i in values.indices) {
            val v = values[i]
            if (v <= 0L) continue
            val rawRatio = (v.toDouble() / maxValue.toDouble()).coerceIn(0.0, 1.0)
            val visualRatio = rawRatio.pow(0.7)
            val barH = max(minBarH, (plotH * visualRatio).toFloat()).coerceAtMost(plotH)
            val left = padX + i * cellW + (cellW - barW) / 2f
            val top = (baseY - barH).coerceAtLeast(4f)
            barPaint.color = if (i == currentHour) BAR_ACTIVE else BAR_IDLE
            canvas.drawRoundRect(left, top, left + barW, baseY, radius, radius, barPaint)
        }

        // Sparse hour labels matching the app: 12a, 4a, 8a, 12p, 4p, 8p
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x8CFFFFFF.toInt()
            textSize = (axisH * 0.70f).coerceIn(9f, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val labelY = h - (axisH * 0.22f)
        val hourLabels = mapOf(
            0 to "12a",
            4 to "4a",
            8 to "8a",
            12 to "12p",
            16 to "4p",
            20 to "8p"
        )
        for ((hour, text) in hourLabels) {
            if (hour < count) {
                val cx = padX + hour * cellW + cellW / 2f
                canvas.drawText(text, cx, labelY, labelPaint)
            }
        }
        return bitmap
    }

    /**
     * Responsive activity heatmap for the monthly widget:
     * Fills the widget cleanly with dynamic (rows, cols) grid and dense color intensity.
     */
    fun monthHeatmap(values: LongArray, daysInMonth: Int, elapsedDay: Int, widthPx: Int, heightPx: Int): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        val gap = max(2.5f, min(w, h) * 0.045f)
        val (rows, cols) = optimalHeatmapGrid(daysInMonth, w, h, gap)
        val cell = min(
            (w - gap * (cols - 1)) / cols,
            (h - gap * (rows - 1)) / rows
        )
        if (cell <= 0f) return bitmap

        val gridW = cols * cell + (cols - 1) * gap
        val gridH = rows * cell + (rows - 1) * gap
        val originX = (w - gridW) / 2f
        val originY = (h - gridH) / 2f
        val radius = cell * 0.24f

        val levels = heatmapLevels(values, elapsedDay)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        val totalSlots = rows * cols
        for (index in 0 until totalSlots) {
            val row = index / cols
            val col = index % cols
            val left = originX + col * (cell + gap)
            val top = originY + row * (cell + gap)

            val level = if (index < daysInMonth) levels.getOrElse(index) { 0 } else -1
            paint.color = if (level < 0) FUTURE_CELL else HEATMAP_LEVELS[level.coerceIn(0, HEATMAP_LEVELS.lastIndex)]
            canvas.drawRoundRect(left, top, left + cell, top + cell, radius, radius, paint)
        }
        return bitmap
    }
}
