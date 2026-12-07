package cn.shixu.lifepilot

/*
 * Motion Prompt Interactive Component Suite · Sakuga Cel-Shaded Youthful Edition
 * Harmonized 100% with the #1 266–271 Sakuga Manga-Pop Palette
 * (#F7F6FC paper, #1D1A4A comic ink, #5A4FD8 violet, #B8B3FF cel-shade, #FF5FA8 sakura + candy pop accents)
 *
 * Implemented Motion Prompts & Preserved MIT Copyright Notices:
 * - #1-238 Dynamic Island (灵动岛展开)          — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-239 Stacked To-Do Tower (堆叠待办清单)    — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-241 Time Ruler Picker (惯性刻度尺)        — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-248 Liquid Create Menu (悬浮变形新增菜单)  — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-249 Action Node Card (自动化步骤卡)       — MIT License (c) Lorenzo Cabra (uxmotion.js)
 * - #1-147 Gooey Trail (液态拖尾指示块)          — MIT License (c) Jakub Antalik (aiux.js)
 * - #1-171 Thinking Orb: Working (思考球·运转)   — MIT License (c) Jakub Antalik (aiux.js)
 * - #1-172 Thinking Orb: Searching (思考球·搜索) — MIT License (c) Jakub Antalik (aiux.js)
 * - #1-173 Thinking Orb: Listening (思考球·聆听) — MIT License (c) Jakub Antalik (aiux.js)
 * - #1-225 Scrub Number Input (拖拽数值输入框)   — MIT License (c) sadjjk (webfx.js)
 * - #2-130 Decision Tree Path (决策树高亮路径)   — MIT License (c) ai-martin-lau (vibefx.js)
 * - #1-088 Seamless Marquee (无缝活力跑马灯)     — MIT License (c) Shohei Ohtaki (lp.js)
 *
 * Catalog & Chinese localization: showheyohtaki/motion-prompt & sadjjk/motion-prompt-zh (MIT)
 */

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.ZoneId
import kotlin.math.*

// Youthful cel-shaded candy brick fills harmonized with Sakuga palette
internal val SakugaCandyBricksLight = listOf(
    Color(0xFFFFE77A), // Sunbeam Lemon
    Color(0xFFFFB8DB), // Sakura Milk
    Color(0xFF9BF2BA), // Mint Soda
    Color(0xFF9EDBFF), // Sky Pop
    Color(0xFFD3C4FF), // Lavender Pop
    Color(0xFFFFCB91)  // Peach Punch
)

internal val SakugaCandyBricksDark = listOf(
    Color(0xFF3E3520),
    Color(0xFF422241),
    Color(0xFF1D3B32),
    Color(0xFF1E334D),
    Color(0xFF2D265A),
    Color(0xFF452E20)
)

private val SakugaCandyAccents = listOf(
    Color(0xFFFF5FA8), // Sakura Magenta
    Color(0xFF5A4FD8), // Anime Violet
    Color(0xFF22C58B), // Mint Emerald
    Color(0xFF38A5FF), // Electric Sky
    Color(0xFFFF9F43)  // Tangerine Burst
)

// =============================================================================
// #1-239: Sakuga Todo Tower (堆叠待办任务塔)
// MIT License (c) Lorenzo Cabra (uxmotion.js)
// =============================================================================

