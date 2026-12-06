package cn.shixu.lifepilot

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RuntimeShader
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Native Android 13+ AGSL GPU shader for the iOS 26 Siri-inspired Liquid Glass Voice Orb.
 * Swirls pearlescent fog-blue, glacial cyan, and silver-white liquid caustics reactive to live voice amplitude.
 */
private const val IOS_VOICE_ORB_AGSL = """
uniform float2 resolution;
uniform float time;
uniform float amp;
uniform float listening;
uniform float darkMode;

half4 main(float2 fragCoord) {
    float2 uv = (fragCoord / max(resolution, float2(1.0, 1.0))) * 2.0 - 1.0;
    float r = length(uv);
    float angle = atan(uv.y, uv.x);

    float speed = 0.8 + listening * 1.4 + amp * 2.2;
    float t = time * speed;

    // Swirl domain warp inside the glass orb
    float swirl = sin(angle * 3.0 + t * 1.3 - r * 3.6) * 0.35
                + cos(angle * 2.0 - t * 1.1 + r * 2.8) * 0.30
                + sin(uv.x * 3.2 + uv.y * 2.7 + t) * 0.25;
    float wave = clamp(0.5 + 0.5 * swirl, 0.0, 1.0);

    // Core liquid glass colors: glacial pearl -> fog-blue -> luminous aqua -> deep slate-sapphire
    float3 cPearl = float3(0.96, 0.985, 1.0);
    float3 cIce   = float3(0.68, 0.85, 0.98);
    float3 cFog   = float3(0.28, 0.44, 0.62);
    float3 cAqua  = float3(0.42, 0.72, 0.92);
    float3 cDeep  = float3(0.14, 0.25, 0.40);

    float3 col = mix(cFog, cIce, smoothstep(0.15, 0.85, wave));
    col = mix(col, cAqua, clamp(listening * (0.35 + amp * 0.45) * sin(angle * 2.0 + t) * 0.5 + 0.25 * listening, 0.0, 0.75));
    col = mix(col, cDeep, clamp(r * r * (0.45 + darkMode * 0.25), 0.0, 0.72));

    // Upper-left convex lens specular reflection
    float2 specPos = uv - float2(-0.34, -0.36);
    float spec = exp(-dot(specPos, specPos) * 7.5);
    col = mix(col, cPearl, clamp(spec * 0.88, 0.0, 0.92));

    // Rim fresnel chromatic crystal glow
    float rim = pow(clamp(r, 0.0, 1.0), 3.2);
    col = mix(col, cPearl, clamp(rim * (0.55 + amp * 0.35), 0.0, 0.85));

    // Soft circular alpha mask
    float alpha = 1.0 - smoothstep(0.94, 1.0, r);
    return half4(col * alpha, alpha);
}
"""

