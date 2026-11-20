package com.godbeast.datamonitor.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Semantic non-M3 colors that adapt automatically to every Light and Dark theme palette:
 * - InteractiveScrubBarChart stacked download/upload bars
 * - UsageSemiGauge dual-tone arcs
 * - HomeScreen Download/Upload stat icons
 * - Tethering & Removed Apps fallback icon badges
 */
@Immutable
data class AppExtendedColors(
    val chartDownload: Color,
    val chartUpload: Color,
    val gaugeDownload: Color,
    val gaugeUpload: Color,
    val statDownloadTint: Color,
    val statUploadTint: Color,
    val tetheringBadge: Color,
    val removedAppBadge: Color,
)

val DefaultLightExtendedColors = AppExtendedColors(
    chartDownload = Color(0xFF00B4D8),
    chartUpload = Color(0xFF9EF01A),
    gaugeDownload = Color(0xFF00B4D8),
    gaugeUpload = Color(0xFF0056D2),
    statDownloadTint = Color(0xFF00B4D8),
    statUploadTint = Color(0xFF0056D2),
    tetheringBadge = Color(0xFF00897B),
    removedAppBadge = Color(0xFF78909C),
)

val DefaultDarkExtendedColors = AppExtendedColors(
    chartDownload = Color(0xFF00B4D8),
    chartUpload = Color(0xFF9EF01A),
    gaugeDownload = Color(0xFF00B4D8),
    gaugeUpload = Color(0xFF9EF01A),
    statDownloadTint = Color(0xFF00B4D8),
    statUploadTint = Color(0xFF9EF01A),
    tetheringBadge = Color(0xFF00897B),
    removedAppBadge = Color(0xFF78909C),
)

val LocalAppExtendedColors = staticCompositionLocalOf { DefaultDarkExtendedColors }

/**
 * Curated Light theme palettes (Default + 3 light palettes from screenshots).
 */
enum class LightThemePalette(
    val key: String,
    val displayName: String,
    val previewSwatches: List<Color>,
) {
    DEFAULT(
        key = "DEFAULT",
        displayName = "Default",
        previewSwatches = listOf(Color(0xFFFDFBFF), Color(0xFFD8E2FF), Color(0xFF0056D2), Color(0xFF006495))
    ),
    AQUA_MINT(
        key = "AQUA_MINT",
        displayName = "Aqua Mint",
        previewSwatches = listOf(Color(0xFFF8FFFE), Color(0xFF99F6E4), Color(0xFF14B8A6), Color(0xFF0B3D3B))
    ),
    ROYAL_AZURE(
        key = "ROYAL_AZURE",
        displayName = "Royal Azure",
        previewSwatches = listOf(Color(0xFFF0F7FF), Color(0xFFDBEAFE), Color(0xFF60A5FA), Color(0xFF2563EB))
    ),
    NORDIC_SLATE(
        key = "NORDIC_SLATE",
        displayName = "Nordic Slate",
        previewSwatches = listOf(Color(0xFFDEDCDC), Color(0xFFC5BAC4), Color(0xFF7B919C), Color(0xFF57707A))
    );

    companion object {
        fun fromKey(key: String?): LightThemePalette =
            entries.find { it.key.equals(key, ignoreCase = true) } ?: DEFAULT
    }
}

/**
 * Curated Dark theme palettes (Default + 6 dark palettes from screenshots).
 */