@Composable
fun SakugaTodoTower(
    tasks: List<JSONObject>,
    zone: ZoneId,
    enabled: Boolean,
    onOpenTask: (JSONObject) -> Unit,
    onCompleteTask: (JSONObject) -> Unit,
    onMoveTask: (taskId: String, orderedIds: List<String>, delta: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val vfx = LocalSakugaVfx.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val orderedIds = remember(tasks) { tasks.map { it.getString("id") } }

    // Track brick currently being checked off so it slides out & bricks above drop with gravity!
    var exitingTaskId by remember { mutableStateOf<String?>(null) }
    var exitingIndex by remember { mutableIntStateOf(-1) }
    var exitProgress by remember { mutableFloatStateOf(0f) }
    var dropOffsetDp by remember { mutableFloatStateOf(0f) }

    val tilts = remember { listOf(-1.35f, 1.05f, -0.85f, 1.25f, -1.0f, 0.9f) }
    val bricksPalette = if (glass.isDark) SakugaCandyBricksDark else SakugaCandyBricksLight
    val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val shadeColor = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        tasks.forEachIndexed { idx, task ->
            val taskId = task.getString("id")
            val isExiting = exitingTaskId == taskId
            val isAboveExiting = exitingIndex >= 0 && idx < exitingIndex
            val tilt = tilts[idx % tilts.size]
            val fill = bricksPalette[idx % bricksPalette.size]
            val isHigh = task.optString("priority") == "high"
            var checkboxBounds by remember(taskId) { mutableStateOf(Rect.Zero) }

            val txPx = with(density) { (if (isExiting) exitProgress * 170.dp.toPx() else 0f) }
            val tyPx = with(density) { (if (isAboveExiting) dropOffsetDp.dp.toPx() else 0f) }
            val extraRot = if (isExiting) exitProgress * 5f else 0f
            val alphaVal = if (isExiting) (1f - exitProgress * 1.15f).coerceIn(0f, 1f) else 1f

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationX = txPx
                        translationY = tyPx
                        rotationZ = tilt + extraRot
                        alpha = alphaVal
                    }
                    .drawWithContent {
                        val cr = 18.dp.toPx()
                        val off = 3.5.dp.toPx()
                        // Solid cel-shade offset shadow
                        drawRoundRect(
                            color = shadeColor,
                            topLeft = Offset(off, off),
                            size = size,
                            cornerRadius = CornerRadius(cr, cr)
                        )
                        // Candy brick fill
                        drawRoundRect(
                            color = fill,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = CornerRadius(cr, cr)
                        )
                        // Crisp cel-shaded highlight sheen on top-left
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (glass.isDark) 0.08f else 0.42f),
                            topLeft = Offset(5.dp.toPx(), 4.dp.toPx()),
                            size = Size(size.width * 0.42f, 5.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                        drawContent()
                        // Bold comic ink outline
                        drawRoundRect(
                            color = inkColor,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = CornerRadius(cr, cr),
                            style = Stroke(width = 2.2.dp.toPx())
                        )
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .clickable(enabled = enabled && exitingTaskId == null) { onOpenTask(task) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Cel-shaded square check target triggering #1-269 Slash VFX + #1-239 Brick Slide & Gravity Drop
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .onGloballyPositioned { checkboxBounds = it.boundsInRoot() }
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isExiting) SakugaColors.Accent else Color.White)
                            .border(2.dp, inkColor, RoundedCornerShape(9.dp))
                            .clickable(enabled = enabled && exitingTaskId == null) {
                                if (checkboxBounds.width > 0f) {
                                    vfx.emitCheckboxSlash(checkboxBounds.center.x, checkboxBounds.center.y, true)
                                }
                                exitingTaskId = taskId
                                exitingIndex = idx
                                scope.launch {
                                    // Phase 1: Slide brick right +170dp tilted 5° (0.36s cubic ease-in-out)
                                    val slideStart = System.nanoTime()
                                    val slideDur = 0.36f
                                    while (true) {
                                        val elapsed = (System.nanoTime() - slideStart) / 1_000_000_000f
                                        val p = (elapsed / slideDur).coerceIn(0f, 1f)
                                        exitProgress = p * p * (3f - 2f * p)
                                        if (p >= 1f) break
                                        withFrameNanos { }
                                    }
                                    // Phase 2: Upper bricks drop with g = 1800 dp/s² & 0.32 restitution bounce
                                    if (idx > 0) {
                                        val dropDist = 66f // approximate brick + gap height
                                        var y = 0f
                                        var vy = 0f
                                        val g = 1800f
                                        var lastNs = System.nanoTime()
                                        var bounces = 0
                                        while (bounces < 2) {
                                            withFrameNanos { now ->
                                                val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.032f)
                                                lastNs = now
                                                vy += g * dt
                                                y += vy * dt
                                                if (y >= dropDist) {
                                                    y = dropDist
                                                    vy = -vy * 0.32f
                                                    bounces += 1
                                                }
                                                dropOffsetDp = y
                                            }
                                        }
                                    }
                                    onCompleteTask(task)
                                    exitingTaskId = null
                                    exitingIndex = -1
                                    exitProgress = 0f
                                    dropOffsetDp = 0f
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isExiting) {
                            Text("✓", color = Color.White, fontWeight = FontWeight.Black, fontSize = 15.sp)
                        }
                    }

                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isHigh) {
                                Surface(
                                    color = SakugaColors.Accent,
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.4.dp, inkColor)
                                ) {
                                    Text(
                                        "急",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = task.getString("title"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isExiting) inkColor.copy(alpha = 0.55f) else inkColor,
                                textDecoration = if (isExiting) TextDecoration.LineThrough else null,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val dl = task.optional("deadline")
                        val dur = task.optional("duration_minutes")
                        Text(
                            text = buildString {
                                append(if (dl.isNotBlank()) WorkspaceLogic.formatShortReadable(dl, zone) else "弹性时段")
                                if (dur.isNotBlank()) append(" · ${dur}分")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = inkColor.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (tasks.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = if (glass.isDark) 0.14f else 0.72f))
                                    .border(1.4.dp, inkColor.copy(alpha = if (idx > 0) 0.8f else 0.25f), CircleShape)
                                    .clickable(enabled = enabled && idx > 0 && exitingTaskId == null) {
                                        onMoveTask(taskId, orderedIds, -1)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("↑", fontSize = 12.sp, fontWeight = FontWeight.Black, color = inkColor.copy(alpha = if (idx > 0) 0.9f else 0.3f))
                            }
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = if (glass.isDark) 0.14f else 0.72f))
                                    .border(1.4.dp, inkColor.copy(alpha = if (idx < tasks.lastIndex) 0.8f else 0.25f), CircleShape)
                                    .clickable(enabled = enabled && idx < tasks.lastIndex && exitingTaskId == null) {
                                        onMoveTask(taskId, orderedIds, 1)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("↓", fontSize = 12.sp, fontWeight = FontWeight.Black, color = inkColor.copy(alpha = if (idx < tasks.lastIndex) 0.9f else 0.3f))
                            }
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// #1-248: Sakuga Liquid Create Menu (悬浮变形新增菜单)
// MIT License (c) Lorenzo Cabra (uxmotion.js)
// =============================================================================

data class SakugaCreateMenuItem(
    val title: String,
    val subtitle: String,
    val badgeColor: Color,
    val icon: ImageVector,
    val onClick: () -> Unit
)

@Composable
fun SakugaLiquidCreateMenu(
    items: List<SakugaCreateMenuItem>,
    enabled: Boolean = true,
    label: String = "速创",
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val vfx = LocalSakugaVfx.current
    var expanded by remember { mutableStateOf(false) }
    var anchorBounds by remember { mutableStateOf(Rect.Zero) }
    val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val shadeColor = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade
    val density = LocalDensity.current

    // #1-248 Spring stiffness=420, damping=30 => dampingRatio = 30 / (2 * sqrt(420)) ≈ 0.732
    val morph by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.73f, stiffness = 420f),
        label = "liquidMenuMorph"
    )

    Box(modifier = modifier) {
        // Trigger cel-shaded capsule button
        Row(
            modifier = Modifier
                .onGloballyPositioned { anchorBounds = it.boundsInRoot() }
                .height(42.dp)
                .drawWithContent {
                    val cr = size.height / 2f
                    val off = 3.dp.toPx()
                    drawRoundRect(
                        color = shadeColor,
                        topLeft = Offset(off, off),
                        size = size,
                        cornerRadius = CornerRadius(cr, cr)
                    )
                    drawRoundRect(
                        color = if (expanded) SakugaColors.Line else SakugaColors.Accent,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = CornerRadius(cr, cr)
                    )
                    drawContent()
                    drawRoundRect(
                        color = inkColor,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = CornerRadius(cr, cr),
                        style = Stroke(width = 2.2.dp.toPx())
                    )
                }
                .clip(RoundedCornerShape(999.dp))
                .clickable(enabled = enabled) {
                    if (!expanded && anchorBounds.width > 0f) {
                        vfx.emitButtonImpact(
                            anchorBounds.center.x,
                            anchorBounds.center.y,
                            anchorBounds.width / 2f,
                            anchorBounds.height / 2f,
                            "唰！"
                        )
                    }
                    expanded = !expanded
                }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = if (expanded) "×" else "✦",
                color = Color.White,
                fontWeight = FontWeight.Black,
                fontSize = 15.sp,
                modifier = Modifier.graphicsLayer { rotationZ = morph * 90f }
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
        }

        if (expanded || morph > 0.02f) {
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(0, with(density) { 48.dp.roundToPx() }),
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true)
            ) {
                val cardScale = (0.72f + morph * 0.28f).coerceIn(0.6f, 1.05f)
                Column(
                    modifier = Modifier
                        .width(248.dp)
                        .graphicsLayer {
                            scaleX = cardScale
                            scaleY = cardScale
                            alpha = morph.coerceIn(0f, 1f)
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.9f, 0f)
                        }
                        .drawWithContent {
                            val cr = 24.dp.toPx()
                            val off = 4.dp.toPx()
                            drawRoundRect(
                                color = shadeColor,
                                topLeft = Offset(off, off),
                                size = size,
                                cornerRadius = CornerRadius(cr, cr)
                            )
                            drawRoundRect(
                                color = if (glass.isDark) SakugaColors.DarkCard else Color.White,
                                topLeft = Offset.Zero,
                                size = size,
                                cornerRadius = CornerRadius(cr, cr)
                            )
                            drawContent()
                            drawRoundRect(
                                color = inkColor,
                                topLeft = Offset.Zero,
                                size = size,
                                cornerRadius = CornerRadius(cr, cr),
                                style = Stroke(width = 2.4.dp.toPx())
                            )
                        }
                        .clip(RoundedCornerShape(24.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "灵感速创菜单",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Black,
                            color = inkColor
                        )
                        Text(
                            "5 项直达",
                            style = MaterialTheme.typography.labelSmall,
                            color = SakugaColors.Accent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    items.forEachIndexed { idx, item ->
                        // #1-248 staggered row slide-in (35ms stagger, y + 10dp)
                        var rowVisible by remember { mutableStateOf(false) }
                        LaunchedEffect(expanded) {
                            if (expanded) {
                                delay(idx * 35L)
                                rowVisible = true
                            } else {
                                rowVisible = false
                            }
                        }
                        val rowProg by animateFloatAsState(
                            targetValue = if (rowVisible) 1f else 0f,
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
                            label = "menuRow$idx"
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = rowProg
                                    translationY = (1f - rowProg) * 20f
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (glass.isDark) Color(0xFF242054) else Color(0xFFF7F6FC))
                                .border(1.6.dp, inkColor.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                                .clickable {
                                    expanded = false
                                    item.onClick()
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(item.badgeColor)
                                    .border(1.8.dp, inkColor, RoundedCornerShape(11.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.title,
                                    tint = SakugaColors.Ink,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = inkColor
                                )
                                Text(
                                    item.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = glass.mutedInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text("→", fontWeight = FontWeight.Black, color = SakugaColors.Line)
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// #1-238: Sakuga Dynamic Island (灵动岛原地弹跳展开)
// MIT License (c) Lorenzo Cabra (uxmotion.js)
// =============================================================================

@Composable
fun SakugaDynamicIsland(
    vm: PilotViewModel,
    modifier: Modifier = Modifier
) {
    val focus = vm.activeFocus
    var islandExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(focus?.expanded) {
        if (focus == null || focus.expanded) islandExpanded = false
    }

    val infinite = rememberInfiniteTransition(label = "islandPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "islandDot"
    )

    // #1-238 Spring stiffness=380, damping=27.6 => dampingRatio ≈ 0.708
    val islandWidth by animateDpAsState(
        targetValue = if (islandExpanded) 342.dp else 210.dp,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 380f),
        label = "islandW"
    )
    val islandHeight by animateDpAsState(
        targetValue = if (islandExpanded) 92.dp else 42.dp,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 380f),
        label = "islandH"
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (islandExpanded) 28.dp else 999.dp,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 380f),
        label = "islandR"
    )

    AnimatedVisibility(
        visible = focus != null && !focus.expanded,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier
    ) {
        if (focus != null) {
            val mins = focus.remainingSeconds / 60
            val secs = focus.remainingSeconds % 60
            val timeStr = String.format("%02d:%02d", mins, secs)

            Box(
                modifier = Modifier
                    .width(islandWidth)
                    .height(islandHeight)
                    .drawWithContent {
                        val cr = cornerRadius.toPx().coerceAtMost(size.height / 2f)
                        val off = 3.5.dp.toPx()
                        // Cel-shade violet offset shadow
                        drawRoundRect(
                            color = SakugaColors.Line.copy(alpha = 0.65f),
                            topLeft = Offset(off, off),
                            size = size,
                            cornerRadius = CornerRadius(cr, cr)
                        )
                        // Deep comic indigo island body
                        drawRoundRect(
                            color = SakugaColors.Ink,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = CornerRadius(cr, cr)
                        )
                        drawContent()
                        // Crisp sakura-violet rim
                        drawRoundRect(
                            color = SakugaColors.Accent,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = CornerRadius(cr, cr),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    }
                    .clip(RoundedCornerShape(cornerRadius))
                    .clickable { islandExpanded = !islandExpanded }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                if (!islandExpanded) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .graphicsLayer { alpha = if (focus.paused) 0.45f else pulse }
                                    .clip(CircleShape)
                                    .background(if (focus.paused) Color(0xFFFFE066) else Color(0xFF7FE8A2))
                            )
                            Text(
                                text = focus.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = timeStr,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Black,
                            color = SakugaColors.Accent
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .graphicsLayer { alpha = if (focus.paused) 0.45f else pulse }
                                        .clip(CircleShape)
                                        .background(if (focus.paused) Color(0xFFFFE066) else Color(0xFF7FE8A2))
                                )
                                Text(
                                    text = focus.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = timeStr,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFFFFE77A)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IslandMiniPill(
                                text = if (focus.paused) "继续" else "暂停",
                                bg = Color(0xFF332D72),
                                onClick = { vm.toggleFocusPaused() },
                                modifier = Modifier.weight(1f)
                            )
                            IslandMiniPill(
                                text = "+15分",
                                bg = Color(0xFF332D72),
                                onClick = { vm.extendFocus15m() },
                                modifier = Modifier.weight(1f)
                            )
                            IslandMiniPill(
                                text = "展开",
                                bg = SakugaColors.Line,
                                onClick = {
                                    islandExpanded = false
                                    vm.openFocusOverlay()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            IslandMiniPill(
                                text = "✓ 完成",
                                bg = SakugaColors.Accent,
                                onClick = {
                                    islandExpanded = false
                                    vm.completeFocus(markTaskDone = focus.taskId != null)
                                },
                                modifier = Modifier.weight(1.1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IslandMiniPill(
    text: String,
    bg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(1.2.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
    }
}

// =============================================================================
// #1-171 / #1-172 / #1-173: Sakuga Thinking Orb (3D 点阵思考球：运转/搜索/聆听)
// MIT License (c) Jakub Antalik (aiux.js)
// =============================================================================

enum class SakugaOrbMode { WORKING, SEARCHING, LISTENING }

@Composable
fun SakugaThinkingOrb(
    mode: SakugaOrbMode,
    size: Dp = 76.dp,
    amplitude: Float = 0.45f,
    active: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val infinite = rememberInfiniteTransition(label = "sakugaOrb")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = TAU,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (mode == SakugaOrbMode.LISTENING) 3600 else 5600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbPhase"
    )

    // Precompute 240 Fibonacci sphere points (#1-171 / #1-172)
    val fibPoints = remember {
        val n = 240
        val ga = Math.PI * (3.0 - sqrt(5.0))
        List(n) { i ->
            val y = 1.0 - (i.toDouble() / (n - 1).toDouble()) * 2.0
            val r = sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = ga * i
            Triple((cos(theta) * r).toFloat(), y.toFloat(), (sin(theta) * r).toFloat())
        }
    }

    val pitch = 0.32f
    val cosP = cos(pitch)
    val sinP = sin(pitch)
    val dotMainColor = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink
    val dotViolet = SakugaColors.Line
    val dotAccent = SakugaColors.Accent
    val rimColor = if (glass.isDark) SakugaColors.Shade else SakugaColors.Ink

    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val radius = this.size.minDimension * 0.40f

        // Subtle cel-shaded comic backdrop circle
        drawCircle(
            color = if (glass.isDark) SakugaColors.DarkCard else Color.White,
            radius = radius * 1.18f,
            center = Offset(cx, cy)
        )
        drawCircle(
            color = rimColor,
            radius = radius * 1.18f,
            center = Offset(cx, cy),
            style = Stroke(width = 2.2.dp.toPx())
        )

        if (mode == SakugaOrbMode.LISTENING) {
            // #1-173: 11 latitude acoustic rings (36 pts each, reactive wave deformation)
            val rings = 11
            val ptsPerRing = 36
            val waveAmp = if (active) (0.14f + amplitude * 0.24f) else 0.06f
            for (rIdx in 0 until rings) {
                val lat = -1.15f + (rIdx.toFloat() / (rings - 1)) * 2.30f
                val cosLat = cos(lat)
                val sinLat = sin(lat)
                val ringColor = if (rIdx % 2 == 0) dotViolet else dotAccent
                for (j in 0 until ptsPerRing) {
                    val theta = (j.toFloat() / ptsPerRing) * TAU + phase * 0.6f
                    val wave = sin(theta * 3f + phase * 2f) * 0.22f + sin(theta * 5f - phase * 2.8f) * 0.12f
                    val radial = radius * (1f + wave * waveAmp * (1f - abs(sinLat) * 0.55f))
                    val x0 = cos(theta) * cosLat * radial
                    val y0 = sinLat * radial
                    val z0 = sin(theta) * cosLat * radial

                    val y1 = y0 * cosP - z0 * sinP
                    val z1 = y0 * sinP + z0 * cosP
                    val depth = ((z1 / radius) * 0.5f + 0.5f).coerceIn(0f, 1f)
                    val dotR = (1.1f + depth * 2.1f) * (this.size.minDimension / 120f).coerceIn(0.6f, 1.5f)
                    drawCircle(
                        color = ringColor.copy(alpha = 0.22f + depth * 0.78f),
                        radius = dotR,
                        center = Offset(cx + x0, cy + y1)
                    )
                }
            }
        } else {
            val cosY = cos(phase)
            val sinY = sin(phase)
            val scanLon = (phase * 2f) % TAU // #1-172 scanning meridian at 2x rotation speed

            fibPoints.forEach { (px, py, pz) ->
                val x1 = px * cosY - pz * sinY
                val z1 = px * sinY + pz * cosY
                val y2 = py * cosP - z1 * sinP
                val z2 = py * sinP + z1 * cosP
                val depth = (z2 * 0.5f + 0.5f).coerceIn(0f, 1f)

                var boost = 0f
                if (mode == SakugaOrbMode.SEARCHING) {
                    val ptLon = (atan2(z1, x1) + TAU) % TAU
                    var delta = abs(ptLon - scanLon)
                    if (delta > PI.toFloat()) delta = TAU - delta
                    boost = (exp(-(delta * delta) / 0.05f) * 0.75f)
                }

                val dotScale = (this.size.minDimension / 120f).coerceIn(0.55f, 1.4f)
                val dotR = (1.1f + depth * 1.9f + boost * 1.4f) * dotScale
                val col = if (boost > 0.22f) dotAccent else if (depth > 0.65f) dotViolet else dotMainColor
                drawCircle(
                    color = col.copy(alpha = (0.18f + depth * 0.72f + boost * 0.4f).coerceIn(0f, 1f)),
                    radius = dotR,
                    center = Offset(cx + x1 * radius, cy + y2 * radius)
                )
            }

            if (mode == SakugaOrbMode.SEARCHING) {
                // Vertical bright meridian arc sweeping at 2x speed
                val mPath = Path()
                for (step in 0..24) {
                    val lat = -PI.toFloat() / 2f + (step / 24f) * PI.toFloat()
                    val sx = cos(lat) * cos(scanLon) * radius
                    val sy0 = sin(lat) * radius
                    val sz0 = cos(lat) * sin(scanLon) * radius
                    val sy = sy0 * cosP - sz0 * sinP
                    if (step == 0) mPath.moveTo(cx + sx, cy + sy) else mPath.lineTo(cx + sx, cy + sy)
                }
                drawPath(mPath, color = dotAccent.copy(alpha = 0.55f), style = Stroke(width = 1.8.dp.toPx()))
            } else {
                // #1-171: 3 tilted particle orbits (0.35, 1.05, -0.6 rad; R * 1.14; 8 particles x 5 trails; speeds 1, 2, -1)
                val orbits = listOf(
                    Triple(0.35f, 1f, dotAccent),
                    Triple(1.05f, 2f, dotViolet),
                    Triple(-0.6f, -1f, Color(0xFFFFB703))
                )
                val orbitR = radius * 1.14f
                val dotScale = (this.size.minDimension / 120f).coerceIn(0.6f, 1.4f)
                orbits.forEach { (tilt, speedMul, col) ->
                    val cosT = cos(tilt)
                    val sinT = sin(tilt)
                    for (p in 0 until 8) {
                        val baseAngle = (p / 8f) * TAU + phase * speedMul
                        for (trail in 0 until 5) {
                            val ang = baseAngle - trail * 0.11f * sign(speedMul)
                            val ox = cos(ang) * orbitR
                            val oz = sin(ang) * orbitR
                            val rx = ox * cosT
                            val ry = ox * sinT
                            val alpha = (1f - trail / 5f).pow(1.6f) * (if (oz >= 0f) 0.95f else 0.35f)
                            drawCircle(
                                color = col.copy(alpha = alpha),
                                radius = (2.6f - trail * 0.36f) * dotScale,
                                center = Offset(cx + rx, cy + ry * cosP - oz * sinP * 0.35f)
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// #1-241: Sakuga Time Ruler Picker (惯性刻度时间尺)
// MIT License (c) Lorenzo Cabra (uxmotion.js)
// =============================================================================

@Composable
fun SakugaTimeRulerPicker(
    hour: Int,
    minute: Int,
    onTimeChange: (hour: Int, minute: Int) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val scope = rememberCoroutineScope()

    // Represent time in 15-minute steps: 0..95 (00:00 .. 23:45)
    val initialStep = ((hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)) / 15f).coerceIn(0f, 95f)
    val stepAnim = remember { Animatable(initialStep) }
    val pxPerStep = 22f

    LaunchedEffect(hour, minute) {
        val extStep = ((hour.coerceIn(0, 23) * 60 + minute.coerceIn(0, 59)) / 15f).coerceIn(0f, 95f)
        if (abs(stepAnim.value - extStep) > 0.6f && !stepAnim.isRunning) {
            stepAnim.snapTo(extStep)
        }
    }

    val currentSnapped = stepAnim.value.roundToInt().coerceIn(0, 95)
    val dispH = (currentSnapped * 15) / 60
    val dispM = (currentSnapped * 15) % 60

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (glass.isDark) Color(0xFF211C4F) else Color(0xFFF7F6FC))
            .border(1.8.dp, inkColor.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "左右滑尺快选时刻",
                style = MaterialTheme.typography.labelSmall,
                color = glass.mutedInk,
                fontWeight = FontWeight.Bold
            )
            Surface(
                color = SakugaColors.Accent,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.5.dp, inkColor)
            ) {
                Text(
                    text = String.format("%02d:%02d", dispH, dispM),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clipToBounds()
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    val velocityTracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                            scope.launch { stepAnim.stop() }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val next = (stepAnim.value - dragAmount / pxPerStep).coerceIn(0f, 95f)
                            scope.launch { stepAnim.snapTo(next) }
                        },
                        onDragEnd = {
                            val vx = velocityTracker.calculateVelocity().x
                            scope.launch {
                                // Inertia coast + spring snap to nearest 15-min mark (#1-241)
                                val projected = (stepAnim.value - (vx / pxPerStep) * 0.14f).roundToInt().coerceIn(0, 95)
                                stepAnim.animateTo(
                                    targetValue = projected.toFloat(),
                                    animationSpec = spring(dampingRatio = 0.74f, stiffness = 340f)
                                )
                                val h = (projected * 15) / 60
                                val m = (projected * 15) % 60
                                onTimeChange(h, m)
                            }
                        }
                    )
                }
        ) {
            val labelPaint = remember(inkColor) {
                Paint().apply {
                    isAntiAlias = true
                    color = inkColor.toArgb()
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val stepPx = pxPerStep * (density / 2f).coerceIn(0.8f, 1.5f)
                val centerStep = stepAnim.value
                val visibleHalf = (cx / stepPx).toInt() + 2
                val startIdx = (centerStep.toInt() - visibleHalf).coerceAtLeast(0)
                val endIdx = (centerStep.toInt() + visibleHalf).coerceAtMost(95)

                labelPaint.textSize = 10.sp.toPx()

                for (s in startIdx..endIdx) {
                    val x = cx + (s - centerStep) * stepPx
                    val distFrac = (abs(x - cx) / (size.width * 0.48f)).coerceIn(0f, 1f)
                    val edgeAlpha = (1f - distFrac * distFrac).coerceIn(0.1f, 1f)
                    val isHour = s % 4 == 0
                    val isHalf = s % 2 == 0
                    val tickH = when {
                        isHour -> 22.dp.toPx()
                        isHalf -> 15.dp.toPx()
                        else -> 9.dp.toPx()
                    }
                    val tickW = if (isHour) 2.2.dp.toPx() else 1.4.dp.toPx()
                    drawLine(
                        color = (if (isHour) SakugaColors.Line else inkColor).copy(alpha = edgeAlpha),
                        start = Offset(x, size.height - 2.dp.toPx()),
                        end = Offset(x, size.height - 2.dp.toPx() - tickH),
                        strokeWidth = tickW,
                        cap = StrokeCap.Round
                    )
                    if (isHour) {
                        labelPaint.alpha = (edgeAlpha * 235).toInt().coerceIn(20, 255)
                        drawContext.canvas.nativeCanvas.drawText(
                            String.format("%02d", s / 4),
                            x,
                            13.dp.toPx(),
                            labelPaint
                        )
                    }
                }

                // Fixed Sakura Center Needle
                drawLine(
                    color = SakugaColors.Accent,
                    start = Offset(cx, 16.dp.toPx()),
                    end = Offset(cx, size.height),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = SakugaColors.Accent,
                    radius = 4.dp.toPx(),
                    center = Offset(cx, 16.dp.toPx())
                )
            }
        }
    }
}

// =============================================================================
// #1-225: Sakuga Scrub Number Field (拖拽橡皮筋数值框)
// MIT License (c) sadjjk (webfx.js)
// =============================================================================

@Composable
fun SakugaScrubNumberField(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange = 5..240,
    step: Int = 5,
    unit: String = "分钟",
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val scope = rememberCoroutineScope()
    val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val shadeColor = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade

    var overStretchPx by remember { mutableFloatStateOf(0f) }
    var rawDragStartVal by remember { mutableIntStateOf(value) }
    var accumDx by remember { mutableFloatStateOf(0f) }

    val progress = ((value - range.first).toFloat() / (range.last - range.first).coerceAtLeast(1)).coerceIn(0f, 1f)
    val smoothProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "scrubProg"
    )

    // #1-225 Rubber-band formula: r(d) = 40 * (1 - 1 / (1 + |d| / 80)) * sign(d)
    fun rubberBand(d: Float): Float {
        val ad = abs(d)
        return 40f * (1f - 1f / (1f + ad / 80f)) * sign(d)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationX = overStretchPx }
            .height(50.dp)
            .drawWithContent {
                val cr = 15.dp.toPx()
                val off = 3.dp.toPx()
                drawRoundRect(
                    color = shadeColor,
                    topLeft = Offset(off, off),
                    size = size,
                    cornerRadius = CornerRadius(cr, cr)
                )
                drawRoundRect(
                    color = if (glass.isDark) SakugaColors.DarkCard else Color.White,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(cr, cr)
                )
                // Internal progress fill
                val fillW = (size.width * smoothProgress).coerceIn(0f, size.width)
                if (fillW > 2f) {
                    drawRoundRect(
                        color = if (glass.isDark) Color(0xFF39307A) else Color(0xFFE7E4FF),
                        topLeft = Offset.Zero,
                        size = Size(fillW, size.height),
                        cornerRadius = CornerRadius(cr, cr)
                    )
                }
                drawContent()
                drawRoundRect(
                    color = inkColor,
                    topLeft = Offset.Zero,
                    size = size,
                    cornerRadius = CornerRadius(cr, cr),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
            .clip(RoundedCornerShape(15.dp))
            .pointerInput(enabled, value) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = {
                        rawDragStartVal = value
                        accumDx = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        accumDx += dragAmount
                        val deltaSteps = (accumDx / 12f).roundToInt()
                        val rawTarget = rawDragStartVal + deltaSteps * step
                        if (rawTarget < range.first) {
                            onValueChange(range.first)
                            overStretchPx = rubberBand((rawTarget - range.first).toFloat() * 4f)
                        } else if (rawTarget > range.last) {
                            onValueChange(range.last)
                            overStretchPx = rubberBand((rawTarget - range.last).toFloat() * 4f)
                        } else {
                            overStretchPx = 0f
                            onValueChange(rawTarget)
                        }
                    },
                    onDragEnd = {
                        if (abs(overStretchPx) > 0.5f) {
                            val startOver = overStretchPx
                            scope.launch {
                                // #1-225 Damped cosine rebound: e^(-9t) * cos(18t)
                                val t0 = System.nanoTime()
                                while (true) {
                                    val t = (System.nanoTime() - t0) / 1_000_000_000f
                                    if (t >= 0.45f) {
                                        overStretchPx = 0f
                                        break
                                    }
                                    overStretchPx = startOver * exp(-9f * t) * cos(18f * t)
                                    withFrameNanos { }
                                }
                            }
                        }
                    },
                    onDragCancel = { overStretchPx = 0f }
                )
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("⇄", fontWeight = FontWeight.Black, color = SakugaColors.Accent, fontSize = 15.sp)
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = inkColor)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (glass.isDark) Color(0xFF28235C) else Color(0xFFF7F6FC))
                        .border(1.5.dp, inkColor, CircleShape)
                        .clickable(enabled = enabled && value > range.first) {
                            onValueChange((value - step).coerceIn(range))
                        },
                    contentAlignment = Alignment.Center
                ) { Text("−", fontWeight = FontWeight.Black, color = inkColor) }

                Text(
                    text = "$value $unit",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Black,
                    color = SakugaColors.Line
                )

                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (glass.isDark) Color(0xFF28235C) else Color(0xFFF7F6FC))
                        .border(1.5.dp, inkColor, CircleShape)
                        .clickable(enabled = enabled && value < range.last) {
                            onValueChange((value + step).coerceIn(range))
                        },
                    contentAlignment = Alignment.Center
                ) { Text("+", fontWeight = FontWeight.Black, color = inkColor) }
            }
        }
    }
}

// =============================================================================
// #1-147: Sakuga Gooey Trail Blob (液态拖尾指示块辅助绘制)
// MIT License (c) Jakub Antalik (aiux.js)
// =============================================================================

@Composable
fun SakugaGooeyTrailLayer(
    leadOffsetDp: Dp,
    targetOffsetDp: Dp,
    vertical: Boolean,
    color: Color = SakugaColors.Accent,
    inkColor: Color = SakugaColors.Ink,
    modifier: Modifier = Modifier
) {
    // Trailing blob lags ~0.09s behind the lead indicator pill (#1-147)
    val trailOffsetDp by animateDpAsState(
        targetValue = targetOffsetDp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 175f),
        label = "gooeyTrailLag"
    )
    val gapDp = abs((leadOffsetDp - trailOffsetDp).value)
    if (gapDp < 1.2f) return

    Canvas(modifier = modifier) {
        val leadPx = leadOffsetDp.toPx()
        val trailPx = trailOffsetDp.toPx()
        val dist = abs(leadPx - trailPx)
        val radius = (6.dp.toPx() + (dist * 0.22f)).coerceIn(5.dp.toPx(), 15.dp.toPx())

        if (vertical) {
            val cx = size.width / 2f
            val leadCy = leadPx + 24.dp.toPx()
            val trailCy = trailPx + 24.dp.toPx()
            val midCy = (leadCy + trailCy) / 2f
            // Gooey neck bridge
            drawLine(
                color = color.copy(alpha = 0.78f),
                start = Offset(cx, leadCy),
                end = Offset(cx, trailCy),
                strokeWidth = radius * 1.15f,
                cap = StrokeCap.Round
            )
            // Trailing sakura droplet with crisp ink outline
            drawCircle(color = color, radius = radius, center = Offset(cx, trailCy))
            drawCircle(color = inkColor, radius = radius, center = Offset(cx, trailCy), style = Stroke(width = 1.6.dp.toPx()))
            // Tiny micro bubble in the wake
            drawCircle(color = color.copy(alpha = 0.65f), radius = radius * 0.42f, center = Offset(cx, midCy))
        } else {
            val cy = size.height / 2f
            val leadCx = leadPx + 28.dp.toPx()
            val trailCx = trailPx + 28.dp.toPx()
            drawLine(
                color = color.copy(alpha = 0.78f),
                start = Offset(leadCx, cy),
                end = Offset(trailCx, cy),
                strokeWidth = radius * 1.15f,
                cap = StrokeCap.Round
            )
            drawCircle(color = color, radius = radius, center = Offset(trailCx, cy))
            drawCircle(color = inkColor, radius = radius, center = Offset(trailCx, cy), style = Stroke(width = 1.6.dp.toPx()))
        }
    }
}

// =============================================================================
// #2-130: Sakuga Decision Tree Path (决策树高亮路径)
// MIT License (c) ai-martin-lau (vibefx.js)
// =============================================================================

@Composable
fun SakugaDecisionTreeBanner(
    selectedStrategyKey: String, // "stable" | "rebuild"
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val isRebuild = selectedStrategyKey == "rebuild"

    // Animate path highlight & golden outcome ellipse whenever user switches strategy
    val highlightProg = remember { Animatable(0f) }
    val ringProg = remember { Animatable(0f) }
    LaunchedEffect(selectedStrategyKey) {
        highlightProg.snapTo(0f)
        ringProg.snapTo(0f)
        highlightProg.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        ringProg.animateTo(1f, tween(380, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)))
    }

    val textPaint = remember(inkColor) {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }

    val goldFill = Color(0xFFFFD166)
    val activeStroke = SakugaColors.Accent
    val cardBg = if (glass.isDark) Color(0xFF1F1B4D) else Color(0xFFFFFFFF)
    val dimNodeBg = if (glass.isDark) Color(0xFF28235C) else Color(0xFFF3F1FC)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(cardBg)
            .border(2.dp, inkColor, RoundedCornerShape(18.dp))
    ) {
        val w = size.width
        val h = size.height
        val rowY = listOf(h * 0.19f, h * 0.51f, h * 0.82f)
        val boxH = 28.dp.toPx()

        val rootX = w * 0.50f
        val midXs = listOf(w * 0.28f, w * 0.72f)
        val leafXs = listOf(w * 0.15f, w * 0.39f, w * 0.61f, w * 0.85f)

        val activeMidIdx = if (isRebuild) 1 else 0
        val activeLeafIdx = if (isRebuild) 3 else 0
        val hp = highlightProg.value

        // Helper: S-curve Bezier connector (#2-130)
        fun drawSCurve(x0: Float, y0: Float, x1: Float, y1: Float, highlighted: Boolean) {
            val path = Path().apply {
                moveTo(x0, y0)
                val cy = (y0 + y1) / 2f
                cubicTo(x0, cy, x1, cy, x1, y1)
            }
            val strokeColor = if (highlighted) {
                androidx.compose.ui.graphics.lerp(inkColor.copy(alpha = 0.35f), activeStroke, hp)
            } else {
                inkColor.copy(alpha = 0.22f)
            }
            drawPath(
                path = path,
                color = strokeColor,
                style = Stroke(width = if (highlighted) (1.6f + 1.8f * hp).dp.toPx() else 1.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Draw connectors Row 0 -> Row 1
        midXs.forEachIndexed { idx, mx ->
            drawSCurve(rootX, rowY[0] + boxH / 2f, mx, rowY[1] - boxH / 2f, idx == activeMidIdx)
        }
        // Draw connectors Row 1 -> Row 2
        drawSCurve(midXs[0], rowY[1] + boxH / 2f, leafXs[0], rowY[2] - boxH / 2f, activeLeafIdx == 0)
        drawSCurve(midXs[0], rowY[1] + boxH / 2f, leafXs[1], rowY[2] - boxH / 2f, false)
        drawSCurve(midXs[1], rowY[1] + boxH / 2f, leafXs[2], rowY[2] - boxH / 2f, false)
        drawSCurve(midXs[1], rowY[1] + boxH / 2f, leafXs[3], rowY[2] - boxH / 2f, activeLeafIdx == 3)

        // Helper: Cel-shaded rounded node box
        fun drawNode(cx: Float, cy: Float, boxW: Float, label: String, active: Boolean, fontSp: Float) {
            val left = cx - boxW / 2f
            val top = cy - boxH / 2f
            val cr = 10.dp.toPx()
            val alphaMul = if (active) 1f else (1f - hp * 0.45f)
            val fillCol = if (active) {
                androidx.compose.ui.graphics.lerp(dimNodeBg, goldFill, hp)
            } else dimNodeBg.copy(alpha = alphaMul)

            if (active) {
                drawRoundRect(
                    color = SakugaColors.Shade,
                    topLeft = Offset(left + 2.5.dp.toPx(), top + 2.5.dp.toPx()),
                    size = Size(boxW, boxH),
                    cornerRadius = CornerRadius(cr, cr)
                )
            }
            drawRoundRect(
                color = fillCol,
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(cr, cr)
            )
            drawRoundRect(
                color = (if (active) SakugaColors.Ink else inkColor).copy(alpha = alphaMul),
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = if (active) 2.dp.toPx() else 1.3.dp.toPx())
            )
            textPaint.textSize = fontSp.sp.toPx()
            textPaint.color = (if (active) SakugaColors.Ink else inkColor).copy(alpha = alphaMul).toArgb()
            val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
            drawContext.canvas.nativeCanvas.drawText(label, cx, baseline, textPaint)
        }

        val rootW = (w * 0.34f).coerceAtMost(148.dp.toPx())
        val midW = (w * 0.28f).coerceAtMost(112.dp.toPx())
        val leafW = (w * 0.21f).coerceAtMost(88.dp.toPx())

        drawNode(rootX, rowY[0], rootW, "突发变动 · 如何排程？", true, 12f)
        drawNode(midXs[0], rowY[1], midW, "原序稳妥", activeMidIdx == 0, 11.5f)
        drawNode(midXs[1], rowY[1], midW, "全局重排", activeMidIdx == 1, 11.5f)

        drawNode(leafXs[0], rowY[2], leafW, "少改动稳推进", activeLeafIdx == 0, 10f)
        drawNode(leafXs[1], rowY[2], leafW, "部分顺延", false, 10f)
        drawNode(leafXs[2], rowY[2], leafW, "节奏重置", false, 10f)
        drawNode(leafXs[3], rowY[2], leafW, "高覆盖全排满", activeLeafIdx == 3, 10f)

        // #2-130 Golden/Sakura Outcome Ellipse Ring sweeping around chosen leaf!
        if (ringProg.value > 0.02f) {
            val targetX = leafXs[activeLeafIdx]
            val targetY = rowY[2]
            val ringW = leafW + 16.dp.toPx()
            val ringH = boxH + 12.dp.toPx()
            drawArc(
                color = SakugaColors.Accent,
                startAngle = -90f,
                sweepAngle = 360f * ringProg.value,
                useCenter = false,
                topLeft = Offset(targetX - ringW / 2f, targetY - ringH / 2f),
                size = Size(ringW, ringH),
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

// =============================================================================
// #1-249: Sakuga Action Node Card (自动化步骤卡 + 扇形弧线滑出操作球)
// MIT License (c) Lorenzo Cabra (uxmotion.js)
// =============================================================================

data class SakugaNodeAction(
    val label: String,
    val color: Color,
    val onClick: () -> Unit
)

@Composable
fun SakugaActionNodeCard(
    nodeIndex: String,
    title: String,
    description: String,
    accentColor: Color,
    actions: List<SakugaNodeAction>,
    modifier: Modifier = Modifier,
    tiltDegrees: Float = 0f,
    cardFill: Color? = null
) {
    val glass = LocalGlassPalette.current
    val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val shadeColor = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade
    val resolvedFill = cardFill ?: (if (glass.isDark) Color(0xFF211C4F) else Color.White)
    val badgeBg = if (cardFill != null) (if (glass.isDark) SakugaColors.DarkCard else Color.White) else accentColor
    val badgeFg = if (cardFill != null) inkColor else SakugaColors.Ink
    var fannedOut by remember { mutableStateOf(false) }

    val cardLift by animateDpAsState(
        targetValue = if (fannedOut) (-2).dp else 0.dp,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "nodeLift"
    )
    val animatedTilt by animateFloatAsState(
        targetValue = if (fannedOut) 0f else tiltDegrees,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 420f),
        label = "nodeTilt"
    )

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = cardLift)
                .graphicsLayer { rotationZ = animatedTilt }
                .drawWithContent {
                    val cr = 18.dp.toPx()
                    val off = 3.dp.toPx()
                    drawRoundRect(
                        color = shadeColor,
                        topLeft = Offset(off, off),
                        size = size,
                        cornerRadius = CornerRadius(cr, cr)
                    )
                    drawRoundRect(
                        color = resolvedFill,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = CornerRadius(cr, cr)
                    )
                    if (cardFill != null) {
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (glass.isDark) 0.08f else 0.42f),
                            topLeft = Offset(5.dp.toPx(), 4.dp.toPx()),
                            size = Size(size.width * 0.42f, 5.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                    drawContent()
                    drawRoundRect(
                        color = inkColor,
                        topLeft = Offset.Zero,
                        size = size,
                        cornerRadius = CornerRadius(cr, cr),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
                .clip(RoundedCornerShape(18.dp))
                .clickable { fannedOut = !fannedOut }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(badgeBg)
                    .border(2.dp, inkColor, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    nodeIndex,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Black,
                    color = badgeFg
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = inkColor)
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (cardFill != null && !glass.isDark) SakugaColors.Ink.copy(alpha = 0.74f) else glass.mutedInk
                )
            }

            // #1-249 Fanned-out colorful circular action buttons (stagger 0.05s, damping 0.66)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                actions.forEachIndexed { idx, act ->
                    var showBtn by remember { mutableStateOf(false) }
                    LaunchedEffect(fannedOut) {
                        val order = if (fannedOut) idx else (actions.lastIndex - idx)
                        delay(order * 50L)
                        showBtn = fannedOut
                    }
                    val btnScale by animateFloatAsState(
                        targetValue = if (showBtn) 1f else 0f,
                        animationSpec = spring(dampingRatio = 0.66f, stiffness = 340f),
                        label = "nodeAct$idx"
                    )
                    if (btnScale > 0.05f) {
                        Box(
                            modifier = Modifier
                                .height(30.dp)
                                .graphicsLayer {
                                    scaleX = 0.82f + 0.18f * btnScale
                                    scaleY = 0.82f + 0.18f * btnScale
                                    alpha = btnScale.coerceIn(0f, 1f)
                                }
                                .clip(CircleShape)
                                .background(act.color)
                                .border(1.8.dp, inkColor, CircleShape)
                                .clickable {
                                    fannedOut = false
                                    act.onClick()
                                }
                                .padding(horizontal = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(act.label, fontSize = 11.sp, fontWeight = FontWeight.Black, color = SakugaColors.Ink)
                        }
                    }
                }
                if (!fannedOut) {
                    Text("•••", fontSize = 11.sp, fontWeight = FontWeight.Black, color = SakugaColors.Line)
                }
            }
        }
    }
}

// =============================================================================
// #1-088: Sakuga Youth Marquee (无缝活力跑马灯条带)
// MIT License (c) Shohei Ohtaki (lp.js)
// =============================================================================

@Composable
fun SakugaYouthMarquee(
    items: List<String>,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "sakugaMarquee")
    // #1-088 constant linear 4.8s cycle per seamless group width
    val scrollFrac by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "marqueeShift"
    )

    val paint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.06f
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(SakugaColors.Ink)
            .border(2.2.dp, SakugaColors.Line, RoundedCornerShape(999.dp))
    ) {
        paint.textSize = 13.sp.toPx()
        val gap = 36.dp.toPx()
        val dotR = 4.dp.toPx()
        val widths = items.map { paint.measureText(it) }
        val groupWidth = widths.sum() + gap * items.size
        if (groupWidth <= 1f) return@Canvas

        val offset = -(scrollFrac * groupWidth)
        val baseline = size.height / 2f - (paint.descent() + paint.ascent()) / 2f
        val dotColors = listOf(SakugaColors.Accent, Color(0xFFFFE77A), Color(0xFF7FE8A2), Color(0xFF74C9FF))

        var startX = offset
        while (startX < size.width + groupWidth) {
            var cursor = startX
            items.forEachIndexed { idx, word ->
                drawContext.canvas.nativeCanvas.drawText(word, cursor, baseline, paint)
                cursor += widths[idx] + gap / 2f
                drawCircle(
                    color = dotColors[idx % dotColors.size],
                    radius = dotR,
                    center = Offset(cursor, size.height / 2f)
                )
                cursor += gap / 2f
            }
            startX += groupWidth
        }
    }
}
