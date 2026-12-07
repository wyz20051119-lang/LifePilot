package cn.shixu.lifepilot

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

internal fun encodeImageUriToBase64(context: Context, uri: Uri): Triple<String, String, String>? {
    return runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        val maxEdge = 1600
        val longest = max(decoded.width, decoded.height)
        val scaled = if (longest > maxEdge) {
            val ratio = maxEdge.toFloat() / longest.toFloat()
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else decoded
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        val jpegBytes = out.toByteArray()
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        if (jpegBytes.size > 4_800_000) return null
        val base64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val label = uri.lastPathSegment?.substringAfterLast('/')?.take(40) ?: "已选截图.jpg"
        Triple(base64, "image/jpeg", label)
    }.getOrNull()
}

internal fun decodeBase64Bitmap(base64: String?): Bitmap? {
    if (base64.isNullOrBlank()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}

class MainActivity : ComponentActivity() {
    private var sharedText by mutableStateOf<String?>(null)
    private var sharedImage by mutableStateOf<Triple<String, String, String>?>(null)
    private var shortcutTab by mutableStateOf<String?>(null)

    private fun receive(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND -> {
                val mime = intent.type.orEmpty()
                if (mime == "text/plain") {
                    sharedText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                    intent.removeExtra(Intent.EXTRA_TEXT)
                } else if (mime.startsWith("image/")) {
                    val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(Intent.EXTRA_STREAM)
                    }
                    if (streamUri != null) {
                        sharedImage = encodeImageUriToBase64(this, streamUri)
                        intent.removeExtra(Intent.EXTRA_STREAM)
                    }
                }
            }
            Intent.ACTION_PROCESS_TEXT -> {
                val selected = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()
                if (!selected.isNullOrEmpty()) {
                    sharedText = selected
                    intent.removeExtra(Intent.EXTRA_PROCESS_TEXT)
                }
            }
            TodayWidgetProvider.ACTION_OPEN_TAB -> {
                val tab = intent.getStringExtra(TodayWidgetProvider.EXTRA_TAB)
                if (!tab.isNullOrBlank()) {
                    shortcutTab = tab
                    intent.removeExtra(TodayWidgetProvider.EXTRA_TAB)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Api.init(applicationContext)
        receive(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1001)
                }
            }
        }
        enableEdgeToEdge()
        setContent {
            val vm: PilotViewModel = viewModel()
            LifePilotTheme(darkTheme = vm.connected && vm.preferences.darkTheme) {
                SakugaVfxStage {
                    PilotApp(
                        vm = vm,
                        sharedText = sharedText,
                        sharedImage = sharedImage,
                        shortcutTab = shortcutTab,
                        consumeShare = { sharedText = null },
                        consumeSharedImage = { sharedImage = null },
                        consumeShortcutTab = { shortcutTab = null }
                    )
                }
            }
        }
    }
}

