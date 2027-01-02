package com.juhao.murexide.ui.chat.components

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.data.VoiceRecordingPhase
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale

private const val RECORDED_PREVIEW_PLAYBACK_ID = "__recorded_voice_preview__"

@Composable
fun VoiceRecordingBar(
    phase: VoiceRecordingPhase,
    seconds: Int,
    recordedVoicePath: String? = null,
    transcriptionText: String = "",
    transcriptionError: String? = null,
    useCustomSttApi: Boolean = false,
    canSendVoice: Boolean = true,
    onFinishRecording: () -> Unit,
    onTranscribeRecorded: () -> Unit,
    onCancelTranscription: () -> Unit,
    onInsertTranscribedText: (String) -> Unit,
    onSendTranscribedText: (String) -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit,
    onPickVoiceFile: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isPreviewPlaying by remember {
        AudioPlaybackManager.state
            .map { it.messageId == RECORDED_PREVIEW_PLAYBACK_ID && it.isPlaying }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)

    val scrollState = rememberScrollState()
    LaunchedEffect(transcriptionText) {
        if (transcriptionText.isNotBlank()) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    val channelLabel = if (useCustomSttApi) "自定义 API" else "官方通道"
    val showPreviewCard = phase == VoiceRecordingPhase.TRANSCRIBING ||
        phase == VoiceRecordingPhase.TRANSCRIBED ||
        phase == VoiceRecordingPhase.ERROR

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .testTag("voice_recording_bar"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        AnimatedVisibility(
            visible = showPreviewCard,
            enter = fadeIn(tween(160)) + expandVertically(tween(200)),
            exit = fadeOut(tween(120)) + shrinkVertically(tween(160))
        ) {
            when (phase) {
                VoiceRecordingPhase.TRANSCRIBING -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = 0.75.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_recording_transcribing_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    text = "正在通过${channelLabel}转文字…",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (transcriptionText.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 96.dp)
                                        .verticalScroll(scrollState)
                                ) {
                                    Text(
                                        text = transcriptionText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }

                VoiceRecordingPhase.TRANSCRIBED -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = 0.75.dp,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_recording_transcribed_card")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp, max = 108.dp)
                                .verticalScroll(scrollState)
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text(
                                text = transcriptionText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                VoiceRecordingPhase.ERROR -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.88f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("voice_recording_error_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = AppIcons.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = transcriptionError?.takeIf { it.isNotBlank() } ?: "语音转文字失败",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 6.dp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(
                                onClick = onTranscribeRecorded,
                                modifier = Modifier.testTag("voice_recording_retry_transcribe_button")
                            ) {
                                Text("重试")
                            }
                        }
                    }
                }

                else -> Unit
            }
        }

        AnimatedContent(
            targetState = phase,
            transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
            label = "voice_recording_controls_phase"
        ) { currentPhase ->
            when (currentPhase) {
                VoiceRecordingPhase.RECORDING -> {
                    RecordingControlsRow(
                        seconds = seconds,
                        canSendVoice = canSendVoice,
                        onFinishRecording = onFinishRecording,
                        onPickVoiceFile = onPickVoiceFile,
                        onCancel = onCancel,
                        onSend = onSend
                    )
                }

                VoiceRecordingPhase.RECORDED,
                VoiceRecordingPhase.ERROR -> {
                    RecordedReviewControlsRow(
                        seconds = seconds,
                        isPreviewPlaying = isPreviewPlaying,
                        canPreview = !recordedVoicePath.isNullOrBlank(),
                        canSendVoice = canSendVoice,
                        onTogglePreview = {
                            recordedVoicePath?.let { path ->
                                AudioPlaybackManager.toggle(
                                    context = context,
                                    messageId = RECORDED_PREVIEW_PLAYBACK_ID,
                                    url = path
                                )
                            }
                        },
                        onTranscribe = onTranscribeRecorded,
                        onCancel = onCancel,
                        onSend = onSend
                    )
                }

                VoiceRecordingPhase.TRANSCRIBING -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(start = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MiniLiveWaveform(
                            active = true,
                            rmsDb = 6f,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "语音转文字",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                            Text(
                                text = "${formatVoiceDuration(seconds)} · ${channelLabel}识别中",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onCancelTranscription,
                            modifier = Modifier.testTag("voice_recording_cancel_transcribe_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = "取消转文字",
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (canSendVoice) {
                            FilledIconButton(
                                onClick = onSend,
                                modifier = Modifier.testTag("voice_recording_send_audio_during_stt_button")
                            ) {
                                Icon(
                                    imageVector = AppIcons.Send,
                                    contentDescription = "直接发送原语音",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                VoiceRecordingPhase.TRANSCRIBED -> {
                    val trimmedText = transcriptionText.trim()
                    val hasText = trimmedText.isNotEmpty()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(start = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = AppIcons.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "识别完成",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1
                            )
                            Text(
                                text = "${formatVoiceDuration(seconds)} · $channelLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (canSendVoice) {
                            IconButton(
                                onClick = onSend,
                                modifier = Modifier.testTag("voice_transcribed_send_audio_button")
                            ) {
                                Icon(
                                    imageVector = AppIcons.Mic,
                                    contentDescription = "发送原语音",
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("voice_transcribed_cancel_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = "取消",
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { if (hasText) onInsertTranscribedText(trimmedText) },
                            enabled = hasText,
                            modifier = Modifier.testTag("voice_transcribed_insert_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.Edit,
                                contentDescription = "填入输入框编辑",
                                modifier = Modifier.size(20.dp),
                                tint = if (hasText) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                }
                            )
                        }
                        FilledIconButton(
                            onClick = { if (hasText) onSendTranscribedText(trimmedText) },
                            enabled = hasText,
                            modifier = Modifier.testTag("voice_transcribed_send_text_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.Send,
                                contentDescription = "发送识别文字",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                VoiceRecordingPhase.IDLE -> Unit
            }
        }
    }
}

@Composable
private fun RecordingControlsRow(
    seconds: Int,
    canSendVoice: Boolean,
    onFinishRecording: () -> Unit,
    onPickVoiceFile: () -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit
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
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 6.dp),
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
                text = "${formatVoiceDuration(seconds)} · 结束后可转文字",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onFinishRecording,
                enabled = seconds > 0,
                shape = CircleShape,
                color = if (seconds > 0) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("voice_recording_finish_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (seconds > 0) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        }
                    )
                    Text(
                        text = "结束",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (seconds > 0) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        },
                        maxLines = 1
                    )
                }
            }
            if (canSendVoice) {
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
            if (canSendVoice) {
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
}

@Composable
private fun RecordedReviewControlsRow(
    seconds: Int,
    isPreviewPlaying: Boolean,
    canPreview: Boolean,
    canSendVoice: Boolean,
    onTogglePreview: () -> Unit,
    onTranscribe: () -> Unit,
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onTogglePreview,
            enabled = canPreview,
            modifier = Modifier.testTag("voice_recorded_preview_play_button")
        ) {
            Icon(
                imageVector = if (isPreviewPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                contentDescription = if (isPreviewPlaying) "暂停试听" else "试听录音",
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "录音已结束",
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
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = onTranscribe,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("voice_recorded_transcribe_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1
                    )
                }
            }
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("voice_recorded_cancel_button")
            ) {
                Icon(
                    AppIcons.Close,
                    contentDescription = "删除录音",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (canSendVoice) {
                FilledIconButton(
                    onClick = onSend,
                    modifier = Modifier.testTag("voice_recorded_send_button")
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