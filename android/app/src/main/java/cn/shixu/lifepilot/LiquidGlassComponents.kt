package cn.shixu.lifepilot

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Minimalist 1.75px hairline vector icons matching iOS SF Symbols / Web stroke precision.
 */
object LifePilotIcons {
    private fun hairlineIcon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply(block).build()
    }

    private val strokeColor = SolidColor(Color.Black)

    val Home: ImageVector by lazy {
        hairlineIcon("LPHome") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.5f, 10.5f)
                lineTo(12f, 3.8f)
                lineTo(20.5f, 10.5f)
                moveTo(5.5f, 9.2f)
                verticalLineTo(19.2f)
                curveTo(5.5f, 19.9f, 6.1f, 20.5f, 6.8f, 20.5f)
                horizontalLineTo(17.2f)
                curveTo(17.9f, 20.5f, 18.5f, 19.9f, 18.5f, 19.2f)
                verticalLineTo(9.2f)
                moveTo(9.8f, 20.5f)
                verticalLineTo(14.5f)
                curveTo(9.8f, 13.9f, 10.3f, 13.4f, 10.9f, 13.4f)
                horizontalLineTo(13.1f)
                curveTo(13.7f, 13.4f, 14.2f, 13.9f, 14.2f, 14.5f)
                verticalLineTo(20.5f)
            }
        }
    }

    val Inbox: ImageVector by lazy {
        hairlineIcon("LPInbox") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.2f, 12.6f)
                lineTo(6.1f, 5.8f)
                curveTo(6.4f, 4.9f, 7.2f, 4.3f, 8.1f, 4.3f)
                horizontalLineTo(15.9f)
                curveTo(16.8f, 4.3f, 17.6f, 4.9f, 17.9f, 5.8f)
                lineTo(19.8f, 12.6f)
                verticalLineTo(18.2f)
                curveTo(19.8f, 19.1f, 19.1f, 19.8f, 18.2f, 19.8f)
                horizontalLineTo(5.8f)
                curveTo(4.9f, 19.8f, 4.2f, 19.1f, 4.2f, 18.2f)
                close()
                moveTo(4.2f, 12.8f)
                horizontalLineTo(8.8f)
                lineTo(10.1f, 15.2f)
                horizontalLineTo(13.9f)
                lineTo(15.2f, 12.8f)
                horizontalLineTo(19.8f)
            }
        }
    }

    val Tasks: ImageVector by lazy {
        hairlineIcon("LPTasks") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6.5f, 4.2f)
                horizontalLineTo(17.5f)
                curveTo(18.8f, 4.2f, 19.8f, 5.2f, 19.8f, 6.5f)
                verticalLineTo(17.5f)
                curveTo(19.8f, 18.8f, 18.8f, 19.8f, 17.5f, 19.8f)
                horizontalLineTo(6.5f)
                curveTo(5.2f, 19.8f, 4.2f, 18.8f, 4.2f, 17.5f)
                verticalLineTo(6.5f)
                curveTo(4.2f, 5.2f, 5.2f, 4.2f, 6.5f, 4.2f)
                close()
                moveTo(8.6f, 12.2f)
                lineTo(10.9f, 14.5f)
                lineTo(15.6f, 9.6f)
            }
        }
    }

    val Calendar: ImageVector by lazy {
        hairlineIcon("LPCalendar") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6.2f, 5.5f)
                horizontalLineTo(17.8f)
                curveTo(19f, 5.5f, 19.8f, 6.3f, 19.8f, 7.5f)
                verticalLineTo(18f)
                curveTo(19.8f, 19.2f, 19f, 20f, 17.8f, 20f)
                horizontalLineTo(6.2f)
                curveTo(5f, 20f, 4.2f, 19.2f, 4.2f, 18f)
                verticalLineTo(7.5f)
                curveTo(4.2f, 6.3f, 5f, 5.5f, 6.2f, 5.5f)
                close()
                moveTo(8.5f, 3.6f)
                verticalLineTo(7.2f)
                moveTo(15.5f, 3.6f)
                verticalLineTo(7.2f)
                moveTo(4.4f, 10.2f)
                horizontalLineTo(19.6f)
            }
        }
    }

    val PlansClock: ImageVector by lazy {
        hairlineIcon("LPPlansClock") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3.8f)
                arcTo(8.2f, 8.2f, 0f, true, true, 11.99f, 3.8f)
                close()
                moveTo(12f, 7.6f)
                verticalLineTo(12.2f)
                lineTo(15.2f, 14f)
            }
        }
    }

    val CheckDone: ImageVector by lazy {
        hairlineIcon("LPCheckDone") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(5.2f, 12.6f)
                lineTo(9.8f, 17.1f)
                lineTo(18.8f, 7.4f)
            }
        }
    }

    val Search: ImageVector by lazy {
        hairlineIcon("LPSearch") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(10.8f, 4.3f)
                arcTo(6.5f, 6.5f, 0f, true, true, 10.79f, 4.3f)
                close()
                moveTo(15.6f, 15.6f)
                lineTo(19.8f, 19.8f)
            }
        }
    }

    val Refresh: ImageVector by lazy {
        hairlineIcon("LPRefresh") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(19.2f, 11.8f)
                arcTo(7.2f, 7.2f, 0f, true, true, 17.2f, 6.9f)
                moveTo(17.5f, 3.8f)
                verticalLineTo(7.4f)
                horizontalLineTo(13.9f)
            }
        }
    }

    val Plus: ImageVector by lazy {
        hairlineIcon("LPPlus") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(12f, 5.5f)
                verticalLineTo(18.5f)
                moveTo(5.5f, 12f)
                horizontalLineTo(18.5f)
            }
        }
    }

    val Insights: ImageVector by lazy {
        hairlineIcon("LPInsights") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.5f, 18.8f)
                horizontalLineTo(19.5f)
                moveTo(6.2f, 14.5f)
                lineTo(10.2f, 10.4f)
                lineTo(13.6f, 13.4f)
                lineTo(18.5f, 7.2f)
                moveTo(15.2f, 7.2f)
                horizontalLineTo(18.5f)
                verticalLineTo(10.5f)
            }
        }
    }

    val Bolt: ImageVector by lazy {
        hairlineIcon("LPBolt") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(13.2f, 3.8f)
                lineTo(6.2f, 13.0f)
                horizontalLineTo(11.8f)
                lineTo(10.8f, 20.2f)
                lineTo(17.8f, 11.0f)
                horizontalLineTo(12.2f)
                close()
            }
        }
    }

    val Mic: ImageVector by lazy {
        hairlineIcon("LPMic") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 4.2f)
                curveTo(13.8f, 4.2f, 15f, 5.4f, 15f, 7.2f)
                verticalLineTo(11.4f)
                curveTo(15f, 13.2f, 13.8f, 14.4f, 12f, 14.4f)
                curveTo(10.2f, 14.4f, 9f, 13.2f, 9f, 11.4f)
                verticalLineTo(7.2f)
                curveTo(9f, 5.4f, 10.2f, 4.2f, 12f, 4.2f)
                close()
                moveTo(6.5f, 11.2f)
                curveTo(6.5f, 14.4f, 8.9f, 17.0f, 12f, 17.0f)
                curveTo(15.1f, 17.0f, 17.5f, 14.4f, 17.5f, 11.2f)
                moveTo(12f, 17.0f)
                verticalLineTo(20.2f)
                moveTo(9.2f, 20.2f)
                horizontalLineTo(14.8f)
            }
        }
    }

    val FocusTimer: ImageVector by lazy {
        hairlineIcon("LPFocusTimer") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 4.0f)
                arcTo(8.0f, 8.0f, 0f, true, true, 11.99f, 4.0f)
                close()
                moveTo(10.3f, 8.8f)
                lineTo(15.5f, 12.0f)
                lineTo(10.3f, 15.2f)
                close()
            }
        }
    }

    val ScanImport: ImageVector by lazy {
        hairlineIcon("LPScanImport") {
            path(
                stroke = strokeColor,
                strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.5f, 8.5f)
                verticalLineTo(6.2f)
                curveTo(4.5f, 5.2f, 5.2f, 4.5f, 6.2f, 4.5f)
                horizontalLineTo(8.5f)
                moveTo(15.5f, 4.5f)
                horizontalLineTo(17.8f)
                curveTo(18.8f, 4.5f, 19.5f, 5.2f, 19.5f, 6.2f)
                verticalLineTo(8.5f)
                moveTo(19.5f, 15.5f)
                verticalLineTo(17.8f)
                curveTo(19.5f, 18.8f, 18.8f, 19.5f, 17.8f, 19.5f)
                horizontalLineTo(15.5f)
                moveTo(8.5f, 19.5f)
                horizontalLineTo(6.2f)
                curveTo(5.2f, 19.5f, 4.5f, 18.8f, 4.5f, 17.8f)
                verticalLineTo(15.5f)
                moveTo(7.5f, 12f)
                horizontalLineTo(16.5f)
            }
        }
    }
}