@Composable
fun PilotApp(
    vm: PilotViewModel = viewModel(),
    sharedText: String? = null,
    sharedImage: Triple<String, String, String>? = null,
    shortcutTab: String? = null,
    consumeShare: () -> Unit = {},
    consumeSharedImage: () -> Unit = {},
    consumeShortcutTab: () -> Unit = {}
) {
    val context = LocalContext.current
    val glass = LocalGlassPalette.current
    var pendingIcsContent by remember { mutableStateOf<String?>(null) }

    val createIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/calendar")
    ) { uri ->
        val content = pendingIcsContent
        pendingIcsContent = null
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    LaunchedEffect(sharedText) {
        sharedText?.let {
            vm.receiveSharedText(it)
            consumeShare()
        }
    }

    LaunchedEffect(sharedImage) {
        sharedImage?.let { (b64, mime, label) ->
            vm.receiveSharedImage(b64, mime, label)
            consumeSharedImage()
        }
    }

    LaunchedEffect(shortcutTab) {
        shortcutTab?.let { tab ->
            vm.receiveShortcutTab(tab)
            consumeShortcutTab()
        }
    }

    BackHandler(enabled = vm.connected && vm.page != "today" && !vm.busy) {
        val target = when (vm.page) {
            "detail" -> "tasks"
            "confirm" -> "inbox"
            else -> "today"
        }
        vm.requestNavigate(target)
    }

    if (vm.bootstrapping) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AuthFluidBackground()
            GlassCard(strong = true, cornerRadius = 24.dp, contentPadding = PaddingValues(28.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    BrandWordmark()
                    // #1-171 Thinking Orb: Working
                    SakugaThinkingOrb(mode = SakugaOrbMode.WORKING, size = 86.dp)
                    Text("正在唤醒拾序 AI 工作空间…", style = MaterialTheme.typography.bodyMedium, color = glass.mutedInk)
                }
            }
        }
        return
    }

    if (!vm.connected) {
        AuthScreen(vm)
        return
    }

    val activeTab = when (vm.page) {
        "confirm" -> "inbox"
        "detail" -> "tasks"
        else -> vm.page
    }
    val openVoiceStudioFromSidebar: () -> Unit = {
        vm.openVoiceStudio(mode = if (vm.page == "plans") "disruption" else "inbox")
    }
    val mobileNavItems = remember {
        listOf(
            DockNavItem("today", "今日", LifePilotIcons.Home),
            DockNavItem("inbox", "收集箱", LifePilotIcons.Inbox),
            DockNavItem("tasks", "任务", LifePilotIcons.Tasks),
            DockNavItem("calendar", "周日历", LifePilotIcons.Calendar),
            DockNavItem("plans", "计划", LifePilotIcons.PlansClock)
        )
    }
    val wideNavItems = remember {
        mobileNavItems + DockNavItem("insights", "复盘", LifePilotIcons.Insights)
    }
    val sidebarTools = listOf(
        SidebarToolAction(
            key = "disruption",
            label = "突发",
            icon = LifePilotIcons.Bolt,
            onClick = { vm.openDisruptionDialog() }
        ),
        SidebarToolAction(
            key = "voice",
            label = "语音",
            icon = LifePilotIcons.Mic,
            activeDot = vm.showVoiceStudio,
            onClick = openVoiceStudioFromSidebar
        ),
        SidebarToolAction(
            key = "focus",
            label = "专注",
            icon = LifePilotIcons.FocusTimer,
            activeDot = vm.activeFocus != null,
            onClick = {
                if (vm.activeFocus != null) {
                    vm.openFocusOverlay()
                } else {
                    val firstPending = vm.tasks.firstOrNull { it.optString("status") != "done" }
                    vm.startFocus(
                        taskId = firstPending?.optString("id"),
                        title = firstPending?.optString("title") ?: "沉浸专注时段",
                        plannedMinutes = firstPending?.optional("duration_minutes")?.toIntOrNull() ?: 25
                    )
                }
            }
        ),
        SidebarToolAction(
            key = "timetable",
            label = "课表",
            icon = LifePilotIcons.ScanImport,
            onClick = { vm.openScheduleImportDialog() }
        )
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 720.dp

        // Full-screen animated ambient Fog-Blue Mesh Gradient canvas
        WorkspaceMeshBackground(activeSection = activeTab)

        val mainContent: @Composable (Modifier) -> Unit = { contentMod ->
            Column(modifier = contentMod.imePadding()) {
                WorkspaceTopBar(vm = vm, isWide = isWide, onVoiceClick = openVoiceStudioFromSidebar)

                if (vm.busy) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SakugaThinkingOrb(mode = SakugaOrbMode.WORKING, size = 34.dp)
                        LinearProgressIndicator(
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(999.dp)),
                            color = SakugaColors.Accent,
                            trackColor = glass.tintWash
                        )
                    }
                }

                vm.error?.let { err ->
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                err,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            if (vm.retryAction != null) {
                                TextButton(onClick = { vm.retryLastFailed() }, enabled = !vm.busy) {
                                    Text("重试")
                                }
                            }
                        }
                    }
                }

                // Notice is now rendered as #1-271 SakugaDashToast floating at top-center!

                // iOS 26 fluid lens emergence transition between workspace sections
                AnimatedContent(
                    targetState = vm.page,
                    transitionSpec = {
                        (fadeIn(tween(300, easing = FastOutSlowInEasing)) +
                            scaleIn(tween(340, easing = FastOutSlowInEasing), initialScale = 0.972f) +
                            slideInVertically(tween(320, easing = FastOutSlowInEasing)) { 18 })
                            .togetherWith(fadeOut(tween(150)))
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    label = "pageTransition"
                ) { targetPage ->
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Box(modifier = Modifier.fillMaxSize().widthIn(max = 1180.dp)) {
                            when (targetPage) {
                                "today" -> TodayScreen(vm)
                                "inbox" -> Inbox(vm)
                                "confirm" -> ConfirmationScreen(vm)
                                "tasks" -> TaskList(vm)
                                "detail" -> TaskDetail(vm)
                                "calendar" -> WeekCalendarScreen(vm) { filename, content ->
                                    pendingIcsContent = content
                                    runCatching { createIcsLauncher.launch(filename) }
                                        .onFailure {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/calendar"
                                                putExtra(Intent.EXTRA_SUBJECT, filename)
                                                putExtra(Intent.EXTRA_TEXT, content)
                                            }
                                            context.startActivity(Intent.createChooser(sendIntent, "导出日历 ICS"))
                                        }
                                }
                                "plans" -> PlanningScreen(vm)
                                "insights" -> InsightsScreen(vm)
                                "profile" -> ProfileScreen(vm)
                                else -> TodayScreen(vm)
                            }
                        }
                    }
                }
            }
        }

        if (isWide) {
            // Tablet / Desktop layout: Dual floating Liquid Glass Sidebar (Core Views + AI Copilot Tools)
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 18.dp, top = 16.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GlassUnifiedSidebar(
                        items = wideNavItems,
                        activeKey = activeTab,
                        onSelect = { vm.requestNavigate(it) },
                        tools = sidebarTools,
                        enabled = !vm.busy
                    )
                }
                mainContent(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            // Phone layout: Workspace + floating bottom Liquid Glass 5-tab pill dock
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                mainContent(Modifier.weight(1f).fillMaxWidth())
                GlassFloatingDock(
                    items = mobileNavItems,
                    activeKey = activeTab,
                    onSelect = { vm.requestNavigate(it) },
                    enabled = !vm.busy,
                    vertical = false
                )
            }
        }

        // Dynamic Island floating live focus capsule when minimized
        FocusDynamicIslandPill(
            vm = vm,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp)
        )

        // #1-271 Sakuga Dash Toast floating notification (covers both notices & errors)
        SakugaDashToast(
            message = vm.notice ?: vm.error,
            isError = vm.notice == null && vm.error != null,
            onDismiss = { vm.clearNotice() },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 14.dp)
        )
    }

    QuickAddDialog(vm)
    EventEditorDialog(vm)
    DisruptionCopilotDialog(vm)
    VoiceStudioDialog(vm)
    ScheduleImportDialog(vm)
    FocusTimerOverlayDialog(vm)
    WeeklyReviewDialog(vm)

    if (vm.pendingNavigationTarget != null) {
        AlertDialog(
            onDismissRequest = { vm.cancelPendingNavigation() },
            title = { Text("有尚未保存的修改") },
            text = { Text("当前页面有未保存的编辑内容，直接离开将放弃本次修改。") },
            confirmButton = {
                TextButton(onClick = { vm.confirmDiscardAndNavigate() }) {
                    Text("放弃修改并离开", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.cancelPendingNavigation() }) {
                    Text("继续编辑")
                }
            }
        )
    }
}

