package com.godbeast.datamonitor.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.godbeast.datamonitor.data.UserPreferencesRepository
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

data class WidgetThemeColors(
    val cardBackground: Int,
    val cardBorder: Int,
    val barTrack: Int,
    val barIdle: Int,
    val barActive: Int,
    val labelText: Int,
    val futureCell: Int,
    val heatmapLevels: IntArray,
    val chartDownload: Int,
    val chartUpload: Int,
    val ringTrack: Int,
    val innerCircleSurface: Int,
    val outerRim: Int,
    val primaryText: Int,
    val secondaryText: Int,
    val isDark: Boolean,
    val isAmoled: Boolean,
    val backgroundOpacity: Float = 1f,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as WidgetThemeColors

        if (cardBackground != other.cardBackground) return false
        if (cardBorder != other.cardBorder) return false
        if (barTrack != other.barTrack) return false
        if (barIdle != other.barIdle) return false
        if (barActive != other.barActive) return false
        if (labelText != other.labelText) return false
        if (futureCell != other.futureCell) return false
        if (!heatmapLevels.contentEquals(other.heatmapLevels)) return false
        if (chartDownload != other.chartDownload) return false
        if (chartUpload != other.chartUpload) return false
        if (ringTrack != other.ringTrack) return false
        if (innerCircleSurface != other.innerCircleSurface) return false
        if (outerRim != other.outerRim) return false
        if (primaryText != other.primaryText) return false
        if (secondaryText != other.secondaryText) return false
        if (isDark != other.isDark) return false
        if (isAmoled != other.isAmoled) return false
        if (backgroundOpacity != other.backgroundOpacity) return false

        return true
    }

    override fun hashCode(): Int {
        var result = cardBackground
        result = 31 * result + cardBorder
        result = 31 * result + barTrack
        result = 31 * result + barIdle
        result = 31 * result + barActive
        result = 31 * result + labelText
        result = 31 * result + futureCell
        result = 31 * result + heatmapLevels.contentHashCode()
        result = 31 * result + chartDownload
        result = 31 * result + chartUpload
        result = 31 * result + ringTrack
        result = 31 * result + innerCircleSurface
        result = 31 * result + outerRim
        result = 31 * result + primaryText
        result = 31 * result + secondaryText
        result = 31 * result + isDark.hashCode()
        result = 31 * result + isAmoled.hashCode()
        result = 31 * result + backgroundOpacity.hashCode()
        return result
    }
}

object WidgetThemeResolver {

