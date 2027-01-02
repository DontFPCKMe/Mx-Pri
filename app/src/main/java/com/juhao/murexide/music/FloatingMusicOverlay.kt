package com.juhao.murexide.music

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 全局应用内音乐小窗与悬浮歌词层：
 * - 修复了先前 AnimatedVisibility(fillMaxSize) 导致悬浮窗被拉伸成全屏半透明黑幕的 Bug；
 * - 完整复刻系统级悬浮小窗三态交互：
 *   1. MINI（迷你小窗）：可自由拖拽到屏幕任意位置，展示封面、歌名、进度、快捷切歌；点击卡片丝滑展开；
 *   2. EDGE_DOCKED（贴边隐藏胶囊）：拖动到屏幕左右边缘自动吸附收起为半圆贴边胶囊，点击立即弹回小窗；
 *   3. EXPANDED（展开小窗）：带顶部「音乐小窗」标题栏（支持下拉收回、贴边、关闭、音质切换）、实时滚动歌词与队列，点击空白处丝滑收回小窗。
 */
@Composable
fun GlobalFloatingMusicOverlay(
    modifier: Modifier = Modifier
) {
    FloatingMusicOverlay(modifier = modifier)
}

@Composable
fun FloatingMusicOverlay(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        MusicPlayerController.ensureInitialized(context)
    }
    val state by MusicPlayerController.state.collectAsStateWithLifecycle()
    val track = state.currentTrack

    if (track == null && !state.floatingLyricsEnabled) return

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .zIndex(90f)
    ) {
        val parentWidthPx = with(density) { maxWidth.toPx() }
        val parentHeightPx = with(density) { maxHeight.toPx() }
        val topSafePx = with(density) { (statusTop + 12.dp).toPx() }
        val bottomSafePx = with(density) { (navBottom + 84.dp).toPx() }

        // 迷你小窗尺寸与可拖拽坐标（使用 Animatable 驱动丝滑物理弹簧）
        val miniWidthDp = 158.dp
        val miniHeightDp = 194.dp
        val miniWidthPx = with(density) { miniWidthDp.toPx() }
        val miniHeightPx = with(density) { miniHeightDp.toPx() }
        val edgeMarginPx = with(density) { 12.dp.toPx() }
        val edgeDockThresholdPx = with(density) { 26.dp.toPx() }

        val minX = edgeMarginPx
        val maxX = (parentWidthPx - miniWidthPx - edgeMarginPx).coerceAtLeast(minX)
        val minY = topSafePx
        val maxY = (parentHeightPx - miniHeightPx - bottomSafePx).coerceAtLeast(minY)

        var miniInitialized by remember { mutableStateOf(false) }
        val miniX = remember { Animatable(0f) }
        val miniY = remember { Animatable(0f) }
        var dockedOnRight by remember { mutableStateOf(true) }

        LaunchedEffect(parentWidthPx, parentHeightPx) {
            if (parentWidthPx > 0f && parentHeightPx > 0f) {
                if (!miniInitialized) {
                    miniX.snapTo(maxX)
                    miniY.snapTo((topSafePx + with(density) { 64.dp.toPx() }).coerceIn(minY, maxY))
                    miniInitialized = true
                } else {
                    miniX.snapTo(miniX.value.coerceIn(minX, maxX))
                    miniY.snapTo(miniY.value.coerceIn(minY, maxY))
                }
            }
        }

        // ---- 1. 悬浮歌词条 ----
        val lyricWidthPx = with(density) { 296.dp.toPx() }
        var lyricX by remember { mutableFloatStateOf(-1f) }
        var lyricY by remember { mutableFloatStateOf(-1f) }
        LaunchedEffect(parentWidthPx, parentHeightPx) {
            if (lyricX < 0f && parentWidthPx > 0f) {
                lyricX = ((parentWidthPx - lyricWidthPx) / 2f).coerceAtLeast(16f)
                lyricY = with(density) { (statusTop + 14.dp).toPx() }
            }
        }

        if (state.floatingLyricsEnabled && track != null) {
            val activeLine = state.activeLyric
            val displayMain = activeLine?.text ?: "${track.title} - ${track.artist}"
            val displaySub = activeLine?.translation.orEmpty()

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.86f),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            lyricX.coerceIn(12f, (parentWidthPx - lyricWidthPx - 12f).coerceAtLeast(12f)).roundToInt(),
                            lyricY.coerceIn(topSafePx, (parentHeightPx - 120f).coerceAtLeast(topSafePx)).roundToInt()
                        )
                    }
                    .widthIn(min = 210.dp, max = 304.dp)
                    .then(
                        if (state.floatingLyricsLocked) Modifier else Modifier.pointerInput(parentWidthPx, parentHeightPx) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                lyricX = (lyricX + dragAmount.x).coerceIn(
                                    12f,
                                    (parentWidthPx - lyricWidthPx - 12f).coerceAtLeast(12f)
                                )
                                lyricY = (lyricY + dragAmount.y).coerceIn(
                                    topSafePx,
                                    (parentHeightPx - 120f).coerceAtLeast(topSafePx)
                                )
                            }
                        }
                    )
                    .testTag("floating_lyrics_bar")
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AnimatedContent(
                            targetState = displayMain,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                            label = "floating_lyric_line"
                        ) { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                        if (displaySub.isNotBlank()) {
                            Text(
                                text = displaySub,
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
                            contentDescription = if (state.floatingLyricsLocked) "解锁悬浮歌词" else "锁定悬浮歌词",
                            tint = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (!state.floatingLyricsLocked) {
                        IconButton(
                            onClick = { MusicPlayerController.toggleFloatingLyrics(context) },
                            modifier = Modifier.testTag("floating_lyrics_close_btn")
                        ) {
                            Icon(
                                imageVector = AppIcons.Close,
                                contentDescription = "关闭悬浮歌词",
                                tint = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.85f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // ---- 2. 悬浮音乐小窗（严格三态，不再用 AnimatedVisibility(fillMaxSize) 拉伸 Surface） ----
        if (state.floatingPlayerVisible && track != null) {
            BackHandler(enabled = state.floatingWindowMode == FloatingMusicWindowMode.EXPANDED) {
                MusicPlayerController.setFloatingWindowMode(FloatingMusicWindowMode.MINI)
            }

            // (A) 贴边隐藏胶囊态（EDGE_DOCKED）
            AnimatedVisibility(
                visible = state.floatingWindowMode == FloatingMusicWindowMode.EDGE_DOCKED,
                enter = slideInHorizontally(
                    initialOffsetX = { if (dockedOnRight) it else -it },
                    animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)
                ) + fadeIn(tween(180)),
                exit = slideOutHorizontally(
                    targetOffsetX = { if (dockedOnRight) it else -it },
                    animationSpec = tween(160)
                ) + fadeOut(tween(140)),
                modifier = Modifier
                    .align(if (dockedOnRight) Alignment.TopEnd else Alignment.TopStart)
                    .offset {
                        IntOffset(
                            x = 0,
                            y = miniY.value.coerceIn(minY, maxY).roundToInt()
                        )
                    }
            ) {
                EdgeDockedMusicCapsule(
                    track = track,
                    isPlaying = state.isPlaying,
                    dockedOnRight = dockedOnRight,
                    onDragVertical = { dy ->
                        scope.launch {
                            miniY.snapTo((miniY.value + dy).coerceIn(minY, maxY))
                        }
                    },
                    onRestoreMini = {
                        scope.launch {
                            val targetX = if (dockedOnRight) maxX else minX
                            miniX.snapTo(targetX)
                        }
                        MusicPlayerController.setFloatingWindowMode(FloatingMusicWindowMode.MINI)
                    }
                )
            }

            // (B) 迷你小窗态（MINI）
            AnimatedVisibility(
                visible = state.floatingWindowMode == FloatingMusicWindowMode.MINI,
                enter = scaleIn(
                    initialScale = 0.78f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(tween(180)),
                exit = scaleOut(
                    targetScale = 0.82f,
                    animationSpec = tween(140)
                ) + fadeOut(tween(140)),
                modifier = Modifier.offset {
                    IntOffset(
                        x = miniX.value.roundToInt(),
                        y = miniY.value.roundToInt()
                    )
                }
            ) {
                MiniFloatingMusicWindow(
                    state = state,
                    track = track,
                    widthDp = miniWidthDp,
                    heightDp = miniHeightDp,
                    onDrag = { dx, dy ->
                        scope.launch {
                            miniX.snapTo((miniX.value + dx).coerceIn(-miniWidthPx * 0.45f, parentWidthPx - miniWidthPx * 0.55f))
                            miniY.snapTo((miniY.value + dy).coerceIn(minY, maxY))
                        }
                    },
                    onDragEnd = {
                        val curX = miniX.value
                        val nearLeftEdge = curX < -edgeDockThresholdPx
                        val nearRightEdge = (curX + miniWidthPx) > (parentWidthPx + edgeDockThresholdPx)
                        if (nearLeftEdge || nearRightEdge) {
                            dockedOnRight = nearRightEdge
                            MusicPlayerController.setFloatingWindowMode(FloatingMusicWindowMode.EDGE_DOCKED)
                        } else {
                            val snapTargetX = if (curX + miniWidthPx / 2f < parentWidthPx / 2f) minX else maxX
                            dockedOnRight = snapTargetX == maxX
                            scope.launch {
                                miniX.animateTo(
                                    targetValue = snapTargetX,
                                    animationSpec = spring(
                                        dampingRatio = 0.76f,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        }
                    },
                    onExpand = {
                        MusicPlayerController.setFloatingWindowMode(FloatingMusicWindowMode.EXPANDED)
                    },
                    onClose = { MusicPlayerController.stopAndHide() }
                )
            }

            // (C) 展开悬浮小窗态（EXPANDED）
            AnimatedVisibility(
                visible = state.floatingWindowMode == FloatingMusicWindowMode.EXPANDED,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.32f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                MusicPlayerController.setFloatingWindowMode(FloatingMusicWindowMode.MINI)
                            }
                        )
                        .padding(
                            top = statusTop + 20.dp,
                            bottom = navBottom + 24.dp,
                            start = 16.dp,
                            end = 16.dp
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    ExpandedFloatingMusicWindow(
                        state = state,
                        track = track,
                        onMinimizeToMini = {
                            MusicPlayerController.setFloatingWindowMode(FloatingMusicWindowMode.MINI)
                        },
                        onDockToEdge = {
                            MusicPlayerController.setFloatingWindowMode(FloatingMusicWindowMode.EDGE_DOCKED)
                        },
                        onClose = { MusicPlayerController.stopAndHide() }
                    )
                }
            }
        }
    }
}

@Composable
private fun EdgeDockedMusicCapsule(
    track: MusicTrack,
    isPlaying: Boolean,
    dockedOnRight: Boolean,
    onDragVertical: (Float) -> Unit,
    onRestoreMini: () -> Unit
) {
    val shape = if (dockedOnRight) {
        RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = 0.dp, bottomEnd = 0.dp)
    } else {
        RoundedCornerShape(topStart = 0.dp, bottomStart = 0.dp, topEnd = 28.dp, bottomEnd = 28.dp)
    }
    val infiniteTransition = rememberInfiniteTransition(label = "edge_spin")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "edge_cover_rotation"
    )

    Surface(
        onClick = onRestoreMini,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        shadowElevation = 10.dp,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    onDragVertical(dragAmount)
                }
            }
            .testTag("floating_music_edge_capsule")
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (dockedOnRight) 8.dp else 4.dp,
                end = if (dockedOnRight) 4.dp else 8.dp,
                top = 8.dp,
                bottom = 8.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (dockedOnRight) {
                Icon(
                    imageVector = AppIcons.KeyboardArrowLeft,
                    contentDescription = "展开音乐小窗",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .rotate(if (isPlaying) spinAngle else 0f)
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
                        Icon(
                            imageVector = AppIcons.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (isPlaying) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
            if (!dockedOnRight) {
                Icon(
                    imageVector = AppIcons.ChevronRight,
                    contentDescription = "展开音乐小窗",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun MiniFloatingMusicWindow(
    state: MusicPlaybackState,
    track: MusicTrack,
    widthDp: androidx.compose.ui.unit.Dp,
    heightDp: androidx.compose.ui.unit.Dp,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onExpand: () -> Unit,
    onClose: () -> Unit
) {
    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 14.dp,
        modifier = Modifier
            .width(widthDp)
            .height(heightDp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd
                ) { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
            .testTag("floating_music_mini_window")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部：小窗封面预览 + 拖拽手柄 + 关闭按钮（点击封面区域丝滑展开为大悬浮窗）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clickable(onClick = onExpand)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                if (track.coverUrl.isNotBlank()) {
                    AsyncImage(
                        model = track.coverUrl,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primaryContainer,
                                        MaterialTheme.colorScheme.tertiaryContainer
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AppIcons.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                // 顶部渐变 + 拖拽手柄条
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.48f), Color.Transparent)
                            )
                        )
                )

                // 中央小窗指示条
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 7.dp)
                        .width(28.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.85f))
                )

                // 左上角音质/小窗小标
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.50f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 8.dp)
                ) {
                    Text(
                        text = state.actualQualityLabel.ifBlank { state.preferredQuality.badge },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                // 右上角关闭按钮
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(onClick = onClose)
                        .testTag("floating_music_mini_close_btn"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = "关闭音乐小窗",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }

                // 底部渐变歌名区
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Column {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.activeLyric?.text ?: track.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 细进度条
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            // 底部控制栏（点击空白处也能展开）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clickable(onClick = onExpand)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(
                    onClick = { MusicPlayerController.playPrevious() },
                    modifier = Modifier.testTag("floating_music_mini_prev_btn")
                ) {
                    Icon(
                        imageVector = AppIcons.SkipPrevious,
                        contentDescription = "上一首",
                        modifier = Modifier.size(20.dp)
                    )
                }

                FilledTonalIconButton(
                    onClick = { MusicPlayerController.togglePlayPause() },
                    modifier = Modifier.testTag("floating_music_mini_play_btn")
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (state.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                            contentDescription = if (state.isPlaying) "暂停" else "播放",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { MusicPlayerController.playNext() },
                    modifier = Modifier.testTag("floating_music_mini_next_btn")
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

@Composable
private fun ExpandedFloatingMusicWindow(
    state: MusicPlaybackState,
    track: MusicTrack,
    onMinimizeToMini: () -> Unit,
    onDockToEdge: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember { mutableIntStateOf(0) } // 0=歌词与播放, 1=播放队列
    var showQualityBar by remember { mutableStateOf(false) }
    var dragDownOffset by remember { mutableFloatStateOf(0f) }

    val lyricListState = rememberLazyListState()
    LaunchedEffect(state.activeLyricIndex, activeTab) {
        if (activeTab == 0 && state.activeLyricIndex >= 0 && state.lyrics.isNotEmpty()) {
            lyricListState.animateScrollToItem((state.activeLyricIndex - 1).coerceAtLeast(0))
        }
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 20.dp,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 400.dp)
            .heightIn(max = 580.dp)
            .offset { IntOffset(0, dragDownOffset.roundToInt().coerceAtLeast(0)) }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .testTag("floating_music_expanded_window")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // ---- 小窗顶部标题控制栏（复刻视频中「小窗」悬浮窗顶栏） ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f))
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (dragDownOffset > 96f) {
                                    dragDownOffset = 0f
                                    onMinimizeToMini()
                                } else {
                                    dragDownOffset = 0f
                                }
                            },
                            onDragCancel = { dragDownOffset = 0f }
                        ) { change, dragAmount ->
                            change.consume()
                            dragDownOffset = (dragDownOffset + dragAmount).coerceAtLeast(0f)
                        }
                    }
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "音乐小窗",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Spacer(Modifier.weight(1f))

                // 顶部拖动手柄
                Box(
                    modifier = Modifier
                        .width(34.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f))
                )

                Spacer(Modifier.weight(1f))

                IconButton(
                    onClick = onMinimizeToMini,
                    modifier = Modifier.testTag("floating_music_minimize_btn")
                ) {
                    Icon(
                        imageVector = AppIcons.PictureInPictureAlt,
                        contentDescription = "缩小为迷你小窗",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onDockToEdge,
                    modifier = Modifier.testTag("floating_music_dock_edge_btn")
                ) {
                    Icon(
                        imageVector = AppIcons.ChevronRight,
                        contentDescription = "贴边隐藏",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("floating_music_expanded_close_btn")
                ) {
                    Icon(
                        imageVector = AppIcons.Close,
                        contentDescription = "关闭音乐小窗",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 歌曲信息 + 音质切换按钮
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
                            Icon(
                                imageVector = AppIcons.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(28.dp)
                            )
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
                        val sourceTag = state.resolvedSourceName.ifBlank { track.platform.shortName }
                        Text(
                            text = "${track.artist} · $sourceTag",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // 音质切换胶囊（保证 48dp 最小点击热区）
                    Surface(
                        onClick = { showQualityBar = !showQualityBar },
                        shape = RoundedCornerShape(14.dp),
                        color = if (showQualityBar) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("floating_music_quality_toggle_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = state.actualQualityLabel.ifBlank { state.preferredQuality.badge },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = if (showQualityBar) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                contentDescription = "切换音质",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // 音质选择条（丝滑展开）
                AnimatedVisibility(visible = showQualityBar) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(MusicQuality.entries, key = { "mini_q_${it.id}" }) { quality ->
                            val selected = state.preferredQuality == quality
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    MusicPlayerController.setAudioQuality(context, quality)
                                    showQualityBar = false
                                    Toast.makeText(context, "正在切换至${quality.label}", Toast.LENGTH_SHORT).show()
                                },
                                label = { Text("${quality.shortLabel} · ${quality.badge}", maxLines = 1) },
                                modifier = Modifier.testTag("floating_quality_chip_${quality.id}")
                            )
                        }
                    }
                }

                // 错误提示条（带快捷重试）
                state.errorMessage?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { MusicPlayerController.playTrack(context, track, state.queue) }) {
                                Text("重试")
                            }
                        }
                    }
                }

                // 切换标签：同步歌词 / 播放队列
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        label = { Text("同步歌词") },
                        modifier = Modifier.testTag("floating_tab_lyrics")
                    )
                    FilterChip(
                        selected = activeTab == 1,
                        onClick = { activeTab = 1 },
                        label = { Text("播放队列 (${state.queue.size})") },
                        modifier = Modifier.testTag("floating_tab_queue")
                    )
                }

                // 中间区域：歌词或播放队列
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                ) {
                    if (activeTab == 0) {
                        if (state.lyrics.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (state.isLoading) "正在加载歌曲与歌词..." else "暂无同步歌词",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                state = lyricListState,
                                contentPadding = PaddingValues(vertical = 18.dp, horizontal = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(state.lyrics) { idx, line ->
                                    val active = idx == state.activeLyricIndex
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { MusicPlayerController.seekTo(line.timeMs) }
                                            .padding(vertical = 3.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = line.text,
                                            style = if (active) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                            color = if (active) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            textAlign = TextAlign.Center
                                        )
                                        if (line.translation.isNotBlank()) {
                                            Text(
                                                text = line.translation,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (active) {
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
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(vertical = 6.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            itemsIndexed(state.queue, key = { idx, item -> "${idx}_${item.uniqueKey}" }) { _, item ->
                                val isCur = item.uniqueKey == track.uniqueKey
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            MusicPlayerController.playTrack(context, item, state.queue)
                                        }
                                        .background(
                                            if (isCur) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                            else Color.Transparent
                                        )
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (isCur) {
                                        Icon(
                                            imageVector = AppIcons.GraphicEq,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isCur) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isCur) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${item.artist} · ${item.platform.shortName}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 进度条
                val maxDur = state.durationMs.coerceAtLeast(1L)
                var draggingValue by remember(track.uniqueKey) { mutableFloatStateOf(-1f) }
                val sliderVal = if (draggingValue >= 0f) draggingValue else {
                    (state.positionMs.toFloat() / maxDur.toFloat()).coerceIn(0f, 1f)
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    Slider(
                        value = sliderVal,
                        onValueChange = { draggingValue = it },
                        onValueChangeFinished = {
                            if (draggingValue >= 0f) {
                                MusicPlayerController.seekTo((draggingValue * maxDur).toLong())
                                draggingValue = -1f
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatMusicTime(if (draggingValue >= 0f) (draggingValue * maxDur).toLong() else state.positionMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatMusicTime(state.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                // 底部播放控制栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = { MusicPlayerController.cyclePlaybackMode() },
                        modifier = Modifier.testTag("floating_music_mode_btn")
                    ) {
                        val icon = when (state.playbackMode) {
                            MusicPlaybackMode.LIST_LOOP -> AppIcons.Repeat
                            MusicPlaybackMode.SINGLE_LOOP -> AppIcons.Repeat
                            MusicPlaybackMode.SHUFFLE -> AppIcons.Shuffle
                        }
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = state.playbackMode.label,
                                tint = if (state.playbackMode == MusicPlaybackMode.SINGLE_LOOP) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (state.playbackMode == MusicPlaybackMode.SINGLE_LOOP) {
                                Text(
                                    text = "1",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = { MusicPlayerController.playPrevious() },
                        modifier = Modifier.testTag("floating_music_prev_btn")
                    ) {
                        Icon(
                            imageVector = AppIcons.SkipPrevious,
                            contentDescription = "上一首",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = { MusicPlayerController.togglePlayPause() },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("floating_music_play_pause_btn")
                    ) {
                        if (state.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                                contentDescription = if (state.isPlaying) "暂停" else "播放",
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { MusicPlayerController.playNext() },
                        modifier = Modifier.testTag("floating_music_next_btn")
                    ) {
                        Icon(
                            imageVector = AppIcons.SkipNext,
                            contentDescription = "下一首",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = { MusicPlayerController.toggleFloatingLyrics(context) },
                        modifier = Modifier.testTag("floating_music_lyrics_toggle_btn")
                    ) {
                        Icon(
                            imageVector = AppIcons.Lyrics,
                            contentDescription = if (state.floatingLyricsEnabled) "关闭悬浮歌词" else "开启悬浮歌词",
                            tint = if (state.floatingLyricsEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        }
    }
}

internal fun formatMusicTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return "%02d:%02d".format(m, s)
}
