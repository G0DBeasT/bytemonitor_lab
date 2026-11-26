package com.godbeast.datamonitor.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

object WidgetBitmaps {

    val HOURLY_AXIS_LABELS: Map<Int, String> = mapOf(
        0 to "00:00",
        6 to "06:00",
        12 to "12:00",
        18 to "18:00",
        23 to "23:00",
    )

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

    private fun drawThemedCard(canvas: Canvas, w: Float, h: Float, density: Float, theme: WidgetThemeColors) {
        val cornerRadius = 22f * density
        val strokeW = max(1f, 1f * density)
        val inset = strokeW / 2f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.cardBackground
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, cornerRadius, cornerRadius, bgPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.cardBorder
            style = Paint.Style.STROKE
            strokeWidth = strokeW
        }
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, cornerRadius, cornerRadius, borderPaint)
    }

    fun hourlyBars(
        values: LongArray,
        currentHour: Int,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        drawThemedCard(canvas, w, h, density, theme)

        val outerPad = 8f * density
        val innerLeft = outerPad
        val innerTop = outerPad
        val innerW = (w - outerPad * 2f).coerceAtLeast(1f)
        val innerH = (h - outerPad * 2f).coerceAtLeast(1f)

        val axisH = max(11f, min(22f, innerH * 0.20f))
        val baseY = innerTop + (innerH - axisH).coerceAtLeast(10f)
        val plotTop = innerTop + 2f
        val plotH = (baseY - plotTop).coerceAtLeast(8f)

        val maxValue = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val count = values.size.coerceAtLeast(1)

        val padX = max(4f, innerW * 0.025f)
        val availableW = innerW - padX * 2f
        val cellW = availableW / count
        val barW = (cellW * 0.60f).coerceAtLeast(2f)
        val radius = barW / 2f
        val minBarH = (radius * 1.5f).coerceAtLeast(3f)

        // Pill background tracks (no dotted baseline)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.barTrack
            style = Paint.Style.FILL
        }
        for (i in 0 until count) {
            val left = innerLeft + padX + i * cellW + (cellW - barW) / 2f
            canvas.drawRoundRect(left, plotTop, left + barW, baseY, radius, radius, trackPaint)
        }

        // Active bars filled from baseline upwards
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        for (i in values.indices) {
            val v = values[i]
            if (v <= 0L) continue
            val rawRatio = (v.toDouble() / maxValue.toDouble()).coerceIn(0.0, 1.0)
            val visualRatio = rawRatio.pow(0.7)
            val barH = max(minBarH, (plotH * visualRatio).toFloat()).coerceAtMost(plotH)
            val left = innerLeft + padX + i * cellW + (cellW - barW) / 2f
            val top = (baseY - barH).coerceAtLeast(plotTop)
            barPaint.color = if (i == currentHour) theme.barActive else theme.barIdle
            canvas.drawRoundRect(left, top, left + barW, baseY, radius, radius, barPaint)
        }

        // Sparse 24-hour labels matching the in-app Today graph: 00:00, 06:00, 12:00, 18:00, 23:00
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.labelText
            textSize = (axisH * 0.70f).coerceIn(9f, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val labelY = innerTop + innerH - (axisH * 0.18f)
        val edgePadding = 2f * density
        val minDrawX = innerLeft + edgePadding
        val maxRightX = innerLeft + innerW - edgePadding
        for ((hour, text) in HOURLY_AXIS_LABELS) {
            if (hour < count) {
                val textW = labelPaint.measureText(text)
                val cx = innerLeft + padX + hour * cellW + cellW / 2f
                val rawX = cx - textW / 2f
                val drawX = rawX.coerceIn(minDrawX, (maxRightX - textW).coerceAtLeast(minDrawX))
                canvas.drawText(text, drawX, labelY, labelPaint)
            }
        }
        return bitmap
    }

    fun monthHeatmap(
        values: LongArray,
        daysInMonth: Int,
        elapsedDay: Int,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        drawThemedCard(canvas, w, h, density, theme)

        val outerPad = 8f * density
        val innerW = (w - outerPad * 2f).coerceAtLeast(1f)
        val innerH = (h - outerPad * 2f).coerceAtLeast(1f)

        val gap = max(2.5f, min(innerW, innerH) * 0.045f)
        val (rows, cols) = optimalHeatmapGrid(daysInMonth, innerW, innerH, gap)
        val cell = min(
            (innerW - gap * (cols - 1)) / cols,
            (innerH - gap * (rows - 1)) / rows
        )
        if (cell <= 0f) return bitmap

        val gridW = cols * cell + (cols - 1) * gap
        val gridH = rows * cell + (rows - 1) * gap
        val originX = outerPad + (innerW - gridW) / 2f
        val originY = outerPad + (innerH - gridH) / 2f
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
            paint.color = if (level < 0) {
                theme.futureCell
            } else {
                theme.heatmapLevels[level.coerceIn(0, theme.heatmapLevels.lastIndex)]
            }
            canvas.drawRoundRect(left, top, left + cell, top + cell, radius, radius, paint)
        }
        return bitmap
    }
}
