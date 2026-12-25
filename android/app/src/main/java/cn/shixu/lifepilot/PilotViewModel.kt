package cn.shixu.lifepilot

/*
 * 移动端全局状态与业务编排中心（`PilotViewModel`）。
 * 统一持有登录会话、工作台多页数据、未保存草稿、灵动岛与通知栏专注计时协程、小序 `AI` 领航对话以及桌面小组件同步逻辑。
 */

import android.os.BatteryManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import java.util.UUID

data class EventModalState(
    val id: String? = null,
    val baseline: JSONObject? = null,
    val idempotencyKey: String = UUID.randomUUID().toString(),
    val title: String = "",
    val startAt: String = "",
    val endAt: String = ""
)

data class ActiveFocusState(
    val taskId: String?,
    val title: String,
    val plannedMinutes: Int,
    val totalSeconds: Int,
    val remainingSeconds: Int,
    val elapsedSeconds: Int = 0,
    val paused: Boolean = false,
    val expanded: Boolean = true,
    val conflictWarning: String? = null
)

data class AssistantTurn(
    val role: String,
    val content: String,
    val receipts: List<String> = emptyList(),
    val suggestions: List<String> = emptyList()
)

class PilotViewModel(private val saved: SavedStateHandle) : ViewModel() {
    var bootstrapping by mutableStateOf(true)
        private set
    var connected by mutableStateOf(false)
        private set
    var initialized by mutableStateOf<Boolean?>(null)
        private set
    var settingUp by mutableStateOf(false)
        private set
    var serverUrlInput by mutableStateOf(Api.store.serverUrl)
        private set
    var serverStatusMessage by mutableStateOf<String?>(null)
        private set

    var profile by mutableStateOf<JSONObject?>(null)
        private set
    var profileDraft by mutableStateOf<JSONObject?>(null)
        private set
    var preferences by mutableStateOf(Api.store.readWorkspacePreferences())
        private set

    var input by mutableStateOf(saved.get<String>("input") ?: "")
        private set
    var draftImageBase64 by mutableStateOf<String?>(null)
        private set
    var draftImageMime by mutableStateOf<String?>(null)
        private set
    var draftImageLabel by mutableStateOf<String?>(null)
        private set
    var extractorMode by mutableStateOf("rules-v1")
        private set
    var llmConfigured by mutableStateOf(false)
        private set
    var visionEnabled by mutableStateOf(false)
        private set
    var ocrAvailable by mutableStateOf(false)
        private set
    var page by mutableStateOf("today")
        private set
    var todayDay by mutableStateOf(WorkspaceLogic.todayKey())
        private set
    var weekStart by mutableStateOf(WorkspaceLogic.weekStartFor(WorkspaceLogic.todayKey()))
        private set

    var taskFilter by mutableStateOf("all")
        private set
    var taskSearch by mutableStateOf("")
        private set
    var tagFilter by mutableStateOf("")
        private set
    var taskView by mutableStateOf("list") // `"list"` 列表视图 | `"board"` 看板视图
        private set

    var sources by mutableStateOf(emptyList<JSONObject>())
        private set
    var tasks by mutableStateOf(emptyList<JSONObject>())
        private set
    var source by mutableStateOf<JSONObject?>(null)
        private set
    var selectedTask by mutableStateOf<JSONObject?>(null)
        private set
    var taskBaseline by mutableStateOf<JSONObject?>(null)
        private set
    var taskDetailDraft by mutableStateOf<CandidateDraftModel?>(null)
        private set
    var taskUpdates by mutableStateOf(emptyList<JSONObject>())
        private set
    var confirmed by mutableStateOf(emptySet<Int>())
        private set

    var events by mutableStateOf(emptyList<JSONObject>())
        private set
    var plans by mutableStateOf(JSONObject())
        private set
    var planStart by mutableStateOf("")
        private set
    var planEnd by mutableStateOf("")
        private set
    var planBuffer by mutableStateOf("10")
        private set
    var respectRestHours by mutableStateOf(true)
        private set

    var showQuickAdd by mutableStateOf(false)
        private set
    var quickDraft by mutableStateOf(CandidateDraftModel())
        private set
    private var quickIdempotencyKey: String? = null

    var eventModal by mutableStateOf<EventModalState?>(null)
        private set

    var pendingNavigationTarget by mutableStateOf<String?>(null)
        private set

    // 智能协作弹窗与每日简报状态：涵盖复盘洞见、突发变动预览、语音录入、课表批量识图与专注倒计时
    var insights by mutableStateOf<JSONObject?>(null)
        private set
    var showWeeklyReview by mutableStateOf(false)
        private set

    var showDisruptionDialog by mutableStateOf(false)
        private set
    var disruptionInput by mutableStateOf("")
        private set
    var disruptionPreview by mutableStateOf<JSONObject?>(null)
        private set

    var showVoiceStudio by mutableStateOf(false)
        private set
    var voiceStudioMode by mutableStateOf("inbox") // `"inbox"` 随口记待办 | `"disruption"` 突发一句话调整
        private set
    var voiceStudioInitialText by mutableStateOf("")
        private set

    var showScheduleImportDialog by mutableStateOf(false)
        private set
    var scheduleImportText by mutableStateOf("")
        private set
    var scheduleImportImageBase64 by mutableStateOf<String?>(null)
        private set
    var scheduleImportImageMime by mutableStateOf<String?>(null)
        private set
    var scheduleImportImageLabel by mutableStateOf<String?>(null)
        private set
    var scheduleImportPreview by mutableStateOf<JSONObject?>(null)
        private set

    var activeFocus by mutableStateOf<ActiveFocusState?>(null)
        private set
    private var focusTickerJob: Job? = null

    // 今日总览内嵌小序 `AI` 领航助手对话记录、输入草稿与展开状态
    var assistantMessages by mutableStateOf<List<AssistantTurn>>(emptyList())
        private set
    var assistantDraft by mutableStateOf("")
        private set
    var assistantBusy by mutableStateOf(false)
        private set
    var assistantExpanded by mutableStateOf(false)
        private set
    var rhythmPulse by mutableStateOf<JSONObject?>(null)
        private set

    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var retryAction by mutableStateOf<(suspend () -> Unit)?>(null)
        private set

    private val candidateDrafts = mutableStateMapOf<String, CandidateDraftModel>()
    val planChoices = mutableStateMapOf<String, String>()
    private var pendingSharedTextOnLogin: String? = null
    private var pendingSharedImageOnLogin: Triple<String, String, String>? = null
    private var pendingShortcutTabOnLogin: String? = null

    init {
        initDefaultPlanWindow()
        Api.onUnauthorized = {
            viewModelScope.launch {
                clearWorkspaceState(keepServerUrl = true)
                error = "登录已失效，请重新登录工作空间。"
            }
        }
        FocusLiveNotification.onRemoteAction = { action ->
            viewModelScope.launch {
                when (action) {
                    FocusLiveNotification.ACTION_FOCUS_DONE -> completeFocus(markTaskDone = true)
                    FocusLiveNotification.ACTION_FOCUS_EXTEND -> extendFocus15m()
                }
            }
        }
        bootstrap()
    }

    private fun initDefaultPlanWindow() {
        val zone = ZoneId.systemDefault()
        val tomorrow = LocalDate.now(zone).plusDays(1)
        planStart = WorkspaceLogic.buildIsoFromLocal(tomorrow, 9, 0, zone)
        planEnd = WorkspaceLogic.buildIsoFromLocal(tomorrow, 21, 0, zone)
        planBuffer = "10"
    }

    fun reloadStorePreferences() {
        serverUrlInput = Api.store.serverUrl
        preferences = Api.store.readWorkspacePreferences()
    }

