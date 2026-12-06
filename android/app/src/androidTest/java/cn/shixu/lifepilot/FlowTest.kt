package cn.shixu.lifepilot

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun resetTestRecords() = runBlocking {
        require(BuildConfig.API_BASE_URL.endsWith(":8001")) { "Run device tests against the isolated test service on port 8001" }
        Api.store.clearCurrentSession()
        Api.store.serverUrl = BuildConfig.API_BASE_URL
        Api.store.useDevApiKey = true
        JSONArray(Api.request("/sources")).objects().forEach { Api.request("/sources/${it.getString("id")}", "DELETE") }
        JSONArray(Api.request("/calendar/events")).objects().forEach { Api.request("/calendar/events/${it.getString("id")}", "DELETE") }
    }

    private fun openInbox() {
        compose.waitUntil(20000) { compose.onAllNodesWithText("收集箱").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("收集箱").performClick()
        compose.waitUntil(20000) { compose.onAllNodes(hasTestTag("sourceInput") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun accountLoginQuickAddAndDualStrategyPlanning() {
        compose.waitUntil(20000) { compose.onAllNodesWithTag("profileButton").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("profileButton").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("退出登录").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("退出登录").performClick()

        compose.waitUntil(20000) { compose.onAllNodesWithTag("loginUsername").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("loginUsername").performTextReplacement("web-owner")
        compose.onNodeWithTag("loginPassword").performTextReplacement("web-test-password")
        compose.onNodeWithTag("authSubmitButton").performClick()

        compose.waitUntil(20000) { compose.onAllNodesWithText("今天的安排").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("todayQuickAdd").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("quickTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("quickTitle").performTextReplacement("手机快建验证任务")
        compose.onNodeWithTag("quickSaveButton").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("任务已添加", substring = true).fetchSemanticsNodes().isNotEmpty() }

        val old = runBlocking {
            JSONObject(Api.request("/tasks", "POST", JSONObject().put("title", "取舍原任务").put("duration_minutes", 30).put("deadline", "2048-11-08T10:00:00+08:00")))
        }
        val basePlan = runBlocking {
            val generated = JSONObject(Api.request("/plans/generate", "POST", JSONObject().put("start_at", "2048-11-08T09:00:00+08:00").put("end_at", "2048-11-08T10:00:00+08:00").put("buffer_minutes", 10)))
            Api.request("/plans/${generated.getString("id")}/confirm", "POST")
            generated
        }
        val urgent = runBlocking {
            JSONObject(Api.request("/tasks", "POST", JSONObject().put("title", "取舍紧急任务").put("duration_minutes", 20).put("deadline", "2048-11-08T09:20:00+08:00")))
        }

        compose.onNodeWithText("计划").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("局部调整").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("局部调整").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("重新安排").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("重新安排").performScrollTo().performClick()
        compose.onNodeWithText("确认方案").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("计划已确认").fetchSemanticsNodes().isNotEmpty() }

        val confirmed = runBlocking { JSONObject(Api.request("/plans/state")).getJSONObject("confirmed") }
        assertEquals("rebuild", confirmed.getString("selected_option"))
        val scheduledIds = confirmed.getJSONArray("items").objects().map { it.getString("task_id") }
        assertTrue(old.getString("id") in scheduledIds && urgent.getString("id") in scheduledIds)
        assertNotEquals(basePlan.getString("id"), confirmed.getString("id"))
    }

    @Test
    fun concurrentConfirmationShowsActualSavedRecord() {
        openInbox()
        val text = "并发候选核对-${System.currentTimeMillis()}"
        compose.onNodeWithTag("sourceInput").performTextReplacement(text)
        compose.onNodeWithText("提取候选任务").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("candidateTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").performTextReplacement("我以为会保存的名称")
        runBlocking {
            val source = JSONArray(Api.request("/sources")).objects().first { it.getString("text") == text }
            Api.request("/sources/${source.getString("id")}/candidates/0/confirm", "POST", JSONObject().put("title", "先在另一端保存的名称"))
        }
        compose.onNodeWithText("确认并保存").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("已保存，可继续确认或查看任务").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").performScrollTo().assertTextContains("先在另一端保存的名称").assertIsNotEnabled()
    }

    @Test
    fun confirmedRemoteCandidateOverridesLocalDraft() {
        openInbox()
        val text = "候选跨端核对-${System.currentTimeMillis()}"
        compose.onNodeWithTag("sourceInput").performTextReplacement(text)
        compose.onNodeWithText("提取候选任务").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("candidateTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").performTextReplacement("本地未确认草稿")
        compose.onNodeWithText("收集箱").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("查看候选").fetchSemanticsNodes().isNotEmpty() }
        runBlocking {
            val source = JSONArray(Api.request("/sources")).objects().first { it.getString("text") == text }
            Api.request("/sources/${source.getString("id")}/candidates/0/confirm", "POST", JSONObject().put("title", "另一端实际保存的名称"))
        }
        compose.onAllNodesWithText("查看候选")[0].performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("candidateTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").assertTextContains("另一端实际保存的名称").assertIsNotEnabled()
    }

    @Test
    fun candidateDraftAndUneditedRemoteFieldsSurvive() {
        openInbox()
        val title = "草稿保留-${System.currentTimeMillis()}"
        compose.onNodeWithTag("sourceInput").performTextReplacement("明天下午五点前去图书馆还书。")
        compose.onNodeWithText("提取候选任务").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("candidateTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").performTextReplacement(title)
        compose.onNodeWithText("收集箱").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("查看候选").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("查看候选")[0].performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("candidateTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").assertTextContains(title)
        compose.onNodeWithText("确认并保存").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("已保存，可继续确认或查看任务").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("任务").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("taskList").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(20000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(title).performClick()
        compose.onNodeWithText("编辑任务").performScrollTo().performClick()
        compose.onNodeWithTag("candidateTitle").performScrollTo().performTextReplacement("$title-1")
        val task = runBlocking { JSONArray(Api.request("/tasks")).objects().first { it.getString("title") == title } }
        runBlocking { Api.request("/tasks/${task.getString("id")}", "PATCH", JSONObject().put("location", "另一端的新地点")) }
        compose.onNodeWithText("保存修改").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("任务修改已保存").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").performScrollTo().performTextReplacement("$title-2")
        compose.onNodeWithText("保存修改").performScrollTo().performClick()
        compose.waitUntil(20000) { runBlocking { JSONArray(Api.request("/tasks")).objects().first { it.getString("id") == task.getString("id") }.getString("title") == "$title-2" } }
        assertEquals("另一端的新地点", runBlocking { JSONArray(Api.request("/tasks")).objects().first { it.getString("id") == task.getString("id") }.getString("location") })
    }

    @Test
    fun sharedTextAndPlanningLoop() {
        val shared = "明天下午五点前去图书馆还书。"
        compose.waitUntil(20000) { compose.onAllNodesWithText("收集箱").fetchSemanticsNodes().isNotEmpty() }
        compose.activityRule.scenario.onActivity { activity ->
            activity.startActivity(
                Intent(activity, MainActivity::class.java)
                    .setAction(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, shared)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
        compose.waitUntil(10000) { compose.onAllNodes(hasTestTag("sourceInput") and hasText(shared)).fetchSemanticsNodes().isNotEmpty() }
        val task = runBlocking {
            val source = JSONObject(Api.request("/sources", "POST", JSONObject().put("text", "移动排程测试").put("timezone", "Asia/Shanghai")))
            Api.request("/sources/${source.getString("id")}/extract", "POST")
            JSONObject(
                Api.request(
                    "/sources/${source.getString("id")}/candidates/0/confirm",
                    "POST",
                    JSONObject().put("title", "移动排程测试").put("duration_minutes", 30).put("deadline", "2045-11-08T18:00:00+08:00")
                )
            )
        }
        compose.onNodeWithText("计划", substring = false).performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("planningList").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("planningList").performScrollToNode(hasTestTag("planStart"))
        compose.onNodeWithTag("planStart").performScrollTo().performTextReplacement("2045-11-08T09:00:00+08:00")
        compose.onNodeWithTag("planEnd").performScrollTo().performTextReplacement("2045-11-08T18:00:00+08:00")
        compose.onNodeWithText("生成安排方案").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("确认方案").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("确认方案").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("计划已确认").fetchSemanticsNodes().isNotEmpty() }
        val before = runBlocking { JSONObject(Api.request("/plans/state")).getJSONObject("confirmed") }
        assertTrue(before.getJSONArray("items").objects().any { it.getString("task_id") == task.getString("id") })
        runBlocking { Api.request("/calendar/events", "POST", JSONObject().put("title", "跨端新增会议").put("start_at", "2045-11-08T09:00:00+08:00").put("end_at", "2045-11-08T10:00:00+08:00")) }
        compose.onNodeWithText("刷新计划").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("任务或日程已变化", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("局部调整").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("取消方案").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("取消方案").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("方案已取消，保留原计划").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(before.getString("id"), runBlocking { JSONObject(Api.request("/plans/state")).getJSONObject("confirmed").getString("id") })
    }

    @Test
    fun textToConfirmedTask() {
        openInbox()
        val title = "归还测试图书-${System.currentTimeMillis()}"
        compose.onNodeWithTag("sourceInput").performTextReplacement("明天下午五点前去图书馆还书。")
        compose.onNodeWithText("提取候选任务").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("candidateTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").performTextReplacement(title)
        compose.onNodeWithText("确认并保存").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("已保存，可继续确认或查看任务").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("任务").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("taskList").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(20000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithText(title).performClick()
        compose.onNodeWithTag("detailList").performScrollToNode(hasText("编辑任务"))
        compose.onNodeWithText("编辑任务").performScrollTo().performClick()
        compose.onNodeWithTag("candidateTitle").performScrollTo().performTextReplacement("$title-已修改")
        compose.onNodeWithText("保存修改").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("任务修改已保存").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("任务").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("taskList").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(20000) { compose.onAllNodesWithText("$title-已修改").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("$title-已修改").performClick()
        compose.onNodeWithTag("detailList").performScrollToNode(hasText("标记完成"))
        compose.onNodeWithText("标记完成").performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("任务状态已更新").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("恢复待办").assertIsDisplayed()
        compose.onNodeWithText("收集箱").performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithText("查看候选").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("查看候选")[0].performScrollTo().performClick()
        compose.waitUntil(20000) { compose.onAllNodesWithTag("candidateTitle").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("candidateTitle").assertIsNotEnabled()
        compose.onNodeWithTag("candidateTitle").assertTextContains("$title-已修改")
    }
}
