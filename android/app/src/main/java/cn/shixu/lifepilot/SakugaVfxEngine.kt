package cn.shixu.lifepilot

/*
 * Motion Prompt #1 266–271 · Sakuga VFX Kit (Anime-style UI effects)
 * Ported to Android Jetpack Compose Canvas from sakuga.js
 * MIT License (c) 2026 Justin Finkelman · https://github.com/finktheartist/sakuga-vfx
 * Catalog & Chinese localization: showheyohtaki/motion-prompt & sadjjk/motion-prompt-zh (MIT)
 */

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.*

object SakugaColors {
    val Fill = Color(0xFFFFFFFF)
    val Shade = Color(0xFFB8B3FF)
    val Line = Color(0xFF5A4FD8)
    val Accent = Color(0xFFFF5FA8)
    val Ink = Color(0xFF1D1A4A)
    val Track = Color(0xFFC9CBE0)
    val Primary = Color(0xFF8F8DF7)
    val Dim = Color(0xFF8580B0)
    val Paper = Color(0xFFF7F6FC)

    // Dark-mode companion manga palette
    val DarkPaper = Color(0xFF12102B)
    val DarkCard = Color(0xFF1B1842)
    val DarkShade = Color(0xFF3A337A)
    val DarkInk = Color(0xFFF7F6FC)
}

internal const val TAU = (Math.PI * 2.0).toFloat()

internal fun skClamp(v: Float, a: Float = 0f, b: Float = 1f): Float = v.coerceIn(a, b)
internal fun skMix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
internal fun skOut3(t: Float): Float {
    val inv = 1f - t
    return 1f - inv * inv * inv
}
internal fun skInn3(t: Float): Float = t * t * t
internal fun skBack(t: Float): Float {
    val u = t - 1f
    return 1f + 2.70158f * u * u * u + 1.70158f * u * u
}

internal fun skHash(i: Float): Float {
    val s = sin(i * 12.9898f + 78.233f) * 43758.5453f
    return s - floor(s)
}

internal class SkRng(private val seed: Float) {
    private var idx = 0
    fun next(a: Float, b: Float? = null): Float {
        val v = skHash(seed * 131.7f + (idx++) * 7.31f + 0.5f)
        return if (b == null) (v * 2f - 1f) * a else a + (b - a) * v
    }
}

/**
 * Exact analytical solution of Spring(k, d) from sakuga.js.
 */
fun sakugaSpring(t: Float, from: Float, to: Float, kk: Float = 300f, d: Float = 20f): Float {
    if (t <= 0f) return from
    val w0 = sqrt(kk)
    val z = d / (2f * w0)
    return if (z >= 1f) {
        to + (from - to) * exp(-w0 * t) * (1f + w0 * t)
    } else {
        val wd = w0 * sqrt(1f - z * z)
        to + (from - to) * exp(-z * w0 * t) * (cos(wd * t) + (z * w0 / wd) * sin(wd * t))
    }
}

// =============================================================================
// Full-screen Sakuga VFX Event Queue (prevents clipping on impact stars & SFX!)
// =============================================================================

sealed class SakugaVfxItem(
    val id: Long,
    val startNanos: Long,
    val durationSec: Float
) {
    class ImpactButtonRelease(
        id: Long,
        startNanos: Long,
        val cx: Float,
        val cy: Float,
        val halfW: Float,
        val halfH: Float,
        val sfxText: String = "砰！"
    ) : SakugaVfxItem(id, startNanos, 1.35f)

    class ButtonAnticipationTicks(
        id: Long,
        startNanos: Long,
        val cx: Float,
        val topY: Float
    ) : SakugaVfxItem(id, startNanos, 0.42f)

    class ToggleSmearImpact(
        id: Long,
        startNanos: Long,
        val cx: Float,
        val cy: Float,
        val turnedOn: Boolean
    ) : SakugaVfxItem(id, startNanos, 1.05f)

    class SliderTrailParticle(
        id: Long,
        startNanos: Long,
        val x: Float,
        val y: Float,
        val dirX: Float,
        val seed: Float,
        val withShard: Boolean,
        val withSfx: Boolean
    ) : SakugaVfxItem(id, startNanos, 0.95f)

    class SliderReleaseSlash(
        id: Long,
        startNanos: Long,
        val x: Float,
        val y: Float,
        val dirX: Float
    ) : SakugaVfxItem(id, startNanos, 1.15f)

    class CheckboxSlash(
        id: Long,
        startNanos: Long,
        val cx: Float,
        val cy: Float,
        val checked: Boolean
    ) : SakugaVfxItem(id, startNanos, 1.05f)

    class StormCompleteBurst(
        id: Long,
        startNanos: Long,
        val cx: Float,
        val cy: Float
    ) : SakugaVfxItem(id, startNanos, 1.30f)

    class DashToastImpact(
        id: Long,
        startNanos: Long,
        val leftX: Float,
        val rightX: Float,
        val cy: Float,
        val bottomY: Float,
        val isDismiss: Boolean = false
    ) : SakugaVfxItem(id, startNanos, 1.05f)
}

class SakugaVfxController {
    private var nextId = 1L
    val items = mutableStateListOf<SakugaVfxItem>()

    private fun push(item: SakugaVfxItem) {
        if (items.size > 36) items.removeAt(0)
        items.add(item)
    }

    fun emitButtonTicks(cx: Float, topY: Float) {
        push(SakugaVfxItem.ButtonAnticipationTicks(nextId++, System.nanoTime(), cx, topY))
    }

