package cn.shixu.lifepilot

/*
 * Motion Prompt #1 266–271 · Sakuga Interactive Controls
 * Implements:
 *   #1-266 Impact Button (冲击按钮)
 *   #1-267 Smear Toggle (涂抹开关)
 *   #1-268 Drag-Trail Slider (拖影滑块)
 *   #1-269 Slash Checkbox (斩击复选框)
 *   #1-270 Storm Progress Bar (风暴进度条)
 *   #1-271 Dash Toast (疾冲 Toast)
 * MIT License (c) 2026 Justin Finkelman · https://github.com/finktheartist/sakuga-vfx
 */

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

// =============================================================================
// #1-266: Impact Button (冲击按钮)
// =============================================================================

@Composable
fun SakugaImpactButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    sfxText: String = "砰！",
    filledPrimary: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val vfx = LocalSakugaVfx.current
    val glass = LocalGlassPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var releaseStartNanos by remember { mutableLongStateOf(0L) }
    var releaseClock by remember { mutableFloatStateOf(99f) }

    LaunchedEffect(pressed) {
        if (pressed && enabled && bounds.width > 0f) {
            vfx.emitButtonTicks(bounds.center.x, bounds.top)
        }
    }

    LaunchedEffect(releaseStartNanos) {
        if (releaseStartNanos == 0L) return@LaunchedEffect
        while (true) {
            withFrameNanos { frame ->
                releaseClock = (frame - releaseStartNanos) / 1_000_000_000f
            }
            if (releaseClock > 1.35f) break
        }
    }

    // Press anticipation squash: sy=0.78, sx=1.13
    val pressSx by animateFloatAsState(
        targetValue = if (pressed && enabled) 1.13f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 460f),
        label = "impPressSx"
    )
    val pressSy by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.78f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 460f),
        label = "impPressSy"
    )

    // Release impact bounce: invert 0.19s, tilt -5 deg, pop 1.24x -> tall 1.22x rebound at +0.20s
    val tRel = releaseClock
    val isInverted = tRel in 0f..0.19f
    val relSx = when {
        tRel < 0.20f -> sakugaSpring(tRel, 1.24f, 1f, 360f, 15f)
        tRel < 1.10f -> sakugaSpring(tRel - 0.20f, 0.88f, 1f, 340f, 15f)
        else -> 1f
    }
    val relSy = when {
        tRel < 0.20f -> sakugaSpring(tRel, 1.24f, 1f, 360f, 15f)
        tRel < 1.10f -> sakugaSpring(tRel - 0.20f, 1.22f, 1f, 340f, 15f)
        else -> 1f
    }
    val tiltDeg = if (tRel in 0f..0.48f) sakugaSpring(tRel, -5f, 0f, 380f, 15f) else 0f
    val okPop = when {
        tRel in 0.28f..1.05f -> skBack(skClamp((tRel - 0.28f) / 0.20f))
        tRel in 1.05f..1.30f -> 1f - skInn3(skClamp((tRel - 1.05f) / 0.25f))
        else -> 0f
    }

    val shape = RoundedCornerShape(15.dp)
    val ink = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val shade = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade
    val normalBg = when {
        filledPrimary -> if (glass.isDark) SakugaColors.Primary else SakugaColors.Ink
        else -> if (glass.isDark) SakugaColors.DarkCard else SakugaColors.Fill
    }
    val normalFg = when {
        filledPrimary -> Color.White
        else -> ink
    }
    val bgColor = if (isInverted) SakugaColors.Accent else normalBg
    val fgColor = if (isInverted) Color.White else normalFg

    val borderStrokeColor = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
    Box(
        modifier = modifier
            .onGloballyPositioned { coords -> bounds = coords.boundsInRoot() }
            .graphicsLayer {
                scaleX = pressSx * relSx
                scaleY = pressSy * relSy
                rotationZ = tiltDeg
                alpha = if (enabled) 1f else 0.45f
            }
            .heightIn(min = 44.dp)
            .drawWithContent {
                val rPx = 15.dp.toPx()
                if (!isInverted) {
                    drawRoundRect(
                        color = shade,
                        topLeft = Offset(5.dp.toPx(), 6.dp.toPx()),
                        size = size,
                        cornerRadius = CornerRadius(rPx, rPx)
                    )
                }
                drawRoundRect(
                    color = bgColor,
                    size = size,
                    cornerRadius = CornerRadius(rPx, rPx)
                )
                drawContent()
                drawRoundRect(
                    color = borderStrokeColor,
                    size = size,
                    cornerRadius = CornerRadius(rPx, rPx),
                    style = Stroke(width = 2.6.dp.toPx())
                )
            }
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null
            ) {
                releaseStartNanos = System.nanoTime()
                releaseClock = 0f
                if (bounds.width > 0f) {
                    vfx.emitButtonImpact(bounds.center.x, bounds.center.y, bounds.width / 2f, bounds.height / 2f, sfxText)
                }
                onClick()
            }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides fgColor,
            LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                content()
                if (okPop > 0.02f) {
                    Spacer(Modifier.width((8f * okPop).dp))
                    Canvas(modifier = Modifier.size((15f * okPop).dp)) {
                        val p = Path().apply {
                            moveTo(size.width * 0.12f, size.height * 0.52f)
                            lineTo(size.width * 0.42f, size.height * 0.82f)
                            lineTo(size.width * 0.90f, size.height * 0.18f)
                        }
                        drawPath(
                            p,
                            color = if (isInverted) Color.White else SakugaColors.Accent,
                            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
            }
        }
    }
}

