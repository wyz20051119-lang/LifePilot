package cn.shixu.lifepilot

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class GlassPalette(
    val isDark: Boolean,
    val paperCanvas: Color,
    val carbonInk: Color,
    val mutedInk: Color,
    val fogBlue: Color,
    val fogBlueHover: Color,
    val fogBlueSoft: Color,
    val cardFill: Color,
    val cardFillStrong: Color,
    val dockFill: Color,
    val inputFill: Color,
    val sheenTop: Color,
    val sheenBottom: Color,
    val rimTop: Color,
    val rimBottom: Color,
    val hairline: Color,
    val pillActiveFill: Color,
    val pillActiveBorder: Color,
    val tintWash: Color,
    val shadowTint: Color,
    val successText: Color,
    val successBg: Color,
    val warningText: Color,
    val warningBg: Color,
    val meshOrbPrimary: Color,
    val meshOrbSecondary: Color,
    val meshOrbHighlight: Color
)

// Sakuga Manga-Pop Palette (harmonized with Motion Prompt #1-266..#1-271)
val LightGlassPalette = GlassPalette(
    isDark = false,
    paperCanvas = Color(0xFFF7F6FC),     // Sakuga drawing paper white
    carbonInk = Color(0xFF1D1A4A),       // Deep indigo comic ink
    mutedInk = Color(0xFF6B6699),        // Violet-slate secondary ink
    fogBlue = Color(0xFF5A4FD8),         // Primary anime violet-indigo
    fogBlueHover = Color(0xFF453BB8),
    fogBlueSoft = Color(0xFFE7E4FF),
    cardFill = Color(0xFFFFFFFF),        // Crisp comic card white
    cardFillStrong = Color(0xFFFFFFFF),
    dockFill = Color(0xFFFFFFFF),
    inputFill = Color(0xFFF7F6FC),
    sheenTop = Color(0x66FFFFFF),
    sheenBottom = Color(0x18B8B3FF),
    rimTop = Color(0xFF1D1A4A),          // Crisp comic ink outline
    rimBottom = Color(0xFF5A4FD8),
    hairline = Color(0x2A5A4FD8),
    pillActiveFill = Color(0xFFFF5FA8),  // Vibrant sakura-magenta active capsule!
    pillActiveBorder = Color(0xFF1D1A4A),
    tintWash = Color(0x188F8DF7),
    shadowTint = Color(0xFFB8B3FF),      // Solid cel-shade lavender offset shadow
    successText = Color(0xFF1B6B4D),
    successBg = Color(0x2626B87A),
    warningText = Color(0xFFC23B7A),
    warningBg = Color(0x26FF5FA8),
    meshOrbPrimary = Color(0xFFB8B3FF),
    meshOrbSecondary = Color(0xFFFFB5D8),
    meshOrbHighlight = Color(0xFFFFFFFF)
)

val DarkGlassPalette = GlassPalette(
    isDark = true,
    paperCanvas = Color(0xFF12102B),     // Midnight manga indigo
    carbonInk = Color(0xFFF7F6FC),
    mutedInk = Color(0xFFB8B3DF),
    fogBlue = Color(0xFF9C98FF),
    fogBlueHover = Color(0xFF8F8DF7),
    fogBlueSoft = Color(0xFF28235C),
    cardFill = Color(0xFF1B1842),
    cardFillStrong = Color(0xFF211D4F),
    dockFill = Color(0xFF1B1842),
    inputFill = Color(0xFF262259),
    sheenTop = Color(0x36B8B3FF),
    sheenBottom = Color(0x240C0A20),
    rimTop = Color(0xFFB8B3FF),
    rimBottom = Color(0xFF5A4FD8),
    hairline = Color(0x3CB8B3FF),
    pillActiveFill = Color(0xFFFF5FA8),
    pillActiveBorder = Color(0xFFFFFFFF),
    tintWash = Color(0x2E8F8DF7),
    shadowTint = Color(0xFF3A337A),
    successText = Color(0xFF8BE5B8),
    successBg = Color(0x3036A66D),
    warningText = Color(0xFFFF8CC0),
    warningBg = Color(0x30FF5FA8),
    meshOrbPrimary = Color(0xFF3A337A),
    meshOrbSecondary = Color(0xFF6B2858),
    meshOrbHighlight = Color(0xFF5A4FD8)
)

val LocalGlassPalette = staticCompositionLocalOf { LightGlassPalette }

private val LightColors = lightColorScheme(
    primary = Color(0xFF5A4FD8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE7E4FF),
    onPrimaryContainer = Color(0xFF1D1A4A),
    secondary = Color(0xFFFF5FA8),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFE4F1),
    onSecondaryContainer = Color(0xFF1D1A4A),
    tertiary = Color(0xFF8F8DF7),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE7E4FF),
    onTertiaryContainer = Color(0xFF1D1A4A),
    background = Color(0xFFF7F6FC),
    onBackground = Color(0xFF1D1A4A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1D1A4A),
    surfaceVariant = Color(0xFFEEEBFA),
    onSurfaceVariant = Color(0xFF6B6699),
    outline = Color(0xFF5A4FD8),
    outlineVariant = Color(0x385A4FD8),
    error = Color(0xFFD92D5A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE4EC),
    onErrorContainer = Color(0xFF7A1230)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9C98FF),
    onPrimary = Color(0xFF12102B),
    primaryContainer = Color(0xFF2E286B),
    onPrimaryContainer = Color(0xFFF7F6FC),
    secondary = Color(0xFFFF5FA8),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF521E40),
    onSecondaryContainer = Color(0xFFFFE4F1),
    tertiary = Color(0xFFB8B3FF),
    onTertiary = Color(0xFF12102B),
    tertiaryContainer = Color(0xFF28235C),
    onTertiaryContainer = Color(0xFFF7F6FC),
    background = Color(0xFF12102B),
    onBackground = Color(0xFFF7F6FC),
    surface = Color(0xFF1B1842),
    onSurface = Color(0xFFF7F6FC),
    surfaceVariant = Color(0xFF262259),
    onSurfaceVariant = Color(0xFFB8B3DF),
    outline = Color(0xFFB8B3FF),
    outlineVariant = Color(0x3CB8B3FF),
    error = Color(0xFFFF7096),
    onError = Color(0xFF3B091A),
    errorContainer = Color(0xFF5A162D),
    onErrorContainer = Color(0xFFFFE4EC)
)

// Apple HIG (SF Pro / PingFang SC) & Linear-inspired editorial typography scale:
// - Unified clean SansSerif for all UI & numerals with OpenType tabular figures ("tnum")
// - Restrained SemiBold hierarchy (avoids heavy CJK Bold ink-bleed on translucent glass)
// - includeFontPadding = false for crisp iOS-grade optical vertical centering inside glass pills
@Suppress("DEPRECATION")
private val CrispPlatformTextStyle = PlatformTextStyle(includeFontPadding = false)

private val LifePilotTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.4).sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.25).sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.15).sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.1).sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.05.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.05.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.5.sp,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.12.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.15.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.15.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
        platformStyle = CrispPlatformTextStyle
    )
)

@Composable
fun LifePilotTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val glass = if (darkTheme) DarkGlassPalette else LightGlassPalette
    CompositionLocalProvider(LocalGlassPalette provides glass) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = LifePilotTypography,
            content = content
        )
    }
}
