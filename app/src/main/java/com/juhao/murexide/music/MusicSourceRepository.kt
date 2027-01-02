package com.juhao.murexide.music

import android.content.Context
import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * 多平台音乐数据源仓库（参考 QPlayer 多音源 + Cookie 账号同步架构）：
 * - 快速并发 + 流式返回搜索，配合内存缓存与单平台超时隔离，杜绝慢源卡死；
 * - 支持多档音质选择（标准 128k / 极高 320k / 无损 FLAC / Hi-Res 母带）与自动降级；
 * - 严格跨源曲名+歌手+时长校验，杜绝播放音频与显示歌曲不一致。
 */
object MusicSourceRepository {
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private const val SEARCH_CACHE_TTL_MS = 5 * 60_000L
    private const val SEARCH_PLATFORM_TIMEOUT_MS = 3_200L

    private data class CachedSearchEntry(
        val timestampMs: Long,
        val results: List<MusicTrack>
    )

    private val searchCache = ConcurrentHashMap<String, CachedSearchEntry>()

    private val httpClient by lazy {
        NetworkClient.okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 专用于搜歌的快速客户端，单次请求超时严格控制在 3.5 秒以内 */
    private val searchHttpClient by lazy {
        NetworkClient.okHttpClient.newBuilder()
            .connectTimeout(2200, TimeUnit.MILLISECONDS)
            .readTimeout(3000, TimeUnit.MILLISECONDS)
            .callTimeout(3500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /**
     * 流式多平台搜索：最快的平台返回即刻刷新 UI（通常 300~600ms 出结果），
     * 其余平台陆续补全并去重交错合并，不会因单个平台卡顿拖慢整体搜索。
     */
    fun searchProgressive(
        context: Context,
        keyword: String,
        platform: MusicPlatform? = null,
        limit: Int = 20
    ): Flow<List<MusicTrack>> = channelFlow {
        val query = keyword.trim()
        if (query.isBlank()) {
            send(emptyList())
            return@channelFlow
        }
        val cacheKey = "${platform?.id ?: "all"}:${query.lowercase(Locale.ROOT)}:$limit"
        val cached = searchCache[cacheKey]
        val now = System.currentTimeMillis()
        if (cached != null && now - cached.timestampMs < SEARCH_CACHE_TTL_MS) {
            send(cached.results)
            return@channelFlow
        }

        val storage = MusicAccountStorage.getInstance(context)
        if (platform != null) {
            val cookie = storage.getSession(platform)?.cookie.orEmpty()
            val single = withTimeoutOrNull(SEARCH_PLATFORM_TIMEOUT_MS) {
                runCatching { searchSinglePlatform(query, platform, cookie, limit, searchHttpClient) }
                    .getOrDefault(emptyList())
            }.orEmpty()
            if (single.isNotEmpty()) putSearchCache(cacheKey, single)
            send(single)
            return@channelFlow
        }

        val sessions = runCatching { storage.getSession(MusicPlatform.NETEASE) to storage.getSession(MusicPlatform.QQ) }
            .getOrDefault(null to null)
        val neteaseCookie = sessions.first?.cookie.orEmpty()
        val qqCookie = sessions.second?.cookie.orEmpty()

        val platformResults = LinkedHashMap<MusicPlatform, List<MusicTrack>>()
        val mergeLock = Mutex()
        val priorityOrder = listOf(
            MusicPlatform.NETEASE,
            MusicPlatform.KUWO,
            MusicPlatform.QQ,
            MusicPlatform.BILIBILI
        )

        suspend fun publishMerged() {
            val merged = mergeLock.withLock {
                val ordered = priorityOrder.mapNotNull { platformResults[it] }.filter { it.isNotEmpty() }
                interleave(ordered).distinctBy { it.uniqueKey }
            }
            send(merged)
        }

        coroutineScope {
            val tasks = listOf(
                MusicPlatform.NETEASE to suspend { searchNetease(query, neteaseCookie, 12, searchHttpClient) },
                MusicPlatform.KUWO to suspend { searchKuwo(query, 10, searchHttpClient) },
                MusicPlatform.QQ to suspend { searchQq(query, qqCookie, 10, searchHttpClient) },
                MusicPlatform.BILIBILI to suspend { searchBilibili(query, 6, searchHttpClient) }
            )
            tasks.forEach { (plat, fetcher) ->
                launch {
                    val items = withTimeoutOrNull(SEARCH_PLATFORM_TIMEOUT_MS) {
                        runCatching { fetcher() }.getOrDefault(emptyList())
                    }.orEmpty()
                    if (items.isNotEmpty()) {
                        mergeLock.withLock { platformResults[plat] = items }
                        publishMerged()
                    }
                }
            }
        }

        val finalMerged = mergeLock.withLock {
            val ordered = priorityOrder.mapNotNull { platformResults[it] }.filter { it.isNotEmpty() }
            interleave(ordered).distinctBy { it.uniqueKey }
        }
        if (finalMerged.isNotEmpty()) {
            putSearchCache(cacheKey, finalMerged)
        }
        send(finalMerged)
    }.flowOn(Dispatchers.IO)

    /** 多平台联合或单平台搜索（带超时与缓存） */
    suspend fun search(
        context: Context,
        keyword: String,
        platform: MusicPlatform? = null,
        limit: Int = 20
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val query = keyword.trim()
        if (query.isBlank()) return@withContext emptyList()
        val cacheKey = "${platform?.id ?: "all"}:${query.lowercase(Locale.ROOT)}:$limit"
        val cached = searchCache[cacheKey]
        if (cached != null && System.currentTimeMillis() - cached.timestampMs < SEARCH_CACHE_TTL_MS) {
            return@withContext cached.results
        }
        val storage = MusicAccountStorage.getInstance(context)
        if (platform != null) {
            val cookie = storage.getSession(platform)?.cookie.orEmpty()
            val single = withTimeoutOrNull(SEARCH_PLATFORM_TIMEOUT_MS) {
                runCatching { searchSinglePlatform(query, platform, cookie, limit, searchHttpClient) }
                    .getOrDefault(emptyList())
            }.orEmpty()
            if (single.isNotEmpty()) putSearchCache(cacheKey, single)
            return@withContext single
        }
        val merged = coroutineScope {
            val netease = async {
                withTimeoutOrNull(SEARCH_PLATFORM_TIMEOUT_MS) {
                    runCatching {
                        searchNetease(query, storage.getSession(MusicPlatform.NETEASE)?.cookie.orEmpty(), 12, searchHttpClient)
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val kuwo = async {
                withTimeoutOrNull(SEARCH_PLATFORM_TIMEOUT_MS) {
                    runCatching { searchKuwo(query, 10, searchHttpClient) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val qq = async {
                withTimeoutOrNull(SEARCH_PLATFORM_TIMEOUT_MS) {
                    runCatching {
                        searchQq(query, storage.getSession(MusicPlatform.QQ)?.cookie.orEmpty(), 10, searchHttpClient)
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val bili = async {
                withTimeoutOrNull(SEARCH_PLATFORM_TIMEOUT_MS) {
                    runCatching { searchBilibili(query, 6, searchHttpClient) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            interleave(listOf(netease.await(), kuwo.await(), qq.await(), bili.await()))
                .distinctBy { it.uniqueKey }
        }
        if (merged.isNotEmpty()) putSearchCache(cacheKey, merged)
        merged
    }

    private fun putSearchCache(key: String, results: List<MusicTrack>) {
        if (searchCache.size > 48) {
            val oldest = searchCache.entries.minByOrNull { it.value.timestampMs }?.key
            if (oldest != null) searchCache.remove(oldest)
        }
        searchCache[key] = CachedSearchEntry(System.currentTimeMillis(), results)
    }

    private fun searchSinglePlatform(
        query: String,
        platform: MusicPlatform,
        cookie: String,
        limit: Int,
        client: OkHttpClient = searchHttpClient
    ): List<MusicTrack> = when (platform) {
        MusicPlatform.NETEASE -> searchNetease(query, cookie, limit, client)
        MusicPlatform.QQ -> searchQq(query, cookie, limit, client)
        MusicPlatform.KUWO -> searchKuwo(query, limit, client)
        MusicPlatform.BILIBILI -> searchBilibili(query, limit, client)
    }

    /** 免登录热歌推荐榜（网易云热歌榜 + 飙升榜） */
    suspend fun fetchGuestRecommendations(context: Context): List<MusicTrack> = withContext(Dispatchers.IO) {
        val cookie = MusicAccountStorage.getInstance(context).getSession(MusicPlatform.NETEASE)?.cookie.orEmpty()
        val hot = withTimeoutOrNull(4500L) { fetchNeteasePlaylistTracks("3778678", cookie, limit = 30) }.orEmpty()
        if (hot.isNotEmpty()) return@withContext hot
        val soar = withTimeoutOrNull(4500L) { fetchNeteasePlaylistTracks("19723756", cookie, limit = 30) }.orEmpty()
        if (soar.isNotEmpty()) return@withContext soar
        withTimeoutOrNull(3500L) { searchKuwo("热歌", 20, searchHttpClient) }.orEmpty()
    }

    /** 验证 Cookie 并获取平台账号资料（用于 WebView 登录后同步资料） */
    suspend fun fetchAccountProfile(
        platform: MusicPlatform,
        cookie: String
    ): MusicAccountSession? = withContext(Dispatchers.IO) {
        val cleanCookie = cookie.trim()
        if (cleanCookie.isBlank()) return@withContext null
        when (platform) {
            MusicPlatform.NETEASE -> {
                val json = getJson(
                    url = "https://music.163.com/api/nuser/account/get",
                    referer = MusicPlatform.NETEASE.defaultReferer,
                    cookie = cleanCookie
                )
                val profile = json?.optJSONObject("profile")
                val account = json?.optJSONObject("account")
                val uid = profile?.optString("userId")?.takeIf { it.isNotBlank() }
                    ?: account?.optString("id")?.takeIf { it.isNotBlank() && it != "0" }
                if (uid != null) {
                    MusicAccountSession(
                        platformId = platform.id,
                        cookie = cleanCookie,
                        userId = uid,
                        nickname = profile?.optString("nickname").orEmpty().ifBlank { "网易云用户" },
                        avatarUrl = normalizeHttps(profile?.optString("avatarUrl"))
                    )
                } else if (cleanCookie.contains("MUSIC_U=")) {
                    MusicAccountSession(
                        platformId = platform.id,
                        cookie = cleanCookie,
                        nickname = "网易云已登录"
                    )
                } else null
            }

            MusicPlatform.QQ -> {
                val uin = extractCookieValue(cleanCookie, "uin")
                    ?.removePrefix("o")?.trimStart('0')
                    ?: extractCookieValue(cleanCookie, "wxuin")
                    ?: ""
                if (uin.isNotBlank() || cleanCookie.contains("qm_keyst=")) {
                    MusicAccountSession(
                        platformId = platform.id,
                        cookie = cleanCookie,
                        userId = uin,
                        nickname = if (uin.isNotBlank()) "QQ音乐 ($uin)" else "QQ音乐已登录"
                    )
                } else null
            }

            MusicPlatform.BILIBILI -> {
                val json = getJson(
                    url = "https://api.bilibili.com/x/web-interface/nav",
                    referer = MusicPlatform.BILIBILI.defaultReferer,
                    cookie = cleanCookie
                )
                val data = json?.optJSONObject("data")
                if (data != null && data.optBoolean("isLogin", false)) {
                    MusicAccountSession(
                        platformId = platform.id,
                        cookie = cleanCookie,
                        userId = data.optString("mid"),
                        nickname = data.optString("uname").ifBlank { "B站用户" },
                        avatarUrl = normalizeHttps(data.optString("face"))
                    )
                } else if (cleanCookie.contains("SESSDATA=")) {
                    MusicAccountSession(
                        platformId = platform.id,
                        cookie = cleanCookie,
                        nickname = "B站已登录"
                    )
                } else null
            }

            MusicPlatform.KUWO -> {
                MusicAccountSession(
                    platformId = platform.id,
                    cookie = cleanCookie,
                    nickname = "酷我已登录"
                )
            }
        }
    }

    /** 同步当前已登录音乐账号的个人歌单（含“我喜欢的音乐”） */
    suspend fun fetchUserPlaylists(
        context: Context,
        platform: MusicPlatform
    ): List<MusicPlaylist> = withContext(Dispatchers.IO) {
        val session = MusicAccountStorage.getInstance(context).getSession(platform) ?: return@withContext emptyList()
        if (!session.isLoggedIn) return@withContext emptyList()
        when (platform) {
            MusicPlatform.NETEASE -> {
                val uid = session.userId.ifBlank {
                    fetchAccountProfile(platform, session.cookie)?.userId.orEmpty()
                }
                if (uid.isBlank()) return@withContext emptyList()
                val json = getJson(
                    url = "https://music.163.com/api/user/playlist?uid=$uid&limit=50&offset=0",
                    referer = MusicPlatform.NETEASE.defaultReferer,
                    cookie = session.cookie
                ) ?: return@withContext emptyList()
                val arr = json.optJSONArray("playlist") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id")
                        if (id.isBlank()) continue
                        val name = obj.optString("name")
                        val isLiked = i == 0 || obj.optInt("specialType", 0) == 5 || name.contains("喜欢的音乐")
                        add(
                            MusicPlaylist(
                                id = id,
                                platformId = MusicPlatform.NETEASE.id,
                                name = name,
                                coverUrl = normalizeHttps(obj.optString("coverImgUrl")),
                                trackCount = obj.optInt("trackCount", 0),
                                creatorName = obj.optJSONObject("creator")?.optString("nickname").orEmpty(),
                                isLikedPlaylist = isLiked
                            )
                        )
                    }
                }
            }

            MusicPlatform.QQ -> {
                val uin = session.userId.ifBlank {
                    extractCookieValue(session.cookie, "uin")?.removePrefix("o")?.trimStart('0').orEmpty()
                }
                if (uin.isBlank()) return@withContext emptyList()
                val json = getJson(
                    url = "https://c.y.qq.com/rsc/fcgi-bin/fcg_user_created_diss?hostuin=$uin&sin=0&size=40&format=json",
                    referer = MusicPlatform.QQ.defaultReferer,
                    cookie = session.cookie
                )
                val dissList = json?.optJSONObject("data")?.optJSONArray("disslist") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until dissList.length()) {
                        val obj = dissList.optJSONObject(i) ?: continue
                        val tid = obj.optString("tid").takeIf { it.isNotBlank() && it != "0" } ?: continue
                        val name = obj.optString("diss_name")
                        add(
                            MusicPlaylist(
                                id = tid,
                                platformId = MusicPlatform.QQ.id,
                                name = name.ifBlank { "QQ歌单" },
                                coverUrl = normalizeHttps(obj.optString("diss_cover")),
                                trackCount = obj.optInt("song_cnt", 0),
                                creatorName = session.nickname,
                                isLikedPlaylist = name.contains("我喜欢") || i == 0
                            )
                        )
                    }
                }
            }

            else -> emptyList()
        }
    }

    /** 拉取指定歌单里的歌曲列表 */
    suspend fun fetchPlaylistTracks(
        context: Context,
        playlist: MusicPlaylist
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val cookie = MusicAccountStorage.getInstance(context).getSession(playlist.platform)?.cookie.orEmpty()
        when (playlist.platform) {
            MusicPlatform.NETEASE -> fetchNeteasePlaylistTracks(playlist.id, cookie, limit = 80)
            MusicPlatform.QQ -> fetchQqPlaylistTracks(playlist.id, cookie)
            else -> emptyList()
        }
    }

    /**
     * 解析最终可播放音频流地址（支持音质选择 + 严格曲目校验的跨源匹配）。
     * 绝不会盲目取其他平台的第一条无关结果，避免出现“播放音频与显示歌曲不一致”。
     */
    suspend fun resolvePlayableStream(
        context: Context,
        track: MusicTrack,
        quality: MusicQuality? = null
    ): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        val storage = MusicAccountStorage.getInstance(context)
        val desiredQuality = quality ?: storage.getPreferredQuality()
        val cookie = storage.getSession(track.platform)?.cookie.orEmpty()

        var previewFallback: ResolvedAudioStream? = null

        val direct = when (track.platform) {
            MusicPlatform.NETEASE -> {
                val (full, preview) = resolveNeteaseStream(track.id, cookie, desiredQuality, track.durationMs)
                previewFallback = preview
                full
            }
            MusicPlatform.QQ -> resolveQqStream(track.id, cookie, desiredQuality)
            MusicPlatform.KUWO -> resolveKuwoStream(track.id, desiredQuality)
            MusicPlatform.BILIBILI -> resolveBilibiliAudioStream(track.id, track.extraId, cookie, desiredQuality)
        }
        if (direct != null) return@withContext direct

        // 严格校验的跨源自动匹配（先酷我，再 QQ，再网易云，最后 B站；仅接受高置信度匹配）
        val fallbackQuery = buildCrossSourceQuery(track)
        val qqCookie = storage.getSession(MusicPlatform.QQ)?.cookie.orEmpty()
        val neteaseCookie = storage.getSession(MusicPlatform.NETEASE)?.cookie.orEmpty()

        if (track.platform != MusicPlatform.KUWO) {
            val kuwoMatches = withTimeoutOrNull(3200L) {
                runCatching { searchKuwo(fallbackQuery, 8, searchHttpClient) }.getOrDefault(emptyList())
            }.orEmpty()
            val bestKuwo = rankVerifiedCandidates(track, kuwoMatches, minScore = 65)
            for (candidate in bestKuwo) {
                val stream = resolveKuwoStream(candidate.id, desiredQuality)
                if (stream != null) return@withContext stream
            }
        }

        if (track.platform != MusicPlatform.QQ) {
            val qqMatches = withTimeoutOrNull(3200L) {
                runCatching { searchQq(fallbackQuery, qqCookie, 6, searchHttpClient) }.getOrDefault(emptyList())
            }.orEmpty()
            val bestQq = rankVerifiedCandidates(track, qqMatches, minScore = 68)
            for (candidate in bestQq) {
                val stream = resolveQqStream(candidate.id, qqCookie, desiredQuality)
                if (stream != null) return@withContext stream
            }
        }

        if (track.platform != MusicPlatform.NETEASE) {
            val neMatches = withTimeoutOrNull(3200L) {
                runCatching { searchNetease(fallbackQuery, neteaseCookie, 6, searchHttpClient) }.getOrDefault(emptyList())
            }.orEmpty()
            val bestNe = rankVerifiedCandidates(track, neMatches, minScore = 68)
            for (candidate in bestNe) {
                val (full, preview) = resolveNeteaseStream(candidate.id, neteaseCookie, desiredQuality, candidate.durationMs)
                if (full != null) return@withContext full
                if (previewFallback == null && preview != null) previewFallback = preview
            }
        }

        if (track.platform != MusicPlatform.BILIBILI) {
            val biliMatches = withTimeoutOrNull(3200L) {
                runCatching { searchBilibili(fallbackQuery, 8, searchHttpClient) }.getOrDefault(emptyList())
            }.orEmpty()
            // B站视频标题噪声大，采用更严格的校验阈值，防止播错翻唱/解说/鬼畜
            val bestBili = rankVerifiedCandidates(track, biliMatches, minScore = 76)
            for (candidate in bestBili) {
                val stream = resolveBilibiliAudioStream(candidate.id, candidate.extraId, "", desiredQuality)
                if (stream != null) return@withContext stream
            }
        }

        previewFallback
    }

    /** 获取同步 LRC 歌词（含翻译） */
    suspend fun fetchLyrics(context: Context, track: MusicTrack): List<LrcLine> = withContext(Dispatchers.IO) {
        val cookie = MusicAccountStorage.getInstance(context).getSession(track.platform)?.cookie.orEmpty()
        val pair: Pair<String, String>? = when (track.platform) {
            MusicPlatform.NETEASE -> {
                val json = getJson(
                    url = "https://music.163.com/api/song/lyric?id=${track.id}&lv=1&tv=1",
                    referer = MusicPlatform.NETEASE.defaultReferer,
                    cookie = cookie
                )
                val lrc = json?.optJSONObject("lrc")?.optString("lyric").orEmpty()
                val tlyric = json?.optJSONObject("tlyric")?.optString("lyric").orEmpty()
                if (lrc.isNotBlank()) lrc to tlyric else null
            }

            MusicPlatform.QQ -> {
                val json = getJson(
                    url = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${track.id}&format=json&nobase64=1",
                    referer = MusicPlatform.QQ.defaultReferer,
                    cookie = cookie
                )
                val lrc = json?.optString("lyric").orEmpty()
                val trans = json?.optString("trans").orEmpty()
                if (lrc.isNotBlank()) lrc to trans else null
            }

            MusicPlatform.KUWO -> {
                val json = getJson(
                    url = "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=${track.id}",
                    referer = MusicPlatform.KUWO.defaultReferer
                )
                val lrclist = json?.optJSONObject("data")?.optJSONArray("lrclist")
                if (lrclist != null && lrclist.length() > 0) {
                    val lines = buildList {
                        for (i in 0 until lrclist.length()) {
                            val item = lrclist.optJSONObject(i) ?: continue
                            val timeSec = item.optString("time").toDoubleOrNull() ?: continue
                            val lineText = item.optString("lineLyric").trim()
                            if (lineText.isNotBlank()) {
                                add(LrcLine((timeSec * 1000.0).toLong(), lineText))
                            }
                        }
                    }.sortedBy { it.timeMs }
                    return@withContext lines
                }
                null
            }

            MusicPlatform.BILIBILI -> null
        }

        if (pair != null) {
            return@withContext parseLrc(pair.first, pair.second)
        }
        // 其他平台无歌词时，用网易云精准匹配曲名+歌手获取歌词
        if (track.platform != MusicPlatform.NETEASE) {
            val candidates = runCatching {
                searchNetease(buildCrossSourceQuery(track), "", 5, searchHttpClient)
            }.getOrDefault(emptyList())
            val matched = rankVerifiedCandidates(track, candidates, minScore = 62).firstOrNull()
            if (matched != null) {
                val json = getJson(
                    url = "https://music.163.com/api/song/lyric?id=${matched.id}&lv=1&tv=1",
                    referer = MusicPlatform.NETEASE.defaultReferer
                )
                val lrc = json?.optJSONObject("lrc")?.optString("lyric").orEmpty()
                val tlyric = json?.optJSONObject("tlyric")?.optString("lyric").orEmpty()
                if (lrc.isNotBlank()) return@withContext parseLrc(lrc, tlyric)
            }
        }
        emptyList()
    }

    /** 下载音乐到本地音频文件（用于“发送音乐为音频”与离线缓存） */
    suspend fun downloadTrackToFile(
        context: Context,
        track: MusicTrack,
        quality: MusicQuality? = null,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val resolved = resolvePlayableStream(context, track, quality)
                ?: error("未找到该歌曲的可下载音频源")
            val streamUrl = resolved.url
            val referer = resolved.referer.orEmpty()
            val dir = File(context.cacheDir, "music_downloads").apply { mkdirs() }
            val safeName = "${track.platformId}_${track.id}_${track.title}"
                .replace(Regex("[^0-9A-Za-z\\u4e00-\\u9fa5_\\-]"), "_")
                .take(48)
            val ext = when {
                streamUrl.contains(".m4a", true) || streamUrl.contains("bilivideo", true) -> "m4a"
                streamUrl.contains(".flac", true) -> "flac"
                else -> "mp3"
            }
            val outFile = File(dir, "$safeName.$ext")
            if (outFile.exists() && outFile.length() > 16 * 1024) {
                onProgress(1f)
                return@runCatching outFile
            }
            val req = Request.Builder()
                .url(streamUrl)
                .header("User-Agent", DESKTOP_UA)
                .apply {
                    if (referer.isNotBlank()) header("Referer", referer)
                }
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("音频下载失败 (HTTP ${resp.code})")
                val body = resp.body
                val total = body.contentLength()
                val tmp = File(dir, "$safeName.$ext.part")
                body.byteStream().use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            copied += read
                            if (total > 0) {
                                onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 0.99f))
                            }
                        }
                    }
                }
                if (tmp.length() < 4096) {
                    tmp.delete()
                    error("下载到的音频文件无效（可能受版权/VIP 限制）")
                }
                if (outFile.exists()) outFile.delete()
                tmp.renameTo(outFile)
                onProgress(1f)
                outFile
            }
        }
    }

    // ---- 严格曲目匹配算法（防止跨源播错歌） ----

    private val noiseKeywords = listOf(
        "dj", "remix", "翻唱", "cover", "伴奏", "纯音乐", "教学", "吉他谱", "钢琴谱",
        "鬼畜", "解说", "混剪", "变速", "0.8x", "1.2x", "加速", "降调", "升调", "live", "现场", "铃声", "片段"
    )

    private fun buildCrossSourceQuery(track: MusicTrack): String {
        val cleanTitle = stripBracketSuffix(track.title)
        val primaryArtist = track.artist
            .split('/', '、', ',', '&')
            .firstOrNull()
            ?.trim()
            ?.takeUnless { it == "未知歌手" || it == "B站 UP主" }
            .orEmpty()
        return "$cleanTitle $primaryArtist".trim()
    }

    private fun rankVerifiedCandidates(
        target: MusicTrack,
        candidates: List<MusicTrack>,
        minScore: Int
    ): List<MusicTrack> {
        return candidates
            .map { candidate -> candidate to computeTrackMatchScore(target, candidate) }
            .filter { it.second >= minScore }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private fun computeTrackMatchScore(target: MusicTrack, candidate: MusicTrack): Int {
        val tTitleFull = normalizeForMatch(target.title)
        val cTitleFull = normalizeForMatch(candidate.title)
        val tTitleCore = normalizeForMatch(stripBracketSuffix(target.title))
        val cTitleCore = normalizeForMatch(stripBracketSuffix(candidate.title))
        if (tTitleCore.isBlank() || cTitleCore.isBlank()) return 0

        var score = 0
        when {
            tTitleFull == cTitleFull || tTitleCore == cTitleCore -> score += 62
            cTitleCore.contains(tTitleCore) && tTitleCore.length >= 2 -> {
                val lenRatio = tTitleCore.length.toFloat() / cTitleCore.length.coerceAtLeast(1)
                score += if (lenRatio >= 0.55f) 50 else 36
            }
            tTitleCore.contains(cTitleCore) && cTitleCore.length >= 2 -> {
                val lenRatio = cTitleCore.length.toFloat() / tTitleCore.length.coerceAtLeast(1)
                score += if (lenRatio >= 0.55f) 46 else 30
            }
            else -> {
                val overlap = charBigramDice(tTitleCore, cTitleCore)
                if (overlap < 0.55f) return 0
                score += (overlap * 52).toInt()
            }
        }

        // 歌手校验
        val targetArtists = splitArtists(target.artist)
        val candArtists = splitArtists(candidate.artist)
        if (targetArtists.isNotEmpty()) {
            val artistMatched = targetArtists.any { ta ->
                candArtists.any { ca -> ca == ta || ca.contains(ta) || ta.contains(ca) } ||
                    cTitleFull.contains(ta)
            }
            score += if (artistMatched) 32 else -22
        } else {
            score += 10
        }

        // 过滤版本污染（原曲不是 DJ/翻唱/伴奏/Live，但候选包含这些词时重罚）
        val targetLower = target.title.lowercase(Locale.ROOT)
        val candLower = candidate.title.lowercase(Locale.ROOT)
        for (noise in noiseKeywords) {
            if (candLower.contains(noise) && !targetLower.contains(noise)) {
                score -= 38
                break
            }
        }

        // 时长校验（双方时长均有效时）
        if (target.durationMs > 30_000L && candidate.durationMs > 30_000L) {
            val diffMs = abs(target.durationMs - candidate.durationMs)
            when {
                diffMs <= 8_000L -> score += 16
                diffMs <= 20_000L -> score += 8
                diffMs <= 35_000L -> score += 0
                diffMs > 60_000L -> score -= 42
                else -> score -= 20
            }
        }

        return score
    }

    private fun stripBracketSuffix(raw: String): String =
        raw.replace(Regex("""[\(\[（【《].*?[\)\]）】》]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun normalizeForMatch(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(Regex("""[\s\-_·.,!?'":;~`!@#\$%^&*()+=\[\]{}|\\/<>《》（）【】、，。！？]"""), "")

    private fun splitArtists(raw: String): List<String> =
        raw.split('/', '、', ',', '&', '×')
            .map { normalizeForMatch(it) }
            .filter { it.length >= 2 && it != "未知歌手" && it != "b站up主" }

    private fun charBigramDice(a: String, b: String): Float {
        if (a.length < 2 || b.length < 2) return if (a == b) 1f else 0f
        val setA = a.windowed(2).toSet()
        val setB = b.windowed(2).toSet()
        val inter = setA.intersect(setB).size
        return (2f * inter) / (setA.size + setB.size).coerceAtLeast(1)
    }

    // ---- 各平台搜索与解析实现 ----

    private fun searchNetease(
        query: String,
        cookie: String,
        limit: Int,
        client: OkHttpClient = searchHttpClient
    ): List<MusicTrack> {
        val body = FormBody.Builder()
            .add("s", query)
            .add("type", "1")
            .add("limit", limit.toString())
            .add("offset", "0")
            .build()
        val req = Request.Builder()
            .url("https://music.163.com/api/cloudsearch/pc")
            .post(body)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", MusicPlatform.NETEASE.defaultReferer)
            .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
            .build()
        val json = runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else JSONObject(resp.body.string())
            }
        }.getOrNull() ?: return emptyList()
        val songs = json.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        return parseNeteaseSongsArray(songs)
    }

    private fun fetchNeteasePlaylistTracks(playlistId: String, cookie: String, limit: Int): List<MusicTrack> {
        val json = getJson(
            url = "https://music.163.com/api/v6/playlist/detail?id=$playlistId&n=$limit",
            referer = MusicPlatform.NETEASE.defaultReferer,
            cookie = cookie
        ) ?: return emptyList()
        val tracks = json.optJSONObject("playlist")?.optJSONArray("tracks") ?: return emptyList()
        return parseNeteaseSongsArray(tracks).take(limit)
    }

    private fun parseNeteaseSongsArray(songs: JSONArray): List<MusicTrack> = buildList {
        for (i in 0 until songs.length()) {
            val s = songs.optJSONObject(i) ?: continue
            val id = s.optString("id")
            val name = s.optString("name").trim()
            if (id.isBlank() || name.isBlank()) continue
            val arArr = s.optJSONArray("ar") ?: s.optJSONArray("artists")
            val artist = buildString {
                if (arArr != null) {
                    for (j in 0 until arArr.length()) {
                        val aName = arArr.optJSONObject(j)?.optString("name").orEmpty()
                        if (aName.isNotBlank()) {
                            if (isNotEmpty()) append(" / ")
                            append(aName)
                        }
                    }
                }
            }
            val al = s.optJSONObject("al") ?: s.optJSONObject("album")
            val cover = normalizeHttps(al?.optString("picUrl"))
            val dt = s.optLong("dt", s.optLong("duration", 0L))
            add(
                MusicTrack(
                    id = id,
                    platformId = MusicPlatform.NETEASE.id,
                    title = name,
                    artist = artist.ifBlank { "未知歌手" },
                    album = al?.optString("name").orEmpty(),
                    coverUrl = cover,
                    durationMs = dt,
                    referer = MusicPlatform.NETEASE.defaultReferer
                )
            )
        }
    }

    /** 返回 Pair(完整版流, 30秒试听流回退) */
    private fun resolveNeteaseStream(
        songId: String,
        cookie: String,
        quality: MusicQuality,
        expectedDurationMs: Long
    ): Pair<ResolvedAudioStream?, ResolvedAudioStream?> {
        var previewStream: ResolvedAudioStream? = null

        // 1. 优先 v1 音质接口（支持 standard / exhigh / lossless / hires）
        val v1Json = getJson(
            url = "https://music.163.com/api/song/enhance/player/url/v1?ids=[$songId]&level=${quality.neteaseLevel}&encodeType=flac",
            referer = MusicPlatform.NETEASE.defaultReferer,
            cookie = cookie
        )
        val v1First = v1Json?.optJSONArray("data")?.optJSONObject(0)
        if (v1First != null) {
            val directUrl = normalizeHttps(v1First.optString("url"))
            if (directUrl.startsWith("http")) {
                val isTrial = !v1First.isNull("freeTrialInfo") && v1First.optJSONObject("freeTrialInfo") != null
                val actualMs = v1First.optLong("time", 0L)
                val looksTruncated = isTrial || (expectedDurationMs > 90_000L && actualMs in 1L..45_000L)
                val br = v1First.optInt("br", 0)
                val type = v1First.optString("type").uppercase(Locale.ROOT)
                val levelLabel = formatBitrateLabel(br, type, quality)
                val stream = ResolvedAudioStream(
                    url = directUrl,
                    referer = MusicPlatform.NETEASE.defaultReferer,
                    actualQualityLabel = if (looksTruncated) "试听片段" else levelLabel,
                    sourcePlatform = MusicPlatform.NETEASE
                )
                if (!looksTruncated) return stream to null
                previewStream = stream
            }
        }

        // 2. 经典 br 接口
        val legacyJson = getJson(
            url = "https://music.163.com/api/song/enhance/player/url?ids=[$songId]&br=${quality.neteaseBr}",
            referer = MusicPlatform.NETEASE.defaultReferer,
            cookie = cookie
        )
        val legacyFirst = legacyJson?.optJSONArray("data")?.optJSONObject(0)
        if (legacyFirst != null) {
            val directUrl = normalizeHttps(legacyFirst.optString("url"))
            if (directUrl.startsWith("http")) {
                val isTrial = !legacyFirst.isNull("freeTrialInfo") && legacyFirst.optJSONObject("freeTrialInfo") != null
                val actualMs = legacyFirst.optLong("time", 0L)
                val looksTruncated = isTrial || (expectedDurationMs > 90_000L && actualMs in 1L..45_000L)
                val br = legacyFirst.optInt("br", quality.neteaseBr)
                val type = legacyFirst.optString("type").uppercase(Locale.ROOT)
                val stream = ResolvedAudioStream(
                    url = directUrl,
                    referer = MusicPlatform.NETEASE.defaultReferer,
                    actualQualityLabel = if (looksTruncated) "试听片段" else formatBitrateLabel(br, type, quality),
                    sourcePlatform = MusicPlatform.NETEASE
                )
                if (!looksTruncated) return stream to null
                if (previewStream == null) previewStream = stream
            }
        }

        // 3. 免登录公开外链检测
        val outer = "https://music.163.com/song/media/outer/url?id=$songId.mp3"
        val verified = verifyAudioRedirect(outer, MusicPlatform.NETEASE.defaultReferer)
        if (verified != null) {
            return ResolvedAudioStream(
                url = verified,
                referer = MusicPlatform.NETEASE.defaultReferer,
                actualQualityLabel = "标准 128k",
                sourcePlatform = MusicPlatform.NETEASE
            ) to previewStream
        }
        return null to previewStream
    }

    private fun searchQq(
        query: String,
        cookie: String,
        limit: Int,
        client: OkHttpClient = searchHttpClient
    ): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = getJson(
            url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=$limit&w=$encoded&format=json&cr=1",
            referer = MusicPlatform.QQ.defaultReferer,
            cookie = cookie,
            client = client
        ) ?: return emptyList()
        val list = json.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list") ?: return emptyList()
        return buildList {
            for (i in 0 until list.length()) {
                val s = list.optJSONObject(i) ?: continue
                val mid = s.optString("songmid")
                val name = s.optString("songname").trim()
                if (mid.isBlank() || name.isBlank()) continue
                val singers = s.optJSONArray("singer")
                val artist = buildString {
                    if (singers != null) {
                        for (j in 0 until singers.length()) {
                            val n = singers.optJSONObject(j)?.optString("name").orEmpty()
                            if (n.isNotBlank()) {
                                if (isNotEmpty()) append(" / ")
                                append(n)
                            }
                        }
                    }
                }
                val albumMid = s.optString("albummid")
                val cover = if (albumMid.isNotBlank()) {
                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"
                } else ""
                add(
                    MusicTrack(
                        id = mid,
                        platformId = MusicPlatform.QQ.id,
                        title = name,
                        artist = artist.ifBlank { "未知歌手" },
                        album = s.optString("albumname"),
                        coverUrl = cover,
                        durationMs = s.optLong("interval", 0L) * 1000L,
                        referer = MusicPlatform.QQ.defaultReferer
                    )
                )
            }
        }
    }

    private fun fetchQqPlaylistTracks(disstid: String, cookie: String): List<MusicTrack> {
        val json = getJson(
            url = "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&disstid=$disstid&format=json",
            referer = MusicPlatform.QQ.defaultReferer,
            cookie = cookie
        ) ?: return emptyList()
        val songList = json.optJSONArray("cdlist")?.optJSONObject(0)?.optJSONArray("songlist") ?: return emptyList()
        return buildList {
            for (i in 0 until minOf(songList.length(), 80)) {
                val s = songList.optJSONObject(i) ?: continue
                val mid = s.optString("songmid")
                val name = s.optString("songname").trim()
                if (mid.isBlank() || name.isBlank()) continue
                val singers = s.optJSONArray("singer")
                val artist = singers?.optJSONObject(0)?.optString("name").orEmpty()
                val albumMid = s.optString("albummid")
                val cover = if (albumMid.isNotBlank()) {
                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"
                } else ""
                add(
                    MusicTrack(
                        id = mid,
                        platformId = MusicPlatform.QQ.id,
                        title = name,
                        artist = artist.ifBlank { "未知歌手" },
                        album = s.optString("albumname"),
                        coverUrl = cover,
                        durationMs = s.optLong("interval", 0L) * 1000L,
                        referer = MusicPlatform.QQ.defaultReferer
                    )
                )
            }
        }
    }

    private fun resolveQqStream(
        songMid: String,
        cookie: String,
        quality: MusicQuality
    ): ResolvedAudioStream? {
        val uin = extractCookieValue(cookie, "uin")?.removePrefix("o")?.trimStart('0').orEmpty().ifBlank { "0" }
        val attempts = buildList {
            when (quality) {
                MusicQuality.HIRES, MusicQuality.LOSSLESS -> {
                    add(Triple("F000$songMid.flac", "FLAC 无损", true))
                    add(Triple("M800$songMid.mp3", "极高 320k", true))
                    add(Triple("M500$songMid.mp3", "标准 128k", true))
                }
                MusicQuality.HIGH -> {
                    add(Triple("M800$songMid.mp3", "极高 320k", true))
                    add(Triple("M500$songMid.mp3", "标准 128k", true))
                }
                MusicQuality.STANDARD -> {
                    add(Triple("M500$songMid.mp3", "标准 128k", true))
                }
            }
            add(Triple("", "标准 128k", false))
        }

        for ((filename, label, withFilename) in attempts) {
            val payload = JSONObject().apply {
                put("req_0", JSONObject().apply {
                    put("module", "vkey.GetVkeyServer")
                    put("method", "CgiGetVkey")
                    put("param", JSONObject().apply {
                        put("guid", "10000")
                        put("songmid", JSONArray().put(songMid))
                        put("songtype", JSONArray().put(0))
                        if (withFilename && filename.isNotBlank()) {
                            put("filename", JSONArray().put(filename))
                        }
                        put("uin", uin)
                        put("loginflag", if (cookie.isNotBlank()) 1 else 0)
                        put("platform", "20")
                    })
                })
            }.toString()
            val req = Request.Builder()
                .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", MusicPlatform.QQ.defaultReferer)
                .apply { if (cookie.isNotBlank()) header("Cookie", cookie) }
                .build()
            val json = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) null else JSONObject(resp.body.string())
                }
            }.getOrNull() ?: continue
            val data = json.optJSONObject("req_0")?.optJSONObject("data") ?: continue
            val purl = data.optJSONArray("midurlinfo")?.optJSONObject(0)?.optString("purl").orEmpty()
            if (purl.isBlank()) continue
            val sip = data.optJSONArray("sip")?.optString(0).orEmpty().ifBlank { "https://ws.stream.qqmusic.qq.com/" }
            return ResolvedAudioStream(
                url = "${normalizeHttps(sip)}$purl",
                referer = MusicPlatform.QQ.defaultReferer,
                actualQualityLabel = label,
                sourcePlatform = MusicPlatform.QQ
            )
        }
        return null
    }

    private fun searchKuwo(
        query: String,
        limit: Int,
        client: OkHttpClient = searchHttpClient
    ): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val raw = getText(
            url = "https://search.kuwo.cn/r.s?all=$encoded&ft=music&itemset=web_2013&client=kt&pn=0&rn=$limit&rformat=json&encoding=utf8",
            referer = MusicPlatform.KUWO.defaultReferer,
            client = client
        ) ?: return emptyList()
        val normalized = raw.replace('\'', '"')
        val json = runCatching { JSONObject(normalized) }.getOrNull() ?: return emptyList()
        val abslist = json.optJSONArray("abslist") ?: return emptyList()
        return buildList {
            for (i in 0 until abslist.length()) {
                val item = abslist.optJSONObject(i) ?: continue
                val rid = item.optString("MUSICRID").removePrefix("MUSIC_")
                val name = item.optString("SONGNAME").ifBlank { item.optString("NAME") }.trim()
                if (rid.isBlank() || name.isBlank()) continue
                val picPath = item.optString("web_albumpic_short")
                val cover = when {
                    picPath.startsWith("http") -> normalizeHttps(picPath)
                    picPath.isNotBlank() -> "https://img4.kuwo.cn/star/albumcover/$picPath"
                    else -> ""
                }
                add(
                    MusicTrack(
                        id = rid,
                        platformId = MusicPlatform.KUWO.id,
                        title = unescapeBasic(name),
                        artist = unescapeBasic(item.optString("ARTIST").ifBlank { "未知歌手" }),
                        album = unescapeBasic(item.optString("ALBUM")),
                        coverUrl = cover,
                        durationMs = (item.optString("DURATION").toLongOrNull() ?: 0L) * 1000L,
                        referer = MusicPlatform.KUWO.defaultReferer
                    )
                )
            }
        }
    }

