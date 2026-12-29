package cn.shixu.lifepilot

/*
 * 工作台核心页面与快捷编辑弹窗集。
 * 包含今日总览页（含内嵌小序 `AI` 领航卡、时间线与优先待办塔）、周日历页、快速新增任务弹窗、固定日程编辑弹窗与单日快选弹窗。
 */

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

fun buildEntriesForDay(vm: PilotViewModel, dayKey: String, zone: ZoneId = ZoneId.systemDefault()): List<TimelineEntry> {
    val taskMap = vm.tasks.associateBy { it.getString("id") }
    val fixed = vm.events.mapNotNull { event ->
        val start = event.getString("start_at")
        val end = event.getString("end_at")
        if (WorkspaceLogic.overlapsDay(start, end, dayKey, zone)) {
            TimelineEntry(
                id = event.getString("id"),
                title = event.getString("title"),
                location = "",
                startAt = start,
                endAt = end,
                kind = "event",
                done = false
            )
        } else null
    }
    val scheduled = vm.plans.optJSONObject("confirmed")
        ?.optJSONArray("items")
        ?.objects()
        .orEmpty()
        .mapNotNull { item ->
            val taskId = item.getString("task_id")
            val task = taskMap[taskId] ?: return@mapNotNull null
            val start = item.getString("start_at")
            val end = item.getString("end_at")
            if (WorkspaceLogic.overlapsDay(start, end, dayKey, zone)) {
                TimelineEntry(
                    id = taskId,
                    title = item.getString("title"),
                    location = item.optional("location"),
                    startAt = start,
                    endAt = end,
                    kind = "task",
                    done = task.optString("status") == "done"
                )
            } else null
        }

    return (fixed + scheduled).sortedBy { WorkspaceLogic.parseInstant(it.startAt) ?: Instant.EPOCH }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val day = vm.todayDay
    val todayKey = WorkspaceLogic.todayKey(zone, now)
    val schedule = remember(vm.events, vm.plans, vm.tasks, day) { buildEntriesForDay(vm, day, zone) }
    val plannedMinutes = remember(schedule, day) { WorkspaceLogic.plannedMinutesForDay(schedule, day, zone) }

    val pendingTasks = remember(vm.tasks, now) {
        vm.tasks.filter { WorkspaceLogic.taskMatchesStatus(it.optString("status"), it.optional("deadline"), "pending", now) }
    }
    val overdueCount = remember(pendingTasks, now) {
        pendingTasks.count { WorkspaceLogic.taskMatchesStatus(it.optString("status"), it.optional("deadline"), "overdue", now) }
    }
    val completedOnDayCount = remember(vm.tasks, day, zone) {
        vm.tasks.count { task ->
            val completedAt = task.optional("completed_at")
            completedAt.isNotBlank() && WorkspaceLogic.dayKeyFromIso(completedAt, zone) == day
        }
    }

    val topPriorityTasks = remember(pendingTasks, vm.preferences.priorityOrder) {
        val baseTop = pendingTasks.sortedWith(
            compareByDescending<org.json.JSONObject> { it.optString("priority") == "high" }
                .thenBy { WorkspaceLogic.parseInstant(it.optional("deadline")) ?: Instant.MAX }
        ).take(4)
        val orderIndex = vm.preferences.priorityOrder.withIndex().associate { it.value to it.index }
        baseTop.sortedBy { orderIndex[it.getString("id")] ?: Int.MAX_VALUE }
    }

    var showDayPicker by rememberSaveable { mutableStateOf(false) }

    val overviewHeroCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 28.dp, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (day == todayKey) "今天的安排" else "${WorkspaceLogic.friendlyDay(day)}的安排",
                        style = MaterialTheme.typography.headlineLarge,
                        color = glass.carbonInk
                    )
                    Text(
                        text = buildString {
                            append(WorkspaceLogic.friendlyDay(day))
                            if (schedule.isNotEmpty()) append(" · 待办计划约 $plannedMinutes 分钟")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = glass.mutedInk
                    )
                }
                FlowRow(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassIconCircleButton(
                        modifier = Modifier.align(Alignment.CenterVertically),
                        onClick = { vm.openWorkspaceSearch() },
                        icon = LifePilotIcons.Search,
                        contentDescription = "搜索任务",
                        enabled = !vm.busy
                    )
                    GlassIconCircleButton(
                        modifier = Modifier.align(Alignment.CenterVertically),
                        onClick = { vm.refreshWorkspace() },
                        icon = LifePilotIcons.Refresh,
                        contentDescription = "刷新数据",
                        enabled = !vm.busy
                    )
                    // `#1-248` 悬浮变形速创菜单：展开 5 项常用创建与重排入口
                    SakugaLiquidCreateMenu(
                        modifier = Modifier.align(Alignment.CenterVertically),
                        enabled = !vm.busy,
                        items = listOf(
                            SakugaCreateMenuItem(
                                title = "快速记任务",
                                subtitle = "记下待办和截止时间",
                                badgeColor = Color(0xFFFFE77A),
                                icon = LifePilotIcons.Tasks,
                                onClick = { vm.openQuickAdd(day) }
                            ),
                            SakugaCreateMenuItem(
                                title = "添加固定日程",
                                subtitle = "记下课程、会议或固定安排",
                                badgeColor = Color(0xFF9EDBFF),
                                icon = LifePilotIcons.Calendar,
                                onClick = { vm.openEventModal(null, day) }
                            ),
                            SakugaCreateMenuItem(
                                title = "语音随口记",
                                subtitle = "实时中文声纹转写整理",
                                badgeColor = Color(0xFFFFB8DB),
                                icon = LifePilotIcons.Mic,
                                onClick = { vm.openVoiceStudio("inbox") }
                            ),
                            SakugaCreateMenuItem(
                                title = "临时变动重排",
                                subtitle = "说一句变动，重新排计划",
                                badgeColor = Color(0xFFFFCB91),
                                icon = LifePilotIcons.Bolt,
                                onClick = { vm.openDisruptionDialog() }
                            ),
                            SakugaCreateMenuItem(
                                title = "导入课表",
                                subtitle = "拍照或传文件写进周日历",
                                badgeColor = Color(0xFF9BF2BA),
                                icon = LifePilotIcons.ScanImport,
                                onClick = { vm.openScheduleImportDialog() }
                            )
                        )
                    )
                    GlassPrimaryButton(
                        onClick = { vm.openQuickAdd(day) },
                        enabled = !vm.busy,
                        modifier = Modifier.align(Alignment.CenterVertically).testTag("todayQuickAdd")
                    ) {
                        Text("+ 快速新增")
                    }
                }
            }

            HorizontalDivider(color = glass.hairline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatTile(
                    icon = LifePilotIcons.Tasks,
                    label = "待办任务",
                    value = "${pendingTasks.size}",
                    unit = "件",
                    onClick = { vm.requestNavigate("tasks", filterOverride = "pending") },
                    enabled = !vm.busy,
                    modifier = Modifier.weight(1f)
                )
                Box(Modifier.width(1.dp).height(46.dp).background(glass.hairline))
                StatTile(
                    icon = LifePilotIcons.Calendar,
                    label = "当日安排",
                    value = "${schedule.size}",
                    unit = "项",
                    onClick = { vm.requestNavigate("calendar", targetDay = day) },
                    enabled = !vm.busy,
                    modifier = Modifier.weight(1f)
                )
                Box(Modifier.width(1.dp).height(46.dp).background(glass.hairline))
                StatTile(
                    icon = LifePilotIcons.CheckDone,
                    label = "当日完成",
                    value = "$completedOnDayCount",
                    unit = "件",
                    onClick = null,
                    enabled = !vm.busy,
                    modifier = Modifier.weight(1f)
                )
                Box(Modifier.width(1.dp).height(46.dp).background(glass.hairline))
                StatTile(
                    icon = LifePilotIcons.PlansClock,
                    label = "已经逾期",
                    value = "$overdueCount",
                    unit = "件",
                    highlightAccent = overdueCount > 0,
                    onClick = { vm.requestNavigate("tasks", filterOverride = "overdue") },
                    enabled = !vm.busy,
                    modifier = Modifier.weight(1f)
                )
            }

            // `#1-270` 今日完成进度风暴条
            val totalForProgress = pendingTasks.size + completedOnDayCount
            val todayProgress = if (totalForProgress == 0) 0f else completedOnDayCount.toFloat() / totalForProgress.toFloat()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("今日完成进度", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                    Text(
                        if (totalForProgress == 0) "待开始" else "${(todayProgress * 100).toInt()}%（$completedOnDayCount / $totalForProgress）",
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.fogBlue
                    )
                }
                SakugaStormProgress(progress = todayProgress)
            }
        }
    }

    val dailyTimelineCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 28.dp, contentPadding = PaddingValues(horizontal = 26.dp, vertical = 24.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("当日时间线", modifier = Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = { vm.planSelectedDay(day) }, enabled = !vm.busy) {
                        Text("排一下今天", color = glass.fogBlue)
                    }
                    GlassSecondaryButton(
                        onClick = { showDayPicker = true },
                        enabled = !vm.busy,
                        modifier = Modifier.align(Alignment.CenterVertically).heightIn(min = 38.dp).testTag("todayDateButton")
                    ) {
                        Text(day.replace('-', '/'), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { vm.selectTodayDay(WorkspaceLogic.shiftDay(day, -1)) },
                    enabled = !vm.busy
                ) { Text("← 前一天", color = glass.mutedInk) }
                if (day != todayKey) {
                    TextButton(
                        onClick = { vm.selectTodayDay(todayKey) },
                        enabled = !vm.busy
                    ) { Text("回到今天", color = glass.fogBlue) }
                }
                TextButton(
                    onClick = { vm.selectTodayDay(WorkspaceLogic.shiftDay(day, 1)) },
                    enabled = !vm.busy
                ) { Text("后一天 →", color = glass.mutedInk) }
            }

            if (vm.plans.optJSONObject("confirmed")?.optBoolean("is_stale") == true) {
                Surface(
                    color = glass.tintWash,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, glass.hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "任务有变动，这里还是上次确认的安排。",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.carbonInk,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.requestNavigate("plans") }, enabled = !vm.busy) {
                            Text("去看看", color = glass.fogBlue)
                        }
                    }
                }
            }

            if (schedule.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("今天还空着", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                    Text("记个日程，或者让系统帮你把今天的待办排一排。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                    Spacer(Modifier.height(4.dp))
                    GlassSecondaryButton(onClick = { vm.openEventModal(null, day) }, enabled = !vm.busy) {
                        Text("添加日程")
                    }
                }
            } else {
                Column {
                    schedule.forEachIndexed { idx, entry ->
                        if (idx > 0) HorizontalDivider(color = glass.hairline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !vm.busy) {
                                    if (entry.kind == "event") vm.openEventModal(entry.id, day)
                                    else vm.openTaskById(entry.id)
                                }
                                .padding(horizontal = 6.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(64.dp)) {
                                Text(
                                    WorkspaceLogic.formatTimeLabel(entry.startAt, day, zone),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = glass.carbonInk
                                )
                                Text(
                                    WorkspaceLogic.formatTimeLabel(entry.endAt, day, zone),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.mutedInk
                                )
                            }
                            // `#1-269` 已排任务行直接展示斩击复选框；固定日程展示空心圆点
                            if (entry.kind == "task") {
                                val matchingTask = vm.tasks.find { it.getString("id") == entry.id }
                                SakugaSlashCheckbox(
                                    checked = entry.done,
                                    onCheckedChange = { checked ->
                                        if (matchingTask != null) {
                                            vm.changeTaskStatus(matchingTask, if (checked) "done" else "todo")
                                        }
                                    },
                                    enabled = !vm.busy && matchingTask != null
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 9.dp)
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color.Transparent)
                                        .border(2.dp, glass.carbonInk, CircleShape)
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = entry.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (entry.done) glass.mutedInk else glass.carbonInk,
                                    textDecoration = if (entry.done) TextDecoration.LineThrough else null
                                )
                                val kindText = when {
                                    entry.kind == "event" -> "固定日程"
                                    entry.done -> "已完成"
                                    else -> "已确认安排"
                                }
                                Text(
                                    text = if (entry.location.isNotBlank()) "$kindText · ${entry.location}" else kindText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.mutedInk
                                )
                            }
                            if (entry.kind == "task" && !entry.done) {
                                TextButton(
                                    onClick = { vm.startFocus(entry.id, entry.title, 25) },
                                    enabled = !vm.busy
                                ) {
                                    Text("专注", color = glass.fogBlue, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val priorityTasksCard: @Composable (Boolean) -> Unit = { stretchHeight ->
        GlassCard(
            cornerRadius = 28.dp,
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
            modifier = if (stretchHeight) Modifier.fillMaxWidth().heightIn(min = 456.dp) else Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("优先任务", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                TextButton(onClick = { vm.requestNavigate("tasks") }, enabled = !vm.busy) {
                    Text("全部 >", color = glass.fogBlue)
                }
            }
            if (topPriorityTasks.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        "今天没待办，正好歇会儿。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = glass.mutedInk
                    )
                    Text(
                        "点快速新增，或把通知文字、截图丢进收集箱，让拾序帮你整理。",
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.mutedInk.copy(alpha = 0.85f)
                    )
                    Spacer(Modifier.height(4.dp))
                    GlassSecondaryButton(onClick = { vm.requestNavigate("inbox") }, enabled = !vm.busy) {
                        Text("去信息收集箱整理 →")
                    }
                }
            } else {
                // `#1-239` 优先待办堆叠塔：勾选时触发斩击特效、砖块右滑与上方卡片重力回弹
                SakugaTodoTower(
                    tasks = topPriorityTasks,
                    zone = zone,
                    enabled = !vm.busy,
                    onOpenTask = { vm.openTask(it) },
                    onCompleteTask = { task ->
                        vm.changeTaskStatus(task, if (task.optString("status") == "done") "todo" else "done")
                    },
                    onMoveTask = { taskId, orderedIds, delta ->
                        vm.movePriorityTask(taskId, orderedIds, delta)
                    }
                )
            }
        }
    }

    val todayAiPilotCard: @Composable () -> Unit = {
        val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
        val hasHistory = vm.assistantMessages.isNotEmpty()
        val isOpen = vm.assistantExpanded
        val llmOnline = vm.llmConfigured
        val modelLabel = if (llmOnline) "DeepSeek · 已连接" else "本地模式"

        GlassCard(strong = true, cornerRadius = 24.dp, contentPadding = PaddingValues(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SakugaThinkingOrb(
                        mode = if (vm.assistantBusy) SakugaOrbMode.SEARCHING else SakugaOrbMode.WORKING,
                        size = 40.dp
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("小序 AI · 全站领航", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = glass.carbonInk)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (llmOnline) Color(0xFFE6FFF0) else Color(0xFFEEEAFA))
                                    .border(1.4.dp, inkColor, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(modelLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = SakugaColors.Ink)
                            }
                        }
                    }
                }
                if (hasHistory) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { vm.toggleAssistantExpanded() }) {
                            Text(if (isOpen) "收起" else "展开", color = glass.mutedInk)
                        }
                        TextButton(onClick = { vm.clearAssistantHistory() }) {
                            Text("清空", color = glass.mutedInk)
                        }
                    }
                }
            }

            if (isOpen && (hasHistory || vm.assistantBusy)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (glass.isDark) Color(0xFF151236) else Color(0xFFF7F6FC))
                        .border(1.6.dp, inkColor, RoundedCornerShape(16.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    vm.assistantMessages.takeLast(6).forEach { turn ->
                        val isUser = turn.role == "user"
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (turn.receipts.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    turn.receipts.forEach { r ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(Color(0xFF9BF2BA))
                                                .border(1.4.dp, inkColor, RoundedCornerShape(999.dp))
                                                .padding(horizontal = 9.dp, vertical = 3.dp)
                                        ) {
                                            Text("✓ $r", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.ExtraBold, color = SakugaColors.Ink)
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 520.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isUser) Color(0xFF5A4FD8) else if (glass.isDark) Color(0xFF211C4F) else Color.White)
                                    .border(1.6.dp, inkColor, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    turn.content,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isUser) Color.White else glass.carbonInk
                                )
                            }
                        }
                    }
                    if (vm.assistantBusy) {
                        Text("小序正在调用 DeepSeek 思考并操作工作空间…", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = vm.assistantDraft,
                    onValueChange = { vm.updateAssistantDraft(it) },
                    placeholder = { Text("告诉小序想做什么......", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    enabled = !vm.assistantBusy,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                )
                GlassPrimaryButton(
                    onClick = { vm.sendAssistantMessage() },
                    enabled = !vm.assistantBusy && vm.assistantDraft.trim().isNotEmpty()
                ) {
                    Text(if (vm.assistantBusy) "思考中…" else "发送")
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple("总结今日重点", "帮我总结一下今天最紧要的待办和安排建议", Color(0xFFFFE77A)),
                    Triple("规划今日排程", "帮我把今天的待办和固定日程排个顺路顺序", Color(0xFF9EDBFF)),
                    Triple("记一条拿快递", "帮我新建一条任务：去菜鸟驿站拿快递，今天18:00前截止，地点菜鸟驿站，预计15分钟", Color(0xFFFFB8DB)),
                    Triple("开启25分专注", "挑出我现在最紧急的一项任务，立刻帮我开启 25 分钟沉浸专注", Color(0xFF9BF2BA))
                ).forEach { (label, prompt, bg) ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(bg)
                            .border(1.4.dp, inkColor, RoundedCornerShape(999.dp))
                            .clickable(enabled = !vm.assistantBusy) { vm.sendAssistantMessage(prompt) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = SakugaColors.Ink)
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().testTag("todayScreen")) {
        val isWide = maxWidth >= 680.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (isWide) 28.dp else 18.dp, vertical = if (isWide) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { todayAiPilotCard() }
            item { TodayRhythmGuardrailsCard(vm) }
            if (isWide) {
                // 平板宽屏双栏布局：左侧展示概览指标与当日时间线，右侧展示等高优先任务卡
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1.62f),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            overviewHeroCard()
                            dailyTimelineCard()
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            priorityTasksCard(true)
                        }
                    }
                }
            } else {
                item { overviewHeroCard() }
                item { dailyTimelineCard() }
                item { priorityTasksCard(false) }
            }
        }
    }

    if (showDayPicker) {
        DayOnlyPickerDialog(
            currentDayKey = day,
            onDismiss = { showDayPicker = false },
            onSelectDay = { vm.selectTodayDay(it) }
        )
    }
}

