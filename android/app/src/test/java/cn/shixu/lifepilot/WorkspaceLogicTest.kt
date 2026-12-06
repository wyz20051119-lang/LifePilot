package cn.shixu.lifepilot

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class WorkspaceLogicTest {
    private val shanghai = ZoneId.of("Asia/Shanghai")

    @Test
    fun normalizeServerUrl_handlesLanHttpsAndRejectsInvalidOrCleartextRelease() {
        assertEquals(
            "http://192.168.1.25:8000",
            SessionHttpParser.normalizeServerUrl("  http://192.168.1.25:8000/  ", allowCleartext = true).getOrThrow()
        )
        assertEquals(
            "https://lifepilot.example.com/api",
            SessionHttpParser.normalizeServerUrl("https://lifepilot.example.com/api/", allowCleartext = false).getOrThrow()
        )
        assertTrue(SessionHttpParser.normalizeServerUrl("http://192.168.1.25:8000", allowCleartext = false).isFailure)
        assertTrue(SessionHttpParser.normalizeServerUrl("ftp://example.com", allowCleartext = true).isFailure)
        assertTrue(SessionHttpParser.normalizeServerUrl("https://example.com?token=1", allowCleartext = true).isFailure)
    }

    @Test
    fun parseSessionCookieUpdate_extractsRotatesAndClearsLifepilotSession() {
        assertNull(SessionHttpParser.parseSessionCookieUpdate(listOf("other_cookie=abc; Path=/")))
        assertEquals(
            "sec-token-123",
            SessionHttpParser.parseSessionCookieUpdate(
                listOf("lifepilot_session=sec-token-123; HttpOnly; Path=/; SameSite=strict")
            )
        )
        assertEquals(
            "",
            SessionHttpParser.parseSessionCookieUpdate(
                listOf("lifepilot_session=\"\"; HttpOnly; Max-Age=0; Path=/; SameSite=strict")
            )
        )
    }

    @Test
    fun plannedMinutesForDay_proratesCrossMidnightTasksAndExcludesCompletedOrEvents() {
        val entries = listOf(
            TimelineEntry(
                id = "t1",
                title = "跨午夜任务",
                location = "",
                startAt = "2046-11-08T23:00:00+08:00",
                endAt = "2046-11-09T02:00:00+08:00",
                kind = "task",
                done = false
            ),
            TimelineEntry(
                id = "t2",
                title = "已完成任务",
                location = "",
                startAt = "2046-11-08T14:00:00+08:00",
                endAt = "2046-11-08T15:00:00+08:00",
                kind = "task",
                done = true
            ),
            TimelineEntry(
                id = "e1",
                title = "固定课程",
                location = "",
                startAt = "2046-11-08T09:00:00+08:00",
                endAt = "2046-11-08T11:00:00+08:00",
                kind = "event",
                done = false
            )
        )
        assertEquals(60, WorkspaceLogic.plannedMinutesForDay(entries, "2046-11-08", shanghai))
        assertEquals(120, WorkspaceLogic.plannedMinutesForDay(entries, "2046-11-09", shanghai))
        assertEquals("23:00", WorkspaceLogic.formatTimeLabel("2046-11-08T23:00:00+08:00", "2046-11-08", shanghai))
        assertEquals("11月9日 02:00", WorkspaceLogic.formatTimeLabel("2046-11-09T02:00:00+08:00", "2046-11-08", shanghai))
    }

    @Test
    fun weekStartAndStatusMatching_alignWithWebWorkspaceSemantics() {
        assertEquals("2026-11-30", WorkspaceLogic.weekStartFor("2026-12-05"))
        assertEquals(7, WorkspaceLogic.weekDays("2026-11-30").size)
        assertEquals("2026-12-06", WorkspaceLogic.weekDays("2026-11-30").last())

        val now = Instant.parse("2026-12-05T08:00:00Z")
        assertTrue(WorkspaceLogic.taskMatchesStatus("postponed", null, "pending", now))
        assertFalse(WorkspaceLogic.taskMatchesStatus("done", "2026-12-01T00:00:00Z", "overdue", now))
        assertTrue(WorkspaceLogic.taskMatchesStatus("todo", "2026-12-05T07:59:00Z", "overdue", now))
    }

    @Test
    fun tagsAndDeadlinePrecision_preserveInvariants() {
        val parsed = WorkspaceLogic.parseTags(" 生活 , 学习，生活 ,  ")
        assertEquals(listOf("生活", "学习"), parsed)
        assertNull(WorkspaceLogic.validateTags(parsed))
        assertNotNull(WorkspaceLogic.validateTags(listOf("1", "2", "3", "4", "5", "6")))

        val subSecond = "2026-11-09T17:00:59.123456+08:00"
        assertEquals(subSecond, WorkspaceLogic.effectiveDeadlineIso(subSecond, subSecond))
        assertNull(WorkspaceLogic.effectiveDeadlineIso("   ", subSecond))
    }

    @Test
    fun activeQuestions_hideAnsweredFieldsAndTargetCoveredFields() {
        val questions = listOf(
            ReviewQuestionItem("resolution", "这是新事项还是变更？", "核对关联"),
            ReviewQuestionItem("duration_minutes", "需要多少分钟？", "缺耗时"),
            ReviewQuestionItem("deadline", "是否明确截止？", "缺截止")
        )
        val initial = CandidateDraftModel(title = "还书")
        assertEquals(3, WorkspaceLogic.activeQuestions(questions, initial).size)

        val filledDuration = initial.copy(durationMinutes = "25")
        assertEquals(listOf("resolution", "deadline"), WorkspaceLogic.activeQuestions(questions, filledDuration).map { it.field })

        val linkedToExisting = filledDuration.copy(updateTaskId = "t-1", updateFields = setOf("location"))
        assertTrue(WorkspaceLogic.activeQuestions(questions, linkedToExisting, setOf("deadline")).isEmpty())
    }

    @Test
    fun formatPlanShareSummary_includesItemsAndErrandChainingSavings() {
        val summary = WorkspaceLogic.formatPlanShareSummary(
            windowStartIso = "2046-11-08T09:00:00+08:00",
            windowEndIso = "2046-11-08T18:00:00+08:00",
            items = listOf(
                Triple("归还图书", "10:00—10:25", "图书馆"),
                Triple("借阅教材", "10:25—10:50", "图书馆三楼 · 顺路连办")
            ),
            savedBufferMinutes = 15,
            zone = shanghai
        )
        assertTrue(summary.contains("拾序 LifePilot"))
        assertTrue(summary.contains("1. 归还图书"))
        assertTrue(summary.contains("2. 借阅教材"))
        assertTrue(summary.contains("节省 15 分钟"))
    }
}
