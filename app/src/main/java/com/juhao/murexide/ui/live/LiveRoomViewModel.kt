package com.juhao.murexide.ui.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.juhao.murexide.repository.LiveRepository
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class LiveRoomSessionConfig(
    val roomId: String = "",
    val chatId: String = "",
    val roomTitle: String = "",
    val joinToken: String = "",
    val roomAvatarUrl: String = "",
    val hostNickname: String = "",
    val roomOwnerId: String = "",
    val userToken: String = "",
    val currentUserId: String = "",
    val currentUserName: String = "",
    val currentUserAvatar: String = ""
)

data class LiveRoomUiState(
    val connected: Boolean = false,
    val connecting: Boolean = true,
    val closing: Boolean = false,
    val failed: Boolean = false,
    val reconnecting: Boolean = false,
    val micOn: Boolean = false,
    val camOn: Boolean = false,
    val screenOn: Boolean = false,
    val screenAudioMode: String = "none",
    val audioOn: Boolean = false,
    val audioOnly: Boolean = false,
    val audioMutedAll: Boolean = false,
    val micBusy: Boolean = false,
    val camBusy: Boolean = false,
    val screenBusy: Boolean = false,
    val paused: Boolean = false,
    val fullscreen: Boolean = false,
    val count: Int = 0,
    val joinedAt: Long = 0L,
    val error: String = "",
    val audioBlocked: Boolean = false
)

class LiveRoomViewModel(
    private val repository: LiveRepository = LiveRepository()
) : ViewModel() {
    private var hasLeftRoom = false
    private var hasReportedFailed = false

    fun inviteMembers(
        token: String,
        roomId: String,
        userIds: List<String>,
        onResult: (Boolean, String?) -> Unit
    ) {
        if (token.isBlank() || roomId.isBlank()) {
            onResult(false, "房间信息无效")
            return
        }
        viewModelScope.launch {
            repository.inviteMembers(token, roomId, userIds)
                .onSuccess { onResult(true, null) }
                .onFailure { err -> onResult(false, err.message ?: "邀请成员失败") }
        }
    }

    fun reportCallFailed(token: String, roomId: String) {
        if (hasReportedFailed || token.isBlank() || roomId.isBlank()) return
        hasReportedFailed = true
        viewModelScope.launch {
            runCatching { repository.reportFailed(token, roomId) }
        }
    }

    fun leaveRoom(
        token: String,
        roomId: String,
        wasConnected: Boolean = true,
        onComplete: () -> Unit
    ) {
        if (hasLeftRoom) {
            onComplete()
            return
        }
        hasLeftRoom = true
        if (token.isBlank() || roomId.isBlank()) {
            onComplete()
            return
        }
        viewModelScope.launch {
            withTimeoutOrNull(8_000L) {
                if (!wasConnected) {
                    runCatching { repository.cancelCall(token, roomId) }
                }
                runCatching { repository.hangUpLiveRoom(token, roomId) }
            }
            onComplete()
        }
    }
}
