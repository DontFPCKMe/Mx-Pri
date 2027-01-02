package com.juhao.murexide.music

import kotlinx.serialization.Serializable

enum class MusicPlatform(
    val id: String,
    val displayName: String,
    val shortName: String,
    val loginUrl: String,
    val cookieDomain: String,
    val defaultReferer: String
) {
    NETEASE(
        id = "netease",
        displayName = "网易云音乐",
        shortName = "网易云",
        loginUrl = "https://music.163.com/m/login",
        cookieDomain = "https://music.163.com",
        defaultReferer = "https://music.163.com/"
    ),
    QQ(
        id = "qq",
        displayName = "QQ音乐",
        shortName = "QQ音乐",
        loginUrl = "https://y.qq.com/",
        cookieDomain = "https://y.qq.com",
        defaultReferer = "https://y.qq.com/"
    ),
    KUWO(
        id = "kuwo",
        displayName = "酷我音乐",
        shortName = "酷我",
        loginUrl = "https://www.kuwo.cn/",
        cookieDomain = "https://www.kuwo.cn",
        defaultReferer = "https://www.kuwo.cn/"
    ),
    BILIBILI(
        id = "bilibili",
        displayName = "B站音频",
        shortName = "B站",
        loginUrl = "https://passport.bilibili.com/h5-app/passport/login",
        cookieDomain = "https://www.bilibili.com",
        defaultReferer = "https://www.bilibili.com/"
    );

    companion object {
        fun fromId(id: String): MusicPlatform =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: NETEASE
    }
}

@Serializable
data class MusicTrack(
    val id: String,
    val platformId: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val coverUrl: String = "",
    val durationMs: Long = 0L,
    val streamUrl: String = "",
    val referer: String = "",
    val extraId: String = ""
) {
    val platform: MusicPlatform get() = MusicPlatform.fromId(platformId)
    val uniqueKey: String get() = "${platformId}:$id"
}

@Serializable
data class MusicPlaylist(
    val id: String,
    val platformId: String,
    val name: String,
    val coverUrl: String = "",
    val trackCount: Int = 0,
    val creatorName: String = "",
    val isLikedPlaylist: Boolean = false
) {
    val platform: MusicPlatform get() = MusicPlatform.fromId(platformId)
}

@Serializable
data class MusicAccountSession(
    val platformId: String,
    val cookie: String = "",
    val userId: String = "",
    val nickname: String = "",
    val avatarUrl: String = ""
) {
    val isLoggedIn: Boolean get() = cookie.isNotBlank()
    val platform: MusicPlatform get() = MusicPlatform.fromId(platformId)
}

data class LrcLine(
    val timeMs: Long,
    val text: String,
    val translation: String = ""
)

enum class MusicPlaybackMode(val label: String) {
    LIST_LOOP("列表循环"),
    SINGLE_LOOP("单曲循环"),
    SHUFFLE("随机播放")
}

data class MusicPlaybackState(
    val currentTrack: MusicTrack? = null,
    val queue: List<MusicTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackMode: MusicPlaybackMode = MusicPlaybackMode.LIST_LOOP,
    val lyrics: List<LrcLine> = emptyList(),
    val activeLyricIndex: Int = -1,
    val floatingPlayerVisible: Boolean = false,
    val floatingLyricsEnabled: Boolean = false,
    val floatingLyricsLocked: Boolean = false,
    val errorMessage: String? = null
) {
    val activeLyric: LrcLine?
        get() = lyrics.getOrNull(activeLyricIndex)
}
