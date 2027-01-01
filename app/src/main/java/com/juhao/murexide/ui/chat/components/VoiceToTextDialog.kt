package com.juhao.murexide.ui.chat.components

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.juhao.murexide.ui.icons.AppIcons
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceToTextSheet(
    onInsertText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDeniedOnce by remember { mutableStateOf(false) }

    var isListening by remember { mutableStateOf(false) }
    var rmsDb by remember { mutableFloatStateOf(0f) }
    var statusMessage by remember { mutableStateOf("准备识别语音...") }
    var isErrorStatus by remember { mutableStateOf(false) }
    var recognizedText by remember { mutableStateOf("") }
    var partialText by remember { mutableStateOf("") }
    var directRecognizerFailed by remember { mutableStateOf(false) }

    val isDirectAvailable = remember(context) {
        runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    }

    val recognizerHolder = remember { mutableStateOf<SpeechRecognizer?>(null) }

    fun createRecognizerIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话，正在转为文字...")
        }
    }

    val systemRecognizerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isListening = false
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                .orEmpty()
            val best = matches.firstOrNull { it.isNotBlank() }.orEmpty().trim()
            if (best.isNotEmpty()) {
                recognizedText = if (recognizedText.isBlank()) {
                    best
                } else {
                    "$recognizedText$best"
                }
                statusMessage = "识别完成，可编辑或继续说话"
                isErrorStatus = false
            } else {
                statusMessage = "未识别到有效文字，请重试"
                isErrorStatus = true
            }
        } else {
            if (recognizedText.isBlank()) {
                statusMessage = "已取消系统语音识别，点击麦克风可重新开始"
                isErrorStatus = false
            }
        }
    }

    fun launchSystemFallback() {
        runCatching {
            isListening = true
            statusMessage = "正在调用系统语音识别..."
            isErrorStatus = false
            systemRecognizerLauncher.launch(createRecognizerIntent())
        }.onFailure {
            isListening = false
            statusMessage = "当前设备未安装可用的语音识别服务"
            isErrorStatus = true
        }
    }

    fun startListening() {
        if (!hasAudioPermission) return
        val recognizer = recognizerHolder.value
        if (recognizer != null && isDirectAvailable && !directRecognizerFailed) {
            runCatching {
                partialText = ""
                isErrorStatus = false
                statusMessage = "正在启动麦克风..."
                recognizer.cancel()
                recognizer.startListening(createRecognizerIntent())
                isListening = true
            }.onFailure {
                directRecognizerFailed = true
                launchSystemFallback()
            }
        } else {
            launchSystemFallback()
        }
    }

    fun stopListening() {
        val recognizer = recognizerHolder.value
        if (recognizer != null && isListening) {
            runCatching { recognizer.stopListening() }
        }
        isListening = false
        rmsDb = 0f
    }

    val currentStartListening by rememberUpdatedState(::startListening)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        permissionDeniedOnce = !granted
        if (!granted) {
            statusMessage = "需要麦克风权限才能将语音转为文字"
            isErrorStatus = true
        }
    }

    DisposableEffect(hasAudioPermission, isDirectAvailable) {
        if (hasAudioPermission && isDirectAvailable) {
            val recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(context)
            }.getOrNull()

            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    isErrorStatus = false
                    statusMessage = "请开始说话..."
                }

                override fun onBeginningOfSpeech() {
                    isListening = true
                    isErrorStatus = false
                    statusMessage = "正在聆听..."
                }

                override fun onRmsChanged(rmsdB: Float) {
                    rmsDb = rmsdB.coerceIn(0f, 12f)
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    isListening = false
                    rmsDb = 0f
                    statusMessage = "正在转换文字..."
                }

                override fun onError(error: Int) {
                    isListening = false
                    rmsDb = 0f
                    if (partialText.isNotBlank()) {
                        recognizedText = if (recognizedText.isBlank()) {
                            partialText.trim()
                        } else {
                            "$recognizedText${partialText.trim()}"
                        }
                        partialText = ""
                    }
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> {
                            statusMessage = "未听清内容，点击麦克风可继续说话"
                            isErrorStatus = false
                        }
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                            statusMessage = "未检测到语音输入，点击麦克风重新开始"
                            isErrorStatus = false
                        }
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                            statusMessage = "语音识别网络连接异常，请检查网络后重试"
                            isErrorStatus = true
                        }
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            hasAudioPermission = false
                            statusMessage = "麦克风权限未授权"
                            isErrorStatus = true
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                            statusMessage = "语音识别服务繁忙，请稍后点击重试"
                            isErrorStatus = true
                        }
                        else -> {
                            directRecognizerFailed = true
                            statusMessage = "应用内语音引擎不可用，点击麦克风调用系统语音识别"
                            isErrorStatus = false
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    rmsDb = 0f
                    val list = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                    val best = list.firstOrNull { it.isNotBlank() }.orEmpty().trim()
                    partialText = ""
                    if (best.isNotEmpty()) {
                        recognizedText = if (recognizedText.isBlank()) {
                            best
                        } else {
                            "$recognizedText$best"
                        }
                        statusMessage = "识别完成，可继续说话追加或直接插入"
                        isErrorStatus = false
                    } else {
                        statusMessage = "未识别到文字，点击麦克风重试"
                        isErrorStatus = false
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val list = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                    val live = list.firstOrNull { it.isNotBlank() }.orEmpty().trim()
                    if (live.isNotEmpty()) {
                        partialText = live
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            recognizerHolder.value = recognizer
            if (recognizer != null) {
                currentStartListening()
            } else {
                directRecognizerFailed = true
            }

            onDispose {
                runCatching {
                    recognizer?.cancel()
                    recognizer?.destroy()
                }
                recognizerHolder.value = null
            }
        } else {
            onDispose { }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasAudioPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (!isDirectAvailable) {
            launchSystemFallback()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            stopListening()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("voice_to_text_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = AppIcons.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "语音转文字",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        stopListening()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("voice_to_text_close_button")
                ) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = "关闭语音转文字"
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (!hasAudioPermission) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.MicOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = if (permissionDeniedOnce) {
                                "未授予麦克风权限，无法进行语音转文字。请点击下方按钮授权麦克风访问。"
                            } else {
                                "正在请求麦克风权限以开启语音转文字..."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        FilledTonalButton(
                            onClick = {
                                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("voice_to_text_request_permission_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.Mic,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("授权麦克风权限")
                        }
                    }
                }
            } else {
                // Status + animated voice waveform visualizer
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isErrorStatus) {
                        MaterialTheme.colorScheme.error
                    } else if (isListening) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                VoiceWaveformVisualizer(
                    isListening = isListening,
                    rmsDb = rmsDb
                )

                if (partialText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = partialText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = recognizedText,
                    onValueChange = { recognizedText = it },
                    placeholder = {
                        Text("识别结果会显示在这里，支持直接修改后再插入...")
                    },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_to_text_result_field")
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (recognizedText.isNotEmpty() || partialText.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                recognizedText = ""
                                partialText = ""
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("voice_to_text_clear_button")
                        ) {
                            Text("清空")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            if (isListening) {
                                stopListening()
                            } else {
                                startListening()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .weight(1f)
                            .testTag("voice_to_text_toggle_listen_button")
                    ) {
                        AnimatedContent(
                            targetState = isListening,
                            transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(140)) },
                            label = "voice_listen_toggle"
                        ) { active ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (active) AppIcons.Pause else AppIcons.Mic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        active -> "停止聆听"
                                        recognizedText.isBlank() -> "开始说话"
                                        else -> "继续说话"
                                    }
                                )
                            }
                        }
                    }

                    val combinedOutput = remember(recognizedText, partialText) {
                        buildString {
                            append(recognizedText.trim())
                            if (partialText.isNotBlank()) {
                                append(partialText.trim())
                            }
                        }
                    }

                    Button(
                        onClick = {
                            stopListening()
                            if (combinedOutput.isNotBlank()) {
                                onInsertText(combinedOutput)
                            }
                            onDismiss()
                        },
                        enabled = combinedOutput.isNotBlank(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .weight(1f)
                            .testTag("voice_to_text_insert_button")
                    ) {
                        Icon(
                            imageVector = AppIcons.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("插入文本")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun VoiceWaveformVisualizer(
    isListening: Boolean,
    rmsDb: Float
) {
    val infiniteTransition = rememberInfiniteTransition(label = "voice_wave_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.16f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 720, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mic_ring_pulse"
    )

    val barFactors = remember { listOf(0.45f, 0.72f, 0.95f, 0.65f, 1.0f, 0.7f, 0.9f, 0.68f, 0.42f) }
    val normalizedLevel = (rmsDb / 10f).coerceIn(0.12f, 1f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        barFactors.take(4).forEachIndexed { idx, factor ->
            WaveformBar(
                active = isListening,
                targetFraction = normalizedLevel * factor,
                delayIndex = idx
            )
            Spacer(modifier = Modifier.width(5.dp))
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            if (isListening) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                )
            }
            FilledTonalIconButton(
                onClick = {},
                enabled = false,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isListening) AppIcons.Mic else AppIcons.GraphicEq,
                    contentDescription = null,
                    tint = if (isListening) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        barFactors.drop(5).forEachIndexed { idx, factor ->
            Spacer(modifier = Modifier.width(5.dp))
            WaveformBar(
                active = isListening,
                targetFraction = normalizedLevel * factor,
                delayIndex = idx + 5
            )
        }
    }
}

@Composable
private fun WaveformBar(
    active: Boolean,
    targetFraction: Float,
    delayIndex: Int
) {
    val infinite = rememberInfiniteTransition(label = "bar_idle_$delayIndex")
    val idleWave by infinite.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.58f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 460 + delayIndex * 55, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "idle_wave_$delayIndex"
    )
    val effectiveFraction = if (!active) {
        0.18f
    } else {
        maxOf(targetFraction, idleWave * 0.65f).coerceIn(0.2f, 1f)
    }
    val animatedHeight by animateFloatAsState(
        targetValue = effectiveFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bar_height_$delayIndex"
    )

    Box(
        modifier = Modifier
            .width(4.dp)
            .height((36.dp * animatedHeight).coerceAtLeast(6.dp))
            .clip(CircleShape)
            .background(
                if (active) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }
            )
    )
}