enum class DarkThemePalette(
    val key: String,
    val displayName: String,
    val previewSwatches: List<Color>,
) {
    DEFAULT(
        key = "DEFAULT",
        displayName = "Default",
        previewSwatches = listOf(Color(0xFF1A1B1E), Color(0xFF2F3033), Color(0xFFAFC6FF), Color(0xFF8FCDFF))
    ),
    EMERALD_GOLD(
        key = "EMERALD_GOLD",
        displayName = "Emerald Gold",
        previewSwatches = listOf(Color(0xFF0B0F0D), Color(0xFF1F2A1F), Color(0xFF8CA98C), Color(0xFFB08D57))
    ),
    MIDNIGHT_AMBER(
        key = "MIDNIGHT_AMBER",
        displayName = "Midnight Amber",
        previewSwatches = listOf(Color(0xFF1A1A1F), Color(0xFF2D2B55), Color(0xFF6A5ACD), Color(0xFFF4A62A))
    ),
    BERRY_NEON(
        key = "BERRY_NEON",
        displayName = "Berry Neon",
        previewSwatches = listOf(Color(0xFF1A0F2E), Color(0xFF3B1B4F), Color(0xFFD6598F), Color(0xFFFF6B6B))
    ),
    OBSIDIAN_AMETHYST(
        key = "OBSIDIAN_AMETHYST",
        displayName = "Obsidian Amethyst",
        previewSwatches = listOf(Color(0xFF0E0B1D), Color(0xFF2A1E4D), Color(0xFF8B7CC7), Color(0xFFC9C2E3))
    ),
    FOREST_MOSS(
        key = "FOREST_MOSS",
        displayName = "Forest Moss",
        previewSwatches = listOf(Color(0xFF0F1F17), Color(0xFF1E3A2E), Color(0xFF6B7F67), Color(0xFFC7CBB8))
    ),
    ESPRESSO_COPPER(
        key = "ESPRESSO_COPPER",
        displayName = "Espresso Copper",
        previewSwatches = listOf(Color(0xFF1A120E), Color(0xFF3A2418), Color(0xFFA88462), Color(0xFFD5C4AE))
    );

    companion object {
        fun fromKey(key: String?): DarkThemePalette =
            entries.find { it.key.equals(key, ignoreCase = true) } ?: DEFAULT
    }
}

// ============================================================================
// LIGHT COLOR SCHEMES
// ============================================================================

private val AquaMintColorScheme = lightColorScheme(
    primary = Color(0xFF14B8A6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF99F6E4),
    onPrimaryContainer = Color(0xFF0B3D3B),
    secondary = Color(0xFF0B3D3B),
    onSecondary = Color(0xFFF8FFFE),
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF0B3D3B),
    tertiary = Color(0xFF0F766E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF99F6E4),
    onTertiaryContainer = Color(0xFF0B3D3B),
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFF8FFFE),
    onBackground = Color(0xFF0B3D3B),
    surface = Color(0xFFF8FFFE),
    onSurface = Color(0xFF0B3D3B),
    surfaceVariant = Color(0xFFE6FFFB),
    onSurfaceVariant = Color(0xFF2E5E5B),
    outline = Color(0xFF5FA8A0),
    outlineVariant = Color(0xFFB5EAE3),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEDFFFC),
    surfaceContainer = Color(0xFFE6FFFB),
    surfaceContainerHigh = Color(0xFFD6FAF4),
    surfaceContainerHighest = Color(0xFFC3F5EC),
    surfaceDim = Color(0xFFD3F2ED),
    surfaceBright = Color(0xFFF8FFFE),
)

private val RoyalAzureColorScheme = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF0B1F3B),
    secondary = Color(0xFF0B1F3B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF0B1F3B),
    tertiary = Color(0xFF60A5FA),
    onTertiary = Color(0xFF0B1F3B),
    tertiaryContainer = Color(0xFFE0EEFF),
    onTertiaryContainer = Color(0xFF0B1F3B),
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFF0F7FF),
    onBackground = Color(0xFF0B1F3B),
    surface = Color(0xFFF0F7FF),
    onSurface = Color(0xFF0B1F3B),
    surfaceVariant = Color(0xFFDBEAFE),
    onSurfaceVariant = Color(0xFF365073),
    outline = Color(0xFF60A5FA),
    outlineVariant = Color(0xFFBFDBFE),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFE6F0FE),
    surfaceContainer = Color(0xFFDBEAFE),
    surfaceContainerHigh = Color(0xFFCDE1FD),
    surfaceContainerHighest = Color(0xFFBFD7FC),
    surfaceDim = Color(0xFFCFDFF7),
    surfaceBright = Color(0xFFF0F7FF),
)