/**
 * Sakuga Cel-Shaded Candy Metaballs + Living Manga Halftone AGSL Shader (Android 13–16 GPU).
 * Synchronized 100% with Web Option A:
 * - Metaballs field inspired by paper-design/shaders (Apache-2.0)
 * - Living Manga Halftone Dot Field inspired by atom63/halftone-animation (MIT)
 */
private const val IOS_LIQUID_FLUID_AGSL = """
uniform float2 resolution;
uniform float time;
uniform float2 shift;
uniform float darkMode;
uniform float intensity;

float metaballShape(float2 uv, float2 center, float power) {
    float s = 0.52 * length(uv - center);
    s = 1.0 - clamp(s, 0.0, 1.0);
    return pow(s, power);
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0, 1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;
    float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5) + shift * 0.35;
    float t = time * 0.28 * max(intensity, 0.5);

    // 6 drifting cel-shaded candy metaballs
    float2 c0 = float2(-0.46 + sin(t * 0.85) * 0.14,  0.26 + cos(t * 0.72) * 0.12);
    float2 c1 = float2( 0.48 + cos(t * 0.78) * 0.14, -0.24 + sin(t * 0.88) * 0.12);
    float2 c2 = float2(-0.18 + cos(t * 0.65) * 0.18, -0.34 + sin(t * 0.62) * 0.14);
    float2 c3 = float2( 0.24 + sin(t * 0.72) * 0.16,  0.34 + cos(t * 0.68) * 0.12);
    float2 c4 = float2( 0.02 + sin(t * 0.55) * 0.20,  0.04 + cos(t * 0.58) * 0.18);
    float2 c5 = float2(-0.56 + cos(t * 0.60) * 0.12, -0.28 + sin(t * 0.74) * 0.14);

    float s0 = smoothstep(0.0, 1.0, metaballShape(p, c0, 7.2));
    float s1 = smoothstep(0.0, 1.0, metaballShape(p, c1, 7.6));
    float s2 = smoothstep(0.0, 1.0, metaballShape(p, c2, 8.2));
    float s3 = smoothstep(0.0, 1.0, metaballShape(p, c3, 7.8));
    float s4 = smoothstep(0.0, 1.0, metaballShape(p, c4, 8.8));
    float s5 = smoothstep(0.0, 1.0, metaballShape(p, c5, 8.0));

    // Light Sakuga candy pastel palette vs Midnight Manga dark palette
    float3 b0 = mix(float3(0.816, 0.796, 1.000), float3(0.240, 0.204, 0.540), darkMode); // Lavender
    float3 b1 = mix(float3(1.000, 0.800, 0.902), float3(0.460, 0.165, 0.380), darkMode); // Sakura
    float3 b2 = mix(float3(0.761, 0.961, 0.847), float3(0.145, 0.340, 0.320), darkMode); // Mint
    float3 b3 = mix(float3(0.761, 0.902, 1.000), float3(0.155, 0.275, 0.480), darkMode); // Sky
    float3 b4 = mix(float3(1.000, 0.941, 0.690), float3(0.350, 0.280, 0.190), darkMode); // Lemon
    float3 b5 = mix(float3(0.875, 0.839, 1.000), float3(0.290, 0.220, 0.520), darkMode); // Periwinkle

    float totalShape = s0 + s1 + s2 + s3 + s4 + s5;
    float3 totalCol = (b0 * s0 + b1 * s1 + b2 * s2 + b3 * s3 + b4 * s4 + b5 * s5) / max(totalShape, 0.0001);

    // Razor-sharp cel-shaded metaball body + crisp comic ink contour + inner cel highlight
    float bodyMask = smoothstep(0.420, 0.427, totalShape);
    float rimOuter = smoothstep(0.398, 0.405, totalShape);
    float outlineMask = clamp(rimOuter - bodyMask, 0.0, 1.0);
    float innerHi = smoothstep(0.730, 0.742, totalShape);

    float3 paper = mix(float3(0.969, 0.965, 0.988), float3(0.071, 0.063, 0.169), darkMode);
    float3 inkCol = mix(float3(0.353, 0.310, 0.847), float3(0.722, 0.702, 1.000), darkMode);

    float3 celFill = mix(totalCol, mix(totalCol, float3(1.0), 0.38), innerHi * (1.0 - darkMode * 0.65) * 0.60);
    float3 color = mix(paper, celFill, bodyMask * 0.94);
    color = mix(color, inkCol, outlineMask * mix(0.55, 0.65, darkMode));

    // Ultra-crisp high-PPI Living Manga Halftone Screentone Dot Grid
    float grid = max(20.0, min(res.x, res.y) * 0.021);
    float2 cellCoord = fragCoord / grid;
    float2 cellUv = fract(cellCoord) - 0.5;
    float2 cellNorm = (floor(cellCoord) + 0.5) * grid / res;

    float wA = sin(cellNorm.x * 5.2 + t * 1.45 + cos(cellNorm.y * 4.4 - t * 1.05));
    float wB = cos(cellNorm.y * 6.0 - t * 1.15 + sin(cellNorm.x * 3.8 + t * 0.80));
    float field = clamp(0.5 + 0.28 * wA + 0.22 * wB, 0.0, 1.0);

    float dotR = mix(0.055, 0.20, field) + bodyMask * 0.065;
    float dotMask = 1.0 - smoothstep(dotR - 0.018, dotR + 0.014, length(cellUv));
    float dotAlpha = mix(0.22, 0.28, darkMode) * (0.48 + 0.52 * field + bodyMask * 0.35);
    color = mix(color, inkCol, dotMask * clamp(dotAlpha, 0.0, 0.42));

    return half4(color, 1.0);
}
"""

