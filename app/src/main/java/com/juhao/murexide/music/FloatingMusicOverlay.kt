package com.juhao.murexide.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.juhao.murexide.ui.icons.AppFilledIcons
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 全局应用内悬浮音乐系统（零敏感权限，无需 SYSTEM_ALERT_WINDOW）：
 * - 悬浮迷你播放器（可拖拽、边缘吸附、旋转封面、快捷切歌/播放/展开完整歌词面板）
 * - 悬浮歌词条（可拖拽、逐行平滑动效切换、支持双语翻译与防误触锁定）
 */
@Composable
fun GlobalFloatingMusicOverlay(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(context) { MusicPlayerController.ensureInitialized(context) }

    val state by MusicPlayerController.state.collectAsStateWithLifecycle()
    val track = state.currentTrack ?: return
    var showFullPlayer by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }

        // 1. 悬浮歌词条（可自由拖拽）
        AnimatedVisibility(
            visible = state.floatingLyricsEnabled,
            enter = fadeIn(tween(200)) + slideInVertically { -it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically { -it / 2 },
            modifier = Modifier.fillMaxSize()
        ) {
            var lyricOffsetY by remember { mutableFloatStateOf(with(density) { 86.dp.toPx() }) }
            val animatedY by animateFloatAsState(
                targetValue = lyricOffsetY.coerceIn(
                    with(density) { 48.dp.toPx() },
                    (maxH - with(density) { 120.dp.toPx() }).coerceAtLeast(100f)
                ),
                animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
                label = "floating_lyric_y"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .offset { IntOffset(0, animatedY.roundToInt()) },
                contentAlignment = Alignment.TopCenter
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.86f),
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .widthIn(min = 180.dp, max = 360.dp)
                        .pointerInput(state.floatingLyricsLocked) {
                            if (!state.floatingLyricsLocked) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    lyricOffsetY += dragAmount.y
                                }
                            }
                        }
                        .testTag("floating_lyrics_bar")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val currentLine = state.activeLyric?.text?.ifBlank { null }
                                ?: "${track.title} - ${track.artist}"
                            AnimatedContent(
                                targetState = currentLine,
                                transitionSpec = {
                                    (fadeIn(tween(220)) + slideInVertically { it / 3 }) togetherWith
                                        (fadeOut(tween(160)) + slideOutVertically { -it / 3 })
                                },
                                label = "floating_lyric_line"
                            ) { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                            val trans = state.activeLyric?.translation.orEmpty()
                            if (trans.isNotBlank()) {
                                Text(
                                    text = trans,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        IconButton(
                            onClick = { MusicPlayerController.toggleFloatingLyricsLock(context) },
                            modifier = Modifier.testTag("floating_lyrics_lock_btn")
                        ) {
                            Icon(
                                imageVector = if (state.floatingLyricsLocked) AppIcons.Lock else AppIcons.LockOpen,
                                contentDescription = if (state.floatingLyricsLocked) "解锁悬浮歌词拖动" else "锁定悬浮歌词位置",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        IconButton(
                            onClick = { MusicPlayerController.toggleFloatingLyrics(context) },
                            modifier = Modifier.testTag("floating_lyrics_close_btn")
                        ) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = "关闭悬浮歌词",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. 悬浮迷你播放器（可拖拽 + 弹性吸边）
        AnimatedVisibility(
            visible = state.floatingPlayerVisible,
            enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.88f, animationSpec = spring(dampingRatio = 0.78f)),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.88f),
            modifier = Modifier.fillMaxSize()
        ) {
            val pillWidthPx = with(density) { 244.dp.toPx() }
            val pillHeightPx = with(density) { 64.dp.toPx() }
            val marginPx = with(density) { 12.dp.toPx() }
            var rawX by remember { mutableFloatStateOf((maxW - pillWidthPx - marginPx).coerceAtLeast(marginPx)) }
            var rawY by remember { mutableFloatStateOf((maxH - pillHeightPx - with(density) { 124.dp.toPx() }).coerceAtLeast(marginPx)) }

            val animatedX by animateFloatAsState(
                targetValue = rawX.coerceIn(marginPx, (maxW - pillWidthPx - marginPx).coerceAtLeast(marginPx)),
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                label = "floating_player_x"
            )
            val animatedY by animateFloatAsState(
                targetValue = rawY.coerceIn(
                    with(density) { 64.dp.toPx() },
                    (maxH - pillHeightPx - with(density) { 80.dp.toPx() }).coerceAtLeast(100f)
                ),
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
                label = "floating_player_y"
            )

            val infinite = rememberInfiniteTransition(label = "disc_spin")
            val spinAngle by infinite.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 12_000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "disc_angle"
            )

            Surface(
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                tonalElevation = 6.dp,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .offset { IntOffset(animatedX.roundToInt(), animatedY.roundToInt()) }
                    .width(244.dp)
                    .pointerInput(maxW, maxH) {
                        detectDragGestures(
                            onDragEnd = {
                                val mid = (maxW - pillWidthPx) / 2f
                                rawX = if (rawX + pillWidthPx / 2f < mid + pillWidthPx / 2f) {
                                    marginPx
                                } else {
                                    (maxW - pillWidthPx - marginPx).coerceAtLeast(marginPx)
                                }
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            rawX += dragAmount.x
                            rawY += dragAmount.y
                        }
                    }
                    .clickable { showFullPlayer = true }
                    .testTag("floating_music_player")
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .rotate(if (state.isPlaying) spinAngle else 0f),
                        contentAlignment = Alignment.Center
                    ) {
                        if (track.coverUrl.isNotBlank()) {
                            AsyncImage(
                                model = track.coverUrl,
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                AppIcons.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.activeLyric?.text?.takeIf { it.isNotBlank() } ?: track.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { MusicPlayerController.togglePlayPause() },
                        modifier = Modifier.testTag("floating_player_play_pause")
                    ) {
                        if (state.isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                                contentDescription = if (state.isPlaying) "暂停" else "播放",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = { MusicPlayerController.playNext() },
                        modifier = Modifier.testTag("floating_player_next")
                    ) {
                        Icon(
                            imageVector = AppIcons.SkipNext,
                            contentDescription = "下一首",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (showFullPlayer) {
        FullMusicPlayerSheet(
            state = state,
            onDismiss = { showFullPlayer = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullMusicPlayerSheet(
    state: MusicPlaybackState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val track = state.currentTrack ?: return
    val likedTracks by MusicAccountStorage.getInstance(context).likedTracksFlow
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val isLiked = remember(likedTracks, track.uniqueKey) {
        likedTracks.any { it.uniqueKey == track.uniqueKey }
    }
    val lyricListState = rememberLazyListState()

    LaunchedEffect(state.activeLyricIndex) {
        if (state.activeLyricIndex >= 0 && state.lyrics.isNotEmpty()) {
            val target = (state.activeLyricIndex - 2).coerceAtLeast(0)
            lyricListState.animateScrollToItem(target)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("full_music_player_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 顶部歌曲信息 + 收藏 / 关闭悬浮窗
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    if (track.coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = track.coverUrl,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(AppIcons.Album, contentDescription = null, modifier = Modifier.size(28.dp))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${track.artist} · ${track.platform.shortName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = {
                        scope.launch {
                            MusicAccountStorage.getInstance(context).toggleLikedTrack(track)
                        }
                    },
                    modifier = Modifier.testTag("full_player_like_btn")
                ) {
                    Icon(
                        imageVector = if (isLiked) AppFilledIcons.Favorite else AppIcons.Favorite,
                        contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                        tint = if (isLiked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { MusicPlayerController.toggleFloatingLyrics(context) },
                    modifier = Modifier.testTag("full_player_floating_lyrics_btn")
                ) {
                    Icon(
                        imageVector = AppIcons.Lyrics,
                        contentDescription = "悬浮歌词开关",
                        tint = if (state.floatingLyricsEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        MusicPlayerController.stopAndHide()
                        onDismiss()
                    },
                    modifier = Modifier.testTag("full_player_stop_close")
                ) {
                    Icon(AppIcons.Close, contentDescription = "停止并隐藏播放器")
                }
            }

            state.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // 滚动歌词区
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
            ) {
                if (state.lyrics.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (state.isLoading) "正在加载音频与歌词…" else "暂无同步歌词",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        state = lyricListState,
                        contentPadding = PaddingValues(vertical = 20.dp, horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(state.lyrics) { index, line ->
                            val isActive = index == state.activeLyricIndex
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { MusicPlayerController.seekTo(line.timeMs) }
                                    .padding(vertical = 3.dp)
                            ) {
                                Text(
                                    text = line.text,
                                    style = if (isActive) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                if (line.translation.isNotBlank()) {
                                    Text(
                                        text = line.translation,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                        },
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 进度条
            val duration = state.durationMs.coerceAtLeast(1L)
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { fraction ->
                        MusicPlayerController.seekTo((fraction * duration).toLong())
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatMusicTime(state.positionMs), style = MaterialTheme.typography.labelSmall)
                    Text(formatMusicTime(state.durationMs), style = MaterialTheme.typography.labelSmall)
                }
            }

            // 主播控按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { MusicPlayerController.cyclePlaybackMode() }) {
                    Icon(
                        imageVector = if (state.playbackMode == MusicPlaybackMode.SHUFFLE) AppIcons.Shuffle else AppIcons.Repeat,
                        contentDescription = state.playbackMode.label
                    )
                }
                FilledTonalIconButton(onClick = { MusicPlayerController.playPrevious() }) {
                    Icon(AppIcons.SkipPrevious, contentDescription = "上一首")
                }
                FilledIconButton(
                    onClick = { MusicPlayerController.togglePlayPause() },
                    modifier = Modifier.size(56.dp)
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.4.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (state.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                            contentDescription = if (state.isPlaying) "暂停" else "播放",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                FilledTonalIconButton(onClick = { MusicPlayerController.playNext() }) {
                    Icon(AppIcons.SkipNext, contentDescription = "下一首")
                }
                IconButton(
                    onClick = { MusicPlayerController.toggleFloatingLyrics(context) }
                ) {
                    Text(
                        text = if (state.floatingLyricsEnabled) "词✓" else "词",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (state.floatingLyricsEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

internal fun formatMusicTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.CHINA, "%02d:%02d", mins, secs)
}