private val NordicSlateColorScheme = lightColorScheme(
    primary = Color(0xFF57707A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC5BAC4),
    onPrimaryContainer = Color(0xFF191D23),
    secondary = Color(0xFF7B919C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCEC7CE),
    onSecondaryContainer = Color(0xFF191D23),
    tertiary = Color(0xFF191D23),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC5BAC4),
    onTertiaryContainer = Color(0xFF191D23),
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFDEDCDC),
    onBackground = Color(0xFF191D23),
    surface = Color(0xFFDEDCDC),
    onSurface = Color(0xFF191D23),
    surfaceVariant = Color(0xFFC5BAC4),
    onSurfaceVariant = Color(0xFF3B464E),
    outline = Color(0xFF7B919C),
    outlineVariant = Color(0xFF989DAA),
    surfaceContainerLowest = Color(0xFFEAE8E8),
    surfaceContainerLow = Color(0xFFE5E3E3),
    surfaceContainer = Color(0xFFD6D3D5),
    surfaceContainerHigh = Color(0xFFCCC7CC),
    surfaceContainerHighest = Color(0xFFC5BAC4),
    surfaceDim = Color(0xFFC8C5C7),
    surfaceBright = Color(0xFFE8E6E6),
)

// ============================================================================
// DARK COLOR SCHEMES
// ============================================================================

private val EmeraldGoldColorScheme = darkColorScheme(
    primary = Color(0xFFB08D57),
    onPrimary = Color(0xFF0B0F0D),
    primaryContainer = Color(0xFF3E5A3F),
    onPrimaryContainer = Color(0xFFD9C7A3),
    secondary = Color(0xFF8CA98C),
    onSecondary = Color(0xFF0B0F0D),
    secondaryContainer = Color(0xFF283A29),
    onSecondaryContainer = Color(0xFFD9C7A3),
    tertiary = Color(0xFFD9C7A3),
    onTertiary = Color(0xFF0B0F0D),
    tertiaryContainer = Color(0xFF3C3323),
    onTertiaryContainer = Color(0xFFEFE2C6),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF0B0F0D),
    onBackground = Color(0xFFECE5D5),
    surface = Color(0xFF0B0F0D),
    onSurface = Color(0xFFECE5D5),
    surfaceVariant = Color(0xFF1F2A1F),
    onSurfaceVariant = Color(0xFF8CA98C),
    outline = Color(0xFF3E5A3F),
    outlineVariant = Color(0xFF283829),
    surfaceContainerLowest = Color(0xFF070A08),
    surfaceContainerLow = Color(0xFF131A14),
    surfaceContainer = Color(0xFF1F2A1F),
    surfaceContainerHigh = Color(0xFF29382A),
    surfaceContainerHighest = Color(0xFF354936),
    surfaceDim = Color(0xFF090C0A),
    surfaceBright = Color(0xFF3E5A3F),
)

private val MidnightAmberColorScheme = darkColorScheme(
    primary = Color(0xFFF4A62A),
    onPrimary = Color(0xFF1A1A1F),
    primaryContainer = Color(0xFF4B3718),
    onPrimaryContainer = Color(0xFFF0D9B5),
    secondary = Color(0xFFA678B9),
    onSecondary = Color(0xFF1A1A1F),
    secondaryContainer = Color(0xFF3A356B),
    onSecondaryContainer = Color(0xFFF0D9B5),
    tertiary = Color(0xFF6A5ACD),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF2D2B55),
    onTertiaryContainer = Color(0xFFF0D9B5),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF1A1A1F),
    onBackground = Color(0xFFF5E7CF),
    surface = Color(0xFF1A1A1F),
    onSurface = Color(0xFFF5E7CF),
    surfaceVariant = Color(0xFF2D2B55),
    onSurfaceVariant = Color(0xFFC5A9D4),
    outline = Color(0xFF6A5ACD),
    outlineVariant = Color(0xFF3D3A6D),
    surfaceContainerLowest = Color(0xFF121217),
    surfaceContainerLow = Color(0xFF212034),
    surfaceContainer = Color(0xFF2D2B55),
    surfaceContainerHigh = Color(0xFF383668),
    surfaceContainerHighest = Color(0xFF45427E),
    surfaceDim = Color(0xFF141419),
    surfaceBright = Color(0xFF4B4782),
)