// 今日总览内嵌状态节奏、顺路集中提醒与 `AI` 隐私介入边界卡（支持可选择、可暂停、可展开查看判断依据）
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayRhythmGuardrailsCard(vm: PilotViewModel) {
    val pulse = vm.rhythmPulse ?: return
    val glass = LocalGlassPalette.current
    val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val guardrails = pulse.optJSONObject("guardrails")
    val prefs = guardrails?.optJSONObject("preferences")
    val isPaused = guardrails?.optBoolean("is_paused", false) == true
    val pausedRem = guardrails?.optInt("paused_remaining_minutes", 0) ?: 0
    val localOnly = prefs?.optBoolean("local_only_privacy", false) == true
    val activeMood = pulse.optString("active_mood", "auto")
    val advice = pulse.optJSONObject("rhythm_advice")
    val opp = pulse.optJSONObject("opportunistic_reminder")
    var showExplain by rememberSaveable { mutableStateOf(false) }

    val moods = listOf(
        "auto" to "自动",
        "energetic" to "充沛",
        "sleep_deprived" to "缺觉",
        "overwhelmed" to "过满",
        "procrastinating" to "拖延"
    )

    GlassCard(cornerRadius = 22.dp, contentPadding = PaddingValues(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isPaused) "主动建议已暂停（剩 ${pausedRem}m）" else "日常节奏与顺路辅助",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = glass.carbonInk
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { vm.toggleLocalOnlyPrivacy() }, enabled = !vm.busy) {
                        Text(
                            text = if (localOnly) "纯本地隐私:开" else "纯本地隐私:关",
                            style = MaterialTheme.typography.labelSmall,
                            color = glass.fogBlue
                        )
                    }
                    TextButton(
                        onClick = { vm.pauseOrResumeAi(minutes = 120, resume = isPaused) },
                        enabled = !vm.busy
                    ) {
                        Text(
                            text = if (isPaused) "恢复建议" else "暂停 2h",
                            style = MaterialTheme.typography.labelSmall,
                            color = glass.carbonInk
                        )
                    }
                }
            }

            if (!isPaused) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    moods.forEach { (key, label) ->
                        val selected = activeMood == key
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) SakugaColors.Primary else Color.Transparent)
                                .border(1.4.dp, inkColor, RoundedCornerShape(999.dp))
                                .clickable(enabled = !vm.busy) { vm.updateRhythmMood(key) }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color.White else glass.carbonInk
                            )
                        }
                    }
                }

                if (advice != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (glass.isDark) Color(0xFF1A1740) else Color(0xFFF3FBF7))
                            .border(1.5.dp, inkColor, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${advice.optString("state_tag")} · ${advice.optString("headline")}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = glass.carbonInk
                        )
                        Text(
                            text = advice.optString("suggestion"),
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.mutedInk
                        )
                        val explain = advice.optJSONObject("explain")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val actType = advice.optString("action_type")
                            GlassSecondaryButton(
                                onClick = {
                                    when (actType) {
                                        "micro_start" -> vm.startFocus(
                                            advice.optString("target_task_id").ifBlank { null },
                                            advice.optString("target_task_title", "10 分钟微启动"),
                                            10
                                        )
                                        "open_disruption_lighten" -> vm.openDisruptionDialog()
                                        "pause_2h", "pause_until_morning" -> vm.pauseOrResumeAi(minutes = 120, resume = false)
                                        else -> vm.requestNavigate("tasks", filterOverride = "pending")
                                    }
                                },
                                enabled = !vm.busy
                            ) {
                                Text(advice.optString("action_label", "查看建议"))
                            }
                            if (explain != null) {
                                TextButton(onClick = { showExplain = !showExplain }) {
                                    Text(if (showExplain) "收起依据" else "为什么这样建议？", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (showExplain && explain != null) {
                            Text(
                                text = "依据：${explain.optString("why")} ${explain.optString("control_hint")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.mutedInk
                            )
                        }
                    }
                }

                if (opp != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (glass.isDark) Color(0xFF1F1B3D) else Color(0xFFFFFBEB))
                            .border(1.5.dp, inkColor, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = opp.optString("headline"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = glass.carbonInk
                        )
                        Text(
                            text = opp.optString("summary"),
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.mutedInk
                        )
                    }
                }
            } else {
                Text(
                    text = "已按你的意愿暂停主动提醒与状态介入，保留全部知情权与手动操作。",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.mutedInk
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    icon: ImageVector,
    label: String,
    value: String,
    unit: String,
    highlightAccent: Boolean = false,
    onClick: (() -> Unit)?,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val glass = LocalGlassPalette.current
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .let { m -> if (onClick != null) m.clickable(enabled = enabled, onClick = onClick) else m }
            .padding(horizontal = 2.dp, vertical = 10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = glass.mutedInk,
                    modifier = Modifier.size(12.dp)
                )
                Text(label, style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.6).sp
                    ),
                    color = if (highlightAccent) glass.fogBlue else glass.carbonInk
                )
                if (unit.isNotBlank()) {
                    Text(
                        text = unit,
                        style = MaterialTheme.typography.labelSmall,
                        color = glass.mutedInk,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeekCalendarScreen(
    vm: PilotViewModel,
    onExportIcs: (filename: String, content: String) -> Unit
) {
    val glass = LocalGlassPalette.current
    val zone = ZoneId.systemDefault()
    val days = remember(vm.weekStart) { WorkspaceLogic.weekDays(vm.weekStart) }
    val today = WorkspaceLogic.todayKey(zone)
    val caption = "${WorkspaceLogic.friendlyDay(days.first())} 至 ${WorkspaceLogic.friendlyDay(days.last())}"

    BoxWithConstraints(modifier = Modifier.fillMaxSize().testTag("calendarScreen")) {
        val isWide = maxWidth >= 820.dp
        val renderDayCard: @Composable (String, Modifier) -> Unit = { dayKey, cardMod ->
            val dayEntries = buildEntriesForDay(vm, dayKey, zone).filter { item ->
                item.kind == "event" || (vm.preferences.showTasks && (vm.preferences.showCompleted || !item.done))
            }
            val dueTasks = vm.tasks.filter { task ->
                task.optString("status") != "done" &&
                    task.optional("deadline").isNotBlank() &&
                    WorkspaceLogic.dayKeyFromIso(task.optional("deadline"), zone) == dayKey
            }
            val isToday = dayKey == today

            GlassCard(
                strong = isToday,
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(16.dp),
                modifier = cardMod
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${WorkspaceLogic.shortWeekday(dayKey)} · ${WorkspaceLogic.dayOfMonth(dayKey)}日",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isToday) glass.fogBlue else glass.carbonInk
                        )
                        if (isToday) GlassBadge("今天", tone = "accent")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        TextButton(onClick = { vm.openQuickAdd(dayKey) }, enabled = !vm.busy) { Text("+ 任务", color = glass.fogBlue) }
                        TextButton(onClick = { vm.openEventModal(null, dayKey) }, enabled = !vm.busy) { Text("+ 日程", color = glass.fogBlue) }
                    }
                }

                if (dayEntries.isEmpty() && dueTasks.isEmpty()) {
                    Text("留一点空白", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                }

                dayEntries.forEach { entry ->
                    val entryShape = RoundedCornerShape(12.dp)
                    Surface(
                        color = if (entry.kind == "event") glass.inputFill else glass.tintWash,
                        shape = entryShape,
                        border = BorderStroke(1.dp, glass.hairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !vm.busy) {
                                if (entry.kind == "event") vm.openEventModal(entry.id, dayKey)
                                else vm.openTaskById(entry.id)
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${WorkspaceLogic.formatTimeLabel(entry.startAt, dayKey, zone)} — ${WorkspaceLogic.formatTimeLabel(entry.endAt, dayKey, zone)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = glass.mutedInk
                            )
                            Text(
                                entry.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = glass.carbonInk,
                                textDecoration = if (entry.done) TextDecoration.LineThrough else null
                            )
                            Text(
                                if (entry.kind == "event") "固定日程（点击编辑）" else if (entry.done) "已完成" else "已确认计划",
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.mutedInk
                            )
                        }
                    }
                }

                dueTasks.forEach { task ->
                    Surface(
                        color = glass.warningBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, glass.warningText.copy(alpha = 0.2f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !vm.busy) { vm.openTask(task) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${WorkspaceLogic.formatTimeLabel(task.getString("deadline"), dayKey, zone)} 截止",
                                style = MaterialTheme.typography.labelSmall,
                                color = glass.warningText
                            )
                            Text(task.getString("title"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = glass.carbonInk)
                            Text("截止提示，不代表已排时段", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (isWide) 28.dp else 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                GlassCard(cornerRadius = 20.dp, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp)) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("周日历", modifier = Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
                        GlassSecondaryButton(
                            onClick = { vm.exportCurrentWeekIcs(onExportIcs) },
                            enabled = !vm.busy,
                            modifier = Modifier.testTag("exportCalendarButton")
                        ) {
                            Text("导出本周 ICS")
                        }
                    }
                    HorizontalDivider(color = glass.hairline)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassSecondaryButton(onClick = { vm.shiftCalendarWeek(-7) }, enabled = !vm.busy) { Text("← 上周") }
                            GlassSecondaryButton(onClick = { vm.resetCalendarToCurrentWeek() }, enabled = !vm.busy) { Text("本周") }
                            GlassSecondaryButton(onClick = { vm.shiftCalendarWeek(7) }, enabled = !vm.busy) { Text("下周 →") }
                        }
                        Text(caption, modifier = Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelLarge, color = glass.carbonInk)
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("● 固定日程", style = MaterialTheme.typography.labelSmall, color = glass.carbonInk)
                        Text("● 已排任务", style = MaterialTheme.typography.labelSmall, color = glass.fogBlue)
                        Text("● 截止事项（非已排时段）", style = MaterialTheme.typography.labelSmall, color = glass.warningText)
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // `#1-267` 周日历顶栏显示过滤涂抹开关
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("显示已排任务", style = MaterialTheme.typography.labelSmall, color = glass.carbonInk)
                            SakugaSmearToggle(
                                checked = vm.preferences.showTasks,
                                onCheckedChange = { checked -> vm.updateWorkspacePreferences { it.copy(showTasks = checked) } },
                                enabled = !vm.busy
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("含已完成", style = MaterialTheme.typography.labelSmall, color = if (vm.preferences.showTasks) glass.carbonInk else glass.mutedInk)
                            SakugaSmearToggle(
                                checked = vm.preferences.showCompleted,
                                onCheckedChange = { checked -> vm.updateWorkspacePreferences { it.copy(showCompleted = checked) } },
                                enabled = !vm.busy && vm.preferences.showTasks
                            )
                        }
                    }
                }
            }

            if (vm.plans.optJSONObject("confirmed")?.optBoolean("is_stale") == true) {
                item {
                    GlassCard(cornerRadius = 16.dp, contentPadding = PaddingValues(14.dp)) {
                        Text(
                            "当前计划有变化，请前往生活计划重新核对。日历里的任务时段来自上次确认。",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.warningText
                        )
                    }
                }
            }

            if (isWide) {
                items(days.chunked(2), key = { it.first() }) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        renderDayCard(pair[0], Modifier.weight(1f))
                        if (pair.size > 1) {
                            renderDayCard(pair[1], Modifier.weight(1f))
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                items(days, key = { it }) { dayKey ->
                    renderDayCard(dayKey, Modifier.fillMaxWidth())
                }
            }

            item {
                Text(
                    "未确认的方案不会进入日历。导出的 ICS 文件可导入手机系统日历或常用日程工具。",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.mutedInk
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickAddDialog(vm: PilotViewModel) {
    if (!vm.showQuickAdd) return
    val glass = LocalGlassPalette.current
    val draft = vm.quickDraft
    val inkColor = if (glass.isDark) SakugaColors.DarkInk else SakugaColors.Ink
    val shadeColor = if (glass.isDark) SakugaColors.DarkShade else SakugaColors.Shade
    val zone = remember { ZoneId.systemDefault() }

    data class QuickTpl(
        val label: String,
        val bg: Color,
        val title: String,
        val loc: String,
        val mins: String,
        val pri: String,
        val tags: String,
        val notes: String
    )
    val templates = remember {
        listOf(
            QuickTpl("拿快递", Color(0xFFFFE77A), "去菜鸟驿站拿快递", "菜鸟驿站", "15", "normal", "跑腿, 生活", "提前截好取件码，顺路带回宿舍。"),
            QuickTpl("图书馆还书", Color(0xFF9EDBFF), "去图书馆还书", "图书馆", "20", "normal", "学习, 跑腿", "顺便查看有没有快到期的借阅。"),
            QuickTpl("实验/作业", Color(0xFFFFB8DB), "完成实验报告与作业", "图书馆自习区", "60", "high", "学习, 项目", "先列提纲再补数据图表与结论。"),
            QuickTpl("打印资料", Color(0xFF9BF2BA), "打印讲义与报名材料", "打印店", "15", "normal", "跑腿, 学习", "先导出 PDF，防止格式错位。"),
            QuickTpl("整理复盘", Color(0xFFDDD8FF), "整理本周日程与手帐", "宿舍", "30", "low", "生活, 整理", "清点未完成事项并标出下周重点。")
        )
    }

    fun applyDeadlinePreset(daysAdd: Long, hour: Int) {
        val dayKey = LocalDate.now(zone).plusDays(daysAdd).toString()
        val iso = WorkspaceLogic.dayStartIso(dayKey, hour, 0, zone)
        vm.updateQuickDraft(draft.copy(deadline = iso, originalDeadline = iso))
    }

    Dialog(
        onDismissRequest = { vm.closeQuickAdd() },
        properties = DialogProperties(
            dismissOnBackPress = !vm.busy,
            dismissOnClickOutside = !vm.busy,
            usePlatformDefaultWidth = false
        )
    ) {
        GlassCard(
            strong = true,
            cornerRadius = 26.dp,
            contentPadding = PaddingValues(20.dp),
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxWidth(0.92f)
                .heightIn(max = 740.dp)
                .testTag("quickAddDialog")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFFFF5FA8))
                                .border(1.5.dp, inkColor, RoundedCornerShape(999.dp))
                                .padding(horizontal = 9.dp, vertical = 2.dp)
                        ) {
                            Text("快速新建", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black, color = Color.White)
                        }
                        Text("快速新增任务", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = glass.carbonInk)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassSecondaryButton(
                            onClick = {
                                vm.closeQuickAdd()
                                vm.openVoiceStudio("inbox")
                            },
                            enabled = !vm.busy
                        ) { Text("语音填单") }
                        TextButton(onClick = { vm.closeQuickAdd() }, enabled = !vm.busy) { Text("关闭", color = glass.mutedInk) }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    vm.error?.let { err ->
                        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                            Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp))
                        }
                    }

                    // 一键填入高频校园与生活场景模板
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            templates.forEach { tpl ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(tpl.bg)
                                        .border(1.6.dp, inkColor, RoundedCornerShape(999.dp))
                                        .clickable(enabled = !vm.busy) {
                                            vm.updateQuickDraft(
                                                draft.copy(
                                                    title = tpl.title,
                                                    location = tpl.loc,
                                                    durationMinutes = tpl.mins,
                                                    priority = tpl.pri,
                                                    tagsText = tpl.tags,
                                                    notes = tpl.notes
                                                )
                                            )
                                        }
                                        .padding(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Text(tpl.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = SakugaColors.Ink)
                                }
                            }
                        }
                    }

                    // 快捷截止时间预设胶囊
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("快捷截止时间", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = glass.carbonInk)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                Triple("今天 18:00", 0L, 18),
                                Triple("今晚 21:00", 0L, 21),
                                Triple("明早 10:00", 1L, 10),
                                Triple("明晚 18:00", 1L, 18)
                            ).forEach { (label, days, hr) ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (glass.isDark) Color(0xFF28235C) else Color(0xFFEEEAFA))
                                        .border(1.4.dp, inkColor, RoundedCornerShape(999.dp))
                                        .clickable(enabled = !vm.busy) { applyDeadlinePreset(days, hr) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = glass.carbonInk)
                                }
                            }
                        }
                    }

                    // `#1-267` 高优加急涂抹开关与 `#1-268` 预计耗时拖影滑块
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("标记为高优先级加急", style = MaterialTheme.typography.labelLarge, color = glass.carbonInk)
                        SakugaSmearToggle(
                            checked = draft.priority == "high",
                            onCheckedChange = { urgent -> vm.updateQuickDraft(draft.copy(priority = if (urgent) "high" else "normal")) },
                            enabled = !vm.busy
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(15, 30, 45, 60, 90).forEach { mins ->
                                val active = draft.durationMinutes.toIntOrNull() == mins
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (active) Color(0xFFFFE77A) else if (glass.isDark) Color(0xFF28235C) else Color(0xFFEEEAFA))
                                        .border(1.4.dp, inkColor, RoundedCornerShape(999.dp))
                                        .clickable(enabled = !vm.busy) { vm.updateQuickDraft(draft.copy(durationMinutes = mins.toString())) }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("${mins}分", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (active) SakugaColors.Ink else glass.carbonInk)
                                }
                            }
                        }
                        SakugaDragTrailSlider(
                            value = (draft.durationMinutes.toIntOrNull() ?: 30).coerceIn(5, 180).toFloat(),
                            onValueChange = { snapped ->
                                vm.updateQuickDraft(draft.copy(durationMinutes = snapped.toInt().coerceIn(5, 180).toString()))
                            },
                            valueRange = 5f..180f,
                            step = 5f,
                            unitSuffix = "分",
                            enabled = !vm.busy
                        )
                    }

                    // 常用标签多选胶囊（上限 5 个）
                    val currentTags = draft.tagsText.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("学习", "生活", "跑腿", "项目", "健康", "整理").forEach { tag ->
                            val selected = currentTags.contains(tag)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (selected) Color(0xFFFFE77A) else if (glass.isDark) Color(0xFF28235C) else Color(0xFFEEEAFA))
                                    .border(1.4.dp, inkColor, RoundedCornerShape(999.dp))
                                    .clickable(enabled = !vm.busy) {
                                        val next = if (selected) currentTags - tag else (currentTags + tag).take(5)
                                        vm.updateQuickDraft(draft.copy(tagsText = next.joinToString(", ")))
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    if (selected) "✓ $tag" else "+ $tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) SakugaColors.Ink else glass.carbonInk
                                )
                            }
                        }
                    }

                    TaskDraftFieldsEditor(
                        draft = draft,
                        onDraftChange = vm::updateQuickDraft,
                        enabled = !vm.busy,
                        titleTag = "quickTitle"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassSecondaryButton(onClick = { vm.closeQuickAdd() }, enabled = !vm.busy) { Text("取消") }
                    Spacer(Modifier.width(10.dp))
                    GlassPrimaryButton(
                        onClick = { vm.submitQuickAdd() },
                        enabled = !vm.busy && draft.title.trim().isNotEmpty(),
                        modifier = Modifier.testTag("quickSaveButton")
                    ) {
                        Text(if (vm.busy) "正在保存…" else "保存任务")
                    }
                }
            }
        }
    }
}

