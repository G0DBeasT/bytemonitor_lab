package com.godbeast.datamonitor.utils

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import java.util.Locale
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
        val aspect = if (heightPx > 0f) widthPx / heightPx else 2.3f
        val minRows = if (aspect > 5.5f) 2 else 3
        var bestRows = 4
        var bestCols = ceil(daysInMonth / 4.0).toInt()
        var bestCell = -1f

        for (candidateRows in minRows..7) {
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
        if (theme.backgroundOpacity <= 0.005f) return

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

    internal data class PlacedAxisLabel(
        val text: String,
        val left: Float,
        val right: Float,
    )

    internal data class HourlyLabelLayout(
        val textSize: Float,
        val labels: List<PlacedAxisLabel>,
    )

    internal fun layoutHourlyAxisLabels(
        innerLeft: Float,
        innerW: Float,
        padX: Float,
        cellW: Float,
        count: Int,
        axisH: Float,
        density: Float,
        measureText: (text: String, textSize: Float) -> Float,
    ): HourlyLabelLayout {
        val sortedLabels = HOURLY_AXIS_LABELS.entries
            .filter { it.key < count }
            .sortedBy { it.key }

        val minDrawX = innerLeft + padX
        val maxRightX = innerLeft + innerW - padX
        val minLabelGap = max(4f * density, innerW * 0.025f)

        var textSize = (axisH * 0.64f).coerceIn(7f * density, 10.5f * density)
        val minTextSize = 5.5f * density

        fun computeLabelPositions(size: Float): List<PlacedAxisLabel> =
            sortedLabels.mapIndexed { idx, (hour, text) ->
                val textW = measureText(text, size)
                val x = when (idx) {
                    0 -> minDrawX
                    sortedLabels.lastIndex -> (maxRightX - textW).coerceAtLeast(minDrawX)
                    else -> {
                        val cx = innerLeft + padX + hour * cellW + cellW / 2f
                        (cx - textW / 2f).coerceIn(minDrawX, (maxRightX - textW).coerceAtLeast(minDrawX))
                    }
                }
                PlacedAxisLabel(text = text, left = x, right = x + textW)
            }

        var placed = computeLabelPositions(textSize)
        var attempts = 0
        while (attempts < 10 && textSize > minTextSize) {
            val hasOverlap = placed.zipWithNext().any { (prev, curr) ->
                prev.right + minLabelGap > curr.left
            }
            if (!hasOverlap) break
            textSize = (textSize * 0.90f).coerceAtLeast(minTextSize)
            placed = computeLabelPositions(textSize)
            attempts++
        }

        return HourlyLabelLayout(textSize = textSize, labels = placed)
    }

    fun hourlyBars(
        values: LongArray,
        currentHour: Int,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
        drawCard: Boolean = true,
    ): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        if (drawCard) {
            drawThemedCard(canvas, w, h, density, theme)
        }

        val outerPad = if (drawCard) 8f * density else 0f
        val innerLeft = outerPad
        val innerTop = outerPad
        val innerW = (w - outerPad * 2f).coerceAtLeast(1f)
        val innerH = (h - outerPad * 2f).coerceAtLeast(1f)

        val axisH = (innerH * 0.18f).coerceIn(11f * density, 16f * density)
        val baseY = innerTop + (innerH - axisH).coerceAtLeast(10f)
        val plotTop = innerTop + 1f * density
        val plotH = (baseY - plotTop).coerceAtLeast(8f)

        val maxValue = values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val count = values.size.coerceAtLeast(1)

        // Minimal side inset so bars fill the card cleanly without wasted side gaps
        val padX = max(1f * density, innerW * 0.008f)
        val availableW = (innerW - padX * 2f).coerceAtLeast(1f)
        val cellW = availableW / count
        val barW = (cellW * 0.62f).coerceAtLeast(2f)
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

        // Sparse 24-hour labels with guaranteed zero-overlap auto-sizing
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.labelText
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val layout = layoutHourlyAxisLabels(
            innerLeft = innerLeft,
            innerW = innerW,
            padX = padX,
            cellW = cellW,
            count = count,
            axisH = axisH,
            density = density,
        ) { text, size ->
            labelPaint.textSize = size
            labelPaint.measureText(text)
        }
        labelPaint.textSize = layout.textSize

        val labelY = innerTop + innerH - (axisH * 0.16f)
        for (label in layout.labels) {
            canvas.drawText(label.text, label.left, labelY, labelPaint)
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
        drawCard: Boolean = true,
    ): Bitmap {
        val width = max(1, widthPx)
        val height = max(1, heightPx)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = width.toFloat()
        val h = height.toFloat()

        if (drawCard) {
            drawThemedCard(canvas, w, h, density, theme)
        }

        val outerPad = if (drawCard) 8f * density else 0f
        val innerW = (w - outerPad * 2f).coerceAtLeast(1f)
        val innerH = (h - outerPad * 2f).coerceAtLeast(1f)

        val gap = max(2.5f * density, min(innerW, innerH) * 0.045f)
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

    internal data class CircularArcSpec(
        val downloadStartDeg: Float,
        val downloadSweepDeg: Float,
        val uploadStartDeg: Float,
        val uploadSweepDeg: Float,
        val useRoundCaps: Boolean,
    )

    internal fun computeCircularArcSpec(
        downloadBytes: Long,
        uploadBytes: Long,
        ringRadius: Float,
        ringStroke: Float,
        desiredGapPx: Float,
    ): CircularArcSpec {
        val safeDl = max(0L, downloadBytes)
        val safeUl = max(0L, uploadBytes)
        val total = safeDl + safeUl
        if (total <= 0L) {
            return CircularArcSpec(0f, 0f, 0f, 0f, useRoundCaps = false)
        }

        val dlSweepFull = (safeDl.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f) * 360f
        val ulSweepFull = (360f - dlSweepFull).coerceIn(0f, 360f)

        return when {
            safeDl > 0L && safeUl == 0L -> CircularArcSpec(
                downloadStartDeg = -90f,
                downloadSweepDeg = -360f,
                uploadStartDeg = 0f,
                uploadSweepDeg = 0f,
                useRoundCaps = false,
            )
            safeUl > 0L && safeDl == 0L -> CircularArcSpec(
                downloadStartDeg = 0f,
                downloadSweepDeg = 0f,
                uploadStartDeg = -90f,
                uploadSweepDeg = 360f,
                useRoundCaps = false,
            )
            else -> {
                val capHalfDeg = Math.toDegrees((ringStroke / 2.0) / ringRadius.toDouble()).toFloat()
                val gapDeg = Math.toDegrees(desiredGapPx.toDouble() / ringRadius.toDouble()).toFloat()
                val halfSplitInset = capHalfDeg + (gapDeg / 2f)

                if (dlSweepFull > halfSplitInset * 2.4f && ulSweepFull > halfSplitInset * 2.4f) {
                    CircularArcSpec(
                        downloadStartDeg = -90f - halfSplitInset,
                        downloadSweepDeg = -(dlSweepFull - halfSplitInset * 2f),
                        uploadStartDeg = -90f + halfSplitInset,
                        uploadSweepDeg = +(ulSweepFull - halfSplitInset * 2f),
                        useRoundCaps = true,
                    )
                } else {
                    val seamHalf = 0.7f
                    val minVisibleSweep = 3.0f
                    val clampedUl = ulSweepFull.coerceIn(minVisibleSweep, 360f - minVisibleSweep)
                    val clampedDl = 360f - clampedUl
                    CircularArcSpec(
                        downloadStartDeg = -90f - seamHalf,
                        downloadSweepDeg = -(clampedDl - seamHalf * 2f).coerceAtLeast(1f),
                        uploadStartDeg = -90f + seamHalf,
                        uploadSweepDeg = +(clampedUl - seamHalf * 2f).coerceAtLeast(1f),
                        useRoundCaps = false,
                    )
                }
            }
        }
    }

    /**
     * Compact numeric formatter returning (value, unit) with zero English labels.
     * Examples: ("50.2", "GB"), ("248", "MB"), ("0", "B").
     */
    fun formatCompactParts(bytes: Long): Pair<String, String> {
        val safe = max(0L, bytes)
        val safeDouble = safe.toDouble()
        val locale = Locale.ENGLISH
        val kb = 1000.0
        val mb = kb * 1000.0
        val gb = mb * 1000.0
        val tb = gb * 1000.0

        fun fmt(value: Double): String = when {
            value >= 100.0 || value % 1.0 == 0.0 -> String.format(locale, "%.0f", value)
            value >= 10.0 -> String.format(locale, "%.1f", value)
            else -> String.format(locale, "%.2f", value)
        }

        return when {
            safeDouble / gb >= 999.5 -> fmt(safeDouble / tb) to "TB"
            safeDouble / mb >= 999.5 -> fmt(safeDouble / gb) to "GB"
            safeDouble / kb >= 999.5 -> fmt(safeDouble / mb) to "MB"
            safe >= kb -> fmt(safeDouble / kb) to "KB"
            else -> safe.toString() to "B"
        }
    }

    /**
     * Material 3 single-boundary circular usage widget renderer.
     *
     * Geometry:
     * - The sleek single ring sits flush at the outermost perimeter (NO black outer border/margin).
     * - Download starts at 12 o'clock (-90°) and sweeps ANTICLOCKWISE (negative sweep) in `theme.chartDownload`.
     * - Upload starts at 12 o'clock (-90°) and sweeps CLOCKWISE (positive sweep) in `theme.chartUpload`.
     *
     * Center layout (zero English words except units):
     * - Top (bigger font): Total usage (value + unit).
     * - Below (smaller font, side-by-side in one row): [↓ Download]   [↑ Upload]
     *   with clean spacing between them and dynamic auto-scaling for large values.
     */
    fun circularUsageDial(
        downloadBytes: Long,
        uploadBytes: Long,
        widthPx: Int,
        heightPx: Int,
        density: Float,
        theme: WidgetThemeColors,
    ): Bitmap {
        val sizePx = min(widthPx, heightPx).coerceIn(140, 640)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val s = sizePx.toFloat()
        val cx = s / 2f
        val cy = s / 2f

        // 1. Sleek outermost ring geometry — zero black margin outside the ring
        val aaInset = max(1f, 0.75f * density)
        val ringStroke = (s * 0.056f).coerceIn(5.5f, 16f * density)
        val ringRadius = (s / 2f) - aaInset - (ringStroke / 2f)
        val innerRadius = ringRadius - (ringStroke / 2f)
        val arcBounds = RectF(
            cx - ringRadius,
            cy - ringRadius,
            cx + ringRadius,
            cy + ringRadius,
        )

        // 2. Interior disc fills strictly up to the ring centerline (`ringRadius`),
        //    so ZERO background pixels ever bleed outside the outer edge of the ring.
        if (theme.backgroundOpacity > 0.005f) {
            val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = RadialGradient(
                    cx,
                    cy * 0.88f,
                    ringRadius * 1.05f,
                    theme.innerCircleSurface,
                    theme.cardBackground,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawCircle(cx, cy, ringRadius, discPaint)
        }

        // 3. Recessed M3 single-boundary ring track
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ringStroke
            color = theme.ringTrack
        }
        canvas.drawCircle(cx, cy, ringRadius, trackPaint)

        // 4. Dual-color single-boundary arcs starting at 12 o'clock (-90°)
        val safeDl = max(0L, downloadBytes)
        val safeUl = max(0L, uploadBytes)
        val total = safeDl + safeUl
        val arcSpec = computeCircularArcSpec(
            downloadBytes = safeDl,
            uploadBytes = safeUl,
            ringRadius = ringRadius,
            ringStroke = ringStroke,
            desiredGapPx = max(2.2f * density, s * 0.015f),
        )
        val cap = if (arcSpec.useRoundCaps) Paint.Cap.ROUND else Paint.Cap.BUTT

        if (arcSpec.downloadSweepDeg != 0f) {
            val dlPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = ringStroke
                color = theme.chartDownload
                strokeCap = cap
            }
            canvas.drawArc(arcBounds, arcSpec.downloadStartDeg, arcSpec.downloadSweepDeg, false, dlPaint)
        }
        if (arcSpec.uploadSweepDeg != 0f) {
            val ulPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = ringStroke
                color = theme.chartUpload
                strokeCap = cap
            }
            canvas.drawArc(arcBounds, arcSpec.uploadStartDeg, arcSpec.uploadSweepDeg, false, ulPaint)
        }

        // 5. Center Typography (NO English words except data units)
        val addLegibilityShadow = theme.backgroundOpacity < 0.35f
        val shadowColor = if (theme.isDark) 0xA6000000.toInt() else 0x55FFFFFF

        val (totalVal, totalUnit) = formatCompactParts(total)
        val (dlVal, dlUnit) = formatCompactParts(safeDl)
        val (ulVal, ulUnit) = formatCompactParts(safeUl)

        // 5a. Total Usage (bigger font, centered slightly above midline)
        val totalValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.primaryText
            typeface = Typeface.create(Typeface.DEFAULT, 800, false)
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.LEFT
            if (addLegibilityShadow) setShadowLayer(2.5f * density, 0f, 1f * density, shadowColor)
        }
        val totalUnitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = theme.secondaryText
            typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            textAlign = Paint.Align.LEFT
            if (addLegibilityShadow) setShadowLayer(2.0f * density, 0f, 1f * density, shadowColor)
        }

        val totalMaxWidth = innerRadius * 1.56f
        var totalValSize = s * 0.165f
        var totalUnitSize = s * 0.078f
        val unitSpace = s * 0.014f
        totalValPaint.textSize = totalValSize
        totalUnitPaint.textSize = totalUnitSize

        val rawTotalWidth = totalValPaint.measureText(totalVal) + unitSpace + totalUnitPaint.measureText(totalUnit)
        if (rawTotalWidth > totalMaxWidth && rawTotalWidth > 0f) {
            val scale = totalMaxWidth / rawTotalWidth
            totalValSize *= scale
            totalUnitSize *= scale
            totalValPaint.textSize = totalValSize
            totalUnitPaint.textSize = totalUnitSize
        }

        val finalTotalWidth = totalValPaint.measureText(totalVal) + unitSpace + totalUnitPaint.measureText(totalUnit)
        val totalStartX = cx - finalTotalWidth / 2f
        val totalBaselineY = cy - innerRadius * 0.04f

        canvas.drawText(totalVal, totalStartX, totalBaselineY, totalValPaint)
        canvas.drawText(
            totalUnit,
            totalStartX + totalValPaint.measureText(totalVal) + unitSpace,
            totalBaselineY,
            totalUnitPaint,
        )

        // 5b. Side-by-side Download (↓) and Upload (↑) row below Total Usage
        //     At y = cy + 0.34 * innerRadius, circle chord width = 1.88 * innerRadius.
        //     Using 1.62 * innerRadius leaves generous padding from the ring on both sides.
        val subRowBaselineY = cy + innerRadius * 0.34f
        val subRowMaxWidth = innerRadius * 1.62f

        val dlText = "$dlVal $dlUnit"
        val ulText = "$ulVal $ulUnit"

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(theme.primaryText, 238)
            typeface = Typeface.create(Typeface.DEFAULT, 700, false)
            fontFeatureSettings = "tnum"
            textAlign = Paint.Align.LEFT
            if (addLegibilityShadow) setShadowLayer(2.0f * density, 0f, 1f * density, shadowColor)
        }

        var subTextSize = s * 0.066f
        subPaint.textSize = subTextSize
        var arrowSize = subTextSize * 0.84f
        var iconGap = subTextSize * 0.22f
        var centerGap = max(8f * density, innerRadius * 0.14f)

        val rawDlW = arrowSize + iconGap + subPaint.measureText(dlText)
        val rawUlW = arrowSize + iconGap + subPaint.measureText(ulText)
        val rawCombinedW = rawDlW + centerGap + rawUlW

        if (rawCombinedW > subRowMaxWidth && rawCombinedW > 0f) {
            val scale = subRowMaxWidth / rawCombinedW
            subTextSize *= scale
            arrowSize *= scale
            iconGap *= scale
            centerGap = max(5f * density, centerGap * scale)
            subPaint.textSize = subTextSize
        }

        val finalDlW = arrowSize + iconGap + subPaint.measureText(dlText)
        val finalUlW = arrowSize + iconGap + subPaint.measureText(ulText)
        val finalCombinedW = finalDlW + centerGap + finalUlW

        val rowStartX = cx - finalCombinedW / 2f
        val fm = subPaint.fontMetrics
        val arrowCenterY = subRowBaselineY + (fm.ascent + fm.descent) / 2f

        // Left: Download (↓ + value)
        drawArrowIcon(
            canvas = canvas,
            centerX = rowStartX + arrowSize / 2f,
            centerY = arrowCenterY,
            arrowSize = arrowSize,
            color = theme.chartDownload,
            isDownload = true,
        )
        canvas.drawText(dlText, rowStartX + arrowSize + iconGap, subRowBaselineY, subPaint)

        // Right: Upload (↑ + value) after center gap
        val ulStartX = rowStartX + finalDlW + centerGap
        drawArrowIcon(
            canvas = canvas,
            centerX = ulStartX + arrowSize / 2f,
            centerY = arrowCenterY,
            arrowSize = arrowSize,
            color = theme.chartUpload,
            isDownload = false,
        )
        canvas.drawText(ulText, ulStartX + arrowSize + iconGap, subRowBaselineY, subPaint)

        return bitmap
    }

    private fun drawArrowIcon(
        canvas: Canvas,
        centerX: Float,
        centerY: Float,
        arrowSize: Float,
        color: Int,
        isDownload: Boolean,
    ) {
        val halfH = arrowSize * 0.44f
        val wing = arrowSize * 0.34f
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, arrowSize * 0.20f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path()
        if (isDownload) {
            path.moveTo(centerX, arrowCenterYOffset(centerY, -halfH))
            path.lineTo(centerX, arrowCenterYOffset(centerY, halfH))
            path.moveTo(centerX - wing, centerY + halfH - wing)
            path.lineTo(centerX, centerY + halfH)
            path.lineTo(centerX + wing, centerY + halfH - wing)
        } else {
            path.moveTo(centerX, arrowCenterYOffset(centerY, halfH))
            path.lineTo(centerX, arrowCenterYOffset(centerY, -halfH))
            path.moveTo(centerX - wing, centerY - halfH + wing)
            path.lineTo(centerX, centerY - halfH)
            path.lineTo(centerX + wing, centerY - halfH + wing)
        }
        canvas.drawPath(path, arrowPaint)
    }

    private fun arrowCenterYOffset(centerY: Float, delta: Float): Float = centerY + delta
}
