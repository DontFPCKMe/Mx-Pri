package com.juhao.murexide.music

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.icons.AppFilledIcons
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.ui.icons.AutoMirroredIcon
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch

/**
 * 发现页内置音乐中心（唯一全局入口）：
 * - 免登录即可搜索、收听网易云/QQ音乐/酷我/B站曲库并查看同步歌词；
 * - 登录个人账号后自动同步歌单与「我喜欢的音乐」；
 * - 一键开关悬浮播放器与悬浮歌词。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicHubScreen(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val storage = remember { MusicAccountStorage.getInstance(context) }

    LaunchedEffect(Unit) {
        MusicPlayerController.ensureInitialized(context)
    }

    val playbackState by MusicPlayerController.state.collectAsStateWithLifecycle()
    val sessions by storage.sessionsFlow.collectAsStateWithLifecycle(initialValue = emptyMap())
    val localLiked by storage.likedTracksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val localLikedKeys = remember(localLiked) { localLiked.map { it.uniqueKey }.toSet() }

    var activeSection by remember { mutableIntStateOf(0) } // 0=发现搜索, 1=我的歌单, 2=我喜欢
    var searchKeyword by remember { mutableStateOf("") }
    var selectedPlatform by remember { mutableStateOf<MusicPlatform?>(null) }

    var guestTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var searchResults by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var isLoadingGuest by remember { mutableStateOf(false) }

    var playlists by remember { mutableStateOf<List<MusicPlaylist>>(emptyList()) }
    var isLoadingPlaylists by remember { mutableStateOf(false) }
    var openedPlaylist by remember { mutableStateOf<MusicPlaylist?>(null) }
    var playlistTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var isLoadingPlaylistTracks by remember { mutableStateOf(false) }

    var cloudLikedTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var loginDialogPlatform by remember { mutableStateOf<MusicPlatform?>(null) }
    var disconnectConfirmPlatform by remember { mutableStateOf<MusicPlatform?>(null) }

    var downloadingTrackKey by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    fun loadGuestRecommendations() {
        scope.launch {
            isLoadingGuest = true
            guestTracks = runCatching { MusicSourceRepository.fetchGuestRecommendations(context) }
                .getOrDefault(emptyList())
            isLoadingGuest = false
        }
    }

    fun performSearch() {
        val q = searchKeyword.trim()
        keyboard?.hide()
        searchJob?.cancel()
        if (q.isBlank()) {
            hasSearched = false
            isSearching = false
            searchResults = emptyList()
            return
        }
        isSearching = true
        hasSearched = true
        searchResults = emptyList()
        searchJob = scope.launch {
            MusicSourceRepository.searchProgressive(context, q, selectedPlatform, limit = 24)
                .catch { isSearching = false }
                .onCompletion { isSearching = false }
                .collect { tracks ->
                    searchResults = tracks
                }
        }
    }

    fun syncAccountPlaylists() {
        scope.launch {
            isLoadingPlaylists = true
            val all = mutableListOf<MusicPlaylist>()
            val likedCloud = mutableListOf<MusicTrack>()
            for (platform in listOf(MusicPlatform.NETEASE, MusicPlatform.QQ)) {
                if (sessions[platform.id]?.isLoggedIn == true) {
                    val list = runCatching {
                        MusicSourceRepository.fetchUserPlaylists(context, platform)
                    }.getOrDefault(emptyList())
                    all.addAll(list)
                    val likedPl = list.firstOrNull { it.isLikedPlaylist }
                    if (likedPl != null) {
                        val tracks = runCatching {
                            MusicSourceRepository.fetchPlaylistTracks(context, likedPl)
                        }.getOrDefault(emptyList())
                        likedCloud.addAll(tracks)
                    }
                }
            }
            playlists = all
            cloudLikedTracks = likedCloud
            isLoadingPlaylists = false
        }
    }

    LaunchedEffect(Unit) {
        if (guestTracks.isEmpty()) loadGuestRecommendations()
    }

    LaunchedEffect(sessions) {
        if (sessions.values.any { it.isLoggedIn }) {
            syncAccountPlaylists()
        } else {
            playlists = emptyList()
            cloudLikedTracks = emptyList()
        }
    }

    BackHandler(enabled = openedPlaylist != null) {
        openedPlaylist = null
        playlistTracks = emptyList()
    }

    val mergedLikedTracks = remember(localLiked, cloudLikedTracks) {
        (localLiked + cloudLikedTracks).distinctBy { it.uniqueKey }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("music_hub_list"),
        contentPadding = PaddingValues(
            start = 14.dp,
            end = 14.dp,
            top = contentPadding.calculateTopPadding() + 6.dp,
            bottom = contentPadding.calculateBottomPadding() + 96.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. 顶部账号连接 & 悬浮播放器/悬浮歌词控制卡片
        item(key = "music_hub_header") {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = AppIcons.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "多平台云音乐",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "免登录可直接搜索听歌 · 登录同步歌单与喜欢",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { MusicPlayerController.toggleFloatingLyrics(context) },
                            modifier = Modifier.testTag("music_toggle_floating_lyrics_btn")
                        ) {
                            Icon(
                                imageVector = AppIcons.Lyrics,
                                contentDescription = if (playbackState.floatingLyricsEnabled) "关闭悬浮歌词" else "开启悬浮歌词",
                                tint = if (playbackState.floatingLyricsEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        IconButton(
                            onClick = {
                                if (playbackState.currentTrack == null) {
                                    Toast.makeText(context, "请先点播一首歌曲开启悬浮播放器", Toast.LENGTH_SHORT).show()
                                } else {
                                    MusicPlayerController.setFloatingPlayerVisible(!playbackState.floatingPlayerVisible)
                                }
                            },
                            modifier = Modifier.testTag("music_toggle_floating_player_btn")
                        ) {
                            Icon(
                                imageVector = AppIcons.PictureInPictureAlt,
                                contentDescription = "切换悬浮播放器",
                                tint = if (playbackState.floatingPlayerVisible) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MusicPlatform.entries, key = { it.id }) { platform ->
                            val session = sessions[platform.id]
                            val connected = session?.isLoggedIn == true
                            FilterChip(
                                selected = connected,
                                onClick = {
                                    if (connected) {
                                        disconnectConfirmPlatform = platform
                                    } else {
                                        loginDialogPlatform = platform
                                    }
                                },
                                label = {
                                    Text(
                                        text = if (connected) {
                                            "${platform.shortName} · ${session?.nickname?.take(6).orEmpty()}"
                                        } else {
                                            "登录${platform.shortName}"
                                        },
                                        maxLines = 1
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (connected) AppIcons.CheckCircle else AppIcons.Person,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier.testTag("music_account_chip_${platform.id}")
                            )
                        }
                    }

                    // 音质选择快捷栏
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "播放音质",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(MusicQuality.entries, key = { "hub_q_${it.id}" }) { quality ->
                                val selected = playbackState.preferredQuality == quality
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        MusicPlayerController.setAudioQuality(context, quality)
                                        Toast.makeText(context, "已切换为${quality.label}", Toast.LENGTH_SHORT).show()
                                    },
                                    label = {
                                        Text(
                                            text = "${quality.shortLabel} ${quality.badge}",
                                            maxLines = 1
                                        )
                                    },
                                    modifier = Modifier.testTag("music_quality_chip_${quality.id}")
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. 分区切换：发现与搜索 / 我的歌单 / 我喜欢
        item(key = "music_section_tabs") {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val labels = listOf("发现与搜索", "我的歌单", "我喜欢 (${mergedLikedTracks.size})")
                labels.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = activeSection == idx,
                        onClick = {
                            activeSection = idx
                            if (idx != 1) {
                                openedPlaylist = null
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = labels.size),
                        modifier = Modifier.testTag("music_section_tab_$idx")
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // 3. 按当前分区展示内容
        when (activeSection) {
            0 -> {
                item(key = "music_search_box") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = searchKeyword,
                            onValueChange = { searchKeyword = it },
                            placeholder = { Text("搜歌名、歌手或 B 站音乐...") },
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (searchKeyword.isNotEmpty()) {
                                        IconButton(onClick = {
                                            searchKeyword = ""
                                            hasSearched = false
                                            searchResults = emptyList()
                                        }) {
                                            Icon(AppIcons.Close, contentDescription = "清除")
                                        }
                                    }
                                    IconButton(
                                        onClick = { performSearch() },
                                        modifier = Modifier.testTag("music_search_submit_btn")
                                    ) {
                                        Icon(
                                            AppIcons.ArrowForward,
                                            contentDescription = "搜索",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { performSearch() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("music_search_input")
                        )

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "plat_all") {
                                FilterChip(
                                    selected = selectedPlatform == null,
                                    onClick = {
                                        selectedPlatform = null
                                        if (searchKeyword.isNotBlank()) performSearch()
                                    },
                                    label = { Text("全平台") }
                                )
                            }
                            items(MusicPlatform.entries, key = { "plat_${it.id}" }) { plat ->
                                FilterChip(
                                    selected = selectedPlatform == plat,
                                    onClick = {
                                        selectedPlatform = plat
                                        if (searchKeyword.isNotBlank()) performSearch()
                                    },
                                    label = { Text(plat.shortName) }
                                )
                            }
                        }
                    }
                }

                val showingList = if (hasSearched) searchResults else guestTracks
                val loadingNow = if (hasSearched) isSearching else isLoadingGuest

                if (loadingNow && showingList.isEmpty()) {
                    item(key = "music_search_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AppLoadingIndicator()
                        }
                    }
                } else if (showingList.isEmpty()) {
                    item(key = "music_search_empty") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    AppIcons.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = if (hasSearched) "未找到相关曲目，可切换平台试试" else "暂无推荐曲目",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilledTonalButton(onClick = {
                                    if (hasSearched) performSearch() else loadGuestRecommendations()
                                }) {
                                    Text("重新加载")
                                }
                            }
                        }
                    }
                } else {
                    item(key = "music_list_label") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (hasSearched) {
                                        if (isSearching) "搜索结果 (${showingList.size}) · 正在补全..." else "搜索结果 (${showingList.size})"
                                    } else {
                                        "免登录热歌推荐"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    MusicPlayerController.playTrack(context, showingList.first(), showingList)
                                }) {
                                    Icon(AppIcons.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(2.dp))
                                    Text("播放全部")
                                }
                            }
                            if (loadingNow) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    items(showingList, key = { "search_${it.uniqueKey}" }) { track ->
                        MusicTrackRow(
                            track = track,
                            isCurrent = playbackState.currentTrack?.uniqueKey == track.uniqueKey,
                            isPlaying = playbackState.isPlaying,
                            isLiked = track.uniqueKey in localLikedKeys,
                            downloadProgress = if (downloadingTrackKey == track.uniqueKey) downloadProgress else null,
                            onPlay = {
                                if (playbackState.currentTrack?.uniqueKey == track.uniqueKey) {
                                    MusicPlayerController.togglePlayPause()
                                } else {
                                    MusicPlayerController.playTrack(context, track, showingList)
                                }
                            },
                            onToggleLike = {
                                scope.launch {
                                    val liked = storage.toggleLikedTrack(track)
                                    Toast.makeText(context, if (liked) "已加入我喜欢" else "已取消喜欢", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onDownload = {
                                if (downloadingTrackKey == null) {
                                    downloadingTrackKey = track.uniqueKey
                                    downloadProgress = 0.05f
                                    scope.launch {
                                        val res = MusicSourceRepository.downloadTrackToFile(context, track) { p ->
                                            downloadProgress = p
                                        }
                                        downloadingTrackKey = null
                                        res.onSuccess { file ->
                                            Toast.makeText(context, "已缓存音频：${file.name}", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, err.message ?: "下载失败", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }

            1 -> {
                val activePl = openedPlaylist
                if (activePl != null) {
                    item(key = "opened_playlist_header") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { openedPlaylist = null }) {
                                    AutoMirroredIcon(AppIcons.ArrowBack, contentDescription = "返回歌单列表")
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activePl.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${activePl.platform.shortName} · ${playlistTracks.size} 首",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (playlistTracks.isNotEmpty()) {
                                    FilledTonalButton(onClick = {
                                        MusicPlayerController.playTrack(context, playlistTracks.first(), playlistTracks)
                                    }) {
                                        Text("播放全部")
                                    }
                                }
                            }
                        }
                    }
                    if (isLoadingPlaylistTracks) {
                        item(key = "pl_tracks_loading") {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center
                            ) { AppLoadingIndicator() }
                        }
                    } else {
                        items(playlistTracks, key = { "pl_${it.uniqueKey}" }) { track ->
                            MusicTrackRow(
                                track = track,
                                isCurrent = playbackState.currentTrack?.uniqueKey == track.uniqueKey,
                                isPlaying = playbackState.isPlaying,
                                isLiked = track.uniqueKey in localLikedKeys,
                                downloadProgress = if (downloadingTrackKey == track.uniqueKey) downloadProgress else null,
                                onPlay = { MusicPlayerController.playTrack(context, track, playlistTracks) },
                                onToggleLike = { scope.launch { storage.toggleLikedTrack(track) } },
                                onDownload = {
                                    if (downloadingTrackKey == null) {
                                        downloadingTrackKey = track.uniqueKey
                                        downloadProgress = 0.05f
                                        scope.launch {
                                            val res = MusicSourceRepository.downloadTrackToFile(context, track) { p ->
                                                downloadProgress = p
                                            }
                                            downloadingTrackKey = null
                                            res.onSuccess {
                                                Toast.makeText(context, "已缓存到本地", Toast.LENGTH_SHORT).show()
                                            }.onFailure {
                                                Toast.makeText(context, it.message ?: "下载失败", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                } else {
                    if (isLoadingPlaylists) {
                        item(key = "pl_loading") {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center
                            ) { AppLoadingIndicator() }
                        }
                    } else if (playlists.isEmpty()) {
                        item(key = "pl_empty") {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        AppIcons.QueueMusic,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                    Text(
                                        text = "登录音乐账号即可同步个人歌单",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "支持网易云音乐、QQ音乐账号网页登录或 Cookie 导入；不登录也可在「发现与搜索」直接畅听。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(onClick = { loginDialogPlatform = MusicPlatform.NETEASE }) {
                                            Text("登录网易云")
                                        }
                                        FilledTonalButton(onClick = { loginDialogPlatform = MusicPlatform.QQ }) {
                                            Text("登录QQ音乐")
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        item(key = "pl_sync_bar") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "已同步歌单 (${playlists.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { syncAccountPlaylists() }) {
                                    Icon(AppIcons.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("刷新同步")
                                }
                            }
                        }
                        items(playlists, key = { "${it.platformId}_${it.id}" }) { pl ->
                            Surface(
                                onClick = {
                                    openedPlaylist = pl
                                    isLoadingPlaylistTracks = true
                                    scope.launch {
                                        playlistTracks = runCatching {
                                            MusicSourceRepository.fetchPlaylistTracks(context, pl)
                                        }.getOrDefault(emptyList())
                                        isLoadingPlaylistTracks = false
                                    }
                                },
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (pl.coverUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = pl.coverUrl,
                                                contentDescription = pl.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(AppIcons.Album, contentDescription = null)
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pl.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${pl.platform.shortName} · ${pl.trackCount} 首",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        AppIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                if (mergedLikedTracks.isEmpty()) {
                    item(key = "liked_empty") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    AppIcons.Favorite,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text("还没有收藏的歌曲", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "点击歌曲右侧爱心收藏，或登录音乐账号自动同步「我喜欢的音乐」",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    item(key = "liked_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "我喜欢的音乐 (${mergedLikedTracks.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                MusicPlayerController.playTrack(context, mergedLikedTracks.first(), mergedLikedTracks)
                            }) {
                                Icon(AppIcons.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("播放全部")
                            }
                        }
                    }
                    items(mergedLikedTracks, key = { "liked_${it.uniqueKey}" }) { track ->
                        MusicTrackRow(
                            track = track,
                            isCurrent = playbackState.currentTrack?.uniqueKey == track.uniqueKey,
                            isPlaying = playbackState.isPlaying,
                            isLiked = true,
                            downloadProgress = if (downloadingTrackKey == track.uniqueKey) downloadProgress else null,
                            onPlay = { MusicPlayerController.playTrack(context, track, mergedLikedTracks) },
                            onToggleLike = { scope.launch { storage.toggleLikedTrack(track) } },
                            onDownload = {
                                if (downloadingTrackKey == null) {
                                    downloadingTrackKey = track.uniqueKey
                                    downloadProgress = 0.05f
                                    scope.launch {
                                        val res = MusicSourceRepository.downloadTrackToFile(context, track) { p ->
                                            downloadProgress = p
                                        }
                                        downloadingTrackKey = null
                                        res.onSuccess {
                                            Toast.makeText(context, "已缓存到本地", Toast.LENGTH_SHORT).show()
                                        }.onFailure {
                                            Toast.makeText(context, it.message ?: "下载失败", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    loginDialogPlatform?.let { plat ->
        MusicLoginDialog(
            platform = plat,
            onDismiss = { loginDialogPlatform = null },
            onLoggedIn = {
                loginDialogPlatform = null
                syncAccountPlaylists()
            }
        )
    }

    disconnectConfirmPlatform?.let { plat ->
        val session = sessions[plat.id]
        AlertDialog(
            onDismissRequest = { disconnectConfirmPlatform = null },
            title = { Text("${plat.displayName}账号") },
            text = { Text("当前已登录：${session?.nickname.orEmpty()}。你可以立即重新同步歌单，或退出该平台音乐账号。") },
            confirmButton = {
                TextButton(onClick = {
                    disconnectConfirmPlatform = null
                    syncAccountPlaylists()
                    Toast.makeText(context, "正在重新同步歌单...", Toast.LENGTH_SHORT).show()
                }) { Text("重新同步") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        disconnectConfirmPlatform = null
                        scope.launch {
                            storage.removeSession(plat)
                            Toast.makeText(context, "已退出 ${plat.displayName}", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text("退出账号", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { disconnectConfirmPlatform = null }) {
                        Text("关闭")
                    }
                }
            }
        )
    }
}

@Composable
internal fun MusicTrackRow(
    track: MusicTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isLiked: Boolean,
    downloadProgress: Float?,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onDownload: (() -> Unit)? = null,
    trailingAction: (@Composable () -> Unit)? = null
) {
    val containerColor by animateColorAsState(
        targetValue = if (isCurrent) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        label = "track_row_bg"
    )
    Surface(
        onClick = onPlay,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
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
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    if (isCurrent) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.35f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) AppIcons.GraphicEq else AppIcons.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = track.platform.shortName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                        Text(
                            text = buildString {
                                append(track.artist.ifBlank { "未知歌手" })
                                if (track.durationMs > 0) {
                                    val sec = track.durationMs / 1000
                                    append(" · %d:%02d".format(sec / 60, sec % 60))
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (trailingAction != null) {
                    trailingAction()
                } else {
                    IconButton(onClick = onToggleLike) {
                        Icon(
                            imageVector = if (isLiked) AppFilledIcons.Favorite else AppIcons.Favorite,
                            contentDescription = if (isLiked) "取消喜欢" else "喜欢",
                            tint = if (isLiked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (onDownload != null) {
                        IconButton(
                            onClick = onDownload,
                            enabled = downloadProgress == null
                        ) {
                            if (downloadProgress != null) {
                                CircularProgressIndicator(
                                    progress = { downloadProgress },
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = AppIcons.Download,
                                    contentDescription = "缓存音频",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(visible = downloadProgress != null) {
                LinearProgressIndicator(
                    progress = { downloadProgress ?: 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                )
            }
        }
    }
}