private val BerryNeonColorScheme = darkColorScheme(
    primary = Color(0xFFFF6B6B),
    onPrimary = Color(0xFF1A0F2E),
    primaryContainer = Color(0xFF7A2E6F),
    onPrimaryContainer = Color(0xFFF4D7D4),
    secondary = Color(0xFFD6598F),
    onSecondary = Color(0xFF1A0F2E),
    secondaryContainer = Color(0xFF54225A),
    onSecondaryContainer = Color(0xFFF4D7D4),
    tertiary = Color(0xFFF4D7D4),
    onTertiary = Color(0xFF1A0F2E),
    tertiaryContainer = Color(0xFF5E265B),
    onTertiaryContainer = Color(0xFFF9E6E4),
    error = Color(0xFFFFB4AB),
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF1A0F2E),
    onBackground = Color(0xFFF9E6E4),
    surface = Color(0xFF1A0F2E),
    onSurface = Color(0xFFF9E6E4),
    surfaceVariant = Color(0xFF3B1B4F),
    onSurfaceVariant = Color(0xFFE0A7C1),
    outline = Color(0xFF7A2E6F),
    outlineVariant = Color(0xFF512465),
    surfaceContainerLowest = Color(0xFF120A21),
    surfaceContainerLow = Color(0xFF27143C),
    surfaceContainer = Color(0xFF3B1B4F),
    surfaceContainerHigh = Color(0xFF4B2262),
    surfaceContainerHighest = Color(0xFF5E2976),
    surfaceDim = Color(0xFF140B24),
    surfaceBright = Color(0xFF6B2A78),
)

private val ObsidianAmethystColorScheme = darkColorScheme(
    primary = Color(0xFF8B7CC7),
    onPrimary = Color(0xFF0E0B1D),
    primaryContainer = Color(0xFF5A3B8C),
    onPrimaryContainer = Color(0xFFEAE5F9),
    secondary = Color(0xFFC9C2E3),
    onSecondary = Color(0xFF0E0B1D),
    secondaryContainer = Color(0xFF392B63),
    onSecondaryContainer = Color(0xFFEAE5F9),
    tertiary = Color(0xFF5A3B8C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF3A3A52),
    onTertiaryContainer = Color(0xFFC9C2E3),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF0E0B1D),
    onBackground = Color(0xFFEDE9FA),
    surface = Color(0xFF0E0B1D),
    onSurface = Color(0xFFEDE9FA),
    surfaceVariant = Color(0xFF2A1E4D),
    onSurfaceVariant = Color(0xFFB7AFD8),
    outline = Color(0xFF5A3B8C),
    outlineVariant = Color(0xFF3A3A52),
    surfaceContainerLowest = Color(0xFF080612),
    surfaceContainerLow = Color(0xFF1A1332),
    surfaceContainer = Color(0xFF2A1E4D),
    surfaceContainerHigh = Color(0xFF3A3A52),
    surfaceContainerHighest = Color(0xFF494468),
    surfaceDim = Color(0xFF0A0816),
    surfaceBright = Color(0xFF4B3D78),
)

private val ForestMossColorScheme = darkColorScheme(
    primary = Color(0xFF6B7F67),
    onPrimary = Color(0xFF0F1F17),
    primaryContainer = Color(0xFF3E5A3F),
    onPrimaryContainer = Color(0xFFE5E8DA),
    secondary = Color(0xFFC7CBB8),
    onSecondary = Color(0xFF0F1F17),
    secondaryContainer = Color(0xFF2A4234),
    onSecondaryContainer = Color(0xFFE5E8DA),
    tertiary = Color(0xFF8CA687),
    onTertiary = Color(0xFF0F1F17),
    tertiaryContainer = Color(0xFF3D4337),
    onTertiaryContainer = Color(0xFFC7CBB8),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF0F1F17),
    onBackground = Color(0xFFE3E6D9),
    surface = Color(0xFF0F1F17),
    onSurface = Color(0xFFE3E6D9),
    surfaceVariant = Color(0xFF1E3A2E),
    onSurfaceVariant = Color(0xFFA2B19E),
    outline = Color(0xFF3E5A3F),
    outlineVariant = Color(0xFF3D4337),
    surfaceContainerLowest = Color(0xFF0A150F),
    surfaceContainerLow = Color(0xFF162B21),
    surfaceContainer = Color(0xFF1E3A2E),
    surfaceContainerHigh = Color(0xFF2C4435),
    surfaceContainerHighest = Color(0xFF3D4337),
    surfaceDim = Color(0xFF0B1811),
    surfaceBright = Color(0xFF475744),
)