    private fun scaleAlpha(argb: Int, factor: Float): Int {
        val baseAlpha = AndroidColor.alpha(argb)
        val scaled = (baseAlpha * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return ColorUtils.setAlphaComponent(argb, scaled)
    }

    suspend fun resolve(context: Context): WidgetThemeColors {
        val repo = UserPreferencesRepository(context)
        val themeMode = repo.themeMode.first()
        val appThemeKey = repo.appTheme.first()
        val useAmoled = repo.useAmoled.first()
        val opacityPercent = repo.widgetBackgroundOpacity.first().coerceIn(0, 100)

        val systemInDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val isDark = when {
            themeMode.equals(ThemeMode.DARK, ignoreCase = true) -> true
            themeMode.equals(ThemeMode.LIGHT, ignoreCase = true) -> false
            else -> systemInDark
        }

        val activeTheme = AppTheme.fromKey(appThemeKey)
        val useDynamic = activeTheme == AppTheme.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

        val colorScheme: ColorScheme = if (useDynamic) {
            val dynamicBase = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (isDark && useAmoled) dynamicBase.toAmoled() else dynamicBase
        } else {
            activeTheme.toColorScheme(isDark = isDark, isAmoled = isDark && useAmoled)
        }

        val extendedColors = activeTheme.toExtendedColors(isDark = isDark, isAmoled = isDark && useAmoled)

        return fromScheme(
            colorScheme = colorScheme,
            extendedColors = extendedColors,
            isDark = isDark,
            isAmoled = isDark && useAmoled,
            usePrimaryAccent = useDynamic,
            backgroundOpacity = opacityPercent / 100f,
        )
    }

    private fun Color.isAchromatic(): Boolean =
        abs(red - green) < 0.002f && abs(green - blue) < 0.002f

    fun fromScheme(
        colorScheme: ColorScheme,
        extendedColors: AppExtendedColors,
        isDark: Boolean,
        isAmoled: Boolean = isDark && colorScheme.surface == Color.Black,
        usePrimaryAccent: Boolean = false,
        backgroundOpacity: Float = 1f,
    ): WidgetThemeColors {
        val alphaFactor = backgroundOpacity.coerceIn(0f, 1f)
        val isMonochrome = colorScheme.primary.isAchromatic() &&
            colorScheme.background.isAchromatic() &&
            extendedColors.chartDownload.isAchromatic()

        val baseCardBg = if (isAmoled) {
            Color.Black.toArgb()
        } else {
            colorScheme.surfaceContainerLow.toArgb()
        }
        val cardBg = scaleAlpha(baseCardBg, alphaFactor)

        val baseCardBorder = if (isAmoled) {
            if (isMonochrome) 0xFF1F1F1F.toInt() else 0xFF1C2128.toInt()
        } else {
            colorScheme.outlineVariant.copy(alpha = if (isDark) 0.55f else 0.85f).toArgb()
        }
        val cardBorder = scaleAlpha(baseCardBorder, alphaFactor)

        val barTrack = colorScheme.onSurface.copy(alpha = if (isDark) 0.10f else 0.08f).toArgb()
        val labelText = colorScheme.onSurfaceVariant.copy(alpha = 0.78f).toArgb()
        val futureCell = colorScheme.onSurface.copy(alpha = if (isDark) 0.05f else 0.06f).toArgb()

        val primaryAccent = if (usePrimaryAccent) {
            colorScheme.primary.toArgb()
        } else {
            extendedColors.chartDownload.toArgb()
        }

        val activeAccent = if (usePrimaryAccent) {
            ColorUtils.blendARGB(
                colorScheme.primary.toArgb(),
                if (isDark) 0xFFFFFFFF.toInt() else colorScheme.tertiary.toArgb(),
                0.28f
            )
        } else {
            extendedColors.chartUpload.toArgb()
        }

        val opaqueEmptyCell = if (isAmoled) {
            if (isMonochrome) 0xFF1A1A1A.toInt() else 0xFF161B22.toInt()
        } else {
            colorScheme.surfaceContainerHighest.toArgb()
        }
        // Keep empty heatmap cells softly visible even at 0% card opacity
        val emptyCell = scaleAlpha(opaqueEmptyCell, 0.28f + 0.72f * alphaFactor)

        val maxLevelColor = if (isMonochrome && !isDark) {
            ColorUtils.blendARGB(primaryAccent, colorScheme.onSurface.toArgb(), 0.25f)
        } else {
            ColorUtils.blendARGB(primaryAccent, activeAccent, 0.35f)
        }

        val heatmapLevels = intArrayOf(
            emptyCell,
            ColorUtils.blendARGB(opaqueEmptyCell, primaryAccent, 0.30f),
            ColorUtils.blendARGB(opaqueEmptyCell, primaryAccent, 0.55f),
            ColorUtils.blendARGB(opaqueEmptyCell, primaryAccent, 0.82f),
            maxLevelColor,
        )

        val ringTrack = if (isAmoled) {
            ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), 36)
        } else {
            colorScheme.onSurface.copy(alpha = if (isDark) 0.14f else 0.10f).toArgb()
        }

        val baseInnerSurface = if (isAmoled) {
            if (isMonochrome) 0xFF0A0A0A.toInt() else 0xFF0A0C10.toInt()
        } else {
            colorScheme.surfaceContainer.toArgb()
        }
        val innerCircleSurface = scaleAlpha(baseInnerSurface, alphaFactor)

        val baseOuterRim = if (isAmoled) {
            if (isMonochrome) 0xFF242424.toInt() else 0xFF20262E.toInt()
        } else {
            colorScheme.outlineVariant.copy(alpha = if (isDark) 0.48f else 0.72f).toArgb()
        }
        val outerRim = scaleAlpha(baseOuterRim, alphaFactor)

        val barIdle = if (isMonochrome && !isDark) activeAccent else primaryAccent
        val barActive = if (isMonochrome && !isDark) primaryAccent else activeAccent

        return WidgetThemeColors(
            cardBackground = cardBg,
            cardBorder = cardBorder,
            barTrack = barTrack,
            barIdle = barIdle,
            barActive = barActive,
            labelText = labelText,
            futureCell = futureCell,
            heatmapLevels = heatmapLevels,
            chartDownload = extendedColors.chartDownload.toArgb(),
            chartUpload = extendedColors.chartUpload.toArgb(),
            ringTrack = ringTrack,
            innerCircleSurface = innerCircleSurface,
            outerRim = outerRim,
            primaryText = colorScheme.onSurface.toArgb(),
            secondaryText = colorScheme.onSurfaceVariant.toArgb(),
            isDark = isDark,
            isAmoled = isAmoled,
            backgroundOpacity = alphaFactor,
        )
    }
}