@Composable
private fun WorkspaceTopBar(
    vm: PilotViewModel,
    isWide: Boolean,
    onVoiceClick: () -> Unit = {}
) {
    val glass = LocalGlassPalette.current
    var showMobileTools by remember { mutableStateOf(false) }
    val modeLabel = when {
        vm.visionEnabled -> "AI 多模态"
        vm.llmConfigured && vm.ocrAvailable -> "AI + OCR"
        vm.llmConfigured -> "AI 文本"
        vm.ocrAvailable -> "OCR + 规则"
        else -> "规则解析"
    }
    val initial = vm.profile?.optString("display_name")?.firstOrNull()?.uppercase() ?: "拾"

    if (isWide) {
        // Exact Web workspace-today-glass-1440.png: open airy canvas with floating top-right Brand + Avatar pill!
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FloatingBrandSignaturePill(
                avatarInitial = initial,
                profileActive = vm.page == "profile",
                modeLabel = modeLabel,
                modeActive = vm.llmConfigured || vm.ocrAvailable,
                enabled = !vm.busy,
                onAvatarClick = { vm.requestNavigate("profile") },
                onBrandClick = { vm.requestNavigate("today") },
                profileTagModifier = Modifier.testTag("profileButton")
            )
        }
    } else {
        // Compact mobile floating crystal capsule strip with AI Tools quick menu
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .iosLiquidGlassSurface(
                        cornerRadius = 999.dp,
                        fillColor = glass.dockFill,
                        elevation = 7.dp
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BrandWordmark(compact = true, onClick = { if (!vm.busy) vm.requestNavigate("today") })
                    GlassBadge(text = "● $modeLabel", tone = if (vm.llmConfigured || vm.ocrAvailable) "accent" else "neutral")
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box {
                        GlassIconCircleButton(
                            onClick = { showMobileTools = true },
                            icon = LifePilotIcons.Bolt,
                            contentDescription = "AI 快捷工具",
                            enabled = !vm.busy,
                            size = 34.dp
                        )
                        DropdownMenu(expanded = showMobileTools, onDismissRequest = { showMobileTools = false }) {
                            DropdownMenuItem(text = { Text("突发状况 · 一句话调整") }, onClick = { showMobileTools = false; vm.openDisruptionDialog() })
                            DropdownMenuItem(text = { Text("语音随口记") }, onClick = { showMobileTools = false; onVoiceClick() })
                            DropdownMenuItem(text = { Text("沉浸专注计时") }, onClick = {
                                showMobileTools = false
                                if (vm.activeFocus != null) vm.openFocusOverlay()
                                else {
                                    val first = vm.tasks.firstOrNull { it.optString("status") != "done" }
                                    vm.startFocus(first?.optString("id"), first?.optString("title") ?: "沉浸专注时段", first?.optional("duration_minutes")?.toIntOrNull() ?: 25)
                                }
                            })
                            DropdownMenuItem(text = { Text("拍课表批量导入") }, onClick = { showMobileTools = false; vm.openScheduleImportDialog() })
                            DropdownMenuItem(text = { Text("晨间简报与生活复盘") }, onClick = { showMobileTools = false; vm.requestNavigate("insights") })
                        }
                    }
                    GlassIconCircleButton(
                        onClick = { vm.openWorkspaceSearch() },
                        icon = LifePilotIcons.Search,
                        contentDescription = "搜索任务",
                        enabled = !vm.busy,
                        size = 34.dp
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (vm.page == "profile") glass.fogBlueHover else glass.fogBlue,
                        modifier = Modifier
                            .testTag("profileButton")
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !vm.busy) { vm.requestNavigate("profile") }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                initial,
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFF7F9FB),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Inbox(vm: PilotViewModel) {
    val context = LocalContext.current
    val glass = LocalGlassPalette.current
    var deleteId by remember { mutableStateOf<String?>(null) }
    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val encoded = encodeImageUriToBase64(context, uri)
            if (encoded != null) {
                vm.attachDraftImage(encoded.first, encoded.second, encoded.third)
            }
        }
    }

    val headerCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 26.dp, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 22.dp)) {
            Text("信息收集箱", style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
            Text(
                "先收下零散的信息，再把它整理成清楚的事。支持粘贴文字、跨应用划词「用拾序整理」及截图自动 OCR 识别。",
                style = MaterialTheme.typography.bodyMedium,
                color = glass.mutedInk
            )
        }
    }

    val composerCard: @Composable () -> Unit = {
        GlassCard(strong = true, cornerRadius = 28.dp, contentPadding = PaddingValues(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(LifePilotIcons.Inbox, contentDescription = null, tint = glass.fogBlue, modifier = Modifier.size(18.dp))
                Text("生活信息", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
            }
            OutlinedTextField(
                value = vm.input,
                onValueChange = vm::editInput,
                placeholder = { Text("例如：明天下午五点前去图书馆还书，周五之前取快递。") },
                minLines = 4,
                enabled = !vm.busy,
                shape = RoundedCornerShape(14.dp),
                colors = glassTextFieldColors(),
                supportingText = { Text("${vm.input.length} / 10000") },
                modifier = Modifier.fillMaxWidth().testTag("sourceInput")
            )
            if (vm.draftImageBase64 != null) {
                val previewBitmap = remember(vm.draftImageBase64) { decodeBase64Bitmap(vm.draftImageBase64) }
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
                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = "已选截图预览",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vm.draftImageLabel ?: "已附带截图", style = MaterialTheme.typography.labelLarge, color = glass.carbonInk)
                            Text(
                                when {
                                    vm.visionEnabled -> "将调用多模态视觉模型识别截图内容"
                                    vm.llmConfigured && vm.ocrAvailable -> "将自动进行本地中文 OCR 识图并交由 AI 提取"
                                    vm.ocrAvailable -> "将自动进行本地中文 OCR 识图并用规则引擎提取"
                                    vm.llmConfigured -> "当前大模型仅支持文本，提交后可对照截图核对录入"
                                    else -> "离线规则模式下提交后可对照截图录入"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.mutedInk
                            )
                        }
                        TextButton(onClick = { vm.clearDraftImage() }, enabled = !vm.busy) {
                            Text("移除", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassSecondaryButton(
                    onClick = { vm.openVoiceStudio(mode = "inbox", initialText = vm.input) },
                    enabled = !vm.busy
                ) { Text("语音说") }
                GlassSecondaryButton(
                    onClick = { pickImageLauncher.launch("image/*") },
                    enabled = !vm.busy
                ) { Text("选截图") }
                GlassSecondaryButton(
                    onClick = { vm.fillExampleInput() },
                    enabled = !vm.busy
                ) { Text("示例") }
                GlassPrimaryButton(
                    onClick = { vm.extract() },
                    enabled = (vm.input.isNotBlank() || vm.draftImageBase64 != null) && vm.input.length <= 10000 && !vm.busy,
                    modifier = Modifier.weight(1f)
                ) { Text("提取候选任务 →") }
            }
        }
    }

    val workflowGuideCard: @Composable () -> Unit = {
        GlassCard(cornerRadius = 28.dp, contentPadding = PaddingValues(22.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("从碎片，到事务", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                    Text("轻触任意步骤卡，扇形滑出快捷操作。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                }
                SakugaThinkingOrb(mode = SakugaOrbMode.SEARCHING, size = 44.dp)
            }
            // #1-239 Tilted Candy Brick Stack + #1-249 Action Node Cards with fanned-out colorful circular buttons!
            val guideBricks = if (glass.isDark) SakugaCandyBricksDark else SakugaCandyBricksLight
            SakugaActionNodeCard(
                nodeIndex = "01",
                title = "收下生活信息",
                description = "粘贴聊天、通知文字、语音随口说或上传截图",
                accentColor = Color(0xFFFFE77A),
                tiltDegrees = -1.35f,
                cardFill = guideBricks[0],
                actions = listOf(
                    SakugaNodeAction("示例", Color(0xFFFFB8DB)) { vm.fillExampleInput() },
                    SakugaNodeAction("语音", Color(0xFF9EDBFF)) { vm.openVoiceStudio("inbox") }
                )
            )
            SakugaActionNodeCard(
                nodeIndex = "02",
                title = "整理候选任务",
                description = "AI + 本地 OCR 提取事项，完整保留原始证据",
                accentColor = Color(0xFFFFB8DB),
                tiltDegrees = 1.05f,
                cardFill = guideBricks[1],
                actions = listOf(
                    SakugaNodeAction("提取", Color(0xFFFFE77A)) { if (vm.input.isNotBlank() || vm.draftImageBase64 != null) vm.extract() }
                )
            )
            SakugaActionNodeCard(
                nodeIndex = "03",
                title = "由你修改确认",
                description = "核对时间地点与关键追问，决定要不要落单",
                accentColor = Color(0xFF9BF2BA),
                tiltDegrees = -0.85f,
                cardFill = guideBricks[2],
                actions = listOf(
                    SakugaNodeAction("任务", Color(0xFFFFE77A)) { vm.requestNavigate("tasks") }
                )
            )
            SakugaActionNodeCard(
                nodeIndex = "04",
                title = "进入时空排程",
                description = "顺路连办、避开夜间作息，一键确认今天计划",
                accentColor = Color(0xFF9EDBFF),
                tiltDegrees = 1.25f,
                cardFill = guideBricks[3],
                actions = listOf(
                    SakugaNodeAction("排程", Color(0xFFFFCB91)) { vm.requestNavigate("plans") },
                    SakugaNodeAction("突发", Color(0xFFFFB8DB)) { vm.openDisruptionDialog() }
                )
            )
        }
    }

    val renderSourceCard: @Composable (JSONObject) -> Unit = { sourceItem ->
        val sid = sourceItem.getString("id")
        val savedCount = vm.tasks.count { it.optString("source_id") == sid }
        val candidatesArr = sourceItem.optJSONArray("candidates")
        val statusBadge = when {
            savedCount > 0 -> "已确认 $savedCount 项"
            candidatesArr != null -> "${candidatesArr.length()} 项候选"
            else -> "待整理"
        }

        GlassCard(cornerRadius = 18.dp, contentPadding = PaddingValues(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    WorkspaceLogic.formatShortReadable(sourceItem.getString("created_at"), emptyText = sourceItem.getString("created_at")),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.mutedInk
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (sourceItem.optBoolean("has_image", false)) {
                        GlassBadge("截图", tone = "accent")
                    }
                    GlassBadge(statusBadge, tone = if (savedCount > 0) "success" else "neutral")
                }
            }
            Text(sourceItem.getString("text"), style = MaterialTheme.typography.bodyLarge, color = glass.carbonInk)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { vm.extract(sid) }, enabled = !vm.busy) { Text("查看候选任务 >", color = glass.fogBlue) }
                TextButton(onClick = { deleteId = sid }, enabled = !vm.busy) {
                    Text("删除来源", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 820.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (isWide) 28.dp else 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { headerCard() }
            item {
                // #1-088 Seamless Youth Marquee
                SakugaYouthMarquee(
                    items = listOf(
                        "脑子说记住了，其实是骗你的",
                        "群消息 99+？直接糊进来让 AI 帮你翻",
                        "取件码截图丢过来，告别驿站原地翻相册",
                        "快递、还书、打印一趟顺路打包带走",
                        "突发加课别慌，一键救场保住睡眠",
                        "先丢收集箱，待办落不落单全凭你发落"
                    )
                )
            }
            if (isWide) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier.weight(1.62f),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            composerCard()
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("已收集的信息", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                                Text("${vm.sources.size} 条来源", style = MaterialTheme.typography.labelMedium, color = glass.mutedInk)
                            }
                            if (vm.sources.isEmpty()) {
                                GlassCard(cornerRadius = 18.dp) {
                                    Text("收集箱还是空的。提交、划词或分享的信息会保存在这里。", color = glass.mutedInk)
                                }
                            } else {
                                vm.sources.forEach { src -> renderSourceCard(src) }
                            }
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            workflowGuideCard()
                        }
                    }
                }
            } else {
                item { composerCard() }
                item {
                    Text("已收集的信息（${vm.sources.size} 条）", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                }
                if (vm.sources.isEmpty()) {
                    item {
                        GlassCard(cornerRadius = 18.dp) {
                            Text("收集箱还是空的。提交、划词或分享的信息会保存在这里。", color = glass.mutedInk)
                        }
                    }
                }
                items(vm.sources, key = { it.getString("id") }) { sourceItem ->
                    renderSourceCard(sourceItem)
                }
            }
        }
    }

    if (deleteId != null) {
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("删除这条来源？") },
            text = { Text("原始信息、候选及由此创建的正式任务都会删除。若该来源曾用于更新其他任务，对应变更记录也会移除，其他任务保留当前值。") },
            confirmButton = {
                TextButton(onClick = { vm.deleteSource(deleteId!!); deleteId = null }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteId = null }) { Text("取消") }
            }
        )
    }
}