@Composable
fun VoiceStudioDialog(vm: PilotViewModel) {
    if (!vm.showVoiceStudio) return
    val context = LocalContext.current
    val glass = LocalGlassPalette.current

    var mode by remember(vm.voiceStudioMode) { mutableStateOf(vm.voiceStudioMode) } // "inbox" | "disruption"
    var transcript by remember(vm.showVoiceStudio) { mutableStateOf(vm.voiceStudioInitialText) }
    var partialText by remember { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("轻触流光声球，开始随口说…") }
    var errorHint by remember { mutableStateOf<String?>(null) }
    var rawAmp by remember { mutableFloatStateOf(0f) }
    var listeningSeconds by remember { mutableIntStateOf(0) }

    val smoothAmp by animateFloatAsState(
        targetValue = if (isListening) rawAmp.coerceIn(0.08f, 1f) else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 220f),
        label = "voiceAmp"
    )

    // Recording duration ticker
    LaunchedEffect(isListening) {
        if (isListening) {
            listeningSeconds = 0
            while (isListening) {
                delay(1000L)
                listeningSeconds += 1
            }
        } else {
            rawAmp = 0f
        }
    }

    // Fallback system recognizer launcher if device lacks headless service
    val fallbackSystemVoice = rememberVoiceInputLauncher(
        prompt = if (mode == "disruption") "说出突发变动…" else "随口说出今天要办的事…",
        onTextResult = { spoken ->
            errorHint = null
            transcript = if (transcript.isBlank()) spoken else "${transcript.trimEnd('，', '。', ' ')}，$spoken"
            statusText = "已通过系统听写录入，可核对或直接整理"
        },
        onUnavailable = { errorHint = it }
    )

    val recognizerHolder = remember { mutableStateOf<SpeechRecognizer?>(null) }

    fun stopHeadlessListening() {
        runCatching { recognizerHolder.value?.stopListening() }
        isListening = false
    }

    fun startHeadlessListening() {
        errorHint = null
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            statusText = "未检测到后台直连语音服务，可点下方「系统听写」或直接编辑"
            errorHint = "当前系统不支持应用内免弹窗识别，已为你保留系统听写入口。"
            return
        }
        runCatching {
            recognizerHolder.value?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizerHolder.value = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    partialText = ""
                    statusText = "正在聆听中文语音… 说完自动识别"
                }

                override fun onBeginningOfSpeech() {
                    isListening = true
                    statusText = "已捕捉到声音，正在实时转写…"
                }

                override fun onRmsChanged(rmsdB: Float) {
                    // Android rmsdB typically ranges ~ -2..10 dB
                    val normalized = ((rmsdB + 2f) / 11f).coerceIn(0.06f, 1f)
                    rawAmp = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    statusText = "正在收尾整理语音内容…"
                    rawAmp = 0.15f
                }

                override fun onError(error: Int) {
                    isListening = false
                    partialText = ""
                    rawAmp = 0f
                    statusText = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "没听清刚才那句，轻触流光球再试一次"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "等待超时，轻触流光球重新开始"
                        SpeechRecognizer.ERROR_AUDIO -> "麦克风采集异常，请检查录音权限"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音识别网络繁忙，可重试或点「系统听写」"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "请先授予麦克风权限以开启语音拾取"
                        else -> "语音识别已暂停（错误码 $error），可重试或手动微调"
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    rawAmp = 0f
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    partialText = ""
                    if (spoken.isNotEmpty()) {
                        transcript = if (transcript.isBlank()) spoken else "${transcript.trimEnd('，', '。', ' ')}，$spoken"
                        statusText = "转写完成，可继续补充或一键交给 AI 处理"
                    } else {
                        statusText = "未识别到有效文字，轻触流光球再说一遍"
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val part = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (part.isNotEmpty()) {
                        partialText = part
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            sr.startListening(intent)
            isListening = true
            statusText = "正在启动麦克风…"
        }.onFailure {
            isListening = false
            errorHint = "应用内语音引擎启动受限，可点击「系统听写」继续。"
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startHeadlessListening()
        } else {
            errorHint = "未授予麦克风权限，你仍可直接输入或使用下方快捷示例。"
        }
    }

    fun requestAndToggleListening() {
        if (isListening) {
            stopHeadlessListening()
            return
        }
        val hasPerm = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            startHeadlessListening()
        } else {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Cleanly release SpeechRecognizer when overlay closes
    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                recognizerHolder.value?.cancel()
                recognizerHolder.value?.destroy()
                recognizerHolder.value = null
            }
        }
    }

    val displayTranscript = remember(transcript, partialText) {
        when {
            partialText.isBlank() -> transcript
            transcript.isBlank() -> partialText
            else -> "${transcript.trimEnd('，', '。', ' ')}，$partialText"
        }
    }

    Dialog(
        onDismissRequest = {
            stopHeadlessListening()
            vm.closeVoiceStudio()
        },
        properties = DialogProperties(
            dismissOnBackPress = !vm.busy,
            dismissOnClickOutside = !vm.busy,
            usePlatformDefaultWidth = false
        )
    ) {
        GlassCard(
            strong = true,
            cornerRadius = 32.dp,
            contentPadding = PaddingValues(26.dp),
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth(0.90f)
                .heightIn(max = 720.dp)
                .testTag("voiceStudioDialog")
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header: Live status pill + Close button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VoiceLiveDot(active = isListening)
                        Text(
                            text = if (isListening) "聆听中 · ${String.format("%02d:%02d", listeningSeconds / 60, listeningSeconds % 60)}" else "拾序语音助手",
                            style = MaterialTheme.typography.titleMedium,
                            color = glass.carbonInk
                        )
                    }
                    TextButton(
                        onClick = {
                            stopHeadlessListening()
                            vm.closeVoiceStudio()
                        },
                        enabled = !vm.busy
                    ) { Text("关闭", color = glass.mutedInk) }
                }

                // Mode selector: Extract Tasks vs Disruption Rescue
                GlassSegmentedSwitch(
                    options = listOf("inbox" to "随口记待办", "disruption" to "突发一句话调整"),
                    selectedKey = mode,
                    onSelect = { mode = it },
                    enabled = !vm.busy,
                    modifier = Modifier.fillMaxWidth()
                )

                // Centerpiece iOS 26 Liquid Glass Fluid Voice Orb
                LiquidVoiceOrb(
                    isListening = isListening,
                    amplitude = smoothAmp,
                    onClick = { requestAndToggleListening() }
                )

                // Live 16-bar symmetric Liquid Glass Sound Spectrum
                LiquidVoiceWaveformBars(
                    isListening = isListening,
                    amplitude = smoothAmp
                )

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isListening) glass.fogBlue else glass.mutedInk
                )

                // Live streaming & editable Liquid Glass transcript box
                OutlinedTextField(
                    value = displayTranscript,
                    onValueChange = {
                        partialText = ""
                        transcript = it
                    },
                    label = { Text(if (mode == "disruption") "突发变动转写" else "语音内容转写") },
                    placeholder = {
                        Text(
                            if (mode == "disruption") "例如：下午三点临时多了个组会开一小时，顺便把取快递挪到明天…"
                            else "例如：下课先去菜鸟驿站拿快递，顺路去图书馆还两本书，今晚八点前交实验报告…"
                        )
                    },
                    minLines = 3,
                    maxLines = 5,
                    enabled = !vm.busy,
                    shape = RoundedCornerShape(18.dp),
                    colors = glassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("voiceTranscriptInput")
                )

                errorHint?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = glass.warningText)
                }

                // Quick spoken examples strip (1-tap fill for quiet-room demoing)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val examples = if (mode == "disruption") {
                        listOf(
                            "今天下午三点临时多了个组会开一小时",
                            "把取快递挪到明天，今晚九点后别排事"
                        )
                    } else {
                        listOf(
                            "明天下午五点前去图书馆还书，顺路去菜鸟驿站取快递",
                            "周五晚上八点前提交软件创新大赛答辩PPT，预计需要90分钟"
                        )
                    }
                    examples.forEach { sample ->
                        Surface(
                            color = glass.inputFill.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, glass.rimTop.copy(alpha = 0.7f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = !vm.busy) {
                                    stopHeadlessListening()
                                    transcript = sample
                                    partialText = ""
                                    statusText = "已填入示例语料，可直接体验 AI 解析"
                                }
                        ) {
                            Text(
                                text = "“${sample.take(18)}…”",
                                style = MaterialTheme.typography.labelSmall,
                                color = glass.mutedInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                // Footer controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (displayTranscript.isNotBlank()) {
                        GlassSecondaryButton(
                            onClick = {
                                transcript = ""
                                partialText = ""
                                statusText = "已清空，轻触流光声球重新开口"
                            },
                            enabled = !vm.busy
                        ) { Text("清空") }
                    } else {
                        GlassSecondaryButton(
                            onClick = {
                                stopHeadlessListening()
                                fallbackSystemVoice()
                            },
                            enabled = !vm.busy
                        ) { Text("系统听写") }
                    }

                    GlassPrimaryButton(
                        onClick = {
                            stopHeadlessListening()
                            val finalText = displayTranscript.trim()
                            if (finalText.isNotEmpty()) {
                                vm.submitVoiceStudioResult(finalText, mode)
                            }
                        },
                        enabled = !vm.busy && displayTranscript.isNotBlank(),
                        modifier = Modifier.weight(1f).testTag("voiceSubmitButton")
                    ) {
                        Text(if (mode == "disruption") "解析突发变动 →" else "AI 提取候选任务 →")
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceLiveDot(active: Boolean) {
    val glass = LocalGlassPalette.current
    val infinite = rememberInfiniteTransition(label = "voiceDot")
    val pulse by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "vDotAlpha"
    )
    val dotColor by animateColorAsState(
        targetValue = if (active) Color(0xFF34C759) else glass.fogBlue,
        animationSpec = tween(260),
        label = "vDotColor"
    )
    Box(
        modifier = Modifier
            .size(9.dp)
            .graphicsLayer { alpha = if (active) pulse else 0.7f }
            .clip(CircleShape)
            .background(dotColor)
    )
}

/**
 * Interactive 168dp iOS 26 Liquid Glass Fluid Voice Orb with 3 expanding acoustic ripples + AGSL swirl.
 */
@Composable
private fun LiquidVoiceOrb(
    isListening: Boolean,
    amplitude: Float,
    onClick: () -> Unit
) {
    val glass = LocalGlassPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.48f, stiffness = Spring.StiffnessMedium),
        label = "orbPress"
    )
    val listenScale by animateFloatAsState(
        targetValue = if (isListening) (1.03f + amplitude * 0.11f) else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 240f),
        label = "orbAmpScale"
    )

    var elapsed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                elapsed = ((now - start) / 1_000_000_000.0).toFloat()
            }
        }
    }

    val orbShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { RuntimeShader(IOS_VOICE_ORB_AGSL) }.getOrNull()
        } else null
    }
    val listeningFrac by animateFloatAsState(
        targetValue = if (isListening) 1f else 0f,
        animationSpec = tween(360),
        label = "orbListenFrac"
    )

    Box(
        modifier = Modifier.size(188.dp),
        contentAlignment = Alignment.Center
    ) {
        // 3 expanding optical acoustic ripple rings around the glass orb
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.34f
            for (i in 0..2) {
                val phase = ((elapsed * (0.42f + listeningFrac * 0.55f) + i * 0.333f) % 1f)
                val radius = baseR + phase * (size.minDimension * 0.16f + amplitude * 18.dp.toPx())
                val ringAlpha = (1f - phase) * (0.18f + listeningFrac * 0.34f + amplitude * 0.25f)
                drawCircle(
                    color = if (glass.isDark) Color(0xFF9AC5F0).copy(alpha = ringAlpha)
                    else glass.fogBlue.copy(alpha = ringAlpha),
                    radius = radius,
                    center = center,
                    style = Stroke(width = (1.6f + (1f - phase) * 1.4f).dp.toPx())
                )
            }
        }

        // Core floating crystal voice sphere
        Box(
            modifier = Modifier
                .size(116.dp)
                .graphicsLayer {
                    val s = pressScale * listenScale
                    scaleX = s
                    scaleY = s
                }
                .shadow(
                    elevation = if (isListening) 20.dp else 12.dp,
                    shape = CircleShape,
                    ambientColor = glass.fogBlue,
                    spotColor = glass.fogBlue
                )
                .clip(CircleShape)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (orbShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val brush = remember(orbShader) { ShaderBrush(orbShader) }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    orbShader.setFloatUniform("resolution", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                    orbShader.setFloatUniform("time", elapsed)
                    orbShader.setFloatUniform("amp", amplitude)
                    orbShader.setFloatUniform("listening", listeningFrac)
                    orbShader.setFloatUniform("darkMode", if (glass.isDark) 1f else 0f)
                    drawCircle(brush = brush)
                }
            } else {
                // Smooth Canvas crystal sphere fallback for Android 8–12
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFFFFFFFF), Color(0xFFB5D6F4), glass.fogBlue, Color(0xFF28415E)),
                            center = Offset(size.width * 0.34f, size.height * 0.30f),
                            radius = size.width * 0.85f
                        )
                    )
                }
            }

            // Crisp luminous glass rim around the sphere
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        BorderStroke(
                            1.5.dp,
                            Brush.linearGradient(listOf(Color(0xF5FFFFFF), Color(0x55B5D6F4), Color(0xAAFFFFFF)))
                        ),
                        CircleShape
                    )
            )

            // Center icon: Microphone when idle, clean soft stop square when listening
            if (isListening) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xF5FFFFFF))
                )
            } else {
                Icon(
                    imageVector = LifePilotIcons.Mic,
                    contentDescription = "点击开始语音录入",
                    tint = Color(0xF8FFFFFF),
                    modifier = Modifier.size(34.dp)
                )
            }
        }
    }
}

