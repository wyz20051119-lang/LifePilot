package cn.shixu.lifepilot

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class TimelineEntry(
    val id: String,
    val title: String,
    val location: String,
    val startAt: String,
    val endAt: String,
    val kind: String, // "event" | "task"
    val done: Boolean = false
)

data class ReviewQuestionItem(
    val field: String,
    val title: String,
    val reason: String
)

data class RelatedTaskItem(
    val id: String,
    val title: String,
    val reason: String
)

data class CandidateDraftModel(
    val title: String = "",
    val location: String = "",
    val deadline: String = "",
    val originalDeadline: String = "",
    val durationMinutes: String = "",
    val priority: String = "normal",
    val tagsText: String = "",
    val notes: String = "",
    val updateTaskId: String = "",
    val updateRevision: String = "",
    val updateFields: Set<String> = emptySet()
)

object WorkspaceLogic {
    private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.CHINA)
    private val CLOCK_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    private val MONTH_DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
    private val FULL_READABLE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年MM月dd日 HH:mm", Locale.CHINA)
    private val SHORT_READABLE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
    private val FRIENDLY_DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日EEEE", Locale.CHINA)
    private val SHORT_WEEKDAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.CHINA)

    val UPDATABLE_FIELDS: List<Pair<String, String>> = listOf(
        "title" to "任务名称",
        "deadline" to "截止时间",
        "location" to "地点",
        "duration_minutes" to "预计耗时",
        "priority" to "优先级",
        "tags" to "标签",
        "notes" to "备注"
    )

    fun parseInstant(iso: String?): Instant? {
        if (iso.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(iso.trim()).toInstant() }
            .recoverCatching { Instant.parse(iso.trim()) }
            .getOrNull()
    }

    fun todayKey(zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()): String =
        now.atZone(zone).toLocalDate().format(DAY_FORMAT)

    fun dayKeyFromIso(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String? =
        parseInstant(iso)?.atZone(zone)?.toLocalDate()?.format(DAY_FORMAT)

    fun shiftDay(dayKey: String, deltaDays: Long): String =
        LocalDate.parse(dayKey, DAY_FORMAT).plusDays(deltaDays).format(DAY_FORMAT)

    fun weekStartFor(dayKey: String): String =
        LocalDate.parse(dayKey, DAY_FORMAT)
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .format(DAY_FORMAT)

    fun weekDays(weekStartKey: String): List<String> =
        (0L..6L).map { shiftDay(weekStartKey, it) }

    fun friendlyDay(dayKey: String): String =
        runCatching { LocalDate.parse(dayKey, DAY_FORMAT).format(FRIENDLY_DAY_FORMAT) }.getOrDefault(dayKey)

    fun shortWeekday(dayKey: String): String =
        runCatching { LocalDate.parse(dayKey, DAY_FORMAT).format(SHORT_WEEKDAY_FORMAT) }.getOrDefault(dayKey)

    fun dayOfMonth(dayKey: String): Int =
        runCatching { LocalDate.parse(dayKey, DAY_FORMAT).dayOfMonth }.getOrDefault(1)

    fun dayStartIso(dayKey: String, hour: Int = 0, minute: Int = 0, zone: ZoneId = ZoneId.systemDefault()): String {
        val date = LocalDate.parse(dayKey, DAY_FORMAT)
        return ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toOffsetDateTime().toString()
    }

    fun buildIsoFromLocal(date: LocalDate, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): String =
        ZonedDateTime.of(date, LocalTime.of(hour, minute), zone).toOffsetDateTime().toString()

    fun toZonedDateTime(iso: String?, zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime? =
        parseInstant(iso)?.atZone(zone)

    fun formatTimeLabel(iso: String, referenceDayKey: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val zdt = toZonedDateTime(iso, zone) ?: return iso
        val itemDay = zdt.toLocalDate().format(DAY_FORMAT)
        val clock = zdt.format(CLOCK_FORMAT)
        return if (itemDay == referenceDayKey) clock else "${zdt.format(MONTH_DAY_FORMAT)} $clock"
    }

    fun formatReadable(iso: String?, zone: ZoneId = ZoneId.systemDefault(), emptyText: String = "未设置"): String {
        val zdt = toZonedDateTime(iso, zone) ?: return emptyText
        return zdt.format(FULL_READABLE_FORMAT)
    }

    fun formatShortReadable(iso: String?, zone: ZoneId = ZoneId.systemDefault(), emptyText: String = "截止时间待确认"): String {
        val zdt = toZonedDateTime(iso, zone) ?: return emptyText
        return zdt.format(SHORT_READABLE_FORMAT)
    }

    fun formatSlot(startAt: String?, endAt: String?, zone: ZoneId = ZoneId.systemDefault()): String {
        if (startAt.isNullOrBlank() || endAt.isNullOrBlank()) return "无安排"
        return "${formatReadable(startAt, zone)} — ${formatReadable(endAt, zone)}"
    }

    fun taskMatchesStatus(status: String, deadlineIso: String?, filter: String, now: Instant = Instant.now()): Boolean {
        return when (filter) {
            "all" -> true
            "pending" -> status != "done"
            "overdue" -> status != "done" && parseInstant(deadlineIso)?.isBefore(now) == true
            else -> status == filter
        }
    }

    fun overlapsDay(startIso: String, endIso: String, dayKey: String, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val start = parseInstant(startIso) ?: return false
        val end = parseInstant(endIso) ?: return false
        val dayDate = LocalDate.parse(dayKey, DAY_FORMAT)
        val dayStart = dayDate.atStartOfDay(zone).toInstant()
        val dayEnd = dayDate.plusDays(1).atStartOfDay(zone).toInstant()
        return start.isBefore(dayEnd) && end.isAfter(dayStart)
    }

    /**
     * Pro-rates scheduled task duration within [dayKey]'s [00:00, 24:00) local window,
     * matching Web 0.4's cross-midnight duration split rule.
     */
    fun plannedMinutesForDay(entries: List<TimelineEntry>, dayKey: String, zone: ZoneId = ZoneId.systemDefault()): Int {
        val dayDate = LocalDate.parse(dayKey, DAY_FORMAT)
        val dayStartMs = dayDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = dayDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        var totalMinutes = 0.0
        for (entry in entries) {
            if (entry.kind != "task" || entry.done) continue
            val startMs = parseInstant(entry.startAt)?.toEpochMilli() ?: continue
            val endMs = parseInstant(entry.endAt)?.toEpochMilli() ?: continue
            val overlapMs = min(endMs, dayEndMs) - max(startMs, dayStartMs)
            if (overlapMs > 0) {
                totalMinutes += overlapMs / 60000.0
            }
        }
        return totalMinutes.roundToInt()
    }

    fun parseTags(raw: String): List<String> =
        raw.split(',', '，')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun validateTags(tags: List<String>): String? {
        if (tags.size > 5) return "标签最多 5 个"
        if (tags.any { it.length > 20 }) return "单个标签不能超过 20 个字符"
        return null
    }

    /**
     * Preserves original sub-second / timezone offset string if the user did not alter the timestamp,
     * preventing unintended precision or DST drift during partial task edits.
     */
    fun effectiveDeadlineIso(currentIso: String, originalIso: String): String? {
        val trimmed = currentIso.trim()
        if (trimmed.isEmpty()) return null
        if (originalIso.isNotBlank() && trimmed == originalIso.trim()) return originalIso.trim()
        return trimmed
    }

    fun activeQuestions(
        questions: List<ReviewQuestionItem>,
        draft: CandidateDraftModel,
        targetTaskPresentFields: Set<String> = emptySet()
    ): List<ReviewQuestionItem> {
        return questions.filter { q ->
            if (q.field == "resolution") return@filter draft.updateTaskId.isBlank()
            if (draft.updateTaskId.isNotBlank() && q.field !in draft.updateFields && q.field in targetTaskPresentFields) {
                return@filter false
            }
            when (q.field) {
                "deadline" -> draft.deadline.isBlank()
                "duration_minutes" -> draft.durationMinutes.isBlank()
                "location" -> draft.location.isBlank()
                "title" -> draft.title.isBlank()
                else -> true
            }
        }
    }

    fun statusLabel(status: String): String = when (status) {
        "done" -> "已完成"
        "postponed" -> "已延期"
        else -> "待办"
    }

    fun priorityLabel(priority: String): String = when (priority) {
        "high" -> "高"
        "low" -> "低"
        else -> "普通"
    }

    fun formatDurationBetween(startIso: String, endIso: String): Long? {
        val s = parseInstant(startIso) ?: return null
        val e = parseInstant(endIso) ?: return null
        return Duration.between(s, e).toMinutes()
    }

    fun isValidIsoDateTime(raw: String): Boolean =
        raw.isBlank() || runCatching { OffsetDateTime.parse(raw.trim()) }.isSuccess

    fun isValidPositiveRange(startIso: String, endIso: String, maxDays: Long? = null): Boolean {
        val s = parseInstant(startIso) ?: return false
        val e = parseInstant(endIso) ?: return false
        if (!e.isAfter(s)) return false
        if (maxDays != null && Duration.between(s, e) > Duration.ofDays(maxDays)) return false
        return true
    }

    fun formatPlanShareSummary(
        windowStartIso: String,
        windowEndIso: String,
        items: List<Triple<String, String, String>>,
        savedBufferMinutes: Int = 0,
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        val header = "【拾序 LifePilot 行程计划】${formatSlot(windowStartIso, windowEndIso, zone)}"
        if (items.isEmpty()) return "$header\n暂无已安排的任务。"
        val lines = items.mapIndexed { idx, (title, slot, meta) ->
            val suffix = if (meta.isNotBlank()) "（$meta）" else ""
            "${idx + 1}. $title · $slot$suffix"
        }
        val footer = if (savedBufferMinutes > 0) {
            "\n同地点顺路连办，预计节省 $savedBufferMinutes 分钟往返缓冲。"
        } else ""
        return buildString {
            append(header)
            append('\n')
            append(lines.joinToString("\n"))
            append(footer)
        }
    }
}
