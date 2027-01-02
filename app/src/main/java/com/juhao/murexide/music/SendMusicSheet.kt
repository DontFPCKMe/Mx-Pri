package com.juhao.murexide.music

import android.media.MediaMetadataRetriever
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 聊天页「发送音乐为音频」面板（参考 QPlayer 下载插件逻辑）：
 * - 免登录直接搜索或从当前播放 / 我喜欢 / 同步歌单挑选歌曲；
 * - 点击试听调用全局播放器；
 * - 点击「发送」下载音频并直接作为云湖语音/音频消息发出。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendMusicSheet(
    onDismiss: () -> Unit,
    onSendAudioFile: (file: File, durationSec: Int, title: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val storage = remember { MusicAccountStorage.getInstance(context) }

    val playbackState by MusicPlayerController.state.collectAsStateWithLifecycle()
    val likedTracks by storage.likedTracksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by storage.sessionsFlow.collectAsStateWithLifecycle(initialValue = emptyMap())

    var tab by remember { mutableIntStateOf(0) } // 0=搜歌, 1=在听与喜欢, 2=同步歌单
    var keyword by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf<MusicPlatform?>(null) }
    var searchTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }

    var syncedPlaylistTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var isLoadingSynced by remember { mutableStateOf(false) }

    var sendingTrackKey by remember { mutableStateOf<String?>(null) }
    var sendingProgress by remember { mutableFloatStateOf(0f) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    fun doSearch() {
        val q = keyword.trim()
        keyboard?.hide()
        searchJob?.cancel()
        if (q.isBlank()) return
        isSearching = true
        searchTracks = emptyList()
        searchJob = scope.launch {
            MusicSourceRepository.searchProgressive(context, q, platform, limit = 18)
                .catch { isSearching = false }
                .onCompletion { isSearching = false }
                .collect { tracks ->
                    searchTracks = tracks
                }
        }
    }

    LaunchedEffect(Unit) {
        if (searchTracks.isEmpty()) {
            isSearching = true
            searchTracks = runCatching { MusicSourceRepository.fetchGuestRecommendations(context) }
                .getOrDefault(emptyList())
            isSearching = false
        }
    }

    LaunchedEffect(tab, sessions) {
        if (tab == 2 && syncedPlaylistTracks.isEmpty() && sessions.values.any { it.isLoggedIn }) {
            isLoadingSynced = true
            val out = mutableListOf<MusicTrack>()
            for (p in listOf(MusicPlatform.NETEASE, MusicPlatform.QQ)) {
                if (sessions[p.id]?.isLoggedIn == true) {
                    val pls = runCatching { MusicSourceRepository.fetchUserPlaylists(context, p) }.getOrDefault(emptyList())
                    val first = pls.firstOrNull()
                    if (first != null) {
                        out.addAll(runCatching { MusicSourceRepository.fetchPlaylistTracks(context, first) }.getOrDefault(emptyList()))
                    }
                }
            }
            syncedPlaylistTracks = out.distinctBy { it.uniqueKey }
            isLoadingSynced = false
        }
    }

    fun downloadAndSend(track: MusicTrack) {
        if (sendingTrackKey != null) return
        sendingTrackKey = track.uniqueKey
        sendingProgress = 0.05f
        scope.launch {
            val result = MusicSourceRepository.downloadTrackToFile(context, track) { p ->
                sendingProgress = p
            }
            result.onSuccess { file ->
                val durationSec = withContext(Dispatchers.IO) {
                    val fromMeta = (track.durationMs / 1000L).toInt()
                    if (fromMeta > 0) fromMeta else runCatching {
                        val r = MediaMetadataRetriever()
                        try {
                            r.setDataSource(file.absolutePath)
                            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                            (ms / 1000L).toInt().coerceAtLeast(1)
                        } finally {
                            runCatching { r.release() }
                        }
                    }.getOrDefault(1)
                }
                sendingTrackKey = null
                onSendAudioFile(file, durationSec, track.title)
                onDismiss()
            }.onFailure { err ->
                sendingTrackKey = null
                Toast.makeText(context, err.message ?: "音频下载失败，请尝试切换其他平台曲目", Toast.LENGTH_SHORT).show()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (sendingTrackKey == null) onDismiss() },
        sheetState = sheetState,
        contentWindowInsets = { WindowInsets(0) },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    AppIcons.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "发送音乐为音频",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "点击歌曲可试听，点击「发送」自动下载并发送为语音/音频消息",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss, enabled = sendingTrackKey == null) {
                    Icon(AppIcons.Close, contentDescription = "关闭")
                }
            }

            AnimatedVisibility(visible = sendingTrackKey != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "正在下载音频并准备发送 (${(sendingProgress * 100).toInt()}%)...",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LinearProgressIndicator(
                        progress = { sendingProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("搜歌发送", "在听与喜欢", "同步歌单").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = tab == idx,
                        onClick = { tab = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 3),
                        modifier = Modifier.testTag("send_music_tab_$idx")
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }

            if (tab == 0) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    placeholder = { Text("输入歌名 / 歌手...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
                    trailingIcon = {
                        IconButton(
                            onClick = { doSearch() },
                            modifier = Modifier.testTag("send_music_search_btn")
                        ) {
                            Icon(AppIcons.ArrowForward, contentDescription = "搜索", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { doSearch() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("send_music_search_input")
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = platform == null,
                            onClick = {
                                platform = null
                                if (keyword.isNotBlank()) doSearch()
                            },
                            label = { Text("全部") }
                        )
                    }
                    items(MusicPlatform.entries, key = { it.id }) { p ->
                        FilterChip(
                            selected = platform == p,
                            onClick = {
                                platform = p
                                if (keyword.isNotBlank()) doSearch()
                            },
                            label = { Text(p.shortName) }
                        )
                    }
                }
            }

            val displayTracks = when (tab) {
                0 -> searchTracks
                1 -> buildList {
                    playbackState.currentTrack?.let { add(it) }
                    addAll(likedTracks)
                }.distinctBy { it.uniqueKey }
                else -> syncedPlaylistTracks
            }

            val isLoading = (tab == 0 && isSearching) || (tab == 2 && isLoadingSynced)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 380.dp)
            ) {
                when {
                    isLoading -> {
                        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                            AppLoadingIndicator()
                        }
                    }
                    displayTracks.isEmpty() -> {
                        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = when (tab) {
                                    1 -> "暂无播放中或已喜欢的歌曲"
                                    2 -> "请先在「发现 → 音乐」登录音乐账号同步歌单"
                                    else -> "未找到相关曲目"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            items(displayTracks, key = { "sm_${it.uniqueKey}" }) { track ->
                                val isThisSending = sendingTrackKey == track.uniqueKey
                                MusicTrackRow(
                                    track = track,
                                    isCurrent = playbackState.currentTrack?.uniqueKey == track.uniqueKey,
                                    isPlaying = playbackState.isPlaying,
                                    isLiked = false,
                                    downloadProgress = if (isThisSending) sendingProgress else null,
                                    onPlay = {
                                        if (playbackState.currentTrack?.uniqueKey == track.uniqueKey) {
                                            MusicPlayerController.togglePlayPause()
                                        } else {
                                            MusicPlayerController.playTrack(context, track, displayTracks)
                                        }
                                    },
                                    onToggleLike = {},
                                    trailingAction = {
                                        FilledTonalButton(
                                            onClick = { downloadAndSend(track) },
                                            enabled = sendingTrackKey == null,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                            modifier = Modifier.testTag("send_music_item_btn_${track.id}")
                                        ) {
                                            if (isThisSending) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp
                                                )
                                            } else {
                                                Icon(AppIcons.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("发送")
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