    fun emitButtonImpact(cx: Float, cy: Float, halfW: Float, halfH: Float, sfxText: String = "砰！") {
        push(SakugaVfxItem.ImpactButtonRelease(nextId++, System.nanoTime(), cx, cy, halfW, halfH, sfxText))
    }

    fun emitToggleImpact(cx: Float, cy: Float, turnedOn: Boolean) {
        push(SakugaVfxItem.ToggleSmearImpact(nextId++, System.nanoTime(), cx, cy, turnedOn))
    }

    fun emitSliderTrail(x: Float, y: Float, dirX: Float, seed: Float, withShard: Boolean, withSfx: Boolean) {
        push(SakugaVfxItem.SliderTrailParticle(nextId++, System.nanoTime(), x, y, dirX, seed, withShard, withSfx))
    }

    fun emitSliderRelease(x: Float, y: Float, dirX: Float) {
        push(SakugaVfxItem.SliderReleaseSlash(nextId++, System.nanoTime(), x, y, dirX))
    }

    fun emitCheckboxSlash(cx: Float, cy: Float, checked: Boolean) {
        push(SakugaVfxItem.CheckboxSlash(nextId++, System.nanoTime(), cx, cy, checked))
    }

    fun emitStormComplete(cx: Float, cy: Float) {
        push(SakugaVfxItem.StormCompleteBurst(nextId++, System.nanoTime(), cx, cy))
    }

    fun emitDashToast(leftX: Float, rightX: Float, cy: Float, bottomY: Float, isDismiss: Boolean = false) {
        push(SakugaVfxItem.DashToastImpact(nextId++, System.nanoTime(), leftX, rightX, cy, bottomY, isDismiss))
    }
}

val LocalSakugaVfx = staticCompositionLocalOf { SakugaVfxController() }

/**
 * Wraps the entire app root with a full-screen Sakuga VFX Canvas overlay (touch passthrough).
 */
@Composable
fun SakugaVfxStage(
    controller: SakugaVfxController = remember { SakugaVfxController() },
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalSakugaVfx provides controller) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()
            SakugaVfxOverlayCanvas(controller)
        }
    }
}

