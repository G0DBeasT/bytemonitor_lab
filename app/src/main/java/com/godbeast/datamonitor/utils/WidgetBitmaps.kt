// Bitmap renderers for the home-screen widgets. The widgets draw their charts
// into a Bitmap so the RemoteViews layout stays trivial and identical on every
// launcher, and re-render crisply at any size on resize.
package com.godbeast.datamonitor.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PathEffect
import android.graphics.DashPathEffect
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

object WidgetBitmaps {

    // Dark-widget palette matching the app's dark design system.
    private const val BAR_TRACK = 0x1AFFFFFF
    private const val BAR_IDLE = 0xFF4C8DF5.toInt()
    private const val BAR_ACTIVE = 0xFF79B0FF.toInt()
    private const val EMPTY_CELL = 0xFF1C2432.toInt()
    private val HEATMAP_LEVELS = intArrayOf(
        EMPTY_CELL,
        0xFF0E3A6B.toInt(),
        0xFF165BA8.toInt(),
        0xFF2A82DE.toInt(),
        0xFF70B8FF.toInt(),
    )

    /**
     * Quantile- and ratio-based heatmap levels:
     * Activity scales from subtle blue (level 1) to radiant cyan-blue (level 4).
     * Future/zero days render as clean empty tiles (level 0).
     */
    fun heatmapLevels(values: LongArray, elapsedCount: Int): IntArray {
        val sample = values.take(elapsedCount).filter { it > 0L }.sorted()
        if (sample.isEmpty()) return IntArray(values.size) { 0 }
        val maxVal = sample.last()
        fun at(p: Double): Long = sample[min(sample.size - 1, (p * (sample.size - 1)).toInt())]
        val q1 = at(0.25)
        val q2 = at(0.50)
        val q3 = at(0.75)
        return IntArray(values.size) { i ->
            if (i >= elapsedCount || values[i] <= 0L) {
                0
            } else {
                val v = values[i]
                if (sample.size >= 4 && q1 < q2 && q2 < q3) {
                    when {
                        v <= q1 -> 1
                        v <= q2 -> 2
                        v <= q3 -> 3
                        else -> 4
                    }
                } else {
                    val ratio = v.toDouble() / maxVal.toDouble().coerceAtLeast(1.0)
                    when {
                        ratio <= 0.25 -> 1
                        ratio <= 0.50 -> 2
                        ratio <= 0.75 -> 3
                        else -> 4
                    }
                }
            }
        }
    }

    /** Hour-by-hour bar chart for the daily widget: 24 rounded pill bars on pill
     * background tracks, dashed baseline, and hour axis labels (1, 5, 9, 13, 17, 21). */
    fun hourlyBars(values: LongArray, currentHour: Int, widthPx: Int, heightPx: Int): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        val axisH = max(14f, h * 0.17f)
        val plotH = h - axisH
        val maxValue = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val count = values.size
        val cellW = w / count
        val barW = cellW * 0.58f
        val radius = barW / 2f
        val minBar = plotH * 0.07f

        // Dotted baseline
        val baseline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x4DFFFFFF
            strokeWidth = max(1.5f, h * 0.008f)
            pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
            style = Paint.Style.STROKE
        }
        val baseY = plotH - baseline.strokeWidth
        canvas.drawLine(0f, baseY, w, baseY, baseline)

        // Pill background tracks (matching in-app bar chart structure)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BAR_TRACK
            style = Paint.Style.FILL
        }
        for (i in 0 until count) {
            val left = i * cellW + (cellW - barW) / 2f
            canvas.drawRoundRect(left, 0f, left + barW, baseY, radius, radius, trackPaint)
        }

        // Active bars filled from baseline upwards
        val bar = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in values.indices) {
            val v = values[i]
            if (v <= 0L) continue
            val barH = max(minBar, baseY * (v.toFloat() / maxValue))
            val left = i * cellW + (cellW - barW) / 2f
            val top = baseY - barH
            bar.color = if (i == currentHour) BAR_ACTIVE else BAR_IDLE
            canvas.drawRoundRect(left, top, left + barW, baseY, radius, radius, bar)
        }

        // Sparse hour axis: 1, 5, 9, 13, 17, 21
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x8CFFFFFF.toInt()
            textSize = axisH * 0.55f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        for (i in values.indices) {
            if (i % 4 != 0) continue
            canvas.drawText((i + 1).toString(), i * cellW + cellW / 2f, plotH + axisH * 0.78f, label)
        }
        return bitmap
    }

    /** GitHub/LeetCode-style activity heatmap for the monthly widget:
     * rounded square tiles arranged in 7 rows with color density/intensity
     * scaling as data consumption increases. */
    fun monthHeatmap(values: LongArray, daysInMonth: Int, elapsedDay: Int, widthPx: Int, heightPx: Int): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        val rows = 7
        val cols = (daysInMonth + rows - 1) / rows
        val gap = max(2.5f, min(w, h) * 0.035f)
        val cell = min(
            (w - gap * (cols + 1)) / cols,
            (h - gap * (rows + 1)) / rows
        )
        if (cell <= 0f) return bitmap

        val gridW = cols * cell + (cols - 1) * gap
        val gridH = rows * cell + (rows - 1) * gap
        val originX = (w - gridW) / 2f
        val originY = (h - gridH) / 2f
        val radius = cell * 0.22f

        val levels = heatmapLevels(values, elapsedDay)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (col in 0 until cols) {
            for (row in 0 until rows) {
                val index = col * rows + row
                val level = if (index < daysInMonth) levels[index] else 0
                paint.color = HEATMAP_LEVELS[level]
                val left = originX + col * (cell + gap)
                val top = originY + row * (cell + gap)
                canvas.drawRoundRect(left, top, left + cell, top + cell, radius, radius, paint)
            }
        }
        return bitmap
    }
}
