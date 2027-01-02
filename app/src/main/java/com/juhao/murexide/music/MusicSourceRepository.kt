package com.juhao.murexide.music

import android.content.Context
import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 多平台音乐数据源仓库（参考 QPlayer 多音源 + Cookie 账号同步架构）：
 * - 免登录即可搜索、试听、获取逐行歌词、下载音频并发送到聊天；
 * - 登录网易云音乐 / QQ音乐 / B站 账号后，可同步个人歌单与「我喜欢的音乐」；
 * - 当某个平台的 VIP 歌曲无直链时，自动跨源匹配同曲名+歌手的可播音源。
 */
object MusicSourceRepository {
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val httpClient by lazy {
        NetworkClient.okHttpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 多平台联合或单平台搜索（免登录可用） */
    suspend fun search(
        context: Context,
        keyword: String,
        platform: MusicPlatform? = null,
        limit: Int = 20
    ): List<MusicTrack> = withContext(Dispatchers.IO) {
        val query = keyword.trim()
        if (query.isBlank()) return@withContext emptyList()
        val storage = MusicAccountStorage.getInstance(context)
        if (platform != null) {
            val cookie = storage.getSession(platform)?.cookie.orEmpty()
            return@withContext searchSinglePlatform(query, platform, cookie, limit)
        }
        coroutineScope {
            val netease = async {
                runCatching {
                    searchNetease(query, storage.getSession(MusicPlatform.NETEASE)?.cookie.orEmpty(), 12)
                }.getOrDefault(emptyList())
            }
            val qq = async {
                runCatching {
                    searchQq(query, storage.getSession(MusicPlatform.QQ)?.cookie.orEmpty(), 10)
                }.getOrDefault(emptyList())
            }
            val kuwo = async {
                runCatching { searchKuwo(query, 10) }.getOrDefault(emptyList())
            }
            val bili = async {
                runCatching { searchBilibili(query, 8) }.getOrDefault(emptyList())
            }
            interleave(listOf(netease.await(), kuwo.await(), qq.await(), bili.await()))
        }
    }

    private fun searchSinglePlatform(
        query: String,
        platform: MusicPlatform,
        cookie: String,
        limit: Int
    ): List<MusicTrack> = when (platform) {
        MusicPlatform.NETEASE -> searchNetease(query, cookie, limit)
        MusicPlatform.QQ -> searchQq(query, cookie, limit)
        MusicPlatform.KUWO -> searchKuwo(query, limit)
        MusicPlatform.BILIBILI -> searchBilibili(query, limit)
    }

    /** 免登录热歌推荐榜（网易云热歌榜 + 飙升榜） */
    suspend fun fetchGuestRecommendations(context: Context): List<MusicTrack> = withContext(Dispatchers.IO) {
        val cookie = MusicAccountStorage.getInstance(context).getSession(MusicPlatform.NETEASE)?.cookie.orEmpty()
        val hot = fetchNeteasePlaylistTracks("3778678", cookie, limit = 30)
        if (hot.isNotEmpty()) return@withContext hot
        val soar = fetchNeteasePlaylistTracks("19723756", cookie, limit = 30)
        if (soar.isNotEmpty()) return@withContext soar
        searchKuwo("热歌", 20)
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

    /** 解析最终可播放音频流地址（带跨源自动补全，确保免登录也能畅听） */
    suspend fun resolvePlayableStream(
        context: Context,
        track: MusicTrack
    ): Pair<String, String>? = withContext(Dispatchers.IO) {
        if (track.streamUrl.startsWith("http")) {
            return@withContext track.streamUrl to track.referer
        }
        val storage = MusicAccountStorage.getInstance(context)
        val cookie = storage.getSession(track.platform)?.cookie.orEmpty()

        val direct = when (track.platform) {
            MusicPlatform.NETEASE -> resolveNeteaseStream(track.id, cookie)
            MusicPlatform.QQ -> resolveQqStream(track.id, cookie)
            MusicPlatform.KUWO -> resolveKuwoStream(track.id)
            MusicPlatform.BILIBILI -> resolveBilibiliAudioStream(track.id, track.extraId, cookie)
        }
        if (direct != null) return@withContext direct

        // 跨源自动匹配可播音源（优先酷我免登录直链，再尝试 B站音频）
        val fallbackQuery = "${track.title} ${track.artist}".trim()
        val kuwoMatches = runCatching { searchKuwo(fallbackQuery, 3) }.getOrDefault(emptyList())
        for (candidate in kuwoMatches) {
            val url = resolveKuwoStream(candidate.id)
            if (url != null) return@withContext url
        }
        val biliMatches = runCatching { searchBilibili(fallbackQuery, 2) }.getOrDefault(emptyList())
        for (candidate in biliMatches) {
            val url = resolveBilibiliAudioStream(candidate.id, candidate.extraId, "")
            if (url != null) return@withContext url
        }
        null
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
        // 如果其他平台无歌词，尝试用网易云搜索匹配歌词
        if (track.platform != MusicPlatform.NETEASE) {
            val matched = runCatching { searchNetease("${track.title} ${track.artist}", "", 1).firstOrNull() }.getOrNull()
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

    /** 下载音乐到本地音频文件（用于“发送音乐为音频”与离线缓存，参考 QPlayer 下载插件） */
    suspend fun downloadTrackToFile(
        context: Context,
        track: MusicTrack,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val resolved = resolvePlayableStream(context, track)
                ?: error("未找到该歌曲的可下载音频源")
            val (streamUrl, referer) = resolved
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
                val body = resp.body ?: error("音频数据为空")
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

    // ---- 各平台搜索与解析实现 ----

    private fun searchNetease(query: String, cookie: String, limit: Int): List<MusicTrack> {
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
            httpClient.newCall(req).execute().use { resp ->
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

    private fun resolveNeteaseStream(songId: String, cookie: String): Pair<String, String>? {
        val json = getJson(
            url = "https://music.163.com/api/song/enhance/player/url?ids=[$songId]&br=320000",
            referer = MusicPlatform.NETEASE.defaultReferer,
            cookie = cookie
        )
        val first = json?.optJSONArray("data")?.optJSONObject(0)
        val directUrl = normalizeHttps(first?.optString("url"))
        if (directUrl.startsWith("http")) {
            return directUrl to MusicPlatform.NETEASE.defaultReferer
        }
        // 免登录公开外链检测（检查重定向是否指向有效 mp3 而非 404 页）
        val outer = "https://music.163.com/song/media/outer/url?id=$songId.mp3"
        val verified = verifyAudioRedirect(outer, MusicPlatform.NETEASE.defaultReferer)
        if (verified != null) return verified to MusicPlatform.NETEASE.defaultReferer
        return null
    }

    private fun searchQq(query: String, cookie: String, limit: Int): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = getJson(
            url = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=$limit&w=$encoded&format=json&cr=1",
            referer = MusicPlatform.QQ.defaultReferer,
            cookie = cookie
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

    private fun resolveQqStream(songMid: String, cookie: String): Pair<String, String>? {
        val uin = extractCookieValue(cookie, "uin")?.removePrefix("o")?.trimStart('0').orEmpty().ifBlank { "0" }
        val payload = JSONObject().apply {
            put("req_0", JSONObject().apply {
                put("module", "vkey.GetVkeyServer")
                put("method", "CgiGetVkey")
                put("param", JSONObject().apply {
                    put("guid", "10000")
                    put("songmid", JSONArray().put(songMid))
                    put("songtype", JSONArray().put(0))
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
        }.getOrNull() ?: return null
        val data = json.optJSONObject("req_0")?.optJSONObject("data") ?: return null
        val purl = data.optJSONArray("midurlinfo")?.optJSONObject(0)?.optString("purl").orEmpty()
        if (purl.isBlank()) return null
        val sip = data.optJSONArray("sip")?.optString(0).orEmpty().ifBlank { "https://ws.stream.qqmusic.qq.com/" }
        return "${normalizeHttps(sip)}$purl" to MusicPlatform.QQ.defaultReferer
    }

    private fun searchKuwo(query: String, limit: Int): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val raw = getText(
            url = "https://search.kuwo.cn/r.s?all=$encoded&ft=music&itemset=web_2013&client=kt&pn=0&rn=$limit&rformat=json&encoding=utf8",
            referer = MusicPlatform.KUWO.defaultReferer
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

    private fun resolveKuwoStream(rid: String): Pair<String, String>? {
        val json = getJson(
            url = "https://antiserver.kuwo.cn/anti.s?type=convert_url3&rid=$rid&format=mp3",
            referer = MusicPlatform.KUWO.defaultReferer
        )
        val url = normalizeHttps(json?.optString("url"))
        if (url.startsWith("http")) return url to MusicPlatform.KUWO.defaultReferer
        return null
    }

    private fun searchBilibili(query: String, limit: Int): List<MusicTrack> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val json = getJson(
            url = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&tids=3&page=1&page_size=$limit&keyword=$encoded",
            referer = MusicPlatform.BILIBILI.defaultReferer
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

    private fun resolveBilibiliAudioStream(bvid: String, knownCid: String, cookie: String): Pair<String, String>? {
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
            url = "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&qn=64&fnval=16",
            referer = MusicPlatform.BILIBILI.defaultReferer,
            cookie = cookie
        )
        val audioArr = play?.optJSONObject("data")?.optJSONObject("dash")?.optJSONArray("audio")
        if (audioArr != null && audioArr.length() > 0) {
            val url = normalizeHttps(audioArr.optJSONObject(0)?.optString("baseUrl"))
                .ifBlank { normalizeHttps(audioArr.optJSONObject(0)?.optString("base_url")) }
            if (url.startsWith("http")) return url to MusicPlatform.BILIBILI.defaultReferer
        }
        return null
    }

    // ---- 工具函数 ----

    private fun verifyAudioRedirect(url: String, referer: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", referer)
            .header("Range", "bytes=0-1023")
            .get()
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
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

    private fun getJson(url: String, referer: String = "", cookie: String = ""): JSONObject? {
        val txt = getText(url, referer, cookie) ?: return null
        return runCatching { JSONObject(txt) }.getOrNull()
    }

    private fun getText(url: String, referer: String = "", cookie: String = ""): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .apply {
                if (referer.isNotBlank()) header("Referer", referer)
                if (cookie.isNotBlank()) header("Cookie", cookie)
            }
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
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
                ?: transMap.entries.firstOrNull { kotlin.math.abs(it.key - ts) <= 350L }?.value.orEmpty()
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