/**
 * Shared iOS 26 Liquid Glass OutlinedTextField colors for crystal-clear recessed glass wells.
 */
@Composable
fun glassTextFieldColors(): TextFieldColors {
    val glass = LocalGlassPalette.current
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = glass.inputFill,
        unfocusedContainerColor = glass.inputFill.copy(alpha = if (glass.isDark) 0.58f else 0.56f),
        disabledContainerColor = glass.inputFill.copy(alpha = 0.34f),
        focusedBorderColor = glass.fogBlue,
        unfocusedBorderColor = glass.rimTop.copy(alpha = if (glass.isDark) 0.35f else 0.82f),
        focusedLabelColor = glass.fogBlue,
        unfocusedLabelColor = glass.mutedInk,
        focusedTextColor = glass.carbonInk,
        unfocusedTextColor = glass.carbonInk,
        cursorColor = glass.fogBlue
    )
}

/**
 * Living iOS 26 GPU-accelerated fluid light canvas behind the entire workspace.
 * Uses native Android AGSL RuntimeShader on API 33+ (Android 13–16) with smooth Canvas fallback on older OS.
 */
@Composable
fun WorkspaceMeshBackground(
    activeSection: String,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val darkFraction by animateFloatAsState(
        targetValue = if (glass.isDark) 1f else 0f,
        animationSpec = tween(480, easing = FastOutSlowInEasing),
        label = "bgDarkFrac"
    )
    val targetOffset = when (activeSection) {
        "inbox" -> Offset(0.16f, -0.10f)
        "tasks" -> Offset(-0.14f, 0.12f)
        "calendar" -> Offset(0.14f, 0.11f)
        "plans" -> Offset(-0.16f, -0.10f)
        "insights" -> Offset(-0.10f, 0.15f)
        "profile" -> Offset(0.08f, -0.14f)
        else -> Offset(0f, 0f)
    }
    val shiftX by animateFloatAsState(
        targetValue = targetOffset.x,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 75f),
        label = "meshShiftX"
    )
    val shiftY by animateFloatAsState(
        targetValue = targetOffset.y,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 75f),
        label = "meshShiftY"
    )

    LiquidFluidWallpaperCanvas(
        shiftX = shiftX,
        shiftY = shiftY,
        darkFraction = darkFraction,
        intensity = 1.0f,
        modifier = modifier
    )
}

