package com.juhao.murexide.ui.chat.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.data.VoiceRecordingPhase
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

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
    onOpenSttSettings: (() -> Unit)? = null,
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
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = 0.84f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .testTag("voice_recording_bar"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(
            visible = showPreviewCard,
            enter = expandVertically(
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                expandFrom = Alignment.Bottom
            ) + scaleIn(
                initialScale = 0.94f,
                transformOrigin = TransformOrigin(0.5f, 1f),
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMedium
                )
            ) + fadeIn(tween(200)),
            exit = shrinkVertically(
                animationSpec = tween(180, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Bottom
            ) + scaleOut(
                targetScale = 0.95f,
                transformOrigin = TransformOrigin(0.5f, 1f),
                animationSpec = tween(150)
            ) + fadeOut(tween(140))
        ) {
            AnimatedContent(
                targetState = phase,
                transitionSpec = {
                    (fadeIn(tween(220)) +
                        slideInVertically(
                            animationSpec = spring(
                                dampingRatio = 0.84f,
                                stiffness = Spring.StiffnessMedium
                            ),
                            initialOffsetY = { it / 5 }
                        ) +
                        scaleIn(initialScale = 0.97f, animationSpec = tween(220)))
                        .togetherWith(
                            fadeOut(tween(140)) +
                                slideOutVertically(
                                    animationSpec = tween(150),
                                    targetOffsetY = { -it / 6 }
                                )
                        )
                        .using(SizeTransform(clip = false))
                },
                label = "voice_preview_card_state"
            ) { cardPhase ->
                when (cardPhase) {
                    VoiceRecordingPhase.TRANSCRIBING -> {
                        val pulseTransition = rememberInfiniteTransition(label = "stt_card_pulse")
                        val borderAlpha by pulseTransition.animateFloat(
                            initialValue = 0.24f,
                            targetValue = 0.72f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(950, easing = FastOutSlowInEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "stt_card_border_alpha"
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = borderAlpha)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(
                                    spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                                )
                                .testTag("voice_recording_transcribing_card")
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                TranscriptionShimmerStrip(
                                    primaryColor = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        VoiceEqualizerBars(
                                            active = true,
                                            barCount = 5,
                                            maxBarHeight = 16.dp,
                                            barColor = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = if (transcriptionText.isNotBlank()) {
                                                "${channelLabel}实时转写中…"
                                            } else {
                                                "正在通过${channelLabel}识别语音…"
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    AnimatedVisibility(
                                        visible = transcriptionText.isNotBlank(),
                                        enter = expandVertically(spring(dampingRatio = 0.85f)) + fadeIn(tween(180)),
                                        exit = fadeOut(tween(100))
                                    ) {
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
                    }

                    VoiceRecordingPhase.TRANSCRIBED -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("voice_recording_transcribed_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "识别完成 · 可直接发送或填入编辑",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 32.dp, max = 108.dp)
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

                    VoiceRecordingPhase.ERROR -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("voice_recording_error_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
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
                                            .padding(vertical = 4.dp),
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (onOpenSttSettings != null && !useCustomSttApi) {
                                        TextButton(
                                            onClick = onOpenSttSettings,
                                            modifier = Modifier.testTag("voice_recording_open_stt_settings_button")
                                        ) {
                                            Text("配置 API")
                                        }
                                    }
                                    TextButton(
                                        onClick = onTranscribeRecorded,
                                        modifier = Modifier.testTag("voice_recording_retry_transcribe_button")
                                    ) {
                                        Text("重试")
                                    }
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }

        AnimatedContent(
            targetState = phase,
            transitionSpec = {
                val forward = targetState.ordinal >= initialState.ordinal
                (fadeIn(tween(200)) +
                    slideInVertically(
                        animationSpec = spring(
                            dampingRatio = 0.84f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        initialOffsetY = { if (forward) it / 4 else -it / 4 }
                    ) +
                    scaleIn(initialScale = 0.96f, animationSpec = tween(200)))
                    .togetherWith(
                        fadeOut(tween(130)) +
                            slideOutVertically(
                                animationSpec = tween(140),
                                targetOffsetY = { if (forward) -it / 5 else it / 5 }
                            )
                    )
                    .using(SizeTransform(clip = false))
            },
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
                        VoiceEqualizerBars(
                            active = true,
                            barCount = 5,
                            maxBarHeight = 22.dp,
                            barColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 10.dp)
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
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = AppIcons.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "转文字完成",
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
    val infiniteTransition = rememberInfiniteTransition(label = "voice_recording_pulse")
    val haloScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 2.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "voice_recording_halo_scale"
    )
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "voice_recording_halo_alpha"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(start = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(22.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }
                    .background(MaterialTheme.colorScheme.error, CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .background(MaterialTheme.colorScheme.error, CircleShape)
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        VoiceEqualizerBars(
            active = true,
            barCount = 4,
            maxBarHeight = 18.dp,
            barColor = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
            modifier = Modifier.padding(end = 8.dp)
        )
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
            AnimatedContent(
                targetState = isPreviewPlaying,
                transitionSpec = {
                    (scaleIn(initialScale = 0.72f, animationSpec = spring(dampingRatio = 0.72f)) + fadeIn(tween(140)))
                        .togetherWith(scaleOut(targetScale = 0.72f, animationSpec = tween(100)) + fadeOut(tween(100)))
                },
                label = "recorded_preview_play_icon"
            ) { playing ->
                Icon(
                    imageVector = if (playing) AppIcons.Pause else AppIcons.PlayArrow,
                    contentDescription = if (playing) "暂停试听" else "试听录音",
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (isPreviewPlaying) {
            VoiceEqualizerBars(
                active = true,
                barCount = 4,
                maxBarHeight = 16.dp,
                barColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 6.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isPreviewPlaying) "正在试听" else "录音已结束",
                style = MaterialTheme.typography.labelSmall,
                color = if (isPreviewPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
internal fun VoiceEqualizerBars(
    active: Boolean,
    barCount: Int = 5,
    maxBarHeight: Dp = 18.dp,
    barWidth: Dp = 3.dp,
    barColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "voice_eq_phase")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 960, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "voice_eq_angle"
    )
    Row(
        modifier = modifier.height(maxBarHeight),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (idx in 0 until barCount) {
            val weight = 1f - (kotlin.math.abs(idx - (barCount - 1) / 2f) / (barCount.toFloat() * 0.7f)).coerceIn(0f, 0.45f)
            val wave = if (active) {
                val primaryWave = (sin(phase + idx * 0.95f) + 1f) * 0.5f
                val secondaryWave = (sin(phase * 1.7f - idx * 0.6f) + 1f) * 0.5f
                (0.24f + (primaryWave * 0.62f + secondaryWave * 0.38f) * 0.76f * weight).coerceIn(0.22f, 1f)
            } else {
                0.22f
            }
            val animatedFraction by animateFloatAsState(
                targetValue = wave,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessHigh
                ),
                label = "eq_bar_$idx"
            )
            Box(
                modifier = Modifier
                    .width(barWidth)
                    .height((maxBarHeight * animatedFraction).coerceAtLeast(3.5.dp))
                    .clip(CircleShape)
                    .background(barColor.copy(alpha = if (active) 0.7f + 0.3f * animatedFraction else 0.35f))
            )
        }
    }
}

@Composable
internal fun TranscriptionShimmerStrip(
    primaryColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "stt_shimmer")
    val shift by infinite.animateFloat(
        initialValue = -0.4f,
        targetValue = 1.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "stt_shimmer_shift"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .background(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        (shift - 0.32f).coerceIn(0f, 1f) to trackColor,
                        shift.coerceIn(0f, 1f) to primaryColor,
                        (shift + 0.32f).coerceIn(0f, 1f) to trackColor
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(900f, 0f)
                )
            )
    )
}

private fun formatVoiceDuration(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
}