@Composable
private fun SakugaVfxOverlayCanvas(controller: SakugaVfxController) {
    var nowNanos by remember { mutableLongStateOf(System.nanoTime()) }
    val hasActive = controller.items.isNotEmpty()

    LaunchedEffect(hasActive) {
        while (controller.items.isNotEmpty()) {
            withFrameNanos { frame ->
                nowNanos = frame
                val iter = controller.items.iterator()
                while (iter.hasNext()) {
                    val item = iter.next()
                    val elapsed = (frame - item.startNanos) / 1_000_000_000f
                    if (elapsed > item.durationSec + 0.05f) {
                        iter.remove()
                    }
                }
            }
        }
    }

    if (!hasActive) return

    Canvas(modifier = Modifier.fillMaxSize()) {
        val frame = nowNanos
        val dpScale = density
        controller.items.forEach { item ->
            val t = ((frame - item.startNanos) / 1_000_000_000f).coerceAtLeast(0f)
            when (item) {
                is SakugaVfxItem.ButtonAnticipationTicks -> {
                    drawSakugaTicks(t, item.cx, item.topY - 6f * dpScale, n = 3, r = 10f * dpScale, len = 11f * dpScale, dir = -PI.toFloat() / 2f, life = 0.38f, fan = 0.45f)
                }
                is SakugaVfxItem.ImpactButtonRelease -> {
                    // #1-266 Impact star (17 spikes, r=88), 4 corner smoke puffs, 11 shards, 砰!, tremble arcs, 3 donuts
                    drawSakugaBurst(t, item.cx, item.cy, seed = (item.id % 97).toFloat(), r = 82f * dpScale, spikes = 17, life = 0.48f)
                    val dx = item.halfW * 0.78f
                    val dy = item.halfH * 0.72f
                    drawSakugaPuff(t, item.cx - dx, item.cy - dy, item.id + 1f, n = 4, size = 11f * dpScale, vx = -42f * dpScale, vy = -38f * dpScale, life = 0.72f)
                    drawSakugaPuff(t, item.cx + dx, item.cy - dy, item.id + 2f, n = 4, size = 11f * dpScale, vx = 42f * dpScale, vy = -38f * dpScale, life = 0.72f)
                    drawSakugaPuff(t, item.cx - dx, item.cy + dy, item.id + 3f, n = 4, size = 10f * dpScale, vx = -36f * dpScale, vy = 26f * dpScale, life = 0.68f)
                    drawSakugaPuff(t, item.cx + dx, item.cy + dy, item.id + 4f, n = 4, size = 10f * dpScale, vx = 36f * dpScale, vy = 26f * dpScale, life = 0.68f)
                    drawSakugaShards(t, item.cx, item.cy, item.id + 9f, n = 11, speed = 220f * dpScale, size = 5.5f * dpScale, life = 0.72f, dir = -PI.toFloat() / 2f, arc = TAU, grav = 420f * dpScale)
                    drawSakugaSfx(t, item.sfxText, item.cx + 10f * dpScale, item.cy - item.halfH - 34f * dpScale, widthPx = 96f * dpScale, rot = -0.14f, life = 0.88f, col = SakugaColors.Ink, edge = Color.White, dotted = false)
                    val t2 = t - 0.18f
                    if (t2 > 0f) {
                        drawSakugaWob(t2, item.cx - item.halfW - 10f * dpScale, item.cy, dir = -1f, r = 15f * dpScale, life = 0.42f)
                        drawSakugaWob(t2, item.cx + item.halfW + 10f * dpScale, item.cy, dir = 1f, r = 15f * dpScale, life = 0.42f)
                        drawSakugaDonut(t2, item.cx + item.halfW * 0.45f, item.cy - item.halfH, item.id + 21f, r = 18f * dpScale, vx = 26f * dpScale, vy = -54f * dpScale, life = 0.92f)
                        drawSakugaDonut(t2 - 0.06f, item.cx - item.halfW * 0.35f, item.cy - item.halfH, item.id + 22f, r = 12f * dpScale, vx = -22f * dpScale, vy = -44f * dpScale, life = 0.84f)
                        drawSakugaDonut(t2 - 0.12f, item.cx + 6f * dpScale, item.cy - item.halfH - 8f * dpScale, item.id + 23f, r = 8f * dpScale, vx = 12f * dpScale, vy = -38f * dpScale, life = 0.78f)
                    }
                    val tKira = t - 0.28f
                    if (tKira > 0f) {
                        drawSakugaKira(tKira, item.cx + item.halfW + 6f * dpScale, item.cy - item.halfH - 6f * dpScale, r = 11f * dpScale, life = 0.58f)
                    }
                }
                is SakugaVfxItem.ToggleSmearImpact -> {
                    if (item.turnedOn) {
                        // #1-267 ON: 11-spike burst r=46, splash crown h=34 + 7 droplets, 7 back speed lines, 5 shards, 啪!
                        drawSakugaBurst(t, item.cx, item.cy, item.id + 5f, r = 44f * dpScale, spikes = 11, life = 0.34f)
                        drawSakugaSplash(t, item.cx, item.cy - 14f * dpScale, item.id + 6f, w = 36f * dpScale, h = 30f * dpScale, life = 0.68f)
                        drawSakugaLines(t, item.cx - 12f * dpScale, item.cy, item.id + 7f, n = 7, dir = PI.toFloat(), len = 46f * dpScale, spread = 22f * dpScale, life = 0.32f)
                        drawSakugaShards(t, item.cx, item.cy, item.id + 8f, n = 5, speed = 175f * dpScale, size = 4.6f * dpScale, life = 0.65f, dir = -PI.toFloat() / 2f, arc = PI.toFloat(), grav = 400f * dpScale)
                        drawSakugaSfx(t, "啪！", item.cx + 8f * dpScale, item.cy - 40f * dpScale, widthPx = 78f * dpScale, rot = -0.12f, life = 0.82f)
                    } else {
                        // #1-267 OFF: small smoke puff
                        drawSakugaPuff(t, item.cx, item.cy, item.id + 10f, n = 4, size = 11f * dpScale, vx = -22f * dpScale, vy = -18f * dpScale, life = 0.65f)
                    }
                }
                is SakugaVfxItem.SliderTrailParticle -> {
                    drawSakugaPuff(t, item.x, item.y, item.seed, n = 4, size = 9.5f * dpScale, vx = -item.dirX * 32f * dpScale, vy = -14f * dpScale, life = 0.56f)
                    val backDir = if (item.dirX >= 0f) PI.toFloat() else 0f
                    drawSakugaLines(t, item.x, item.y, item.seed + 3f, n = 2, dir = backDir, len = 34f * dpScale, spread = 12f * dpScale, life = 0.24f)
                    if (item.withShard) {
                        drawSakugaShards(t, item.x, item.y, item.seed + 7f, n = 1, speed = 135f * dpScale, size = 4f * dpScale, life = 0.52f, dir = backDir - 0.35f, arc = 0.8f, grav = 320f * dpScale)
                    }
                    if (item.withSfx) {
                        drawSakugaSfx(t, "嗖——", item.x - item.dirX * 18f * dpScale, item.y - 34f * dpScale, widthPx = 92f * dpScale, rot = -0.08f, life = 0.72f)
                    }
                }
                is SakugaVfxItem.SliderReleaseSlash -> {
                    val ang = if (item.dirX >= 0f) -0.25f else (PI.toFloat() + 0.25f)
                    drawSakugaSlash(t, item.x + item.dirX * 14f * dpScale, item.y, len = 104f * dpScale, ang = ang, life = 0.44f, thick = 13f * dpScale, col = SakugaColors.Accent)
                    drawSakugaBurst(t, item.x + item.dirX * 10f * dpScale, item.y, item.id + 2f, r = 24f * dpScale, spikes = 9, life = 0.28f)
                    drawSakugaShards(t, item.x, item.y, item.id + 3f, n = 4, speed = 150f * dpScale, size = 4.2f * dpScale, life = 0.6f, dir = -PI.toFloat() / 2f, arc = PI.toFloat(), grav = 360f * dpScale)
                    val t2 = t - 0.28f
                    if (t2 > 0f) {
                        drawSakugaPuff(t2, item.x - item.dirX * 14f * dpScale, item.y, item.id + 4f, n = 4, size = 9f * dpScale, vx = -item.dirX * 18f * dpScale, vy = -16f * dpScale, life = 0.58f)
                        drawSakugaWob(t2, item.x + item.dirX * 18f * dpScale, item.y, dir = if (item.dirX >= 0f) 1f else -1f, r = 13f * dpScale, life = 0.4f)
                    }
                }
                is SakugaVfxItem.CheckboxSlash -> {
                    if (item.checked) {
                        // #1-269: 2 sweeping sakura crescents (150 & 110), 6 speed lines, 6 shards, dotted 唰!, kira sparkle at 0.38s
                        drawSakugaSlash(t, item.cx, item.cy, len = 108f * dpScale, ang = -0.58f, life = 0.48f, thick = 13f * dpScale, col = SakugaColors.Accent)
                        drawSakugaSlash(t - 0.05f, item.cx, item.cy, len = 82f * dpScale, ang = 2.45f, life = 0.52f, thick = 10f * dpScale, col = SakugaColors.Primary)
                        drawSakugaLines(t, item.cx, item.cy, item.id + 1f, n = 6, dir = -0.6f, len = 44f * dpScale, spread = 24f * dpScale, life = 0.32f)
                        drawSakugaShards(t, item.cx, item.cy, item.id + 2f, n = 6, speed = 165f * dpScale, size = 4.5f * dpScale, life = 0.65f, dir = -PI.toFloat() / 2f, arc = TAU, grav = 380f * dpScale)
                        drawSakugaSfx(t, "唰！", item.cx + 26f * dpScale, item.cy - 28f * dpScale, widthPx = 76f * dpScale, rot = -0.14f, life = 0.85f, dotted = true)
                        if (t > 0.36f) {
                            drawSakugaKira(t - 0.36f, item.cx + 22f * dpScale, item.cy - 16f * dpScale, r = 10f * dpScale, life = 0.55f)
                        }
                    } else {
                        drawSakugaPuff(t, item.cx, item.cy, item.id + 3f, n = 4, size = 10f * dpScale, vx = 0f, vy = -16f * dpScale, life = 0.58f)
                    }
                }
                is SakugaVfxItem.StormCompleteBurst -> {
                    // #1-270 100% completion: 15-spike r=92 star, 11 shards, 7 puffs, 砰!
                    drawSakugaBurst(t, item.cx, item.cy, item.id + 1f, r = 84f * dpScale, spikes = 15, life = 0.52f)
                    drawSakugaShards(t, item.cx, item.cy, item.id + 2f, n = 11, speed = 210f * dpScale, size = 5.5f * dpScale, life = 0.78f, dir = -PI.toFloat() / 2f, arc = TAU, grav = 420f * dpScale)
                    for (i in 0 until 7) {
                        val a = (i / 7f) * TAU
                        drawSakugaPuff(t, item.cx + cos(a) * 18f * dpScale, item.cy + sin(a) * 12f * dpScale, item.id + 10f + i, n = 4, size = 11f * dpScale, vx = cos(a) * 52f * dpScale, vy = sin(a) * 42f * dpScale - 16f * dpScale, life = 0.78f)
                    }
                    drawSakugaSfx(t, "砰！", item.cx, item.cy - 44f * dpScale, widthPx = 104f * dpScale, rot = -0.10f, life = 0.92f)
                    if (t > 0.2f) {
                        drawSakugaKira(t - 0.2f, item.cx + 42f * dpScale, item.cy - 22f * dpScale, r = 13f * dpScale, life = 0.6f)
                    }
                }
                is SakugaVfxItem.DashToastImpact -> {
                    if (item.isDismiss) {
                        drawSakugaPuff(t, (item.leftX + item.rightX) / 2f, item.cy, item.id + 1f, n = 5, size = 13f * dpScale, vx = 0f, vy = -18f * dpScale, life = 0.65f)
                    } else {
                        // #1-271 Landing: 9 speed lines shooting left, 3 dust puffs below, 4 shards, tremble arcs right, dotted 嗖!
                        drawSakugaLines(t, item.leftX, item.cy, item.id + 1f, n = 9, dir = PI.toFloat(), len = 56f * dpScale, spread = 24f * dpScale, life = 0.34f)
                        drawSakugaPuff(t, item.leftX + 18f * dpScale, item.bottomY, item.id + 2f, n = 4, size = 10f * dpScale, vx = -34f * dpScale, vy = -12f * dpScale, life = 0.65f)
                        drawSakugaPuff(t, (item.leftX + item.rightX) / 2f, item.bottomY, item.id + 3f, n = 4, size = 9f * dpScale, vx = -14f * dpScale, vy = -10f * dpScale, life = 0.60f)
                        drawSakugaPuff(t, item.rightX - 10f * dpScale, item.bottomY, item.id + 4f, n = 4, size = 11f * dpScale, vx = 18f * dpScale, vy = -16f * dpScale, life = 0.66f)
                        drawSakugaShards(t, item.rightX, item.cy, item.id + 5f, n = 4, speed = 155f * dpScale, size = 4.5f * dpScale, life = 0.62f, dir = -0.4f, arc = 1.4f, grav = 380f * dpScale)
                        drawSakugaWob(t, item.rightX + 12f * dpScale, item.cy, dir = 1f, r = 16f * dpScale, life = 0.45f)
                        drawSakugaSfx(t, "嗖！", item.leftX + 38f * dpScale, item.cy - 34f * dpScale, widthPx = 88f * dpScale, rot = -0.12f, life = 0.88f, dotted = true)
                    }
                }
            }
        }
    }
}

