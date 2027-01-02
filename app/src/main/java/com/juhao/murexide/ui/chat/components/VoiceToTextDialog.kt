package com.juhao.murexide.ui.chat.components

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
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
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.datastore.SettingsStorage
import com.juhao.murexide.repository.SpeechTranscriptionRepository
import com.juhao.murexide.ui.components.rememberSyncedTextFieldState
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.utils.VoiceRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal fun buildOfficialRecognizeSpeechIntent(): Intent {
    val languageTag = Locale.getDefault().toLanguageTag()
    return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话，正在转为文字...")
    }
}

/**
 * 语音转文字启动器（用于全屏编辑等场景）：
 * 统一打开内置录音面板，录音结束后点击「转文字」即可按当前通道（云湖官方通道或自定义 API）转写。
 */
@Composable
internal fun rememberOfficialVoiceToTextLauncher(
    onInsertText: (String) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val currentOnInsertText by rememberUpdatedState(onInsertText)
    var showSheet by remember { mutableStateOf(false) }

    val settingsStorage = remember(context.applicationContext) {
        SettingsStorage(context.applicationContext)
    }
    val sttApiEnabled by settingsStorage.sttApiEnabledFlow.collectAsStateWithLifecycle(initialValue = false)
    val sttApiUrl by settingsStorage.sttApiUrlFlow.collectAsStateWithLifecycle(initialValue = "")
    val useCustomApi = sttApiEnabled && sttApiUrl.isNotBlank()

    if (showSheet) {
        VoiceToTextSheet(
            useCustomApi = useCustomApi,
            onInsertText = { text -> currentOnInsertText(text) },
            onDismiss = { showSheet = false }
        )
    }

    return remember {
        { showSheet = true }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VoiceToTextSheet(
    useCustomApi: Boolean = false,
    onInsertText: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDeniedOnce by remember { mutableStateOf(false) }

    var isRecording by remember { mutableStateOf(false) }
    var isTranscribing by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    var recordedFile by remember { mutableStateOf<File?>(null) }
    var recordedSeconds by remember { mutableIntStateOf(0) }
    var rmsDb by remember { mutableFloatStateOf(0f) }
    var statusMessage by remember { mutableStateOf("准备录音…") }
    var isErrorStatus by remember { mutableStateOf(false) }
    var recognizedText by remember { mutableStateOf("") }
    var partialText by remember { mutableStateOf("") }
    var transcribeJob by remember { mutableStateOf<Job?>(null) }

    val channelLabel = if (useCustomApi) "自定义 API" else "官方通道"

    val recognizedTextState = rememberSyncedTextFieldState(recognizedText) {
        recognizedText = it
    }

    val recorder = remember(context.applicationContext) {
        VoiceRecorder(context.applicationContext)
    }

    fun deleteRecordedFile() {
        val target = recordedFile
        recordedFile = null
        recordedSeconds = 0
        if (target != null) {
            scope.launch(Dispatchers.IO) { runCatching { target.delete() }.let { } }
        }
    }

    DisposableEffect(recorder) {
        onDispose {
            transcribeJob?.cancel()
            recorder.release()
            recordedFile?.delete()
            recordedFile = null
        }
    }

    fun startRecording() {
        if (!hasAudioPermission || isTranscribing || isRecording) return
        deleteRecordedFile()
        partialText = ""
        scope.launch {
            isErrorStatus = false
            statusMessage = "正在启动麦克风录音…"
            val started = withContext(Dispatchers.IO) { recorder.start() }
            if (started) {
                recordingSeconds = 0
                isRecording = true
                statusMessage = "正在录音（0s），说完后点击「结束录音」"
            } else {
                isRecording = false
                isErrorStatus = true
                statusMessage = "启动麦克风录音失败，请重试"
            }
        }
    }

    fun finishRecording() {
        if (!isRecording && !recorder.isRecording) return
        isRecording = false
        rmsDb = 0f
        isErrorStatus = false
        statusMessage = "正在保存录音…"
        scope.launch {
            val recorded = withContext(Dispatchers.IO) { recorder.stop() }
            if (recorded == null) {
                isErrorStatus = true
                statusMessage = "录音时间过短或未采集到有效语音，请重试"
                return@launch
            }
            val (audioFile, seconds) = recorded
            recordedFile = audioFile
            recordedSeconds = seconds
            isErrorStatus = false
            statusMessage = "录音已结束（${seconds}s），点击「转文字」通过${channelLabel}识别"
        }
    }

    fun transcribeRecordedAudio() {
        val audioFile = recordedFile ?: return
        if (!audioFile.exists() || isTranscribing) return
        isTranscribing = true
        isErrorStatus = false
        partialText = ""
        statusMessage = "正在通过${channelLabel}转文字…"
        transcribeJob?.cancel()
        transcribeJob = scope.launch {
            try {
                val text = SpeechTranscriptionRepository.transcribeLocalAudioFile(
                    context = context,
                    audioFile = audioFile,
                    audioSeconds = recordedSeconds.coerceAtLeast(1),
                    onPartialText = { partial ->
                        partialText = partial
                    }
                ).trim()
                partialText = ""
                if (text.isNotEmpty()) {
                    recognizedText = if (recognizedText.isBlank()) {
                        text
                    } else {
                        "$recognizedText$text"
                    }
                    isErrorStatus = false
                    statusMessage = "识别完成，可编辑、继续录音或直接插入"
                    deleteRecordedFile()
                } else {
                    isErrorStatus = true
                    statusMessage = "未识别到有效文字内容，可点击「转文字」重试"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                partialText = ""
                isErrorStatus = true
                statusMessage = e.message?.takeIf { it.isNotBlank() } ?: "语音转文字失败"
            } finally {
                isTranscribing = false
            }
        }
    }

    fun cancelAllOnClose() {
        transcribeJob?.cancel()
        transcribeJob = null
        isRecording = false
        isTranscribing = false
        rmsDb = 0f
        if (recorder.isRecording) {
            scope.launch(Dispatchers.IO) { runCatching { recorder.cancel() }.let { } }
        }
        deleteRecordedFile()
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            rmsDb = 6.5f
            while (isActive) {
                recordingSeconds = recorder.elapsedSeconds()
                statusMessage = "正在录音（${recordingSeconds}s），说完后点击「结束录音」"
                delay(400L)
            }
        } else {
            rmsDb = 0f
        }
    }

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

    LaunchedEffect(hasAudioPermission) {
        if (!hasAudioPermission) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (!isRecording && recordedFile == null && !isTranscribing) {
            startRecording()
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            cancelAllOnClose()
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
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = channelLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(
                    onClick = {
                        cancelAllOnClose()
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
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isErrorStatus) {
                        MaterialTheme.colorScheme.error
                    } else if (isRecording || isTranscribing) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(14.dp))

                VoiceWaveformVisualizer(
                    isListening = isRecording,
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
                    state = recognizedTextState,
                    placeholder = {
                        Text("识别结果会显示在这里，支持直接修改后再插入...")
                    },
                    lineLimits = TextFieldLineLimits.MultiLine(
                        minHeightInLines = 3,
                        maxHeightInLines = 6
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_to_text_result_field")
                )

                Spacer(modifier = Modifier.height(16.dp))

                val hasPendingRecording = recordedFile != null

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (hasPendingRecording && !isRecording && !isTranscribing) {
                        TextButton(
                            onClick = { startRecording() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("voice_to_text_rerecord_button")
                        ) {
                            Text("重录")
                        }
                    } else if (recognizedText.isNotEmpty() || partialText.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                recognizedText = ""
                                partialText = ""
                            },
                            enabled = !isTranscribing,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("voice_to_text_clear_button")
                        ) {
                            Text("清空")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            when {
                                isRecording -> finishRecording()
                                hasPendingRecording -> transcribeRecordedAudio()
                                else -> startRecording()
                            }
                        },
                        enabled = !isTranscribing,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .weight(1f)
                            .testTag("voice_to_text_toggle_listen_button")
                    ) {
                        if (isTranscribing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("转文字中…")
                        } else {
                            AnimatedContent(
                                targetState = Triple(isRecording, hasPendingRecording, recognizedText.isNotBlank()),
                                transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(140)) },
                                label = "voice_listen_toggle"
                            ) { (recording, pendingFile, hasText) ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = when {
                                            recording -> AppIcons.Check
                                            pendingFile -> AppIcons.GraphicEq
                                            else -> AppIcons.Mic
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = when {
                                            recording -> "结束录音"
                                            pendingFile -> "转文字"
                                            hasText -> "继续录音"
                                            else -> "开始录音"
                                        }
                                    )
                                }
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
                            cancelAllOnClose()
                            if (combinedOutput.isNotBlank()) {
                                onInsertText(combinedOutput)
                            }
                            onDismiss()
                        },
                        enabled = combinedOutput.isNotBlank() && !isTranscribing,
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