@Composable
fun EventEditorDialog(vm: PilotViewModel) {
    val modal = vm.eventModal ?: return
    val glass = LocalGlassPalette.current
    var confirmDelete by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = { vm.closeEventModal() },
        properties = DialogProperties(
            dismissOnBackPress = !vm.busy,
            dismissOnClickOutside = !vm.busy,
            usePlatformDefaultWidth = false
        )
    ) {
        GlassCard(
            strong = true,
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(22.dp),
            modifier = Modifier
                .widthIn(max = 500.dp)
                .fillMaxWidth(0.90f)
                .testTag("eventEditorDialog")
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (modal.id == null) "添加固定日程" else "编辑固定日程",
                        style = MaterialTheme.typography.titleLarge,
                        color = glass.carbonInk
                    )
                    TextButton(onClick = { vm.closeEventModal() }, enabled = !vm.busy) { Text("关闭", color = glass.mutedInk) }
                }

                vm.error?.let { err ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                        Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp))
                    }
                }

                OutlinedTextField(
                    value = modal.title,
                    onValueChange = { text -> vm.updateEventModal { it.copy(title = text) } },
                    label = { Text("日程名称") },
                    singleLine = true,
                    enabled = !vm.busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = glassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("modalEventTitle")
                )

                DateTimePickerField(
                    label = "日程开始",
                    value = modal.startAt,
                    onValueChange = { iso -> vm.updateEventModal { it.copy(startAt = iso) } },
                    enabled = !vm.busy,
                    allowClear = false,
                    showQuickPresets = false
                )

                DateTimePickerField(
                    label = "日程结束",
                    value = modal.endAt,
                    onValueChange = { iso -> vm.updateEventModal { it.copy(endAt = iso) } },
                    enabled = !vm.busy,
                    allowClear = false,
                    showQuickPresets = false
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (modal.id != null) {
                        TextButton(onClick = { confirmDelete = true }, enabled = !vm.busy) {
                            Text("删除日程", color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassSecondaryButton(onClick = { vm.closeEventModal() }, enabled = !vm.busy) { Text("取消") }
                        GlassPrimaryButton(
                            onClick = { vm.submitEventModal() },
                            enabled = !vm.busy && modal.title.trim().isNotEmpty() &&
                                WorkspaceLogic.isValidPositiveRange(modal.startAt, modal.endAt)
                        ) {
                            Text("保存日程")
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete && modal.id != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除固定日程？") },
            text = { Text("这段时间将重新可用。已确认计划保留，需局部调整后重新确认。") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.deleteEvent(modal.id) }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}