    private fun resolveKuwoStream(rid: String, quality: MusicQuality): ResolvedAudioStream? {
        val attempts = when (quality) {
            MusicQuality.HIRES, MusicQuality.LOSSLESS -> listOf(
                Triple("2000kflac", "flac", "FLAC 无损"),
                Triple("320kmp3", "mp3", "极高 320k"),
                Triple("128kmp3", "mp3", "标准 128k")
            )
            MusicQuality.HIGH -> listOf(
                Triple("320kmp3", "mp3", "极高 320k"),
                Triple("128kmp3", "mp3", "标准 128k")
            )
            MusicQuality.STANDARD -> listOf(
                Triple("128kmp3", "mp3", "标准 128k")
            )
        }
        for ((br, fmt, label) in attempts) {
            val json = getJson(
                url = "https://antiserver.kuwo.cn/anti.s?type=convert_url3&rid=$rid&br=$br&format=$fmt",
                referer = MusicPlatform.KUWO.defaultReferer
            )
            val url = normalizeHttps(json?.optString("url"))
            if (url.startsWith("http")) {
                val actualLabel = when {
                    url.contains(".flac", true) -> "FLAC 无损"
                    url.contains("320", true) -> "极高 320k"
                    else -> label
                }
                return ResolvedAudioStream(
                    url = url,
                    referer = MusicPlatform.KUWO.defaultReferer,
                    actualQualityLabel = actualLabel,
                    sourcePlatform = MusicPlatform.KUWO
                )
            }
        }
        return null
    }

