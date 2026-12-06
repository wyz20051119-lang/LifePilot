package cn.shixu.lifepilot

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Native Material 3 Date & Time Picker component built on official AndroidX Material 3
 * `DatePickerDialog`, `DatePicker`, `TimePicker`, and `TimeInput` APIs.
 * Eliminates raw ISO-8601 typing for mobile users while providing 1-tap quick presets
 * and optional manual ISO editing for automated tests or custom timezone offsets.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DateTimePickerField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean = true,
    allowClear: Boolean = true,
    showQuickPresets: Boolean = true,
    fieldTag: String? = null,
    modifier: Modifier = Modifier
) {
    val zone = ZoneId.systemDefault()
    val parsedZdt = remember(value, zone) { WorkspaceLogic.toZonedDateTime(value, zone) }
    val isValid = remember(value) { WorkspaceLogic.isValidIsoDateTime(value) }

    var showDateDialog by rememberSaveable { mutableStateOf(false) }
    var showTimeDialog by rememberSaveable { mutableStateOf(false) }
    var showManualInput by rememberSaveable { mutableStateOf(false) }
    var pendingEpochDay by rememberSaveable { mutableStateOf<Long?>(null) }

    val displayValue = when {
        value.isBlank() -> if (allowClear) "暂未设置（点击选择日期时间）" else "点击选择日期与时间"
        parsedZdt != null -> WorkspaceLogic.formatReadable(value, zone)
        else -> "时间格式有误：$value"
    }

    val glass = LocalGlassPalette.current

    Surface(
        color = glass.inputFill.copy(alpha = if (glass.isDark) 0.72f else 0.76f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (!isValid) MaterialTheme.colorScheme.error else glass.hairline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = glass.fogBlue)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = displayValue,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (!isValid) MaterialTheme.colorScheme.error
                        else if (value.isBlank()) glass.mutedInk
                        else glass.carbonInk
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassSecondaryButton(
                        onClick = { showDateDialog = true },
                        enabled = enabled,
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text(if (value.isBlank()) "选择时间" else "修改", style = MaterialTheme.typography.labelMedium)
                    }
                    if (allowClear && value.isNotBlank()) {
                        TextButton(
                            onClick = { onValueChange("") },
                            enabled = enabled,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("清空", color = glass.mutedInk)
                        }
                    }
                }
            }

            if (enabled) {
                val baseDate = parsedZdt?.toLocalDate() ?: LocalDate.now(zone)
                val baseHour = parsedZdt?.hour ?: 17
                val baseMin = parsedZdt?.minute ?: 0
                // #1-241 Time Ruler Picker: inertial horizontal 15-min dial
                SakugaTimeRulerPicker(
                    hour = baseHour,
                    minute = baseMin,
                    onTimeChange = { h, m ->
                        onValueChange(WorkspaceLogic.buildIsoFromLocal(baseDate, h, m, zone))
                    },
                    enabled = enabled
                )
            }

            if (showQuickPresets && enabled) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val today = LocalDate.now(zone)
                    AssistChip(
                        onClick = { onValueChange(WorkspaceLogic.buildIsoFromLocal(today, 17, 0, zone)) },
                        label = { Text("今天 17:00", style = MaterialTheme.typography.labelMedium) }
                    )
                    AssistChip(
                        onClick = { onValueChange(WorkspaceLogic.buildIsoFromLocal(today.plusDays(1), 12, 0, zone)) },
                        label = { Text("明天 12:00", style = MaterialTheme.typography.labelMedium) }
                    )
                    AssistChip(
                        onClick = { onValueChange(WorkspaceLogic.buildIsoFromLocal(today.plusDays(1), 18, 0, zone)) },
                        label = { Text("明天 18:00", style = MaterialTheme.typography.labelMedium) }
                    )
                    TextButton(
                        onClick = { showManualInput = !showManualInput },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(if (showManualInput) "收起精确格式" else "精确输入", style = MaterialTheme.typography.labelMedium, color = glass.fogBlue)
                    }
                }
            } else if (fieldTag != null && enabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = { showManualInput = !showManualInput },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(if (showManualInput) "收起精确格式" else "精确输入", style = MaterialTheme.typography.labelSmall, color = glass.fogBlue)
                    }
                }
            }

            if (showManualInput || !isValid || fieldTag != null) {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    label = { Text("$label（ISO 带时区）") },
                    singleLine = true,
                    enabled = enabled,
                    isError = !isValid,
                    shape = RoundedCornerShape(12.dp),
                    colors = glassTextFieldColors(),
                    supportingText = if (!isValid) ({ Text("示例：2026-12-06T17:00:00+08:00") }) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { m -> if (fieldTag != null) m.testTag(fieldTag) else m }
                )
            }
        }
    }

    if (showDateDialog) {
        val initialDate = parsedZdt?.toLocalDate() ?: LocalDate.now(zone)
        val initialUtcMillis = initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)

        DatePickerDialog(
            onDismissRequest = { showDateDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val millis = datePickerState.selectedDateMillis
                        if (millis != null) {
                            val pickedDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                            pendingEpochDay = pickedDate.toEpochDay()
                            showDateDialog = false
                            showTimeDialog = true
                        }
                    }
                ) { Text("下一步：选时间") }
            },
            dismissButton = {
                TextButton(onClick = { showDateDialog = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimeDialog) {
        val initialTime = parsedZdt?.toLocalTime() ?: LocalTime.of(17, 0)
        val timeState = rememberTimePickerState(
            initialHour = initialTime.hour,
            initialMinute = initialTime.minute,
            is24Hour = true
        )
        var dialMode by rememberSaveable { mutableStateOf(true) }

        Dialog(onDismissRequest = { showTimeDialog = false }) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                tonalElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("选择具体时刻", style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { dialMode = !dialMode }) {
                            Text(if (dialMode) "键盘输入" else "表盘选择")
                        }
                    }
                    if (dialMode) {
                        TimePicker(state = timeState)
                    } else {
                        TimeInput(state = timeState)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showTimeDialog = false }) { Text("取消") }
                        TextButton(
                            onClick = {
                                val date = pendingEpochDay?.let(LocalDate::ofEpochDay)
                                    ?: parsedZdt?.toLocalDate()
                                    ?: LocalDate.now(zone)
                                val iso = ZonedDateTime.of(
                                    date,
                                    LocalTime.of(timeState.hour, timeState.minute),
                                    zone
                                ).toOffsetDateTime().toString()
                                onValueChange(iso)
                                showTimeDialog = false
                            }
                        ) { Text("确定") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayOnlyPickerDialog(
    currentDayKey: String,
    onDismiss: () -> Unit,
    onSelectDay: (String) -> Unit
) {
    val initialDate = runCatching { LocalDate.parse(currentDayKey) }.getOrElse { LocalDate.now() }
    val initialUtcMillis = initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        onSelectDay(picked)
                    }
                    onDismiss()
                }
            ) { Text("查看该日") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onSelectDay(WorkspaceLogic.todayKey()); onDismiss() }) {
                    Text("回到今天")
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    ) {
        DatePicker(state = state)
    }
}