// =============================================================================
// #1-267: Smear Toggle (涂抹开关)
// =============================================================================

@Composable
fun SakugaSmearToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val vfx = LocalSakugaVfx.current
    val glass = LocalGlassPalette.current
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var animStartNanos by remember { mutableLongStateOf(0L) }
    var targetChecked by remember { mutableStateOf(checked) }
    var animElapsed by remember { mutableFloatStateOf(99f) }

    LaunchedEffect(checked) {
        if (checked != targetChecked) {
            targetChecked = checked
            animStartNanos = System.nanoTime()
            animElapsed = 0f
        }
    }

    LaunchedEffect(animStartNanos) {
        if (animStartNanos == 0L) return@LaunchedEffect
        var impactEmitted = false
        while (true) {
            withFrameNanos { frame ->
                animElapsed = (frame - animStartNanos) / 1_000_000_000f
            }
            if (!impactEmitted && animElapsed >= 0.21f && bounds.width > 0f) {
                impactEmitted = true
                val hitX = if (targetChecked) bounds.right - bounds.height / 2f else bounds.left + bounds.height / 2f
                vfx.emitToggleImpact(hitX, bounds.center.y, targetChecked)
            }
            if (animElapsed > 0.95f) break
        }
    }

    val trackW = 74.dp
    val trackH = 38.dp
    val ink = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
    val shade = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade

    Box(
        modifier = modifier
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .padding(end = 4.dp, bottom = 5.dp)
            .size(trackW, trackH)
            .clickable(enabled = enabled) {
                val next = !checked
                targetChecked = next
                animStartNanos = System.nanoTime()
                animElapsed = 0f
                onCheckedChange(next)
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val rad = h / 2f
            val borderPx = 2.8.dp.toPx()

            // Offset lavender drop shadow
            drawRoundRect(
                color = shade,
                topLeft = Offset(4.dp.toPx(), 5.dp.toPx()),
                size = Size(w, h),
                cornerRadius = CornerRadius(rad, rad)
            )

            // Travel progress (0.22s acceleration smear)
            val travelT = skClamp(animElapsed / 0.22f)
            val travelEase = skInn3(travelT)
            val frac = if (animElapsed > 50f) {
                if (checked) 1f else 0f
            } else {
                if (targetChecked) travelEase else (1f - travelEase)
            }

            val knobR = h * 0.37f
            val minX = rad
            val maxX = w - rad
            val knobX = skMix(minX, maxX, frac)

            // Track clip: base + flooding violet fill + 0.5s white specular highlight band sweeping back
            val trackPath = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, w, h, CornerRadius(rad, rad)))
            }
            drawPath(trackPath, color = if (glass.isDark) SakugaColors.DarkCard else SakugaColors.Track)
            clipPath(trackPath) {
                val fillW = (knobX + knobR * 0.5f).coerceIn(0f, w)
                if (fillW > 2f) {
                    drawRect(color = SakugaColors.Primary, size = Size(fillW, h))
                }
                if (targetChecked && animElapsed in 0.22f..0.72f) {
                    val shineQ = (animElapsed - 0.22f) / 0.50f
                    val bandX = skMix(w, -w * 0.3f, skOut3(shineQ))
                    drawRect(
                        color = Color.White.copy(alpha = 0.55f * (1f - shineQ)),
                        topLeft = Offset(bandX, 0f),
                        size = Size(w * 0.22f, h)
                    )
                }
            }
            drawRoundRect(
                color = ink,
                size = Size(w, h),
                cornerRadius = CornerRadius(rad, rad),
                style = Stroke(width = borderPx)
            )

            // Knob smear teardrop during transit (0..0.22s), then impact squash (0.62 ON / 0.75 OFF) on spring(420, 14)
            val impactT = (animElapsed - 0.22f).coerceAtLeast(0f)
            val sx = when {
                animElapsed < 0.22f -> 1f + sin(travelT * PI.toFloat()) * 0.85f
                animElapsed < 0.90f -> sakugaSpring(impactT, if (targetChecked) 0.62f else 0.75f, 1f, 420f, 14f)
                else -> 1f
            }
            val sy = (1f / sqrt(sx.coerceAtLeast(0.45f))).coerceIn(0.7f, 1.32f)

            val rx = knobR * sx
            val ry = knobR * sy
            // Draw smear tail behind moving knob
            if (animElapsed < 0.22f && travelT in 0.08f..0.95f) {
                val dir = if (targetChecked) 1f else -1f
                val tailLen = sin(travelT * PI.toFloat()) * 24.dp.toPx()
                val smearPath = Path().apply {
                    moveTo(knobX - dir * tailLen, rad)
                    quadraticTo(knobX - dir * tailLen * 0.3f, rad - ry, knobX, rad - ry)
                    quadraticTo(knobX + dir * rx, rad - ry, knobX + dir * rx, rad)
                    quadraticTo(knobX + dir * rx, rad + ry, knobX, rad + ry)
                    quadraticTo(knobX - dir * tailLen * 0.3f, rad + ry, knobX - dir * tailLen, rad)
                    close()
                }
                drawPath(smearPath, color = Color.White)
                drawPath(smearPath, color = ink, style = Stroke(width = 2.4.dp.toPx(), join = StrokeJoin.Round))
            } else {
                drawOval(
                    color = SakugaColors.Shade,
                    topLeft = Offset(knobX - rx + 1.5.dp.toPx(), rad - ry + 2.dp.toPx()),
                    size = Size(rx * 2f, ry * 2f)
                )
                drawOval(
                    color = Color.White,
                    topLeft = Offset(knobX - rx, rad - ry),
                    size = Size(rx * 2f, ry * 2f)
                )
                drawOval(
                    color = ink,
                    topLeft = Offset(knobX - rx, rad - ry),
                    size = Size(rx * 2f, ry * 2f),
                    style = Stroke(width = 2.4.dp.toPx())
                )
            }
        }
    }
}

