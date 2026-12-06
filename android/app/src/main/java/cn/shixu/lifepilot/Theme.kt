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

// iOS 26 Liquid Glass optical palette tuned to LifePilot's Cold Paper / Carbon Ink / Fog-Blue identity
val LightGlassPalette = GlassPalette(
    isDark = false,
    paperCanvas = Color(0xFFE2ECF6),
    carbonInk = Color(0xFF0C1118),
    mutedInk = Color(0xFF47576B),
    fogBlue = Color(0xFF436180),
    fogBlueHover = Color(0xFF2E4966),
    fogBlueSoft = Color(0xFFCFE0F0),
    cardFill = Color(0x8CF7FAFE),        // ~55% crystal-clear translucent glass so GPU fluid waves refract through!
    cardFillStrong = Color(0xC2F8FBFF),  // ~76% luminous frosted glass for modals / auth / key inputs
    dockFill = Color(0x88F6FAFF),        // Crystal floating iOS 26 capsule glass
    inputFill = Color(0x82FFFFFF),       // Translucent glass well for text inputs & inner rows
    sheenTop = Color(0x9CFFFFFF),        // Bright upper-left convex glass reflection
    sheenBottom = Color(0x285B80A6),     // Subtle lower-right fog-blue optical caustic bounce
    rimTop = Color(0xFCFFFFFF),          // Crisp pure-white carved bevel rim
    rimBottom = Color(0x4A496481),       // Cool fog-blue refractive edge
    hairline = Color(0x1F0F1C2E),
    pillActiveFill = Color(0xB8FFFFFF),  // Luminous crystal droplet lens inside the floating dock
    pillActiveBorder = Color(0xF5FFFFFF),
    tintWash = Color(0x18436180),
    shadowTint = Color(0x26132944),
    successText = Color(0xFF175B3F),
    successBg = Color(0x2826855D),
    warningText = Color(0xFF8F4910),
    warningBg = Color(0x26D07222),
    meshOrbPrimary = Color(0xFF6B92BA),
    meshOrbSecondary = Color(0xFF93B4D6),
    meshOrbHighlight = Color(0xFFFFFFFF)
)

val DarkGlassPalette = GlassPalette(
    isDark = true,
    paperCanvas = Color(0xFF0A1019),
    carbonInk = Color(0xFFF4F8FC),
    mutedInk = Color(0xFFB3C5DA),
    fogBlue = Color(0xFF9FC2E8),
    fogBlueHover = Color(0xFF7FAAD8),
    fogBlueSoft = Color(0xFF1E3248),
    cardFill = Color(0x8F142131),        // ~56% obsidian-sapphire Liquid Glass
    cardFillStrong = Color(0xC818273A),
    dockFill = Color(0x94192A3E),
    inputFill = Color(0x801F3248),
    sheenTop = Color(0x46C9E2FF),
    sheenBottom = Color(0x2807101C),
    rimTop = Color(0x8AD4E8FF),
    rimBottom = Color(0x426690BF),
    hairline = Color(0x2EEBF4FF),
    pillActiveFill = Color(0x4AC2DDFB),
    pillActiveBorder = Color(0x96D8EAFF),
    tintWash = Color(0x289AB9DA),
    shadowTint = Color(0x8803070F),
    successText = Color(0xFF8BE5B8),
    successBg = Color(0x3036A66D),
    warningText = Color(0xFFF9C882),
    warningBg = Color(0x30E07C10),
    meshOrbPrimary = Color(0xFF284D76),
    meshOrbSecondary = Color(0xFF1A3656),
    meshOrbHighlight = Color(0xFF4774A6)
)

val LocalGlassPalette = staticCompositionLocalOf { LightGlassPalette }

private val LightColors = lightColorScheme(
    primary = Color(0xFF496481),
    onPrimary = Color(0xFFF2F4F6),
    primaryContainer = Color(0xFFDCE5EF),
    onPrimaryContainer = Color(0xFF101216),
    secondary = Color(0xFF566B82),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE5ECF2),
    onSecondaryContainer = Color(0xFF101216),
    tertiary = Color(0xFF3A526C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD7E6DF),
    onTertiaryContainer = Color(0xFF153827),
    background = Color(0xFFF2F4F6),
    onBackground = Color(0xFF101216),
    surface = Color(0xFFF6F8FA),
    onSurface = Color(0xFF101216),
    surfaceVariant = Color(0xFFE7EDF3),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0x42496481),
    outlineVariant = Color(0x24101216),
    error = Color(0xFFB42318),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE4E2),
    onErrorContainer = Color(0xFF7A271A)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5D7FA3),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF27384C),
    onPrimaryContainer = Color(0xFFF2F4F6),
    secondary = Color(0xFFB2C9E2),
    onSecondary = Color(0xFF101216),
    secondaryContainer = Color(0xFF273648),
    onSecondaryContainer = Color(0xFFF2F4F6),
    tertiary = Color(0xFF83C5A3),
    onTertiary = Color(0xFF0E291B),
    tertiaryContainer = Color(0xFF1F4231),
    onTertiaryContainer = Color(0xFFD6F3E3),
    background = Color(0xFF101216),
    onBackground = Color(0xFFF2F4F6),
    surface = Color(0xFF19222E),
    onSurface = Color(0xFFF2F4F6),
    surfaceVariant = Color(0xFF273648),
    onSurfaceVariant = Color(0xFFC2CDDB),
    outline = Color(0x48C4DDFA),
    outlineVariant = Color(0x30EFF5FF),
    error = Color(0xFFF97066),
    onError = Color(0xFF3B0906),
    errorContainer = Color(0xFF55160C),
    onErrorContainer = Color(0xFFFEE4E2)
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
