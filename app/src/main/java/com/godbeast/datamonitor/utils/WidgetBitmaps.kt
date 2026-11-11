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

    // Dark-widget palette (the launcher widgets keep the same dark gradient the
    // shipped layouts use; the in-app gallery renders theme-aware instead).
    private const val BAR_IDLE = 0xC8AFC6FF.toInt()
    private const val BAR_ACTIVE = 0xFFAFC6FF.toInt()
    private const val EMPTY_CELL = 0xFF161B22.toInt()
    private val HEATMAP_LEVELS = intArrayOf(
        EMPTY_CELL,
        0xFF0E3A6B.toInt(),
        0xFF155FA8.toInt(),
        0xFF2F8AE0.toInt(),
        0xFF6CB6FF.toInt(),
    )

    /**
     * Quantile-based heatmap levels, identical to the preview's heatmapLevels():
     * quartiles of the positive elapsed days; future/zero days render as empty.
     */
    fun heatmapLevels(values: LongArray, elapsedCount: Int): IntArray {
        val sample = values.take(elapsedCount).filter { it > 0L }.sorted()
        if (sample.isEmpty()) return IntArray(values.size) { 0 }
        fun at(p: Double): Long = sample[min(sample.size - 1, (p * (sample.size - 1)).toInt())]
        val q1 = at(0.25)
        val q2 = at(0.50)
        val q3 = at(0.75)
        return IntArray(values.size) { i ->
            if (i >= elapsedCount || values[i] <= 0L) {
                0
            } else {
                when {
                    values[i] <= q1 -> 1
                    values[i] <= q2 -> 2
                    values[i] <= q3 -> 3
                    else -> 4
                }
            }
        }
    }

    /** Hour-by-hour bar chart for the daily widget: 24 pill bars on a dashed
     * baseline with a sparse hour axis (1, 5, 9, 13, 17, 21). */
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
            color = 0x66FFFFFF
            strokeWidth = max(1.5f, h * 0.008f)
            pathEffect = DashPathEffect(floatArrayOf(6f, 6f), 0f)
            style = Paint.Style.STROKE
        }
        canvas.drawLine(0f, plotH - baseline.strokeWidth, w, plotH - baseline.strokeWidth, baseline)

        // Bars
        val bar = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in values.indices) {
            val v = values[i]
            if (v <= 0L) continue
            val barH = max(minBar, plotH * (v.toFloat() / maxValue))
            val left = i * cellW + (cellW - barW) / 2f
            val top = plotH - barH - baseline.strokeWidth
            bar.color = if (i == currentHour) BAR_ACTIVE else BAR_IDLE
            canvas.drawRoundRect(left, top, left + barW, plotH - baseline.strokeWidth, radius, radius, bar)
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

    /** GitHub-style heatmap for the monthly widget: one rounded square per day
     * of the month, column-major in 7 rows, blue intensity = usage quartiles. */
    fun monthHeatmap(values: LongArray, daysInMonth: Int, elapsedDay: Int, widthPx: Int, heightPx: Int): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        val rows = 7
        val cols = (daysInMonth + rows - 1) / rows
        val gap = max(2f, min(w, h) * 0.035f)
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
        for (day in 1..daysInMonth) {
            val index = day - 1
            val col = index / rows
            val row = index % rows
            paint.color = HEATMAP_LEVELS[levels[index]]
            val left = originX + col * (cell + gap)
            val top = originY + row * (cell + gap)
            canvas.drawRoundRect(left, top, left + cell, top + cell, radius, radius, paint)
        }
        return bitmap
    }
}