    private fun searchBilibili(
        query: String,
        limit: Int,
        client: OkHttpClient = searchHttpClient
    ): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = getJson(
            url = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&tids=3&page=1&page_size=$limit&keyword=$encoded",
            referer = MusicPlatform.BILIBILI.defaultReferer,
            client = client
        ) ?: return emptyList()
        val results = json.optJSONObject("data")?.optJSONArray("result") ?: return emptyList()
        return buildList {
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val bvid = item.optString("bvid")
                val title = item.optString("title").replace(Regex("<[^>]+>"), "").trim()
                if (bvid.isBlank() || title.isBlank()) continue
                val durParts = item.optString("duration").split(':')
                val durationMs = when (durParts.size) {
                    2 -> ((durParts[0].toLongOrNull() ?: 0L) * 60 + (durParts[1].toLongOrNull() ?: 0L)) * 1000L
                    3 -> ((durParts[0].toLongOrNull() ?: 0L) * 3600 + (durParts[1].toLongOrNull() ?: 0L) * 60 + (durParts[2].toLongOrNull() ?: 0L)) * 1000L
                    else -> 0L
                }
                add(
                    MusicTrack(
                        id = bvid,
                        platformId = MusicPlatform.BILIBILI.id,
                        title = unescapeBasic(title),
                        artist = item.optString("author").ifBlank { "B站 UP主" },
                        album = "B站音乐区",
                        coverUrl = normalizeHttps(item.optString("pic")),
                        durationMs = durationMs,
                        referer = MusicPlatform.BILIBILI.defaultReferer
                    )
                )
            }
        }
    }

    private fun resolveBilibiliAudioStream(
        bvid: String,
        knownCid: String,
        cookie: String,
        quality: MusicQuality
    ): ResolvedAudioStream? {
        val cid = knownCid.ifBlank {
            val view = getJson(
                url = "https://api.bilibili.com/x/web-interface/view?bvid=$bvid",
                referer = MusicPlatform.BILIBILI.defaultReferer,
                cookie = cookie
            )
            view?.optJSONObject("data")?.optString("cid").orEmpty()
        }
        if (cid.isBlank()) return null
        val play = getJson(
            url = "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=80&fnval=16",
            referer = MusicPlatform.BILIBILI.defaultReferer,
            cookie = cookie
        )
        val dash = play?.optJSONObject("data")?.optJSONObject("dash") ?: return null
        val flacAudio = dash.optJSONObject("flac")?.optJSONObject("audio")
        if ((quality == MusicQuality.HIRES || quality == MusicQuality.LOSSLESS) && flacAudio != null) {
            val url = normalizeHttps(flacAudio.optString("baseUrl"))
                .ifBlank { normalizeHttps(flacAudio.optString("base_url")) }
            if (url.startsWith("http")) {
                return ResolvedAudioStream(
                    url = url,
                    referer = MusicPlatform.BILIBILI.defaultReferer,
                    actualQualityLabel = "Hi-Res FLAC",
                    sourcePlatform = MusicPlatform.BILIBILI
                )
            }
        }
        val audioArr = dash.optJSONArray("audio") ?: return null
        if (audioArr.length() == 0) return null
        val streams = buildList {
            for (i in 0 until audioArr.length()) {
                val obj = audioArr.optJSONObject(i) ?: continue
                val url = normalizeHttps(obj.optString("baseUrl"))
                    .ifBlank { normalizeHttps(obj.optString("base_url")) }
                if (url.startsWith("http")) {
                    add(Triple(obj.optInt("bandwidth", 0), obj.optInt("id", 0), url))
                }
            }
        }.sortedBy { it.first }
        if (streams.isEmpty()) return null

        val chosen = when (quality) {
            MusicQuality.STANDARD -> streams.first()
            MusicQuality.HIGH -> streams[streams.size / 2]
            MusicQuality.LOSSLESS, MusicQuality.HIRES -> streams.last()
        }
        val kbps = (chosen.first / 1000).coerceAtLeast(64)
        return ResolvedAudioStream(
            url = chosen.third,
            referer = MusicPlatform.BILIBILI.defaultReferer,
            actualQualityLabel = "${kbps}k AAC",
            sourcePlatform = MusicPlatform.BILIBILI
        )
    }

    // ---- 工具函数 ----

    private fun formatBitrateLabel(br: Int, type: String, requested: MusicQuality): String = when {
        br >= 1_200_000 -> "Hi-Res"
        type == "FLAC" || br >= 700_000 -> "FLAC 无损"
        br >= 280_000 -> "极高 320k"
        br in 1..190_000 -> "标准 128k"
        else -> "${requested.shortLabel} ${requested.badge}"
    }

    private fun verifyAudioRedirect(url: String, referer: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", referer)
            .header("Range", "bytes=0-1023")
            .get()
            .build()
        return runCatching {
            searchHttpClient.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (resp.isSuccessful && !finalUrl.contains("/404") &&
                    (ct.contains("audio") || ct.contains("octet-stream") || finalUrl.endsWith(".mp3", true))
                ) {
                    finalUrl
                } else null
            }
        }.getOrNull()
    }

    private fun getJson(
        url: String,
        referer: String = "",
        cookie: String = "",
        client: OkHttpClient = httpClient
    ): JSONObject? {
        val txt = getText(url, referer, cookie, client) ?: return null
        return runCatching { JSONObject(txt) }.getOrNull()
    }

    private fun getText(
        url: String,
        referer: String = "",
        cookie: String = "",
        client: OkHttpClient = httpClient
    ): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .apply {
                if (referer.isNotBlank()) header("Referer", referer)
                if (cookie.isNotBlank()) header("Cookie", cookie)
            }
            .build()
        return runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body.string()
            }
        }.getOrNull()
    }

    fun parseLrc(rawLrc: String, rawTrans: String = ""): List<LrcLine> {
        val timeRegex = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?]""")
        fun parseMap(raw: String): List<Pair<Long, String>> {
            val out = mutableListOf<Pair<Long, String>>()
            raw.lines().forEach { line ->
                val matches = timeRegex.findAll(line).toList()
                if (matches.isEmpty()) return@forEach
                val text = line.replace(timeRegex, "").trim()
                if (text.isBlank()) return@forEach
                for (m in matches) {
                    val min = m.groupValues[1].toLongOrNull() ?: 0L
                    val sec = m.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = m.groupValues[3]
                    val ms = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> fracStr.take(3).toLongOrNull() ?: 0L
                    }
                    out.add((min * 60_000L + sec * 1000L + ms) to text)
                }
            }
            return out.sortedBy { it.first }
        }
        val mainLines = parseMap(rawLrc)
        val transMap = parseMap(rawTrans).toMap()
        return mainLines.map { (ts, text) ->
            val trans = transMap[ts]
                ?: transMap.entries.firstOrNull { abs(it.key - ts) <= 350L }?.value.orEmpty()
            LrcLine(timeMs = ts, text = text, translation = trans)
        }
    }

    private fun extractCookieValue(cookie: String, key: String): String? {
        return cookie.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("$key=", ignoreCase = true) }
            ?.substringAfter('=')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }

    private fun normalizeHttps(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        return when {
            cleaned.startsWith("https://") -> cleaned
            cleaned.startsWith("http://") -> cleaned.replaceFirst("http://", "https://")
            cleaned.startsWith("//") -> "https:$cleaned"
            else -> ""
        }
    }

    private fun unescapeBasic(raw: String): String =
        raw.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")

    private fun <T> interleave(lists: List<List<T>>): List<T> {
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        val out = ArrayList<T>()
        for (i in 0 until maxLen) {
            for (list in lists) {
                if (i < list.size) out.add(list[i])
            }
        }
        return out
    }
}
