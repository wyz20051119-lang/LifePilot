package cn.shixu.lifepilot

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject
import java.time.ZoneId

/**
 * Reusable Android native Chinese voice recognizer launcher (works with system voice input).
 */
@Composable
fun rememberVoiceInputLauncher(
    prompt: String = "随口说出你的安排，拾序帮你整理…",
    onTextResult: (String) -> Unit,
    onUnavailable: (String) -> Unit = {}
): () -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrEmpty()) {
                onTextResult(spoken)
            }
        }
    }
    return {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        }
        runCatching { launcher.launch(intent) }
            .onFailure { onUnavailable("当前设备未启用系统语音识别服务，可直接输入文字体验。") }
    }
}

// =============================================================================
// Innovation 1: Disruption Copilot Dialog ("突发状况 · 一句话动态救急重排")
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DisruptionCopilotDialog(vm: PilotViewModel) {
    if (!vm.showDisruptionDialog) return
    val glass = LocalGlassPalette.current
    val zone = ZoneId.systemDefault()
    var voiceHint by remember { mutableStateOf<String?>(null) }
    val launchVoice = rememberVoiceInputLauncher(
        prompt = "说出突发变动，例如：下午三点临时开会一小时",
        onTextResult = { spoken ->
            voiceHint = null
            vm.updateDisruptionInput(spoken)
        },
        onUnavailable = { voiceHint = it }
    )

    Dialog(
        onDismissRequest = { vm.closeDisruptionDialog() },
        properties = DialogProperties(
            dismissOnBackPress = !vm.busy,
            dismissOnClickOutside = !vm.busy,
            usePlatformDefaultWidth = false
        )
    ) {
        GlassCard(
            strong = true,
            cornerRadius = 28.dp,
            contentPadding = PaddingValues(24.dp),
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth(0.90f)
                .heightIn(max = 700.dp)
                .testTag("disruptionDialog")
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("突发状况 · 一句话调整", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                        Text(
                            "告诉拾序计划发生了什么变化，AI 自动解析变动并对比「保留原安排 vs 重新安排」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.mutedInk
                        )
                    }
                    TextButton(onClick = { vm.closeDisruptionDialog() }, enabled = !vm.busy) {
                        Text("关闭", color = glass.mutedInk)
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "今天下午三点临时多了个组会开一小时",
                        "把取快递挪到明天，今晚九点后别排事",
                        "明天上午10:00-11:30临时加一场答辩彩排"
                    ).forEach { preset ->
                        GlassSecondaryButton(
                            onClick = { vm.updateDisruptionInput(preset) },
                            enabled = !vm.busy,
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(preset, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                OutlinedTextField(
                    value = vm.disruptionInput,
                    onValueChange = vm::updateDisruptionInput,
                    label = { Text("描述临时变动") },
                    placeholder = { Text("例如：下午三点被拉去开会一小时，顺便把还书挪到明天…") },
                    minLines = 3,
                    enabled = !vm.busy,
                    shape = RoundedCornerShape(16.dp),
                    colors = glassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                voiceHint?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = glass.warningText)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassSecondaryButton(
                        onClick = {
                            vm.closeDisruptionDialog()
                            vm.openVoiceStudio(mode = "disruption", initialText = vm.disruptionInput)
                        },
                        enabled = !vm.busy
                    ) {
                        Text("语音口述")
                    }
                    GlassPrimaryButton(
                        onClick = { vm.previewDisruption() },
                        enabled = !vm.busy && vm.disruptionInput.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (vm.busy) "正在解析…" else "解析变动预览")
                    }
                }

                vm.disruptionPreview?.let { preview ->
                    HorizontalDivider(color = glass.hairline)
                    Surface(
                        color = glass.tintWash,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, glass.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("变更预览", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                                GlassBadge(
                                    if (preview.optString("engine").startsWith("llm")) "AI 副驾驶解析" else "离线规则解析",
                                    tone = "accent"
                                )
                            }
                            Text(preview.optString("summary"), style = MaterialTheme.typography.bodyMedium, color = glass.carbonInk)

                            val propEvents = preview.optJSONArray("proposed_events")?.objects().orEmpty()
                            if (propEvents.isNotEmpty()) {
                                Text("将新增临时固定日程", style = MaterialTheme.typography.labelLarge, color = glass.fogBlue)
                                propEvents.forEach { ev ->
                                    Text(
                                        "• ${ev.getString("title")}（${WorkspaceLogic.formatSlot(ev.getString("start_at"), ev.getString("end_at"), zone)}）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = glass.carbonInk
                                    )
                                }
                            }

                            val affected = preview.optJSONArray("affected_tasks")?.objects().orEmpty()
                            if (affected.isNotEmpty()) {
                                Text("将顺延/调整的任务", style = MaterialTheme.typography.labelLarge, color = glass.fogBlue)
                                affected.forEach { item ->
                                    Text(
                                        "• ${item.getString("title")}：${item.optString("reason")}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = glass.carbonInk
                                    )
                                }
                            }

                            val winAdj = preview.optJSONObject("window_adjustment")
                            if (winAdj != null) {
                                Text("排程窗口调整：${winAdj.optString("reason")}", style = MaterialTheme.typography.bodySmall, color = glass.fogBlue)
                            }

                            val hasAny = propEvents.isNotEmpty() || affected.isNotEmpty() || winAdj != null
                            GlassPrimaryButton(
                                onClick = { vm.applyDisruption() },
                                enabled = !vm.busy && hasAny,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("生成调整方案 →")
                            }
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// Innovation 2b & 3b: Dynamic Island Floating Focus Pill + Liquid Glass Overlay
// =============================================================================

@Composable
fun FocusDynamicIslandPill(
    vm: PilotViewModel,
    modifier: Modifier = Modifier
) {
    // #1-238 Dynamic Island: cel-shaded indigo capsule morphing in-place with quick focus controls!
    SakugaDynamicIsland(vm = vm, modifier = modifier)
}

@Composable
fun FocusTimerOverlayDialog(vm: PilotViewModel) {
    val focus = vm.activeFocus ?: return
    if (!focus.expanded) return
    val glass = LocalGlassPalette.current
    val config = LocalConfiguration.current
    val isCompactLandscape = config.screenWidthDp >= 560 && config.screenHeightDp < 520
    val mins = focus.remainingSeconds / 60
    val secs = focus.remainingSeconds % 60
    val progress = 1f - (focus.remainingSeconds.toFloat() / focus.totalSeconds.coerceAtLeast(1).toFloat())
    val activeTask = remember(vm.tasks, focus.taskId) {
        focus.taskId?.let { tid -> vm.tasks.find { it.getString("id") == tid } }
    }
    val subtasks = activeTask?.optJSONArray("subtasks")?.objects().orEmpty()

    Dialog(
        onDismissRequest = { vm.minimizeFocusOverlay() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GlassCard(
            strong = true,
            cornerRadius = 28.dp,
            contentPadding = PaddingValues(if (isCompactLandscape) 16.dp else 20.dp),
            modifier = Modifier
                .widthIn(max = if (isCompactLandscape) 720.dp else 500.dp)
                .fillMaxWidth(0.94f)
                .heightIn(max = (config.screenHeightDp * 0.92f).dp)
                .testTag("focusTimerDialog")
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassBadge(if (focus.paused) "专注已暂停" else "流体云通知同步中", tone = "accent")
                    TextButton(onClick = { vm.minimizeFocusOverlay() }) {
                        Text("收起到顶栏", color = glass.fogBlue)
                    }
                }

                Text(
                    text = focus.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = glass.carbonInk
                )

                // Crystal radial countdown ring
                Box(
                    modifier = Modifier.size(if (isCompactLandscape) 144.dp else 196.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stroke = 10.dp.toPx()
                        drawArc(
                            color = glass.hairline,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            brush = Brush.sweepGradient(
                                listOf(SakugaColors.Line, SakugaColors.Accent, SakugaColors.Primary, SakugaColors.Line)
                            ),
                            startAngle = -90f,
                            sweepAngle = (progress.coerceIn(0.02f, 1f) * 360f),
                            useCenter = false,
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = String.format("%02d:%02d", mins, secs),
                            style = MaterialTheme.typography.displaySmall.copy(fontSize = 42.sp, lineHeight = 46.sp),
                            color = glass.carbonInk
                        )
                        Text(
                            text = "预计 ${focus.plannedMinutes} 分钟 · 已专注 ${focus.elapsedSeconds / 60} 分",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.mutedInk
                        )
                    }
                }

                // Current session progress bar
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("本次专注进度", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                        Text("${(progress * 100).toInt().coerceIn(0, 100)}%", style = MaterialTheme.typography.labelSmall, color = SakugaColors.Accent)
                    }
                    SakugaStormProgress(progress = progress)
                }

                // Cumulative focus & weekly goal (migrated from Daily Review)
                val weeklyRev = vm.insights?.optJSONObject("weekly_review")
                val cumFocusMins = weeklyRev?.optInt("total_focus_minutes", 0) ?: 0
                var weeklyGoalMins by rememberSaveable { mutableStateOf(120) }
                val goalProgress = (cumFocusMins.toFloat() / weeklyGoalMins.coerceAtLeast(15).toFloat()).coerceIn(0f, 1f)
                Surface(
                    color = if (glass.isDark) Color(0xFF211D52) else Color(0xFFF7F4FF),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.8.dp, if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("累计专注", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = glass.carbonInk)
                            Surface(
                                color = Color(0xFFFFE47A),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.5.dp, SakugaColors.Ink)
                            ) {
                                Text(
                                    "$cumFocusMins 分钟",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Black,
                                    color = SakugaColors.Ink,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("本周目标进度", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                            Text("${(goalProgress * 100).toInt()}%（$cumFocusMins / ${weeklyGoalMins}分）", style = MaterialTheme.typography.labelSmall, color = glass.fogBlue)
                        }
                        SakugaStormProgress(progress = goalProgress)
                        SakugaDragTrailSlider(
                            value = weeklyGoalMins.toFloat(),
                            onValueChange = { weeklyGoalMins = it.toInt().coerceIn(30, 300) },
                            valueRange = 30f..300f,
                            step = 15f,
                            unitSuffix = "分",
                            enabled = true
                        )
                    }
                }

                // Overtime conflict warning banner
                focus.conflictWarning?.let { warning ->
                    Surface(
                        color = glass.warningBg,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, glass.warningText.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("超时顺延冲突提醒", style = MaterialTheme.typography.labelLarge, color = glass.warningText)
                            Text(warning, style = MaterialTheme.typography.bodySmall, color = glass.carbonInk)
                            TextButton(
                                onClick = {
                                    vm.minimizeFocusOverlay()
                                    vm.openDisruptionDialog()
                                }
                            ) { Text("一句话微调后续安排 →", color = glass.fogBlue) }
                        }
                    }
                }

                // Inline AI Subtasks checklist during focus
                if (subtasks.isNotEmpty() && focus.taskId != null) {
                    Surface(
                        color = glass.tintWash,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, glass.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("微步骤清单", style = MaterialTheme.typography.labelLarge, color = glass.fogBlue)
                            subtasks.forEach { st ->
                                val stDone = st.optBoolean("done", false)
                                val stId = st.optString("id")
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    GlassCircleCheckbox(
                                        checked = stDone,
                                        onCheckedChange = { vm.toggleTaskSubtask(focus.taskId, stId) },
                                        enabled = !vm.busy
                                    )
                                    Text(
                                        text = st.optString("title"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (stDone) glass.mutedInk else glass.carbonInk,
                                        textDecoration = if (stDone) TextDecoration.LineThrough else null,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text("${st.optInt("minutes", 15)} 分钟", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                                }
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassSecondaryButton(onClick = { vm.toggleFocusPaused() }, modifier = Modifier.weight(1f)) {
                        Text(if (focus.paused) "继续计时" else "暂停")
                    }
                    GlassSecondaryButton(onClick = { vm.extendFocus15m() }, modifier = Modifier.weight(1f)) {
                        Text("+15分顺延")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassSecondaryButton(onClick = { vm.stopFocus() }) {
                        Text("结束")
                    }
                    GlassPrimaryButton(
                        onClick = { vm.completeFocus(markTaskDone = focus.taskId != null) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (focus.taskId != null) "完成任务并记录" else "保存专注记录")
                    }
                }
            }
        }
    }
}

// =============================================================================
// Innovation 4: Schedule / Timetable OCR Batch Import Dialog
// =============================================================================

@Composable
fun ScheduleImportDialog(vm: PilotViewModel) {
    if (!vm.showScheduleImportDialog) return
    val context = LocalContext.current
    val glass = LocalGlassPalette.current
    val zone = ZoneId.systemDefault()
    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val encoded = encodeImageUriToBase64(context, uri)
            if (encoded != null) {
                vm.attachScheduleImportImage(encoded.first, encoded.second, encoded.third)
            }
        }
    }

    val parsedEvents = vm.scheduleImportPreview?.optJSONArray("events")?.objects().orEmpty()
    val selectedFlags = remember(vm.scheduleImportPreview) {
        mutableStateMapOf<Int, Boolean>().apply {
            parsedEvents.forEachIndexed { idx, ev ->
                put(idx, ev.optional("conflict_with").isBlank())
            }
        }
    }

    Dialog(
        onDismissRequest = { vm.closeScheduleImportDialog() },
        properties = DialogProperties(
            dismissOnBackPress = !vm.busy,
            dismissOnClickOutside = !vm.busy,
            usePlatformDefaultWidth = false
        )
    ) {
        GlassCard(
            strong = true,
            cornerRadius = 28.dp,
            contentPadding = PaddingValues(24.dp),
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth(0.90f)
                .heightIn(max = 720.dp)
                .testTag("scheduleImportDialog")
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("导入课表 / 固定日程", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                    }
                    TextButton(onClick = { vm.closeScheduleImportDialog() }, enabled = !vm.busy) {
                        Text("关闭", color = glass.mutedInk)
                    }
                }

                if (vm.scheduleImportImageBase64 != null) {
                    val bmp = remember(vm.scheduleImportImageBase64) { decodeBase64Bitmap(vm.scheduleImportImageBase64) }
                    Surface(
                        color = glass.tintWash,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, glass.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "课表截图预览",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(vm.scheduleImportImageLabel ?: "已选课表截图", style = MaterialTheme.typography.labelLarge, color = glass.carbonInk)
                                Text("提交后会自动识别课表时段", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                            }
                            TextButton(onClick = { vm.clearScheduleImportImage() }, enabled = !vm.busy) {
                                Text("移除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = vm.scheduleImportText,
                    onValueChange = vm::updateScheduleImportText,
                    label = { Text("或粘贴课表 / 固定日程文字") },
                    placeholder = { Text("输入课表文字") },
                    minLines = 3,
                    enabled = !vm.busy,
                    shape = RoundedCornerShape(16.dp),
                    colors = glassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassSecondaryButton(onClick = { pickImageLauncher.launch("image/*") }, enabled = !vm.busy) {
                        Text("选课表截图")
                    }
                    GlassSecondaryButton(onClick = { vm.fillSampleTimetable() }, enabled = !vm.busy) {
                        Text("示例课表")
                    }
                    GlassPrimaryButton(
                        onClick = { vm.previewScheduleImport() },
                        enabled = !vm.busy && (vm.scheduleImportText.isNotBlank() || vm.scheduleImportImageBase64 != null),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (vm.busy) "识别中…" else "识别日程")
                    }
                }

                vm.scheduleImportPreview?.let { preview ->
                    HorizontalDivider(color = glass.hairline)
                    Text(preview.optString("notice"), style = MaterialTheme.typography.bodySmall, color = glass.fogBlue)
                    val ocrText = preview.optional("ocr_text")
                    if (ocrText.isNotBlank()) {
                        Surface(
                            color = glass.tintWash,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "OCR 识别摘要：${ocrText.take(200)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.mutedInk,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    if (parsedEvents.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            parsedEvents.forEachIndexed { idx, ev ->
                                val conflict = ev.optional("conflict_with")
                                val checked = selectedFlags[idx] == true
                                Surface(
                                    color = if (conflict.isNotBlank()) glass.warningBg else glass.inputFill.copy(alpha = 0.68f),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, glass.hairline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        GlassCircleCheckbox(
                                            checked = checked,
                                            onCheckedChange = { selectedFlags[idx] = it },
                                            enabled = !vm.busy
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(ev.getString("title"), style = MaterialTheme.typography.titleSmall, color = glass.carbonInk)
                                            Text(
                                                WorkspaceLogic.formatSlot(ev.getString("start_at"), ev.getString("end_at"), zone),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = glass.mutedInk
                                            )
                                            if (conflict.isNotBlank()) {
                                                Text("与已有「$conflict」重叠，导入时将自动跳过", style = MaterialTheme.typography.labelSmall, color = glass.warningText)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val chosen = parsedEvents.filterIndexed { idx, _ -> selectedFlags[idx] == true }
                        GlassPrimaryButton(
                            onClick = { vm.confirmScheduleBatchImport(chosen) },
                            enabled = !vm.busy && chosen.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("批量导入 ${chosen.size} 条日程")
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// Innovation 5: Daily Morning Brief Card & Weekly Review + Calibration Dialog
// =============================================================================

@Composable
fun DailyMorningBriefCard(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    val brief = vm.insights?.optJSONObject("daily_brief")
    val weekly = vm.insights?.optJSONObject("weekly_review")
    val headline = brief?.optString("headline")?.ifBlank { null } ?: "拾序每日聚焦简报"
    val advice = brief?.optString("advice")?.ifBlank { null }
        ?: "试试随口说一句待办，或点击「临时有变」体验一句话动态排程。"
    val clusters = brief?.optJSONArray("errand_clusters")?.objects().orEmpty()
    val focusMins = weekly?.optInt("total_focus_minutes", 0) ?: 0

    GlassCard(
        cornerRadius = 26.dp,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassBadge("晨间简报", tone = "accent")
            TextButton(
                onClick = { vm.openWeeklyReview() },
                enabled = !vm.busy,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text("复盘与校准 >", color = glass.fogBlue, style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(headline, style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
        Text(advice, style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)

        if (clusters.isNotEmpty() || focusMins > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                clusters.take(2).forEach { c ->
                    GlassBadge("顺路 · ${c.optString("location")} ${c.optInt("count")}件", tone = "success")
                }
                if (focusMins > 0) {
                    GlassBadge("近7日专注 ${focusMins} 分钟", tone = "neutral")
                }
            }
        }
    }
}

@Composable
fun WeeklyReviewDialog(vm: PilotViewModel) {
    if (!vm.showWeeklyReview) return
    val glass = LocalGlassPalette.current
    val weekly = vm.insights?.optJSONObject("weekly_review")
    val cal = weekly?.optJSONObject("calibration")
    val completed7d = weekly?.optInt("completed_7d", 0) ?: 0
    val savedBuf = weekly?.optInt("saved_buffer_minutes", 0) ?: 0
    val focusCount = weekly?.optInt("focus_sessions_count", 0) ?: 0
    val focusMins = weekly?.optInt("total_focus_minutes", 0) ?: 0
    val hasCalData = cal?.optBoolean("has_data", false) == true
    val calSuggestion = cal?.optString("suggestion")?.ifBlank { null }
        ?: "开启一次「专注计时」后，拾序将根据你的真实耗时自动校准估算偏差。"

    Dialog(
        onDismissRequest = { vm.closeWeeklyReview() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GlassCard(
            strong = true,
            cornerRadius = 30.dp,
            contentPadding = PaddingValues(26.dp),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 560.dp)
                .testTag("weeklyReviewDialog")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("本周拾序生活复盘", style = MaterialTheme.typography.headlineSmall, color = glass.carbonInk)
                    Text("所有统计均来自你的真实完成记录与专注实测。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                }
                TextButton(onClick = { vm.closeWeeklyReview() }) { Text("关闭", color = glass.mutedInk) }
            }

            HorizontalDivider(color = glass.hairline)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReviewMetricBox("近7天完成", "$completed7d", "项", Modifier.weight(1f))
                ReviewMetricBox("顺路省时", "$savedBuf", "分钟", Modifier.weight(1f))
                ReviewMetricBox("累计专注", "$focusMins", "分钟", Modifier.weight(1f))
            }

            // #1-268 Drag-Trail Slider + #1-270 Storm Progress Bar for interactive weekly focus target
            var weeklyGoalMins by rememberSaveable { mutableFloatStateOf(120f) }
            val focusGoalProgress = (focusMins.toFloat() / weeklyGoalMins.coerceAtLeast(15f)).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("本周专注目标进度（拖动滑块自由设定）", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                    Text(
                        "${(focusGoalProgress * 100).toInt()}%（$focusMins / ${weeklyGoalMins.toInt()}分）",
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.fogBlue
                    )
                }
                SakugaStormProgress(progress = focusGoalProgress)
                SakugaDragTrailSlider(
                    value = weeklyGoalMins,
                    onValueChange = { weeklyGoalMins = it },
                    valueRange = 30f..300f,
                    step = 15f,
                    unitSuffix = "分",
                    enabled = !vm.busy
                )
            }

            Surface(
                color = glass.tintWash,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, glass.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("个人耗时自校准", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                        GlassBadge(
                            if (hasCalData) {
                                val dp = cal?.optInt("delta_percent", 0) ?: 0
                                if (dp >= 0) "偏差 +$dp%" else "偏差 $dp%"
                            } else "待首测",
                            tone = if (hasCalData) "accent" else "neutral"
                        )
                    }
                    Text(calSuggestion, style = MaterialTheme.typography.bodyMedium, color = glass.carbonInk)
                    if (focusCount > 0) {
                        Text(
                            "样本：近 7 天共 $focusCount 次专注计时（均实测 ${cal?.optDouble("avg_actual", 0.0)?.toInt() ?: 0} 分钟 vs 预估 ${cal?.optDouble("avg_planned", 0.0)?.toInt() ?: 0} 分钟）",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.mutedInk
                        )
                    }
                }
            }

            GlassPrimaryButton(onClick = { vm.closeWeeklyReview() }, modifier = Modifier.fillMaxWidth()) {
                Text("继续整理今天")
            }
        }
    }
}

@Composable
fun InsightsScreen(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    val brief = vm.insights?.optJSONObject("daily_brief")
    val weekly = vm.insights?.optJSONObject("weekly_review")
    val cal = weekly?.optJSONObject("calibration")
    val headline = brief?.optString("headline")?.ifBlank { null } ?: "拾序每日聚焦简报"
    val advice = brief?.optString("advice")?.ifBlank { null }
        ?: "当前暂无积压事项。你可以从左侧栏随时唤起语音随口记、突发调整或专注计时。"
    val longestSlot = brief?.optional("longest_free_slot").orEmpty()
    val clusters = brief?.optJSONArray("errand_clusters")?.objects().orEmpty()
    val completed7d = weekly?.optInt("completed_7d", 0) ?: 0
    val savedBuf = weekly?.optInt("saved_buffer_minutes", 0) ?: 0
    val focusCount = weekly?.optInt("focus_sessions_count", 0) ?: 0
    val focusMins = weekly?.optInt("total_focus_minutes", 0) ?: 0
    val hasCalData = cal?.optBoolean("has_data", false) == true
    val calSuggestion = cal?.optString("suggestion")?.ifBlank { null }
        ?: "开启一次「专注计时」后，拾序将根据你的真实耗时自动校准估算偏差。"

    val morningCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 28.dp, contentPadding = PaddingValues(26.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassBadge("今日晨间简报", tone = "accent")
                GlassIconCircleButton(
                    onClick = { vm.refreshWorkspace() },
                    icon = LifePilotIcons.Refresh,
                    contentDescription = "刷新洞见",
                    enabled = !vm.busy,
                    size = 36.dp
                )
            }
            Text(headline, style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
            Text(advice, style = MaterialTheme.typography.bodyLarge, color = glass.mutedInk)

            if (longestSlot.isNotBlank()) {
                Surface(
                    color = glass.tintWash,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, glass.hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("今日最长完整专注段", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                            Text(longestSlot, style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                        }
                        GlassSecondaryButton(
                            onClick = {
                                val top = brief?.optJSONObject("top_focus_task")
                                vm.startFocus(
                                    taskId = top?.optional("id")?.ifBlank { null },
                                    title = top?.optString("title")?.ifBlank { null } ?: "沉浸专注时段",
                                    plannedMinutes = 25
                                )
                            },
                            enabled = !vm.busy,
                            modifier = Modifier.height(36.dp)
                        ) { Text("立即专注") }
                    }
                }
            }

            if (clusters.isNotEmpty()) {
                HorizontalDivider(color = glass.hairline)
                Text("顺路连办机会", style = MaterialTheme.typography.titleSmall, color = glass.carbonInk)
                clusters.forEach { c ->
                    val loc = c.optString("location")
                    val titles = c.optJSONArray("titles")?.strings().orEmpty()
                    Surface(
                        color = glass.successBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, glass.successText.copy(alpha = 0.2f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("$loc · ${c.optInt("count")} 项可顺路连办", style = MaterialTheme.typography.labelLarge, color = glass.successText)
                            if (titles.isNotEmpty()) {
                                Text(titles.joinToString(" / "), style = MaterialTheme.typography.bodySmall, color = glass.carbonInk)
                            }
                        }
                    }
                }
            }
        }
    }

    val reviewAndCalibrationCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 28.dp, contentPadding = PaddingValues(26.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("本周复盘与耗时自校准", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                GlassBadge(
                    if (hasCalData) {
                        val dp = cal?.optInt("delta_percent", 0) ?: 0
                        if (dp >= 0) "偏差 +$dp%" else "偏差 $dp%"
                    } else "待首测",
                    tone = if (hasCalData) "accent" else "neutral"
                )
            }
            Text("所有统计均来自后端真实记录，绝不虚构数据。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReviewMetricBox("近7天完成", "$completed7d", "项", Modifier.weight(1f))
                ReviewMetricBox("顺路省时", "$savedBuf", "分钟", Modifier.weight(1f))
                ReviewMetricBox("累计专注", "$focusMins", "分钟", Modifier.weight(1f))
            }

            // #1-268 Drag-Trail Slider + #1-270 Storm Progress Bar for interactive weekly focus target
            var weeklyGoalMins by rememberSaveable { mutableFloatStateOf(120f) }
            val focusGoalProgress = (focusMins.toFloat() / weeklyGoalMins.coerceAtLeast(15f)).coerceIn(0f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("本周专注目标进度（拖动滑块自由设定）", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                    Text(
                        "${(focusGoalProgress * 100).toInt()}%（$focusMins / ${weeklyGoalMins.toInt()}分）",
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.fogBlue
                    )
                }
                SakugaStormProgress(progress = focusGoalProgress)
                SakugaDragTrailSlider(
                    value = weeklyGoalMins,
                    onValueChange = { weeklyGoalMins = it },
                    valueRange = 30f..300f,
                    step = 15f,
                    unitSuffix = "分",
                    enabled = !vm.busy
                )
            }

            Surface(
                color = glass.tintWash,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, glass.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("估算偏差分析", style = MaterialTheme.typography.titleSmall, color = glass.fogBlue)
                    Text(calSuggestion, style = MaterialTheme.typography.bodyMedium, color = glass.carbonInk)
                    if (focusCount > 0) {
                        Text(
                            "近 7 天有效样本：$focusCount 次专注（均实测 ${cal?.optDouble("avg_actual", 0.0)?.toInt() ?: 0} 分钟 vs 预估 ${cal?.optDouble("avg_planned", 0.0)?.toInt() ?: 0} 分钟）",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.mutedInk
                        )
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().testTag("insightsScreen")) {
        val isWide = maxWidth >= 820.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (isWide) 28.dp else 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (isWide) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(modifier = Modifier.weight(1.25f)) { morningCard() }
                        Box(modifier = Modifier.weight(1f)) { reviewAndCalibrationCard() }
                    }
                }
            } else {
                item { morningCard() }
                item { reviewAndCalibrationCard() }
            }
        }
    }
}

@Composable
private fun ReviewMetricBox(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    val glass = LocalGlassPalette.current
    Surface(
        color = glass.inputFill.copy(alpha = 0.65f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, glass.rimTop.copy(alpha = 0.6f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(value, style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
                Text(unit, style = MaterialTheme.typography.labelSmall, color = glass.mutedInk, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}
