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
import kotlin.random.Random

/**
 * 全局音乐播放引擎（基于 Media3 ExoPlayer）：
 * 支持跨页面持续播放、自动携带平台 Referer/UA、同步逐行歌词高亮、悬浮播放器与悬浮歌词联动。
 */
object MusicPlayerController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(MusicPlaybackState())
    val state: StateFlow<MusicPlaybackState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var exoPlayer: ExoPlayer? = null
    private var progressJob: Job? = null
    private var loadJob: Job? = null
    private var prefsInitialized = false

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
        }
    }

    @OptIn(UnstableApi::class)
    private fun getOrCreatePlayer(context: Context, referer: String): ExoPlayer {
        val existing = exoPlayer
        if (existing != null && referer.isBlank()) return existing
        if (existing != null) {
            existing.release()
            exoPlayer = null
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
        return ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { player ->
                player.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        _state.update { it.copy(isPlaying = isPlaying) }
                        if (isPlaying) startProgressTicker() else stopProgressTicker()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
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
                        _state.update {
                            it.copy(
                                isLoading = false,
                                isPlaying = false,
                                errorMessage = "播放出错，可尝试切换下一首或换源"
                            )
                        }
                    }
                })
                exoPlayer = player
            }
    }

    fun playTrack(context: Context, track: MusicTrack, queue: List<MusicTrack> = emptyList()) {
        ensureInitialized(context)
        val ctx = context.applicationContext
        val effectiveQueue = if (queue.isNotEmpty()) queue else {
            val cur = _state.value.queue
            if (cur.any { it.uniqueKey == track.uniqueKey }) cur else listOf(track) + cur.take(49)
        }
        val idx = effectiveQueue.indexOfFirst { it.uniqueKey == track.uniqueKey }.coerceAtLeast(0)

        _state.update {
            it.copy(
                currentTrack = track,
                queue = effectiveQueue,
                currentIndex = idx,
                isLoading = true,
                isPlaying = false,
                positionMs = 0L,
                durationMs = track.durationMs,
                lyrics = emptyList(),
                activeLyricIndex = -1,
                floatingPlayerVisible = true,
                errorMessage = null
            )
        }

        loadJob?.cancel()
        loadJob = scope.launch {
            // 并行加载歌词
            launch {
                val parsedLyrics = runCatching { MusicSourceRepository.fetchLyrics(ctx, track) }
                    .getOrDefault(emptyList())
                if (_state.value.currentTrack?.uniqueKey == track.uniqueKey) {
                    _state.update { it.copy(lyrics = parsedLyrics) }
                }
            }

            val resolved = MusicSourceRepository.resolvePlayableStream(ctx, track)
            if (_state.value.currentTrack?.uniqueKey != track.uniqueKey) return@launch
            if (resolved == null) {
                _state.update {
                    it.copy(
                        isLoading = false,
                        isPlaying = false,
                        errorMessage = "暂未获取到《${track.title}》的可播音频源"
                    )
                }
                return@launch
            }
            val (streamUrl, referer) = resolved
            val player = getOrCreatePlayer(ctx, referer)
            player.setMediaItem(MediaItem.fromUri(Uri.parse(streamUrl)))
            player.prepare()
            player.playWhenReady = true
            _state.update {
                it.copy(
                    currentTrack = track.copy(streamUrl = streamUrl, referer = referer)
                )
            }
        }
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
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
        _state.update { it.copy(floatingPlayerVisible = visible) }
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
        loadJob?.cancel()
        stopProgressTicker()
        exoPlayer?.pause()
        _state.update { it.copy(isPlaying = false, floatingPlayerVisible = false) }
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
