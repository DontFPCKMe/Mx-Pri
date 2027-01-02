package com.juhao.murexide.music

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * 全局音乐播放引擎（基于 Media3 ExoPlayer）：
 * - 单调递增 playRequestToken + 切歌立即清空旧音轨，彻底根除“显示歌曲与实际播放音频不一致”；
 * - 支持实时音质切换并自动回到当前进度继续播放；
 * - 管理悬浮小窗三态（迷你小窗 / 贴边隐藏 / 展开悬浮窗）与悬浮歌词联动。
 */
object MusicPlayerController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(MusicPlaybackState())
    val state: StateFlow<MusicPlaybackState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var exoPlayer: ExoPlayer? = null
    private var currentPlayerReferer: String? = null
    private var loadedTrackKey: String? = null
    private var progressJob: Job? = null
    private var loadJob: Job? = null
    private var prefsInitialized = false
    private val playRequestToken = AtomicLong(0L)

    fun ensureInitialized(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (!prefsInitialized) {
            prefsInitialized = true
            val storage = MusicAccountStorage.getInstance(ctx)
            scope.launch {
                storage.floatingLyricsEnabledFlow.collect { enabled ->
                    _state.update { it.copy(floatingLyricsEnabled = enabled) }
                }
            }
            scope.launch {
                storage.floatingLyricsLockedFlow.collect { locked ->
                    _state.update { it.copy(floatingLyricsLocked = locked) }
                }
            }
            scope.launch {
                storage.preferredQualityFlow.collect { quality ->
                    _state.update { it.copy(preferredQuality = quality) }
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun getOrCreatePlayer(context: Context, referer: String): ExoPlayer {
        val existing = exoPlayer
        if (existing != null && currentPlayerReferer == referer) return existing
        if (existing != null) {
            existing.release()
            exoPlayer = null
            loadedTrackKey = null
        }
        val headers = buildMap {
            put(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            )
            if (referer.isNotBlank()) put("Referer", referer)
        }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        currentPlayerReferer = referer
        return ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { player ->
                player.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (loadedTrackKey != _state.value.currentTrack?.uniqueKey) return
                        _state.update { it.copy(isPlaying = isPlaying) }
                        if (isPlaying) startProgressTicker() else stopProgressTicker()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (loadedTrackKey != _state.value.currentTrack?.uniqueKey) return
                        when (playbackState) {
                            Player.STATE_READY -> {
                                val dur = player.duration.takeIf { it > 0L }
                                    ?: _state.value.currentTrack?.durationMs ?: 0L
                                _state.update {
                                    it.copy(isLoading = false, durationMs = dur, errorMessage = null)
                                }
                            }
                            Player.STATE_BUFFERING -> {
                                _state.update { it.copy(isLoading = true) }
                            }
                            Player.STATE_ENDED -> {
                                handleTrackEnded()
                            }
                            else -> Unit
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (loadedTrackKey != _state.value.currentTrack?.uniqueKey) return
                        _state.update {
                            it.copy(
                                isLoading = false,
                                isPlaying = false,
                                errorMessage = "播放出错，可尝试切换音质或下一首"
                            )
                        }
                    }
                })
                exoPlayer = player
            }
    }

    fun playTrack(
        context: Context,
        track: MusicTrack,
        queue: List<MusicTrack> = emptyList(),
        seekToPositionMs: Long = 0L,
        qualityOverride: MusicQuality? = null
    ) {
        ensureInitialized(context)
        val ctx = context.applicationContext
        val effectiveQueue = if (queue.isNotEmpty()) queue else {
            val cur = _state.value.queue
            if (cur.any { it.uniqueKey == track.uniqueKey }) cur else listOf(track) + cur.take(49)
        }
        val idx = effectiveQueue.indexOfFirst { it.uniqueKey == track.uniqueKey }.coerceAtLeast(0)
        val requestToken = playRequestToken.incrementAndGet()

        // 切歌瞬间立即停止并清空旧音轨，彻底防止“旧歌继续响、界面已变新歌”
        loadJob?.cancel()
        stopProgressTicker()
        exoPlayer?.let { player ->
            player.playWhenReady = false
            player.stop()
            player.clearMediaItems()
        }
        loadedTrackKey = null

        val cleanTrack = track.copy(streamUrl = "")
        val keepExistingLyrics = _state.value.currentTrack?.uniqueKey == track.uniqueKey &&
            _state.value.lyrics.isNotEmpty()

        _state.update { st ->
            st.copy(
                currentTrack = cleanTrack,
                queue = effectiveQueue,
                currentIndex = idx,
                isLoading = true,
                isPlaying = false,
                positionMs = seekToPositionMs,
                durationMs = track.durationMs,
                actualQualityLabel = "",
                resolvedSourceName = "",
                lyrics = if (keepExistingLyrics) st.lyrics else emptyList(),
                activeLyricIndex = if (keepExistingLyrics) st.activeLyricIndex else -1,
                floatingPlayerVisible = true,
                floatingWindowMode = if (!st.floatingPlayerVisible) {
                    FloatingMusicWindowMode.MINI
                } else {
                    st.floatingWindowMode
                },
                errorMessage = null
            )
        }

        loadJob = scope.launch {
            // 并行加载歌词（仅在切新歌时加载）
            if (!keepExistingLyrics) {
                launch {
                    val parsedLyrics = runCatching { MusicSourceRepository.fetchLyrics(ctx, cleanTrack) }
                        .getOrDefault(emptyList())
                    if (playRequestToken.get() == requestToken &&
                        _state.value.currentTrack?.uniqueKey == cleanTrack.uniqueKey
                    ) {
                        _state.update { it.copy(lyrics = parsedLyrics) }
                    }
                }
            }

            val quality = qualityOverride ?: _state.value.preferredQuality
            val resolved = MusicSourceRepository.resolvePlayableStream(ctx, cleanTrack, quality)
            if (playRequestToken.get() != requestToken ||
                _state.value.currentTrack?.uniqueKey != cleanTrack.uniqueKey
            ) {
                return@launch
            }
            if (resolved == null) {
                loadedTrackKey = null
                _state.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        errorMessage = "未找到《${cleanTrack.title}》匹配的完整音源"
                    )
                }
                return@launch
            }

            val referer = resolved.referer.orEmpty()
            val player = getOrCreatePlayer(ctx, referer)
            if (playRequestToken.get() != requestToken) return@launch

            loadedTrackKey = cleanTrack.uniqueKey
            player.setMediaItem(MediaItem.fromUri(Uri.parse(resolved.url)))
            player.prepare()
            if (seekToPositionMs > 0L) {
                player.seekTo(seekToPositionMs)
            }
            player.playWhenReady = true

            _state.update {
                it.copy(
                    currentTrack = cleanTrack.copy(streamUrl = resolved.url, referer = referer),
                    actualQualityLabel = resolved.actualQualityLabel.ifBlank { quality.shortLabel },
                    resolvedSourceName = resolved.sourcePlatform?.shortName ?: cleanTrack.platform.shortName,
                    errorMessage = null
                )
            }
        }
    }

    /** 切换偏好音质；若当前有播放曲目，立即按新音质无缝重载并回到原进度 */
    fun setAudioQuality(context: Context, quality: MusicQuality) {
        ensureInitialized(context)
        val ctx = context.applicationContext
        val previous = _state.value.preferredQuality
        _state.update { it.copy(preferredQuality = quality) }
        scope.launch {
            MusicAccountStorage.getInstance(ctx).setPreferredQuality(quality)
        }
        val activeTrack = _state.value.currentTrack
        if (activeTrack != null && previous != quality) {
            val resumePos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _state.value.positionMs
            playTrack(
                context = ctx,
                track = activeTrack,
                queue = _state.value.queue,
                seekToPositionMs = resumePos,
                qualityOverride = quality
            )
        }
    }

    fun togglePlayPause() {
        val st = _state.value
        val currentTrack = st.currentTrack ?: return
        val player = exoPlayer
        // 若播放器尚未加载当前显示曲目（例如上次解析失败），重新按当前曲目拉流，杜绝播放错歌
        if (player == null || loadedTrackKey != currentTrack.uniqueKey) {
            val ctx = appContext ?: return
            playTrack(ctx, currentTrack, st.queue, seekToPositionMs = st.positionMs)
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0)
            }
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = exoPlayer ?: return
        if (loadedTrackKey != _state.value.currentTrack?.uniqueKey) return
        val clamped = positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        updatePositionAndLyric(clamped)
    }

    fun playNext() {
        val ctx = appContext ?: return
        val st = _state.value
        if (st.queue.isEmpty()) return
        val nextIdx = when (st.playbackMode) {
            MusicPlaybackMode.SHUFFLE -> if (st.queue.size > 1) Random.nextInt(st.queue.size) else 0
            else -> (st.currentIndex + 1) % st.queue.size
        }
        playTrack(ctx, st.queue[nextIdx], st.queue)
    }

    fun playPrevious() {
        val ctx = appContext ?: return
        val st = _state.value
        if (st.queue.isEmpty()) return
        val prevIdx = if (st.currentIndex > 0) st.currentIndex - 1 else st.queue.lastIndex
        playTrack(ctx, st.queue[prevIdx], st.queue)
    }

    fun cyclePlaybackMode() {
        _state.update { st ->
            val next = when (st.playbackMode) {
                MusicPlaybackMode.LIST_LOOP -> MusicPlaybackMode.SINGLE_LOOP
                MusicPlaybackMode.SINGLE_LOOP -> MusicPlaybackMode.SHUFFLE
                MusicPlaybackMode.SHUFFLE -> MusicPlaybackMode.LIST_LOOP
            }
            st.copy(playbackMode = next)
        }
    }

    fun setFloatingPlayerVisible(visible: Boolean) {
        _state.update {
            it.copy(
                floatingPlayerVisible = visible,
                floatingWindowMode = if (visible && it.floatingWindowMode == FloatingMusicWindowMode.EDGE_DOCKED) {
                    FloatingMusicWindowMode.MINI
                } else {
                    it.floatingWindowMode
                }
            )
        }
    }

    fun setFloatingWindowMode(mode: FloatingMusicWindowMode) {
        _state.update { it.copy(floatingWindowMode = mode, floatingPlayerVisible = true) }
    }

    fun toggleFloatingLyrics(context: Context) {
        val next = !_state.value.floatingLyricsEnabled
        _state.update { it.copy(floatingLyricsEnabled = next) }
        scope.launch {
            MusicAccountStorage.getInstance(context).setFloatingLyricsEnabled(next)
        }
    }

    fun toggleFloatingLyricsLock(context: Context) {
        val next = !_state.value.floatingLyricsLocked
        _state.update { it.copy(floatingLyricsLocked = next) }
        scope.launch {
            MusicAccountStorage.getInstance(context).setFloatingLyricsLocked(next)
        }
    }

    fun stopAndHide() {
        playRequestToken.incrementAndGet()
        loadJob?.cancel()
        stopProgressTicker()
        exoPlayer?.let {
            it.playWhenReady = false
            it.pause()
        }
        _state.update {
            it.copy(
                isPlaying = false,
                isLoading = false,
                floatingPlayerVisible = false,
                floatingWindowMode = FloatingMusicWindowMode.MINI
            )
        }
    }

    private fun handleTrackEnded() {
        val st = _state.value
        if (st.playbackMode == MusicPlaybackMode.SINGLE_LOOP) {
            exoPlayer?.seekTo(0)
            exoPlayer?.play()
        } else if (st.queue.size > 1) {
            playNext()
        } else {
            _state.update { it.copy(isPlaying = false) }
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val player = exoPlayer ?: break
                if (loadedTrackKey != _state.value.currentTrack?.uniqueKey) break
                val pos = player.currentPosition.coerceAtLeast(0L)
                updatePositionAndLyric(pos)
                delay(220L)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun updatePositionAndLyric(positionMs: Long) {
        _state.update { st ->
            val idx = findActiveLyricIndex(st.lyrics, positionMs)
            st.copy(positionMs = positionMs, activeLyricIndex = idx)
        }
    }

    private fun findActiveLyricIndex(lyrics: List<LrcLine>, positionMs: Long): Int {
        if (lyrics.isEmpty()) return -1
        var lo = 0
        var hi = lyrics.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lyrics[mid].timeMs <= positionMs + 120L) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return ans
    }
}
