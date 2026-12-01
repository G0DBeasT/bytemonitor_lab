package com.godbeast.datamonitor.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.dynamicColorScheme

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
    gaugeUpload = Color(0xFF9EF01A),
    statDownloadTint = Color(0xFF00B4D8),
    statUploadTint = Color(0xFF9EF01A),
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

private fun pairedExtendedColors(
    download: Color,
    upload: Color,
    tetheringBadge: Color,
    removedAppBadge: Color,
): AppExtendedColors = AppExtendedColors(
    chartDownload = download,
    chartUpload = upload,
    gaugeDownload = download,
    gaugeUpload = upload,
    statDownloadTint = download,
    statUploadTint = upload,
    tetheringBadge = tetheringBadge,
    removedAppBadge = removedAppBadge,
)

val LocalAppExtendedColors = staticCompositionLocalOf { DefaultDarkExtendedColors }

/**
 * Curated Material 3 themes generated via material-kolor (2025 spec, TonalSpot)
 * with explicit analogous tertiary overrides to prevent yellow-green/olive shifts.
 */
enum class CuratedM3Theme(
    val key: String,
    val displayName: String,
    val seedColor: Color,
    val tertiaryColor: Color,
    val lightDownload: Color,
    val lightUpload: Color,
    val darkDownload: Color,
    val darkUpload: Color,
) {
    AMETHYST(
        key = "AMETHYST",
        displayName = "Amethyst",
        seedColor = Color(0xFF7C3AED),
        tertiaryColor = Color(0xFF6366F1),
        lightDownload = Color(0xFF7C3AED),
        lightUpload = Color(0xFFA78BFA),
        darkDownload = Color(0xFF8B5CF6),
        darkUpload = Color(0xFFC4B5FD),
    ),
    COBALT(
        key = "COBALT",
        displayName = "Cobalt",
        seedColor = Color(0xFF2563EB),
        tertiaryColor = Color(0xFF06B6D4),
        lightDownload = Color(0xFF2563EB),
        lightUpload = Color(0xFF38BDF8),
        darkDownload = Color(0xFF3B82F6),
        darkUpload = Color(0xFF7DD3FC),
    ),
    EMERALD(
        key = "EMERALD",
        displayName = "Emerald",
        seedColor = Color(0xFF059669),
        tertiaryColor = Color(0xFF0D9488),
        lightDownload = Color(0xFF059669),
        lightUpload = Color(0xFF34D399),
        darkDownload = Color(0xFF10B981),
        darkUpload = Color(0xFF6EE7B7),
    ),
    OCEAN(
        key = "OCEAN",
        displayName = "Ocean",
        seedColor = Color(0xFF0891B2),
        tertiaryColor = Color(0xFF3B82F6),
        lightDownload = Color(0xFF0284C7),
        lightUpload = Color(0xFF5EEAD4),
        darkDownload = Color(0xFF0EA5E9),
        darkUpload = Color(0xFF99F6E4),
    ),
    SUNSET(
        key = "SUNSET",
        displayName = "Sunset",
        seedColor = Color(0xFFEA580C),
        tertiaryColor = Color(0xFFE11D48),
        lightDownload = Color(0xFFEA580C),
        lightUpload = Color(0xFFFACC15),
        darkDownload = Color(0xFFF97316),
        darkUpload = Color(0xFFFEF08A),
    ),
    CRIMSON(
        key = "CRIMSON",
        displayName = "Crimson",
        seedColor = Color(0xFFDC2626),
        tertiaryColor = Color(0xFFF97316),
        lightDownload = Color(0xFFB91C1C),
        lightUpload = Color(0xFFF9A8D4),
        darkDownload = Color(0xFFEF4444),
        darkUpload = Color(0xFFFBCFE8),
    );

    private val lightScheme: ColorScheme by lazy { computeColorScheme(isDark = false, isAmoled = false) }
    private val darkScheme: ColorScheme by lazy { computeColorScheme(isDark = true, isAmoled = false) }
    private val amoledScheme: ColorScheme by lazy { computeColorScheme(isDark = true, isAmoled = true) }

    private fun computeColorScheme(isDark: Boolean, isAmoled: Boolean): ColorScheme =
        dynamicColorScheme(
            seedColor = seedColor,
            isDark = isDark,
            isAmoled = isDark && isAmoled,
            tertiary = tertiaryColor,
            style = PaletteStyle.TonalSpot,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
        )

    fun toColorScheme(isDark: Boolean, isAmoled: Boolean = false): ColorScheme = when {
        !isDark -> lightScheme
        isAmoled -> amoledScheme
        else -> darkScheme
    }

    fun toExtendedColors(isDark: Boolean, isAmoled: Boolean = false): AppExtendedColors {
        val scheme = toColorScheme(isDark = isDark, isAmoled = isAmoled)
        return pairedExtendedColors(
            download = if (isDark) darkDownload else lightDownload,
            upload = if (isDark) darkUpload else lightUpload,
            tetheringBadge = scheme.secondary,
            removedAppBadge = scheme.outline,
        )
    }

    fun previewSwatches(isDark: Boolean): List<Color> {
        val scheme = toColorScheme(isDark = isDark, isAmoled = false)
        return listOf(
            scheme.background,
            scheme.surfaceContainer,
            if (isDark) darkDownload else lightDownload,
            if (isDark) darkUpload else lightUpload,
        )
    }

    companion object {
        fun fromKey(key: String?): CuratedM3Theme? =
            entries.find { it.key.equals(key, ignoreCase = true) }
    }
}