/**
 * Auth / Lock-screen style iOS 26 Fluid Light Field with slightly richer motion amplitude.
 */
@Composable
fun AuthFluidBackground(modifier: Modifier = Modifier) {
    val glass = LocalGlassPalette.current
    val darkFraction by animateFloatAsState(
        targetValue = if (glass.isDark) 1f else 0f,
        animationSpec = tween(480),
        label = "authDarkFrac"
    )
    LiquidFluidWallpaperCanvas(
        shiftX = 0.06f,
        shiftY = -0.04f,
        darkFraction = darkFraction,
        intensity = 1.25f,
        modifier = modifier
    )
}

@Composable
private fun LiquidFluidWallpaperCanvas(
    shiftX: Float,
    shiftY: Float,
    darkFraction: Float,
    intensity: Float,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    var elapsedSeconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val startNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                elapsedSeconds = ((now - startNanos) / 1_000_000_000.0).toFloat()
            }
        }
    }

    val runtimeShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(IOS_LIQUID_FLUID_AGSL) }.getOrNull()
        } else null
    }

    if (runtimeShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shaderBrush = remember(runtimeShader) { ShaderBrush(runtimeShader) }
        val inkColor = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
        val motifColors = remember {
            listOf(SakugaColors.Accent, SakugaColors.Line, Color(0xFFFFE77A), Color(0xFF7FE8A2), Color(0xFF74C9FF))
        }
        Canvas(modifier = modifier.fillMaxSize()) {
            runtimeShader.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
            runtimeShader.setFloatUniform("time", elapsedSeconds)
            runtimeShader.setFloatUniform("shift", shiftX, shiftY)
            runtimeShader.setFloatUniform("darkMode", darkFraction)
            runtimeShader.setFloatUniform("intensity", intensity)
            drawRect(brush = shaderBrush)

            // Drifting cel-shaded pop-art manga sparkles (✦ / ○ / △) matching Web Option A!
            val w = size.width
            val h = size.height
            val motifAlpha = if (glass.isDark) 0.42f else 0.62f
            for (i in 0 until 12) {
                val seedX = (i * 0.173f + 0.07f) % 1f
                val seedY = (i * 0.291f + 0.11f) % 1f
                val phase = i * 1.15f
                val spd = 0.008f + (i % 5) * 0.004f
                val px = ((seedX + sin(elapsedSeconds * 0.35f + phase) * 0.03f + 1f) % 1f) * w
                val py = ((seedY - elapsedSeconds * spd + 10f) % 1f) * h
                val sz = (7f + (i % 4) * 3.2f).dp.toPx() * (0.85f + 0.18f * sin(elapsedSeconds * 1.8f + phase))
                val col = motifColors[i % motifColors.size].copy(alpha = motifAlpha)
                val strokeCol = inkColor.copy(alpha = motifAlpha)
                when (i % 3) {
                    0 -> {
                        val star = Path().apply {
                            for (k in 0 until 8) {
                                val a = (k / 8f) * (2f * PI.toFloat())
                                val r = if (k % 2 == 0) sz else sz * 0.28f
                                val sx = px + cos(a) * r
                                val sy = py + sin(a) * r
                                if (k == 0) moveTo(sx, sy) else lineTo(sx, sy)
                            }
                            close()
                        }
                        drawPath(star, color = col)
                        drawPath(star, color = strokeCol, style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round))
                    }
                    1 -> {
                        drawCircle(color = strokeCol, radius = sz * 0.68f, center = Offset(px, py), style = Stroke(width = 1.5.dp.toPx()))
                        drawCircle(color = col, radius = sz * 0.22f, center = Offset(px - sz * 0.18f, py - sz * 0.18f))
                    }
                    else -> {
                        val tri = Path().apply {
                            moveTo(px, py - sz * 0.78f)
                            lineTo(px + sz * 0.72f, py + sz * 0.56f)
                            lineTo(px - sz * 0.72f, py + sz * 0.56f)
                            close()
                        }
                        drawPath(tri, color = col)
                        drawPath(tri, color = strokeCol, style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round))
                    }
                }
            }
        }
    } else {
        // Graceful Canvas fluid fallback for Android 8–12
        val canvasBg by animateColorAsState(glass.paperCanvas, tween(420), label = "canvasBg")
        val orb1 by animateColorAsState(glass.meshOrbPrimary, tween(420), label = "orb1")
        val orb2 by animateColorAsState(glass.meshOrbSecondary, tween(420), label = "orb2")
        val orbHi by animateColorAsState(glass.meshOrbHighlight, tween(420), label = "orbHi")
        Canvas(modifier = modifier.fillMaxSize().background(canvasBg)) {
            val w = size.width
            val h = size.height
            val diag = maxOf(w, h)
            val dx = cos(elapsedSeconds * 0.45f) * 0.04f
            val dy = sin(elapsedSeconds * 0.38f) * 0.035f
            val c1 = Offset(w * (0.18f + shiftX + dx), h * (0.76f + shiftY + dy))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orb1.copy(alpha = 0.56f), Color.Transparent),
                    center = c1,
                    radius = diag * 0.65f
                ),
                radius = diag * 0.65f,
                center = c1
            )
            val c2 = Offset(w * (0.82f - shiftX - dx), h * (0.34f - shiftY + dy))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orb2.copy(alpha = 0.52f), Color.Transparent),
                    center = c2,
                    radius = diag * 0.58f
                ),
                radius = diag * 0.58f,
                center = c2
            )
            val c3 = Offset(w * (0.50f + shiftX * 0.4f), h * (0.16f + shiftY * 0.4f))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(orbHi.copy(alpha = if (glass.isDark) 0.24f else 0.90f), Color.Transparent),
                    center = c3,
                    radius = diag * 0.56f
                ),
                radius = diag * 0.56f,
                center = c3
            )
            val silk = Path().apply {
                moveTo(-w * 0.06f, h * (0.56f + dy))
                cubicTo(w * 0.30f, h * (0.42f - dy), w * 0.64f, h * (0.28f + dx), w * 1.06f, h * 0.18f)
                lineTo(w * 1.06f, h * 0.40f)
                cubicTo(w * 0.64f, h * (0.50f + dx), w * 0.30f, h * (0.64f - dy), -w * 0.06f, h * (0.78f + dy))
                close()
            }
            drawPath(
                path = silk,
                brush = Brush.verticalGradient(
                    listOf(Color.Transparent, Color(0x78FFFFFF), Color(0x32436180), Color.Transparent)
                )
            )
        }
    }
}

