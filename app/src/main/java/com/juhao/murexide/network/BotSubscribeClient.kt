package com.juhao.murexide.network

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

data class BotSubscribedEvent(
    val timestampMs: Long,
    val eventType: String,
    val summary: String,
    val rawJson: String
)

/**
 * 1.6.46 机器人事件订阅长连接客户端：wss://ws.jwzhd.com/subscribe?token=<BOT_TOKEN>
 */
class BotSubscribeClient(
    private val client: OkHttpClient = NetworkClient.okHttpClient
) {
    companion object {
        const val SUBSCRIBE_WS_BASE = "https://ws.jwzhd.com/subscribe"
    }

    private var socket: WebSocket? = null

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _statusMessage = MutableStateFlow("未连接")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _events = MutableSharedFlow<BotSubscribedEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<BotSubscribedEvent> = _events.asSharedFlow()

    fun connect(botToken: String) {
        val trimmed = botToken.trim()
        if (trimmed.isEmpty()) {
            _statusMessage.value = "缺少机器人 Token"
            return
        }
        disconnect()
        _statusMessage.value = "正在建立长连接…"

        val httpUrl = SUBSCRIBE_WS_BASE.toHttpUrl()
            .newBuilder()
            .addQueryParameter("token", trimmed)
            .build()
        val wsUrl = httpUrl.toString().replaceFirst("https://", "wss://")
        val request = Request.Builder().url(wsUrl).build()

        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _isConnected.value = true
                _statusMessage.value = "已连接，等待事件推送"
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val eventType = runCatching {
                    val obj = JSONObject(text)
                    obj.optJSONObject("header")?.optString("eventType", "")
                        ?.ifBlank { obj.optString("eventType", "") }
                        ?.ifBlank { obj.optString("cmd", "event") }
                        ?: "event"
                }.getOrDefault("event")
                val summary = text.take(180)
                _events.tryEmit(
                    BotSubscribedEvent(
                        timestampMs = System.currentTimeMillis(),
                        eventType = eventType,
                        summary = summary,
                        rawJson = text
                    )
                )
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _isConnected.value = false
                _statusMessage.value = "连接已关闭 ($code)"
                socket = null
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _isConnected.value = false
                _statusMessage.value = "连接失败：${t.message ?: "网络异常"}"
                socket = null
            }
        })
    }

    fun disconnect() {
        runCatching { socket?.close(1000, "client disconnect") }
        socket = null
        _isConnected.value = false
        _statusMessage.value = "未连接"
    }
}