// =============================================================================
// Direct 1:1 Compose Canvas Ports of sakuga.js Cel-Shaded Drawing Primitives
// =============================================================================

internal fun DrawScope.drawSakugaShape(
    path: Path,
    lwPx: Float = 1.5f * density,
    offPx: Float = 3f * density,
    fill: Color = SakugaColors.Fill
) {
    drawPath(path, color = SakugaColors.Line, style = Stroke(width = lwPx * 2f, join = StrokeJoin.Round, cap = StrokeCap.Round))
    clipPath(path) {
        drawPath(path, color = SakugaColors.Shade)
        translate(left = -offPx * 0.7f, top = -offPx) {
            drawPath(path, color = fill)
        }
    }
}

internal fun DrawScope.drawSakugaBlob(
    circles: List<Triple<Float, Float, Float>>,
    lwPx: Float = 1.5f * density,
    lx: Float = -1f,
    arcs: Boolean = false
) {
    val p = Path()
    for ((x, y, r) in circles) {
        if (r > 0.5f) {
            p.addOval(Rect(x - r, y - r, x + r, y + r))
        }
    }
    if (p.isEmpty) return
    drawPath(p, color = SakugaColors.Line, style = Stroke(width = lwPx * 2f, join = StrokeJoin.Round))
    clipPath(p) {
        drawPath(p, color = SakugaColors.Shade)
        val r0 = circles.firstOrNull()?.third ?: (8f * density)
        translate(left = lx * r0 * 0.2f, top = -r0 * 0.26f) {
            drawPath(p, color = SakugaColors.Fill)
        }
        if (arcs) {
            for ((x, y, q) in circles) {
                if (q > 3f * density) {
                    drawArc(
                        color = SakugaColors.Line,
                        startAngle = -155f,
                        sweepAngle = 125f,
                        useCenter = false,
                        topLeft = Offset(x - q, y - q),
                        size = androidx.compose.ui.geometry.Size(q * 2f, q * 2f),
                        style = Stroke(width = lwPx * 0.75f, cap = StrokeCap.Round)
                    )
                }
            }
        }
    }
}