@Composable
fun ConfirmationScreen(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    val activeSource = vm.source ?: return
    val candidates = activeSource.getJSONArray("candidates").objects()
    val progress = if (candidates.isEmpty()) 0f else vm.confirmed.size.toFloat() / candidates.size.toFloat()

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("confirmationList"),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TextButton(onClick = { vm.requestNavigate("inbox") }, enabled = !vm.busy) { Text("← 返回收集箱", color = glass.fogBlue) }
            GlassCard(cornerRadius = 20.dp) {
                Text("确认候选任务", style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
                val sourceImg = remember(activeSource.optional("image_data")) {
                    decodeBase64Bitmap(activeSource.optional("image_data"))
                }
                if (sourceImg != null) {
                    Image(
                        bitmap = sourceImg.asImageBitmap(),
                        contentDescription = "来源截图",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(RoundedCornerShape(14.dp))
                    )
                }
                val ocrText = activeSource.optional("ocr_text")
                if (ocrText.isNotBlank()) {
                    Surface(
                        color = glass.tintWash,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, glass.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("截图 OCR 识别原文", style = MaterialTheme.typography.labelMedium, color = glass.fogBlue)
                            Text(ocrText, style = MaterialTheme.typography.bodySmall, color = glass.carbonInk)
                        }
                    }
                }
                Text(activeSource.getString("text"), style = MaterialTheme.typography.bodyMedium, color = glass.carbonInk)
                val engineName = when (activeSource.optString("extractor")) {
                    "llm-multimodal-v1" -> "AI 大模型"
                    "llm-ocr-v1" -> "AI + 本地 OCR"
                    "rules-ocr-v1" -> "本地 OCR + 规则"
                    else -> "离线规则"
                }
                GlassBadge("解析引擎 · $engineName", tone = "accent")
                if (candidates.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("候选确认进度", style = MaterialTheme.typography.labelMedium, color = glass.mutedInk)
                        Text("${vm.confirmed.size} / ${candidates.size}", style = MaterialTheme.typography.labelMedium, color = glass.carbonInk)
                    }
                    AnimatedGlassProgress(progress = progress)
                }
            }
        }

        itemsIndexed(candidates, key = { index, _ -> "${activeSource.getString("id")}-$index" }) { index, candidate ->
            val isConfirmed = index in vm.confirmed
            val draft = if (isConfirmed) vm.draftFromTaskJson(candidate) else vm.candidateDraft(index, candidate)

            CandidateReviewCard(
                vm = vm,
                sourceId = activeSource.getString("id"),
                candidate = candidate,
                index = index,
                draft = draft,
                locked = isConfirmed
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateReviewCard(
    vm: PilotViewModel,
    sourceId: String,
    candidate: JSONObject,
    index: Int,
    draft: CandidateDraftModel,
    locked: Boolean
) {
    val glass = LocalGlassPalette.current
    val reviewObj = candidate.optJSONObject("review")
    val rawQuestions = remember(reviewObj) {
        reviewObj?.optJSONArray("questions")?.objects().orEmpty().map {
            ReviewQuestionItem(it.getString("field"), it.getString("title"), it.getString("reason"))
        }
    }
    val relatedTasks = remember(reviewObj) {
        reviewObj?.optJSONArray("related_tasks")?.objects().orEmpty().map {
            RelatedTaskItem(it.getString("id"), it.getString("title"), it.getString("reason"))
        }
    }
    val relatedIds = remember(relatedTasks) { relatedTasks.map { it.id }.toSet() }
    val selectableTasks = remember(vm.tasks, sourceId, relatedIds) {
        vm.tasks.filter { it.optString("source_id") != sourceId }
            .sortedByDescending { it.getString("id") in relatedIds }
    }
    val targetTask = selectableTasks.find { it.getString("id") == draft.updateTaskId }
    val targetPresentFields = remember(targetTask) {
        if (targetTask == null) emptySet()
        else listOf("title", "deadline", "location", "duration_minutes", "priority", "tags", "notes")
            .filter { key -> !targetTask.isNull(key) && targetTask.optString(key).isNotBlank() }
            .toSet()
    }
    val visibleQuestions = WorkspaceLogic.activeQuestions(rawQuestions, draft, targetPresentFields)

    var showTargetMenu by remember { mutableStateOf(false) }

    GlassCard(strong = !locked, cornerRadius = 22.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("候选任务 ${index + 1}", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!candidate.isNull("confidence")) {
                    val pct = (candidate.optDouble("confidence", 0.0) * 100).toInt().coerceIn(0, 100)
                    GlassBadge("置信度 $pct%", tone = "neutral")
                }
                if (!candidate.optBoolean("evidence_grounded", true)) {
                    GlassBadge("证据待核对", tone = "warning")
                }
                GlassBadge(if (locked) "已确认保存" else "等待确认", tone = if (locked) "success" else "warning")
            }
        }

        Surface(
            color = glass.tintWash,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("提取依据", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                Text(candidate.getString("evidence"), style = MaterialTheme.typography.bodyMedium, color = glass.carbonInk)
            }
        }

        if (!locked && visibleQuestions.isNotEmpty()) {
            Surface(
                color = glass.warningBg,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, glass.warningText.copy(alpha = 0.2f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("先核对影响安排的关键信息", style = MaterialTheme.typography.titleSmall, color = glass.warningText)
                    visibleQuestions.forEach { q ->
                        Text("• ${q.title}\n  ${q.reason}", style = MaterialTheme.typography.bodySmall, color = glass.carbonInk)
                    }
                }
            }
        }

        if (!locked && (selectableTasks.isNotEmpty() || draft.updateTaskId.isNotBlank())) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("这条消息如何处理", style = MaterialTheme.typography.labelLarge, color = glass.carbonInk)
                val currentResolutionLabel = when {
                    draft.updateTaskId.isBlank() -> "创建新任务"
                    targetTask == null -> "原目标任务已删除，请重新选择"
                    else -> "更新：${targetTask.getString("title")}${if (targetTask.getString("id") in relatedIds) "（可能关联）" else ""}"
                }
                Box {
                    GlassSecondaryButton(
                        onClick = { showTargetMenu = true },
                        enabled = !vm.busy,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(currentResolutionLabel) }
                    DropdownMenu(expanded = showTargetMenu, onDismissRequest = { showTargetMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("创建新任务") },
                            onClick = {
                                showTargetMenu = false
                                vm.selectCandidateUpdateTarget(index, candidate, "")
                            }
                        )
                        selectableTasks.forEach { taskItem ->
                            val tid = taskItem.getString("id")
                            val badge = if (tid in relatedIds) "（可能关联）" else ""
                            DropdownMenuItem(
                                text = { Text("更新：${taskItem.getString("title")}$badge") },
                                onClick = {
                                    showTargetMenu = false
                                    vm.selectCandidateUpdateTarget(index, candidate, tid)
                                }
                            )
                        }
                    }
                }

                if (relatedTasks.isNotEmpty()) {
                    Text(
                        relatedTasks.joinToString("\n") { "${it.title}：${it.reason}" },
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.mutedInk
                    )
                }

                if (draft.updateTaskId.isNotBlank()) {
                    val allKeys = WorkspaceLogic.UPDATABLE_FIELDS.map { it.first }.toSet()
                    val allSelected = draft.updateFields.size == allKeys.size
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("选择需要更新的字段", style = MaterialTheme.typography.labelMedium, color = glass.carbonInk)
                        TextButton(
                            onClick = {
                                vm.saveCandidateDraft(
                                    index,
                                    draft.copy(updateFields = if (allSelected) emptySet() else allKeys)
                                )
                            },
                            enabled = !vm.busy
                        ) {
                            Text(if (allSelected) "取消全选" else "全选字段", color = glass.fogBlue)
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        WorkspaceLogic.UPDATABLE_FIELDS.forEach { (fieldKey, fieldName) ->
                            val selected = fieldKey in draft.updateFields
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val nextSet = if (selected) draft.updateFields - fieldKey else draft.updateFields + fieldKey
                                    vm.saveCandidateDraft(index, draft.copy(updateFields = nextSet))
                                },
                                enabled = !vm.busy,
                                label = { Text("更新$fieldName") }
                            )
                        }
                    }
                }
            }
        }

        TaskDraftFieldsEditor(
            draft = draft,
            onDraftChange = { vm.saveCandidateDraft(index, it) },
            enabled = !locked && !vm.busy,
            enabledFields = if (draft.updateTaskId.isNotBlank() && !locked) draft.updateFields else null,
            titleTag = "candidateTitle"
        )

        if (!locked && draft.updateTaskId.isNotBlank()) {
            Surface(color = glass.tintWash, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (targetTask == null) {
                        Text("目标任务已不存在，请重新选择。", color = MaterialTheme.colorScheme.error)
                    } else {
                        Text("更新前后核对：${targetTask.getString("title")}", style = MaterialTheme.typography.titleSmall, color = glass.carbonInk)
                        val staleRev = draft.updateRevision != targetTask.optString("revision")
                        if (staleRev) {
                            Text("任务已变化，请使用最新版本重新核对差异。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            GlassSecondaryButton(
                                onClick = { vm.useLatestRevisionForCandidate(index, candidate) },
                                enabled = !vm.busy
                            ) { Text("使用最新版本重新核对") }
                        }
                        if (draft.updateFields.isEmpty()) {
                            Text("请至少勾选一个需要更新的字段。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                        } else {
                            draft.updateFields.forEach { key ->
                                val label = WorkspaceLogic.UPDATABLE_FIELDS.find { it.first == key }?.second ?: key
                                val oldFormatted = formatTaskFieldForDiff(key, targetTask)
                                val newFormatted = formatDraftFieldForDiff(key, draft)
                                Text("$label：$oldFormatted → $newFormatted", style = MaterialTheme.typography.bodySmall, color = glass.carbonInk)
                            }
                        }
                    }
                }
            }
        }

        val validTitle = (draft.updateTaskId.isNotBlank() && "title" !in draft.updateFields) ||
            (draft.title.trim().isNotEmpty() && draft.title.trim().length <= 200)
        val validMinutes = draft.durationMinutes.isBlank() || draft.durationMinutes.toIntOrNull()?.let { it in 1..1440 } == true
        val validDeadline = WorkspaceLogic.isValidIsoDateTime(draft.deadline)

        GlassPrimaryButton(
            onClick = { vm.submitCandidate(index) },
            enabled = !locked && !vm.busy && validTitle && validMinutes && validDeadline,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                when {
                    locked -> "已确认保存"
                    draft.updateTaskId.isNotBlank() -> "更新所选任务"
                    else -> "确认并保存"
                }
            )
        }
    }
}

