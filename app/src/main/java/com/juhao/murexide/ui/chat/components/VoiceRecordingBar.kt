package com.juhao.murexide.ui.chat.components

import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun VoiceRecordingBar(
    seconds: Int,
    onCancel: () -> Unit,
    onSend: () -> Unit,
    onPickVoiceFile: () -> Unit = {},
    onSwitchToLiveDictation: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "voice_recording_dot")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.2f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "voice_recording_dot_alpha"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
            .testTag("voice_recording_bar"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .graphicsLayer { this.alpha = dotAlpha }
                .background(MaterialTheme.colorScheme.error, CircleShape)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "正在录音",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = formatVoiceDuration(seconds),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onSwitchToLiveDictation != null) {
                Surface(
                    onClick = onSwitchToLiveDictation,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voice_recording_switch_to_stt")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "转文字",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1
                        )
                    }
                }
            }
            IconButton(
                onClick = onPickVoiceFile,
                modifier = Modifier.testTag("voice_recording_pick_file_button")
            ) {
                Icon(
                    AppIcons.AudioFile,
                    contentDescription = "选择音频文件",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("voice_recording_cancel_button")
            ) {
                Icon(
                    AppIcons.Close,
                    contentDescription = "取消录音",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledIconButton(
                onClick = onSend,
                enabled = seconds > 0,
                modifier = Modifier.testTag("voice_recording_send_button")
            ) {
                Icon(
                    AppIcons.Send,
                    contentDescription = "发送语音",
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun LiveVoiceDictationBar(
    canSwitchToVoiceRecord: Boolean = true,
    onSwitchToVoiceRecord: () -> Unit = {},
    onCancel: () -> Unit,
    onInsertText: (String) -> Unit,
    onSendText: (String) -> Unit,
    onFallbackSystemRecognizer: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var committedText by remember { mutableStateOf("") }
    var partialText by remember { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }
    var isPausedByUser by remember { mutableStateOf(false) }
    var isUnavailable by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("正在启动实时语音识别…") }
    var isErrorStatus by remember { mutableStateOf(false) }
    var rmsDb by remember { mutableFloatStateOf(0f) }
    var restartSignal by remember { mutableIntStateOf(0) }

    val recognizerHolder = remember { mutableStateOf<SpeechRecognizer?>(null) }

    val isOnDeviceAvailable = remember(context) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
    }
    val isDirectAvailable = remember(context, isOnDeviceAvailable) {
        isOnDeviceAvailable ||
            runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    }

    fun appendRecognizedChunk(chunk: String) {
        val clean = chunk.trim()
        if (clean.isEmpty()) return
        committedText = if (committedText.isBlank()) {
            clean
        } else {
            val prev = committedText.trimEnd()
            val needsSpace = prev.lastOrNull()?.let { it.isLetterOrDigit() && it.code < 128 } == true &&
                clean.firstOrNull()?.let { it.isLetterOrDigit() && it.code < 128 } == true
            if (needsSpace) "$prev $clean" else "$prev$clean"
        }
    }

    fun startListeningNow() {
        val recognizer = recognizerHolder.value
        if (recognizer == null || !isDirectAvailable) {
            isUnavailable = true
            isListening = false
            isErrorStatus = false
            statusText = "设备暂不支持内置实时转写，可使用系统识别"
            return
        }
        runCatching {
            partialText = ""
            isErrorStatus = false
            isPausedByUser = false
            statusText = "请说话，正在实时转文字…"
            recognizer.cancel()
            recognizer.startListening(buildOfficialRecognizeSpeechIntent())
            isListening = true
        }.onFailure {
            isListening = false
            isUnavailable = true
            isErrorStatus = true
            statusText = "实时识别启动失败，可改用系统识别"
        }
    }

    fun pauseListeningNow() {
        isPausedByUser = true
        isListening = false
        rmsDb = 0f
        if (partialText.isNotBlank()) {
            appendRecognizedChunk(partialText)
            partialText = ""
        }
        runCatching { recognizerHolder.value?.stopListening() }
        statusText = "已暂停聆听，点击麦克风继续说话"
        isErrorStatus = false
    }

    fun stopAndRelease() {
        isPausedByUser = true
        isListening = false
        rmsDb = 0f
        runCatching { recognizerHolder.value?.cancel() }
    }

    val currentStartListening by rememberUpdatedState(::startListeningNow)

    LaunchedEffect(restartSignal) {
        if (restartSignal == 0) return@LaunchedEffect
        delay(260L)
        if (!isPausedByUser && !isUnavailable) {
            currentStartListening()
        }
    }

    DisposableEffect(isDirectAvailable, isOnDeviceAvailable) {
        if (!isDirectAvailable) {
            isUnavailable = true
            statusText = "设备暂不支持内置实时转写，可使用系统识别"
            onDispose { }
        } else {
            val recognizer = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && isOnDeviceAvailable) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
            }.getOrNull()

            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    isErrorStatus = false
                    statusText = "请开始说话…"
                }

                override fun onBeginningOfSpeech() {
                    isListening = true
                    isErrorStatus = false
                    statusText = "正在实时识别…"
                }

                override fun onRmsChanged(rmsdB: Float) {
                    rmsDb = rmsdB.coerceIn(0f, 12f)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    rmsDb = 0f
                    if (!isPausedByUser) {
                        statusText = "正在整理文字…"
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val live = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                        .firstOrNull { it.isNotBlank() }
                        .orEmpty()
                        .trim()
                    if (live.isNotEmpty()) {
                        partialText = live
                        statusText = "正在实时识别…"
                        isErrorStatus = false
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    rmsDb = 0f
                    val best = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                        .firstOrNull { it.isNotBlank() }
                        .orEmpty()
                        .trim()
                    if (best.isNotEmpty()) {
                        appendRecognizedChunk(best)
                    } else if (partialText.isNotBlank()) {
                        appendRecognizedChunk(partialText)
                    }
                    partialText = ""
                    if (!isPausedByUser) {
                        statusText = "继续说话可自动追加…"
                        restartSignal += 1
                    } else {
                        statusText = "已暂停聆听"
                    }
                }

                override fun onError(error: Int) {
                    isListening = false
                    rmsDb = 0f
                    if (partialText.isNotBlank()) {
                        appendRecognizedChunk(partialText)
                        partialText = ""
                    }
                    if (isPausedByUser) return
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            statusText = "等待语音输入…"
                            isErrorStatus = false
                            restartSignal += 1
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            isErrorStatus = true
                            statusText = "网络异常，点击麦克风重试"
                            isPausedByUser = true
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                            statusText = "识别服务繁忙，正在重试…"
                            isErrorStatus = false
                            restartSignal += 1
                        }
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            isErrorStatus = true
                            statusText = "未授予麦克风权限"
                            isPausedByUser = true
                        }
                        else -> {
                            isUnavailable = true
                            isErrorStatus = false
                            statusText = "内置识别暂不可用，可切换系统识别"
                        }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            recognizerHolder.value = recognizer
            if (recognizer != null) {
                currentStartListening()
            } else {
                isUnavailable = true
                statusText = "设备暂不支持内置实时转写，可使用系统识别"
            }

            onDispose {
                runCatching {
                    recognizer?.cancel()
                    recognizer?.destroy()
                }
                recognizerHolder.value = null
            }
        }
    }

    val combinedText = remember(committedText, partialText) {
        buildString {
            val base = committedText.trim()
            val live = partialText.trim()
            if (base.isNotEmpty()) append(base)
            if (live.isNotEmpty()) {
                if (isNotEmpty()) {
                    val needsSpace = base.lastOrNull()?.let { it.isLetterOrDigit() && it.code < 128 } == true &&
                        live.firstOrNull()?.let { it.isLetterOrDigit() && it.code < 128 } == true
                    if (needsSpace) append(' ')
                }
                append(live)
            }
        }
    }
    val hasRecognizedText = combinedText.isNotBlank()
    val scrollState = rememberScrollState()

    LaunchedEffect(combinedText) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("live_voice_dictation_bar"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Real-time transcription preview surface
        AnimatedVisibility(
            visible = hasRecognizedText || isUnavailable,
            enter = fadeIn(tween(150)) + expandVertically(tween(180)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(150))
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    width = 0.75.dp,
                    color = if (isListening) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (hasRecognizedText) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp, max = 104.dp)
                            .verticalScroll(scrollState)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = buildAnnotatedString {
                                if (committedText.isNotBlank()) {
                                    append(committedText.trim())
                                }
                                if (partialText.isNotBlank()) {
                                    if (committedText.isNotBlank()) append(" ")
                                    withStyle(
                                        SpanStyle(
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                        )
                                    ) {
                                        append(partialText.trim())
                                    }
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else if (isUnavailable) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(
                            onClick = {
                                stopAndRelease()
                                onFallbackSystemRecognizer()
                            },
                            modifier = Modifier.testTag("live_dictation_system_fallback_button")
                        ) {
                            Text("系统识别")
                        }
                    }
                }
            }
        }

        // Control row with live waveform + actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniLiveWaveform(
                active = isListening,
                rmsDb = rmsDb,
                modifier = Modifier.padding(start = 6.dp, end = 8.dp)
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "实时语音转文字",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isErrorStatus) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (canSwitchToVoiceRecord) {
                IconButton(
                    onClick = {
                        stopAndRelease()
                        onSwitchToVoiceRecord()
                    },
                    modifier = Modifier.testTag("live_dictation_switch_to_voice")
                ) {
                    Icon(
                        imageVector = AppIcons.Mic,
                        contentDescription = "切换为录制语音消息",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!isUnavailable) {
                IconButton(
                    onClick = {
                        if (isListening) pauseListeningNow() else startListeningNow()
                    },
                    modifier = Modifier.testTag("live_dictation_toggle_listen")
                ) {
                    AnimatedContent(
                        targetState = isListening,
                        transitionSpec = { fadeIn(tween(120)) togetherWith fadeOut(tween(120)) },
                        label = "live_dictation_listen_icon"
                    ) { active ->
                        Icon(
                            imageVector = if (active) AppIcons.Pause else AppIcons.GraphicEq,
                            contentDescription = if (active) "暂停识别" else "继续说话",
                            modifier = Modifier.size(20.dp),
                            tint = if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            IconButton(
                onClick = {
                    stopAndRelease()
                    onCancel()
                },
                modifier = Modifier.testTag("live_dictation_cancel_button")
            ) {
                Icon(
                    imageVector = AppIcons.Close,
                    contentDescription = "取消语音转文字",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(
                onClick = {
                    val result = combinedText.trim()
                    if (result.isNotEmpty()) {
                        stopAndRelease()
                        onInsertText(result)
                    }
                },
                enabled = hasRecognizedText,
                modifier = Modifier.testTag("live_dictation_insert_button")
            ) {
                Icon(
                    imageVector = AppIcons.Edit,
                    contentDescription = "填入输入框编辑",
                    modifier = Modifier.size(20.dp),
                    tint = if (hasRecognizedText) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                    }
                )
            }

            FilledIconButton(
                onClick = {
                    val result = combinedText.trim()
                    if (result.isNotEmpty()) {
                        stopAndRelease()
                        onSendText(result)
                    }
                },
                enabled = hasRecognizedText,
                modifier = Modifier.testTag("live_dictation_send_button")
            ) {
                Icon(
                    imageVector = AppIcons.Send,
                    contentDescription = "发送识别文字",
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniLiveWaveform(
    active: Boolean,
    rmsDb: Float,
    modifier: Modifier = Modifier
) {
    val factors = remember { listOf(0.55f, 1.0f, 0.72f, 0.9f) }
    val normalized = (rmsDb / 10f).coerceIn(0.18f, 1f)
    Row(
        modifier = modifier.height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        factors.forEachIndexed { idx, factor ->
            val infinite = rememberInfiniteTransition(label = "mini_wave_$idx")
            val idleWave by infinite.animateFloat(
                initialValue = 0.28f,
                targetValue = 0.72f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 380 + idx * 70, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "mini_wave_idle_$idx"
            )
            val target = if (!active) 0.22f else maxOf(normalized * factor, idleWave * 0.7f).coerceIn(0.22f, 1f)
            val animated by animateFloatAsState(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "mini_wave_h_$idx"
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((20.dp * animated).coerceAtLeast(4.dp))
                    .clip(CircleShape)
                    .background(
                        if (active) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        }
                    )
            )
        }
    }
}

private fun formatVoiceDuration(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
}