/**
 * Core iOS 26 Liquid Glass optical modifier:
 * - Translucent tinted glass body letting the fluid light canvas breathe through
 * - Upper-left convex lens specular sheen + lower-right optical caustic bounce
 * - Opposing-corner prismatic specular rim (10:30 & 4:30 carved crystal gleam)
 * - Soft inset top-edge meniscus highlight
 */
@Composable
fun Modifier.iosLiquidGlassSurface(
    cornerRadius: Dp,
    fillColor: Color,
    elevation: Dp = 10.dp,
    pressGlow: Float = 0f
): Modifier {
    val glass = LocalGlassPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    val strokeColor = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
    val shadowOffsetDp = if (elevation >= 8.dp) 5.dp else 3.dp
    val borderW = if (elevation >= 8.dp) 2.4.dp else 2.dp

    return this
        .drawWithContent {
            val rPx = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f)
            val ox = shadowOffsetDp.toPx()
            val oy = (shadowOffsetDp + 1.dp).toPx()
            // Signature Sakuga solid cel-shaded lavender offset drop shadow
            drawRoundRect(
                color = glass.shadowTint,
                topLeft = Offset(ox, oy),
                size = size,
                cornerRadius = CornerRadius(rPx, rPx)
            )
            // Crisp comic card fill
            drawRoundRect(
                color = fillColor,
                size = size,
                cornerRadius = CornerRadius(rPx, rPx)
            )
            if (pressGlow > 0.01f) {
                drawRoundRect(
                    color = SakugaColors.Accent.copy(alpha = pressGlow * 0.16f),
                    size = size,
                    cornerRadius = CornerRadius(rPx, rPx)
                )
            }
            drawContent()
            // Crisp comic ink outline
            drawRoundRect(
                color = strokeColor,
                size = size,
                cornerRadius = CornerRadius(rPx, rPx),
                style = Stroke(width = borderW.toPx())
            )
        }
}

/**
 * Core iOS 26 Liquid Glass panel.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    strong: Boolean = false,
    cornerRadius: Dp = 26.dp,
    contentPadding: PaddingValues = PaddingValues(22.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val glass = LocalGlassPalette.current
    val baseFill = if (strong) glass.cardFillStrong else glass.cardFill

    Box(
        modifier = modifier.iosLiquidGlassSurface(
            cornerRadius = cornerRadius,
            fillColor = baseFill,
            elevation = if (glass.isDark) 12.dp else 9.dp
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

/**
 * Circular cel-shaded icon button powered by #1-266 Impact Button VFX (anticipation ticks + impact burst).
 */
@Composable
fun GlassIconCircleButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 40.dp
) {
    val glass = LocalGlassPalette.current
    val vfx = LocalSakugaVfx.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "circleBtnScale"
    )
    val pressGlow by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = tween(140),
        label = "circleBtnGlow"
    )
    LaunchedEffect(pressed) {
        if (pressed && enabled && bounds.width > 0f) {
            vfx.emitButtonTicks(bounds.center.x, bounds.top)
        }
    }

    Box(
        modifier = modifier
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .iosLiquidGlassSurface(
                cornerRadius = 999.dp,
                fillColor = glass.dockFill,
                elevation = if (glass.isDark) 8.dp else 5.dp,
                pressGlow = pressGlow
            )
            .clickable(enabled = enabled, interactionSource = interaction, indication = null) {
                if (bounds.width > 0f) {
                    vfx.emitButtonImpact(bounds.center.x, bounds.center.y, bounds.width / 2f, bounds.height / 2f, "咔！")
                }
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) glass.carbonInk else glass.mutedInk.copy(alpha = 0.45f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * #1-269 Slash Checkbox (斩击复选框): delegates directly to SakugaSlashCheckbox across the entire app!
 */
@Composable
fun GlassCircleCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    SakugaSlashCheckbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled
    )
}

/**
 * #1-266 Impact Button (冲击按钮): delegates directly to SakugaImpactButton across the entire app!
 */
@Composable
fun GlassPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    SakugaImpactButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        filledPrimary = true,
        content = content
    )
}

/**
 * #1-266 Impact Button (secondary variant): every secondary button across the app fires
 * anticipation ticks, cel-shaded squash-stretch rebound, and comic shards on release!
 */
@Composable
fun GlassSecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    SakugaImpactButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        sfxText = if (selected) "定！" else "哒！",
        filledPrimary = selected,
        content = content
    )
}

/**
 * Compact glass status/tag pill with crisp optical edge.
 */
