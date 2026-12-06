package cn.shixu.lifepilot

import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.ZoneId
import java.util.UUID
import kotlin.math.roundToInt

private fun slotText(item: JSONObject?): String {
    if (item == null) return "无安排"
    return WorkspaceLogic.formatSlot(item.optional("start_at"), item.optional("end_at"), ZoneId.systemDefault())
}

private fun metricsSummary(metrics: JSONObject?): String {
    if (metrics == null) return ""
    val scheduled = metrics.optInt("scheduled_count", 0)
    val unscheduled = metrics.optInt("unscheduled_count", 0)
    val moved = metrics.optInt("moved_count", 0)
    val shift = metrics.optDouble("shift_minutes", 0.0)
    val shiftStr = if (shift % 1.0 == 0.0) shift.toInt().toString() else shift.toString()
    val saved = metrics.optInt("saved_buffer_minutes", 0)
    val savedSuffix = if (saved > 0) " · 顺路省 $saved 分钟" else ""
    return "已安排 $scheduled 项 · 未安排 $unscheduled 项 · 移动 $moved 项 · 累计移动 $shiftStr 分钟$savedSuffix"
}

@Composable
fun PlanningScreen(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var eventBaseline by rememberSaveable { mutableStateOf<String?>(null) }
    var eventCreateKey by rememberSaveable { mutableStateOf(UUID.randomUUID().toString()) }
    var title by rememberSaveable { mutableStateOf("") }
    var eventStart by rememberSaveable { mutableStateOf(WorkspaceLogic.dayStartIso(WorkspaceLogic.todayKey(), 9, 0)) }
    var eventEnd by rememberSaveable { mutableStateOf(WorkspaceLogic.dayStartIso(WorkspaceLogic.todayKey(), 10, 0)) }
    var deleting by remember { mutableStateOf<String?>(null) }

    val scroll = rememberLazyListState()
    LaunchedEffect(vm.plans) { scroll.scrollToItem(0) }

    val validWindow = WorkspaceLogic.isValidPositiveRange(vm.planStart, vm.planEnd, maxDays = 7)
    val validBuffer = vm.planBuffer.toIntOrNull()?.let { it in 0..120 } == true

    val headerCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 26.dp, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 22.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("生活计划", style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
                    Text(
                        "先留出固定时间，再结合夜间作息、场馆开放时段与同地点顺路连办，生成由你确认的生活方案。",
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.mutedInk
                    )
                }
                GlassSecondaryButton(onClick = { vm.requestNavigate("plans") }, enabled = !vm.busy) {
                    Text("刷新计划")
                }
            }
        }
    }

    val planWindowCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 28.dp, contentPadding = PaddingValues(24.dp)) {
            Text("安排时间范围", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
            Text("最多 7 天。生成仅创建待确认方案，确认后才替换当前计划。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)

            DateTimePickerField(
                label = "安排开始",
                value = vm.planStart,
                onValueChange = { vm.updatePlanWindow(start = it) },
                enabled = !vm.busy,
                allowClear = false,
                showQuickPresets = false,
                fieldTag = "planStart"
            )

            DateTimePickerField(
                label = "安排结束",
                value = vm.planEnd,
                onValueChange = { vm.updatePlanWindow(end = it) },
                enabled = !vm.busy,
                allowClear = false,
                showQuickPresets = false,
                fieldTag = "planEnd"
            )

            if (!validWindow && vm.planStart.isNotBlank() && vm.planEnd.isNotBlank()) {
                Text("结束时间须晚于开始时间，且跨度不超过 7 天。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Text("缓冲时间（快拖体验 #1-268 拖影滑块，0–120 分钟）", style = MaterialTheme.typography.labelLarge, color = glass.carbonInk)
            SakugaDragTrailSlider(
                value = (vm.planBuffer.toIntOrNull() ?: 10).coerceIn(0, 120).toFloat(),
                onValueChange = { snapped ->
                    vm.updatePlanWindow(buffer = snapped.toInt().coerceIn(0, 120).toString())
                },
                valueRange = 0f..120f,
                step = 5f,
                unitSuffix = "分",
                enabled = !vm.busy
            )

            OutlinedTextField(
                value = vm.planBuffer,
                onValueChange = { vm.updatePlanWindow(buffer = it) },
                label = { Text("缓冲分钟（0–120）") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = glassTextFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                enabled = !vm.busy,
                isError = !validBuffer,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("自动避开夜间作息时段（23:00–08:00）", style = MaterialTheme.typography.bodyMedium, color = glass.carbonInk)
                SakugaSmearToggle(
                    checked = vm.respectRestHours,
                    onCheckedChange = { vm.updatePlanWindow(restHours = it) },
                    enabled = !vm.busy
                )
            }

            GlassPrimaryButton(
                onClick = {
                    vm.generatePlan(
                        JSONObject()
                            .put("start_at", vm.planStart.trim())
                            .put("end_at", vm.planEnd.trim())
                            .put("buffer_minutes", vm.planBuffer.trim().toInt())
                            .put("respect_rest_hours", vm.respectRestHours)
                    )
                },
                enabled = !vm.busy && validWindow && validBuffer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("生成安排方案")
            }
        }
    }

    val fixedEventsCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 28.dp, contentPadding = PaddingValues(24.dp)) {
            Text(
                if (editId == null) "添加固定日程" else "修改固定日程",
                style = MaterialTheme.typography.titleLarge,
                color = glass.carbonInk
            )
            Text("课程、会议等不可移动的时间，日程之间不能重叠。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("日程名称") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = glassTextFieldColors(),
                enabled = !vm.busy,
                modifier = Modifier.fillMaxWidth()
            )

            DateTimePickerField(
                label = "日程开始",
                value = eventStart,
                onValueChange = { eventStart = it },
                enabled = !vm.busy,
                allowClear = false,
                showQuickPresets = false
            )

            DateTimePickerField(
                label = "日程结束",
                value = eventEnd,
                onValueChange = { eventEnd = it },
                enabled = !vm.busy,
                allowClear = false,
                showQuickPresets = false
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassPrimaryButton(
                    onClick = {
                        vm.saveInlineEvent(
                            id = editId,
                            fields = JSONObject()
                                .put("title", title.trim())
                                .put("start_at", eventStart.trim())
                                .put("end_at", eventEnd.trim()),
                            baseline = eventBaseline?.let(::JSONObject),
                            idempotencyKey = eventCreateKey
                        ) {
                            editId = null
                            eventBaseline = null
                            eventCreateKey = UUID.randomUUID().toString()
                            title = ""
                        }
                    },
                    enabled = !vm.busy && title.isNotBlank() && title.length <= 200 &&
                        WorkspaceLogic.isValidPositiveRange(eventStart, eventEnd),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("保存固定日程")
                }
                if (editId != null) {
                    GlassSecondaryButton(
                        onClick = {
                            editId = null
                            eventBaseline = null
                            title = ""
                        },
                        enabled = !vm.busy
                    ) { Text("取消编辑") }
                }
            }

            if (vm.events.isNotEmpty()) {
                HorizontalDivider(color = glass.hairline)
                vm.events.forEach { event ->
                    Surface(
                        color = glass.inputFill.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, glass.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(event.getString("title"), style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                                Text(slotText(event), style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                            }
                            Row {
                                TextButton(
                                    onClick = {
                                        editId = event.getString("id")
                                        eventBaseline = event.toString()
                                        title = event.getString("title")
                                        eventStart = event.getString("start_at")
                                        eventEnd = event.getString("end_at")
                                    },
                                    enabled = !vm.busy
                                ) { Text("编辑", color = glass.fogBlue) }
                                TextButton(
                                    onClick = { deleting = event.getString("id") },
                                    enabled = !vm.busy
                                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            } else {
                Text("还没有固定日程。课程、会议等固定时间可在上方添加。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
            }
        }
    }

    val boundaryCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 22.dp, contentPadding = PaddingValues(20.dp)) {
            Text("时空排程原则", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
            Text(
                "• 同地点顺路连办：相邻任务在同一地点时自动省去往返缓冲。\n• 场馆开放与作息约束：尊重图书馆/驿站开放时段及夜间休息。\n• 决定权始终在你：所有排程方案需由你核对差异并确认后才生效。",
                style = MaterialTheme.typography.bodySmall,
                color = glass.mutedInk
            )
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 820.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("planningList"),
            state = scroll,
            contentPadding = PaddingValues(horizontal = if (isWide) 28.dp else 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { headerCard() }

            vm.plans.optJSONObject("proposal")?.let { plan ->
                item(key = "proposal") { PlanCard(plan = plan, proposal = true, vm = vm) }
            }
            vm.plans.optJSONObject("confirmed")?.let { plan ->
                item(key = "confirmed") { PlanCard(plan = plan, proposal = false, vm = vm) }
            }

            if (isWide) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(modifier = Modifier.weight(1.3f)) {
                            planWindowCard()
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            fixedEventsCard()
                            boundaryCard()
                        }
                    }
                }
            } else {
                item { planWindowCard() }
                item { fixedEventsCard() }
            }
        }
    }

    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除固定日程？") },
            text = { Text("这段时间将重新可用。已确认计划保留，需局部调整后重新确认。") },
            confirmButton = {
                TextButton(onClick = { deleting = null; vm.deleteEvent(id) }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanCard(plan: JSONObject, proposal: Boolean, vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    val context = LocalContext.current
    val planId = plan.getString("id")
    val alternatives = plan.optJSONArray("alternatives")?.objects().orEmpty()
    val selectedOption = vm.planChoices[planId] ?: plan.optString("selected_option", "stable")
    val activeAlt = if (proposal) alternatives.find { it.optString("key") == selectedOption } else null

    val effectiveItems = (activeAlt?.optJSONArray("items") ?: plan.getJSONArray("items")).objects()
    val effectiveUnscheduled = (activeAlt?.optJSONArray("unscheduled") ?: plan.getJSONArray("unscheduled")).objects()
    val effectiveChanges = (activeAlt?.optJSONArray("changes") ?: plan.getJSONArray("changes")).objects()
    val effectiveMetrics = activeAlt?.optJSONObject("metrics") ?: plan.optJSONObject("metrics")

    var expandUnscheduled by rememberSaveable { mutableStateOf(false) }

    GlassCard(
        strong = proposal,
        cornerRadius = 22.dp,
        modifier = Modifier.fillMaxWidth().testTag(if (proposal) "proposalCard" else "confirmedCard")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (proposal) "待确认方案" else "已确认计划",
                style = MaterialTheme.typography.titleLarge,
                color = glass.carbonInk
            )
            GlassBadge(
                text = if (proposal) "等待确认" else "当前生效",
                tone = if (proposal) "warning" else "success"
            )
        }
        Text("${slotText(plan)} · 缓冲 ${plan.getInt("buffer_minutes")} 分钟", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)

        if (proposal && alternatives.isNotEmpty()) {
            Surface(
                color = glass.tintWash,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, glass.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("选择调整取舍", style = MaterialTheme.typography.titleSmall, color = glass.carbonInk)
                    Text("对比两种排程策略的覆盖率与移动代价，仅确认当前选中方案。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                    // #2-130 Decision Tree Path lighting up the chosen planning branch in gold & sakura!
                    SakugaDecisionTreeBanner(selectedStrategyKey = selectedOption)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        alternatives.forEach { alt ->
                            val key = alt.getString("key")
                            GlassSecondaryButton(
                                onClick = { vm.choosePlanStrategy(planId, key) },
                                enabled = !vm.busy,
                                selected = selectedOption == key
                            ) {
                                Text(alt.getString("label"))
                            }
                        }
                    }
                    alternatives.forEach { alt ->
                        Text(
                            "${alt.getString("label")}：${metricsSummary(alt.optJSONObject("metrics"))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.carbonInk
                        )
                    }
                }
            }
        } else if (proposal && !plan.isNull("base_plan_id")) {
            Text("保留原安排与重新安排得到相同的任务时段。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
        }

        if (effectiveMetrics != null) {
            val strategySuffix = if (!proposal && plan.optString("selected_option").isNotBlank()) {
                " · ${if (plan.optString("selected_option") == "rebuild") "重新安排" else "保留原安排"}"
            } else ""
            Text(
                "${if (proposal) "当前选择" else "确认结果"}：${metricsSummary(effectiveMetrics)}$strategySuffix",
                style = MaterialTheme.typography.labelLarge,
                color = glass.fogBlue
            )
        }

        if (plan.getBoolean("is_stale")) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "任务或日程已变化，请重新生成或局部调整后再确认。",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (effectiveItems.isEmpty()) {
            Text("暂无可安排的任务。", color = glass.mutedInk)
        } else {
            effectiveItems.forEach { item ->
                Surface(
                    color = glass.inputFill.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, glass.hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(item.getString("title"), style = MaterialTheme.typography.titleMedium, color = glass.carbonInk, modifier = Modifier.weight(1f))
                            if (item.optBoolean("chained_with_previous", false)) {
                                GlassBadge("顺路连办 · 省 ${item.optInt("buffer_saved_minutes", 0)} 分钟", tone = "success")
                            }
                        }
                        Text(slotText(item), style = MaterialTheme.typography.bodySmall, color = glass.carbonInk)
                        val loc = item.optional("location").ifBlank { "地点待补充" }
                        val venue = item.optional("venue_hours").takeIf { it.isNotBlank() }?.let { " · 开放 $it" }.orEmpty()
                        Text("$loc$venue", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                        if (!proposal) {
                            TextButton(
                                onClick = {
                                    val startMs = WorkspaceLogic.parseInstant(item.optional("start_at"))?.toEpochMilli()
                                    val endMs = WorkspaceLogic.parseInstant(item.optional("end_at"))?.toEpochMilli()
                                    if (startMs != null && endMs != null) {
                                        val calIntent = Intent(Intent.ACTION_INSERT).apply {
                                            data = CalendarContract.Events.CONTENT_URI
                                            putExtra(CalendarContract.Events.TITLE, item.getString("title"))
                                            putExtra(CalendarContract.Events.EVENT_LOCATION, item.optional("location"))
                                            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                                            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
                                            putExtra(CalendarContract.Events.DESCRIPTION, "由拾序 LifePilot 规划确认")
                                        }
                                        runCatching { context.startActivity(calIntent) }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text("写入系统日历 →", style = MaterialTheme.typography.labelMedium, color = glass.fogBlue)
                            }
                        }
                    }
                }
            }
        }

        val fixedEvents = plan.getJSONArray("fixed_events").objects()
        if (fixedEvents.isNotEmpty()) {
            Text(
                "已避开固定日程：${fixedEvents.joinToString("、") { it.getString("title") }}",
                style = MaterialTheme.typography.bodySmall,
                color = glass.mutedInk
            )
        }

        if (effectiveUnscheduled.isNotEmpty()) {
            TextButton(onClick = { expandUnscheduled = !expandUnscheduled }) {
                Text("未安排事项 · ${effectiveUnscheduled.size} 项（${if (expandUnscheduled) "收起" else "展开查看原因"}）", color = glass.fogBlue)
            }
            if (expandUnscheduled) {
                effectiveUnscheduled.forEach { item ->
                    Text("未安排：${item.getString("title")}\n${item.getString("reason")}", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                }
            }
        }

        if (proposal && !plan.isNull("base_plan_id")) {
            HorizontalDivider(color = glass.hairline)
            Text("调整依据与前后对比", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
            effectiveChanges.forEach { change ->
                val label = mapOf(
                    "added" to "新增安排",
                    "moved" to "时间调整",
                    "removed" to "移出安排",
                    "unchanged" to "保留原安排"
                )[change.getString("kind")] ?: change.getString("kind")
                Text(
                    "${change.getString("title")} · $label\n${slotText(change.optJSONObject("before"))} → ${slotText(change.optJSONObject("after"))}\n${change.getString("reason")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.mutedInk
                )
            }
        }

        val warnings = plan.getJSONArray("warnings")
        Text(
            (0 until warnings.length()).joinToString("\n") { warnings.getString(it) },
            style = MaterialTheme.typography.bodySmall,
            color = glass.mutedInk
        )

        if (proposal) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassPrimaryButton(
                    onClick = { vm.planAction(planId, "confirm") },
                    enabled = !vm.busy && !plan.getBoolean("is_stale"),
                    modifier = Modifier.weight(1f)
                ) { Text("确认方案") }
                GlassSecondaryButton(
                    onClick = { vm.planAction(planId, "reject") },
                    enabled = !vm.busy,
                    modifier = Modifier.weight(1f)
                ) { Text("取消方案") }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassSecondaryButton(
                    onClick = { vm.planAction(planId, "replan") },
                    enabled = !vm.busy,
                    modifier = Modifier.weight(1f)
                ) { Text("局部调整") }
                if (effectiveItems.isNotEmpty()) {
                    GlassSecondaryButton(
                        onClick = {
                            val summary = WorkspaceLogic.formatPlanShareSummary(
                                windowStartIso = plan.optional("start_at"),
                                windowEndIso = plan.optional("end_at"),
                                items = effectiveItems.map { item ->
                                    val loc = item.optional("location")
                                    val chain = if (item.optBoolean("chained_with_previous", false)) "顺路连办" else ""
                                    val meta = listOf(loc, chain).filter { it.isNotBlank() }.joinToString(" · ")
                                    Triple(item.getString("title"), slotText(item), meta)
                                },
                                savedBufferMinutes = effectiveMetrics?.optInt("saved_buffer_minutes", 0) ?: 0
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "拾序 LifePilot 行程计划")
                                putExtra(Intent.EXTRA_TEXT, summary)
                            }
                            runCatching { context.startActivity(Intent.createChooser(shareIntent, "分享行程摘要")) }
                        },
                        enabled = !vm.busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("分享行程摘要") }
                }
            }
        }
    }
}
