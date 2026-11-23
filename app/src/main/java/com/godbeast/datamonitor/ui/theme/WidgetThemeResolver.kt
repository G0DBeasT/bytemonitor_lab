package com.godbeast.datamonitor.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import com.godbeast.datamonitor.data.UserPreferencesRepository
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
        return result
    }
}

object WidgetThemeResolver {

    suspend fun resolve(context: Context): WidgetThemeColors {
        val repo = UserPreferencesRepository(context)
        val themeMode = repo.themeMode.first()
        val lightPaletteKey = repo.lightThemePalette.first()
        val darkPaletteKey = repo.darkThemePalette.first()
        val useAmoled = repo.useAmoled.first()

        val systemInDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val isDark = when {
            themeMode.equals(ThemeMode.DARK, ignoreCase = true) -> true
            themeMode.equals(ThemeMode.LIGHT, ignoreCase = true) -> false
            else -> systemInDark
        }

        val isSystem = themeMode.equals(ThemeMode.SYSTEM, ignoreCase = true)
        val lightPalette = if (isSystem) {
            LightThemePalette.DEFAULT
        } else {
            LightThemePalette.fromKey(lightPaletteKey)
        }
        val darkPalette = if (isSystem) {
            DarkThemePalette.DEFAULT
        } else {
            DarkThemePalette.fromKey(darkPaletteKey)
        }
        val curatedScheme = if (isDark) darkPalette.toColorScheme() else lightPalette.toColorScheme()
        val isCustomCurated = curatedScheme != null

        var colorScheme: ColorScheme = when {
            curatedScheme != null -> curatedScheme
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            isDark -> DarkColorScheme
            else -> LightColorScheme
        }

        if (isDark && useAmoled) {
            colorScheme = colorScheme.toAmoled()
        }

        val extendedColors = if (isDark) {
            darkPalette.toExtendedColors()
        } else {
            lightPalette.toExtendedColors()
        }

        val usePrimaryAccent = !isCustomCurated

        return fromScheme(
            colorScheme = colorScheme,
            extendedColors = extendedColors,
            isDark = isDark,
            isAmoled = isDark && useAmoled,
            usePrimaryAccent = usePrimaryAccent,
        )
    }

    fun fromScheme(
        colorScheme: ColorScheme,
        extendedColors: AppExtendedColors,
        isDark: Boolean,
        isAmoled: Boolean = isDark && colorScheme.surface == Color.Black,
        usePrimaryAccent: Boolean = false,
    ): WidgetThemeColors {
        val cardBg = if (isAmoled) {
            Color.Black.toArgb()
        } else {
            colorScheme.surfaceContainerLow.toArgb()
        }

        val cardBorder = if (isAmoled) {
            0xFF1C2128.toInt()
        } else {
            colorScheme.outlineVariant.copy(alpha = if (isDark) 0.55f else 0.85f).toArgb()
        }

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

        val emptyCell = if (isAmoled) {
            0xFF161B22.toInt()
        } else {
            colorScheme.surfaceContainerHighest.toArgb()
        }

        val heatmapLevels = intArrayOf(
            emptyCell,
            ColorUtils.blendARGB(emptyCell, primaryAccent, 0.30f),
            ColorUtils.blendARGB(emptyCell, primaryAccent, 0.55f),
            ColorUtils.blendARGB(emptyCell, primaryAccent, 0.82f),
            ColorUtils.blendARGB(primaryAccent, activeAccent, 0.35f),
        )

        return WidgetThemeColors(
            cardBackground = cardBg,
            cardBorder = cardBorder,
            barTrack = barTrack,
            barIdle = primaryAccent,
            barActive = activeAccent,
            labelText = labelText,
            futureCell = futureCell,
            heatmapLevels = heatmapLevels,
        )
    }
}