@Composable
fun GlassBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: String = "neutral" // "neutral" | "success" | "warning" | "accent"
) {
    val glass = LocalGlassPalette.current
    val (bg, fg) = when (tone) {
        "success" -> glass.successBg to glass.successText
        "warning" -> glass.warningBg to glass.warningText
        "accent" -> (if (glass.isDark) Color(0x3E9FC2E8) else Color(0x9CE8F2FC)) to (if (glass.isDark) glass.carbonInk else glass.fogBlueHover)
        else -> (if (glass.isDark) Color(0x30FFFFFF) else Color(0x88FFFFFF)) to glass.mutedInk
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(0.9.dp, if (tone == "accent") glass.rimTop else fg.copy(alpha = 0.18f)),
        modifier = modifier
    ) {
        Text(
            text = text,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

/**
 * Standalone crystal glass brand signature pill (used on Auth screen & bootstrap).
 */
@Composable
fun BrandWordmark(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val glass = LocalGlassPalette.current
    val baseMod = modifier.iosLiquidGlassSurface(
        cornerRadius = 999.dp,
        fillColor = glass.dockFill,
        elevation = if (glass.isDark) 10.dp else 6.dp
    )
    val rowMod = if (onClick != null) baseMod.clickable(onClick = onClick) else baseMod

    Row(
        modifier = rowMod.padding(horizontal = if (compact) 11.dp else 15.dp, vertical = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.brand_mark),
            contentDescription = "拾序 LifePilot",
            modifier = Modifier.size(if (compact) 26.dp else 34.dp).clip(RoundedCornerShape(9.dp))
        )
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = "拾序",
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 16.sp else 19.sp,
                lineHeight = if (compact) 18.sp else 21.sp,
                letterSpacing = 0.6.sp,
                color = glass.carbonInk
            )
            if (!compact) {
                Text(
                    text = "LifePilot",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Medium,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    letterSpacing = 1.15.sp,
                    color = glass.mutedInk
                )
            }
        }
    }
}

/**
 * Floating iOS 26 Crystal Signature Pill + Living Optical AI Status Capsule.
 */
@Composable
fun FloatingBrandSignaturePill(
    avatarInitial: String,
    profileActive: Boolean,
    modeLabel: String,
    modeActive: Boolean,
    enabled: Boolean,
    onAvatarClick: () -> Unit,
    onBrandClick: () -> Unit,
    modifier: Modifier = Modifier,
    profileTagModifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val infinite = rememberInfiniteTransition(label = "aiPulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulseAlpha"
    )

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Living optical status pill
        Row(
            modifier = Modifier
                .iosLiquidGlassSurface(
                    cornerRadius = 999.dp,
                    fillColor = glass.dockFill,
                    elevation = 4.dp
                )
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .graphicsLayer { alpha = if (modeActive) pulseAlpha else 0.6f }
                    .clip(CircleShape)
                    .background(if (modeActive) glass.fogBlue else glass.mutedInk)
            )
            Text(
                text = modeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (modeActive) (if (glass.isDark) glass.carbonInk else glass.fogBlueHover) else glass.mutedInk,
                fontWeight = FontWeight.SemiBold
            )
        }

        // Main floating crystal signature capsule
        Row(
            modifier = Modifier
                .iosLiquidGlassSurface(
                    cornerRadius = 999.dp,
                    fillColor = glass.dockFill,
                    elevation = if (glass.isDark) 10.dp else 7.dp
                )
                .padding(start = 7.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = profileTagModifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            if (profileActive) listOf(glass.fogBlueHover, glass.fogBlue)
                            else listOf(Color(0xFF5A7CA0), glass.fogBlue)
                        )
                    )
                    .border(BorderStroke(1.dp, glass.rimTop.copy(alpha = 0.85f)), CircleShape)
                    .clickable(enabled = enabled, onClick = onAvatarClick),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = avatarInitial,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFF8FBFF),
                    fontWeight = FontWeight.Bold
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = enabled, onClick = onBrandClick)
                    .padding(horizontal = 2.dp, vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.brand_mark),
                    contentDescription = "拾序 LifePilot",
                    modifier = Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))
                )
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = "拾序",
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        lineHeight = 20.sp,
                        letterSpacing = 0.6.sp,
                        color = glass.carbonInk
                    )
                    Text(
                        text = "LifePilot",
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Medium,
                        fontSize = 9.5.sp,
                        lineHeight = 11.sp,
                        letterSpacing = 1.1.sp,
                        color = glass.mutedInk
                    )
                }
            }
        }
    }
}

/**
 * 5-dot Wave Loader matching Web auth-wait-dots.
 */
@Composable
fun WaveLoadingDots(color: Color = Color.White, modifier: Modifier = Modifier) {
    val infinite = rememberInfiniteTransition(label = "waveDots")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(5) { idx ->
            val offset by infinite.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1000, delayMillis = idx * 100, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot$idx"
            )
            Box(
                modifier = Modifier
                    .size(4.5.dp)
                    .graphicsLayer {
                        translationY = -offset * 6f
                        alpha = 0.5f + offset * 0.5f
                    }
                    .background(color, CircleShape)
            )
        }
    }
}

/**
 * #1-270 Storm Progress Bar (风暴进度条): delegates directly to SakugaStormProgress across the entire app!
 */
@Composable
fun AnimatedGlassProgress(
    progress: Float,
    modifier: Modifier = Modifier
) {
    SakugaStormProgress(progress = progress, modifier = modifier)
}

/**
 * iOS 26 Fluid Sliding Crystal Lens Segmented Control with elastic stretch.
 */