// =============================================================================
// #1-268: Drag-Trail Slider (拖影滑块)
// =============================================================================

@Composable
fun SakugaDragTrailSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..120f,
    step: Float = 5f,
    unitSuffix: String = "分",
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val vfx = LocalSakugaVfx.current
    val glass = LocalGlassPalette.current
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1f)
    val normalizedTarget = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    var bounds by remember { mutableStateOf(Rect.Zero) }
    var isDragging by remember { mutableStateOf(false) }
    var springPos by remember { mutableFloatStateOf(normalizedTarget) }
    var springVel by remember { mutableFloatStateOf(0f) }
    var lastEmitPos by remember { mutableFloatStateOf(normalizedTarget) }
    var lastDragDir by remember { mutableFloatStateOf(1f) }
    var sfxCooldown by remember { mutableLongStateOf(0L) }
    var particleSeed by remember { mutableFloatStateOf(1f) }

    // Real-time spring follower (k=420, d=30 matching #1-268!)
    LaunchedEffect(Unit) {
        var lastFrame = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - lastFrame) / 1_000_000_000f).coerceIn(0.001f, 0.032f)
                lastFrame = now
                // 4 substeps for rock-solid spring integration
                val subDt = dt / 4f
                repeat(4) {
                    val accel = -420f * (springPos - normalizedTarget) - 30f * springVel
                    springVel += accel * subDt
                    springPos += springVel * subDt
                }
                val speed = abs(springVel)
                if (speed > 0.35f && abs(springPos - lastEmitPos) >= 0.055f && bounds.width > 0f) {
                    val dirX = if (springVel >= 0f) 1f else -1f
                    lastDragDir = dirX
                    lastEmitPos = springPos
                    val px = bounds.left + bounds.width * springPos.coerceIn(0f, 1f)
                    val py = bounds.top + bounds.height * 0.72f
                    val withSfx = speed > 1.35f && (now - sfxCooldown) > 650_000_000L
                    if (withSfx) sfxCooldown = now
                    particleSeed += 1f
                    vfx.emitSliderTrail(px, py, dirX, particleSeed, withShard = (particleSeed.toInt() % 3 == 0), withSfx = withSfx)
                }
            }
        }
    }

    fun updateFromX(localX: Float, width: Float) {
        if (!enabled || width <= 0f) return
        val frac = (localX / width).coerceIn(0f, 1f)
        val raw = valueRange.start + frac * span
        val snapped = if (step > 0f) (round(raw / step) * step).coerceIn(valueRange.start, valueRange.endInclusive) else raw
        onValueChange(snapped)
    }

    val speed = abs(springVel)
    val stretchX = (1f + speed * 0.45f).coerceIn(1f, 2.35f)
    val squashY = 1f / sqrt(stretchX)
    val bubbleTiltDeg = (-springVel * 6.5f).coerceIn(-14f, 14f)
    val ink = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
    val shade = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .pointerInput(enabled) {
                detectTapGestures { offset ->
                    updateFromX(offset.x, size.width.toFloat())
                }
            }
            .pointerInput(enabled) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        updateFromX(offset.x, size.width.toFloat())
                    },
                    onDragEnd = {
                        isDragging = false
                        if (bounds.width > 0f) {
                            val px = bounds.left + bounds.width * springPos.coerceIn(0f, 1f)
                            val py = bounds.top + bounds.height * 0.72f
                            vfx.emitSliderRelease(px, py, lastDragDir)
                        }
                    },
                    onDragCancel = { isDragging = false },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        updateFromX(change.position.x, size.width.toFloat())
                    }
                )
            }
    ) {
        val density = LocalDensity.current
        // Floating tilted value bubble above knob
        val knobCenterFrac = springPos.coerceIn(0f, 1f)
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val bubbleW = 54.dp
            val maxOffset = (maxWidth - bubbleW).coerceAtLeast(0.dp)
            val bubbleX = maxOffset * knobCenterFrac
            Box(
                modifier = Modifier
                    .offset(x = bubbleX, y = 2.dp)
                    .width(bubbleW)
                    .height(26.dp)
                    .graphicsLayer { rotationZ = bubbleTiltDeg }
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isDragging) SakugaColors.Accent else SakugaColors.Ink)
                    .border(BorderStroke(2.dp, ink), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${value.toInt()}$unitSuffix",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }

        // Track + spring-stretched teardrop knob
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .align(Alignment.BottomCenter)
        ) {
            val w = size.width
            val midY = size.height / 2f
            val trackH = 14.dp.toPx()
            val trackR = trackH / 2f
            val knobR = 13.dp.toPx()
            val padX = knobR
            val usableW = (w - padX * 2f).coerceAtLeast(1f)
            val kx = padX + usableW * springPos.coerceIn(0f, 1f)

            // Offset lavender shadow under track
            drawRoundRect(
                color = shade,
                topLeft = Offset(padX + 3.dp.toPx(), midY - trackR + 4.dp.toPx()),
                size = Size(usableW, trackH),
                cornerRadius = CornerRadius(trackR, trackR)
            )
            // Base track
            drawRoundRect(
                color = if (glass.isDark) SakugaColors.DarkCard else SakugaColors.Track,
                topLeft = Offset(padX, midY - trackR),
                size = Size(usableW, trackH),
                cornerRadius = CornerRadius(trackR, trackR)
            )
            // Filled active track
            val fillW = (kx - padX).coerceIn(0f, usableW)
            if (fillW > 2f) {
                drawRoundRect(
                    color = SakugaColors.Primary,
                    topLeft = Offset(padX, midY - trackR),
                    size = Size(fillW, trackH),
                    cornerRadius = CornerRadius(trackR, trackR)
                )
            }
            drawRoundRect(
                color = ink,
                topLeft = Offset(padX, midY - trackR),
                size = Size(usableW, trackH),
                cornerRadius = CornerRadius(trackR, trackR),
                style = Stroke(width = 2.6.dp.toPx())
            )

            // Stretched knob
            val rx = knobR * stretchX
            val ry = knobR * squashY
            drawOval(
                color = shade,
                topLeft = Offset(kx - rx + 2.dp.toPx(), midY - ry + 3.dp.toPx()),
                size = Size(rx * 2f, ry * 2f)
            )
            drawOval(
                color = Color.White,
                topLeft = Offset(kx - rx, midY - ry),
                size = Size(rx * 2f, ry * 2f)
            )
            drawOval(
                color = ink,
                topLeft = Offset(kx - rx, midY - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(width = 2.8.dp.toPx())
            )
            // Inner sakura dot
            drawCircle(
                color = if (isDragging) SakugaColors.Accent else SakugaColors.Line,
                radius = 4.dp.toPx(),
                center = Offset(kx, midY)
            )
        }
    }
}