private val EspressoCopperColorScheme = darkColorScheme(
    primary = Color(0xFFA88462),
    onPrimary = Color(0xFF1A120E),
    primaryContainer = Color(0xFF6B4A2E),
    onPrimaryContainer = Color(0xFFF3E9DC),
    secondary = Color(0xFFD5C4AE),
    onSecondary = Color(0xFF1A120E),
    secondaryContainer = Color(0xFF4D3422),
    onSecondaryContainer = Color(0xFFF3E9DC),
    tertiary = Color(0xFF6B4A2E),
    onTertiary = Color(0xFFF3E9DC),
    tertiaryContainer = Color(0xFF4A4A46),
    onTertiaryContainer = Color(0xFFD5C4AE),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF1A120E),
    onBackground = Color(0xFFF0E6D9),
    surface = Color(0xFF1A120E),
    onSurface = Color(0xFFF0E6D9),
    surfaceVariant = Color(0xFF3A2418),
    onSurfaceVariant = Color(0xFFC2AE97),
    outline = Color(0xFF6B4A2E),
    outlineVariant = Color(0xFF4A4A46),
    surfaceContainerLowest = Color(0xFF120C09),
    surfaceContainerLow = Color(0xFF261A13),
    surfaceContainer = Color(0xFF3A2418),
    surfaceContainerHigh = Color(0xFF493528),
    surfaceContainerHighest = Color(0xFF4A4A46),
    surfaceDim = Color(0xFF140E0B),
    surfaceBright = Color(0xFF5A4335),
)

// ============================================================================
// RESOLVERS
// ============================================================================

fun LightThemePalette.toColorScheme(): ColorScheme? = when (this) {
    LightThemePalette.DEFAULT -> null
    LightThemePalette.AQUA_MINT -> AquaMintColorScheme
    LightThemePalette.ROYAL_AZURE -> RoyalAzureColorScheme
    LightThemePalette.NORDIC_SLATE -> NordicSlateColorScheme
}

fun LightThemePalette.toExtendedColors(): AppExtendedColors = when (this) {
    LightThemePalette.DEFAULT -> DefaultLightExtendedColors
    LightThemePalette.AQUA_MINT -> AppExtendedColors(
        chartDownload = Color(0xFF14B8A6),
        chartUpload = Color(0xFF0B3D3B),
        gaugeDownload = Color(0xFF14B8A6),
        gaugeUpload = Color(0xFF0B3D3B),
        statDownloadTint = Color(0xFF14B8A6),
        statUploadTint = Color(0xFF0B3D3B),
        tetheringBadge = Color(0xFF14B8A6),
        removedAppBadge = Color(0xFF5FA8A0),
    )
    LightThemePalette.ROYAL_AZURE -> AppExtendedColors(
        chartDownload = Color(0xFF2563EB),
        chartUpload = Color(0xFF0B1F3B),
        gaugeDownload = Color(0xFF60A5FA),
        gaugeUpload = Color(0xFF2563EB),
        statDownloadTint = Color(0xFF2563EB),
        statUploadTint = Color(0xFF0B1F3B),
        tetheringBadge = Color(0xFF2563EB),
        removedAppBadge = Color(0xFF60A5FA),
    )
    LightThemePalette.NORDIC_SLATE -> AppExtendedColors(
        chartDownload = Color(0xFF57707A),
        chartUpload = Color(0xFF191D23),
        gaugeDownload = Color(0xFF7B919C),
        gaugeUpload = Color(0xFF191D23),
        statDownloadTint = Color(0xFF57707A),
        statUploadTint = Color(0xFF191D23),
        tetheringBadge = Color(0xFF57707A),
        removedAppBadge = Color(0xFF7B919C),
    )
}