internal fun DrawScope.drawSakugaPuff(
    t: Float,
    x: Float,
    y: Float,
    seed: Float,
    n: Int = 5,
    size: Float = 13f * density,
    vx: Float = 0f,
    vy: Float = -18f * density,
    life: Float = 0.8f,
    spread: Float = 1f
) {
    val q = t / life
    if (q < 0f || q > 1f) return
    val rng = SkRng(seed)
    data class Lobe(val a: Float, val d: Float, val r: Float, val ph: Float, val sp: Float)
    val lobes = ArrayList<Lobe>(n + 1)
    lobes.add(Lobe(0f, 0f, size, 0f, 1f))
    for (i in 0 until n) {
        lobes.add(
            Lobe(
                a = (i.toFloat() / n) * TAU + rng.next(0.6f),
                d = rng.next(0.25f, 0.9f) * size * spread,
                r = rng.next(0.55f, 1f) * size,
                ph = rng.next(0f, TAU),
                sp = rng.next(0.6f, 1.3f)
            )
        )
    }
    val grow = skBack(skClamp(t / 0.22f))
    val die = 1f - skInn3(skClamp((q - 0.55f) / 0.45f))
    val o = skOut3(q)
    val px = x + vx * o * life
    val py = y + vy * o * life
    val cs = lobes.map { l ->
        val ang = l.a + t * 0.9f * l.sp
        Triple(
            px + cos(ang) * l.d * (0.5f + o * 0.9f),
            py + sin(ang) * l.d * (0.5f + o * 0.9f) - o * 5f * density * l.sp,
            (l.r * grow * die * (1f + sin(t * 9f + l.ph) * 0.05f)).coerceAtLeast(0f)
        )
    }
    drawSakugaBlob(cs, lwPx = 1.4f * density, lx = 0.5f, arcs = true)
}