private fun formatTaskFieldForDiff(key: String, task: JSONObject): String {
    return when (key) {
        "deadline" -> task.optional("deadline").takeIf { it.isNotBlank() }?.let { WorkspaceLogic.formatReadable(it) } ?: "未设置"
        "duration_minutes" -> task.optional("duration_minutes").takeIf { it.isNotBlank() }?.let { "$it 分钟" } ?: "未设置"
        "priority" -> WorkspaceLogic.priorityLabel(task.optString("priority", "normal"))
        "tags" -> task.optJSONArray("tags")?.strings()?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "未设置"
        else -> task.optional(key).ifBlank { "未设置" }
    }
}

private fun formatDraftFieldForDiff(key: String, draft: CandidateDraftModel): String {
    return when (key) {
        "title" -> draft.title.trim().ifEmpty { "未设置" }
        "location" -> draft.location.trim().ifEmpty { "未设置" }
        "deadline" -> draft.deadline.takeIf { it.isNotBlank() }?.let { WorkspaceLogic.formatReadable(it) } ?: "未设置"
        "duration_minutes" -> draft.durationMinutes.trim().takeIf { it.isNotEmpty() }?.let { "$it 分钟" } ?: "未设置"
        "priority" -> WorkspaceLogic.priorityLabel(draft.priority)
        "tags" -> WorkspaceLogic.parseTags(draft.tagsText).takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "未设置"
        "notes" -> draft.notes.ifBlank { "未设置" }
        else -> "未设置"
    }
}