/**
 * Single unified theme catalog. Every entry (other than DYNAMIC on API < 31) works in
 * System, Light, and Dark modes.
 * Order: Default, Dynamic, then all curated themes.
 */
enum class AppTheme(
    val key: String,
    val displayName: String,
) {
    DEFAULT("DEFAULT", "Default"),
    DYNAMIC("DYNAMIC", "Dynamic"),
    AMETHYST("AMETHYST", "Amethyst"),
    COBALT("COBALT", "Cobalt"),
    EMERALD("EMERALD", "Emerald"),
    OCEAN("OCEAN", "Ocean"),
    SUNSET("SUNSET", "Sunset"),
    CRIMSON("CRIMSON", "Crimson"),
    AQUA_MINT("AQUA_MINT", "Aqua Mint"),
    ROYAL_AZURE("ROYAL_AZURE", "Royal Azure"),
    NORDIC_SLATE("NORDIC_SLATE", "Nordic Slate"),
    EMERALD_GOLD("EMERALD_GOLD", "Emerald Gold"),
    FOREST_MOSS("FOREST_MOSS", "Forest Moss"),
    ESPRESSO_COPPER("ESPRESSO_COPPER", "Espresso Copper"),
    MONOCHROME("MONOCHROME", "Monochrome");

    fun m3ThemeOrNull(): CuratedM3Theme? = CuratedM3Theme.fromKey(key)

    companion object {
        fun fromKey(key: String?): AppTheme {
            if (key.equals("OBSIDIAN_AMETHYST", ignoreCase = true)) return MONOCHROME
            return entries.find { it.key.equals(key, ignoreCase = true) } ?: DEFAULT
        }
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

private val MonochromeLightColorScheme = lightColorScheme(
    primary = Color(0xFF000000),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2E2E2),
    onPrimaryContainer = Color(0xFF000000),
    secondary = Color(0xFF4A4A4A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4E4E4),
    onSecondaryContainer = Color(0xFF000000),
    tertiary = Color(0xFF6E6E6E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFECECEC),
    onTertiaryContainer = Color(0xFF1A1A1A),
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFEDEDED),
    onSurfaceVariant = Color(0xFF525252),
    outline = Color(0xFF666666),
    outlineVariant = Color(0xFFD4D4D4),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F5F5),
    surfaceContainer = Color(0xFFEEEEEE),
    surfaceContainerHigh = Color(0xFFE5E5E5),
    surfaceContainerHighest = Color(0xFFDCDCDC),
    surfaceDim = Color(0xFFDCDCDC),
    surfaceBright = Color(0xFFFFFFFF),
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

private val MonochromeDarkColorScheme = darkColorScheme(
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF2B2B2B),
    onPrimaryContainer = Color(0xFFFFFFFF),
    secondary = Color(0xFFBDBDBD),
    onSecondary = Color(0xFF111111),
    secondaryContainer = Color(0xFF262626),
    onSecondaryContainer = Color(0xFFFFFFFF),
    tertiary = Color(0xFF8C8C8C),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFF1F1F1F),
    onTertiaryContainer = Color(0xFFE5E5E5),
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = Color(0xFF0A0A0A),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0A0A0A),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF1C1C1C),
    onSurfaceVariant = Color(0xFFA3A3A3),
    outline = Color(0xFF8C8C8C),
    outlineVariant = Color(0xFF2E2E2E),
    surfaceContainerLowest = Color(0xFF050505),
    surfaceContainerLow = Color(0xFF121212),
    surfaceContainer = Color(0xFF181818),
    surfaceContainerHigh = Color(0xFF212121),
    surfaceContainerHighest = Color(0xFF2A2A2A),
    surfaceDim = Color(0xFF080808),
    surfaceBright = Color(0xFF333333),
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