    fun bootstrap() {
        bootstrapping = true
        error = null
        viewModelScope.launch {
            try {
                reloadStorePreferences()
                val hasCookie = Api.store.getSessionToken() != null
                val autoDevKey = BuildConfig.API_TOKEN.isNotBlank() &&
                    (Api.store.useDevApiKey || Api.store.serverUrl.endsWith(":8001"))

                val sessionJson = runCatching {
                    JSONObject(Api.request("/account/session", notifyUnauthorized = false))
                }.getOrNull()

                if (sessionJson != null) {
                    initialized = sessionJson.optBoolean("initialized", false)
                    val sessionProfile = sessionJson.optJSONObject("profile")
                    if (sessionProfile != null) {
                        profile = sessionProfile
                        connected = true
                        loadWorkspaceAll()
                        applyPendingShareOrDefaultPage()
                        return@launch
                    }
                }

                if (!hasCookie && autoDevKey) {
                    profile = JSONObject()
                        .put("username", "dev-key")
                        .put("display_name", "调试密钥连接")
                        .put("email", "")
                        .put("bio", "通过本地 API_TOKEN 连接")
                    connected = true
                    loadWorkspaceAll()
                    applyPendingShareOrDefaultPage()
                } else {
                    connected = false
                    if (initialized == false) settingUp = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                connected = false
                error = connectionErrorMessage()
            } catch (e: Exception) {
                connected = false
                error = e.message ?: "初始化连接失败，请检查服务器设置。"
            } finally {
                bootstrapping = false
            }
        }
    }

    private fun applyPendingShareOrDefaultPage() {
        val sharedImg = pendingSharedImageOnLogin
        val shared = pendingSharedTextOnLogin
        val shortcutTab = pendingShortcutTabOnLogin
        if (sharedImg != null || shared != null) {
            pendingSharedImageOnLogin = null
            pendingSharedTextOnLogin = null
            pendingShortcutTabOnLogin = null
            if (shared != null) editInput(shared)
            if (sharedImg != null) {
                draftImageBase64 = sharedImg.first
                draftImageMime = sharedImg.second
                draftImageLabel = sharedImg.third
            }
            page = "inbox"
            notice = if (sharedImg != null) "已接收分享截图，点击提取即可识别" else "已接收分享文字，请核对后提取"
        } else if (shortcutTab != null) {
            pendingShortcutTabOnLogin = null
            page = shortcutTab
        } else {
            page = "today"
        }
    }

    private fun connectionErrorMessage(): String =
        "无法连接服务器（${Api.store.serverUrl}）。请确认后端已启动，或在设置中核对服务器 IP/域名。"

    fun updateServerUrlInput(value: String) {
        serverUrlInput = value
        serverStatusMessage = null
    }

    fun applyAndTestServerUrl() = execute(retryable = false) {
        val normalized = SessionHttpParser.normalizeServerUrl(
            serverUrlInput,
            allowCleartext = BuildConfig.DEBUG
        ).getOrThrow()
        val health = Api.checkHealth(normalized)
        Api.store.serverUrl = normalized
        serverUrlInput = normalized
        val session = runCatching {
            JSONObject(Api.request("/account/session", notifyUnauthorized = false))
        }.getOrNull()
        initialized = session?.optBoolean("initialized")
        if (initialized == true) settingUp = false
        serverStatusMessage = "连接成功 · 数据库 ${health.optString("database", "ok")} · 解析器 ${health.optString("extractor", "rules-v1")}"
        notice = "服务器地址已保存并验证可用。"
    }

    fun toggleSetupMode() {
        settingUp = !settingUp
        error = null
        notice = null
    }

    fun login(username: String, password: String) = execute(retryable = false) {
        val cleanUser = username.trim()
        if (cleanUser.length < 3 || password.isEmpty()) {
            throw IllegalArgumentException("请填写有效的账号和密码。")
        }
        val normalized = SessionHttpParser.normalizeServerUrl(serverUrlInput, allowCleartext = BuildConfig.DEBUG).getOrThrow()
        Api.store.serverUrl = normalized
        serverUrlInput = normalized
        Api.store.useDevApiKey = false

        val account = JSONObject(
            Api.request(
                "/account/login",
                "POST",
                JSONObject().put("username", cleanUser).put("password", password),
                notifyUnauthorized = false
            )
        )
        initialized = true
        settingUp = false
        profile = account
        connected = true
        loadWorkspaceAll()
        applyPendingShareOrDefaultPage()
    }

    fun setupAccount(setupKey: String, username: String, password: String, confirmPassword: String) = execute(retryable = false) {
        if (password != confirmPassword) {
            throw IllegalArgumentException("两次输入的密码不一致。")
        }
        if (password.length < 12) {
            throw IllegalArgumentException("新密码长度至少需要 12 个字符。")
        }
        val normalized = SessionHttpParser.normalizeServerUrl(serverUrlInput, allowCleartext = BuildConfig.DEBUG).getOrThrow()
        Api.store.serverUrl = normalized
        serverUrlInput = normalized
        Api.store.useDevApiKey = false

        try {
            val account = JSONObject(
                Api.request(
                    "/account/setup",
                    "POST",
                    JSONObject()
                        .put("setup_key", setupKey.trim())
                        .put("username", username.trim())
                        .put("password", password),
                    notifyUnauthorized = false
                )
            )
            initialized = true
            settingUp = false
            profile = account
            connected = true
            loadWorkspaceAll()
            applyPendingShareOrDefaultPage()
        } catch (e: ApiException) {
            if (e.statusCode == 409) {
                val session = JSONObject(Api.request("/account/session", notifyUnauthorized = false))
                initialized = session.optBoolean("initialized", true)
                settingUp = false
                val existingProfile = session.optJSONObject("profile")
                if (existingProfile != null) {
                    profile = existingProfile
                    connected = true
                    loadWorkspaceAll()
                    applyPendingShareOrDefaultPage()
                    return@execute
                }
            }
            throw e
        }
    }

    fun connectWithBundledDevKey() = execute(retryable = false) {
        if (BuildConfig.API_TOKEN.isBlank()) {
            throw IllegalStateException("当前安装包未内置本地调试密钥，请使用账号密码登录。")
        }
        val normalized = SessionHttpParser.normalizeServerUrl(serverUrlInput, allowCleartext = BuildConfig.DEBUG).getOrThrow()
        Api.store.serverUrl = normalized
        serverUrlInput = normalized
        Api.store.updateSessionToken(null, normalized)
        Api.store.useDevApiKey = true
        loadWorkspaceAll()
        profile = JSONObject()
            .put("username", "dev-key")
            .put("display_name", "调试密钥连接")
            .put("email", "")
            .put("bio", "通过本地 API_TOKEN 连接")
        connected = true
        applyPendingShareOrDefaultPage()
    }

    fun logout() = execute(retryable = false) {
        if (Api.store.getSessionToken() != null) {
            runCatching { Api.request("/account/logout", "POST", notifyUnauthorized = false) }
        }
        clearWorkspaceState(keepServerUrl = true, forgetInputDraft = true)
        val session = runCatching {
            JSONObject(Api.request("/account/session", notifyUnauthorized = false))
        }.getOrNull()
        initialized = session?.optBoolean("initialized", true)
        notice = "已安全退出工作空间。"
    }

    private fun clearWorkspaceState(keepServerUrl: Boolean = true, forgetInputDraft: Boolean = false) {
        Api.store.clearCurrentSession()
        if (!keepServerUrl) {
            Api.store.serverUrl = BuildConfig.API_BASE_URL
            serverUrlInput = Api.store.serverUrl
        }
        connected = false
        profile = null
        profileDraft = null
        page = "today"
        todayDay = WorkspaceLogic.todayKey()
        weekStart = WorkspaceLogic.weekStartFor(todayDay)
        sources = emptyList()
        tasks = emptyList()
        events = emptyList()
        plans = JSONObject()
        source = null
        selectedTask = null
        taskBaseline = null
        taskDetailDraft = null
        taskUpdates = emptyList()
        confirmed = emptySet()
        candidateDrafts.clear()
        planChoices.clear()
        showQuickAdd = false
        quickDraft = CandidateDraftModel()
        quickIdempotencyKey = null
        eventModal = null
        pendingNavigationTarget = null
        retryAction = null
        if (forgetInputDraft) {
            input = ""
            draftImageBase64 = null
            draftImageMime = null
            draftImageLabel = null
            saved.remove<String>("input")
            saved.remove<String>("pendingText")
            saved.remove<String>("pendingKey")
        }
        TodayWidgetCache.clearAndRefresh(Api.appContext)
    }

    fun editProfileDraft(displayName: String, email: String, bio: String) {
        profileDraft = JSONObject()
            .put("display_name", displayName)
            .put("email", email)
            .put("bio", bio)
    }

    fun saveProfile() = execute {
        val draft = profileDraft ?: profile ?: return@execute
        val body = JSONObject()
            .put("display_name", draft.optString("display_name").trim())
            .put("email", draft.optString("email").trim())
            .put("bio", draft.optString("bio").trim())
        profile = JSONObject(Api.request("/account/profile", "PATCH", body))
        profileDraft = null
        notice = "个人资料已保存。"
    }

    fun changePassword(currentPassword: String, newPassword: String, confirmPassword: String, onSuccess: () -> Unit) =
        execute(retryable = false) {
            if (newPassword != confirmPassword) {
                throw IllegalArgumentException("两次输入的新密码不一致。")
            }
            if (newPassword.length < 12) {
                throw IllegalArgumentException("新密码长度至少需要 12 个字符。")
            }
            Api.request(
                "/account/password",
                "POST",
                JSONObject().put("current_password", currentPassword).put("new_password", newPassword)
            )
            onSuccess()
            notice = "密码已修改，其他已登录会话需要重新登录。"
        }

    fun updateWorkspacePreferences(transform: (WorkspacePreferences) -> WorkspacePreferences) {
        val updated = transform(preferences)
        preferences = updated
        Api.store.saveWorkspacePreferences(updated)
    }

    fun movePriorityTask(taskId: String, currentTopIds: List<String>, delta: Int) {
        val index = currentTopIds.indexOf(taskId)
        val target = index + delta
        if (index < 0 || target !in currentTopIds.indices) return
        val mutable = currentTopIds.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(target, item)
        val remaining = preferences.priorityOrder.filterNot { it in mutable }
        updateWorkspacePreferences { it.copy(priorityOrder = mutable + remaining) }
    }

    fun editInput(text: String) {
        input = text
        saved["input"] = text
    }

    fun attachDraftImage(base64: String, mime: String, label: String) {
        draftImageBase64 = base64
        draftImageMime = mime
        draftImageLabel = label
        error = null
    }

    fun clearDraftImage() {
        draftImageBase64 = null
        draftImageMime = null
        draftImageLabel = null
    }

    fun receiveSharedImage(base64: String, mime: String, label: String) {
        if (!connected) {
            pendingSharedImageOnLogin = Triple(base64, mime, label)
            draftImageBase64 = base64
            draftImageMime = mime
            draftImageLabel = label
            notice = "已收到分享截图，登录后即可识别提取。"
            return
        }
        attachDraftImage(base64, mime, label)
        page = "inbox"
        notice = "已接收分享截图，点击提取候选任务即可识别。"
    }

    fun receiveShortcutTab(tab: String) {
        val valid = tab in setOf("today", "inbox", "tasks", "calendar", "plans")
        if (!valid) return
        if (!connected) {
            pendingShortcutTabOnLogin = tab
            return
        }
        requestNavigate(tab)
    }

    fun fillExampleInput() {
        editInput("明天下午五点前去图书馆还书，周五之前取快递。")
    }

    fun receiveSharedText(text: String) {
        if (!connected) {
            pendingSharedTextOnLogin = text
            editInput(text)
            notice = "已收到分享内容，登录后即可提取候选任务。"
            return
        }
        editInput(text)
        page = "inbox"
        error = null
        notice = "已接收分享文字，请核对后提取"
    }

    fun hasUnsavedChanges(): Boolean {
        if (page == "detail" && taskDetailDraft != null && taskBaseline != null) {
            return runCatching { buildTaskPatch(taskDetailDraft!!, taskBaseline!!).length() > 0 }.getOrDefault(true)
        }
        if (page == "profile" && profileDraft != null && profile != null) {
            return listOf("display_name", "email", "bio").any { key ->
                profileDraft!!.optString(key).trim() != profile!!.optString(key).trim()
            }
        }
        return false
    }

    fun requestNavigate(
        destination: String,
        filterOverride: String? = null,
        targetDay: String? = null,
        forceDiscard: Boolean = false
    ) {
        if (!forceDiscard && destination != page && hasUnsavedChanges()) {
            pendingNavigationTarget = listOf(destination, filterOverride.orEmpty(), targetDay.orEmpty()).joinToString("|")
            return
        }
        pendingNavigationTarget = null
        taskDetailDraft = null
        if (destination != "profile") profileDraft = null

        execute {
            when (destination) {
                "today" -> {
                    loadWorkspaceAll()
                    todayDay = targetDay ?: WorkspaceLogic.todayKey()
                }
                "tasks" -> {
                    loadWorkspaceAll()
                    taskSearch = ""
                    tagFilter = ""
                    taskFilter = filterOverride ?: "all"
                }
                "calendar" -> {
                    loadWorkspaceAll()
                    if (!targetDay.isNullOrBlank()) {
                        weekStart = WorkspaceLogic.weekStartFor(targetDay)
                    }
                }
                "plans" -> loadPlans()
                "inbox" -> sources = JSONArray(Api.request("/sources")).objects()
            }
            page = destination
        }
    }

    fun confirmDiscardAndNavigate() {
        val raw = pendingNavigationTarget ?: return
        val parts = raw.split("|")
        val dest = parts.getOrElse(0) { "today" }
        val filter = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
        val day = parts.getOrNull(2)?.takeIf { it.isNotBlank() }
        requestNavigate(dest, filterOverride = filter, targetDay = day, forceDiscard = true)
    }

    fun cancelPendingNavigation() {
        pendingNavigationTarget = null
    }

    fun openWorkspaceSearch() {
        taskFilter = "all"
        tagFilter = ""
        if (page != "tasks") {
            requestNavigate("tasks", filterOverride = "all")
        }
    }

    fun selectTodayDay(dayKey: String) {
        todayDay = dayKey
    }

    fun shiftCalendarWeek(deltaDays: Long) {
        weekStart = WorkspaceLogic.shiftDay(weekStart, deltaDays)
    }

    fun resetCalendarToCurrentWeek() {
        weekStart = WorkspaceLogic.weekStartFor(WorkspaceLogic.todayKey())
    }

    fun updateTaskFilter(filter: String) { taskFilter = filter }
    fun updateTaskSearch(query: String) { taskSearch = query }
    fun updateTagFilter(tag: String) { tagFilter = tag }
    fun updateTaskView(view: String) { taskView = view }

    fun updatePlanWindow(start: String? = null, end: String? = null, buffer: String? = null, restHours: Boolean? = null) {
        start?.let { planStart = it }
        end?.let { planEnd = it }
        buffer?.let { planBuffer = it }
        restHours?.let { respectRestHours = it }
    }

    fun planSelectedDay(dayKey: String) {
        val zone = ZoneId.systemDefault()
        val nowKey = WorkspaceLogic.todayKey(zone)
        val startIso = if (dayKey == nowKey) {
            java.time.OffsetDateTime.now(zone).plusMinutes(1).withSecond(0).withNano(0).toString()
        } else {
            WorkspaceLogic.dayStartIso(dayKey, 9, 0, zone)
        }
        var endIso = WorkspaceLogic.dayStartIso(dayKey, 21, 0, zone)
        if (!WorkspaceLogic.isValidPositiveRange(startIso, endIso)) {
            endIso = java.time.OffsetDateTime.parse(startIso).plusHours(2).toString()
        }
        planStart = startIso
        planEnd = endIso
        planBuffer = "10"
        requestNavigate("plans")
    }

    private suspend fun loadWorkspaceAll() {
        val latestTasks = JSONArray(Api.request("/tasks")).objects()
        val latestSources = JSONArray(Api.request("/sources")).objects()
        runCatching { JSONObject(Api.request("/health", notifyUnauthorized = false)) }.getOrNull()?.let { health ->
            extractorMode = health.optString("extractor", "rules-v1")
            llmConfigured = health.optBoolean("llm_configured", extractorMode.startsWith("llm"))
            visionEnabled = health.optBoolean("vision_enabled", false)
            ocrAvailable = health.optBoolean("ocr_available", false)
        }
        tasks = latestTasks
        sources = latestSources
        loadPlans()
        refreshInsightsQuietly()
    }

    private suspend fun refreshInsightsQuietly() {
        val tzId = TimeZone.getDefault().id
        val tzEncoded = java.net.URLEncoder.encode(tzId, "UTF-8")
        runCatching { JSONObject(Api.request("/insights/daily?tz_name=$tzEncoded", notifyUnauthorized = false)) }
            .getOrNull()?.let { insights = it }

        // 读取移动终端实时电量与充电状态（仅瞬时用于节奏评估），同步获取顺路提醒、休息建议与隐私边界快照
        val pulseBody = JSONObject().put("tz_name", tzId)
        Api.appContext?.getSystemService(BatteryManager::class.java)?.let { bm ->
            val cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (cap in 0..100) {
                pulseBody.put("battery_level", cap / 100.0)
                pulseBody.put("battery_charging", bm.isCharging)
            }
        }
        runCatching { JSONObject(Api.request("/copilot/rhythm-pulse", "POST", pulseBody, notifyUnauthorized = false)) }
            .getOrNull()?.let { rhythmPulse = it }
    }

    fun updateRhythmMood(mood: String) = execute(retryable = false) {
        Api.request("/copilot/guardrails", "PATCH", JSONObject().put("user_mood_state", mood))
        refreshInsightsQuietly()
    }

    fun pauseOrResumeAi(minutes: Int = 120, resume: Boolean = false) = execute(retryable = false) {
        val body = JSONObject()
            .put("tz_name", TimeZone.getDefault().id)
            .put("resume", resume)
        if (!resume) body.put("minutes", minutes)
        Api.request("/copilot/guardrails/pause", "POST", body)
        refreshInsightsQuietly()
        notice = if (resume) "已恢复适度状态与顺路建议。" else "已暂停 AI 主动建议 2 小时。"
    }

    fun toggleLocalOnlyPrivacy() = execute(retryable = false) {
        val cur = rhythmPulse?.optJSONObject("guardrails")
            ?.optJSONObject("preferences")
            ?.optBoolean("local_only_privacy", false) ?: false
        Api.request("/copilot/guardrails", "PATCH", JSONObject().put("local_only_privacy", !cur))
        loadWorkspaceAll()
        notice = if (!cur) "已开启纯本地隐私模式：数据不出本机。" else "已切回云端协同模式。"
    }

    private suspend fun loadPlans() {
        val latestEvents = JSONArray(Api.request("/calendar/events")).objects()
        val latestPlans = JSONObject(Api.request("/plans/state"))
        events = latestEvents
        plans = latestPlans
        syncTodayWidget()
    }

    private fun syncTodayWidget() {
        val pendingCount = tasks.count { it.optString("status", "todo") != "done" }
        val now = java.time.Instant.now()
        val confirmedItems = plans.optJSONObject("confirmed")?.optJSONArray("items")?.objects().orEmpty()
        val upcoming = confirmedItems.firstOrNull { item ->
            val end = WorkspaceLogic.parseInstant(item.optional("end_at"))
            end != null && end.isAfter(now)
        }
        val (title, meta) = if (upcoming != null) {
            val slot = WorkspaceLogic.formatSlot(upcoming.optional("start_at"), upcoming.optional("end_at"))
            val loc = upcoming.optional("location").ifBlank { "地点待补充" }
            val chain = if (upcoming.optBoolean("chained_with_previous", false)) " · 顺路连办" else ""
            upcoming.getString("title") to "$slot · $loc$chain"
        } else if (pendingCount > 0) {
            val nextTodo = tasks.firstOrNull { it.optString("status", "todo") != "done" }
            val nextTitle = nextTodo?.optString("title").orEmpty().ifBlank { "有 $pendingCount 项待办待安排" }
            nextTitle to "待办 $pendingCount 项 · 点击打开拾序安排今日计划"
        } else {
            "今日事项已清空" to "选中任意应用文字即可「用拾序整理」"
        }
        TodayWidgetCache.saveAndRefresh(Api.appContext, pendingCount, title, meta)
    }

    fun refreshWorkspace() = execute {
        val editingDetail = page == "detail" && selectedTask != null && taskBaseline != null
        val userChanges = if (editingDetail && taskDetailDraft != null) {
            buildTaskPatch(taskDetailDraft!!, taskBaseline!!)
        } else null
        val oldBaseline = taskBaseline

        loadWorkspaceAll()

        var conflictDetected = false
        if (page == "detail" && selectedTask != null) {
            val id = selectedTask!!.getString("id")
            val latest = tasks.find { it.getString("id") == id }
            if (latest == null) {
                selectedTask = null
                taskBaseline = null
                taskDetailDraft = null
                page = "tasks"
            } else {
                taskUpdates = JSONArray(Api.request("/tasks/$id/updates")).objects()
                if (userChanges != null && oldBaseline != null && userChanges.length() > 0) {
                    val merged = JSONObject(latest.toString())
                    userChanges.keys().forEach { key ->
                        val remoteChanged = latest.opt(key)?.toString() != oldBaseline.opt(key)?.toString()
                        val differsFromDraft = latest.opt(key)?.toString() != userChanges.opt(key)?.toString()
                        if (remoteChanged && differsFromDraft) conflictDetected = true
                        merged.put(key, userChanges.opt(key))
                    }
                    taskDetailDraft = draftFromTaskJson(merged)
                } else {
                    taskDetailDraft = draftFromTaskJson(latest)
                }
                selectedTask = latest
                taskBaseline = latest
            }
        }

        if (page == "confirm" && source != null) {
            val sourceId = source!!.getString("id")
            if (sources.any { it.getString("id") == sourceId }) {
                val refreshed = JSONObject(Api.request("/sources/$sourceId/extract", "POST"))
                source = refreshed
                val indices = refreshed.getJSONArray("confirmed_indices")
                confirmed = (0 until indices.length()).map { indices.getInt(it) }.toSet()
                confirmed.forEach { candidateDrafts.remove("$sourceId:$it") }
            } else {
                source = null
                page = "inbox"
            }
        }

        notice = if (conflictDetected) {
            "其他端也修改了你正在编辑的字段。已保留你的输入，请核对后再保存。"
        } else {
            "工作空间已更新。"
        }
    }

    // ---- 快速新增任务弹窗 ----
    fun openQuickAdd(prefillDayKey: String? = null) {
        error = null
        notice = null
        retryAction = null
        if (quickIdempotencyKey == null) {
            quickIdempotencyKey = UUID.randomUUID().toString()
            val prefillDeadline = prefillDayKey?.let { WorkspaceLogic.dayStartIso(it, 18, 0) } ?: ""
            quickDraft = CandidateDraftModel(deadline = prefillDeadline, originalDeadline = prefillDeadline)
        }
        showQuickAdd = true
    }

    fun updateQuickDraft(draft: CandidateDraftModel) {
        quickDraft = draft
    }

    fun closeQuickAdd() {
        if (busy) return
        showQuickAdd = false
    }

    fun submitQuickAdd() = execute {
        val payload = buildTaskFullPayload(quickDraft, requireTitle = true)
            .put("timezone", TimeZone.getDefault().id)
        val created = JSONObject(Api.request("/tasks", "POST", payload, idempotencyKey = quickIdempotencyKey))
        upsertTaskInMemory(created)
        quickIdempotencyKey = null
        quickDraft = CandidateDraftModel()
        showQuickAdd = false
        sources = JSONArray(Api.request("/sources")).objects()
        notice = "任务已添加，给生活的一件小事留好了位置。"
    }

    // ---- 信息收集箱提取、候选任务核对与关联更新 ----
    fun candidateDraft(index: Int, fallbackCandidate: JSONObject): CandidateDraftModel {
        val sid = source?.optString("id").orEmpty()
        return candidateDrafts["$sid:$index"] ?: draftFromTaskJson(fallbackCandidate)
    }

    fun saveCandidateDraft(index: Int, draft: CandidateDraftModel) {
        val sid = source?.optString("id") ?: return
        candidateDrafts["$sid:$index"] = draft
    }

    fun selectCandidateUpdateTarget(index: Int, fallbackCandidate: JSONObject, targetTaskId: String) {
        val current = candidateDraft(index, fallbackCandidate)
        val targetRevision = tasks.find { it.getString("id") == targetTaskId }?.optString("revision").orEmpty()
        saveCandidateDraft(
            index,
            current.copy(
                updateTaskId = targetTaskId,
                updateRevision = targetRevision,
                updateFields = if (targetTaskId.isBlank()) emptySet() else current.updateFields
            )
        )
    }

    fun useLatestRevisionForCandidate(index: Int, fallbackCandidate: JSONObject) {
        val current = candidateDraft(index, fallbackCandidate)
        val latest = tasks.find { it.getString("id") == current.updateTaskId } ?: return
        saveCandidateDraft(index, current.copy(updateRevision = latest.optString("revision")))
        error = null
        retryAction = null
        notice = "已使用最新任务作为核对依据。保留了你的输入，请核对差异后再提交。"
    }

    fun extract(sourceId: String? = null) = execute {
        val imgData = draftImageBase64
        val imgMime = draftImageMime
        val sig = "${input.trim()}|${imgMime.orEmpty()}:${imgData?.length ?: 0}:${imgData?.take(24).orEmpty()}"
        val pending = source?.takeIf {
            imgData == null && it.getString("text") == input.trim() && it.isNull("candidates")
        }?.getString("id")
        val current = sourceId ?: pending ?: kotlin.run {
            val text = input.trim()
            if (text.isEmpty() && imgData == null) {
                throw IllegalArgumentException("请先输入一条生活信息，或选择一张通知截图。")
            }
            if (saved.get<String>("pendingText") != sig || saved.get<String>("pendingKey") == null) {
                saved["pendingText"] = sig
                saved["pendingKey"] = UUID.randomUUID().toString()
            }
            val payload = JSONObject()
                .put("text", text)
                .put("timezone", TimeZone.getDefault().id)
            if (imgData != null && imgMime != null) {
                payload.put("image_data", imgData).put("image_mime", imgMime)
            }
            val created = JSONObject(
                Api.request(
                    "/sources",
                    "POST",
                    payload,
                    saved.get<String>("pendingKey")
                )
            )
            source = created
            if (sources.none { it.getString("id") == created.getString("id") }) {
                sources = listOf(created) + sources
            }
            created.getString("id")
        }
        val extracted = JSONObject(Api.request("/sources/$current/extract", "POST"))
        val latestTasks = JSONArray(Api.request("/tasks")).objects()
        tasks = latestTasks
        source = extracted
        val indices = extracted.getJSONArray("confirmed_indices")
        confirmed = (0 until indices.length()).map { indices.getInt(it) }.toSet()
        confirmed.forEach { candidateDrafts.remove("$current:$it") }
        if (sourceId == null) {
            saved.remove<String>("pendingText")
            saved.remove<String>("pendingKey")
            clearDraftImage()
            editInput("")
        }
        page = "confirm"
    }

    fun submitCandidate(index: Int) = execute {
        val activeSource = source ?: return@execute
        val sid = activeSource.getString("id")
        val candidateJson = activeSource.getJSONArray("candidates").getJSONObject(index)
        val draft = candidateDraft(index, candidateJson)
        val updating = draft.updateTaskId.isNotBlank()

        val savedTask = if (updating) {
            if (tasks.none { it.getString("id") == draft.updateTaskId }) {
                throw IllegalStateException("目标任务已不存在，请明确重新选择处理方式。")
            }
            if (draft.updateFields.isEmpty()) {
                throw IllegalArgumentException("请至少勾选一个更新字段，并核对前后差异。")
            }
            val fullValues = buildTaskFullPayload(draft, requireTitle = "title" in draft.updateFields)
            val fieldsObj = JSONObject()
            draft.updateFields.forEach { key -> fieldsObj.put(key, fullValues.opt(key) ?: JSONObject.NULL) }
            val body = JSONObject()
                .put("task_id", draft.updateTaskId)
                .put("expected_revision", draft.updateRevision)
                .put("fields", fieldsObj)
            try {
                JSONObject(Api.request("/sources/$sid/candidates/$index/update-task", "POST", body))
            } catch (e: ApiException) {
                if (e.statusCode == 409) {
                    tasks = JSONArray(Api.request("/tasks")).objects()
                }
                throw e
            }
        } else {
            val body = buildTaskFullPayload(draft, requireTitle = true)
            JSONObject(Api.request("/sources/$sid/candidates/$index/confirm", "POST", body))
        }

        upsertTaskInMemory(savedTask)
        listOf("title", "deadline", "location", "duration_minutes", "priority", "tags", "notes").forEach { key ->
            candidateJson.put(key, savedTask.opt(key) ?: JSONObject.NULL)
        }
        candidateDrafts.remove("$sid:$index")
        confirmed = confirmed + index
        notice = if (updating) {
            "任务已更新，原始证据与这条变更消息均保留。请到生活计划核对安排影响。"
        } else {
            "已保存，可继续确认或查看任务"
        }
    }

    // ---- 正式任务增删改查 ----
    fun openTask(task: JSONObject) = execute {
        val id = task.getString("id")
        val updates = JSONArray(Api.request("/tasks/$id/updates")).objects()
        selectedTask = task
        taskBaseline = task
        taskDetailDraft = draftFromTaskJson(task)
        taskUpdates = updates
        page = "detail"
    }

    fun openTaskById(taskId: String) {
        val found = tasks.find { it.getString("id") == taskId } ?: return
        openTask(found)
    }

    fun updateTaskDetailDraft(draft: CandidateDraftModel) {
        taskDetailDraft = draft
    }

    fun saveTaskDetail() = execute {
        val current = selectedTask ?: return@execute
        val baseline = taskBaseline ?: current
        val draft = taskDetailDraft ?: return@execute
        val patch = buildTaskPatch(draft, baseline)
        val updated = JSONObject(Api.request("/tasks/${current.getString("id")}", "PATCH", patch))
        upsertTaskInMemory(updated)
        selectedTask = updated
        taskBaseline = updated
        taskDetailDraft = draftFromTaskJson(updated)
        notice = "任务修改已保存"
    }

    fun changeTaskStatus(task: JSONObject, status: String) = execute {
        val updated = JSONObject(
            Api.request("/tasks/${task.getString("id")}", "PATCH", JSONObject().put("status", status))
        )
        upsertTaskInMemory(updated)
        if (selectedTask?.optString("id") == updated.getString("id")) {
            selectedTask = updated
            taskBaseline = updated
            taskDetailDraft = draftFromTaskJson(updated)
        }
        notice = "任务状态已更新"
    }

    fun deleteTask(task: JSONObject) = execute {
        val id = task.getString("id")
        Api.request("/tasks/$id", "DELETE")
        tasks = tasks.filterNot { it.getString("id") == id }
        selectedTask = null
        taskBaseline = null
        taskDetailDraft = null
        loadPlans()
        page = "tasks"
        notice = "任务已删除。"
    }

    fun deleteSource(id: String) = execute {
        Api.request("/sources/$id", "DELETE")
        sources = sources.filterNot { it.getString("id") == id }
        tasks = tasks.filterNot { it.getString("source_id") == id }
        candidateDrafts.keys.removeAll { it.startsWith("$id:") }
        if (source?.optString("id") == id) source = null
        loadPlans()
        page = "inbox"
        notice = "来源已删除。"
    }

    // ---- 周日历与固定日程弹窗 ----
    fun openEventModal(eventId: String? = null, dayKey: String = WorkspaceLogic.todayKey()) {
        error = null
        notice = null
        retryAction = null
        if (eventId != null) {
            val found = events.find { it.getString("id") == eventId } ?: return
            eventModal = EventModalState(
                id = eventId,
                baseline = found,
                title = found.getString("title"),
                startAt = found.getString("start_at"),
                endAt = found.getString("end_at")
            )
        } else {
            eventModal = EventModalState(
                id = null,
                baseline = null,
                title = "",
                startAt = WorkspaceLogic.dayStartIso(dayKey, 9, 0),
                endAt = WorkspaceLogic.dayStartIso(dayKey, 10, 0)
            )
        }
    }

    fun updateEventModal(transform: (EventModalState) -> EventModalState) {
        eventModal = eventModal?.let(transform)
    }

    fun closeEventModal() {
        if (busy) return
        eventModal = null
    }

    fun submitEventModal() = execute {
        val modal = eventModal ?: return@execute
        val cleanTitle = modal.title.trim()
        if (cleanTitle.isEmpty()) throw IllegalArgumentException("请填写日程名称。")
        if (!WorkspaceLogic.isValidPositiveRange(modal.startAt, modal.endAt)) {
            throw IllegalArgumentException("日程结束时间必须晚于开始时间。")
        }
        val full = JSONObject()
            .put("title", cleanTitle)
            .put("start_at", modal.startAt.trim())
            .put("end_at", modal.endAt.trim())

        if (modal.id == null) {
            Api.request("/calendar/events", "POST", full, idempotencyKey = modal.idempotencyKey)
        } else {
            val diff = JSONObject()
            listOf("title", "start_at", "end_at").forEach { key ->
                if (full.optString(key) != modal.baseline?.optString(key)) {
                    diff.put(key, full.opt(key))
                }
            }
            Api.request("/calendar/events/${modal.id}", "PATCH", diff)
        }
        eventModal = null
        loadPlans()
        notice = "日程已保存"
    }

    // 生活计划页内联固定日程表单保存（仅提交相对于初始快照有变动的字段）
    fun saveInlineEvent(id: String?, fields: JSONObject, baseline: JSONObject?, idempotencyKey: String? = null, onSaved: () -> Unit) = execute {
        val changes = JSONObject()
        fields.keys().forEach { key ->
            if (id == null || fields.opt(key) != baseline?.opt(key)) {
                changes.put(key, fields.opt(key))
            }
        }
        Api.request(
            "/calendar/events${id?.let { "/$it" }.orEmpty()}",
            if (id == null) "POST" else "PATCH",
            changes,
            idempotencyKey = if (id == null) idempotencyKey else null
        )
        onSaved()
        loadPlans()
        notice = "日程已保存"
    }

    fun deleteEvent(id: String) = execute {
        Api.request("/calendar/events/$id", "DELETE")
        events = events.filterNot { it.getString("id") == id }
        if (eventModal?.id == id) eventModal = null
        loadPlans()
        notice = "日程已删除"
    }

    // ---- 生活计划生成、双策略切换与周日历 `ICS` 导出 ----
    fun choosePlanStrategy(planId: String, optionKey: String) {
        planChoices[planId] = optionKey
    }

    fun generatePlan(fields: JSONObject) = execute {
        Api.request("/plans/generate", "POST", fields)
        loadPlans()
        val prop = plans.optJSONObject("proposal")
        val itemCount = prop?.optJSONArray("items")?.length() ?: 0
        val unschCount = prop?.optJSONArray("unscheduled")?.length() ?: 0
        notice = if (itemCount == 0 && unschCount > 0) {
            "有 $unschCount 项任务暂时排不进去，下面已展开原因（一般需要先补上预计耗时）。"
        } else {
            "方案排好了，核对一下再确认。"
        }
    }

    fun planAction(id: String, action: String) = execute {
        val body = if (action == "confirm") {
            val proposal = plans.optJSONObject("proposal")
            val chosen = planChoices[id] ?: proposal?.optString("selected_option", "stable") ?: "stable"
            JSONObject().put("option", chosen)
        } else null
        Api.request("/plans/$id/$action", "POST", body)
        loadPlans()
        notice = when (action) {
            "confirm" -> "计划已确认。"
            "reject" -> "方案已取消，保留原计划。"
            else -> "新方案排好了，对比一下变化吧。"
        }
    }

    fun exportCurrentWeekIcs(onSuccess: (filename: String, content: String) -> Unit) = execute {
        val startIso = WorkspaceLogic.dayStartIso(weekStart, 0, 0)
        val endIso = WorkspaceLogic.dayStartIso(WorkspaceLogic.shiftDay(weekStart, 7), 0, 0)
        val encodedStart = java.net.URLEncoder.encode(startIso, "UTF-8")
        val encodedEnd = java.net.URLEncoder.encode(endIso, "UTF-8")
        val text = Api.request("/calendar/export?start_at=$encodedStart&end_at=$encodedEnd")
        onSuccess("拾序-$weekStart.ics", text)
        notice = "本周日历已导出。"
    }

    fun retryLastFailed() {
        val action = retryAction ?: return
        execute(action = action)
    }

    fun clearNotice() {
        notice = null
    }

    // ---- 突发变动一句话解析与重排预览 ----

    fun openDisruptionDialog() {
        disruptionPreview = null
        showDisruptionDialog = true
        error = null
    }

    fun closeDisruptionDialog() {
        if (busy) return
        showDisruptionDialog = false
        disruptionPreview = null
    }

    fun updateDisruptionInput(text: String) {
        disruptionInput = text
        disruptionPreview = null
    }

    fun previewDisruption() = execute(retryable = false) {
        val clean = disruptionInput.trim()
        if (clean.isEmpty()) throw IllegalArgumentException("请描述一下临时变动，例如“下午三点临时开会一小时”。")
        val payload = JSONObject()
            .put("text", clean)
            .put("timezone", TimeZone.getDefault().id)
            .put("buffer_minutes", planBuffer.toIntOrNull()?.coerceIn(0, 120) ?: 10)
            .put("respect_rest_hours", respectRestHours)
            .put("apply_now", false)
        disruptionPreview = JSONObject(Api.request("/copilot/disruption", "POST", payload))
    }

    fun applyDisruption() = execute(retryable = false) {
        val clean = disruptionInput.trim()
        if (clean.isEmpty()) return@execute
        val payload = JSONObject()
            .put("text", clean)
            .put("timezone", TimeZone.getDefault().id)
            .put("buffer_minutes", planBuffer.toIntOrNull()?.coerceIn(0, 120) ?: 10)
            .put("respect_rest_hours", respectRestHours)
            .put("apply_now", true)
        val res = JSONObject(Api.request("/copilot/disruption", "POST", payload))
        showDisruptionDialog = false
        disruptionPreview = null
        disruptionInput = ""
        loadWorkspaceAll()
        page = "plans"
        notice = res.optString("summary", "已按临时变动重新生成对比方案，请核对后确认。")
    }

    // ---- 任务微步骤智能拆解与勾选同步 ----

    fun breakdownTask(taskId: String) = execute(retryable = false) {
        val res = JSONObject(Api.request("/tasks/$taskId/breakdown?save=true", "POST"))
        val subtasks = res.optJSONArray("subtasks") ?: JSONArray()
        val updatedTasks = tasks.map { t ->
            if (t.getString("id") == taskId) JSONObject(t.toString()).put("subtasks", subtasks) else t
        }
        tasks = updatedTasks
        selectedTask = updatedTasks.find { it.getString("id") == taskId } ?: selectedTask
        notice = "已为该任务拆解 ${subtasks.length()} 个可执行微步骤。"
    }

    fun toggleTaskSubtask(taskId: String, subtaskId: String) = execute(retryable = false) {
        val task = tasks.find { it.getString("id") == taskId } ?: return@execute
        val arr = task.optJSONArray("subtasks") ?: JSONArray()
        val nextArr = JSONArray()
        for (i in 0 until arr.length()) {
            val item = JSONObject(arr.getJSONObject(i).toString())
            if (item.optString("id") == subtaskId) {
                item.put("done", !item.optBoolean("done", false))
            }
            nextArr.put(item)
        }
        Api.request("/tasks/$taskId/subtasks", "PUT", JSONObject().put("subtasks", nextArr))
        val updatedTasks = tasks.map { t ->
            if (t.getString("id") == taskId) JSONObject(t.toString()).put("subtasks", nextArr) else t
        }
        tasks = updatedTasks
        selectedTask = updatedTasks.find { it.getString("id") == taskId } ?: selectedTask
    }

    // ---- 灵动岛专注计时器与通知栏实时倒计时同步（每 `5s` 刷新一次通知进度降低系统开销） ----

    fun startFocus(taskId: String?, title: String, plannedMinutes: Int) {
        val mins = plannedMinutes.coerceIn(5, 180)
        val totalSecs = mins * 60
        activeFocus = ActiveFocusState(
            taskId = taskId,
            title = title,
            plannedMinutes = mins,
            totalSeconds = totalSecs,
            remainingSeconds = totalSecs,
            elapsedSeconds = 0,
            paused = false,
            expanded = true,
            conflictWarning = null
        )
        FocusLiveNotification.showOrUpdate(Api.appContext, title, totalSecs, totalSecs, false)
        startFocusTicker()
    }

    private fun startFocusTicker() {
        focusTickerJob?.cancel()
        focusTickerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                val cur = activeFocus ?: break
                if (cur.paused) continue
                val nextRem = (cur.remainingSeconds - 1).coerceAtLeast(0)
                val nextElapsed = cur.elapsedSeconds + 1
                val updated = cur.copy(remainingSeconds = nextRem, elapsedSeconds = nextElapsed)
                activeFocus = updated
                if (nextElapsed % 5 == 0 || nextRem == 0) {
                    FocusLiveNotification.showOrUpdate(Api.appContext, updated.title, nextRem, updated.totalSeconds, false)
                }
            }
        }
    }

    fun openFocusOverlay() {
        activeFocus = activeFocus?.copy(expanded = true)
    }

    fun minimizeFocusOverlay() {
        activeFocus = activeFocus?.copy(expanded = false)
    }

    fun toggleFocusPaused() {
        val cur = activeFocus ?: return
        val next = cur.copy(paused = !cur.paused)
        activeFocus = next
        FocusLiveNotification.showOrUpdate(Api.appContext, next.title, next.remainingSeconds, next.totalSeconds, next.paused)
    }

    fun completeFocus(markTaskDone: Boolean) {
        val cur = activeFocus ?: return
        focusTickerJob?.cancel()
        FocusLiveNotification.cancel(Api.appContext)
        activeFocus = null
        val actualMins = ((cur.elapsedSeconds + 59) / 60).coerceAtLeast(1)
        execute(retryable = false) {
            val body = JSONObject()
                .put("title", cur.title)
                .put("planned_minutes", cur.plannedMinutes)
                .put("actual_minutes", actualMins)
                .put("outcome", if (markTaskDone) "completed" else "stopped")
                .put("mark_task_done", markTaskDone)
                .put("extend_minutes", 0)
            if (!cur.taskId.isNullOrBlank()) body.put("task_id", cur.taskId)
            Api.request("/focus/sessions", "POST", body)
            loadWorkspaceAll()
            notice = if (markTaskDone) "已完成「${cur.title}」，专注记录已纳入耗时自校准。" else "已保存本次专注记录（$actualMins 分钟）。"
        }
    }

    fun extendFocus15m() {
        val cur = activeFocus ?: return
        val next = cur.copy(
            totalSeconds = cur.totalSeconds + 15 * 60,
            remainingSeconds = cur.remainingSeconds + 15 * 60,
            paused = false
        )
        activeFocus = next
        FocusLiveNotification.showOrUpdate(Api.appContext, next.title, next.remainingSeconds, next.totalSeconds, false)
        val actualSoFar = ((cur.elapsedSeconds + 59) / 60).coerceAtLeast(1)
        viewModelScope.launch {
            runCatching {
                val body = JSONObject()
                    .put("title", cur.title)
                    .put("planned_minutes", cur.plannedMinutes)
                    .put("actual_minutes", actualSoFar)
                    .put("outcome", "extended")
                    .put("mark_task_done", false)
                    .put("extend_minutes", 15)
                if (!cur.taskId.isNullOrBlank()) body.put("task_id", cur.taskId)
                JSONObject(Api.request("/focus/sessions", "POST", body))
            }.getOrNull()?.let { res ->
                val warn = res.optional("conflict_warning").ifBlank { null }
                activeFocus = activeFocus?.copy(conflictWarning = warn)
                notice = warn ?: "已顺延 15 分钟，后续时段暂无冲突。"
                refreshInsightsQuietly()
            }
        }
    }

    fun stopFocus() {
        focusTickerJob?.cancel()
        FocusLiveNotification.cancel(Api.appContext)
        activeFocus = null
    }

    // ---- 语音录入工作台开关与转写结果路由 ----

    fun openVoiceStudio(mode: String = "inbox", initialText: String = "") {
        voiceStudioMode = mode
        voiceStudioInitialText = initialText
        showVoiceStudio = true
        error = null
    }

    fun closeVoiceStudio() {
        showVoiceStudio = false
    }

    fun submitVoiceStudioResult(spokenText: String, mode: String) {
        val clean = spokenText.trim()
        showVoiceStudio = false
        if (clean.isEmpty()) return
        if (mode == "disruption") {
            disruptionInput = clean
            disruptionPreview = null
            showDisruptionDialog = true
            previewDisruption()
        } else {
            receiveVoiceCapture(clean)
        }
    }

    fun receiveVoiceCapture(spokenText: String) {
        val clean = spokenText.trim()
        if (clean.isEmpty()) return
        editInput(clean)
        page = "inbox"
        extract()
    }

    // ---- 课表与固定日程截图 `OCR` 预览及批量导入 ----

    fun openScheduleImportDialog() {
        scheduleImportPreview = null
        showScheduleImportDialog = true
        error = null
    }

    fun closeScheduleImportDialog() {
        if (busy) return
        showScheduleImportDialog = false
    }

    fun updateScheduleImportText(text: String) {
        scheduleImportText = text
    }

    fun attachScheduleImportImage(base64: String, mime: String, label: String) {
        scheduleImportImageBase64 = base64
        scheduleImportImageMime = mime
        scheduleImportImageLabel = label
        scheduleImportPreview = null
    }

    fun clearScheduleImportImage() {
        scheduleImportImageBase64 = null
        scheduleImportImageMime = null
        scheduleImportImageLabel = null
    }

    fun fillSampleTimetable() {
        scheduleImportText = "周一 08:00-09:40 高等数学 教三201\n周二 14:00-15:40 人工智能导论 信息楼305\n周四 10:00-11:30 软件创新大赛项目组会"
        scheduleImportPreview = null
    }

    fun previewScheduleImport() = execute(retryable = false) {
        if (scheduleImportText.isBlank() && scheduleImportImageBase64 == null) {
            throw IllegalArgumentException("请上传一张课表/会议表截图，或粘贴日程文字。")
        }
        val payload = JSONObject()
            .put("text", scheduleImportText.trim())
            .put("timezone", TimeZone.getDefault().id)
            .put("week_start", weekStart)
        if (scheduleImportImageBase64 != null && scheduleImportImageMime != null) {
            payload.put("image_data", scheduleImportImageBase64)
            payload.put("image_mime", scheduleImportImageMime)
        }
        scheduleImportPreview = JSONObject(Api.request("/calendar/import-image", "POST", payload))
    }

    fun confirmScheduleBatchImport(selectedEvents: List<JSONObject>) = execute(retryable = false) {
        if (selectedEvents.isEmpty()) throw IllegalArgumentException("请至少勾选一条日程导入。")
        val arr = JSONArray()
        selectedEvents.forEach { ev ->
            arr.put(
                JSONObject()
                    .put("title", ev.getString("title"))
                    .put("start_at", ev.getString("start_at"))
                    .put("end_at", ev.getString("end_at"))
            )
        }
        val res = JSONObject(Api.request("/calendar/events/batch", "POST", JSONObject().put("events", arr)))
        val createdCount = res.optJSONArray("created")?.length() ?: 0
        val skippedCount = res.optJSONArray("skipped")?.length() ?: 0
        showScheduleImportDialog = false
        scheduleImportPreview = null
        scheduleImportText = ""
        clearScheduleImportImage()
        loadWorkspaceAll()
        notice = if (skippedCount > 0) "已批量导入 $createdCount 条固定日程（跳过 $skippedCount 条冲突项）。"
        else "已一键导入 $createdCount 条固定日程至周日历。"
    }

    // ---- 每周生活复盘与耗时偏差自校准 ----

    fun openWeeklyReview() {
        showWeeklyReview = true
        viewModelScope.launch { refreshInsightsQuietly() }
    }

    fun closeWeeklyReview() {
        showWeeklyReview = false
    }

    private fun upsertTaskInMemory(task: JSONObject) {
        val id = task.getString("id")
        val existingIndex = tasks.indexOfFirst { it.getString("id") == id }
        val changed = existingIndex < 0 || tasks[existingIndex].optString("revision") != task.optString("revision")
        tasks = if (existingIndex < 0) {
            listOf(task) + tasks
        } else {
            tasks.toMutableList().also { it[existingIndex] = task }
        }
        if (changed) {
            val nextPlans = JSONObject(plans.toString())
            for (key in listOf("confirmed", "proposal")) {
                nextPlans.optJSONObject(key)?.put("is_stale", true)
            }
            plans = nextPlans
        }
        syncTodayWidget()
    }

    fun draftFromTaskJson(json: JSONObject): CandidateDraftModel {
        val tagsArr = json.optJSONArray("tags")
        val tagsList = tagsArr?.strings().orEmpty()
        val dl = json.optional("deadline")
        return CandidateDraftModel(
            title = json.optString("title", ""),
            location = json.optional("location"),
            deadline = dl,
            originalDeadline = dl,
            durationMinutes = json.optional("duration_minutes"),
            priority = json.optString("priority", "normal").ifBlank { "normal" },
            tagsText = tagsList.joinToString(", "),
            notes = json.optional("notes")
        )
    }

    private fun buildTaskFullPayload(draft: CandidateDraftModel, requireTitle: Boolean): JSONObject {
        val title = draft.title.trim()
        if (requireTitle && title.isEmpty()) {
            throw IllegalArgumentException("请填写任务名称，名称不能只有空格。")
        }
        if (title.length > 200) throw IllegalArgumentException("任务名称不能超过 200 字。")
        val location = draft.location.trim()
        if (location.length > 200) throw IllegalArgumentException("地点不能超过 200 字。")
        if (!WorkspaceLogic.isValidIsoDateTime(draft.deadline)) {
            throw IllegalArgumentException("截止时间格式不正确，请重新选择日期与时间。")
        }
        val duration: Int? = if (draft.durationMinutes.isBlank()) null else {
            draft.durationMinutes.trim().toIntOrNull()?.takeIf { it in 1..1440 }
                ?: throw IllegalArgumentException("预计耗时须为 1–1440 之间的整数分钟。")
        }
        val tags = WorkspaceLogic.parseTags(draft.tagsText)
        WorkspaceLogic.validateTags(tags)?.let { throw IllegalArgumentException(it) }
        if (draft.notes.length > 4000) throw IllegalArgumentException("备注不能超过 4000 字。")

        val deadlineValue = WorkspaceLogic.effectiveDeadlineIso(draft.deadline, draft.originalDeadline)
        return JSONObject()
            .put("title", title)
            .put("location", location.ifEmpty { JSONObject.NULL })
            .put("deadline", deadlineValue ?: JSONObject.NULL)
            .put("duration_minutes", duration ?: JSONObject.NULL)
            .put("priority", draft.priority)
            .put("tags", JSONArray(tags))
            .put("notes", draft.notes)
    }

    private fun buildTaskPatch(draft: CandidateDraftModel, baseline: JSONObject): JSONObject {
        val full = buildTaskFullPayload(draft, requireTitle = true)
        val patch = JSONObject()
        listOf("title", "location", "deadline", "duration_minutes", "priority", "notes").forEach { key ->
            val newVal = full.opt(key)
            val oldVal = if (baseline.isNull(key) || !baseline.has(key)) JSONObject.NULL else baseline.opt(key)
            if (newVal?.toString() != oldVal?.toString()) {
                patch.put(key, newVal)
            }
        }
        val newTags = full.getJSONArray("tags").strings()
        val oldTags = baseline.optJSONArray("tags")?.strings().orEmpty()
        if (newTags != oldTags) {
            patch.put("tags", JSONArray(newTags))
        }
        return patch
    }

    fun updateAssistantDraft(text: String) {
        assistantDraft = text
    }

    fun toggleAssistantExpanded() {
        assistantExpanded = !assistantExpanded
    }

    fun clearAssistantHistory() {
        assistantMessages = emptyList()
        assistantExpanded = false
    }

    fun sendAssistantMessage(rawText: String = assistantDraft) {
        val clean = rawText.trim()
        if (clean.isEmpty() || assistantBusy) return
        val prior = assistantMessages.takeLast(10)
        assistantMessages = assistantMessages + AssistantTurn("user", clean)
        assistantDraft = ""
        assistantExpanded = true
        assistantBusy = true
        viewModelScope.launch {
            try {
                val historyArr = JSONArray()
                prior.forEach { turn ->
                    historyArr.put(JSONObject().put("role", turn.role).put("content", turn.content))
                }
                val payload = JSONObject()
                    .put("message", clean)
                    .put("history", historyArr)
                    .put("timezone", TimeZone.getDefault().id)
                    .put("current_page", page)
                    .put("today_day", todayDay)
                val res = JSONObject(Api.request("/assistant/chat", "POST", payload))
                val reply = res.optString("reply", "已处理完成。")
                val receipts = mutableListOf<String>()
                val actArr = res.optJSONArray("actions_executed")
                if (actArr != null) {
                    for (i in 0 until actArr.length()) {
                        val lbl = actArr.optJSONObject(i)?.optString("label").orEmpty()
                        if (lbl.isNotBlank()) receipts.add(lbl)
                    }
                }
                val suggestions = res.optJSONArray("suggestions")?.strings().orEmpty()
                assistantMessages = assistantMessages + AssistantTurn("assistant", reply, receipts, suggestions)
                if (res.optBoolean("workspace_mutated", false)) {
                    loadWorkspaceAll()
                    if (receipts.isNotEmpty()) notice = receipts.first()
                }
                val cmds = res.optJSONArray("client_commands")
                if (cmds != null) {
                    for (i in 0 until cmds.length()) {
                        val cmd = cmds.optJSONObject(i) ?: continue
                        when (cmd.optString("type")) {
                            "start_focus" -> startFocus(
                                taskId = cmd.optString("task_id").takeIf { it.isNotBlank() },
                                title = cmd.optString("title", "沉浸专注"),
                                plannedMinutes = cmd.optInt("planned_minutes", 25).coerceIn(5, 120)
                            )
                            "navigate" -> {
                                val target = cmd.optString("page")
                                if (target.isNotBlank() && target != page) requestNavigate(target)
                            }
                            "open_tool" -> when (cmd.optString("tool")) {
                                "quick_add" -> openQuickAdd(todayDay)
                                "disruption" -> openDisruptionDialog()
                                "voice" -> openVoiceStudio("inbox")
                                "timetable" -> openScheduleImportDialog()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                assistantMessages = assistantMessages + AssistantTurn(
                    role = "assistant",
                    content = "没连上小序：${e.message ?: "请求失败"}，稍后再试。",
                    suggestions = listOf("总结今日待办与重点")
                )
            } finally {
                assistantBusy = false
            }
        }
    }

    private fun execute(retryable: Boolean = true, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        notice = null
        retryAction = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                error = connectionErrorMessage()
                if (retryable) retryAction = action
            } catch (e: Exception) {
                error = e.message ?: "操作失败，请重试。"
                if (retryable && e !is IllegalArgumentException) retryAction = action
            } finally {
                busy = false
            }
        }
    }
}