@Composable
fun TaskDraftFieldsEditor(
    draft: CandidateDraftModel,
    onDraftChange: (CandidateDraftModel) -> Unit,
    enabled: Boolean,
    enabledFields: Set<String>? = null,
    titleTag: String? = null
) {
    fun fieldEnabled(name: String) = enabled && (enabledFields == null || name in enabledFields)
    val validMinutes = draft.durationMinutes.isBlank() || draft.durationMinutes.toIntOrNull()?.let { it in 1..1440 } == true
    val tagError = WorkspaceLogic.validateTags(WorkspaceLogic.parseTags(draft.tagsText))
    val fieldShape = RoundedCornerShape(14.dp)
    val tfColors = glassTextFieldColors()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = draft.title,
            onValueChange = { onDraftChange(draft.copy(title = it)) },
            label = { Text("任务名称") },
            enabled = fieldEnabled("title"),
            isError = fieldEnabled("title") && (draft.title.isBlank() || draft.title.length > 200),
            shape = fieldShape,
            colors = tfColors,
            modifier = Modifier
                .fillMaxWidth()
                .let { m -> if (titleTag != null) m.testTag(titleTag) else m }
        )

        OutlinedTextField(
            value = draft.location,
            onValueChange = { onDraftChange(draft.copy(location = it)) },
            label = { Text("地点（可留空）") },
            enabled = fieldEnabled("location"),
            isError = draft.location.length > 200,
            shape = fieldShape,
            colors = tfColors,
            modifier = Modifier.fillMaxWidth()
        )

        DateTimePickerField(
            label = "截止时间（可留空）",
            value = draft.deadline,
            onValueChange = { onDraftChange(draft.copy(deadline = it)) },
            enabled = fieldEnabled("deadline"),
            allowClear = true,
            showQuickPresets = true
        )

        // #1-225 Scrub Number Field with rubber-band bounce for fast duration dialing
        val parsedDur = draft.durationMinutes.toIntOrNull()?.coerceIn(5, 240) ?: 30
        SakugaScrubNumberField(
            label = "拖拽快调耗时",
            value = parsedDur,
            onValueChange = { nextMin -> onDraftChange(draft.copy(durationMinutes = nextMin.toString())) },
            range = 5..240,
            step = 5,
            unit = "分钟",
            enabled = fieldEnabled("duration_minutes")
        )

        OutlinedTextField(
            value = draft.durationMinutes,
            onValueChange = { onDraftChange(draft.copy(durationMinutes = it)) },
            label = { Text("预计耗时 / 分钟（1–1440，可留空）") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            enabled = fieldEnabled("duration_minutes"),
            isError = !validMinutes,
            singleLine = true,
            shape = fieldShape,
            colors = tfColors,
            modifier = Modifier.fillMaxWidth()
        )

        Text("优先级", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("low" to "低", "normal" to "普通", "high" to "高").forEach { (value, label) ->
                FilterChip(
                    selected = draft.priority == value,
                    onClick = { onDraftChange(draft.copy(priority = value)) },
                    enabled = fieldEnabled("priority"),
                    label = { Text(label) }
                )
            }
        }

        OutlinedTextField(
            value = draft.tagsText,
            onValueChange = { onDraftChange(draft.copy(tagsText = it)) },
            label = { Text("标签（逗号分隔，最多 5 个）") },
            placeholder = { Text("例如：生活, 学习") },
            enabled = fieldEnabled("tags"),
            isError = tagError != null,
            supportingText = tagError?.let { msg -> { Text(msg) } },
            singleLine = true,
            shape = fieldShape,
            colors = tfColors,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = draft.notes,
            onValueChange = { onDraftChange(draft.copy(notes = it)) },
            label = { Text("备注") },
            placeholder = { Text("需要携带的物品、取件码或补充步骤…") },
            enabled = fieldEnabled("notes"),
            minLines = 2,
            maxLines = 5,
            shape = fieldShape,
            colors = tfColors,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskList(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    val now = Instant.now()
    val zone = ZoneId.systemDefault()
    var onlyHighPriority by rememberSaveable { mutableStateOf(false) }
    val allTags = remember(vm.tasks) {
        vm.tasks.flatMap { it.optJSONArray("tags")?.strings().orEmpty() }.distinct()
    }
    val doneTotalCount = remember(vm.tasks) { vm.tasks.count { it.optString("status") == "done" } }
    val allTasksProgress = if (vm.tasks.isEmpty()) 0f else doneTotalCount.toFloat() / vm.tasks.size.toFloat()
    val query = vm.taskSearch.trim().lowercase()
    val filteredTasks = remember(vm.tasks, vm.taskFilter, vm.tagFilter, onlyHighPriority, query, now) {
        vm.tasks.filter { task ->
            val matchesStatus = WorkspaceLogic.taskMatchesStatus(task.optString("status"), task.optional("deadline"), vm.taskFilter, now)
            val tags = task.optJSONArray("tags")?.strings().orEmpty()
            val matchesTag = vm.tagFilter.isBlank() || vm.tagFilter in tags
            val matchesHigh = !onlyHighPriority || task.optString("priority") == "high"
            val searchable = "${task.optString("title")} ${task.optional("location")} ${tags.joinToString(" ")} ${task.optional("notes")}".lowercase()
            matchesStatus && matchesTag && matchesHigh && (query.isEmpty() || searchable.contains(query))
        }.sortedWith(
            compareBy<JSONObject> { it.optString("status") == "done" }
                .thenBy { WorkspaceLogic.parseInstant(it.optional("deadline")) ?: Instant.MAX }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().testTag("taskList")) {
        val isWide = maxWidth >= 820.dp

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                GlassCard(cornerRadius = 20.dp, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("我的任务", style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
                            Text("只收录你确认过的任务，原始信息始终可追溯。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassSecondaryButton(onClick = { vm.requestNavigate("inbox") }, enabled = !vm.busy) { Text("粘贴提取") }
                            GlassPrimaryButton(onClick = { vm.openQuickAdd() }, enabled = !vm.busy) { Text("+ 新建任务") }
                        }
                    }

                    // #1-270 Storm Progress Bar tracking total completion across all tasks
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("总任务风暴完成度", style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                            Text(
                                if (vm.tasks.isEmpty()) "待创建" else "${(allTasksProgress * 100).toInt()}%（$doneTotalCount / ${vm.tasks.size}）",
                                style = MaterialTheme.typography.labelSmall,
                                color = glass.fogBlue
                            )
                        }
                        SakugaStormProgress(progress = allTasksProgress)
                    }

                    OutlinedTextField(
                        value = vm.taskSearch,
                        onValueChange = vm::updateTaskSearch,
                        label = { Text("搜索任务") },
                        placeholder = { Text("名称、地点、标签或备注…") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = glassTextFieldColors(),
                        enabled = !vm.busy,
                        modifier = Modifier.fillMaxWidth().testTag("taskSearchInput")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "all" to "全部",
                                "pending" to "未完成",
                                "todo" to "待办",
                                "postponed" to "延期",
                                "overdue" to "逾期",
                                "done" to "已完成"
                            ).forEach { (filterKey, label) ->
                                val count = vm.tasks.count {
                                    WorkspaceLogic.taskMatchesStatus(it.optString("status"), it.optional("deadline"), filterKey, now)
                                }
                                FilterChip(
                                    selected = vm.taskFilter == filterKey,
                                    onClick = { vm.updateTaskFilter(filterKey) },
                                    enabled = !vm.busy,
                                    label = { Text("$label $count") }
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        // #1-267 Smear Toggle for instant High-Priority slice
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("仅高优", style = MaterialTheme.typography.labelSmall, color = glass.carbonInk)
                            SakugaSmearToggle(
                                checked = onlyHighPriority,
                                onCheckedChange = { onlyHighPriority = it },
                                enabled = !vm.busy
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        GlassSegmentedSwitch(
                            options = listOf("list" to "列表", "board" to "看板"),
                            selectedKey = vm.taskView,
                            onSelect = vm::updateTaskView,
                            enabled = !vm.busy,
                            modifier = Modifier.width(136.dp)
                        )
                    }

                    if (allTags.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = vm.tagFilter.isBlank(),
                                onClick = { vm.updateTagFilter("") },
                                label = { Text("全部标签") }
                            )
                            allTags.forEach { tag ->
                                FilterChip(
                                    selected = vm.tagFilter == tag,
                                    onClick = { vm.updateTagFilter(if (vm.tagFilter == tag) "" else tag) },
                                    label = { Text("#$tag") }
                                )
                            }
                        }
                    }
                }
            }

            if (vm.taskView == "board") {
                val columns = listOf("todo" to "待办", "postponed" to "已延期", "done" to "已完成")
                val renderBoardCol: @Composable (String, String, Modifier) -> Unit = { colStatus, colLabel, mod ->
                    val columnTasks = filteredTasks.filter { it.optString("status", "todo") == colStatus }
                    GlassCard(modifier = mod, cornerRadius = 18.dp, contentPadding = PaddingValues(14.dp)) {
                        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(colLabel, style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                            GlassBadge("${columnTasks.size}", tone = "neutral")
                        }
                        if (columnTasks.isEmpty()) {
                            Text("这里暂时没有任务", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                        } else {
                            columnTasks.forEach { task ->
                                Surface(
                                    color = glass.inputFill.copy(alpha = 0.85f),
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, glass.hairline),
                                    modifier = Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { vm.openTask(task) }
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(task.getString("title"), style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                                        Text(
                                            WorkspaceLogic.formatShortReadable(task.optional("deadline"), zone),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = glass.mutedInk
                                        )
                                        val tags = task.optJSONArray("tags")?.strings().orEmpty()
                                        if (tags.isNotEmpty()) {
                                            Text(tags.joinToString("  ") { "#$it" }, style = MaterialTheme.typography.labelSmall, color = glass.fogBlue)
                                        }
                                        val notes = task.optional("notes")
                                        if (notes.isNotBlank()) {
                                            Text(notes.take(80), style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                                        }
                                        TextButton(
                                            onClick = { vm.changeTaskStatus(task, if (colStatus == "done") "todo" else "done") },
                                            enabled = !vm.busy
                                        ) {
                                            Text(if (colStatus == "done") "恢复待办" else "完成任务", color = glass.fogBlue)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (isWide) {
                    item(key = "board-row") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            columns.forEach { (st, lb) -> renderBoardCol(st, lb, Modifier.weight(1f)) }
                        }
                    }
                } else {
                    columns.forEach { (st, lb) ->
                        item(key = "board-$st") { renderBoardCol(st, lb, Modifier.fillMaxWidth()) }
                    }
                }
            } else {
                if (filteredTasks.isEmpty()) {
                    item {
                        GlassCard(cornerRadius = 20.dp) {
                            Text(
                                if (query.isNotEmpty() || vm.taskFilter != "all" || vm.tagFilter.isNotBlank()) "没有找到匹配的任务"
                                else "给生活里的小事，一个落点",
                                style = MaterialTheme.typography.titleMedium,
                                color = glass.carbonInk
                            )
                            Text(
                                if (query.isNotEmpty() || vm.taskFilter != "all" || vm.tagFilter.isNotBlank()) "换个关键词或筛选条件试试。"
                                else "把一条生活信息放进收集箱，或点击「新建任务」直接记录。",
                                style = MaterialTheme.typography.bodySmall,
                                color = glass.mutedInk
                            )
                        }
                    }
                }
                items(filteredTasks, key = { it.getString("id") }) { task ->
                    val done = task.optString("status") == "done"
                    val overdue = WorkspaceLogic.taskMatchesStatus(task.optString("status"), task.optional("deadline"), "overdue", now)
                    val tags = task.optJSONArray("tags")?.strings().orEmpty()

                    GlassCard(
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { vm.openTask(task) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassCircleCheckbox(
                                checked = done,
                                onCheckedChange = { vm.changeTaskStatus(task, if (done) "todo" else "done") },
                                enabled = !vm.busy
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        task.getString("title"),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (done) glass.mutedInk else glass.carbonInk,
                                        textDecoration = if (done) TextDecoration.LineThrough else null
                                    )
                                    if (task.optString("priority") == "high") GlassBadge("高优先级", tone = "warning")
                                    else if (task.optString("status") == "postponed") GlassBadge("已延期", tone = "warning")
                                }
                                Text(
                                    "${WorkspaceLogic.statusLabel(task.optString("status"))} · ${task.optional("location").ifBlank { "地点待补充" }} · ${task.optional("duration_minutes").let { if (it.isBlank()) "耗时待补充" else "$it 分钟" }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.mutedInk
                                )
                                Text(
                                    WorkspaceLogic.formatShortReadable(task.optional("deadline"), zone, emptyText = "截止时间待补充"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (overdue) MaterialTheme.colorScheme.error else glass.mutedInk
                                )
                                if (tags.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        tags.forEach { tag -> GlassBadge("#$tag", tone = "neutral") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TaskDetail(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    val task = vm.selectedTask ?: return
    val draft = vm.taskDetailDraft ?: vm.draftFromTaskJson(task)
    var deleting by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val tags = task.optJSONArray("tags")?.strings().orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("detailList"),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            TextButton(onClick = { vm.requestNavigate("tasks") }, enabled = !vm.busy) { Text("← 返回我的任务", color = glass.fogBlue) }
            GlassCard(cornerRadius = 20.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(task.getString("title"), style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk, modifier = Modifier.weight(1f))
                    GlassBadge(
                        WorkspaceLogic.statusLabel(task.getString("status")),
                        tone = if (task.getString("status") == "done") "success" else "neutral"
                    )
                }
                HorizontalDivider(color = glass.hairline)
                Text("优先级：${WorkspaceLogic.priorityLabel(task.optString("priority", "normal"))}", color = glass.carbonInk)
                Text("地点：${task.optional("location").ifBlank { "待补充" }}", color = glass.carbonInk)
                Text("截止：${WorkspaceLogic.formatReadable(task.optional("deadline"), emptyText = "待补充")}", color = glass.carbonInk)
                Text("耗时：${task.optional("duration_minutes").ifBlank { "待补充" }} 分钟", color = glass.carbonInk)
                if (tags.isNotEmpty()) Text("标签：${tags.joinToString(", ")}", color = glass.carbonInk)
                if (task.optional("notes").isNotBlank()) Text("备注：${task.optional("notes")}", color = glass.carbonInk)
                HorizontalDivider(color = glass.hairline)
                Text("来源证据", style = MaterialTheme.typography.labelLarge, color = glass.fogBlue)
                Text(task.getString("evidence"), style = MaterialTheme.typography.bodyMedium, color = glass.carbonInk)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassPrimaryButton(
                        onClick = {
                            vm.startFocus(
                                taskId = task.getString("id"),
                                title = task.getString("title"),
                                plannedMinutes = task.optional("duration_minutes").toIntOrNull() ?: 25
                            )
                        },
                        enabled = !vm.busy
                    ) { Text("▶ 开始专注") }
                    GlassSecondaryButton(
                        onClick = { vm.changeTaskStatus(task, if (task.getString("status") == "done") "todo" else "done") },
                        enabled = !vm.busy
                    ) { Text(if (task.getString("status") == "done") "恢复待办" else "标记完成") }
                    GlassSecondaryButton(
                        onClick = { vm.changeTaskStatus(task, "postponed") },
                        enabled = !vm.busy
                    ) { Text("延期") }
                    TextButton(onClick = { vm.extract(task.getString("source_id")) }, enabled = !vm.busy) {
                        Text("原始来源 →", color = glass.fogBlue)
                    }
                }
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { editing = !editing }, enabled = !vm.busy) {
                        Text(if (editing) "收起编辑" else "编辑任务字段", color = glass.fogBlue)
                    }
                    TextButton(onClick = { deleting = true }, enabled = !vm.busy) {
                        Text("删除任务", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // Innovation 2: AI Subtasks Micro-step Breakdown Card
        item {
            val subtasks = task.optJSONArray("subtasks")?.objects().orEmpty()
            val doneCount = subtasks.count { it.optBoolean("done", false) }
            val tid = task.getString("id")
            GlassCard(cornerRadius = 24.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("微步骤拆解清单", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                        Text(
                            if (subtasks.isEmpty()) "大任务不知道从哪下手？让 AI 拆成 3–5 个低阻力小步骤。"
                            else "已完成 $doneCount / ${subtasks.size} 步，专注计时中也可同步勾选。",
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.mutedInk
                        )
                    }
                    GlassSecondaryButton(
                        onClick = { vm.breakdownTask(tid) },
                        enabled = !vm.busy
                    ) {
                        Text(if (subtasks.isEmpty()) "✦ AI 拆解步骤" else "重新拆解")
                    }
                }
                if (subtasks.isNotEmpty()) {
                    AnimatedGlassProgress(progress = doneCount.toFloat() / subtasks.size.toFloat())
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                    onCheckedChange = { vm.toggleTaskSubtask(tid, stId) },
                                    enabled = !vm.busy
                                )
                                Text(
                                    text = st.optString("title"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (stDone) glass.mutedInk else glass.carbonInk,
                                    textDecoration = if (stDone) TextDecoration.LineThrough else null,
                                    modifier = Modifier.weight(1f)
                                )
                                GlassBadge("${st.optInt("minutes", 15)} 分钟", tone = "neutral")
                            }
                        }
                    }
                }
            }
        }

        if (editing) {
            item {
                GlassCard(strong = true, cornerRadius = 20.dp) {
                    Text("编辑任务", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                    TaskDraftFieldsEditor(
                        draft = draft,
                        onDraftChange = vm::updateTaskDetailDraft,
                        enabled = !vm.busy,
                        titleTag = "candidateTitle"
                    )
                    val validMinutes = draft.durationMinutes.isBlank() || draft.durationMinutes.toIntOrNull()?.let { it in 1..1440 } == true
                    GlassPrimaryButton(
                        onClick = { vm.saveTaskDetail() },
                        enabled = !vm.busy && draft.title.trim().isNotEmpty() && validMinutes && WorkspaceLogic.isValidIsoDateTime(draft.deadline),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("保存修改") }
                }
            }
        }

        item {
            GlassCard(cornerRadius = 20.dp) {
                Text("消息变更记录", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                if (vm.taskUpdates.isEmpty()) {
                    Text("还没有通过新消息更新过这项任务。", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                } else {
                    vm.taskUpdates.forEach { entry ->
                        Surface(
                            color = glass.tintWash,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(WorkspaceLogic.formatReadable(entry.optString("created_at")), style = MaterialTheme.typography.labelSmall, color = glass.mutedInk)
                                Text(entry.optString("source_text"), style = MaterialTheme.typography.bodyMedium, color = glass.carbonInk)
                                val changesObj = entry.optJSONObject("changes") ?: JSONObject()
                                val beforeObj = entry.optJSONObject("before_data") ?: JSONObject()
                                val afterObj = entry.optJSONObject("after_data") ?: JSONObject()
                                changesObj.keys().forEach { key ->
                                    val label = WorkspaceLogic.UPDATABLE_FIELDS.find { it.first == key }?.second ?: key
                                    Text("$label：${formatTaskFieldForDiff(key, beforeObj)} → ${formatTaskFieldForDiff(key, afterObj)}", style = MaterialTheme.typography.bodySmall, color = glass.carbonInk)
                                }
                                TextButton(onClick = { vm.extract(entry.getString("source_id")) }, enabled = !vm.busy) {
                                    Text("查看变更来源 →", color = glass.fogBlue)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("删除这项任务？") },
            text = { Text("原始来源会保留在收集箱中。") },
            confirmButton = {
                TextButton(onClick = { deleting = false; vm.deleteTask(task) }) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text("取消") }
            }
        )
    }
}