@Composable
fun GlassSegmentedSwitch(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val selectedIndex = options.indexOfFirst { it.first == selectedKey }.coerceAtLeast(0)
    val shape = RoundedCornerShape(999.dp)

    BoxWithConstraints(
        modifier = modifier
            .height(42.dp)
            .iosLiquidGlassSurface(cornerRadius = 999.dp, fillColor = glass.inputFill.copy(alpha = 0.56f), elevation = 3.dp)
            .padding(4.dp)
    ) {
        val segmentWidth = maxWidth / options.size.coerceAtLeast(1)
        val targetOffset = segmentWidth * selectedIndex
        val indicatorOffset by animateDpAsState(
            targetValue = targetOffset,
            animationSpec = spring(dampingRatio = 0.64f, stiffness = 360f),
            label = "segSlide"
        )
        val stretchFrac = (abs((indicatorOffset - targetOffset).value) / segmentWidth.value.coerceAtLeast(1f)).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .fillMaxHeight()
                .graphicsLayer {
                    scaleX = 1f + stretchFrac * 0.16f
                    scaleY = 1f - stretchFrac * 0.06f
                }
                .iosLiquidGlassSurface(
                    cornerRadius = 999.dp,
                    fillColor = glass.pillActiveFill,
                    elevation = 4.dp
                )
        )
        Row(modifier = Modifier.fillMaxSize()) {
            options.forEach { (key, label) ->
                val isSelected = key == selectedKey
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(shape)
                        .clickable(enabled = enabled) { onSelect(key) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Color.White else glass.mutedInk
                    )
                }
            }
        }
    }
}

data class DockNavItem(
    val key: String,
    val label: String,
    val icon: ImageVector
)

data class SidebarToolAction(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val activeDot: Boolean = false,
    val onClick: () -> Unit
)

/**
 * Unified single cel-shaded vertical sidebar capsule combining core navigation tabs (with #1-147 Gooey Trail)
 * and AI Copilot hairline tool entries inside one seamless container.
 */
