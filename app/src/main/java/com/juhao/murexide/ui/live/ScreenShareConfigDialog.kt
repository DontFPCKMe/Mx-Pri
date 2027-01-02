package com.juhao.murexide.ui.live

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.juhao.murexide.ui.icons.AppIcons
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreenShareConfigDialog(
    state: LiveRoomDialogState.ScreenShareSettings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var draft by remember(state.config) { mutableStateOf(state.config) }
    val resolvedQuality = remember(draft) { ScreenQualityCalculator.resolve(context, draft) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = AppIcons.ScreenShare,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column {
                    Text(
                        text = if (state.isCurrentlySharing) "屏幕共享与叠加设置" else "屏幕共享设置",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = resolvedQuality.summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. 通道选择（摄像头通道 / 推流码通道）
                Text(
                    text = "传输通道",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScreenShareChannel.entries.forEach { channel ->
                        val selected = draft.channel == channel
                        val bg by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                            label = "channel_bg"
                        )
                        Surface(
                            onClick = { draft = draft.copy(channel = channel) },
                            shape = RoundedCornerShape(14.dp),
                            color = bg,
                            border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("screen_share_channel_${channel.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (channel == ScreenShareChannel.CAMERA_CHANNEL) {
                                        AppIcons.Videocam
                                    } else {
                                        AppIcons.CloudUpload
                                    },
                                    contentDescription = null,
                                    tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = channel.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = channel.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // RTMP 推流码配置（仅推流码通道展开）
                AnimatedVisibility(
                    visible = draft.channel == ScreenShareChannel.RTMP_PUSH,
                    enter = expandVertically(spring(dampingRatio = 0.85f)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "RTMP 推流参数",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                TextButton(
                                    onClick = {
                                        state.onFetchRoomRtmp { url, key ->
                                            draft = draft.copy(rtmpUrl = url, rtmpStreamKey = key)
                                        }
                                    },
                                    modifier = Modifier.testTag("screen_share_fetch_rtmp")
                                ) {
                                    Text("填入房间推流码")
                                }
                            }
                            OutlinedTextField(
                                value = draft.rtmpUrl,
                                onValueChange = { draft = draft.copy(rtmpUrl = it) },
                                label = { Text("推流地址 (rtmp://...)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = draft.rtmpStreamKey,
                                onValueChange = { draft = draft.copy(rtmpStreamKey = it) },
                                label = { Text("推流码 (Stream Key)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // 2. 自动最优画质 + 手动画质/帧率/码率设置
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "自动调节最清晰流畅画质",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "根据屏幕分辨率与硬编能力自动匹配最佳分辨率/帧率/码率",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = draft.autoOptimal,
                        onCheckedChange = { draft = draft.copy(autoOptimal = it) },
                        modifier = Modifier.testTag("screen_share_auto_quality_switch")
                    )
                }

                AnimatedVisibility(
                    visible = !draft.autoOptimal,
                    enter = expandVertically(spring(dampingRatio = 0.85f)) + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("清晰度", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                ScreenQualityPreset.P720,
                                ScreenQualityPreset.P1080,
                                ScreenQualityPreset.P1440,
                                ScreenQualityPreset.NATIVE
                            ).forEach { preset ->
                                FilterChip(
                                    selected = draft.qualityPreset == preset,
                                    onClick = { draft = draft.copy(qualityPreset = preset) },
                                    label = { Text(preset.label) }
                                )
                            }
                        }

                        Text("帧率 (${draft.fps} fps)", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 24, 30, 60).forEach { fpsOpt ->
                                FilterChip(
                                    selected = draft.fps == fpsOpt,
                                    onClick = { draft = draft.copy(fps = fpsOpt) },
                                    label = { Text("${fpsOpt}fps") }
                                )
                            }
                        }

                        Text(
                            text = "码率：${draft.bitrateMbps} Mbps",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = draft.bitrateMbps.toFloat(),
                            onValueChange = { draft = draft.copy(bitrateMbps = it.roundToInt().coerceIn(2, 20)) },
                            valueRange = 2f..20f,
                            steps = 17
                        )
                    }
                }

                // 音频采集模式（摄像头通道支持）
                if (draft.channel == ScreenShareChannel.CAMERA_CHANNEL) {
                    Text("共享音频", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "none" to "仅画面",
                            "system" to "系统内录",
                            "mic" to "麦克风",
                            "mix" to "混合音频"
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = draft.audioMode == mode,
                                onClick = { draft = draft.copy(audioMode = mode) },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // 3. 叠加其他元素（图片 / 视频）
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "叠加图片 / 视频元素",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (draft.overlay.hasMedia) {
                                    "已选${if (draft.overlay.isVideo) "视频" else "图片"}：${draft.overlay.displayName.ifBlank { "媒体素材" }}"
                                } else {
                                    "可在共享画面上叠加水印、贴图或循环视频"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (draft.overlay.hasMedia) {
                            Switch(
                                checked = draft.overlay.enabled,
                                onCheckedChange = { enabled ->
                                    val updated = draft.copy(overlay = draft.overlay.copy(enabled = enabled))
                                    draft = updated
                                    state.onOverlayChanged(updated.overlay)
                                }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { state.onPickOverlayMedia(draft) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("screen_share_pick_overlay")
                        ) {
                            Icon(AppIcons.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (draft.overlay.hasMedia) "更换图片/视频" else "添加图片/视频")
                        }
                        if (draft.overlay.hasMedia) {
                            OutlinedButton(
                                onClick = {
                                    val cleared = draft.copy(overlay = ScreenOverlayItem())
                                    draft = cleared
                                    state.onOverlayChanged(cleared.overlay)
                                }
                            ) {
                                Text("移除")
                            }
                        }
                    }

                    AnimatedVisibility(visible = draft.overlay.hasMedia && draft.overlay.enabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("叠加位置", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    Triple("左上", 0.04f, 0.06f),
                                    Triple("右上", 0.68f, 0.06f),
                                    Triple("左下", 0.04f, 0.68f),
                                    Triple("右下", 0.68f, 0.68f),
                                    Triple("居中", 0.36f, 0.36f)
                                ).forEach { (label, px, py) ->
                                    FilterChip(
                                        selected = kotlin.math.abs(draft.overlay.xFraction - px) < 0.08f &&
                                            kotlin.math.abs(draft.overlay.yFraction - py) < 0.08f,
                                        onClick = {
                                            val updated = draft.copy(
                                                overlay = draft.overlay.copy(xFraction = px, yFraction = py)
                                            )
                                            draft = updated
                                            state.onOverlayChanged(updated.overlay)
                                        },
                                        label = { Text(label) }
                                    )
                                }
                            }
                            Text(
                                "缩放比例：${(draft.overlay.scaleFraction * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = draft.overlay.scaleFraction,
                                onValueChange = { value ->
                                    val updated = draft.copy(overlay = draft.overlay.copy(scaleFraction = value))
                                    draft = updated
                                    state.onOverlayChanged(updated.overlay)
                                },
                                valueRange = 0.15f..0.85f
                            )
                            Text(
                                "不透明度：${(draft.overlay.alpha * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = draft.overlay.alpha,
                                onValueChange = { value ->
                                    val updated = draft.copy(overlay = draft.overlay.copy(alpha = value))
                                    draft = updated
                                    state.onOverlayChanged(updated.overlay)
                                },
                                valueRange = 0.2f..1.0f
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    state.onConfirmStart(draft)
                },
                modifier = Modifier.testTag("screen_share_confirm_start")
            ) {
                Text(if (state.isCurrentlySharing) "应用设置" else "开始共享")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