private val AquaMintDarkColorScheme by lazy {
    dynamicColorScheme(
        seedColor = Color(0xFF14B8A6),
        isDark = true,
        isAmoled = false,
        tertiary = Color(0xFF2DD4BF),
        style = PaletteStyle.TonalSpot,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
}

private val RoyalAzureDarkColorScheme by lazy {
    dynamicColorScheme(
        seedColor = Color(0xFF2563EB),
        isDark = true,
        isAmoled = false,
        tertiary = Color(0xFF38BDF8),
        style = PaletteStyle.TonalSpot,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
}

private val NordicSlateDarkColorScheme by lazy {
    dynamicColorScheme(
        seedColor = Color(0xFF57707A),
        isDark = true,
        isAmoled = false,
        tertiary = Color(0xFF7B919C),
        style = PaletteStyle.TonalSpot,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
}

private val EmeraldGoldLightColorScheme by lazy {
    dynamicColorScheme(
        seedColor = Color(0xFF3E6B48),
        isDark = false,
        tertiary = Color(0xFFB08D57),
        style = PaletteStyle.TonalSpot,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
}

private val ForestMossLightColorScheme by lazy {
    dynamicColorScheme(
        seedColor = Color(0xFF4A6346),
        isDark = false,
        tertiary = Color(0xFF6B7F67),
        style = PaletteStyle.TonalSpot,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
}

private val EspressoCopperLightColorScheme by lazy {
    dynamicColorScheme(
        seedColor = Color(0xFF8C5A34),
        isDark = false,
        tertiary = Color(0xFFA88462),
        style = PaletteStyle.TonalSpot,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
}

// ============================================================================
// RESOLVERS
// ============================================================================

fun AppTheme.toColorScheme(isDark: Boolean, isAmoled: Boolean = false): ColorScheme {
    m3ThemeOrNull()?.let { return it.toColorScheme(isDark = isDark, isAmoled = isAmoled) }
    val base = when (this) {
        AppTheme.DEFAULT, AppTheme.DYNAMIC -> if (isDark) DarkColorScheme else LightColorScheme
        AppTheme.AQUA_MINT -> if (isDark) AquaMintDarkColorScheme else AquaMintColorScheme
        AppTheme.ROYAL_AZURE -> if (isDark) RoyalAzureDarkColorScheme else RoyalAzureColorScheme
        AppTheme.NORDIC_SLATE -> if (isDark) NordicSlateDarkColorScheme else NordicSlateColorScheme
        AppTheme.EMERALD_GOLD -> if (isDark) EmeraldGoldColorScheme else EmeraldGoldLightColorScheme
        AppTheme.FOREST_MOSS -> if (isDark) ForestMossColorScheme else ForestMossLightColorScheme
        AppTheme.ESPRESSO_COPPER -> if (isDark) EspressoCopperColorScheme else EspressoCopperLightColorScheme
        AppTheme.MONOCHROME -> if (isDark) MonochromeDarkColorScheme else MonochromeLightColorScheme
        else -> if (isDark) DarkColorScheme else LightColorScheme
    }
    return if (isDark && isAmoled) base.toAmoled() else base
}

fun AppTheme.toExtendedColors(isDark: Boolean, isAmoled: Boolean = false): AppExtendedColors {
    m3ThemeOrNull()?.let { return it.toExtendedColors(isDark = isDark, isAmoled = isAmoled) }
    return when (this) {
        AppTheme.DEFAULT, AppTheme.DYNAMIC ->
            if (isDark) DefaultDarkExtendedColors else DefaultLightExtendedColors
        AppTheme.AQUA_MINT -> if (isDark) {
            pairedExtendedColors(
                download = Color(0xFF14B8A6),
                upload = Color(0xFF99F6E4),
                tetheringBadge = Color(0xFF2DD4BF),
                removedAppBadge = Color(0xFF5FA8A0),
            )
        } else {
            pairedExtendedColors(
                download = Color(0xFF0D9488),
                upload = Color(0xFF5EEAD4),
                tetheringBadge = Color(0xFF14B8A6),
                removedAppBadge = Color(0xFF5FA8A0),
            )
        }
        AppTheme.ROYAL_AZURE -> if (isDark) {
            pairedExtendedColors(
                download = Color(0xFF3B82F6),
                upload = Color(0xFF93C5FD),
                tetheringBadge = Color(0xFF60A5FA),
                removedAppBadge = Color(0xFF60A5FA),
            )
        } else {
            pairedExtendedColors(
                download = Color(0xFF2563EB),
                upload = Color(0xFF60A5FA),
                tetheringBadge = Color(0xFF2563EB),
                removedAppBadge = Color(0xFF60A5FA),
            )
        }
        AppTheme.NORDIC_SLATE -> if (isDark) {
            pairedExtendedColors(
                download = Color(0xFF6B828E),
                upload = Color(0xFFC5D2D9),
                tetheringBadge = Color(0xFF7B919C),
                removedAppBadge = Color(0xFF7B919C),
            )
        } else {
            pairedExtendedColors(
                download = Color(0xFF57707A),
                upload = Color(0xFF9FB3BD),
                tetheringBadge = Color(0xFF57707A),
                removedAppBadge = Color(0xFF7B919C),
            )
        }
        AppTheme.EMERALD_GOLD -> if (isDark) {
            pairedExtendedColors(
                download = Color(0xFF6E9870),
                upload = Color(0xFFE6C88A),
                tetheringBadge = Color(0xFF3E5A3F),
                removedAppBadge = Color(0xFF6A7D6A),
            )
        } else {
            pairedExtendedColors(
                download = Color(0xFF2E6B43),
                upload = Color(0xFFE6C88A),
                tetheringBadge = Color(0xFF3E6B48),
                removedAppBadge = Color(0xFF6A7D6A),
            )
        }
        AppTheme.FOREST_MOSS -> if (isDark) {
            pairedExtendedColors(
                download = Color(0xFF789273),
                upload = Color(0xFFD2D8C3),
                tetheringBadge = Color(0xFF3E5A3F),
                removedAppBadge = Color(0xFF4D5446),
            )
        } else {
            pairedExtendedColors(
                download = Color(0xFF4A6346),
                upload = Color(0xFFA3C49A),
                tetheringBadge = Color(0xFF4A6346),
                removedAppBadge = Color(0xFF6B7F67),
            )
        }
        AppTheme.ESPRESSO_COPPER -> if (isDark) {
            pairedExtendedColors(
                download = Color(0xFFB58963),
                upload = Color(0xFFEBD9C5),
                tetheringBadge = Color(0xFF6B4A2E),
                removedAppBadge = Color(0xFF5D5D58),
            )
        } else {
            pairedExtendedColors(
                download = Color(0xFF8C5A34),
                upload = Color(0xFFE3B78E),
                tetheringBadge = Color(0xFF8C5A34),
                removedAppBadge = Color(0xFFA88462),
            )
        }
        AppTheme.MONOCHROME -> if (isDark) {
            pairedExtendedColors(
                download = Color(0xFF828282),
                upload = Color(0xFFF5F5F5),
                tetheringBadge = Color(0xFFD4D4D4),
                removedAppBadge = Color(0xFF737373),
            )
        } else {
            pairedExtendedColors(
                download = Color(0xFF333333),
                upload = Color(0xFF7D7D7D),
                tetheringBadge = Color(0xFF404040),
                removedAppBadge = Color(0xFF8A8A8A),
            )
        }
        else -> if (isDark) DefaultDarkExtendedColors else DefaultLightExtendedColors
    }
}

fun AppTheme.previewSwatches(isDark: Boolean): List<Color> {
    m3ThemeOrNull()?.let { return it.previewSwatches(isDark = isDark) }
    val scheme = toColorScheme(isDark = isDark, isAmoled = false)
    val ext = toExtendedColors(isDark = isDark, isAmoled = false)
    return if (this == AppTheme.DEFAULT) {
        if (isDark) {
            listOf(Color(0xFF0F141A), Color(0xFF252B31), Color(0xFF9BCEFF), Color(0xFF8FCDFF))
        } else {
            listOf(Color(0xFFF8FAFD), Color(0xFFD1E4FF), Color(0xFF0061A4), Color(0xFF006495))
        }
    } else {
        listOf(scheme.background, scheme.surfaceContainer, ext.chartDownload, ext.chartUpload)
    }
}
