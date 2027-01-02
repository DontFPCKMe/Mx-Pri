package com.juhao.murexide.music

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.musicDataStore by preferencesDataStore(name = "murexide_music_prefs")

/**
 * 音乐账号会话、本地收藏歌单、悬浮歌词/悬浮播放器偏好持久化存储。
 */
class MusicAccountStorage private constructor(private val appContext: Context) {
    companion object {
        @Volatile
        private var instance: MusicAccountStorage? = null

        fun getInstance(context: Context): MusicAccountStorage {
            return instance ?: synchronized(this) {
                instance ?: MusicAccountStorage(context.applicationContext).also { instance = it }
            }
        }

        private val KEY_SESSIONS = stringPreferencesKey("music_account_sessions_v1")
        private val KEY_LIKED_TRACKS = stringPreferencesKey("music_liked_tracks_v1")
        private val KEY_FLOATING_LYRICS = booleanPreferencesKey("music_floating_lyrics_enabled")
        private val KEY_FLOATING_LYRICS_LOCKED = booleanPreferencesKey("music_floating_lyrics_locked")
        private val KEY_CUSTOM_SOURCE_URL = stringPreferencesKey("music_custom_source_url")
        private val KEY_PREFERRED_QUALITY = stringPreferencesKey("music_preferred_quality")
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val sessionsFlow: Flow<Map<String, MusicAccountSession>> = appContext.musicDataStore.data.map { prefs ->
        val raw = prefs[KEY_SESSIONS].orEmpty()
        if (raw.isBlank()) emptyMap()
        else runCatching {
            json.decodeFromString<List<MusicAccountSession>>(raw).associateBy { it.platformId }
        }.getOrDefault(emptyMap())
    }

    val likedTracksFlow: Flow<List<MusicTrack>> = appContext.musicDataStore.data.map { prefs ->
        val raw = prefs[KEY_LIKED_TRACKS].orEmpty()
        if (raw.isBlank()) emptyList()
        else runCatching { json.decodeFromString<List<MusicTrack>>(raw) }.getOrDefault(emptyList())
    }

    val floatingLyricsEnabledFlow: Flow<Boolean> = appContext.musicDataStore.data.map { prefs ->
        prefs[KEY_FLOATING_LYRICS] ?: false
    }

    val floatingLyricsLockedFlow: Flow<Boolean> = appContext.musicDataStore.data.map { prefs ->
        prefs[KEY_FLOATING_LYRICS_LOCKED] ?: false
    }

    val customSourceUrlFlow: Flow<String> = appContext.musicDataStore.data.map { prefs ->
        prefs[KEY_CUSTOM_SOURCE_URL].orEmpty()
    }

    val preferredQualityFlow: Flow<MusicQuality> = appContext.musicDataStore.data.map { prefs ->
        MusicQuality.fromId(prefs[KEY_PREFERRED_QUALITY])
    }

    suspend fun getPreferredQuality(): MusicQuality = preferredQualityFlow.first()

    suspend fun getSession(platform: MusicPlatform): MusicAccountSession? {
        return sessionsFlow.first()[platform.id]
    }

    suspend fun saveSession(session: MusicAccountSession) {
        appContext.musicDataStore.edit { prefs ->
            val current = prefs[KEY_SESSIONS].orEmpty().let { raw ->
                if (raw.isBlank()) mutableMapOf()
                else runCatching {
                    json.decodeFromString<List<MusicAccountSession>>(raw).associateBy { it.platformId }.toMutableMap()
                }.getOrDefault(mutableMapOf())
            }
            current[session.platformId] = session
            prefs[KEY_SESSIONS] = json.encodeToString(current.values.toList())
        }
    }

    suspend fun removeSession(platform: MusicPlatform) {
        appContext.musicDataStore.edit { prefs ->
            val current = prefs[KEY_SESSIONS].orEmpty().let { raw ->
                if (raw.isBlank()) mutableMapOf()
                else runCatching {
                    json.decodeFromString<List<MusicAccountSession>>(raw).associateBy { it.platformId }.toMutableMap()
                }.getOrDefault(mutableMapOf())
            }
            current.remove(platform.id)
            prefs[KEY_SESSIONS] = json.encodeToString(current.values.toList())
        }
    }

    suspend fun toggleLikedTrack(track: MusicTrack): Boolean {
        var nowLiked = false
        appContext.musicDataStore.edit { prefs ->
            val list = prefs[KEY_LIKED_TRACKS].orEmpty().let { raw ->
                if (raw.isBlank()) mutableListOf()
                else runCatching { json.decodeFromString<List<MusicTrack>>(raw).toMutableList() }
                    .getOrDefault(mutableListOf())
            }
            val existingIdx = list.indexOfFirst { it.uniqueKey == track.uniqueKey }
            if (existingIdx >= 0) {
                list.removeAt(existingIdx)
                nowLiked = false
            } else {
                list.add(0, track)
                nowLiked = true
            }
            prefs[KEY_LIKED_TRACKS] = json.encodeToString(list.take(300))
        }
        return nowLiked
    }

    suspend fun setFloatingLyricsEnabled(enabled: Boolean) {
        appContext.musicDataStore.edit { it[KEY_FLOATING_LYRICS] = enabled }
    }

    suspend fun setFloatingLyricsLocked(locked: Boolean) {
        appContext.musicDataStore.edit { it[KEY_FLOATING_LYRICS_LOCKED] = locked }
    }

    suspend fun setCustomSourceUrl(url: String) {
        appContext.musicDataStore.edit { it[KEY_CUSTOM_SOURCE_URL] = url.trim() }
    }

    suspend fun setPreferredQuality(quality: MusicQuality) {
        appContext.musicDataStore.edit { it[KEY_PREFERRED_QUALITY] = quality.id }
    }
}