/**
 * 16-bar symmetric Liquid Glass acoustic spectrum strip reacting smoothly to real microphone RMS.
 */
@Composable
private fun LiquidVoiceWaveformBars(
    isListening: Boolean,
    amplitude: Float
) {
    val glass = LocalGlassPalette.current
    val infinite = rememberInfiniteTransition(label = "waveSpec")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "specPhase"
    )

    Canvas(
        modifier = Modifier
            .width(220.dp)
            .height(34.dp)
    ) {
        val bars = 17
        val barWidth = 4.5.dp.toPx()
        val gap = 7.dp.toPx()
        val totalW = bars * barWidth + (bars - 1) * gap
        val startX = (size.width - totalW) / 2f
        val midY = size.height / 2f
        val centerIdx = (bars - 1) / 2f

        for (i in 0 until bars) {
            val distFromCenter = abs(i - centerIdx) / centerIdx
            val envelope = (1f - distFromCenter * 0.68f).coerceAtLeast(0.22f)
            val ripple = 0.5f + 0.5f * sin(phase + i * 0.65f)
            val hFrac = if (isListening) {
                (0.22f + envelope * (0.30f + amplitude * 0.65f) * (0.45f + 0.55f * ripple)).coerceIn(0.20f, 1f)
            } else {
                (0.22f + envelope * 0.30f * (0.45f + 0.55f * cos(phase * 0.6f + i * 0.55f))).coerceIn(0.18f, 0.58f)
            }
            val barH = size.height * hFrac
            val x = startX + i * (barWidth + gap)
            val color = if (isListening) {
                glass.fogBlue.copy(alpha = 0.48f + envelope * 0.48f)
            } else {
                glass.fogBlue.copy(alpha = 0.24f + envelope * 0.24f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, midY - barH / 2f),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
