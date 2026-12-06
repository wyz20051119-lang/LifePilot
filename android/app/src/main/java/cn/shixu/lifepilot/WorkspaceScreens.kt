package cn.shixu.lifepilot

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
        GlassCard(cornerRadius = 28.dp, contentPadding = PaddingValues(horizontal = 26.dp, vertical = 24.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassIconCircleButton(
                        onClick = { vm.openWorkspaceSearch() },
                        icon = LifePilotIcons.Search,
                        contentDescription = "搜索任务",
                        enabled = !vm.busy
                    )
                    GlassIconCircleButton(
                        onClick = { vm.refreshWorkspace() },
                        icon = LifePilotIcons.Refresh,
                        contentDescription = "刷新数据",
                        enabled = !vm.busy
                    )
                    // #1-248 Liquid Create Menu: morphing capsule expanding into 5 colorful quick actions
                    SakugaLiquidCreateMenu(
                        enabled = !vm.busy,
                        items = listOf(
                            SakugaCreateMenuItem(
                                title = "快速记任务",
                                subtitle = "秒建待办与截止时间",
                                badgeColor = Color(0xFFFFE77A),
                                icon = LifePilotIcons.Tasks,
                                onClick = { vm.openQuickAdd(day) }
                            ),
                            SakugaCreateMenuItem(
                                title = "添加固定日程",
                                subtitle = "课程、会议或固定占位",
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
                                title = "突发一键重排",
                                subtitle = "一句话生成双策略应急方案",
                                badgeColor = Color(0xFFFFCB91),
                                icon = LifePilotIcons.Bolt,
                                onClick = { vm.openDisruptionDialog() }
                            ),
                            SakugaCreateMenuItem(
                                title = "拍课表导入",
                                subtitle = "OCR 识图批量写入周日历",
                                badgeColor = Color(0xFF9BF2BA),
                                icon = LifePilotIcons.ScanImport,
                                onClick = { vm.openScheduleImportDialog() }
                            )
                        )
                    )
                    GlassPrimaryButton(
                        onClick = { vm.openQuickAdd(day) },
                        enabled = !vm.busy,
                        modifier = Modifier.testTag("todayQuickAdd")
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
                    unit = "",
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

            // #1-270 Storm Progress Bar tracking today's completion momentum!
            val totalForProgress = pendingTasks.size + completedOnDayCount
            val todayProgress = if (totalForProgress == 0) 0f else completedOnDayCount.toFloat() / totalForProgress.toFloat()
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("今日推进风暴进度", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                    Text(
                        if (totalForProgress == 0) "待开启" else "${(todayProgress * 100).toInt()}%（$completedOnDayCount / $totalForProgress）",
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("当日时间线", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { vm.planSelectedDay(day) }, enabled = !vm.busy) {
                        Text("安排这一天", color = glass.fogBlue)
                    }
                    GlassSecondaryButton(
                        onClick = { showDayPicker = true },
                        enabled = !vm.busy,
                        modifier = Modifier.height(38.dp).testTag("todayDateButton")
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
                            "计划有待更新。时间线展示上次确认的安排。",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.carbonInk,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.requestNavigate("plans") }, enabled = !vm.busy) {
                            Text("查看调整", color = glass.fogBlue)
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
                    Text("时间还留着空白", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                    Text("添加固定日程，或为待办生成一份安排。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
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
                            // Exact Web .timeline-node: hollow ring for fixed event, solid carbon dot for confirmed task
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (entry.kind == "task") glass.carbonInk else Color.Transparent)
                                    .border(1.8.dp, glass.carbonInk, CircleShape)
                            )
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
                        "没有待办事项。享受这份轻松吧。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = glass.mutedInk
                    )
                    Text(
                        "你可以直接快速新增，或到信息收集箱贴入一段通知/截图，让拾序帮你整理。",
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.mutedInk.copy(alpha = 0.85f)
                    )
                    Spacer(Modifier.height(4.dp))
                    GlassSecondaryButton(onClick = { vm.requestNavigate("inbox") }, enabled = !vm.busy) {
                        Text("去信息收集箱整理 →")
                    }
                }
            } else {
                // #1-239 Stacked To-Do Tower: candy-colored cel-shaded bricks with slash VFX & gravity drop!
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

    BoxWithConstraints(modifier = Modifier.fillMaxSize().testTag("todayScreen")) {
        val isWide = maxWidth >= 820.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (isWide) 28.dp else 18.dp, vertical = if (isWide) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (isWide) {
                // Serene 2-column Tablet layout: Left (Overview + Timeline) / Right (Balanced Priority Card)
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
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = glass.mutedInk,
                    modifier = Modifier.size(13.dp)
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

@Composable
fun WeekCalendarScreen(
    vm: PilotViewModel,
    onExportIcs: (filename: String, content: String) -> Unit
) {
    val glass = LocalGlassPalette.current
    val zone = ZoneId.systemDefault()
    val days = remember(vm.weekStart) { WorkspaceLogic.weekDays(vm.weekStart) }
    val today = WorkspaceLogic.todayKey(zone)
    val caption = "${WorkspaceLogic.friendlyDay(days.first())} — ${WorkspaceLogic.friendlyDay(days.last())}"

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
                GlassCard(cornerRadius = 20.dp, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("周日历", style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
                            Text("把固定的时间与想做的事，放在同一张日历里。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                        }
                        GlassSecondaryButton(
                            onClick = { vm.exportCurrentWeekIcs(onExportIcs) },
                            enabled = !vm.busy,
                            modifier = Modifier.testTag("exportCalendarButton")
                        ) {
                            Text("导出本周 ICS")
                        }
                    }
                    HorizontalDivider(color = glass.hairline)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            GlassSecondaryButton(onClick = { vm.shiftCalendarWeek(-7) }, enabled = !vm.busy) { Text("← 上周") }
                            GlassSecondaryButton(onClick = { vm.resetCalendarToCurrentWeek() }, enabled = !vm.busy) { Text("本周") }
                            GlassSecondaryButton(onClick = { vm.shiftCalendarWeek(7) }, enabled = !vm.busy) { Text("下周 →") }
                        }
                        Text(caption, style = MaterialTheme.typography.labelLarge, color = glass.carbonInk)
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("● 固定日程", style = MaterialTheme.typography.labelSmall, color = glass.carbonInk)
                        Text("● 已排任务", style = MaterialTheme.typography.labelSmall, color = glass.fogBlue)
                        Text("● 截止事项（非已排时段）", style = MaterialTheme.typography.labelSmall, color = glass.warningText)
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

@Composable
fun QuickAddDialog(vm: PilotViewModel) {
    if (!vm.showQuickAdd) return
    val glass = LocalGlassPalette.current
    val draft = vm.quickDraft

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
            cornerRadius = 24.dp,
            contentPadding = PaddingValues(22.dp),
            modifier = Modifier
                .widthIn(max = 540.dp)
                .fillMaxWidth(0.90f)
                .heightIn(max = 680.dp)
                .testTag("quickAddDialog")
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
                    Text("快速新增任务", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                    TextButton(onClick = { vm.closeQuickAdd() }, enabled = !vm.busy) { Text("关闭", color = glass.mutedInk) }
                }
                Text(
                    "已经想清楚的事，直接记下来。保存后成为正式任务，原文仍可追溯。",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.mutedInk
                )

                vm.error?.let { err ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                        Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(10.dp))
                    }
                }

                TaskDraftFieldsEditor(
                    draft = draft,
                    onDraftChange = vm::updateQuickDraft,
                    enabled = !vm.busy,
                    titleTag = "quickTitle"
                )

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