@Composable
fun GlassUnifiedSidebar(
    items: List<DockNavItem>,
    activeKey: String,
    onSelect: (String) -> Unit,
    tools: List<SidebarToolAction>,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val activeIndex = items.indexOfFirst { it.key == activeKey }
    val itemHeight = 46.dp
    val itemGap = 2.dp
    val step = itemHeight + itemGap
    val targetY = if (activeIndex >= 0) step * activeIndex else 0.dp
    val pillOffsetY by animateDpAsState(
        targetValue = targetY,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 320f),
        label = "unifiedDockPillY"
    )
    val travelStretch = (abs((pillOffsetY - targetY).value) / step.value).coerceIn(0f, 1f)
    val infinite = rememberInfiniteTransition(label = "unifiedToolPulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "unifiedPulseAlpha"
    )

    Column(
        modifier = modifier
            .iosLiquidGlassSurface(
                cornerRadius = 999.dp,
                fillColor = glass.dockFill,
                elevation = if (glass.isDark) 14.dp else 10.dp
            )
            .padding(horizontal = 7.dp, vertical = 9.dp)
            .width(66.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (activeIndex >= 0) {
                SakugaGooeyTrailLayer(
                    leadOffsetDp = pillOffsetY,
                    targetOffsetDp = targetY,
                    vertical = true,
                    color = glass.pillActiveFill,
                    inkColor = glass.rimTop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .offset(y = pillOffsetY)
                        .fillMaxWidth()
                        .height(itemHeight)
                        .graphicsLayer {
                            scaleY = 1f + travelStretch * 0.25f
                            scaleX = 1f - travelStretch * 0.12f
                        }
                        .iosLiquidGlassSurface(
                            cornerRadius = 999.dp,
                            fillColor = glass.pillActiveFill,
                            elevation = if (glass.isDark) 6.dp else 5.dp,
                            pressGlow = travelStretch * 0.6f
                        )
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(itemGap)) {
                items.forEach { item ->
                    val selected = item.key == activeKey
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.12f else 1f,
                        animationSpec = spring(dampingRatio = 0.50f, stiffness = Spring.StiffnessMedium),
                        label = "unifiedIconScale"
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemHeight)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = enabled) { onSelect(item.key) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = if (selected) Color.White else glass.carbonInk.copy(alpha = 0.80f),
                            modifier = Modifier.size(19.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else glass.mutedInk,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            color = glass.hairline,
            thickness = 1.dp,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )

        tools.forEach { tool ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = enabled, onClick = tool.onClick),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Icon(
                            imageVector = tool.icon,
                            contentDescription = tool.label,
                            tint = if (tool.activeDot) glass.fogBlue else glass.carbonInk.copy(alpha = 0.80f),
                            modifier = Modifier.size(19.dp)
                        )
                        if (tool.activeDot) {
                            Box(
                                modifier = Modifier
                                    .offset(x = 3.dp, y = (-2).dp)
                                    .size(6.dp)
                                    .graphicsLayer { alpha = pulseAlpha }
                                    .clip(CircleShape)
                                    .background(Color(0xFF34C759))
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tool.label,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (tool.activeDot) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (tool.activeDot) glass.fogBlue else glass.mutedInk,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Secondary floating Liquid Glass AI Copilot tools capsule positioned below the main sidebar rail.
 * Keeps all core screens calm and uncluttered while making AI actions 1-tap away from anywhere.
 */
@Composable
fun GlassSidebarToolsRail(
    tools: List<SidebarToolAction>,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val infinite = rememberInfiniteTransition(label = "toolPulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "toolPulseAlpha"
    )

    Column(
        modifier = modifier
            .iosLiquidGlassSurface(
                cornerRadius = 999.dp,
                fillColor = glass.dockFill,
                elevation = if (glass.isDark) 13.dp else 9.dp
            )
            .padding(horizontal = 7.dp, vertical = 9.dp)
            .width(66.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        tools.forEach { tool ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = enabled, onClick = tool.onClick),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        Icon(
                            imageVector = tool.icon,
                            contentDescription = tool.label,
                            tint = if (tool.activeDot) glass.fogBlue else glass.carbonInk.copy(alpha = 0.76f),
                            modifier = Modifier.size(19.dp)
                        )
                        if (tool.activeDot) {
                            Box(
                                modifier = Modifier
                                    .offset(x = 3.dp, y = (-2).dp)
                                    .size(6.dp)
                                    .graphicsLayer { alpha = pulseAlpha }
                                    .clip(CircleShape)
                                    .background(Color(0xFF34C759))
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tool.label,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = if (tool.activeDot) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (tool.activeDot) glass.fogBlue else glass.mutedInk,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * iOS 26 Liquid Glass Floating Dock with Gelatinous Morphing Crystal Lens Droplet:
 * - Full crystal capsule rail (`999.dp`) with double-rim optical specular reflection
 * - Active droplet lens glides on an underdamped spring AND stretches fluidly along travel axis!
 */
@Composable
fun GlassFloatingDock(
    items: List<DockNavItem>,
    activeKey: String,
    onSelect: (String) -> Unit,
    enabled: Boolean,
    vertical: Boolean,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val activeIndex = items.indexOfFirst { it.key == activeKey }

    if (vertical) {
        val itemHeight = 48.dp
        val itemGap = 3.dp
        val step = itemHeight + itemGap
        val targetY = if (activeIndex >= 0) step * activeIndex else 0.dp
        val pillOffsetY by animateDpAsState(
            targetValue = targetY,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = 320f),
            label = "dockPillY"
        )
        // Fluid liquid surface-tension stretch while moving between slots
        val travelStretch = (abs((pillOffsetY - targetY).value) / step.value).coerceIn(0f, 1f)

        Box(
            modifier = modifier
                .iosLiquidGlassSurface(
                    cornerRadius = 999.dp,
                    fillColor = glass.dockFill,
                    elevation = if (glass.isDark) 14.dp else 10.dp
                )
                .padding(horizontal = 7.dp, vertical = 9.dp)
                .width(66.dp)
        ) {
            if (activeIndex >= 0) {
                // #1-147 Gooey Trail droplet following behind the active sakura capsule
                SakugaGooeyTrailLayer(
                    leadOffsetDp = pillOffsetY,
                    targetOffsetDp = targetY,
                    vertical = true,
                    color = glass.pillActiveFill,
                    inkColor = glass.rimTop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .offset(y = pillOffsetY)
                        .fillMaxWidth()
                        .height(itemHeight)
                        .graphicsLayer {
                            scaleY = 1f + travelStretch * 0.25f
                            scaleX = 1f - travelStretch * 0.12f
                        }
                        .iosLiquidGlassSurface(
                            cornerRadius = 999.dp,
                            fillColor = glass.pillActiveFill,
                            elevation = if (glass.isDark) 6.dp else 5.dp,
                            pressGlow = travelStretch * 0.6f
                        )
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(itemGap)) {
                items.forEach { item ->
                    val selected = item.key == activeKey
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.12f else 1f,
                        animationSpec = spring(dampingRatio = 0.50f, stiffness = Spring.StiffnessMedium),
                        label = "dockIconScale"
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemHeight)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = enabled) { onSelect(item.key) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = if (selected) Color.White else glass.carbonInk.copy(alpha = 0.78f),
                            modifier = Modifier.size(20.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else glass.mutedInk,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    } else {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .navigationBarsPadding()
                .iosLiquidGlassSurface(
                    cornerRadius = 999.dp,
                    fillColor = glass.dockFill,
                    elevation = if (glass.isDark) 16.dp else 11.dp
                )
                .padding(horizontal = 7.dp, vertical = 6.dp)
        ) {
            val slotWidth = maxWidth / items.size.coerceAtLeast(1)
            val targetX = if (activeIndex >= 0) slotWidth * activeIndex else 0.dp
            val pillOffsetX by animateDpAsState(
                targetValue = targetX,
                animationSpec = spring(dampingRatio = 0.62f, stiffness = 320f),
                label = "dockPillX"
            )
            val travelStretch = (abs((pillOffsetX - targetX).value) / slotWidth.value.coerceAtLeast(1f)).coerceIn(0f, 1f)

            if (activeIndex >= 0) {
                SakugaGooeyTrailLayer(
                    leadOffsetDp = pillOffsetX,
                    targetOffsetDp = targetX,
                    vertical = false,
                    color = glass.pillActiveFill,
                    inkColor = glass.rimTop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .offset(x = pillOffsetX)
                        .width(slotWidth)
                        .height(50.dp)
                        .graphicsLayer {
                            scaleX = 1f + travelStretch * 0.25f
                            scaleY = 1f - travelStretch * 0.12f
                        }
                        .iosLiquidGlassSurface(
                            cornerRadius = 999.dp,
                            fillColor = glass.pillActiveFill,
                            elevation = 5.dp,
                            pressGlow = travelStretch * 0.6f
                        )
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                items.forEach { item ->
                    val selected = item.key == activeKey
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.10f else 1f,
                        animationSpec = spring(dampingRatio = 0.50f, stiffness = Spring.StiffnessMedium),
                        label = "dockMobScale"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = enabled) { onSelect(item.key) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = if (selected) Color.White else glass.carbonInk.copy(alpha = 0.78f),
                            modifier = Modifier.size(20.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            fontSize = 10.sp,
                            lineHeight = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else glass.mutedInk,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