fun DarkThemePalette.toColorScheme(): ColorScheme? = when (this) {
    DarkThemePalette.DEFAULT -> null
    DarkThemePalette.EMERALD_GOLD -> EmeraldGoldColorScheme
    DarkThemePalette.MIDNIGHT_AMBER -> MidnightAmberColorScheme
    DarkThemePalette.BERRY_NEON -> BerryNeonColorScheme
    DarkThemePalette.OBSIDIAN_AMETHYST -> ObsidianAmethystColorScheme
    DarkThemePalette.FOREST_MOSS -> ForestMossColorScheme
    DarkThemePalette.ESPRESSO_COPPER -> EspressoCopperColorScheme
}

fun DarkThemePalette.toExtendedColors(): AppExtendedColors = when (this) {
    DarkThemePalette.DEFAULT -> DefaultDarkExtendedColors
    DarkThemePalette.EMERALD_GOLD -> AppExtendedColors(
        chartDownload = Color(0xFF8CA98C),
        chartUpload = Color(0xFFB08D57),
        gaugeDownload = Color(0xFF8CA98C),
        gaugeUpload = Color(0xFFB08D57),
        statDownloadTint = Color(0xFF8CA98C),
        statUploadTint = Color(0xFFB08D57),
        tetheringBadge = Color(0xFF3E5A3F),
        removedAppBadge = Color(0xFF6A7D6A),
    )
    DarkThemePalette.MIDNIGHT_AMBER -> AppExtendedColors(
        chartDownload = Color(0xFF6A5ACD),
        chartUpload = Color(0xFFF4A62A),
        gaugeDownload = Color(0xFFA678B9),
        gaugeUpload = Color(0xFFF4A62A),
        statDownloadTint = Color(0xFFA678B9),
        statUploadTint = Color(0xFFF4A62A),
        tetheringBadge = Color(0xFF6A5ACD),
        removedAppBadge = Color(0xFF524E7A),
    )
    DarkThemePalette.BERRY_NEON -> AppExtendedColors(
        chartDownload = Color(0xFFD6598F),
        chartUpload = Color(0xFFFF6B6B),
        gaugeDownload = Color(0xFFD6598F),
        gaugeUpload = Color(0xFFFF6B6B),
        statDownloadTint = Color(0xFFD6598F),
        statUploadTint = Color(0xFFFF6B6B),
        tetheringBadge = Color(0xFF7A2E6F),
        removedAppBadge = Color(0xFF6D4B7A),
    )
    DarkThemePalette.OBSIDIAN_AMETHYST -> AppExtendedColors(
        chartDownload = Color(0xFF8B7CC7),
        chartUpload = Color(0xFFC9C2E3),
        gaugeDownload = Color(0xFF8B7CC7),
        gaugeUpload = Color(0xFFC9C2E3),
        statDownloadTint = Color(0xFF8B7CC7),
        statUploadTint = Color(0xFFC9C2E3),
        tetheringBadge = Color(0xFF5A3B8C),
        removedAppBadge = Color(0xFF4B4B6B),
    )
    DarkThemePalette.FOREST_MOSS -> AppExtendedColors(
        chartDownload = Color(0xFF6B7F67),
        chartUpload = Color(0xFFC7CBB8),
        gaugeDownload = Color(0xFF6B7F67),
        gaugeUpload = Color(0xFFC7CBB8),
        statDownloadTint = Color(0xFF8CA687),
        statUploadTint = Color(0xFFC7CBB8),
        tetheringBadge = Color(0xFF3E5A3F),
        removedAppBadge = Color(0xFF4D5446),
    )
    DarkThemePalette.ESPRESSO_COPPER -> AppExtendedColors(
        chartDownload = Color(0xFFA88462),
        chartUpload = Color(0xFFD5C4AE),
        gaugeDownload = Color(0xFFA88462),
        gaugeUpload = Color(0xFFD5C4AE),
        statDownloadTint = Color(0xFFA88462),
        statUploadTint = Color(0xFFD5C4AE),
        tetheringBadge = Color(0xFF6B4A2E),
        removedAppBadge = Color(0xFF5D5D58),
    )
}
