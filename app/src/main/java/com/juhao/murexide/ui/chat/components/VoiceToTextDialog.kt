package com.juhao.murexide.ui.chat.components

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.juhao.murexide.ui.settings.SettingsActivity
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
 * 语音转文字启动器（用于聊天输入框与全屏编辑）：
 * - 默认走云湖官方通道：用户说完话后将语音发送到专用识别机器人（62518108）并调用官方 SSE 接口实时转写，绝不打扰当前会话；
 * - 开启自定义 STT API 时：本地录音后直接上传至自定义接口转写。
 */
@Composable
internal fun rememberOfficialVoiceToTextLauncher(
    onInsertText: (String) -> Unit,
    onSendText: ((String) -> Unit)? = null
): () -> Unit {
    val context = LocalContext.current
    val currentOnInsertText by rememberUpdatedState(onInsertText)
    val currentOnSendText by rememberUpdatedState(onSendText)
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
            onSendText = currentOnSendText,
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
    onSendText: ((String) -> Unit)? = null,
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
    var transcribeJob by remember { mutableStateOf<Job?>(null) }

    var rmsDb by remember { mutableFloatStateOf(0f) }
    var statusMessage by remember { mutableStateOf("准备开始录音…") }
    var isErrorStatus by remember { mutableStateOf(false) }
    var recognizedText by remember { mutableStateOf("") }
    var partialText by remember { mutableStateOf("") }

    val channelLabel = if (useCustomApi) "自定义 API" else "官方通道"
    val canSystemActivityFallback = remember(context) {
        buildOfficialRecognizeSpeechIntent().resolveActivity(context.packageManager) != null
    }

    val recognizedTextState = rememberSyncedTextFieldState(recognizedText) {
        recognizedText = it
    }

    val recorder = remember(context.applicationContext) {
        VoiceRecorder(context.applicationContext)
    }

    fun appendRecognizedSegment(segment: String) {
        val cleaned = segment.trim()
        if (cleaned.isEmpty()) return
        recognizedText = if (recognizedText.isBlank()) cleaned else "$recognizedText$cleaned"
    }

    val systemVoiceActivityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val best = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
            if (!best.isNullOrEmpty()) {
                appendRecognizedSegment(best)
                isErrorStatus = false
                statusMessage = "识别完成，可继续录音、编辑或直接发送"
            } else {
                isErrorStatus = true
                statusMessage = "未识别到有效语音内容"
            }
        }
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

    fun startVoiceRecording() {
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
                statusMessage = "正在录音（0s），说完后点击「结束并转文字」"
            } else {
                isRecording = false
                isErrorStatus = true
                statusMessage = "启动麦克风录音失败，请重试"
            }
        }
    }

    fun transcribeRecordedAudio(targetFile: File? = recordedFile, seconds: Int = recordedSeconds) {
        val audioFile = targetFile ?: return
        if (!audioFile.exists() || isTranscribing) return
        isTranscribing = true
        isErrorStatus = false
        partialText = ""
        statusMessage = if (useCustomApi) {
            "正在通过自定义 API 识别语音…"
        } else {
            "正在发送至识别机器人（${SpeechTranscriptionRepository.OFFICIAL_STT_RELAY_BOT_ID}）并转写…"
        }
        transcribeJob?.cancel()
        transcribeJob = scope.launch {
            try {
                val text = SpeechTranscriptionRepository.transcribeLocalAudioFile(
                    context = context,
                    audioFile = audioFile,
                    audioSeconds = seconds.coerceAtLeast(1),
                    onPartialText = { partial ->
                        partialText = partial
                        if (partial.isNotBlank()) {
                            statusMessage = "${channelLabel}实时转写中…"
                        }
                    }
                ).trim()
                partialText = ""
                if (text.isNotEmpty()) {
                    appendRecognizedSegment(text)
                    isErrorStatus = false
                    statusMessage = "识别完成，可继续录音、编辑或直接发送"
                    deleteRecordedFile()
                } else {
                    isErrorStatus = true
                    statusMessage = "未识别到有效文字内容，可点击「重试转写」"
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

    fun finishRecordingAndTranscribe() {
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
            transcribeRecordedAudio(audioFile, seconds)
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
            while (isActive) {
                recordingSeconds = recorder.elapsedSeconds()
                val sampled = withContext(Dispatchers.IO) { recorder.sampleAmplitudeLevel() }
                rmsDb = sampled.coerceAtLeast(1.8f)
                statusMessage = "正在录音（${recordingSeconds}s），说完后点击「结束并转文字」"
                delay(120L)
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
        } else if (!isRecording && recordedFile == null && !isTranscribing && recognizedText.isBlank()) {
            startVoiceRecording()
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
                        context.startActivity(
                            Intent(context, SettingsActivity::class.java).putExtra("page", 13)
                        )
                    },
                    modifier = Modifier.testTag("voice_to_text_settings_button")
                ) {
                    Icon(
                        imageVector = AppIcons.Tune,
                        contentDescription = "语音转文字设置",
                        modifier = Modifier.size(20.dp)
                    )
                }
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

            Spacer(modifier = Modifier.height(6.dp))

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

                if (isErrorStatus) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (canSystemActivityFallback) {
                            TextButton(
                                onClick = {
                                    runCatching {
                                        systemVoiceActivityLauncher.launch(buildOfficialRecognizeSpeechIntent())
                                    }
                                },
                                modifier = Modifier.testTag("voice_to_text_system_dialog_button")
                            ) {
                                Text("系统语音")
                            }
                        }
                        if (!useCustomApi) {
                            TextButton(
                                onClick = {
                                    cancelAllOnClose()
                                    onDismiss()
                                    context.startActivity(
                                        Intent(context, SettingsActivity::class.java).putExtra("page", 13)
                                    )
                                },
                                modifier = Modifier.testTag("voice_to_text_open_api_config_button")
                            ) {
                                Text("配置自定义 API")
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                VoiceWaveformVisualizer(
                    isListening = isRecording || isTranscribing,
                    isTranscribing = isTranscribing,
                    rmsDb = if (isTranscribing) 5.5f else rmsDb
                )

                AnimatedVisibility(
                    visible = isTranscribing || partialText.isNotBlank(),
                    enter = expandVertically(spring(dampingRatio = 0.84f)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(140)) + fadeOut(tween(120))
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (isTranscribing) {
                                TranscriptionShimmerStrip(
                                    primaryColor = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                )
                            }
                            if (partialText.isNotBlank()) {
                                Text(
                                    text = partialText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    state = recognizedTextState,
                    placeholder = {
                        Text("识别结果会显示在这里，可直接编辑、填入或发送…")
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

                Spacer(modifier = Modifier.height(14.dp))

                val hasPendingRecording = recordedFile != null
                val combinedOutput = remember(recognizedText, partialText) {
                    buildString {
                        append(recognizedText.trim())
                        if (partialText.isNotBlank()) {
                            append(partialText.trim())
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (recognizedText.isNotEmpty() || partialText.isNotEmpty()) {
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
                                isRecording -> finishRecordingAndTranscribe()
                                hasPendingRecording -> transcribeRecordedAudio()
                                else -> startVoiceRecording()
                            }
                        },
                        enabled = !isTranscribing,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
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
                            Text("识别中…")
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
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = when {
                                            recording -> "结束并转文字"
                                            pendingFile -> "重试转写"
                                            hasText -> "继续说话"
                                            else -> "开始说话"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (onSendText != null) {
                        FilledTonalButton(
                            onClick = {
                                cancelAllOnClose()
                                if (combinedOutput.isNotBlank()) {
                                    onInsertText(combinedOutput)
                                }
                                onDismiss()
                            },
                            enabled = combinedOutput.isNotBlank() && !isTranscribing,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("voice_to_text_insert_button")
                        ) {
                            Text("填入")
                        }
                        Button(
                            onClick = {
                                cancelAllOnClose()
                                if (combinedOutput.isNotBlank()) {
                                    onSendText(combinedOutput)
                                }
                                onDismiss()
                            },
                            enabled = combinedOutput.isNotBlank() && !isTranscribing,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("voice_to_text_send_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.Send,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("发送")
                        }
                    } else {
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
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun VoiceWaveformVisualizer(
    isListening: Boolean,
    isTranscribing: Boolean = false,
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
                    imageVector = if (isListening && !isTranscribing) AppIcons.Mic else AppIcons.GraphicEq,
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