internal fun DrawScope.drawSakugaBurst(
    t: Float,
    x: Float,
    y: Float,
    seed: Float,
    r: Float = 44f * density,
    spikes: Int = 13,
    life: Float = 0.34f
) {
    val q = t / life
    if (q < 0f || q > 1f) return
    val rng = SkRng(seed)
    val j = FloatArray(spikes * 2) { i ->
        if (i % 2 == 1) rng.next(0.34f, 0.5f) else rng.next(0.75f, 1.15f)
    }
    val rot = rng.next(0f, TAU)
    data class Pin(val a: Float, val l: Float, val w: Float)
    val pins = List(8) { i -> Pin(i / 8f * TAU + rng.next(0.5f), rng.next(1.25f, 1.75f), rng.next(0.03f, 0.055f)) }

    fun makeStar(S: Float, turn: Float, inner: Float): Path {
        val p = Path()
        for (i in j.indices) {
            val a = rot + turn + (i.toFloat() / j.size) * TAU
            val d = S * (if (i % 2 == 1) j[i] * inner else j[i])
            val px = x + cos(a) * d
            val py = y + sin(a) * d
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        p.close()
        return p
    }

    val S = r * skOut3(skClamp(q / 0.3f))
    val hollow = 1f + skInn3(skClamp((q - 0.35f) / 0.65f)) * 1.3f
    val r0 = S * 0.6f * min(1.9f, hollow)

    val pinPath = Path()
    for (pin in pins) {
        val l = S * pin.l
        if (l <= r0) continue
        pinPath.moveTo(x + cos(pin.a - pin.w) * r0, y + sin(pin.a - pin.w) * r0)
        pinPath.lineTo(x + cos(pin.a) * l, y + sin(pin.a) * l)
        pinPath.lineTo(x + cos(pin.a + pin.w) * r0, y + sin(pin.a + pin.w) * r0)
        pinPath.close()
    }
    drawPath(pinPath, color = SakugaColors.Accent)

    val big = makeStar(S * 1.16f, 0.19f, hollow)
    drawPath(big, color = SakugaColors.Shade)
    drawPath(big, color = SakugaColors.Line, style = Stroke(width = 1.2f * density, join = StrokeJoin.Round))
    drawSakugaShape(makeStar(S * 0.84f, 0f, hollow), lwPx = 1.4f * density, offPx = 3f * density)
}

internal fun DrawScope.drawSakugaShards(
    t: Float,
    x: Float,
    y: Float,
    seed: Float,
    n: Int = 7,
    speed: Float = 190f * density,
    size: Float = 5f * density,
    life: Float = 0.75f,
    dir: Float = -PI.toFloat() / 2f,
    arc: Float = PI.toFloat(),
    grav: Float = 420f * density
) {
    val rng = SkRng(seed)
    val basePts = arrayOf(
        -1.4f to 0.1f, -0.6f to -0.7f, 1.2f to -0.45f, 1.5f to 0.15f, 0.4f to 0.75f
    )
    for (i in 0 until n) {
        val a = dir + rng.next(arc / 2f)
        val v = speed * rng.next(0.5f, 1.15f)
        val s = size * rng.next(0.6f, 1.4f)
        val spin = rng.next(7f)
        val li = life * rng.next(0.7f, 1f)
        val pts = basePts.map { (px, py) -> (px * rng.next(0.8f, 1.2f)) to (py * rng.next(0.8f, 1.2f)) }
        val q = t / li
        if (q < 0f || q > 1f) continue
        val px = x + cos(a) * v * t
        val py = y + sin(a) * v * t + grav * t * t
        val sc = s * (1f - skInn3(skClamp((q - 0.6f) / 0.4f)))
        if (sc < 0.8f) continue
        translate(px, py) {
            rotate(degrees = ((spin * t + a) * 180f / PI.toFloat()), pivot = Offset.Zero) {
                val p = Path()
                pts.forEachIndexed { idx, (u, w) ->
                    if (idx == 0) p.moveTo(u * sc, w * sc) else p.lineTo(u * sc, w * sc)
                }
                p.close()
                drawSakugaShape(p, lwPx = 1.1f * density, offPx = sc * 0.45f)
                if (sc > 2.5f * density) {
                    drawLine(
                        color = SakugaColors.Line,
                        start = Offset(pts[1].first * sc, pts[1].second * sc),
                        end = Offset(pts[4].first * sc, pts[4].second * sc),
                        strokeWidth = 0.9f * density
                    )
                }
            }
        }
    }
}

internal fun DrawScope.drawSakugaTicks(
    t: Float,
    x: Float,
    y: Float,
    n: Int = 3,
    r: Float = 16f * density,
    len: Float = 9f * density,
    dir: Float = -0.9f,
    life: Float = 0.4f,
    fan: Float = 0.42f
) {
    val q = t / life
    if (q < 0f || q > 1f) return
    val a = skOut3(skClamp(q / 0.5f))
    val b = skInn3(skClamp((q - 0.4f) / 0.6f))
    val p = Path()
    for (i in 0 until n) {
        val an = dir + (i - (n - 1) / 2f) * fan
        val r0 = r + len * b * 1.25f
        val r1 = r + len * a * 1.25f
        val hw = 0.07f + 2.2f * density / (r1 + 8f * density)
        if (r1 - r0 < 0.6f) continue
        p.moveTo(x + cos(an) * r0, y + sin(an) * r0)
        p.lineTo(x + cos(an - hw) * r1, y + sin(an - hw) * r1)
        p.lineTo(x + cos(an + hw) * r1, y + sin(an + hw) * r1)
        p.close()
    }
    drawPath(p, color = SakugaColors.Accent)
}

internal fun DrawScope.drawSakugaDonut(
    t: Float,
    x: Float,
    y: Float,
    seed: Float,
    r: Float = 20f * density,
    vx: Float = 30f * density,
    vy: Float = -50f * density,
    life: Float = 1f,
    tilt: Float = -0.25f
) {
    val q = t / life
    if (q < 0f || q > 1f) return
    val ph = skHash(seed + 0.37f) * TAU
    val s = skBack(skClamp(t / 0.22f)) * (1f - skInn3(skClamp((q - 0.6f) / 0.4f)))
    if (s < 0.03f) return
    val px = x + vx * skOut3(q) * life
    val py = y + vy * skOut3(q) * life
    val hole = 0.42f + 0.22f * q
    val ct = cos(tilt)
    val st = sin(tilt)
    val p = Path().apply { fillType = PathFillType.EvenOdd }
    for ((m, bump) in listOf(1f to 0.09f, hole to 0.05f)) {
        for (i in 0..40) {
            val a = i / 40f * TAU
            val d = r * s * m * (1f + bump * sin(a * 9f + ph + t * 2f))
            val ex = cos(a) * d
            val ey = sin(a) * d * 0.52f
            val rx = px + ex * ct - ey * st
            val ry = py + ex * st + ey * ct
            if (i == 0) p.moveTo(rx, ry) else p.lineTo(rx, ry)
        }
        p.close()
    }
    drawPath(p, color = SakugaColors.Line, style = Stroke(width = 2.6f * density, join = StrokeJoin.Round))
    clipPath(p) {
        drawPath(p, color = SakugaColors.Shade)
        translate(left = r * 0.06f, top = -r * 0.2f) {
            drawPath(p, color = SakugaColors.Fill)
        }
    }
}

internal fun DrawScope.drawSakugaWob(
    t: Float,
    x: Float,
    y: Float,
    dir: Float = 1f,
    r: Float = 16f * density,
    life: Float = 0.45f
) {
    val q = t / life
    if (q < 0f || q > 1f) return
    val lw = 2.2f * density * (1f - q)
    if (lw < 0.3f) return
    val startDeg = if (dir > 0f) -26f else 154f
    for (d in listOf(0f, 7f * density)) {
        val q2 = r + d + skOut3(q) * 8f * density
        val cx = x - dir * r
        drawArc(
            color = SakugaColors.Line,
            startAngle = startDeg,
            sweepAngle = 52f,
            useCenter = false,
            topLeft = Offset(cx - q2, y - q2),
            size = androidx.compose.ui.geometry.Size(q2 * 2f, q2 * 2f),
            style = Stroke(width = lw, cap = StrokeCap.Round)
        )
    }
}

internal fun DrawScope.drawSakugaKira(
    t: Float,
    x: Float,
    y: Float,
    r: Float = 9f * density,
    life: Float = 0.6f
) {
    val q = t / life
    if (q < 0f || q > 1f) return
    val s = r * sin(q * PI.toFloat()).coerceAtLeast(0f).pow(0.6f)
    if (s < 0.8f) return
    val c = s * 0.16f
    translate(x, y) {
        rotate(degrees = sin(t * 3f) * 12f, pivot = Offset.Zero) {
            val p = Path().apply {
                moveTo(0f, -s)
                quadraticTo(c, -c, s * 0.7f, 0f)
                quadraticTo(c, c, 0f, s)
                quadraticTo(-c, c, -s * 0.7f, 0f)
                quadraticTo(-c, -c, 0f, -s)
                close()
            }
            drawPath(p, color = SakugaColors.Fill)
            drawPath(p, color = SakugaColors.Accent, style = Stroke(width = 2f * density, join = StrokeJoin.Round))
        }
    }
}

internal fun DrawScope.drawSakugaLines(
    t: Float,
    x: Float,
    y: Float,
    seed: Float,
    n: Int = 7,
    dir: Float = PI.toFloat(),
    len: Float = 46f * density,
    spread: Float = 26f * density,
    life: Float = 0.3f
) {
    if (t < 0f || t > life) return
    val rng = SkRng(seed)
    for (i in 0 until n) {
        val o = rng.next(spread)
        val l = len * rng.next(0.5f, 1.3f)
        val d = rng.next(0f, 0.25f)
        val lw = rng.next(1f, 2.6f) * density
        val kk = skClamp((t / life - d) / (1f - d))
        val a = skOut3(kk)
        val b = skInn3(kk)
        val px = x - sin(dir) * o
        val py = y + cos(dir) * o
        if (kk <= 0f || lw * (1f - b) < 0.2f) continue
        drawLine(
            color = SakugaColors.Line,
            start = Offset(px + cos(dir) * l * b * 1.4f, py + sin(dir) * l * b * 1.4f),
            end = Offset(px + cos(dir) * l * (0.2f + a * 1.2f), py + sin(dir) * l * (0.2f + a * 1.2f)),
            strokeWidth = lw * (1f - b),
            cap = StrokeCap.Round
        )
    }
}

internal fun DrawScope.drawSakugaSlash(
    t: Float,
    x: Float,
    y: Float,
    len: Float = 110f * density,
    ang: Float = -0.5f,
    life: Float = 0.42f,
    thick: Float = 15f * density,
    col: Color = SakugaColors.Accent
) {
    val q = t / life
    if (q < 0f || q > 1f) return
    val rad = len * 0.9f
    val cx = x - cos(ang - PI.toFloat() / 2f) * rad * 0.86f
    val cy = y - sin(ang - PI.toFloat() / 2f) * rad * 0.86f
    val a0 = ang - PI.toFloat() / 2f - 0.62f
    val sweep = 1.24f
    val head = skOut3(skClamp(q / 0.42f))
    val tail = skInn3(skClamp((q - 0.22f) / 0.78f))
    if (head - tail < 0.01f) return

    fun buildCres(T: Float): Path {
        val p = Path()
        val steps = 22
        for (i in 0..steps) {
            val a = a0 + sweep * skMix(tail, head, i.toFloat() / steps)
            val px = cx + cos(a) * rad
            val py = cy + sin(a) * rad
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        for (i in steps downTo 0) {
            val a = a0 + sweep * skMix(tail, head, i.toFloat() / steps)
            val rInner = rad - T * sin(i.toFloat() / steps * PI.toFloat()).coerceAtLeast(0f).pow(0.7f)
            p.lineTo(cx + cos(a) * rInner, cy + sin(a) * rInner)
        }
        p.close()
        return p
    }

    val outer = buildCres(thick)
    drawPath(outer, color = col)
    drawPath(buildCres(thick * 0.42f), color = SakugaColors.Fill)
    drawPath(outer, color = SakugaColors.Line, style = Stroke(width = 1.3f * density, join = StrokeJoin.Round))
}

internal fun DrawScope.drawSakugaSplash(
    t: Float,
    x: Float,
    y: Float,
    seed: Float,
    w: Float = 34f * density,
    h: Float = 26f * density,
    life: Float = 0.7f
) {
    if (t < 0f) return
    val rng = SkRng(seed)
    val n = 7
    data class Tongue(val s: Float, val h: Float, val lean: Float, val d: Float)
    val ts = List(n) { i ->
        val s = i.toFloat() / (n - 1) - 0.5f
        Tongue(s, h * rng.next(0.55f, 1.1f) * (1f - abs(s) * 0.7f), rng.next(0.4f), rng.next(0f, 0.14f))
    }
    val q = t / life
    if (q <= 1f) {
        val p = Path()
        val tips = mutableListOf<Triple<Float, Float, Float>>()
        p.moveTo(x - w * 0.62f, y)
        for (o in ts) {
            val kk = skClamp((q - o.d) / 0.8f)
            val up = sin(kk * PI.toFloat()) * o.h * (1f - kk * 0.25f)
            val bx = x + o.s * w
            val half = w / n * 0.62f
            val tx = bx + (o.s * 1.6f + o.lean) * up * 0.5f
            tips.add(Triple(tx, y - up, up))
            p.quadraticTo(bx - half, y - up * 0.25f, tx, y - up)
            p.quadraticTo(bx + half * 0.5f, y - up * 0.3f, bx + half, y)
        }
        p.lineTo(x + w * 0.62f, y)
        p.close()
        drawPath(p, color = SakugaColors.Line, style = Stroke(width = 2.6f * density, join = StrokeJoin.Round))
        drawPath(p, color = SakugaColors.Shade)
        clipPath(p) {
            for ((tx, ty, up) in tips) {
                if (up > 4f * density) {
                    val rx = up * 0.2f + 1.4f * density
                    val ry = up * 0.34f
                    drawOval(
                        color = SakugaColors.Fill,
                        topLeft = Offset(tx - rx, ty + up * 0.2f - ry),
                        size = androidx.compose.ui.geometry.Size(rx * 2f, ry * 2f)
                    )
                }
            }
        }
    }
    for (i in 0 until 7) {
        val a = -PI.toFloat() / 2f + rng.next(1.1f)
        val v = rng.next(100f, 210f) * density
        val r0 = rng.next(2f, 4f) * density
        val li = life * rng.next(0.8f, 1.15f)
        val kq = t / li
        if (kq > 1f) continue
        val rad = r0 * (1f - skInn3(skClamp((kq - 0.6f) / 0.4f)))
        if (rad < 0.6f) continue
        val px = x + cos(a) * v * t
        val py = y - 6f * density + sin(a) * v * t + 520f * density * t * t
        val an = atan2(sin(a) * v + 1040f * density * t, cos(a) * v)
        translate(px, py) {
            rotate(degrees = an * 180f / PI.toFloat(), pivot = Offset.Zero) {
                val d = Path().apply {
                    moveTo(-rad * 2.4f, 0f)
                    quadraticTo(-rad * 0.6f, -rad * 1.05f, rad * 0.5f, -rad * 0.9f)
                    quadraticTo(rad * 1.25f, 0f, rad * 0.5f, rad * 0.9f)
                    quadraticTo(-rad * 0.6f, rad * 1.05f, -rad * 2.4f, 0f)
                    close()
                }
                drawSakugaShape(d, lwPx = 1.1f * density, offPx = rad * 0.4f)
            }
        }
    }
}

/**
 * Bold manga onomatopoeia SFX text (砰！ / 啪！ / 唰！ / 嗖—— / 轰隆隆 / 嗖！)
 * Matches sakuga.js spring(t, 0.2, 1, 520, 17) bounce-in, micro-jitter, thick outline, and optional comic halftone feel.
 */
internal fun DrawScope.drawSakugaSfx(
    t: Float,
    text: String,
    x: Float,
    y: Float,
    widthPx: Float = 100f * density,
    rot: Float = -0.14f,
    life: Float = 0.92f,
    col: Color = SakugaColors.Ink,
    edge: Color = Color.White,
    dotted: Boolean = false
) {
    val q = t / life
    if (q < 0f || q > 1f) return
    val sc = sakugaSpring(t, 0.2f, 1f, 520f, 17f) * (1f - skInn3(skClamp((q - 0.86f) / 0.14f)))
    if (sc <= 0.02f) return

    val nc = drawContext.canvas.nativeCanvas
    nc.save()
    val jx = sin(t * 31f) * 0.8f * density
    val jy = cos(t * 27f) * 0.8f * density
    nc.translate(x + jx, y + jy)
    nc.rotate((rot + sin(t * 6f) * 0.03f) * 180f / PI.toFloat())
    nc.scale(sc, sc)

    val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        textSize = 100f
        textAlign = Paint.Align.CENTER
    }
    val measured = probe.measureText(text).coerceAtLeast(1f)
    val fontSize = (100f * widthPx / measured).coerceIn(18f * density, 54f * density)

    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        textSize = fontSize
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeWidth = fontSize * 0.19f
        color = (if (dotted) SakugaColors.Ink else edge).toArgb()
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        textSize = fontSize
        textAlign = Paint.Align.CENTER
        style = Paint.Style.FILL
        color = (if (dotted) SakugaColors.Accent else col).toArgb()
    }

    val baseline = -(strokePaint.ascent() + strokePaint.descent()) / 2f
    if (dotted) {
        // Manga white shadow halo + dark ink border + vibrant sakura/lavender comic fill
        val outerHalo = Paint(strokePaint).apply {
            color = Color.White.toArgb()
            strokeWidth = fontSize * 0.28f
        }
        nc.drawText(text, 0f, baseline, outerHalo)
    }
    nc.drawText(text, 0f, baseline, strokePaint)
    nc.drawText(text, 0f, baseline, fillPaint)
    nc.restore()
}