// =============================================================================
// #1-269: Slash Checkbox (斩击复选框)
// =============================================================================

@Composable
fun SakugaSlashCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val vfx = LocalSakugaVfx.current
    val glass = LocalGlassPalette.current
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var animStartNanos by remember { mutableLongStateOf(0L) }
    var animClock by remember { mutableFloatStateOf(99f) }
    var lastChecked by remember { mutableStateOf(checked) }

    LaunchedEffect(checked) {
        if (checked != lastChecked) {
            lastChecked = checked
            animStartNanos = System.nanoTime()
            animClock = 0f
        }
    }

    LaunchedEffect(animStartNanos) {
        if (animStartNanos == 0L) return@LaunchedEffect
        while (true) {
            withFrameNanos { frame ->
                animClock = (frame - animStartNanos) / 1_000_000_000f
            }
            if (animClock > 0.95f) break
        }
    }

    // #1-269 exact spring(t, 0.68, 1, k=600, d=13) + rotation (1 - scale) * 20 deg
    val boxScale = if (animClock < 0.85f) sakugaSpring(animClock, 0.68f, 1f, 600f, 13f) else 1f
    val boxRot = (1f - boxScale) * 20f
    // Checkmark draws in 0.24s after 0.08s delay; erases in 0.24s when unchecked
    val checkProgress = when {
        animClock > 50f -> if (checked) 1f else 0f
        checked -> skOut3(skClamp((animClock - 0.08f) / 0.24f))
        else -> 1f - skOut3(skClamp(animClock / 0.24f))
    }

    val ink = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
    val shade = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade

    Box(
        modifier = modifier
            .size(42.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) {
                val next = !checked
                lastChecked = next
                animStartNanos = System.nanoTime()
                animClock = 0f
                if (bounds.width > 0f) {
                    vfx.emitCheckboxSlash(bounds.center.x, bounds.center.y, next)
                }
                onCheckedChange(next)
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer {
                    scaleX = boxScale
                    scaleY = boxScale
                    rotationZ = boxRot
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = 7.dp.toPx()
                // Hard lavender comic shadow
                drawRoundRect(
                    color = shade,
                    topLeft = Offset(2.5.dp.toPx(), 3.dp.toPx()),
                    size = size,
                    cornerRadius = CornerRadius(r, r)
                )
                drawRoundRect(
                    color = if (checked) (if (glass.isDark) SakugaColors.DarkCard else Color.White) else (if (glass.isDark) SakugaColors.DarkCard else Color.White),
                    size = size,
                    cornerRadius = CornerRadius(r, r)
                )
                drawRoundRect(
                    color = ink,
                    size = size,
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 2.6.dp.toPx())
                )

                if (checkProgress > 0.01f) {
                    val p0 = Offset(size.width * 0.20f, size.height * 0.52f)
                    val p1 = Offset(size.width * 0.44f, size.height * 0.78f)
                    val p2 = Offset(size.width * 0.86f, size.height * 0.20f)
                    val path = Path().apply {
                        moveTo(p0.x, p0.y)
                        val seg1 = skClamp(checkProgress / 0.42f)
                        lineTo(skMix(p0.x, p1.x, seg1), skMix(p0.y, p1.y, seg1))
                        if (checkProgress > 0.42f) {
                            val seg2 = skClamp((checkProgress - 0.42f) / 0.58f)
                            lineTo(skMix(p1.x, p2.x, seg2), skMix(p1.y, p2.y, seg2))
                        }
                    }
                    drawPath(
                        path,
                        color = SakugaColors.Accent,
                        style = Stroke(width = 3.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
        }
    }
}

// =============================================================================
// #1-270: Storm Progress Bar (风暴进度条)
// =============================================================================

@Composable
fun SakugaStormProgress(
    progress: Float,
    modifier: Modifier = Modifier
) {
    val vfx = LocalSakugaVfx.current
    val glass = LocalGlassPalette.current
    val clamped = progress.coerceIn(0f, 1f)
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var prevCompleted by remember { mutableStateOf(clamped >= 0.999f) }

    val animProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 95f),
        label = "stormProg"
    )
    var elapsed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                elapsed = ((now - start) / 1_000_000_000.0).toFloat()
            }
        }
    }

    LaunchedEffect(clamped) {
        if (clamped >= 0.999f && !prevCompleted && bounds.width > 0f) {
            vfx.emitStormComplete(bounds.right - 18f, bounds.center.y)
        }
        prevCompleted = clamped >= 0.999f
    }

    val ink = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
    val shade = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val barH = 22.dp.toPx()
            val barTop = size.height - barH - 6.dp.toPx()
            val rad = barH / 2f
            val w = size.width - 8.dp.toPx()

            // Offset comic lavender shadow
            drawRoundRect(
                color = shade,
                topLeft = Offset(4.dp.toPx(), barTop + 4.dp.toPx()),
                size = Size(w, barH),
                cornerRadius = CornerRadius(rad, rad)
            )
            // Base bar
            val barPath = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, barTop, w, barTop + barH, CornerRadius(rad, rad)))
            }
            drawPath(barPath, color = if (glass.isDark) SakugaColors.DarkCard else Color.White)

            val fillW = (w * animProgress).coerceIn(0f, w)
            clipPath(barPath) {
                if (fillW > 2f) {
                    drawRect(
                        color = SakugaColors.Accent,
                        topLeft = Offset(0f, barTop),
                        size = Size(fillW, barH)
                    )
                    // Dual white specular highlight stripes (#1-270: 9px & 6px white highlights)
                    drawRect(
                        color = Color.White.copy(alpha = 0.52f),
                        topLeft = Offset(10.dp.toPx(), barTop + 3.dp.toPx()),
                        size = Size(min(fillW, 24.dp.toPx()), 4.dp.toPx())
                    )
                    drawRect(
                        color = Color.White.copy(alpha = 0.35f),
                        topLeft = Offset(40.dp.toPx(), barTop + 3.dp.toPx()),
                        size = Size(min((fillW - 40.dp.toPx()).coerceAtLeast(0f), 14.dp.toPx()), 3.dp.toPx())
                    )
                }
            }
            drawRoundRect(
                color = ink,
                topLeft = Offset(0f, barTop),
                size = Size(w, barH),
                cornerRadius = CornerRadius(rad, rad),
                style = Stroke(width = 3.dp.toPx())
            )

            // 5 floating pebbles near leading edge (#1-270)
            if (animProgress in 0.05f..0.98f) {
                val leadX = fillW
                for (i in 0 until 5) {
                    val px = w * (0.16f + i * 0.18f)
                    val dist = abs(px - leadX)
                    val lift = ((1f - dist / (34.dp.toPx())).coerceIn(0f, 1f)) * (10.dp.toPx() + sin(elapsed * 12f + i) * 2.dp.toPx())
                    if (lift > 1.dp.toPx()) {
                        drawCircle(
                            color = SakugaColors.Line,
                            radius = (2.6f + (i % 2) * 0.9f).dp.toPx(),
                            center = Offset(px, barTop + barH - lift)
                        )
                    }
                }
            }

            // 12-circle churning Storm Cloud riding the leading edge (#1-270: radius 10 + 25 * sqrt(p))
            if (animProgress in 0.03f..0.97f) {
                val cloudScale = (6f + 11f * sqrt(animProgress)) * density
                val cx = fillW.coerceIn(cloudScale * 0.6f, w - cloudScale * 0.5f)
                val cy = barTop + barH * 0.38f
                val circles = (0 until 12).map { i ->
                    val ang = (i / 12f) * TAU + elapsed * (2.4f + (i % 3) * 0.5f)
                    val dist = cloudScale * (0.32f + (i % 3) * 0.16f)
                    val r = cloudScale * (0.42f + 0.16f * sin(elapsed * 8f + i))
                    Triple(cx + cos(ang) * dist - (i % 2) * 2.dp.toPx(), cy + sin(ang) * dist * 0.68f, r)
                }
                drawSakugaBlob(circles, lwPx = 1.25f * density, lx = -0.6f, arcs = true)

                if (animProgress > 0.28f && abs(animProgress - clamped) > 0.015f) {
                    drawSakugaSfx(
                        t = 0.25f,
                        text = "轰隆隆",
                        x = cx.coerceIn(54.dp.toPx(), w - 54.dp.toPx()),
                        y = barTop - 12.dp.toPx(),
                        widthPx = 68.dp.toPx(),
                        rot = -0.06f,
                        life = 1.2f
                    )
                }
            }

            // Completion sakura check badge at right end
            if (animProgress >= 0.99f) {
                val badgeX = w - 16.dp.toPx()
                val badgeY = barTop + barH / 2f
                drawCircle(color = Color.White, radius = 9.dp.toPx(), center = Offset(badgeX, badgeY))
                drawCircle(color = ink, radius = 9.dp.toPx(), center = Offset(badgeX, badgeY), style = Stroke(width = 2.dp.toPx()))
                val ck = Path().apply {
                    moveTo(badgeX - 4.dp.toPx(), badgeY)
                    lineTo(badgeX - 1.dp.toPx(), badgeY + 3.5.dp.toPx())
                    lineTo(badgeX + 4.5.dp.toPx(), badgeY - 3.5.dp.toPx())
                }
                drawPath(ck, color = SakugaColors.Accent, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

// =============================================================================
// #1-271: Dash Toast (疾冲 Toast)
// =============================================================================

@Composable
fun SakugaDashToast(
    message: String?,
    isError: Boolean = false,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vfx = LocalSakugaVfx.current
    val glass = LocalGlassPalette.current
    var activeMessage by remember { mutableStateOf<String?>(null) }
    var startNanos by remember { mutableLongStateOf(0L) }
    var clock by remember { mutableFloatStateOf(0f) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var landedFired by remember { mutableStateOf(false) }
    var dismissFired by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        if (!message.isNullOrBlank()) {
            activeMessage = message
            startNanos = System.nanoTime()
            clock = 0f
            landedFired = false
            dismissFired = false
        }
    }

    val totalShow = if (isError) 2.6f else 1.6f
    LaunchedEffect(activeMessage, startNanos) {
        if (activeMessage == null || startNanos == 0L) return@LaunchedEffect
        while (true) {
            withFrameNanos { now ->
                clock = (now - startNanos) / 1_000_000_000f
            }
            if (!landedFired && clock >= 0.13f && bounds.width > 0f) {
                landedFired = true
                vfx.emitDashToast(bounds.left, bounds.right, bounds.center.y, bounds.bottom, isDismiss = false)
            }
            if (!dismissFired && clock >= totalShow && bounds.width > 0f) {
                dismissFired = true
                vfx.emitDashToast(bounds.left, bounds.right, bounds.center.y, bounds.bottom, isDismiss = true)
            }
            if (clock >= totalShow + 0.36f) {
                activeMessage = null
                onDismiss()
                break
            }
        }
    }

    val shown = activeMessage ?: return
    val density = LocalDensity.current
    // #1-271: Dash from -280dp on spring(280, 18), stretch horizontally up to 2.2x while rushing, shrink at totalShow on spring(500, 26)
    val dashOffsetDp = sakugaSpring(clock, -280f, 0f, 280f, 18f)
    val approxVel = abs(sakugaSpring(clock + 0.016f, -280f, 0f, 280f, 18f) - dashOffsetDp) / 0.016f
    val stretchX = (1f + (approxVel / 950f)).coerceIn(1f, 2.15f)
    val squashY = 1f / sqrt(stretchX)
    val exitScale = if (clock >= totalShow) {
        sakugaSpring(clock - totalShow, 1f, 0f, 500f, 26f).coerceIn(0f, 1.15f)
    } else 1f

    val shape = RoundedCornerShape(15.dp)
    val ink = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
    val shade = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade

    Box(
        modifier = modifier
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .graphicsLayer {
                translationX = with(density) { dashOffsetDp.dp.toPx() }
                scaleX = stretchX * exitScale
                scaleY = squashY * exitScale
            }
            .padding(end = 6.dp, bottom = 7.dp)
    ) {
        // Hard offset lavender comic shadow
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 6.dp, y = 7.dp)
                .clip(shape)
                .background(shade)
        )
        Row(
            modifier = Modifier
                .widthIn(min = 220.dp, max = 460.dp)
                .clip(shape)
                .background(if (glass.isDark) SakugaColors.DarkCard else Color.White)
                .border(BorderStroke(3.dp, if (isError) MaterialTheme.colorScheme.error else ink), shape)
                .clickable {
                    if (!dismissFired && bounds.width > 0f) {
                        dismissFired = true
                        vfx.emitDashToast(bounds.left, bounds.right, bounds.center.y, bounds.bottom, isDismiss = true)
                    }
                    activeMessage = null
                    onDismiss()
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (isError) MaterialTheme.colorScheme.error else SakugaColors.Accent)
                    .border(BorderStroke(2.dp, ink), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isError) "!" else "✓",
                    color = Color.White,
                    fontWeight = FontWeight.Black,
                    fontSize = 14.sp
                )
            }
            Text(
                text = shown,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontStyle = FontStyle.Italic
                ),
                color = if (glass.isDark) Color.White else SakugaColors.Ink
            )
        }
    }
}
