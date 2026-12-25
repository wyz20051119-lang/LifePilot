package cn.shixu.lifepilot

/*
 * 登录/首次建号页面（`AuthScreen`）与个人中心页面（`ProfileScreen`）。
 * 支持响应式双栏/单栏布局、后端服务地址连通性测试、个人资料与外观开关维护及密码修改。
 */

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AuthScreen(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var setupKey by rememberSaveable { mutableStateOf("") }
    var expandServerConfig by rememberSaveable { mutableStateOf(false) }

    val setup = vm.settingUp
    val fieldShape = RoundedCornerShape(14.dp)
    val fieldColors = glassTextFieldColors()

    Box(modifier = Modifier.fillMaxSize().testTag("authScreen")) {
        AuthFluidBackground()

        // 右上角品牌徽标胶囊，与网页端 `.brand-signature` 布局对齐
        BrandWordmark(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 16.dp, end = 20.dp)
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
        ) {
            val isWide = maxWidth >= 760.dp

            val authFormCard: @Composable (Modifier) -> Unit = { cardMod ->
                Column(
                    modifier = cardMod.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    GlassCard(strong = true, cornerRadius = 30.dp, contentPadding = PaddingValues(30.dp)) {
                        Text(
                            text = if (setup) "设置工作空间账号" else "登录你的工作空间",
                            style = MaterialTheme.typography.headlineMedium,
                            color = glass.carbonInk
                        )
                        Text(
                            text = if (setup) "用后端 .env 中的访问密钥确认工作空间归属，再设置今后登录用的账号和密码。"
                            else "用账号和密码登录，继续整理你的日程和任务。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = glass.mutedInk
                        )

                        vm.error?.let { msg ->
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    msg,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }

                        vm.notice?.let { msg ->
                            Surface(
                                color = glass.tintWash,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, glass.hairline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    msg,
                                    color = glass.carbonInk,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(2.dp))

                        if (setup) {
                            OutlinedTextField(
                                value = setupKey,
                                onValueChange = { setupKey = it },
                                label = { Text("旧访问密钥（API_TOKEN）") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                enabled = !vm.busy,
                                shape = fieldShape,
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth().testTag("setupKeyInput")
                            )
                        }

                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("账号") },
                            supportingText = if (setup) ({ Text("3–32 位英文字母、数字、点、连字符或下划线") }) else null,
                            singleLine = true,
                            enabled = !vm.busy,
                            shape = fieldShape,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth().testTag("loginUsername")
                        )

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("密码") },
                            supportingText = if (setup) ({ Text("至少 12 个字符") }) else null,
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            enabled = !vm.busy,
                            shape = fieldShape,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth().testTag("loginPassword")
                        )

                        if (setup) {
                            OutlinedTextField(
                                value = confirmPassword,
                                onValueChange = { confirmPassword = it },
                                label = { Text("确认密码") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                enabled = !vm.busy,
                                shape = fieldShape,
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth().testTag("setupConfirmPassword")
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        GlassPrimaryButton(
                            onClick = {
                                if (setup) vm.setupAccount(setupKey, username, password, confirmPassword)
                                else vm.login(username, password)
                            },
                            enabled = !vm.busy && username.isNotBlank() && password.isNotEmpty() && (!setup || (setupKey.isNotBlank() && confirmPassword.isNotEmpty())),
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("authSubmitButton")
                        ) {
                            Text(
                                text = if (vm.busy) (if (setup) "正在设置" else "正在登录")
                                else (if (setup) "设置账号并登录" else "登录工作空间"),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Spacer(Modifier.width(10.dp))
                            if (vm.busy) {
                                WaveLoadingDots(color = Color(0xFFF7F9FB))
                            } else {
                                Text("→", style = MaterialTheme.typography.titleMedium)
                            }
                        }

                        if (vm.initialized != true) {
                            HorizontalDivider(color = glass.hairline)
                            TextButton(
                                onClick = { vm.toggleSetupMode() },
                                enabled = !vm.busy,
                                modifier = Modifier.align(Alignment.Start)
                            ) {
                                Text(
                                    if (setup) "已有账号？返回登录" else "首次设置账号",
                                    color = glass.fogBlue
                                )
                            }
                        }
                    }

                    // 后端服务地址配置与连通性测试卡片（出现连接错误时自动展开）
                    GlassCard(strong = false, cornerRadius = 20.dp, contentPadding = PaddingValues(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("服务器连接设置", style = MaterialTheme.typography.titleMedium, color = glass.carbonInk)
                                Text(
                                    Api.store.serverUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = glass.mutedInk
                                )
                            }
                            TextButton(onClick = { expandServerConfig = !expandServerConfig }) {
                                Text(if (expandServerConfig) "收起" else "修改地址", color = glass.fogBlue)
                            }
                        }

                        AnimatedVisibility(
                            visible = expandServerConfig || vm.error != null,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = vm.serverUrlInput,
                                    onValueChange = vm::updateServerUrlInput,
                                    label = { Text("后端服务地址") },
                                    placeholder = { Text("例如 http://192.168.1.10:8000 或 https://...") },
                                    singleLine = true,
                                    enabled = !vm.busy,
                                    shape = fieldShape,
                                    colors = fieldColors,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                    modifier = Modifier.fillMaxWidth().testTag("serverUrlInput")
                                )
                                vm.serverStatusMessage?.let { status ->
                                    Text(status, style = MaterialTheme.typography.bodySmall, color = glass.fogBlue)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    GlassSecondaryButton(
                                        onClick = { vm.applyAndTestServerUrl() },
                                        enabled = !vm.busy && vm.serverUrlInput.isNotBlank(),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("保存并测试连接")
                                    }
                                    if (BuildConfig.DEBUG && BuildConfig.API_TOKEN.isNotBlank()) {
                                        GlassSecondaryButton(
                                            onClick = { vm.connectWithBundledDevKey() },
                                            enabled = !vm.busy,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("调试密钥直连")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 56.dp, vertical = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 48.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "从零散碎片，\n归入清晰秩序。",
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 40.sp,
                            lineHeight = 50.sp,
                            color = glass.carbonInk
                        )
                        Text(
                            text = "把聊天、通知与截图里的生活小事交给拾序整理，确认每一条依据，再顺路排进今天的时间线。",
                            style = MaterialTheme.typography.bodyLarge,
                            color = glass.mutedInk,
                            modifier = Modifier.widthIn(max = 420.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassBadge("本地中文 OCR + AI", tone = "accent")
                            GlassBadge("原文证据锚定", tone = "neutral")
                            GlassBadge("顺路排程", tone = "success")
                        }
                        Spacer(Modifier.height(6.dp))
                        // `#1-088` 无缝循环跑马灯条带
                        SakugaYouthMarquee(
                            items = listOf(
                                "LIFE PILOT · 拾序",
                                "专治“等会儿就做”和“我刚才要干嘛来着”",
                                "随口吐槽一句，待办自动排队站好",
                                "拍张课表照片，一学期日程原地起飞",
                                "计划赶不上变化？一键重排稳住局面"
                            ),
                            modifier = Modifier.widthIn(max = 460.dp)
                        )
                    }
                    authFormCard(Modifier.widthIn(min = 380.dp, max = 452.dp).padding(top = 36.dp))
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 18.dp, end = 18.dp, top = 74.dp, bottom = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    authFormCard(Modifier.fillMaxWidth().widthIn(max = 452.dp))
                }
            }
        }
        // `#1-271` 登录页顶部疾冲提示浮层，即时展示操作提示或错误信息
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
}

@Composable
fun ProfileScreen(vm: PilotViewModel) {
    val glass = LocalGlassPalette.current
    val activeProfile = vm.profileDraft ?: vm.profile ?: return
    val displayName = activeProfile.optString("display_name", "")
    val username = vm.profile?.optString("username", "").orEmpty()
    val email = activeProfile.optString("email", "")
    val bio = activeProfile.optString("bio", "")
    val isDevKeySession = username == "dev-key" && Api.store.getSessionToken() == null

    var currentPassword by rememberSaveable { mutableStateOf("") }
    var newPassword by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }

    val fieldShape = RoundedCornerShape(14.dp)
    val fieldColors = glassTextFieldColors()

    val accountSummaryCard: @Composable (Modifier) -> Unit = { mod ->
        GlassCard(modifier = mod, cornerRadius = 20.dp, contentPadding = PaddingValues(22.dp)) {
            Surface(
                shape = CircleShape,
                color = if (glass.isDark) Color(0xFF4F6F91) else glass.fogBlue,
                modifier = Modifier.size(62.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = displayName.firstOrNull()?.uppercase() ?: "拾",
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color(0xFFF7F9FB),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Text(displayName.ifBlank { "拾序用户" }, style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
            Text("@$username", style = MaterialTheme.typography.bodyMedium, color = glass.mutedInk)
            Text(Api.store.serverUrl, style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
            HorizontalDivider(color = glass.hairline)
            GlassSecondaryButton(
                onClick = { vm.logout() },
                enabled = !vm.busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("退出登录")
            }
        }
    }

    val settingsColumn: @Composable (Modifier) -> Unit = { mod ->
        Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (!isDevKeySession) {
                GlassCard(cornerRadius = 20.dp) {
                    Text("个人资料", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { vm.editProfileDraft(it, email, bio) },
                        label = { Text("昵称") },
                        singleLine = true,
                        enabled = !vm.busy,
                        shape = fieldShape,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = { vm.editProfileDraft(displayName, it, bio) },
                        label = { Text("邮箱（选填）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        enabled = !vm.busy,
                        shape = fieldShape,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = bio,
                        onValueChange = { vm.editProfileDraft(displayName, email, it) },
                        label = { Text("简介（选填）") },
                        minLines = 2,
                        maxLines = 4,
                        enabled = !vm.busy,
                        shape = fieldShape,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    GlassPrimaryButton(
                        onClick = { vm.saveProfile() },
                        enabled = !vm.busy && displayName.trim().isNotEmpty(),
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("保存个人资料")
                    }
                }
            }

            GlassCard(cornerRadius = 20.dp) {
                Text("工作台外观", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("深色模式", style = MaterialTheme.typography.bodyLarge, color = glass.carbonInk)
                        Text("一键切换浅色或深色主题", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk)
                    }
                    SakugaSmearToggle(
                        checked = vm.preferences.darkTheme,
                        onCheckedChange = { dark -> vm.updateWorkspacePreferences { it.copy(darkTheme = dark) } },
                        enabled = !vm.busy
                    )
                }
                HorizontalDivider(color = glass.hairline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("在周日历显示安排的任务", modifier = Modifier.weight(1f), color = glass.carbonInk)
                    SakugaSmearToggle(
                        checked = vm.preferences.showTasks,
                        onCheckedChange = { checked -> vm.updateWorkspacePreferences { it.copy(showTasks = checked) } }
                    )
                }
                HorizontalDivider(color = glass.hairline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "在周日历显示已完成的安排",
                        modifier = Modifier.weight(1f),
                        color = if (vm.preferences.showTasks) glass.carbonInk else glass.mutedInk
                    )
                    SakugaSmearToggle(
                        checked = vm.preferences.showCompleted,
                        enabled = vm.preferences.showTasks,
                        onCheckedChange = { checked -> vm.updateWorkspacePreferences { it.copy(showCompleted = checked) } }
                    )
                }
            }

            if (!isDevKeySession) {
                GlassCard(cornerRadius = 20.dp) {
                    Text("账号安全", style = MaterialTheme.typography.titleLarge, color = glass.carbonInk)
                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = { currentPassword = it },
                        label = { Text("当前密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        enabled = !vm.busy,
                        shape = fieldShape,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPassword,
                        onValueChange = { newPassword = it },
                        label = { Text("新密码（至少 12 位）") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        enabled = !vm.busy,
                        shape = fieldShape,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("确认新密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        enabled = !vm.busy,
                        shape = fieldShape,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("修改后其他已登录会话需重新登录", style = MaterialTheme.typography.bodySmall, color = glass.mutedInk, modifier = Modifier.weight(1f))
                        GlassPrimaryButton(
                            onClick = {
                                vm.changePassword(currentPassword, newPassword, confirmPassword) {
                                    currentPassword = ""
                                    newPassword = ""
                                    confirmPassword = ""
                                }
                            },
                            enabled = !vm.busy && currentPassword.isNotEmpty() && newPassword.length >= 12 && confirmPassword.isNotEmpty()
                        ) {
                            Text("修改密码")
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 780.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("profileList"),
            contentPadding = PaddingValues(horizontal = if (isWide) 28.dp else 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                GlassCard(cornerRadius = 18.dp, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp)) {
                    Text("个人中心", style = MaterialTheme.typography.headlineMedium, color = glass.carbonInk)
                    Text("管理个人资料、液态玻璃外观偏好与登录密码。", style = MaterialTheme.typography.bodyMedium, color = glass.mutedInk)
                }
            }
            if (isWide) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        accountSummaryCard(Modifier.width(256.dp))
                        settingsColumn(Modifier.weight(1f))
                    }
                }
            } else {
                item { accountSummaryCard(Modifier.fillMaxWidth()) }
                item { settingsColumn(Modifier.fillMaxWidth()) }
            }
        }
    }
}
