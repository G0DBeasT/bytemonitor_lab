package com.godbeast.datamonitor.receiver

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

/**
 * Draws the inside of the two home-screen widgets.
 *
 * Widgets are laid out by the launcher with RemoteViews, which cannot express a data
 * graph, so both of them render into a bitmap that the layout shows in an ImageView.
 * That also means they re-format for whatever size the launcher hands us: everything
 * below is computed from the pixel size we are given, never from a fixed layout.
 *
 * The palette is a blue ramp only - never green - and it flips with the system theme,
 * because a widget has no Compose theme to inherit.
 */
internal object WidgetRender {

    /** True in dark mode, so the widgets can follow the system theme on their own. */
    fun isNight(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /** Dim shade for an empty slot. */
    fun trackColor(night: Boolean): Int =
        if (night) 0x1FFFFFFF else 0x14000000

    /** Text colours, so the labels stay readable in both themes. */
    fun labelColor(night: Boolean): Int = if (night) 0xB3FFFFFF.toInt() else 0x99000000.toInt()
    fun valueColor(night: Boolean): Int = if (night) 0xFFFFFFFF.toInt() else 0xFF101828.toInt()

    /**
     * Blue ramp: pale for a light day, deep blue for a heavy one. The low end is not
     * transparent - an empty day still has to read as a cell, not a hole.
     */
    private fun ramp(fraction: Float, night: Boolean): Int {
        val f = fraction.coerceIn(0f, 1f)
        return if (night) blend(0xFF1B2C4A.toInt(), 0xFF6FA8FF.toInt(), f)
        else blend(0xFFD7E5FF.toInt(), 0xFF1D4ED8.toInt(), f)
    }

    private fun blend(from: Int, to: Int, t: Float): Int {
        val r = (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt()
        val g = (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt()
        val b = (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt()
        return Color.argb(255, r, g, b)
    }

    /**
     * Proportional shade for one value, used by the month grid.
     *
     * Normalised against the busiest day *in the month*, then given a gentle curve so
     * a light day is still visibly lighter than a heavy one instead of everything
     * saturating at the top, and a floor so any usage at all is visible.
     */
    fun intensity(value: Long, max: Long): Float {
        if (value <= 0L || max <= 0L) return 0f
        val ratio = (value.toDouble() / max.toDouble()).coerceIn(0.0, 1.0)
        return (0.22 + 0.78 * Math.pow(ratio, 0.6)).toFloat()
    }

    /** The whole width is used; bars are as wide as the slot allows, up to a cap. */
    fun dayGraph(values: List<Long>, widthPx: Int, heightPx: Int, night: Boolean): Bitmap {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val count = values.size.coerceAtLeast(1)
        val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
        val slot = w.toFloat() / count
        val barWidth = (slot * 0.58f).coerceAtLeast(2f)
        val radius = barWidth / 2f
        val track = trackColor(night)

        values.forEachIndexed { index, value ->
            val left = index * slot + (slot - barWidth) / 2f
            val rect = RectF(left, 0f, left + barWidth, h.toFloat())

            // Faint track so the graph keeps its shape even on an empty day.
            paint.color = track
            canvas.drawRoundRect(rect, radius, radius, paint)

            if (value > 0L) {
                val ratio = Math.pow((value.toDouble() / max).coerceIn(0.0, 1.0), 0.7)
                val visual = Math.max(0.045, ratio).toFloat()
                val barHeight = (visual * h).coerceAtLeast(barWidth)
                paint.color = ramp(visual, night)
                canvas.drawRoundRect(
                    RectF(left, h - barHeight, left + barWidth, h.toFloat()),
                    radius, radius, paint
                )
            }
        }
        return bitmap
    }

    /**
     * Month grid: one square per day of the month, shaded by that day's usage.
     *
     * The cell count is the length of the month, never a rounded rectangle of blocks,
     * and the grid picks the column count that keeps the squares square for the size
     * the launcher gave us.
     */
    fun monthHeatmap(
        values: List<Long>,
        daysInMonth: Int,
        widthPx: Int,
        heightPx: Int,
        night: Boolean
    ): Bitmap {
        val w = widthPx.coerceAtLeast(1)
        val h = heightPx.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val cells = daysInMonth.coerceAtLeast(1)
        val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)

        // Pick the column count whose squares come out closest to square, so the grid
        // fills a wide widget with weeks and a tall one with a denser block.
        var bestColumns = 7
        var bestScore = Float.MAX_VALUE
        for (columns in 5..10) {
            val rows = Math.ceil(cells.toDouble() / columns).toInt()
            val cell = Math.min(w.toFloat() / columns, h.toFloat() / rows)
            val usedW = cell * columns
            val usedH = cell * rows
            // Prefer square cells that also cover the widget.
            val score = Math.abs(usedW - w) / w + Math.abs(usedH - h) / h
            if (score < bestScore) {
                bestScore = score
                bestColumns = columns
            }
        }

        val columns = bestColumns
        val rows = Math.ceil(cells.toDouble() / columns).toInt()
        val gap = (Math.min(w.toFloat() / columns, h.toFloat() / rows) * 0.16f).coerceAtLeast(1.5f)
        val cell = Math.min(w.toFloat() / columns, h.toFloat() / rows) - gap
        val usedW = (cell + gap) * columns - gap
        val usedH = (cell + gap) * rows - gap
        val originX = (w - usedW) / 2f
        val originY = (h - usedH) / 2f
        val radius = cell * 0.22f

        for (day in 1..cells) {
            val index = day - 1
            val row = index / columns
            val column = index % columns
            val left = originX + column * (cell + gap)
            val top = originY + row * (cell + gap)
            val rect = RectF(left, top, left + cell, top + cell)

            val value = values.getOrNull(index) ?: 0L
            paint.color = if (value > 0L) ramp(intensity(value, max), night) else trackColor(night)
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        return bitmap
    }
}
